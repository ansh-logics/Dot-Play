import { describe, expect, it } from "vitest";
import { LIMITS } from "./protocol";
import type { QueueEntry, RoomState } from "./protocol";
import { act, chooseNextHost, cleanAvatar, disconnected, emptyRoom, expire, join, nextWakeAt, validName } from "./roomLogic";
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

describe("profile photos", () => {
  const PHOTO = "https://lh3.googleusercontent.com/a/abc=s176";

  it("keeps an https link to a Google image host", () => {
    expect(cleanAvatar(PHOTO)).toBe(PHOTO);
    expect(cleanAvatar("https://yt3.ggpht.com/abc=s176")).toBe("https://yt3.ggpht.com/abc=s176");
  });

  it("drops anything else", () => {
    expect(cleanAvatar(undefined)).toBeUndefined();
    expect(cleanAvatar(42)).toBeUndefined();
    expect(cleanAvatar("")).toBeUndefined();
    expect(cleanAvatar("not a link")).toBeUndefined();
    expect(cleanAvatar("http://lh3.googleusercontent.com/a")).toBeUndefined();
    expect(cleanAvatar("https://example.com/a.png")).toBeUndefined();
    expect(cleanAvatar("https://googleusercontent.com.example.com/a")).toBeUndefined();
    expect(cleanAvatar("https://evilgoogleusercontent.com/a")).toBeUndefined();
    expect(cleanAvatar("https://user@lh3.googleusercontent.com/a")).toBeUndefined();
    expect(cleanAvatar("https://lh3.googleusercontent.com:8443/a")).toBeUndefined();
    expect(cleanAvatar("javascript:alert(1)")).toBeUndefined();
    expect(cleanAvatar(`https://lh3.googleusercontent.com/${"a".repeat(LIMITS.avatarMax)}`)).toBeUndefined();
  });

  it("a member joins with their photo, and without one has no avatar key", () => {
    const created = join(null, jf(HOST, { create: true, name: "Ansh", avatar: PHOTO }), "h-host", 1000).state!;
    expect(created.members[HOST].avatar).toBe(PHOTO);
    const joined = join(created, jf(BOB, { name: "Bob", avatar: "https://example.com/x.png" }), "h-bob", 2000).state!;
    expect("avatar" in joined.members[BOB]).toBe(false);
  });

  it("coming back replaces the photo, or removes it", () => {
    const withPhoto = join(room(), jf(BOB, { name: "Bob", avatar: PHOTO }), "h-bob", 3000).state!;
    expect(withPhoto.members[BOB].avatar).toBe(PHOTO);
    const without = join(withPhoto, jf(BOB, { name: "Bob" }), "h-bob", 4000).state!;
    expect("avatar" in without.members[BOB]).toBe(false);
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

const DAVE = "d".repeat(16);
const entry = (n: number, duration = 200): QueueEntry => ({ entryId: `e${n}`, videoId: `v${n}`, title: `Song ${n}`, artist: "A", thumb: "", duration });

/** HOST (host), BOB (controller since 3000), CAROL (listener); queue e1 e2 e3, e1 playing at 10 s since t=10000. */
function party(): RoomState {
  return {
    ...emptyRoom(),
    members: {
      [HOST]: { id: HOST, name: "Ansh", role: "host", joinedAt: 1000, online: true },
      [BOB]: { id: BOB, name: "Bob", role: "controller", joinedAt: 2000, controlSince: 3000, online: true },
      [CAROL]: { id: CAROL, name: "Carol", role: "listener", joinedAt: 2500, online: true },
    },
    secretHashes: { [HOST]: "h-host", [BOB]: "h-bob", [CAROL]: "h-c" },
    queue: [entry(1), entry(2), entry(3)],
    current: 0,
    anchor: { entryId: "e1", playing: true, position: 10, at: 10_000 },
    seq: 5,
  };
}
let counter = 0;
const ids = () => `n${++counter}`;
const NOW = 20_000;

describe("act", () => {
  it("listener play → notAllowed", () => {
    const r = party();
    const res = act(r, CAROL, { t: "play", position: 0, at: NOW }, NOW, ids);
    expect(res.reply).toEqual({ t: "error", code: "notAllowed" });
    expect(res.state).toBe(r);
  });

  it("controller can seek, cannot grant", () => {
    const res = act(party(), BOB, { t: "seek", position: 50, at: NOW }, NOW, ids);
    expect(res.state!.anchor).toEqual({ entryId: "e1", playing: true, position: 50, at: NOW });
    expect(res.state!.seq).toBe(6);
    expect(res.broadcast).toMatchObject({ t: "update", seq: 6, by: BOB, kind: "seek" });

    const denied = act(party(), BOB, { t: "grant", memberId: CAROL }, NOW, ids);
    expect(denied.reply).toEqual({ t: "error", code: "notAllowed" });
  });

  it("clamps seek positions", () => {
    const low = act(party(), HOST, { t: "seek", position: -5, at: NOW }, NOW, ids);
    expect(low.state!.anchor!.position).toBe(0);

    const bad = act(party(), HOST, { t: "seek", position: Number.NaN, at: NOW }, NOW, ids);
    expect(bad.reply).toEqual({ t: "error", code: "badFrame" });

    const high = act(party(), HOST, { t: "seek", position: 999, at: NOW }, NOW, ids);
    expect(high.state!.anchor!.position).toBe(200);
  });

  it("client at is clamped into [now-5000, now]", () => {
    const future = act(party(), HOST, { t: "play", position: 10, at: NOW + 9000 }, NOW, ids);
    expect(future.state!.anchor!.at).toBe(NOW);

    const past = act(party(), HOST, { t: "play", position: 10, at: NOW - 60_000 }, NOW, ids);
    expect(past.state!.anchor!.at).toBe(NOW - 5000);
  });

  it("resuming from pause starts a moment ahead, so everyone presses play together", () => {
    const pausedRoom = { ...party(), anchor: { entryId: "e1", playing: false, position: 30, at: 15_000 } };
    const res = act(pausedRoom, HOST, { t: "play", position: 30, at: NOW }, NOW, ids);
    expect(res.state!.anchor).toEqual({ entryId: "e1", playing: true, position: 30, at: NOW + LIMITS.resumeLeadMs });
    expect(res.broadcast).toMatchObject({ t: "update", kind: "play" });
  });

  it("pause stamps now", () => {
    const res = act(party(), HOST, { t: "pause", position: 30 }, NOW, ids);
    expect(res.state!.anchor).toEqual({ entryId: "e1", playing: false, position: 30, at: NOW });
  });

  it("setTrack starts 1.5 s ahead", () => {
    const res = act(
      party(),
      HOST,
      { t: "setTrack", track: { videoId: "new", title: "T", artist: "A", thumb: "", duration: 100 } },
      NOW,
      ids,
    );
    expect(res.state!.queue[1].videoId).toBe("new");
    expect(res.state!.current).toBe(1);
    expect(res.state!.queue).toHaveLength(4);
    expect(res.state!.anchor).toMatchObject({ playing: true, position: 0, at: NOW + 1500 });
    expect(res.state!.anchor!.entryId).toBe(res.state!.queue[1].entryId);
  });

  it("setTrack with bad track → badFrame", () => {
    const res = act(
      party(),
      HOST,
      { t: "setTrack", track: { videoId: "", title: "", artist: "", thumb: "", duration: 0 } },
      NOW,
      ids,
    );
    expect(res.reply).toEqual({ t: "error", code: "badFrame" });
  });

  it("ended for old entry is ignored", () => {
    const r = party();
    const res = act(r, CAROL, { t: "ended", entryId: "e3" }, NOW, ids);
    expect(res.state).toBe(r);
    expect(res.broadcast).toBeUndefined();
  });

  it("ended advances once", () => {
    const res = act(party(), CAROL, { t: "ended", entryId: "e1" }, NOW, ids);
    expect(res.state!.current).toBe(1);
    expect(res.state!.anchor!.entryId).toBe("e2");
    expect(res.broadcast).toMatchObject({ kind: "ended" });

    const second = act(res.state!, BOB, { t: "ended", entryId: "e1" }, NOW, ids);
    expect(second.state).toBe(res.state);
  });

  it("end of queue is stable", () => {
    const end: RoomState = {
      ...party(),
      current: 2,
      anchor: { entryId: "e3", playing: true, position: 150, at: 10_000 },
    };
    const next1 = act(end, HOST, { t: "next" }, NOW, ids);
    expect(next1.state!.anchor).toEqual({ entryId: "e3", playing: false, position: 200, at: NOW });
    expect(next1.state!.current).toBe(2);

    const next2 = act(next1.state!, HOST, { t: "next" }, NOW, ids);
    expect(next2.state).toBe(next1.state);

    const ended = act(next1.state!, CAROL, { t: "ended", entryId: "e3" }, NOW, ids);
    expect(ended.state).toBe(next1.state);

    const added = act(
      next1.state!,
      HOST,
      { t: "queueAdd", tracks: [{ videoId: "x", title: "X", artist: "", thumb: "", duration: 60 }] },
      NOW,
      ids,
    );
    expect(added.state!.queue).toHaveLength(4);
    expect(added.state!.anchor).toEqual(next1.state!.anchor);

    const next3 = act(added.state!, HOST, { t: "next" }, NOW, ids);
    expect(next3.state!.current).toBe(3);
    expect(next3.state!.anchor).toMatchObject({ playing: true, position: 0 });
  });

  it("same song queued twice has two entryIds", () => {
    const track = { videoId: "dup", title: "Dup", artist: "A", thumb: "", duration: 120 };
    const res = act(party(), HOST, { t: "queueAdd", tracks: [track, track] }, NOW, ids);
    const q = res.state!.queue;
    const lastTwo = q.slice(-2);
    expect(lastTwo[0].videoId).toBe("dup");
    expect(lastTwo[1].videoId).toBe("dup");
    expect(lastTwo[0].entryId).not.toBe(lastTwo[1].entryId);
  });

  it("orders simultaneous actions", () => {
    const r1 = act(party(), HOST, { t: "seek", position: 40, at: NOW }, NOW, ids);
    const r2 = act(r1.state!, BOB, { t: "seek", position: 80, at: NOW }, NOW, ids);
    expect(r1.state!.seq).toBe(6);
    expect(r2.state!.seq).toBe(7);
    expect(r2.state!.anchor!.position).toBe(80);
    expect(r1.broadcast).toMatchObject({ by: HOST, seq: 6 });
    expect(r2.broadcast).toMatchObject({ by: BOB, seq: 7 });
  });

  it("queue capped at 200", () => {
    const tracks = Array.from({ length: 250 }, (_, i) => ({
      videoId: `q-${i}`,
      title: `Track ${i}`,
      artist: "A",
      thumb: "",
      duration: 100,
    }));
    const res = act(party(), HOST, { t: "queueAdd", tracks }, NOW, ids);
    expect(res.state!.queue).toHaveLength(200);
  });

  it("queueRemove playing song → badFrame; earlier song shifts current", () => {
    const bad = act(party(), HOST, { t: "queueRemove", entryId: "e1" }, NOW, ids);
    expect(bad.reply).toEqual({ t: "error", code: "badFrame" });

    const r: RoomState = {
      ...party(),
      current: 1,
      anchor: { entryId: "e2", playing: true, position: 0, at: 10_000 },
    };
    const res = act(r, HOST, { t: "queueRemove", entryId: "e1" }, NOW, ids);
    expect(res.state!.current).toBe(0);
    expect(res.state!.queue.map((e) => e.entryId)).toEqual(["e2", "e3"]);
  });

  it("queueMove only moves upcoming", () => {
    const moved = act(party(), HOST, { t: "queueMove", entryId: "e3", toIndex: 1 }, NOW, ids);
    expect(moved.state!.queue.map((e) => e.entryId)).toEqual(["e1", "e3", "e2"]);

    const bad = act(party(), HOST, { t: "queueMove", entryId: "e1", toIndex: 2 }, NOW, ids);
    expect(bad.reply).toEqual({ t: "error", code: "badFrame" });
  });

  it("previous restarts first song", () => {
    const res = act(party(), HOST, { t: "previous" }, NOW, ids);
    expect(res.state!.current).toBe(0);
    expect(res.state!.anchor).toMatchObject({ entryId: "e1", position: 0, at: NOW + 1500 });
  });

  it("grant and revoke", () => {
    const granted = act(party(), HOST, { t: "grant", memberId: CAROL }, NOW, ids);
    expect(granted.state!.members[CAROL].role).toBe("controller");
    expect(granted.state!.members[CAROL].controlSince).toBe(NOW);

    const revoked = act(granted.state!, HOST, { t: "revoke", memberId: BOB }, NOW, ids);
    expect(revoked.state!.members[BOB].role).toBe("listener");
    expect("controlSince" in revoked.state!.members[BOB]).toBe(false);

    const selfGrant = act(party(), HOST, { t: "grant", memberId: HOST }, NOW, ids);
    expect(selfGrant.reply).toEqual({ t: "error", code: "badFrame" });
  });

  it("kick closes and blocks", () => {
    const res = act(party(), HOST, { t: "kick", memberId: CAROL }, NOW, ids);
    expect(res.close).toEqual({ memberId: CAROL, code: "kicked" });
    expect(res.state!.members[CAROL]).toBeUndefined();
    expect(res.state!.secretHashes[CAROL]).toBeUndefined();
    expect(res.state!.kicked).toContain(CAROL);
    expect(res.broadcast).toMatchObject({ kind: "kick" });

    const selfKick = act(party(), HOST, { t: "kick", memberId: HOST }, NOW, ids);
    expect(selfKick.reply).toEqual({ t: "error", code: "badFrame" });
  });

  it("lock twice is a no-op", () => {
    const locked = act(party(), HOST, { t: "lock" }, NOW, ids);
    expect(locked.state!.locked).toBe(true);

    const lockedAgain = act(locked.state!, HOST, { t: "lock" }, NOW, ids);
    expect(lockedAgain.state).toBe(locked.state);

    const denied = act(party(), BOB, { t: "lock" }, NOW, ids);
    expect(denied.reply).toEqual({ t: "error", code: "notAllowed" });
  });

  it("host leave hands over at once", () => {
    const res = act(party(), HOST, { t: "leave" }, NOW, ids);
    expect(res.state!.members[HOST]).toBeUndefined();
    expect(res.state!.members[BOB].role).toBe("host");
    expect("controlSince" in res.state!.members[BOB]).toBe(false);
    expect(res.broadcast).toMatchObject({ kind: "left", by: HOST });
  });

  it("last member leaving marks the room empty", () => {
    const solo: RoomState = { ...party(), members: { [HOST]: party().members[HOST] } };
    const res = act(solo, HOST, { t: "leave" }, NOW, ids);
    expect(res.state!.members).toEqual({});
    expect(res.state!.emptySince).toBe(NOW);
  });

  it("does not mutate the input", () => {
    const r = party();
    const copy = structuredClone(r);
    act(r, HOST, { t: "setTrack", track: { videoId: "m", title: "M", artist: "A", thumb: "", duration: 50 } }, NOW, ids);
    act(r, HOST, { t: "kick", memberId: CAROL }, NOW, ids);
    act(r, HOST, { t: "leave" }, NOW, ids);
    expect(r).toEqual(copy);
  });
});

describe("chooseNextHost", () => {
  it("longest controller wins", () => {
    const r = party();
    const state: RoomState = {
      ...r,
      members: {
        ...r.members,
        [DAVE]: { id: DAVE, name: "Dave", role: "controller", joinedAt: 4000, controlSince: 2000, online: true },
      },
    };
    expect(chooseNextHost(state, HOST)).toBe(DAVE);
  });

  it("no controllers → earliest joiner", () => {
    const r = party();
    const { controlSince: _cs, ...bobListener } = r.members[BOB];
    const state: RoomState = {
      ...r,
      members: {
        ...r.members,
        [BOB]: { ...bobListener, role: "listener" },
      },
    };
    expect(chooseNextHost(state, HOST)).toBe(BOB);
  });

  it("skips offline members", () => {
    const r = party();
    const state: RoomState = {
      ...r,
      members: {
        ...r.members,
        [BOB]: { ...r.members[BOB], online: false },
      },
    };
    expect(chooseNextHost(state, HOST)).toBe(CAROL);
  });

  it("nobody left → null", () => {
    const solo: RoomState = { ...party(), members: { [HOST]: party().members[HOST] } };
    expect(chooseNextHost(solo, HOST)).toBeNull();
  });
});

describe("act hardening", () => {
  it("ignores inherited keys as member ids", () => {
    const r = party();
    expect(act(r, HOST, { t: "grant", memberId: "__proto__" }, NOW, ids).reply).toEqual({ t: "error", code: "badFrame" });
    expect(act(r, HOST, { t: "kick", memberId: "constructor" }, NOW, ids).reply).toEqual({ t: "error", code: "badFrame" });
  });
});

describe("away and expiry", () => {
  it("disconnect marks away", () => {
    const r = party();
    const res = disconnected(r, CAROL, NOW);
    expect(res.state!.members[CAROL]).toMatchObject({ online: false, awaySince: NOW, role: "listener" });
    expect(res.broadcast).toMatchObject({ kind: "away", by: CAROL });

    const again = disconnected(res.state!, CAROL, NOW + 1000);
    expect(again.state).toBe(res.state);

    const unknown = disconnected(r, "e".repeat(16), NOW);
    expect(unknown.state).toBe(r);
  });

  it("host away 29 s keeps host", () => {
    const away = disconnected(party(), HOST, NOW).state!;
    const res = expire(away, NOW + 29_000);
    expect(res.state).toBe(away);
    expect(res.state!.members[HOST].role).toBe("host");
  });

  it("host returning keeps the role", () => {
    const away = disconnected(party(), HOST, NOW).state!;
    const res = join(away, jf(HOST, { name: "Ansh" }), "h-host", NOW + 29_000);
    expect(res.state!.members[HOST]).toMatchObject({ role: "host", online: true });
    expect(res.broadcast).toMatchObject({ kind: "back" });
  });

  it("host away 30 s → longest controller becomes host", () => {
    const away = disconnected(party(), HOST, NOW).state!;
    const res = expire(away, NOW + 30_000);
    expect(res.state!.members[HOST]).toBeUndefined();
    expect(res.state!.members[BOB].role).toBe("host");
    expect(res.broadcast).toMatchObject({ t: "update", by: null, kind: "hostChanged" });
  });

  it("no controllers → earliest joiner", () => {
    const r = party();
    const { controlSince: _cs, ...bobListener } = r.members[BOB];
    const noControllers: RoomState = {
      ...r,
      members: {
        ...r.members,
        [BOB]: { ...bobListener, role: "listener" },
      },
    };
    const away = disconnected(noControllers, HOST, NOW).state!;
    const res = expire(away, NOW + 30_000);
    expect(res.state!.members[BOB].role).toBe("host");
  });

  it("everyone else away still leaves a host", () => {
    const r = party();
    const withOthersAway: RoomState = {
      ...r,
      members: {
        ...r.members,
        [BOB]: { ...r.members[BOB], online: false, awaySince: NOW + 20_000 },
        [CAROL]: { ...r.members[CAROL], online: false, awaySince: NOW + 20_000 },
      },
    };
    const away = disconnected(withOthersAway, HOST, NOW).state!;
    const res = expire(away, NOW + 30_000);
    expect(res.state!.members[HOST]).toBeUndefined();
    expect(res.state!.members[BOB].role).toBe("host");
    expect(res.state!.members[CAROL]).toBeDefined();
  });

  it("away listener removed after 30 s", () => {
    const away = disconnected(party(), CAROL, NOW).state!;
    const res = expire(away, NOW + 30_000);
    expect(res.state!.members[CAROL]).toBeUndefined();
    expect(res.state!.secretHashes[CAROL]).toBeUndefined();
    expect(res.broadcast).toMatchObject({ kind: "left", by: null });
  });

  it("empty room deleted after 10 min", () => {
    const empty: RoomState = { ...emptyRoom(), emptySince: NOW };
    const before = expire(empty, NOW + 599_999);
    expect(before.state).toBe(empty);
    expect(before.deleteRoom).toBeUndefined();

    const atLimit = expire(empty, NOW + 600_000);
    expect(atLimit.deleteRoom).toBe(true);
  });

  it("nextWakeAt picks the earliest timer", () => {
    expect(nextWakeAt(party())).toBeNull();

    const r = party();
    const withAway: RoomState = {
      ...r,
      members: {
        ...r.members,
        [CAROL]: { ...r.members[CAROL], online: false, awaySince: NOW },
        [BOB]: { ...r.members[BOB], online: false, awaySince: NOW - 10_000 },
      },
    };
    expect(nextWakeAt(withAway)).toBe(NOW + 20_000);

    expect(nextWakeAt({ ...emptyRoom(), emptySince: NOW })).toBe(NOW + 600_000);
  });

  it("first joiner of an emptied room becomes host", () => {
    const res = join({ ...emptyRoom(), emptySince: NOW }, jf(CAROL), "h-c", NOW + 1000);
    expect(res.state!.members[CAROL].role).toBe("host");
  });
});

describe("play next and clear", () => {
  const song = { videoId: "nx", title: "N", artist: "", thumb: "", duration: 0 };
  it("queueAdd with next puts songs right after the one playing", () => {
    const r = act(party(), HOST, { t: "queueAdd", tracks: [song], next: true }, NOW, ids).state!;
    expect(r.queue.map((e) => e.videoId)).toEqual(["v1", "nx", "v2", "v3"]);
    expect(r.current).toBe(0);
  });
  it("queueClear removes every upcoming song and keeps history and the current one", () => {
    const start = { ...party(), current: 1, anchor: { entryId: "e2", playing: true, position: 0, at: 10_000 } };
    const r = act(start, BOB, { t: "queueClear" }, NOW, ids);
    expect(r.state!.queue.map((e) => e.entryId)).toEqual(["e1", "e2"]);
    expect(r.broadcast).toMatchObject({ kind: "queueClear", by: BOB });
    expect(act(r.state!, BOB, { t: "queueClear" }, NOW, ids).state).toBe(r.state);
  });
  it("listeners can't clear", () => {
    expect(act(party(), CAROL, { t: "queueClear" }, NOW, ids).reply).toEqual({ t: "error", code: "notAllowed" });
  });
});

describe("who added a song", () => {
  const track = { videoId: "x", title: "X", artist: "", thumb: "", duration: 60 };

  it("queueAdd and setTrack record the member", () => {
    const added = act(party(), BOB, { t: "queueAdd", tracks: [track, track] }, NOW, ids).state!;
    expect(added.queue.slice(-2).map((e) => e.addedBy)).toEqual([BOB, BOB]);
    const played = act(party(), HOST, { t: "setTrack", track }, NOW, ids).state!;
    expect(played.queue[played.current].addedBy).toBe(HOST);
  });

  it("a client can't claim someone else added it", () => {
    const forged = { ...track, addedBy: HOST };
    const added = act(party(), BOB, { t: "queueAdd", tracks: [forged] }, NOW, ids).state!;
    expect(added.queue[added.queue.length - 1].addedBy).toBe(BOB);
  });
});

describe("setTrack part-way in", () => {
  const track = { videoId: "seed", title: "Seed", artist: "A", thumb: "", duration: 0 };
  it("starts playing from a position, a moment ahead", () => {
    const r = act(party(), HOST, { t: "setTrack", track, position: 71.5 }, NOW, ids).state!;
    expect(r.anchor).toMatchObject({ playing: true, position: 71.5, at: NOW + 1500 });
    expect(r.queue[r.current].videoId).toBe("seed");
  });
  it("can start paused on the exact spot", () => {
    const r = act(party(), HOST, { t: "setTrack", track, position: 30, paused: true }, NOW, ids).state!;
    expect(r.anchor).toMatchObject({ playing: false, position: 30, at: NOW });
  });
  it("ignores a bad position", () => {
    const r = act(party(), HOST, { t: "setTrack", track, position: Number.NaN }, NOW, ids).state!;
    expect(r.anchor).toMatchObject({ playing: true, position: 0 });
    expect(act(party(), HOST, { t: "setTrack", track, position: -9 }, NOW, ids).state!.anchor!.position).toBe(0);
  });
});
