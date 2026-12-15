import type { QueueSession } from "../search";
import { LIMITS } from "./protocol";
import type { PublicState } from "./protocol";
import { currentEntry, toSearchResult, upcomingEntries } from "./roomControls";

/** Suggestions are fetched once this few songs (or fewer) are left after the one playing. */
export const SUGGEST_WHEN_LEFT = 1;
/** Songs added per batch of suggestions. */
export const SUGGEST_COUNT = 10;

/**
 * The entry suggestions should follow, when the room is about to run out of songs: a song is
 * playing, at most `SUGGEST_WHEN_LEFT` are left after it, and the queue has room. Null otherwise.
 * Fetching while one song is still left means the room never stops to wait for them.
 */
export function suggestionDue(state: PublicState): string | null {
  const entry = currentEntry(state);
  if (!entry) return null;
  if (upcomingEntries(state).length > SUGGEST_WHEN_LEFT) return null;
  if (state.queue.length >= LIMITS.queue) return null;
  return entry.entryId;
}

/** The room's queue as a queue session, so the solo autoplay lookup can seed from it. */
export function roomSession(state: PublicState): QueueSession {
  const index = state.current;
  return {
    history: state.queue.slice(0, Math.max(0, index)).map(toSearchResult),
    currentTrack: index >= 0 && state.queue[index] ? toSearchResult(state.queue[index]) : null,
    upcoming: upcomingEntries(state).map(toSearchResult),
    currentTime: 0,
    isAutoplay: false,
  };
}
