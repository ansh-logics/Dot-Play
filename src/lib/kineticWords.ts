import type { RichLyricLine } from "./lyrics";

/** One sung word on the kinetic timeline. Times are seconds. */
export interface KineticWord {
  text: string;
  start: number;
  end: number;
  /** Index of the line in the input array. */
  line: number;
  /** First / last word of its line. */
  first: boolean;
  last: boolean;
  /** Set for rows of a whole line (line-synced songs); missing for sung words. */
  unit?: "line";
}

const INSTRUMENTAL_RE = /^[\s♪♫♩♬]*$/;

const ROW_STAGGER = 0.06; // s between the rows of one line

/** Splits words into `n` rows whose lengths are as even as possible. */
function balancedRows(tokens: string[], n: number): string[] {
  const rows = Math.min(n, tokens.length);
  const join = (a: number, b: number) => tokens.slice(a, b).join(" ");
  if (rows <= 1) return [join(0, tokens.length)];
  let best: string[] = [];
  let bestScore = Infinity;
  // Few words per line, so trying every split is cheap. Score: longest row, then spread.
  const score = (parts: string[]) => {
    const lens = parts.map((p) => p.length);
    return Math.max(...lens) * 1e4 + lens.reduce((s, l) => s + l * l, 0);
  };
  for (let i = 1; i < tokens.length; i++) {
    if (rows === 2) {
      const parts = [join(0, i), join(i, tokens.length)];
      const s = score(parts);
      if (s < bestScore) [best, bestScore] = [parts, s];
      continue;
    }
    for (let j = i + 1; j < tokens.length; j++) {
      const parts = [join(0, i), join(i, j), join(j, tokens.length)];
      const s = score(parts);
      if (s < bestScore) [best, bestScore] = [parts, s];
    }
  }
  return best;
}

/**
 * Builds whole-line units for songs with only line timing: each line becomes
 * 1-3 balanced rows that arrive together with a small cascade and last the line.
 */
export function buildLineUnits(lines: RichLyricLine[]): KineticWord[] {
  const result: KineticWord[] = [];
  for (let lineIndex = 0; lineIndex < lines.length; lineIndex++) {
    const line = lines[lineIndex];
    if (!line.text || INSTRUMENTAL_RE.test(line.text)) continue;
    const text = line.text.trim();
    const tokens = text.split(/\s+/).filter(Boolean);
    const n = text.length <= 18 ? 1 : text.length <= 36 ? 2 : 3;
    const rows = balancedRows(tokens, n);
    const end = line.endTime > line.startTime ? line.endTime : line.startTime + 2;
    rows.forEach((row, k) => {
      result.push({
        text: row,
        start: line.startTime + k * ROW_STAGGER,
        end,
        line: lineIndex,
        first: k === 0,
        last: k === rows.length - 1,
        unit: "line",
      });
    });
  }
  return result;
}

/**
 * Builds a timeline of sung words from rich lyric lines.
 */
export function buildKineticWords(lines: RichLyricLine[]): KineticWord[] {
  const result: KineticWord[] = [];

  for (let lineIndex = 0; lineIndex < lines.length; lineIndex++) {
    const line = lines[lineIndex];
    if (!line.text || INSTRUMENTAL_RE.test(line.text)) {
      continue;
    }

    if (line.words && line.words.length > 0) {
      const lineWords: KineticWord[] = [];
      // Syllable-timed sources mark word breaks with a leading space ("bab" + "y" is one word);
      // sources that never do carry no break information, so their pieces stay separate.
      const marksBreaks = line.words.slice(1).some((w) => /^\s/.test(w.text));
      for (const word of line.words) {
        const text = word.text.trim();
        if (!text) continue;
        const start = word.startTime;
        const end = word.endTime > word.startTime ? word.endTime : word.startTime + 0.3;
        const prev = lineWords[lineWords.length - 1];
        if (marksBreaks && prev && !/^\s/.test(word.text)) {
          prev.text += text;
          prev.end = Math.max(prev.end, end);
          continue;
        }
        lineWords.push({
          text,
          start,
          end,
          line: lineIndex,
          first: false,
          last: false,
        });
      }
      if (lineWords.length > 0) {
        lineWords[0].first = true;
        lineWords[lineWords.length - 1].last = true;
        result.push(...lineWords);
      }
    } else {
      const tokens = line.text.trim().split(/\s+/).filter(Boolean);
      if (tokens.length > 0) {
        const rawSpan = line.endTime - line.startTime;
        const span = rawSpan <= 0 ? 2 : rawSpan;
        const n = tokens.length;
        for (let i = 0; i < n; i++) {
          result.push({
            text: tokens[i],
            start: line.startTime + (span * i) / n,
            end: line.startTime + (span * (i + 1)) / n,
            line: lineIndex,
            first: i === 0,
            last: i === n - 1,
          });
        }
      }
    }
  }

  return result.sort((a, b) => a.start - b.start);
}

/**
 * Finds the index of the active word at time t, or -1 if before the first word.
 */
export function activeWordIndex(words: KineticWord[], t: number): number {
  let active = -1;
  for (let i = 0; i < words.length; i++) {
    if (words[i].start <= t) {
      active = i;
    } else {
      break;
    }
  }
  return active;
}

/**
 * Computes playback progress through a word from 0 to 1 at time t.
 */
export function wordProgress(word: KineticWord, t: number): number {
  const duration = Math.max(word.end - word.start, 0.05);
  return Math.min(1, Math.max(0, (t - word.start) / duration));
}
