/** Words as separate letters, so a line of lyrics can bend, grow and light up letter by letter. */

export const FACE =
  '-apple-system, BlinkMacSystemFont, "SF Pro Display", "Segoe UI Variable Display", "Segoe UI", Inter, "Helvetica Neue", sans-serif';
const HEAVY = 800;
/** Tight, like the titles in the Signature players. */
const TRACKING = 0.028;

/** Scripts that join their letters or run from the right: a word stays in one piece. */
const WHOLE = /[\p{Script=Arabic}\p{Script=Hebrew}\p{Script=Syriac}\p{Script=Nko}\p{Script=Mongolian}]/u;
/** Indian scripts and their neighbours: the unit is a syllable, and a headline may run through the word. */
const SYLLABLES =
  /[\p{Script=Devanagari}\p{Script=Bengali}\p{Script=Gurmukhi}\p{Script=Gujarati}\p{Script=Oriya}\p{Script=Tamil}\p{Script=Telugu}\p{Script=Kannada}\p{Script=Malayalam}\p{Script=Sinhala}\p{Script=Khmer}\p{Script=Myanmar}]/u;
/** A sign that binds a letter to the next one (as in "sku"), so the two can't be drawn apart. */
const BINDS = /[\u094d\u09cd\u0a4d\u0acd\u0b4d\u0bcd\u0c4d\u0ccd\u0d4d\u0dca\u1039\u17d2]\u200d?$/u;

export interface Letter {
  text: string;
  /** Its middle, from the word's left edge. */
  at: number;
  width: number;
}

/** A word's letters and width, for a size of 1. */
export interface WordShape {
  letters: Letter[];
  width: number;
}

const SAMPLE = 100;
let probe: CanvasRenderingContext2D | null | undefined;
let probed = 0;

function widthOf(text: string, weight = HEAVY): number {
  if (probe === undefined) probe = typeof document === "undefined" ? null : document.createElement("canvas").getContext("2d");
  // Without a canvas (tests) a letter counts as a little over half its height.
  if (!probe) return text.length * 0.56;
  if (probed !== weight) probe.font = `${weight} ${SAMPLE}px ${FACE}`;
  probed = weight;
  return probe.measureText(text).width / SAMPLE;
}

const splitter = typeof Intl !== "undefined" && "Segmenter" in Intl ? new Intl.Segmenter(undefined, { granularity: "grapheme" }) : null;

export function lettersOf(text: string): string[] {
  if (WHOLE.test(text)) return [text];
  const parts = splitter ? Array.from(splitter.segment(text), (part) => part.segment) : Array.from(text);
  if (!SYLLABLES.test(text)) return parts;
  // Without a splitter the vowel signs come apart from their letters: then keep the word whole.
  if (!splitter) return [text];
  const syllables: string[] = [];
  for (const part of parts) {
    const last = syllables.length - 1;
    if (last >= 0 && BINDS.test(syllables[last])) syllables[last] += part;
    else syllables.push(part);
  }
  return syllables;
}

const shapes = new Map<string, WordShape>();
const KEEP = 4000;

export function shapeOf(text: string, weight = HEAVY): WordShape {
  const key = `${weight} ${text}`;
  const known = shapes.get(key);
  if (known) return known;
  const parts = lettersOf(text);
  // Syllables only overlap enough for the headline to stay closed.
  const tracking = SYLLABLES.test(text) ? 0.012 : TRACKING;
  let written = "";
  const letters = parts.map((part, i) => {
    written += part;
    const width = widthOf(part, weight);
    // Up to and including this letter, so the font's own kerning counts.
    return { text: part, at: widthOf(written, weight) - width / 2 - i * tracking, width };
  });
  const shape = { letters, width: Math.max(0, widthOf(text, weight) - (parts.length - 1) * tracking) };
  if (shapes.size >= KEEP) shapes.clear();
  shapes.set(key, shape);
  return shape;
}

let space = 0;
/** The gap between two words, for a size of 1. */
export const spaceWidth = () => (space ||= widthOf(" ") - TRACKING);

/** How wide these words are in one row, for a size of 1. */
export const rowWidth = (words: ReadonlyArray<{ text: string }>) =>
  words.reduce((sum, word) => sum + shapeOf(word.text).width, 0) + Math.max(0, words.length - 1) * spaceWidth();

export interface Placed<T> {
  word: T;
  /** Its left edge, from the left end of the row. */
  x: number;
  width: number;
}

/** Words side by side in one row (from the right, if they are read that way), for a size of 1. */
export function layRow<T extends { text: string }>(words: readonly T[], rtl = false, weight = HEAVY): { places: Placed<T>[]; width: number } {
  let x = 0;
  const places = words.map((word) => {
    const { width } = shapeOf(word.text, weight);
    const place = { word, x, width };
    x += width + spaceWidth();
    return place;
  });
  const width = Math.max(0, x - spaceWidth());
  return { places: rtl ? places.map((place) => ({ ...place, x: width - place.x - place.width })) : places, width };
}

export function setType(g: CanvasRenderingContext2D, size: number, weight = HEAVY): void {
  g.font = `${weight} ${size}px ${FACE}`;
  g.textAlign = "center";
  g.textBaseline = "alphabetic";
}

/** Whether a word's letters may move one by one. Joined ones (Hindi, Urdu) can't. */
export const movesApart = (text: string) => !WHOLE.test(text) && !SYLLABLES.test(text);

/** In how many columns `topsOf` measures, for a size of 1. */
export const COLUMNS = 100;
/** How high capital letters are, for a size of 1. */
const CAPITAL = 0.735;
const tops = new WeakMap<WordShape, Float32Array>();
let ruler: CanvasRenderingContext2D | null | undefined;

/** How high the ink of a word reaches above the baseline in each of its columns, for a size of 1. */
export function topsOf(text: string): Float32Array {
  const shape = shapeOf(text);
  let heights = tops.get(shape);
  if (!heights) {
    const w = Math.max(1, Math.ceil(shape.width * COLUMNS));
    const h = 1.2 * COLUMNS;
    // Without a canvas (tests) every letter is a capital.
    heights = new Float32Array(w).fill(CAPITAL);
    if (ruler === undefined) ruler = typeof document === "undefined" ? null : document.createElement("canvas").getContext("2d", { willReadFrequently: true });
    if (ruler) {
      ruler.canvas.width = w;
      ruler.canvas.height = h;
      setType(ruler, COLUMNS);
      drawWord(ruler, text, 0, h, COLUMNS);
      const { data } = ruler.getImageData(0, 0, w, h);
      for (let x = 0; x < w; x++) {
        let y = 0;
        while (y < h && data[(y * w + x) * 4 + 3] < 128) y++;
        heights[x] = (h - y) / COLUMNS;
      }
    }
    tops.set(shape, heights);
  }
  return heights;
}

/** Draws a word from its left edge on the baseline. `setType` comes first. */
export function drawWord(g: CanvasRenderingContext2D, text: string, x: number, y: number, size: number, weight = HEAVY): void {
  for (const letter of shapeOf(text, weight).letters) g.fillText(letter.text, x + letter.at * size, y);
}
