import { bestOffset, sampleFrom } from "./clockSync";
import type { Sample } from "./clockSync";
import type { ClientFrame, ErrorCode, PublicState, ServerFrame, UpdateKind } from "./protocol";
import { partySocketUrl } from "./identity";

/** Connection lifecycle status of a {@link PartyClient}. */
export type PartyStatus = "connecting" | "syncing" | "live" | "reconnecting" | "closed";

/** The part of a WebSocket the client uses (so tests can pass a fake). */
export interface SocketLike {
  readonly readyState: number;
  send(data: string): void;
  close(code?: number, reason?: string): void;
  onopen: ((ev: unknown) => void) | null;
  onmessage: ((ev: { data: unknown }) => void) | null;
  onclose: ((ev: { code: number }) => void) | null;
}

/** Configuration for creating a {@link PartyClient}. */
export interface PartyClientOptions {
  roomId: string;
  memberId: string;
  secret: string;
  name: string;
  /** Link to this member's profile photo, when signed in. */
  avatar?: string;
  /** True only when this app is creating the room; reconnects never create. */
  create: boolean;
  socketFactory?: (url: string) => SocketLike;
  now?: () => number;
}

/** Errors after which reconnecting can't help. */
export const TERMINAL_ERRORS: ReadonlySet<ErrorCode> = new Set<ErrorCode>([
  "full",
  "badSecret",
  "kicked",
  "noRoom",
  "locked",
  "badName",
]);

/** Waits between reconnect attempts, in ms; the last repeats. */
export const BACKOFF_MS = [1000, 2000, 4000, 8000, 15000] as const;

/** Number of clock-sync samples collected after each welcome. */
export const SYNC_SAMPLES = 6;

/** Spacing in ms between initial clock-sync pings. */
export const SYNC_SPACING_MS = 100;

/** Interval in ms between periodic clock-resync pings. Each one wakes the room on the relay
 *  (the plain-text keepalive doesn't), and clocks drift by well under 0.1 s in this time, so
 *  it is kept rare: the room sleeps between events and uses far less of the relay's free plan. */
export const RESYNC_EVERY_MS = 300_000;

/** Interval in ms between plain-text keepalive pings. */
export const KEEPALIVE_EVERY_MS = 20_000;

const CLOSE_REPLACED = 4000;
const CLOSE_REMOVED = 4001;
const CLOSE_REFUSED = 4002;

/** WebSocket client for a Listen Together party room with clock sync and backoff reconnects. */
export class PartyClient {
  private readonly options: PartyClientOptions;
  private readonly socketFactory: (url: string) => SocketLike;
  private readonly now: () => number;

  private currentStatus: PartyStatus = "connecting";
  private stopped = false;
  private createNext: boolean;
  private attempt = 0;

  private socket: SocketLike | null = null;
  private samples: Sample[] = [];
  private offset: number | null = null;
  private pongsSinceWelcome = 0;

  private keepaliveTimer: ReturnType<typeof setInterval> | null = null;
  private resyncTimer: ReturnType<typeof setInterval> | null = null;
  private syncTimers: Array<ReturnType<typeof setTimeout>> = [];
  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;

  private readonly stateListeners = new Set<
    (state: PublicState, kind: UpdateKind | "welcome", by: string | null) => void
  >();
  private readonly statusListeners = new Set<(status: PartyStatus) => void>();
  private readonly errorListeners = new Set<(code: ErrorCode) => void>();

  constructor(options: PartyClientOptions) {
    this.options = options;
    this.createNext = options.create;
    this.socketFactory =
      options.socketFactory ?? ((url) => new WebSocket(url) as unknown as SocketLike);
    this.now = options.now ?? (() => performance.now());
  }

  /** Current connection status. */
  get status(): PartyStatus {
    return this.currentStatus;
  }

  /** Open the WebSocket connection unless the client has been permanently stopped. */
  connect(): void {
    if (this.stopped) {
      return;
    }
    if (this.currentStatus !== "reconnecting") {
      this.setStatus("connecting");
    }

    const socket = this.socketFactory(partySocketUrl(this.options.roomId));
    this.socket = socket;

    socket.onopen = () => {
      socket.send(
        JSON.stringify({
          t: "join",
          memberId: this.options.memberId,
          secret: this.options.secret,
          name: this.options.name,
          avatar: this.options.avatar,
          create: this.createNext,
        }),
      );
      if (this.keepaliveTimer !== null) {
        clearInterval(this.keepaliveTimer);
      }
      this.keepaliveTimer = setInterval(() => {
        socket.send("ping");
      }, KEEPALIVE_EVERY_MS);
    };

    socket.onmessage = (ev) => {
      if (typeof ev.data !== "string" || ev.data === "pong") {
        return;
      }
      let frame: ServerFrame;
      try {
        frame = JSON.parse(ev.data) as ServerFrame;
      } catch {
        return;
      }
      if (!frame || typeof frame !== "object") {
        return;
      }

      switch (frame.t) {
        case "welcome": {
          this.createNext = false;
          this.attempt = 0;
          this.samples = [];
          this.pongsSinceWelcome = 0;
          this.clearSyncTimers();
          this.setStatus("syncing");

          for (let i = 0; i < SYNC_SAMPLES; i++) {
            const timer = setTimeout(() => {
              this.sendPing(socket);
            }, i * SYNC_SPACING_MS);
            this.syncTimers.push(timer);
          }

          this.resyncTimer = setInterval(() => {
            this.sendPing(socket);
          }, RESYNC_EVERY_MS);

          for (const listener of this.stateListeners) {
            listener(frame.state, "welcome", null);
          }
          break;
        }
        case "pong": {
          if (typeof frame.c === "number" && typeof frame.s === "number") {
            this.samples.push(sampleFrom(frame.c, frame.s, this.now()));
            if (this.samples.length > SYNC_SAMPLES) {
              this.samples.splice(0, this.samples.length - SYNC_SAMPLES);
            }
            this.offset = bestOffset(this.samples);
            this.pongsSinceWelcome++;
            if (this.pongsSinceWelcome >= SYNC_SAMPLES && this.currentStatus === "syncing") {
              this.setStatus("live");
            }
          }
          break;
        }
        case "update": {
          for (const listener of this.stateListeners) {
            listener(frame.state, frame.kind, frame.by);
          }
          break;
        }
        case "error": {
          for (const listener of this.errorListeners) {
            listener(frame.code);
          }
          if (TERMINAL_ERRORS.has(frame.code)) {
            this.stopped = true;
          }
          break;
        }
      }
    };

    socket.onclose = ({ code }) => {
      this.clearConnectionTimers();
      if (this.socket === socket) {
        this.socket = null;
      }

      if (
        this.stopped ||
        code === CLOSE_REPLACED ||
        code === CLOSE_REMOVED ||
        code === CLOSE_REFUSED
      ) {
        this.stopped = true;
        this.setStatus("closed");
        return;
      }

      this.setStatus("reconnecting");
      const waitMs = BACKOFF_MS[Math.min(this.attempt, BACKOFF_MS.length - 1)];
      this.attempt++;
      this.reconnectTimer = setTimeout(() => {
        this.reconnectTimer = null;
        this.connect();
      }, waitMs);
    };
  }

  /** Sends an action; false when not connected (the action is dropped). */
  send(frame: Exclude<ClientFrame, { t: "join" | "ping" }>): boolean {
    if (this.socket && this.socket.readyState === 1) {
      this.socket.send(JSON.stringify(frame));
      return true;
    }
    return false;
  }

  /** Leaves the room on purpose: tells the server, stops reconnecting. */
  leave(): void {
    this.stopped = true;
    this.clearReconnectTimer();
    if (this.socket && this.socket.readyState === 1) {
      this.socket.send(JSON.stringify({ t: "leave" }));
    }
    this.setStatus("closed");
  }

  /** Closes without leaving (app shutting down): the seat is kept for the grace period. */
  dispose(): void {
    this.stopped = true;
    this.clearReconnectTimer();
    this.clearConnectionTimers();
    this.socket?.close(1000);
    this.socket = null;
    this.setStatus("closed");
  }

  /** The server's clock now (ms), or null until the first clock sample arrives. */
  serverNow(): number | null {
    return this.offset === null ? null : this.now() + this.offset;
  }

  /** Subscribe to room state welcomes and updates; returns an unsubscribe function. */
  onState(
    listener: (state: PublicState, kind: UpdateKind | "welcome", by: string | null) => void,
  ): () => void {
    this.stateListeners.add(listener);
    return () => {
      this.stateListeners.delete(listener);
    };
  }

  /** Subscribe to connection status changes; returns an unsubscribe function. */
  onStatus(listener: (status: PartyStatus) => void): () => void {
    this.statusListeners.add(listener);
    return () => {
      this.statusListeners.delete(listener);
    };
  }

  /** Subscribe to server error codes; returns an unsubscribe function. */
  onError(listener: (code: ErrorCode) => void): () => void {
    this.errorListeners.add(listener);
    return () => {
      this.errorListeners.delete(listener);
    };
  }

  private setStatus(status: PartyStatus): void {
    if (this.currentStatus === status) {
      return;
    }
    this.currentStatus = status;
    for (const listener of this.statusListeners) {
      listener(status);
    }
  }

  private sendPing(socket: SocketLike): void {
    if (this.socket === socket && socket.readyState === 1) {
      socket.send(JSON.stringify({ t: "ping", c: this.now() }));
    }
  }

  private clearSyncTimers(): void {
    for (const timer of this.syncTimers) {
      clearTimeout(timer);
    }
    this.syncTimers = [];
    if (this.resyncTimer !== null) {
      clearInterval(this.resyncTimer);
      this.resyncTimer = null;
    }
  }

  private clearConnectionTimers(): void {
    if (this.keepaliveTimer !== null) {
      clearInterval(this.keepaliveTimer);
      this.keepaliveTimer = null;
    }
    this.clearSyncTimers();
  }

  private clearReconnectTimer(): void {
    if (this.reconnectTimer !== null) {
      clearTimeout(this.reconnectTimer);
      this.reconnectTimer = null;
    }
  }
}
