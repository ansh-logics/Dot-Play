import type { Anchor } from "./protocol";

/** Drift (seconds) below which the deck is considered in sync with the anchor. */
export const DRIFT_THRESHOLD_S = 0.3;

/** Minimum interval (ms) between consecutive seek corrections. */
export const MIN_CORRECTION_GAP_MS = 3000;

/** Lead time (seconds) applied when seeking to compensate for seek latency. */
export const SEEK_LEAD_S = 0.05;

/** Action the playback controller should take to stay aligned with the room anchor. */
export type DriftAction = "none" | "seek" | "play" | "pause";

/** Expected playback position (seconds) for `anchor` at `serverNow` (ms). */
export function expectedPosition(anchor: Anchor, serverNow: number): number {
  if (!anchor.playing) {
    return anchor.position;
  }
  return anchor.position + Math.max(0, serverNow - anchor.at) / 1000;
}

/** Decide what correction, if any, the local deck needs to match the room anchor. */
export function driftAction(input: {
  deckPosition: number;
  deckPlaying: boolean;
  anchor: Anchor;
  serverNow: number;
  lastCorrectionAt: number;
  now: number;
}): DriftAction {
  const { deckPosition, deckPlaying, anchor, serverNow, lastCorrectionAt, now } = input;

  if (anchor.playing && serverNow < anchor.at) {
    return "none";
  }
  if (!anchor.playing && deckPlaying) {
    return "pause";
  }
  if (anchor.playing && !deckPlaying) {
    return "play";
  }

  const drift = Math.abs(deckPosition - expectedPosition(anchor, serverNow));
  if (drift < DRIFT_THRESHOLD_S) {
    return "none";
  }
  if (now - lastCorrectionAt < MIN_CORRECTION_GAP_MS) {
    return "none";
  }
  return "seek";
}
