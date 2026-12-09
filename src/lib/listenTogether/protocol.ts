/**
 * Listen Together: the messages and room state shared by the app and the relay's Party room
 * (relay/src/party.ts imports this file). Keep it free of DOM and Worker types so it compiles
 * under both tsconfigs.
 *
 * The room holds one timeline anchor in server time; every app works out where the song
 * should be from it (timeline.ts) after estimating its clock offset (clockSync.ts).
 */

export const LIMITS = {
  members: 15,
  actionsPerSecond: 10,
  frameBytes: 16_384,
  queue: 200,
  joinsPerMinute: 8,
  /** A dropped member keeps their seat (and the host their role) this long. */
  graceMs: 30_000,
  /** An empty room is deleted this long after its last member goes. */
  emptyRoomMs: 600_000,
  /** A new song starts this far in the future, so slow and fast apps begin together. */
  songChangeLeadMs: 1_500,
  /** A resume from pause starts this far in the future: long enough for the news to reach
   *  everyone, so each app presses play at the same moment and nobody has to catch up. */
  resumeLeadMs: 500,
  /** How far in the past a client-sent `at` may be. */
  pastAtMs: 5_000,
  nameMax: 32,
  /** Longest profile-photo link a member may send. */
  avatarMax: 400,
} as const;

export type Role = "host" | "controller" | "listener";

export interface Track {
  videoId: string;
  title: string;
  artist: string;
  thumb: string;
  /** Seconds; 0 when unknown. */
  duration: number;
}

export interface QueueEntry extends Track {
  /** Unique per queue entry, so the same song queued twice is two entries. */
  entryId: string;
  /** The member who added it. They may have left the room since. */
  addedBy?: string;
}

/** Where the song is: `position` seconds into `entryId` at server time `at` (ms). */
export interface Anchor {
  entryId: string;
  playing: boolean;
  position: number;
  at: number;
}

export interface Member {
  id: string;
  name: string;
  /** Link to their profile photo (a Google-hosted image); absent when they have none. */
  avatar?: string;
  role: Role;
  joinedAt: number;
  /** When this member was granted control (the handover order). */
  controlSince?: number;
  online: boolean;
  awaySince?: number;
}

export interface RoomState {
  members: Record<string, Member>;
  /** SHA-256 (hex) of each member's secret. Never sent to clients. */
  secretHashes: Record<string, string>;
  queue: QueueEntry[];
  /** Index into `queue` of the song playing; -1 before the first song. */
  current: number;
  anchor: Anchor | null;
  /** Bumps on every change. */
  seq: number;
  /** While true, nobody new can join. */
  locked: boolean;
  /** Removed member ids; refused even when the room is unlocked. */
  kicked: string[];
  /** When the last member left. */
  emptySince?: number;
}

export type PublicState = Omit<RoomState, "secretHashes" | "kicked" | "emptySince">;

export type ClientFrame =
  | { t: "join"; memberId: string; secret: string; name: string; avatar?: string; create?: boolean }
  | { t: "ping"; c: number }
  | { t: "play"; position: number; at: number }
  | { t: "pause"; position: number }
  | { t: "seek"; position: number; at: number }
  /** Plays this song now. `position` starts it part-way in and `paused` leaves it paused there:
   *  how a room begins with the song its host was already playing. */
  | { t: "setTrack"; track: Track; position?: number; paused?: boolean }
  /** `next: true` puts the songs right after the one playing (Play next); otherwise at the end. */
  | { t: "queueAdd"; tracks: Track[]; next?: boolean }
  | { t: "queueRemove"; entryId: string }
  /** Removes every song after the one playing. */
  | { t: "queueClear" }
  | { t: "queueMove"; entryId: string; toIndex: number }
  | { t: "next" }
  | { t: "previous" }
  | { t: "playEntry"; entryId: string }
  | { t: "ended"; entryId: string }
  | { t: "grant" | "revoke" | "kick"; memberId: string }
  | { t: "lock" }
  | { t: "unlock" }
  | { t: "leave" };

export type UpdateKind =
  | Exclude<ClientFrame["t"], "ping" | "join">
  | "joined"
  | "left"
  | "hostChanged"
  | "away"
  | "back";

export type ErrorCode =
  | "full"
  | "notAllowed"
  | "badSecret"
  | "kicked"
  | "noRoom"
  | "locked"
  | "badName"
  | "badFrame";

export type ServerFrame =
  | { t: "welcome"; you: string; state: PublicState; serverTime: number }
  /** Every change carries the whole public state (small) and who made it (null: the room itself). */
  | { t: "update"; seq: number; by: string | null; kind: UpdateKind; state: PublicState }
  | { t: "pong"; c: number; s: number }
  | { t: "error"; code: ErrorCode };

/** The room state as clients see it: no secret hashes, removed ids or timers. */
export function publicState(state: RoomState): PublicState {
  const { secretHashes: _secrets, kicked: _kicked, emptySince: _empty, ...rest } = state;
  return rest;
}
