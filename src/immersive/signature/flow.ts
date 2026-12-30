import { clamp, glide, mix } from "./ease";
import { shapeOf } from "./lettering";

/** One letter, in units of the picture: its middle, its baseline and its size. */
export interface Glyph {
  text: string;
  weight: number;
  x: number;
  y: number;
  size: number;
  /** For a size of 1. */
  width: number;
}

/** Letters to cut out of the cover. None at all: a drop. */
export type Shape = readonly Glyph[];

/** A word's letters, from its left edge on the baseline. */
export const glyphsOf = (text: string, x: number, y: number, size: number, weight: number): Glyph[] =>
  shapeOf(text, weight)
    .letters.filter((letter) => letter.text.trim())
    .map((letter) => ({ text: letter.text, weight, x: x + letter.at * size, y, size, width: letter.width }));

/** A letter and the one it flows into. Null is the drop. */
export interface Pair {
  from: Glyph | null;
  to: Glyph | null;
  /** How many pairs each of them is part of: a letter that splits in two still counts once. */
  shared: [from: number, to: number];
  /** When it is its turn, 0 to 1. The flow runs through the word. */
  turn: number;
}

/** What a letter that has to change its form costs, next to the way it goes (in letter sizes). */
const CHANGE = 0.35;

/**
 * Who flows into whom. Everyone has a partner, nobody crosses over, and equal letters find each
 * other when they are close, so they only move. (The cheapest way through all pairs, as in
 * dynamic time warping.)
 */
export function pairsOf(from: Shape, to: Shape): Pair[] {
  const middle = (letters: Shape) => (letters[0].x + letters[letters.length - 1].x) / 2;
  if (!from.length || !to.length) {
    const letters = from.length ? from : to;
    if (!letters.length) return [{ from: null, to: null, shared: [1, 1], turn: 0 }];
    // Out of the drop the inner letters come first; into it they go last.
    const reach = Math.max(1, Math.abs(letters[0].x - middle(letters)));
    return letters.map((glyph) => {
      const away = Math.abs(glyph.x - middle(letters)) / reach;
      return from.length
        ? { from: glyph, to: null, shared: [1, letters.length], turn: 1 - away }
        : { from: null, to: glyph, shared: [letters.length, 1], turn: away };
    });
  }

  const cost = (a: Glyph, b: Glyph) => Math.abs(a.x - b.x) / (a.size + b.size) + (a.text === b.text ? 0 : CHANGE);
  const least: number[][] = [];
  from.forEach((a, i) => {
    least.push(to.map(() => 0));
    to.forEach((b, j) => {
      const before = i || j ? Math.min(least[i - 1]?.[j - 1] ?? Infinity, least[i - 1]?.[j] ?? Infinity, least[i][j - 1] ?? Infinity) : 0;
      least[i][j] = before + cost(a, b);
    });
  });
  const steps: Array<[number, number]> = [];
  for (let [i, j] = [from.length - 1, to.length - 1]; ; ) {
    steps.unshift([i, j]);
    if (!i && !j) break;
    const ways: Array<[number, number]> = [[i - 1, j - 1], [i - 1, j], [i, j - 1]];
    [i, j] = ways.reduce((best, way) => ((least[way[0]]?.[way[1]] ?? Infinity) < (least[best[0]]?.[best[1]] ?? Infinity) ? way : best));
  }

  const places = steps.map(([i, j]) => (from[i].x + to[j].x) / 2);
  const [first, last] = [Math.min(...places), Math.max(...places)];
  return steps.map(([i, j], n) => ({
    from: from[i],
    to: to[j],
    shared: [steps.filter((step) => step[0] === i).length, steps.filter((step) => step[1] === j).length],
    turn: (places[n] - first) / Math.max(1, last - first),
  }));
}

/** How the whole shape stands at one moment. */
export interface Stand {
  /** How far one shape is on its way into the other, at an even pace. */
  u: number;
  /** How far the letters are out of the drop that the whole cover draws together into. */
  born: number;
  /** The drop's radius. */
  radius: number;
}

/** The shutter is open for this many moments; what moves between them is blurred. */
export const MOMENTS = 16;
/** The last letter starts this much later than the first, as a part of the way. */
const LAG = 0.35;
/** The drop's middle is this far over its baseline, for a size of 1: as high as a letter's. */
export const RAISED = 0.35;

/** One pair at every moment, ready for the graphics chip. */
export interface Poured {
  from: Glyph | null;
  to: Glyph | null;
  /** For every moment: middle, baseline, width and size. */
  box: Float32Array;
  /** For every moment: how far it is on its way, how much of a drop it is, and how much it counts. */
  how: Float32Array;
  /** How far it is on its way at the last moment. */
  e: number;
  /** All it may touch: left, top, right, bottom. */
  area: [number, number, number, number];
}

/** `pull`: how much the word draws together half-way, before it spreads out as the new one. */
export function pour(pairs: Pair[], stands: Stand[], drop: [x: number, y: number], pull: number): Poured[] {
  return pairs.map(({ from, to, shared, turn }) => {
    const box = new Float32Array(4 * MOMENTS);
    const how = new Float32Array(4 * MOMENTS);
    const area: Poured["area"] = [Infinity, Infinity, -Infinity, -Infinity];
    let e = 0;
    stands.forEach(({ u, born, radius }, i) => {
      e = glide(clamp(u * (1 + LAG) - LAG * turn));
      const round = { x: drop[0], y: drop[1] + RAISED * 2 * radius, size: 2 * radius, width: 1 };
      const [a, b] = [from ?? round, to ?? round];
      const bump = from && to ? pull * 4 * e * (1 - e) : 0;
      const blend = (of: (glyph: typeof round) => number, squeeze: number, center: number) => {
        const letter = center + (mix(of(a), of(b), e) - center) * squeeze;
        return mix(of(round), letter, born);
      };
      const x = blend((glyph) => glyph.x, 1 - bump, drop[0]);
      const y = blend((glyph) => glyph.y, 1 + 0.3 * bump, drop[1]);
      const size = blend((glyph) => glyph.size, 1 + 0.3 * bump, 0);
      const width = blend((glyph) => glyph.width * glyph.size, 1 - bump, 0);
      box.set([x, y, width, size], 4 * i);
      how.set([e, 1 - born, mix(1 / pairs.length, mix(1 / shared[0], 1 / shared[1], e), born), 0], 4 * i);
      const reach = width / 2 + 0.16 * size;
      area[0] = Math.min(area[0], x - reach);
      area[1] = Math.min(area[1], y - 1.2 * size);
      area[2] = Math.max(area[2], x + reach);
      area[3] = Math.max(area[3], y + 0.5 * size);
    });
    return { from, to, box, how, e, area };
  });
}
