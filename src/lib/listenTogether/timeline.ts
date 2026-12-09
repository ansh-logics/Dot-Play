import type { Anchor } from "./protocol";

/** Drift (seconds) a playing song may have before it is corrected. Below this nobody hears it,
 *  and every correction is a seek, which makes the player rebuffer. */
export const DRIFT_THRESHOLD_S = 0.3;

/** A paused song is lined up much tighter: a seek while paused can't be heard. */
export const PAUSED_THRESHOLD_S = 0.05;

/** Minimum time (ms) between two corrections, so a player still rebuffering from one seek
 *  isn't seeked again. A room event resets it. */
export const MIN_CORRECTION_GAP_MS = 3000;

/** First guess (seconds) at how long this app's player takes to sound again after a seek or
 *  a start. Each app then learns its own value (see `learnLead`). */
export const INITIAL_LEAD_S = 0.25;

/** First guess (seconds) at how long this app's player takes to sound after play is pressed
 *  on a paused, loaded song. Much shorter than a seek: nothing has to load. */
export const INITIAL_RESUME_LEAD_S = 0.1;

/** The most a learned lead may be. */
export const MAX_LEAD_S = 2;

/** How much of each measured landing error goes into the learned lead. Rebuffer times vary
 *  from seek to seek; taking all of one would let a single slow seek throw the next one off. */
export const LEAD_LEARN_GAIN = 0.5;

/** A player this far ahead or less (seconds) is paused until the timeline catches up, instead
 *  of seeked back: a pause doesn't rebuffer, so it lands exactly and needs no second try. */
export const MAX_HOLD_S = 2;

/**
 * What the local player needs to match the room:
 * - "play" / "pause": only the state is wrong; the position is fine, so no seek.
 * - "playAndSeek" / "pauseAndSeek": state and position are both wrong.
 * - "seek": the state is right, the position isn't.
 * - "hold": playing a little ahead; pause until the timeline catches up, then play on.
 */
export type DriftAction = "none" | "seek" | "hold" | "play" | "playAndSeek" | "pause" | "pauseAndSeek";

/** Where the song should be (seconds) for `anchor` at server time `serverNow` (ms). */
export function expectedPosition(anchor: Anchor, serverNow: number): number {
  if (!anchor.playing) {
    return anchor.position;
  }
  return anchor.position + Math.max(0, serverNow - anchor.at) / 1000;
}

/** Decides what, if anything, the local player needs to match the room's timeline. */
export function driftAction(input: {
  deckPosition: number;
  /** Playing or buffering: the player is trying to play. */
  deckPlaying: boolean;
  /** Still loading: its position isn't moving yet, so it can't be waited out. */
  deckBuffering?: boolean;
  /** The song has reached its end on this player. */
  deckEnded: boolean;
  anchor: Anchor;
  serverNow: number;
  lastCorrectionAt: number;
  now: number;
}): DriftAction {
  const { deckPosition, deckPlaying, deckBuffering = false, deckEnded, anchor, serverNow, lastCorrectionAt, now } = input;

  // A start scheduled for later: the start timer handles it.
  if (anchor.playing && serverNow < anchor.at) {
    return "none";
  }
  // Still settling from the last correction.
  if (now - lastCorrectionAt < MIN_CORRECTION_GAP_MS) {
    return "none";
  }

  const expected = expectedPosition(anchor, serverNow);
  const drift = Math.abs(deckPosition - expected);

  if (!anchor.playing) {
    const off = drift >= PAUSED_THRESHOLD_S;
    if (deckPlaying) {
      return off ? "pauseAndSeek" : "pause";
    }
    return off ? "seek" : "none";
  }

  if (!deckPlaying) {
    // The song finished here a moment before the room moved on: wait for the room.
    if (deckEnded && expected >= deckPosition - 1) {
      return "none";
    }
    return drift >= DRIFT_THRESHOLD_S ? "playAndSeek" : "play";
  }

  if (drift < DRIFT_THRESHOLD_S) {
    return "none";
  }
  const ahead = deckPosition - expected;
  return ahead > 0 && ahead <= MAX_HOLD_S && !deckBuffering ? "hold" : "seek";
}

/**
 * Learns how long this app's player takes to sound again after a seek or a start.
 * `behind` is how far behind the timeline the player was once it was playing steadily again
 * (negative: ahead). The lead moves part of the way (`LEAD_LEARN_GAIN`) towards the value that
 * would have landed on the timeline.
 * Tiny errors are left alone; huge ones (a stall, an ad) say nothing about the player.
 */
export function learnLead(lead: number, behind: number): number {
  if (!Number.isFinite(behind) || Math.abs(behind) < 0.05 || Math.abs(behind) > MAX_LEAD_S * 2) {
    return lead;
  }
  return Math.min(MAX_LEAD_S, Math.max(0, lead + behind * LEAD_LEARN_GAIN));
}
