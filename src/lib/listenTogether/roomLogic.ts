import { LIMITS, publicState } from "./protocol";
import type { Anchor, ClientFrame, ErrorCode, Member, QueueEntry, RoomState, ServerFrame, Track, UpdateKind } from "./protocol";

/** What the room does after one event: the new state, a frame for the sender, a frame for everyone,
 *  a member to disconnect, and whether to delete the room. `state` is null only while no room exists. */
export interface Result {
  state: RoomState | null;
  reply?: ServerFrame;
  broadcast?: ServerFrame;
  close?: { memberId: string; code: ErrorCode };
  deleteRoom?: boolean;
}

/** Client frame sent to create or join a room. */
export type JoinFrame = Extract<ClientFrame, { t: "join" }>;

/** Valid format for a client-generated member ID (16-64 lowercase hex chars). */
export const MEMBER_ID = /^[a-f0-9]{16,64}$/;

function refuse(state: RoomState | null, code: ErrorCode): Result {
  return { state, reply: { t: "error", code } };
}

function finish(updated: RoomState, by: string, kind: UpdateKind, now: number): Result {
  const next: RoomState = { ...updated, seq: updated.seq + 1 };
  return {
    state: next,
    reply: { t: "welcome", you: by, state: publicState(next), serverTime: now },
    broadcast: { t: "update", seq: next.seq, by, kind, state: publicState(next) },
  };
}

/** Creates a fresh, empty room state with no members or queue entries. */
export function emptyRoom(): RoomState {
  return {
    members: {},
    secretHashes: {},
    queue: [],
    current: -1,
    anchor: null,
    seq: 0,
    locked: false,
    kicked: [],
  };
}

/** Trims and validates a display name, returning null if empty or over the character limit. */
export function validName(name: string): string | null {
  const trimmed = name.trim();
  const len = [...trimmed].length;
  if (len === 0 || len > LIMITS.nameMax) return null;
  return trimmed;
}

/** The only places a profile photo may come from: Google's image hosts, which YouTube Music uses. */
const AVATAR_HOSTS = [".googleusercontent.com", ".ggpht.com"];

/** A member's profile-photo link, kept only if it is an https link to a Google image host.
 *  Every app in the room loads this link, so anything else is dropped. */
export function cleanAvatar(raw: unknown): string | undefined {
  if (typeof raw !== "string" || raw.length === 0 || raw.length > LIMITS.avatarMax) return undefined;
  let url: URL;
  try {
    url = new URL(raw);
  } catch {
    return undefined;
  }
  if (url.protocol !== "https:" || url.username !== "" || url.password !== "" || url.port !== "") return undefined;
  if (!AVATAR_HOSTS.some((host) => url.hostname.endsWith(host))) return undefined;
  return url.href;
}

/** Processes a join frame to create a room, admit a new member, or reconnect an existing member. */
export function join(state: RoomState | null, frame: JoinFrame, secretHash: string, now: number): Result {
  if (!MEMBER_ID.test(frame.memberId)) return refuse(state, "badFrame");
  if (state === null && !frame.create) return refuse(null, "noRoom");

  const name = validName(frame.name);
  if (name === null) return refuse(state, "badName");
  const avatar = cleanAvatar(frame.avatar);
  const photo = avatar ? { avatar } : {};

  if (state === null) {
    const base = emptyRoom();
    const host: Member = {
      id: frame.memberId,
      name,
      ...photo,
      role: "host",
      joinedAt: now,
      online: true,
    };
    const updated: RoomState = {
      ...base,
      members: { [frame.memberId]: host },
      secretHashes: { [frame.memberId]: secretHash },
    };
    return finish(updated, frame.memberId, "joined", now);
  }

  if (state.kicked.includes(frame.memberId)) return refuse(state, "kicked");

  const existing = state.members[frame.memberId];
  if (existing) {
    if (state.secretHashes[frame.memberId] !== secretHash) return refuse(state, "badSecret");
    const { awaySince: _away, avatar: _oldAvatar, ...restMember } = existing;
    const reclaimed: Member = { ...restMember, name, ...photo, online: true };
    const updated: RoomState = {
      ...state,
      members: { ...state.members, [frame.memberId]: reclaimed },
    };
    return finish(updated, frame.memberId, "back", now);
  }

  if (state.locked) return refuse(state, "locked");
  if (Object.keys(state.members).length >= LIMITS.members) return refuse(state, "full");

  const role = Object.keys(state.members).length === 0 ? "host" : "listener";
  const listener: Member = {
    id: frame.memberId,
    name,
    ...photo,
    role,
    joinedAt: now,
    online: true,
  };
  const { emptySince: _empty, ...restState } = state;
  const updated: RoomState = {
    ...restState,
    members: { ...state.members, [frame.memberId]: listener },
    secretHashes: { ...state.secretHashes, [frame.memberId]: secretHash },
  };
  return finish(updated, frame.memberId, "joined", now);
}

const CONTROL = new Set([
  "play",
  "pause",
  "seek",
  "setTrack",
  "queueAdd",
  "queueRemove",
  "queueClear",
  "queueMove",
  "next",
  "previous",
  "playEntry",
]);
const HOST_ONLY = new Set(["grant", "revoke", "kick", "lock", "unlock"]);

const isNum = (x: unknown): x is number => typeof x === "number" && Number.isFinite(x);
const isStr = (x: unknown): x is string => typeof x === "string";

/** The member with this id, only if it is a real member (never an inherited key like "__proto__"). */
const memberOf = (state: RoomState, id: unknown): Member | undefined =>
  isStr(id) && Object.hasOwn(state.members, id) ? state.members[id] : undefined;

/** Silent no-op: nothing changes and nothing is sent. */
const same = (state: RoomState): Result => ({ state });

/** Commits an accepted action: bumps seq and tells everyone who did what. */
function commit(updated: RoomState, by: string | null, kind: UpdateKind): Result {
  const next: RoomState = { ...updated, seq: updated.seq + 1 };
  return { state: next, broadcast: { t: "update", seq: next.seq, by, kind, state: publicState(next) } };
}

/** A track from a client, cleaned; null if it has no usable videoId. */
function cleanTrack(raw: unknown): Track | null {
  if (typeof raw !== "object" || raw === null) return null;
  const r = raw as Record<string, unknown>;
  if (!isStr(r.videoId) || r.videoId.length < 1 || r.videoId.length > 64) return null;
  return {
    videoId: r.videoId,
    title: isStr(r.title) ? r.title.slice(0, 300) : "",
    artist: isStr(r.artist) ? r.artist.slice(0, 300) : "",
    thumb: isStr(r.thumb) ? r.thumb.slice(0, 1000) : "",
    duration: isNum(r.duration) && r.duration >= 0 ? r.duration : 0,
  };
}

/** Length (s) of the song playing; 0 when unknown or nothing is playing. */
function currentDuration(state: RoomState): number {
  return state.queue[state.current]?.duration ?? 0;
}

/** Keeps a position inside the song: never below 0, never past a known duration. */
function clampPosition(position: number, duration: number): number {
  return Math.max(0, duration > 0 ? Math.min(position, duration) : position);
}

/** Keeps a client's `at` between 5 s ago and now. */
function clampAt(at: number, now: number): number {
  return Math.min(now, Math.max(now - LIMITS.pastAtMs, at));
}

/** Makes `index` the song playing, starting from 0 a moment ahead so everyone starts together. */
function startEntry(state: RoomState, index: number, now: number): RoomState {
  return {
    ...state,
    current: index,
    anchor: {
      entryId: state.queue[index].entryId,
      playing: true,
      position: 0,
      at: now + LIMITS.songChangeLeadMs,
    },
  };
}

/** Moves to the next song, or at the end of the queue stays on the last song, paused at its end.
 *  Returns null when there is nothing to move to and nothing playing. */
function advance(state: RoomState, now: number): RoomState | null {
  if (state.current + 1 < state.queue.length) return startEntry(state, state.current + 1, now);
  if (state.anchor) {
    // Already stopped at the end: nothing to change.
    if (!state.anchor.playing && state.anchor.position === currentDuration(state)) return null;
    return {
      ...state,
      anchor: {
        entryId: state.anchor.entryId,
        playing: false,
        position: currentDuration(state),
        at: now,
      },
    };
  }
  return null;
}

/** Picks who becomes host when `leavingId` goes: the online controller holding control longest,
 *  else the online member who joined earliest, else null. */
export function chooseNextHost(state: RoomState, leavingId: string): string | null {
  const candidates = Object.values(state.members).filter((m) => m.id !== leavingId && m.online === true);
  if (candidates.length === 0) return null;

  const controllers = candidates.filter((m) => m.role === "controller");
  if (controllers.length > 0) {
    let best = controllers[0];
    for (let i = 1; i < controllers.length; i++) {
      if ((controllers[i].controlSince ?? Infinity) < (best.controlSince ?? Infinity)) {
        best = controllers[i];
      }
    }
    return best.id;
  }

  let best = candidates[0];
  for (let i = 1; i < candidates.length; i++) {
    if (candidates[i].joinedAt < best.joinedAt) {
      best = candidates[i];
    }
  }
  return best.id;
}

/** Takes a member out; hands the host role on if they held it; marks the room empty if nobody is left. */
function removeMember(state: RoomState, memberId: string, now: number): RoomState {
  const { [memberId]: removed, ...members } = state.members;
  const { [memberId]: _secret, ...secretHashes } = state.secretHashes;

  if (removed?.role === "host") {
    let nextHost = chooseNextHost(state, memberId);
    if (nextHost === null) {
      const remaining = Object.values(members);
      if (remaining.length > 0) {
        let earliest = remaining[0];
        for (let i = 1; i < remaining.length; i++) {
          if (remaining[i].joinedAt < earliest.joinedAt) {
            earliest = remaining[i];
          }
        }
        nextHost = earliest.id;
      }
    }
    if (nextHost !== null) {
      const { controlSince: _cs, ...restHost } = members[nextHost];
      members[nextHost] = { ...restHost, role: "host" };
    }
  }

  const updated: RoomState = { ...state, members, secretHashes };
  if (Object.keys(members).length === 0) {
    return { ...updated, emptySince: now };
  }
  return updated;
}

/** Applies one action from a member already in the room. `newEntryId` makes a unique queue entry id. */
export function act(state: RoomState, memberId: string, frame: ClientFrame, now: number, newEntryId: () => string): Result {
  const member = state.members[memberId];
  if (!member) return refuse(state, "notAllowed");
  if (frame.t === "join" || frame.t === "ping") return refuse(state, "badFrame");
  if (CONTROL.has(frame.t) && member.role === "listener") return refuse(state, "notAllowed");
  if (HOST_ONLY.has(frame.t) && member.role !== "host") return refuse(state, "notAllowed");

  switch (frame.t) {
    case "play": {
      if (!state.anchor || !isNum(frame.position) || !isNum(frame.at)) return refuse(state, "badFrame");
      const anchor: Anchor = {
        entryId: state.anchor.entryId,
        playing: true,
        position: clampPosition(frame.position, currentDuration(state)),
        // From pause, everyone is waiting on the same spot: start them together a moment
        // from now. (Already playing: nothing to wait for, keep the sender's time.)
        at: state.anchor.playing ? clampAt(frame.at, now) : now + LIMITS.resumeLeadMs,
      };
      return commit({ ...state, anchor }, memberId, "play");
    }
    case "pause": {
      if (!state.anchor || !isNum(frame.position)) return refuse(state, "badFrame");
      const anchor: Anchor = {
        entryId: state.anchor.entryId,
        playing: false,
        position: clampPosition(frame.position, currentDuration(state)),
        at: now,
      };
      return commit({ ...state, anchor }, memberId, "pause");
    }
    case "seek": {
      if (!state.anchor || !isNum(frame.position) || !isNum(frame.at)) return refuse(state, "badFrame");
      const anchor: Anchor = {
        entryId: state.anchor.entryId,
        playing: state.anchor.playing,
        position: clampPosition(frame.position, currentDuration(state)),
        at: state.anchor.playing ? clampAt(frame.at, now) : now,
      };
      return commit({ ...state, anchor }, memberId, "seek");
    }
    case "setTrack": {
      const track = cleanTrack(frame.track);
      if (!track) return refuse(state, "badFrame");
      let s = state;
      if (s.queue.length >= LIMITS.queue) {
        if (s.current > 0) {
          s = { ...s, queue: s.queue.slice(1), current: s.current - 1 };
        } else {
          return refuse(state, "badFrame");
        }
      }
      const insertAt = s.current + 1;
      const entry: QueueEntry = { ...track, entryId: newEntryId(), addedBy: memberId };
      const queue = [...s.queue.slice(0, insertAt), entry, ...s.queue.slice(insertAt)];
      const started = startEntry({ ...s, queue }, insertAt, now);
      // Part-way in, or paused: the song the host already had on when the room began.
      const position = isNum(frame.position) ? clampPosition(frame.position, track.duration) : 0;
      const anchor: Anchor =
        frame.paused === true
          ? { entryId: entry.entryId, playing: false, position, at: now }
          : { entryId: entry.entryId, playing: true, position, at: now + LIMITS.songChangeLeadMs };
      return commit({ ...started, anchor }, memberId, "setTrack");
    }
    case "queueAdd": {
      if (!Array.isArray(frame.tracks)) return refuse(state, "badFrame");
      const space = Math.max(0, LIMITS.queue - state.queue.length);
      if (space === 0) return same(state);
      const valid: QueueEntry[] = [];
      for (const raw of frame.tracks) {
        if (valid.length >= space) break;
        const track = cleanTrack(raw);
        if (track) valid.push({ ...track, entryId: newEntryId(), addedBy: memberId });
      }
      if (valid.length === 0) return same(state);
      const at = frame.next === true ? state.current + 1 : state.queue.length;
      const queue = [...state.queue.slice(0, at), ...valid, ...state.queue.slice(at)];
      return commit({ ...state, queue }, memberId, "queueAdd");
    }
    case "queueRemove": {
      if (!isStr(frame.entryId)) return refuse(state, "badFrame");
      const index = state.queue.findIndex((e) => e.entryId === frame.entryId);
      if (index === -1) return same(state);
      if (index === state.current) return refuse(state, "badFrame");
      const queue = [...state.queue.slice(0, index), ...state.queue.slice(index + 1)];
      const current = index < state.current ? state.current - 1 : state.current;
      return commit({ ...state, queue, current }, memberId, "queueRemove");
    }
    case "queueClear": {
      if (state.current + 1 >= state.queue.length) return same(state);
      return commit({ ...state, queue: state.queue.slice(0, state.current + 1) }, memberId, "queueClear");
    }
    case "queueMove": {
      if (!isStr(frame.entryId) || !isNum(frame.toIndex)) return refuse(state, "badFrame");
      const index = state.queue.findIndex((e) => e.entryId === frame.entryId);
      if (index === -1) return same(state);
      if (index <= state.current) return refuse(state, "badFrame");
      const target = Math.max(state.current + 1, Math.min(state.queue.length - 1, Math.trunc(frame.toIndex)));
      if (target === index) return same(state);
      const without = [...state.queue.slice(0, index), ...state.queue.slice(index + 1)];
      const queue = [...without.slice(0, target), state.queue[index], ...without.slice(target)];
      return commit({ ...state, queue }, memberId, "queueMove");
    }
    case "next": {
      const advanced = advance(state, now);
      if (!advanced) return same(state);
      return commit(advanced, memberId, "next");
    }
    case "previous": {
      if (state.current > 0) return commit(startEntry(state, state.current - 1, now), memberId, "previous");
      if (state.anchor) return commit(startEntry(state, state.current, now), memberId, "previous");
      return same(state);
    }
    case "playEntry": {
      if (!isStr(frame.entryId)) return refuse(state, "badFrame");
      const index = state.queue.findIndex((e) => e.entryId === frame.entryId);
      if (index === -1) return same(state);
      return commit(startEntry(state, index, now), memberId, "playEntry");
    }
    case "ended": {
      if (!state.anchor || !state.anchor.playing || frame.entryId !== state.anchor.entryId) return same(state);
      const advanced = advance(state, now);
      if (!advanced) return same(state);
      return commit(advanced, memberId, "ended");
    }
    case "grant": {
      const target = memberOf(state, frame.memberId);
      if (!target || target.role === "host") return refuse(state, "badFrame");
      if (target.role === "controller") return same(state);
      const updated: RoomState = {
        ...state,
        members: {
          ...state.members,
          [frame.memberId]: { ...target, role: "controller", controlSince: now },
        },
      };
      return commit(updated, memberId, "grant");
    }
    case "revoke": {
      const target = memberOf(state, frame.memberId);
      if (!target || target.role === "host") return refuse(state, "badFrame");
      if (target.role !== "controller") return same(state);
      const { controlSince: _cs, ...restTarget } = target;
      const updated: RoomState = {
        ...state,
        members: {
          ...state.members,
          [frame.memberId]: { ...restTarget, role: "listener" },
        },
      };
      return commit(updated, memberId, "revoke");
    }
    case "kick": {
      const target = memberOf(state, frame.memberId);
      if (!target || frame.memberId === memberId) return refuse(state, "badFrame");
      const updated: RoomState = {
        ...removeMember(state, frame.memberId, now),
        kicked: [...state.kicked, frame.memberId],
      };
      return { ...commit(updated, memberId, "kick"), close: { memberId: frame.memberId, code: "kicked" } };
    }
    case "lock":
    case "unlock": {
      const wanted = frame.t === "lock";
      if (state.locked === wanted) return same(state);
      return commit({ ...state, locked: wanted }, memberId, frame.t);
    }
    case "leave": {
      return commit(removeMember(state, memberId, now), memberId, "left");
    }
  }
}

/** A member's socket closed without `leave`: they keep their seat (and role) as away. */
export function disconnected(state: RoomState, memberId: string, now: number): Result {
  if (!Object.hasOwn(state.members, memberId)) return same(state);
  const member = state.members[memberId];
  if (member.online === false) return same(state);
  const updated: RoomState = {
    ...state,
    members: {
      ...state.members,
      [memberId]: { ...member, online: false, awaySince: now },
    },
  };
  return commit(updated, memberId, "away");
}

/** Removes members away for LIMITS.graceMs or longer (handing the host role on), and deletes a room
 *  that has been empty for LIMITS.emptyRoomMs. Called when the room's alarm fires. */
export function expire(state: RoomState, now: number): Result {
  const due = Object.values(state.members)
    .filter((m) => m.online === false && m.awaySince !== undefined && now - m.awaySince >= LIMITS.graceMs)
    .map((m) => m.id);

  if (due.length === 0) {
    if (
      Object.keys(state.members).length === 0 &&
      state.emptySince !== undefined &&
      now - state.emptySince >= LIMITS.emptyRoomMs
    ) {
      return { state, deleteRoom: true };
    }
    return same(state);
  }

  const hostBefore = Object.values(state.members).find((m) => m.role === "host")?.id;
  let next = state;
  for (const id of due) {
    next = removeMember(next, id, now);
  }
  const hostAfter = Object.values(next.members).find((m) => m.role === "host")?.id;
  const kind: UpdateKind = hostAfter !== undefined && hostAfter !== hostBefore ? "hostChanged" : "left";
  return commit(next, null, kind);
}

/** When `expire` next has something to do: the earliest away deadline or empty-room deadline; null if none. */
export function nextWakeAt(state: RoomState): number | null {
  let earliest: number | null = null;
  for (const m of Object.values(state.members)) {
    if (m.online === false && isNum(m.awaySince)) {
      const due = m.awaySince + LIMITS.graceMs;
      if (earliest === null || due < earliest) earliest = due;
    }
  }
  if (Object.keys(state.members).length === 0 && isNum(state.emptySince)) {
    const due = state.emptySince + LIMITS.emptyRoomMs;
    if (earliest === null || due < earliest) earliest = due;
  }
  return earliest;
}
