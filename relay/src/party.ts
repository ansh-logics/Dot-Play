/**
 * Listen Together party room. One Durable Object per room id. The room's rules live in
 * src/lib/listenTogether/roomLogic.ts (pure, unit-tested); this class only moves frames,
 * stores state, hashes secrets, rate-limits, and runs the expiry alarm.
 */
import { DurableObject } from "cloudflare:workers";
import { LIMITS } from "../../src/lib/listenTogether/protocol";
import type { ClientFrame, RoomState, ServerFrame } from "../../src/lib/listenTogether/protocol";
import { act, disconnected, expire, join, nextWakeAt } from "../../src/lib/listenTogether/roomLogic";
import type { JoinFrame, Result } from "../../src/lib/listenTogether/roomLogic";

/** Per socket: who it is once joined, where it connects from, and whether its close is expected. */
interface Attachment {
  address: string;
  memberId?: string;
  /** Set before a close we cause (leave, kick, refusal, replacement), so the close isn't treated as a drop. */
  quiet?: boolean;
}

const SECRET = /^[a-f0-9]{64}$/;
/** Every frame type `act` handles. Anything else is a bad frame. */
const ACTIONS = new Set<string>(["play", "pause", "seek", "setTrack", "queueAdd", "queueRemove", "queueClear", "queueMove", "next", "previous", "playEntry", "ended", "grant", "revoke", "kick", "lock", "unlock", "leave"]);
/** Close codes the app reads. */
const CLOSE = { replaced: 4000, kicked: 4001, refused: 4002, left: 1000 } as const;

async function sha256(text: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

function attachment(ws: WebSocket): Attachment {
  return (ws.deserializeAttachment() as Attachment | null) ?? { address: "unknown" };
}

/** Durable Object managing a single Listen Together party room. */
export class Party extends DurableObject<object> {
  /** The room as last loaded or written; undefined until first loaded (memory is wiped when the room hibernates). */
  private room: RoomState | null | undefined = undefined;
  /** Actions per member in the current second. */
  private rate = new Map<string, { second: number; count: number }>();
  /** Connection attempts per address in the current minute. */
  private joins = new Map<string, { minute: number; count: number }>();

  /** Creates the Party Durable Object and configures keepalive auto-responses. */
  constructor(ctx: DurableObjectState, env: object) {
    super(ctx, env);
    // Keepalive pings are answered without waking the room.
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong"));
  }

  /** Loads the room state from storage on first access after wake or hibernation. */
  private async load(): Promise<RoomState | null> {
    if (this.room === undefined) {
      this.room = (await this.ctx.storage.get<RoomState>("room")) ?? null;
    }
    return this.room;
  }

  /** Sends a JSON-encoded server frame to a WebSocket, ignoring errors on closing sockets. */
  private static send(ws: WebSocket, frame: ServerFrame): void {
    try {
      ws.send(JSON.stringify(frame));
    } catch {
      /* closing */
    }
  }

  /** Returns all joined sockets, optionally filtered to a single member id. */
  private sockets(memberId?: string): WebSocket[] {
    return this.ctx.getWebSockets().filter((ws) => {
      const id = attachment(ws).memberId;
      return memberId === undefined ? Boolean(id) : id === memberId;
    });
  }

  /** Rate-limits WebSocket upgrade attempts per IP address per minute. */
  private allowJoin(address: string): boolean {
    const minute = Math.floor(Date.now() / 60_000);
    const used = this.joins.get(address);
    if (used && used.minute === minute) return ++used.count <= LIMITS.joinsPerMinute;
    if (this.joins.size > 1000) this.joins.clear();
    this.joins.set(address, { minute, count: 1 });
    return true;
  }

  /** Rate-limits action frames per member per second. */
  private allowAction(memberId: string): boolean {
    const second = Math.floor(Date.now() / 1000);
    const used = this.rate.get(memberId);
    if (used && used.second === second) return ++used.count <= LIMITS.actionsPerSecond;
    this.rate.set(memberId, { second, count: 1 });
    return true;
  }

  /** Persists state changes, sends replies/broadcasts, closes kicked sockets, and schedules the next alarm. */
  private async apply(result: Result, from: WebSocket | null): Promise<void> {
    if (result.deleteRoom) {
      this.room = null;
      await this.ctx.storage.deleteAll();
      return;
    }
    if (result.state !== this.room) {
      this.room = result.state;
      if (result.state !== null) {
        await this.ctx.storage.put("room", result.state);
      }
    }
    if (result.reply && from) {
      Party.send(from, result.reply);
      if (result.reply.t === "error" && !attachment(from).memberId) {
        from.serializeAttachment({ ...attachment(from), quiet: true });
        from.close(CLOSE.refused, result.reply.code);
      }
    }
    if (result.broadcast) {
      for (const ws of this.sockets()) {
        Party.send(ws, result.broadcast);
      }
    }
    if (result.close) {
      for (const ws of this.sockets(result.close.memberId)) {
        ws.serializeAttachment({ ...attachment(ws), quiet: true });
        Party.send(ws, { t: "error", code: result.close.code });
        ws.close(CLOSE.kicked, result.close.code);
      }
    }
    const wake = result.state ? nextWakeAt(result.state) : null;
    if (wake !== null) {
      await this.ctx.storage.setAlarm(wake);
    } else {
      await this.ctx.storage.deleteAlarm();
    }
  }

  /** Accepts incoming WebSocket connections after checking the per-address join rate limit. */
  async fetch(request: Request): Promise<Response> {
    if (request.headers.get("Upgrade") !== "websocket") {
      return new Response("Expected a WebSocket", { status: 426 });
    }
    const address = request.headers.get("CF-Connecting-IP") ?? "unknown";
    if (!this.allowJoin(address)) {
      return new Response("Too many attempts", { status: 429 });
    }
    const pair = new WebSocketPair();
    const [client, server] = [pair[0], pair[1]];
    this.ctx.acceptWebSocket(server);
    server.serializeAttachment({ address } satisfies Attachment);
    return new Response(null, { status: 101, webSocket: client });
  }

  /** Handles an incoming WebSocket message: ping, initial join, or member action. */
  async webSocketMessage(ws: WebSocket, message: string | ArrayBuffer): Promise<void> {
    if (typeof message !== "string" || message.length > LIMITS.frameBytes) return;
    let raw: unknown;
    try {
      raw = JSON.parse(message);
    } catch {
      Party.send(ws, { t: "error", code: "badFrame" });
      return;
    }
    if (typeof raw !== "object" || raw === null || typeof (raw as { t?: unknown }).t !== "string") {
      Party.send(ws, { t: "error", code: "badFrame" });
      return;
    }
    const frame = raw as Record<string, unknown> & { t: string };

    if (frame.t === "ping") {
      if (typeof frame.c === "number") {
        Party.send(ws, { t: "pong", c: frame.c, s: Date.now() });
      }
      return;
    }

    const att = attachment(ws);

    if (!att.memberId) {
      if (
        frame.t !== "join" ||
        typeof frame.memberId !== "string" ||
        typeof frame.name !== "string" ||
        typeof frame.secret !== "string" ||
        !SECRET.test(frame.secret) ||
        (frame.create !== undefined && typeof frame.create !== "boolean")
      ) {
        Party.send(ws, { t: "error", code: "badFrame" });
        return;
      }

      const hash = await sha256(frame.secret);
      const state = await this.load();
      const result = join(state, frame as unknown as JoinFrame, hash, Date.now());

      if (result.reply?.t === "welcome") {
        for (const other of this.sockets(frame.memberId)) {
          if (other !== ws) {
            other.serializeAttachment({ ...attachment(other), quiet: true });
            other.close(CLOSE.replaced, "Replaced by a newer connection");
          }
        }
        ws.serializeAttachment({ ...att, memberId: frame.memberId });
      }

      await this.apply(result, ws);
      return;
    }

    if (frame.t === "join" || !ACTIONS.has(frame.t)) {
      Party.send(ws, { t: "error", code: "badFrame" });
      return;
    }
    if (!this.allowAction(att.memberId)) return;

    const state = await this.load();
    if (state === null) {
      ws.close(CLOSE.refused, "noRoom");
      return;
    }

    if (frame.t === "leave") {
      ws.serializeAttachment({ ...att, quiet: true });
    }
    const result = act(state, att.memberId, frame as unknown as ClientFrame, Date.now(), () => crypto.randomUUID());
    await this.apply(result, ws);
    if (frame.t === "leave") {
      ws.close(CLOSE.left, "Left the room");
    }
  }

  /** Marks a member away when their last socket drops unexpectedly. */
  async webSocketClose(ws: WebSocket): Promise<void> {
    const att = attachment(ws);
    if (!att.memberId || att.quiet) return;
    if (this.sockets(att.memberId).some((other) => other !== ws)) return;
    this.rate.delete(att.memberId);
    const state = await this.load();
    if (state === null) return;
    await this.apply(disconnected(state, att.memberId, Date.now()), ws);
  }

  /** Delegates socket errors to the close handler. */
  async webSocketError(ws: WebSocket): Promise<void> {
    await this.webSocketClose(ws);
  }

  /** Runs scheduled expiry for away members and empty rooms. */
  async alarm(): Promise<void> {
    const state = await this.load();
    if (state === null) return;
    await this.apply(expire(state, Date.now()), null);
  }
}
