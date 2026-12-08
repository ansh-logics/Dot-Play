import type { SearchResult } from "../search";

/**
 * A control the listener used (on screen, from the menu bar popover, a phone remote or a
 * media key). In a Listen Together room `usePlayback` hands every one of these to the room
 * first; the room sends it on, refuses it, or lets the app handle it locally.
 */
export type PlaybackIntent =
  | { kind: "togglePlayPause" }
  | { kind: "seek"; seconds: number }
  | { kind: "next" }
  | { kind: "previous" }
  /** Play this song now (search result, album, playlist). */
  | { kind: "playTrack"; track: SearchResult }
  /** Jump to a song already in the upcoming queue. */
  | { kind: "selectUpcoming"; track: SearchResult }
  | { kind: "playNext"; track: SearchResult }
  | { kind: "addToQueue"; tracks: SearchResult[] }
  /** Index into the upcoming queue as shown. */
  | { kind: "removeUpcoming"; index: number }
  /** The whole upcoming queue in its new order. */
  | { kind: "reorderUpcoming"; upcoming: SearchResult[] }
  | { kind: "clearUpcoming" }
  /** Controls that only make sense for one listener: off while in a room. */
  | { kind: "localOnly"; what: "shuffle" | "repeat" | "autoplay" | "sleepTimer" | "speed" };

/** What `usePlayback` needs from a Listen Together room. */
export interface RoomPlaybackHooks {
  /** True while in a room: crossfade, autoplay and the sleep timer are off, and the local
   *  queue session is neither changed on disk nor shown. */
  active: boolean;
  /** Called first by every control; true when the room took it (sent it on or refused it). */
  intercept: (intent: PlaybackIntent) => boolean;
  /** The song reached its end on this app's player. */
  onTrackEnded: () => void;
  /** The current song can't play on this app (blocked, removed, region). */
  onUnplayable: () => void;
}
