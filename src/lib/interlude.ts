import type { KineticWord } from "./kineticWords";

/** Minimum duration (seconds) required before the first word to show an intro interlude. */
export const INTRO_MIN_S = 2; // an intro shorter than this shows nothing

/** Minimum gap (seconds) between words to show a break interlude. */
export const BREAK_MIN_S = 3; // a gap between words shorter than this shows nothing

/** Duration (seconds) before the next word starts during which the interlude fades out. */
export const LEAD_OUT_S = 0.4; // the interlude fades out this long before the next word

/** Duration (seconds) after the previous word ends before an instrumental break begins. */
export const SETTLE_S = 0.6; // a break starts this long after the previous word ends

/** Represents an active interlude (intro or instrumental break) in the kinetic lyrics view. */
export interface Interlude {
  kind: "intro" | "break";
  /** 0..1 progress from the interlude's start to its end. */
  progress: number;
  /** Song time (s) when the interlude ends (next word start - LEAD_OUT_S). */
  endsAt: number;
  /** The next line's text (words of the next word's line joined with spaces), for a faint preview. "" if none. */
  nextLine: string;
}

function clamp(value: number): number {
  return Math.min(1, Math.max(0, value));
}

function lineOfWord(words: KineticWord[], target: KineticWord): string {
  return words
    .filter((w) => w.line === target.line)
    .map((w) => w.text)
    .join(" ");
}

function lastWordIndexWithStartLte(words: KineticWord[], t: number): number {
  let low = 0;
  let high = words.length - 1;
  let result = -1;
  while (low <= high) {
    const mid = (low + high) >> 1;
    const word = words[mid];
    if (word && word.start <= t) {
      result = mid;
      low = mid + 1;
    } else {
      high = mid - 1;
    }
  }
  return result;
}

/** The interlude at song time t, or null while words are being sung or the gap is too short. */
export function interludeAt(words: KineticWord[], t: number): Interlude | null {
  if (words.length === 0) {
    return null;
  }

  const firstWord = words[0];
  if (!firstWord) {
    return null;
  }

  if (t < firstWord.start) {
    if (firstWord.start >= INTRO_MIN_S) {
      const end = firstWord.start - LEAD_OUT_S;
      if (t < end) {
        return {
          kind: "intro",
          progress: clamp(t / end),
          endsAt: end,
          nextLine: lineOfWord(words, firstWord),
        };
      }
    }
    return null;
  }

  const i = lastWordIndexWithStartLte(words, t);
  if (i < 0) {
    return null;
  }

  const current = words[i];
  const next = words[i + 1];
  if (!current || !next) {
    return null;
  }

  const gap = next.start - current.end;
  if (gap < BREAK_MIN_S) {
    return null;
  }

  const start = current.end + SETTLE_S;
  const end = next.start - LEAD_OUT_S;
  if (start <= t && t < end) {
    return {
      kind: "break",
      progress: clamp((t - start) / (end - start)),
      endsAt: end,
      nextLine: lineOfWord(words, next),
    };
  }

  return null;
}
