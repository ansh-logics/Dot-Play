import type { SearchResult } from "../search";
import type { ClientFrame, PublicState, QueueEntry, Role, Track } from "./protocol";
import type { PlaybackIntent } from "./playbackIntent";
import { expectedPosition } from "./timeline";

/** A frame the app may send to its room. */
export type RoomAction = Exclude<ClientFrame, { t: "join" | "ping" }>;

/** What to do with a control while in a room. */
export type Route =
  | { send: RoomAction[] }
  /** Refused here; `refuse` picks the message shown. */
  | { refuse: "notController" | "localOnly" | "notReady" };

/** The song a SearchResult describes, as the room stores it (duration unknown: 0). */
export function toTrack(result: SearchResult): Track {
  return {
    videoId: result.videoId,
    title: result.title,
    artist: result.artist,
    thumb: result.thumbnailUrl,
    duration: 0,
  };
}

/** A room queue entry as the app's queue and player show it. */
export function toSearchResult(entry: QueueEntry): SearchResult {
  return {
    videoId: entry.videoId,
    title: entry.title,
    artist: entry.artist,
    thumbnailUrl: entry.thumb,
    itemType: "song",
  };
}

/** The songs after the one playing. */
export function upcomingEntries(state: PublicState): QueueEntry[] {
  return state.queue.slice(state.current + 1);
}

/** The entry the anchor points at, if it's still in the queue. */
export function currentEntry(state: PublicState): QueueEntry | null {
  const { anchor } = state;
  if (anchor === null) {
    return null;
  }
  return state.queue.find((entry) => entry.entryId === anchor.entryId) ?? null;
}

/** One drag in the queue becomes one queueMove; anything else sends nothing. */
export function reorderFrames(
  before: QueueEntry[],
  after: SearchResult[],
  current: number,
): RoomAction[] {
  if (before.length !== after.length) return [];
  const i = before.findIndex((e, k) => e.videoId !== after[k]?.videoId);
  if (i === -1) return [];
  const same = (order: QueueEntry[]) => order.every((e, k) => e.videoId === after[k]?.videoId);
  const moved = (from: number, to: number) => {
    const order = [...before];
    const [entry] = order.splice(from, 1);
    order.splice(to, 0, entry);
    return order;
  };
  // A later song was dragged up to i.
  const from = before.findIndex((e, k) => k > i && e.videoId === after[i].videoId);
  if (from !== -1 && same(moved(from, i))) {
    return [{ t: "queueMove", entryId: before[from].entryId, toIndex: current + 1 + i }];
  }
  // The song at i was dragged down.
  const to = after.findIndex((r, k) => k > i && r.videoId === before[i].videoId);
  if (to !== -1 && same(moved(i, to))) {
    return [{ t: "queueMove", entryId: before[i].entryId, toIndex: current + 1 + to }];
  }
  return [];
}

/** Maps one control to room frames, or refuses it. */
export function routeIntent(
  intent: PlaybackIntent,
  ctx: { role: Role; state: PublicState; serverNow: number | null },
): Route {
  if (intent.kind === "localOnly") {
    return { refuse: "localOnly" };
  }
  if (ctx.role === "listener") {
    return { refuse: "notController" };
  }

  const a = ctx.state.anchor;
  const now = ctx.serverNow;
  const up = upcomingEntries(ctx.state);

  switch (intent.kind) {
    case "togglePlayPause":
      if (a === null) {
        return up.length > 0 ? { send: [{ t: "next" }] } : { send: [] };
      }
      if (now === null) {
        return { refuse: "notReady" };
      }
      if (a.playing) {
        return { send: [{ t: "pause", position: expectedPosition(a, now) }] };
      }
      return { send: [{ t: "play", position: a.position, at: now }] };
    case "seek":
      if (now === null) {
        return { refuse: "notReady" };
      }
      return { send: [{ t: "seek", position: intent.seconds, at: now }] };
    case "next":
      return { send: [{ t: "next" }] };
    case "previous":
      return { send: [{ t: "previous" }] };
    case "playTrack":
      return { send: [{ t: "setTrack", track: toTrack(intent.track) }] };
    case "selectUpcoming": {
      const entry = up.find((item) => item.videoId === intent.track.videoId);
      return entry
        ? { send: [{ t: "playEntry", entryId: entry.entryId }] }
        : { send: [{ t: "setTrack", track: toTrack(intent.track) }] };
    }
    case "playNext":
      return { send: [{ t: "queueAdd", tracks: [toTrack(intent.track)], next: true }] };
    case "addToQueue":
      return { send: [{ t: "queueAdd", tracks: intent.tracks.map(toTrack) }] };
    case "removeUpcoming": {
      const entry = up[intent.index];
      return entry ? { send: [{ t: "queueRemove", entryId: entry.entryId }] } : { send: [] };
    }
    case "clearUpcoming":
      return { send: [{ t: "queueClear" }] };
    case "reorderUpcoming":
      return { send: reorderFrames(up, intent.upcoming, ctx.state.current) };
  }
}
