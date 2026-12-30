import { buildKineticWords } from "../../lib/kineticWords";
import type { TrackLyrics } from "../../lib/lyrics";
import { clamp, ease, knock } from "./ease";
import { rowWidth, shapeOf, spaceWidth } from "./lettering";

/** One sung word. Times are seconds. */
export interface SungWord {
  text: string;
  start: number;
  end: number;
  /** When it lights up, and when it may fade again. */
  on: number;
  off: number;
}

export interface SungLine {
  words: SungWord[];
  start: number;
  end: number;
}

type Stretch = [start: number, end: number];

export interface Song {
  /** The song's name, when there is time for it before the singing, and then what is sung. */
  lines: SungLine[];
  /** How many of the lines are the name. */
  names: number;
  /** Every word in the order it is sung. */
  words: SungWord[];
  /** Stretches with something to read: singing, and the name before it. */
  parts: Stretch[];
  /** Stretches with singing. */
  sung: Stretch[];
  /** Written from right to left. */
  rtl: boolean;
}

/** A gap longer than this is a break. */
export const BREAK_S = 4.2;
/** Lyrics that only have a time per line: how long a letter takes, as a guess. */
const LETTER_S = 0.085;
/** An intro at least this long shows the title first, in the mode's own way. */
const TITLE_ROOM_S = 5;
/** The title lights up once the cover has filled the display. */
const TITLE_AT_S = 1.2;
/** In an intro with room for both, the artist has the last seconds. */
const ARTIST_S = 3.2;

const RTL = /[\u0590-\u08ff\ufb1d-\ufdff\ufe70-\ufefc]/g;
const SILENT = /^[\s♪♫♩♬]*$/;
const tokensOf = (text: string) => text.trim().split(/\s+/).filter(Boolean);

/** Shares `span` seconds out over the words by their length. */
function shareOut(tokens: string[], start: number, span: number): Array<{ text: string; start: number; end: number }> {
  const total = tokens.reduce((sum, token) => sum + token.length + 1, 0);
  let at = start;
  return tokens.map((text) => {
    const from = at;
    at += (span * (text.length + 1)) / total;
    return { text, start: from, end: at };
  });
}

/** The song's name as lines of its own. It stays until someone sings, however long that takes. */
function nameOf({ title, artist }: { title: string; artist: string }, until: number): SungLine[] {
  const line = (text: string, start: number, end: number): SungLine[] => {
    const tokens = tokensOf(text);
    const words = shareOut(tokens, start, Math.min(1.8, 0.3 + tokens.length * 0.32)).map((word) => ({ ...word, on: word.start, off: end }));
    return tokens.length ? [{ words, start, end }] : [];
  };
  if (until < TITLE_ROOM_S) return [];
  const turn = until - ARTIST_S;
  return turn < TITLE_AT_S + ARTIST_S ? line(title, TITLE_AT_S, until) : [...line(title, TITLE_AT_S, turn), ...line(artist, turn, until)];
}

/** What there is to read, without the breaks. */
function stretches(lines: SungLine[]): Stretch[] {
  const parts: Stretch[] = [];
  for (const { start, end } of lines) {
    const part = parts[parts.length - 1];
    if (part && start - part[1] <= BREAK_S) part[1] = Math.max(part[1], end);
    else parts.push([start, end]);
  }
  return parts;
}

/** The lines of a song with a time for every word; `name` is shown first when the intro has room for it. */
export function buildSong(data: Pick<TrackLyrics, "lines" | "hasWordTiming">, name?: { title: string; artist: string }): Song | null {
  const lines: SungLine[] = [];
  if (data.hasWordTiming) {
    const byLine = new Map<number, SungWord[]>();
    for (const { text, start, end, line } of buildKineticWords(data.lines)) {
      const words = byLine.get(line) ?? [];
      words.push({ text, start, end, on: start, off: end + 0.1 });
      byLine.set(line, words);
    }
    for (const words of byLine.values()) {
      lines.push({ words, start: words[0].start, end: Math.max(...words.map((word) => word.end)) });
    }
  } else {
    for (const line of data.lines) {
      if (!line.text || SILENT.test(line.text)) continue;
      const tokens = tokensOf(line.text);
      const room = line.endTime > line.startTime ? line.endTime - line.startTime : 2.5;
      const span = Math.min(room, Math.max(0.9, line.text.length * LETTER_S + 0.25));
      // Nobody knows when each word is sung, so the whole line lights up at once and stays lit.
      const off = line.startTime + Math.max(span, Math.min(room, span * 2));
      const words = shareOut(tokens, line.startTime, span).map((word, i) => ({ ...word, on: line.startTime + i * 0.035, off }));
      lines.push({ words, start: line.startTime, end: line.startTime + span });
    }
  }
  lines.sort((a, b) => a.start - b.start);
  if (lines.length === 0) return null;

  const sung = stretches(lines);
  const names = name ? nameOf(name, lines[0].start) : [];
  lines.unshift(...names);
  const text = lines.map((line) => line.words.map((word) => word.text).join("")).join("");
  return {
    lines,
    names: names.length,
    words: lines.flatMap((line) => line.words).sort((a, b) => a.start - b.start),
    parts: stretches(lines),
    sung,
    rtl: (text.match(RTL)?.length ?? 0) > text.length / 2,
  };
}

const OPEN_S = 1;
const HOLD_S = 0.3;
const CLOSE_S = 0.9;

/** 1 during these stretches and 0 between them, opening before each one starts and closing after its end. */
export function voiceAt(parts: Stretch[], t: number): number {
  let level = 0;
  for (const [start, end] of parts) {
    level = Math.max(level, Math.min((t - start) / OPEN_S + 1, 1 - (t - end - HOLD_S) / CLOSE_S));
  }
  return clamp(level);
}

/** 0 to 1 as a word lights up. */
export const litAt = (word: SungWord, t: number) => ease((t - word.on + 0.03) / 0.16);

/** The index of the last item that has started, or -1. */
export function lastStarted(items: ReadonlyArray<{ start: number }>, t: number): number {
  let lo = -1;
  let hi = items.length - 1;
  while (lo < hi) {
    const middle = (lo + hi + 1) >> 1;
    if (items[middle].start <= t) lo = middle;
    else hi = middle - 1;
  }
  return lo;
}

/** The small knock every sung word gives the shape. */
export function knockAt(song: Song, t: number): number {
  let sum = 0;
  for (let i = lastStarted(song.words, t); i >= 0 && t - song.words[i].start < 1.4; i--) sum += knock(t - song.words[i].start, 1.8, 0.4);
  return sum;
}

/**
 * Splits items into `n` groups in order, with the widest group as narrow as possible.
 * `gap` is what one more item in a group costs on top of its own size.
 */
export function splitEvenly<T>(items: T[], sizes: number[], n: number, gap = 0): T[][] {
  const count = items.length;
  const groups = Math.min(n, count);
  if (groups <= 1) return [items];
  const upTo = [0];
  for (const size of sizes) upTo.push(upTo[upTo.length - 1] + size);
  const span = (a: number, b: number) => upTo[b] - upTo[a] + (b - a - 1) * gap;
  // best[k][i]: the widest group when the first i items make k groups.
  const best = Array.from({ length: groups + 1 }, () => new Array<number>(count + 1).fill(Infinity));
  const cut = Array.from({ length: groups + 1 }, () => new Array<number>(count + 1).fill(0));
  best[0][0] = 0;
  for (let k = 1; k <= groups; k++) {
    for (let i = k; i <= count; i++) {
      for (let j = k - 1; j < i; j++) {
        const widest = Math.max(best[k - 1][j], span(j, i));
        if (widest < best[k][i]) {
          best[k][i] = widest;
          cut[k][i] = j;
        }
      }
    }
  }
  const result: T[][] = [];
  for (let k = groups, i = count; k > 0; k--) {
    result.unshift(items.slice(cut[k][i], i));
    i = cut[k][i];
  }
  return result;
}

/** Whether someone starts to sing here after a break. */
export const opens = (song: Song, { start }: { start: number }) => song.parts.some(([from]) => from === start);

/** Lines too wide for one row become two or more, cut where the pieces come out even. `max` is for a size of 1. */
export function phrasesOf(lines: SungLine[], max: number): SungLine[] {
  return lines.flatMap(({ words }) =>
    splitEvenly(words, words.map((word) => shapeOf(word.text).width), Math.ceil(rowWidth(words) / max), spaceWidth()).map((part) => ({
      words: part,
      start: part[0].start,
      end: Math.max(...part.map((word) => word.end)),
    })),
  );
}

/** How long before a line starts it takes over from the one before, whose last word still has to be seen. */
export function leadOf(before: SungLine | undefined, line: SungLine, longest: number): number {
  if (!before) return longest;
  return clamp((line.start - before.words[before.words.length - 1].start) * 0.6, Math.min(0.2, longest), longest);
}
