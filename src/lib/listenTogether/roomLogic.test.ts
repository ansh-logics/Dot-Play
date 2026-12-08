import { describe, expect, it } from "vitest";
import { LIMITS } from "./protocol";
import type { RoomState } from "./protocol";
import { emptyRoom, join, validName } from "./roomLogic";
import type { JoinFrame } from "./roomLogic";

const HOST = "a".repeat(16);
const BOB = "b".repeat(16);
const CAROL = "c".repeat(16);
const jf = (memberId: string, over: Partial<JoinFrame> = {}): JoinFrame => ({
  t: "join",
  memberId,
  secret: "unused",
  name: "Name",
  ...over,
});

/** A room created by HOST at t=1000 (hash "h-host") with BOB joined at t=2000 (hash "h-bob"). */
function room(): RoomState {
  const created = join(null, jf(HOST, { create: true, name: "Ansh" }), "h-host", 1000).state!;
  return join(created, jf(BOB, { name: "Bob" }), "h-bob", 2000).state!;
}

describe("emptyRoom", () => {
  it("returns an empty initial room state", () => {
    expect(emptyRoom()).toEqual({
      members: {},
      secretHashes: {},
      queue: [],
      current: -1,
      anchor: null,
      seq: 0,
      locked: false,
      kicked: [],
    });
  });
});

describe("join", () => {
  it("join without create to missing room → noRoom", () => {
    const res = join(null, jf(HOST), "h", 1);
    expect(res.state).toBeNull();
    expect(res.reply).toEqual({ t: "error", code: "noRoom" });
  });

  it("create makes host", () => {
    const res = join(null, jf(HOST, { create: true, name: "Ansh" }), "h-host", 1000);
    expect(res.state!.members[HOST]).toEqual({
      id: HOST,
      name: "Ansh",
      role: "host",
      joinedAt: 1000,
      online: true,
    });
    expect(res.state!.secretHashes[HOST]).toBe("h-host");
    expect(res.state!.seq).toBe(1);
    if (res.reply?.t !== "welcome") throw new Error("expected welcome");
    expect(res.reply.you).toBe(HOST);
    expect(res.reply.serverTime).toBe(1000);
    expect(res.broadcast).toMatchObject({
      t: "update",
      seq: 1,
      by: HOST,
      kind: "joined",
    });
  });

  it("second member is listener and broadcast joined", () => {
    const created = join(null, jf(HOST, { create: true, name: "Ansh" }), "h-host", 1000).state!;
    const res = join(created, jf(BOB, { name: "Bob" }), "h-bob", 2000);
    expect(res.state!.members[BOB].role).toBe("listener");
    expect(res.state!.seq).toBe(2);
    expect(res.broadcast).toMatchObject({ kind: "joined", by: BOB, seq: 2 });
  });

  it("welcome never contains secrets", () => {
    const created = join(null, jf(HOST, { create: true, name: "Ansh" }), "h-host", 1000).state!;
    const res = join(created, jf(BOB, { name: "Bob" }), "h-bob", 2000);
    if (res.reply?.t !== "welcome") throw new Error("expected welcome");
    expect("secretHashes" in res.reply.state).toBe(false);
    expect("kicked" in res.reply.state).toBe(false);
  });

  it("16th member → full", () => {
    let r = room();
    for (let i = 1; i <= 13; i++) {
      const id = i.toString(16).padStart(16, "0");
      r = join(r, jf(id), `h-${i}`, 2000 + i).state!;
    }
    expect(Object.keys(r.members).length).toBe(LIMITS.members);
    const res = join(r, jf("f".repeat(16)), "h-f", 3000);
    expect(res.reply).toEqual({ t: "error", code: "full" });
    expect(res.state).toBe(r);
  });

  it("wrong secret → badSecret", () => {
    expect(join(room(), jf(BOB), "wrong", 3000).reply).toEqual({
      t: "error",
      code: "badSecret",
    });
  });

  it("reconnect keeps role", () => {
    const r = room();
    const away: RoomState = {
      ...r,
      members: {
        ...r.members,
        [BOB]: { ...r.members[BOB], online: false, awaySince: 2500 },
      },
    };
    const res = join(away, jf(BOB, { name: "Bobby" }), "h-bob", 3000);
    const member = res.state!.members[BOB];
    expect(member.role).toBe("listener");
    expect(member.joinedAt).toBe(2000);
    expect(member.online).toBe(true);
    expect(member.name).toBe("Bobby");
    expect("awaySince" in member).toBe(false);
    expect(res.broadcast).toMatchObject({ kind: "back", by: BOB });
  });

  it("locked room refuses new id but admits returning id", () => {
    const r: RoomState = { ...room(), locked: true };
    expect(join(r, jf(CAROL), "h-c", 3000).reply).toEqual({ t: "error", code: "locked" });
    expect(join(r, jf(BOB), "h-bob", 3000).reply?.t).toBe("welcome");
  });

  it("kicked id refused even when unlocked", () => {
    const r: RoomState = { ...room(), kicked: [CAROL] };
    expect(join(r, jf(CAROL), "h-c", 3000).reply).toEqual({ t: "error", code: "kicked" });
  });

  it("expired member cannot rejoin a locked room", () => {
    const r = room();
    const { [BOB]: _m, ...members } = r.members;
    const { [BOB]: _s, ...secretHashes } = r.secretHashes;
    const expired: RoomState = { ...r, members, secretHashes, locked: true };
    expect(join(expired, jf(BOB), "h-bob", 9000).reply).toEqual({
      t: "error",
      code: "locked",
    });
  });

  it("joining clears emptySince", () => {
    const res = join({ ...room(), emptySince: 5 }, jf(CAROL), "h-c", 3000);
    expect("emptySince" in res.state!).toBe(false);
  });

  it("does not mutate the input", () => {
    const r = room();
    const copy = structuredClone(r);
    join(r, jf(CAROL), "h-c", 3000);
    expect(r).toEqual(copy);
  });

  it("bad member id → badFrame", () => {
    expect(join(room(), jf("XYZ"), "h", 3000).reply).toEqual({
      t: "error",
      code: "badFrame",
    });
  });
});

describe("validName", () => {
  it("validates and trims display names", () => {
    expect(validName("   ")).toBeNull();
    expect(validName("x".repeat(33))).toBeNull();
    expect(validName("x".repeat(32))).toBe("x".repeat(32));
    expect(validName("  Riya ")).toBe("Riya");
    expect(validName("🎧".repeat(32))).not.toBeNull();
  });
});
