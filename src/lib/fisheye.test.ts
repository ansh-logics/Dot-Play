import { describe, expect, it } from "vitest";
import type { KineticWord } from "./kineticWords";
import {
  LENS,
  lensLines,
  lensSample,
  lensStrength,
  lineIndexAt,
  stepSpring,
  wordsPerSecond,
  type Spring,
} from "./fisheye";

function word(text: string, start: number, end: number, line: number): KineticWord {
  return { text, start, end, line, first: false, last: false };
}

/** Evenly spaced words, `perLine` to a line. */
function track(count: number, gap: number, from = 1, perLine = 4): KineticWord[] {
  const out: KineticWord[] = [];
  for (let i = 0; i < count; i++) {
    const s = from + i * gap;
    out.push(word(`w${i}`, s, s + gap * 0.8, Math.floor(i / perLine)));
  }
  return out;
}

const activeAt = (words: KineticWord[], t: number) => {
  let a = -1;
  for (let i = 0; i < words.length; i++) if (words[i].start <= t) a = i;
  return a;
};

describe("lensLines", () => {
  it("groups words by line in order", () => {
    const words = [
      word("hello", 0, 0.5, 0),
      word("there", 0.5, 1, 0),
      word("big", 2, 2.4, 2),
      word("bright", 2.4, 2.8, 2),
      word("world", 2.8, 3.2, 2),
      word("again", 4, 4.5, 5),
    ];
    const lines = lensLines(words);
    expect(lines).toEqual([
      { line: 0, from: 0, to: 1, text: "hello there" },
      { line: 2, from: 2, to: 4, text: "big bright world" },
      { line: 5, from: 5, to: 5, text: "again" },
    ]);
    expect(lineIndexAt(lines, -1)).toBe(-1);
    expect(lineIndexAt(lines, 0)).toBe(0);
    expect(lineIndexAt(lines, 1)).toBe(0);
    expect(lineIndexAt(lines, 3)).toBe(1);
    expect(lineIndexAt(lines, 5)).toBe(2);
  });

  it("handles no words", () => {
    expect(lensLines([])).toEqual([]);
    expect(lineIndexAt([], 0)).toBe(-1);
  });
});

describe("lensSample", () => {
  const R = 0.42;
  const s = LENS.STRENGTH;

  it("is continuous at the rim and identity outside", () => {
    expect(lensSample(R, R, s)).toBeCloseTo(R, 12);
    expect(lensSample(R - 1e-6, R, s)).toBeCloseTo(R, 5);
    expect(lensSample(0.6, R, s)).toBe(0.6);
  });

  it("magnifies 1 / (1 - s) at the centre", () => {
    const d = 1e-5;
    expect(d / lensSample(d, R, s)).toBeCloseTo(1 / (1 - s), 4);
    expect(lensSample(0, R, s)).toBe(0);
  });

  it("is monotonic inside the lens", () => {
    let prev = -1;
    for (let d = 0; d <= R; d += R / 200) {
      const v = lensSample(d, R, s);
      expect(v).toBeGreaterThanOrEqual(prev);
      prev = v;
    }
  });
});

describe("stepSpring", () => {
  it("converges without overshoot", () => {
    let st: Spring = { pos: 0, vel: 0 };
    for (let i = 0; i < 600; i++) {
      st = stepSpring(st, 1, 1 / 60);
      expect(st.pos).toBeLessThanOrEqual(1 + 1e-9);
    }
    expect(st.pos).toBeCloseTo(1, 4);
  });

  it("respects the max speed", () => {
    let st: Spring = { pos: 0, vel: 0 };
    const dt = 1 / 60;
    for (let i = 0; i < 600; i++) {
      const next = stepSpring(st, 20, dt);
      expect(Math.abs(next.vel)).toBeLessThanOrEqual(LENS.MAX_LINES_PER_S + 1e-9);
      expect(Math.abs(next.pos - st.pos)).toBeLessThanOrEqual(LENS.MAX_LINES_PER_S * dt + 1e-9);
      st = next;
    }
  });

  it("stays stable with a large dt and returns a new object", () => {
    let st: Spring = { pos: 5, vel: 0 };
    const first = stepSpring(st, 0, 0.1);
    expect(first).not.toBe(st);
    for (let i = 0; i < 200; i++) {
      st = stepSpring(st, 0, 0.1);
      expect(Number.isFinite(st.pos)).toBe(true);
      expect(st.pos).toBeGreaterThanOrEqual(-1e-9);
    }
    expect(st.pos).toBeCloseTo(0, 4);
  });
});

describe("wordsPerSecond", () => {
  it("reads the local rate and falls back to 2", () => {
    expect(wordsPerSecond(track(20, 0.25), 10)).toBeCloseTo(4, 6);
    expect(wordsPerSecond(track(1, 0.25), 0)).toBe(2);
    expect(wordsPerSecond([], 0)).toBe(2);
  });
});

describe("lensStrength", () => {
  function sweep(words: KineticWord[], amount: number, until: number) {
    const out: number[] = [];
    for (let t = 0; t <= until; t += 1 / 120) out.push(lensStrength(words, activeAt(words, t), t, amount, false));
    return out;
  }

  // Slow phrase, a long gap, then fast rap, then the song tail.
  const words = [
    ...track(8, 0.6, 1),
    ...track(30, 0.12, 12, 6).map((w) => ({ ...w, line: w.line + 10 })),
  ];

  it("stays bounded and continuous over time", () => {
    for (const amount of [0, 0.5, 1]) {
      const vals = sweep(words, amount, 25);
      for (let i = 0; i < vals.length; i++) {
        expect(Number.isFinite(vals[i])).toBe(true);
        expect(vals[i]).toBeGreaterThanOrEqual(0);
        expect(vals[i]).toBeLessThanOrEqual(0.5);
        if (i > 0) expect(Math.abs(vals[i] - vals[i - 1])).toBeLessThan(0.02);
      }
    }
  });

  it("relaxes toward the idle strength in long gaps", () => {
    const t = 8; // middle of the 5.8 s gap
    const s = lensStrength(words, activeAt(words, t), t, 1, false);
    const float = LENS.IDLE_FLOAT * Math.sin((2 * Math.PI * t) / LENS.IDLE_PERIOD);
    expect(s).toBeCloseTo(LENS.IDLE_STRENGTH + float, 3);
  });

  it("is constant when motion is reduced", () => {
    for (let t = 0; t < 20; t += 0.37) {
      expect(lensStrength(words, activeAt(words, t), t, 1, true)).toBe(LENS.REDUCED_STRENGTH);
    }
  });

  it("breathes less on fast rap than on a slow line", () => {
    const slow = track(12, 1);
    const fast = track(40, 0.1);
    const peak = (ws: KineticWord[], i: number) => {
      let best = 0;
      for (let t = ws[i].start; t < ws[i].start + 0.1; t += 1 / 240) {
        best = Math.max(best, lensStrength(ws, i, t, 1, false) - LENS.STRENGTH);
      }
      return best;
    };
    const slowBreath = peak(slow, 6);
    const fastBreath = peak(fast, 20);
    expect(slowBreath).toBeGreaterThan(0);
    expect(fastBreath).toBeLessThan(slowBreath);
  });

  it("survives bad input", () => {
    expect(lensStrength([], -1, 3, NaN, false)).toBeGreaterThan(0);
    expect(Number.isFinite(lensStrength(words, 3, NaN, 1, false))).toBe(true);
  });
});
