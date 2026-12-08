import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { PartyClient } from "./partyClient";
import type { PartyStatus, SocketLike } from "./partyClient";
import type { ErrorCode, PublicState } from "./protocol";

class FakeSocket implements SocketLike {
  static all: FakeSocket[] = [];
  readyState = 0;
  sent: string[] = [];
  onopen: ((ev: unknown) => void) | null = null;
  onmessage: ((ev: { data: unknown }) => void) | null = null;
  onclose: ((ev: { code: number }) => void) | null = null;
  url: string;
  constructor(url: string) {
    this.url = url;
    FakeSocket.all.push(this);
  }
  send(data: string) {
    this.sent.push(data);
  }
  close(code = 1000) {
    this.readyState = 3;
    this.onclose?.({ code });
  }
  open() {
    this.readyState = 1;
    this.onopen?.({});
  }
  receive(frame: unknown) {
    this.onmessage?.({
      data: typeof frame === "string" ? frame : JSON.stringify(frame),
    });
  }
  drop(code = 1006) {
    this.readyState = 3;
    this.onclose?.({ code });
  }
  json() {
    return this.sent.filter((s) => s.startsWith("{")).map((s) => JSON.parse(s));
  }
}

const ROOM_ID = "a".repeat(32);
const MEMBER_ID = "b".repeat(16);
const SECRET = "c".repeat(64);
const WELCOME_STATE: PublicState = {
  members: {},
  queue: [],
  current: -1,
  anchor: null,
  seq: 1,
  locked: false,
};

function welcomeFrame() {
  return { t: "welcome", you: MEMBER_ID, state: WELCOME_STATE, serverTime: 5000 };
}

describe("PartyClient", () => {
  let t = 0;

  function makeClient() {
    return new PartyClient({
      roomId: ROOM_ID,
      memberId: MEMBER_ID,
      secret: SECRET,
      name: "Riya",
      create: true,
      socketFactory: (url) => new FakeSocket(url),
      now: () => t,
    });
  }

  beforeEach(() => {
    t = 0;
    FakeSocket.all = [];
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it("sends join then 6 pings", () => {
    const client = makeClient();
    client.connect();
    const sock = FakeSocket.all[0];
    expect(sock.url.endsWith(`/party/${ROOM_ID}`)).toBe(true);

    sock.open();
    expect(sock.json()[0]).toEqual({
      t: "join",
      memberId: MEMBER_ID,
      secret: SECRET,
      name: "Riya",
      create: true,
    });

    sock.receive(welcomeFrame());
    expect(client.status).toBe("syncing");

    vi.advanceTimersByTime(500);
    const pings = sock.json().filter((f) => f.t === "ping");
    expect(pings).toHaveLength(6);
  });

  it("becomes live after 6 pongs and serverNow uses lowest-RTT offset", () => {
    const client = makeClient();
    client.connect();
    const sock = FakeSocket.all[0];
    sock.open();
    sock.receive(welcomeFrame());
    vi.advanceTimersByTime(500);

    const samples: Array<[number, number]> = [
      [80, 9000],
      [40, 9000],
      [120, 9000],
      [20, 5010],
      [60, 9000],
      [90, 9000],
    ];
    for (let i = 0; i < samples.length; i++) {
      const [rtt, s] = samples[i];
      t = rtt;
      sock.receive({ t: "pong", c: 0, s });
      if (i < 5) {
        expect(client.status).toBe("syncing");
      } else {
        expect(client.status).toBe("live");
      }
    }

    t = 1000;
    expect(client.serverNow()).toBe(6000);
  });

  it("reconnects never create", () => {
    const client = makeClient();
    client.connect();
    FakeSocket.all[0].open();
    FakeSocket.all[0].receive(welcomeFrame());

    FakeSocket.all[0].drop();
    vi.advanceTimersByTime(1000);
    expect(FakeSocket.all).toHaveLength(2);
    FakeSocket.all[1].open();
    expect(FakeSocket.all[1].json()[0].create).toBe(false);
  });

  it("resamples on every reconnect while keeping old offset", () => {
    const client = makeClient();
    client.connect();
    const sock0 = FakeSocket.all[0];
    sock0.open();
    sock0.receive(welcomeFrame());
    vi.advanceTimersByTime(500);

    for (let i = 0; i < 6; i++) {
      t = 20;
      sock0.receive({ t: "pong", c: 0, s: 5010 });
    }
    expect(client.status).toBe("live");

    sock0.drop();
    expect(client.status).toBe("reconnecting");

    vi.advanceTimersByTime(1000);
    const sock1 = FakeSocket.all[1];
    sock1.open();
    sock1.receive(welcomeFrame());
    expect(client.status).toBe("syncing");
    expect(client.serverNow()).not.toBeNull();
  });

  it("uses backoff 1,2,4,8,15,15 seconds", () => {
    const client = makeClient();
    const createdAt: number[] = [];

    client.connect();
    createdAt.push(Date.now());

    for (let i = 0; i < 6; i++) {
      FakeSocket.all[FakeSocket.all.length - 1].drop();
      vi.advanceTimersToNextTimer();
      createdAt.push(Date.now());
    }

    const gaps = createdAt.slice(1).map((time, idx) => time - createdAt[idx]);
    expect(gaps).toEqual([1000, 2000, 4000, 8000, 15000, 15000]);
  });

  it("stops reconnecting on terminal error", () => {
    const client = makeClient();
    const errors: ErrorCode[] = [];
    client.onError((code) => errors.push(code));

    client.connect();
    FakeSocket.all[0].open();
    FakeSocket.all[0].receive({ t: "error", code: "locked" });
    FakeSocket.all[0].drop(4002);

    expect(client.status).toBe("closed");
    expect(errors).toEqual(["locked"]);

    vi.advanceTimersByTime(60_000);
    expect(FakeSocket.all).toHaveLength(1);
  });

  it("stops reconnecting when removed (4001)", () => {
    const client = makeClient();
    client.connect();
    FakeSocket.all[0].open();
    FakeSocket.all[0].receive(welcomeFrame());
    FakeSocket.all[0].drop(4001);

    expect(client.status).toBe("closed");
    vi.advanceTimersByTime(60_000);
    expect(FakeSocket.all).toHaveLength(1);
  });

  it("leave sends leave and stops reconnecting", () => {
    const client = makeClient();
    client.connect();
    const sock = FakeSocket.all[0];
    sock.open();
    sock.receive(welcomeFrame());

    client.leave();
    const frames = sock.json();
    expect(frames[frames.length - 1]).toEqual({ t: "leave" });
    expect(client.status).toBe("closed");

    sock.drop(1000);
    vi.advanceTimersByTime(60_000);
    expect(FakeSocket.all).toHaveLength(1);
  });

  it("send returns false while disconnected and true when open", () => {
    const client = makeClient();
    client.connect();
    expect(client.send({ t: "next" })).toBe(false);
    FakeSocket.all[0].open();
    expect(client.send({ t: "next" })).toBe(true);
  });

  it("sends plain-text keepalive ping", () => {
    const client = makeClient();
    client.connect();
    const sock = FakeSocket.all[0];
    sock.open();

    vi.advanceTimersByTime(20_000);
    expect(sock.sent).toContain("ping");
  });

  it("unsubscribes status listeners", () => {
    const client = makeClient();
    const seen: PartyStatus[] = [];
    const unsub = client.onStatus((s) => seen.push(s));

    client.connect();
    FakeSocket.all[0].open();
    FakeSocket.all[0].receive(welcomeFrame());
    expect(seen).toEqual(["syncing"]);

    unsub();
    FakeSocket.all[0].drop();
    expect(seen).toEqual(["syncing"]);
  });
});
