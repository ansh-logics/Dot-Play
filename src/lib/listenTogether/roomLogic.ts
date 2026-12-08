import { LIMITS, publicState } from "./protocol";
import type { ClientFrame, ErrorCode, Member, RoomState, ServerFrame, UpdateKind } from "./protocol";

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

/** Processes a join frame to create a room, admit a new member, or reconnect an existing member. */
export function join(state: RoomState | null, frame: JoinFrame, secretHash: string, now: number): Result {
  if (!MEMBER_ID.test(frame.memberId)) return refuse(state, "badFrame");
  if (state === null && !frame.create) return refuse(null, "noRoom");

  const name = validName(frame.name);
  if (name === null) return refuse(state, "badName");

  if (state === null) {
    const base = emptyRoom();
    const host: Member = {
      id: frame.memberId,
      name,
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
    const { awaySince: _away, ...restMember } = existing;
    const reclaimed: Member = { ...restMember, name, online: true };
    const updated: RoomState = {
      ...state,
      members: { ...state.members, [frame.memberId]: reclaimed },
    };
    return finish(updated, frame.memberId, "back", now);
  }

  if (state.locked) return refuse(state, "locked");
  if (Object.keys(state.members).length >= LIMITS.members) return refuse(state, "full");

  const listener: Member = {
    id: frame.memberId,
    name,
    role: "listener",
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
