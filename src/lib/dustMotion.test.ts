import { describe, expect, it } from "vitest";
import type { KineticWord } from "./kineticWords";
import {
  DUST,
  arrival,
  dissolve,
  easeOutBack,
  gapDissolveAt,
  makeParticles,
  particleAt,
  rippleFires,
  rippleOffset,
  sampleMask,
  wellOffset,
  particleShare,
  wordTiming,
  type DustParticle,
} from "./dustMotion";

function word(text: string, start: number, end: number, last = false): KineticWord {
  return { text, start, end, line: 0, first: false, last };
}

const P: DustParticle = { tx: 400, ty: 300, sx: 100, sy: 800, delay: 0.05, dur: 0.35, lag: 0.1, seed: 0.37, size: 1.2 };

/** A w x h one-byte mask with an opaque rectangle. */
function rectMask(w: number, h: number, x0: number, y0: number, x1: number, y1: number): Uint8ClampedArray {
  const m = new Uint8ClampedArray(w * h);
  for (let y = y0; y < y1; y++) for (let x = x0; x < x1; x++) m[y * w + x] = 255;
  return m;
}

describe("easeOutBack", () => {
  it("starts at 0, ends at exactly 1 and overshoots in between", () => {
    expect(easeOutBack(0, DUST.OVERSHOOT)).toBe(0);
    expect(easeOutBack(1, DUST.OVERSHOOT)).toBe(1);
    expect(Math.max(...[0.6, 0.7, 0.8, 0.9].map((x) => easeOutBack(x, DUST.OVERSHOOT)))).toBeGreaterThan(1);
  });
});

describe("arrival", () => {
  it("lands exactly on the target when k = 1", () => {
    const end = P.delay + P.dur;
    for (const t of [end, end + 0.5, 10]) {
      const a = arrival(P, t);
      expect(a.x).toBe(P.tx);
      expect(a.y).toBe(P.ty);
      expect(a.a).toBe(1);
    }
  });

  it("is invisible before the onset and at the start", () => {
    expect(arrival(P, -0.5).a).toBe(0);
    expect(arrival(P, 0).a).toBe(0);
    const a = arrival(P, -0.5);
    expect(a.x).toBe(P.sx);
    expect(a.y).toBe(P.sy);
  });

  it("lands sooner on fast lyrics", () => {
    const t = (P.delay + P.dur) * 0.5;
    expect(arrival(P, t, 0.5).x).toBe(P.tx);
    expect(arrival(P, t).x).not.toBe(P.tx);
  });
});

describe("dissolve", () => {
  it("starts in place and fully opaque", () => {
    const d = dissolve(P, 5, 5);
    expect(d.x).toBe(P.tx);
    expect(d.y).toBe(P.ty);
    expect(d.a).toBe(1);
    expect(d.size).toBe(1);
  });

  it("rises and fades to 0 by 1.8 s", () => {
    for (const seed of [0, 0.1, 0.5, 0.99]) {
      for (const lag of [0, DUST.LAG_MAX]) {
        const p = { ...P, seed, lag };
        const mid = dissolve(p, 1 + lag, 0);
        expect(mid.y).toBeLessThan(p.ty);
        expect(mid.a).toBeGreaterThan(0);
        const end = dissolve(p, 1.8, 0);
        expect(end.a).toBe(0);
        expect(end.y).toBeLessThan(p.ty - 100);
        expect(end.size).toBeCloseTo(1 - DUST.SHRINK);
      }
    }
  });
});

describe("rippleOffset", () => {
  const onset = { t: 0, x: 0, y: 0 };
  const t = 0.5;
  const front = t * DUST.RIPPLE_SPEED;

  it("is zero far from the ring", () => {
    for (const r of [front - 400, front + 400]) {
      const o = rippleOffset({ x: r, y: 0 }, [onset], t, 1);
      expect(Math.hypot(o.x, o.y)).toBeLessThan(1e-3);
    }
  });

  it("is largest at the front and pushes outward", () => {
    const at = rippleOffset({ x: front, y: 0 }, [onset], t, 1);
    expect(at.x).toBeGreaterThan(0);
    for (const r of [front - 60, front - 20, front + 20, front + 60]) {
      expect(rippleOffset({ x: r, y: 0 }, [onset], t, 1).x).toBeLessThan(at.x);
    }
    expect(at.x).toBeLessThanOrEqual(DUST.RIPPLE_PUSH);
  });

  it("scales with amount and ignores future and old onsets", () => {
    const full = rippleOffset({ x: front, y: 0 }, [onset], t, 1).x;
    expect(rippleOffset({ x: front, y: 0 }, [onset], t, 0.5).x).toBeCloseTo(full / 2);
    expect(rippleOffset({ x: front, y: 0 }, [{ ...onset, t: 1 }], t, 1).x).toBe(0);
    expect(rippleOffset({ x: 100, y: 0 }, [{ ...onset, t: -5 }], t, 1).x).toBe(0);
  });
});

describe("wellOffset", () => {
  it("is zero when strength is zero", () => {
    const o = wellOffset({ x: 120, y: 40 }, { x: 100, y: 100 }, 2, 0, 400);
    expect(o).toEqual({ x: 0, y: 0 });
  });

  it("is zero outside the radius", () => {
    expect(wellOffset({ x: 600, y: 100 }, { x: 100, y: 100 }, 2, 1, 400)).toEqual({ x: 0, y: 0 });
  });

  it("turns and pulls in near the centre", () => {
    const c = { x: 0, y: 0 };
    const p = { x: 100, y: 0 };
    const o = wellOffset(p, c, 2, 1, 400);
    expect(Math.hypot(p.x + o.x, p.y + o.y)).toBeLessThan(100);
    expect(Math.abs(o.y)).toBeGreaterThan(0);
    expect(Math.hypot(p.x + o.x, p.y + o.y)).toBeGreaterThan(100 - DUST.WELL_PULL - 1e-6);
  });
});

describe("sampleMask", () => {
  const w = 120;
  const h = 60;
  const mask = rectMask(w, h, 20, 10, 100, 50);

  it("is the same for the same seed", () => {
    const a = sampleMask(mask, w, h, DUST.STEP, 7, 10000);
    const b = sampleMask(mask, w, h, DUST.STEP, 7, 10000);
    expect(a.length).toBeGreaterThan(0);
    expect(Array.from(a)).toEqual(Array.from(b));
    expect(Array.from(sampleMask(mask, w, h, DUST.STEP, 8, 10000))).not.toEqual(Array.from(a));
  });

  it("only returns points inside the mask", () => {
    const pts = sampleMask(mask, w, h, DUST.STEP, 3, 10000);
    for (let i = 0; i < pts.length; i += 2) {
      expect(mask[Math.floor(pts[i + 1]) * w + Math.floor(pts[i])]).toBeGreaterThanOrEqual(DUST.THRESHOLD);
    }
  });

  it("reads the alpha channel of RGBA data", () => {
    const rgba = new Uint8ClampedArray(w * h * 4);
    for (let i = 0; i < w * h; i++) rgba[i * 4 + 3] = mask[i];
    expect(Array.from(sampleMask(rgba, w, h, DUST.STEP, 3, 10000))).toEqual(Array.from(sampleMask(mask, w, h, DUST.STEP, 3, 10000)));
  });

  it("respects the cap, deterministically", () => {
    const full = sampleMask(mask, w, h, 1, 5, 1e6).length / 2;
    for (const cap of [1, 50, 333]) {
      expect(cap).toBeLessThan(full);
      const a = sampleMask(mask, w, h, 1, 5, cap);
      expect(a.length / 2).toBeLessThanOrEqual(cap);
      expect(a.length / 2).toBeGreaterThan(cap * 0.5);
      expect(Array.from(sampleMask(mask, w, h, 1, 5, cap))).toEqual(Array.from(a));
    }
    expect(sampleMask(mask, w, h, 1, 5, 0).length).toBe(0);
  });
});

describe("wordTiming", () => {
  const flight = DUST.DELAY_MAX + DUST.DUR_MAX;

  it("lands each word well before the next one starts, scaling smoothly with the gap", () => {
    const words = [word("a", 0, 0.1), word("b", 0.15, 0.3), word("c", 0.55, 1), word("d", 1.75, 2), word("e", 2.1, 2.4)];
    for (const i of [0, 1, 2, 3]) {
      const gap = words[i + 1].start - words[i].start;
      const { scale, readBy } = wordTiming(words, i);
      // the slowest particle lands within ~55% of the gap (never below the minimum scale)
      expect(flight * scale).toBeLessThanOrEqual(Math.max(0.55 * gap, flight * DUST.MIN_SCALE) + 1e-9);
      // the crisp text is readable within 70% of the gap
      expect(readBy).toBeLessThanOrEqual(Math.max(0.7 * gap, DUST.READ_BY_MIN) + 1e-9);
    }
    // a slow word keeps the full flight
    expect(wordTiming(words, 2).scale).toBe(1);
    expect(wordTiming(words, 2).readBy).toBe(DUST.READ_BY);
    // the last word keeps the full flight
    expect(wordTiming(words, 4)).toEqual({ scale: 1, readBy: DUST.READ_BY });
  });

  it("never speeds a faster word up less than a slower one", () => {
    let prev = { scale: 0, readBy: 0 };
    for (let gap = 0.08; gap <= 1.5; gap += 0.02) {
      const t = wordTiming([word("a", 0, 0.05), word("b", gap, gap + 0.1)], 0);
      expect(t.scale).toBeGreaterThanOrEqual(prev.scale);
      expect(t.readBy).toBeGreaterThanOrEqual(prev.readBy);
      prev = t;
    }
  });
});

describe("wordTiming for line units", () => {
  const unit = (line: number, k: number, start: number, end: number): KineticWord => ({
    text: `row ${k}`,
    start: start + k * 0.06,
    end,
    line,
    first: k === 0,
    last: false,
    unit: "line",
  });

  it("times a line's rows by the gap to the next line, not the row cascade", () => {
    const words = [unit(0, 0, 0, 0.5), unit(0, 1, 0, 0.5), unit(0, 2, 0, 0.5), unit(1, 0, 0.5, 2)];
    const flight = DUST.DELAY_MAX + DUST.DUR_MAX;
    const first = wordTiming(words, 0);
    // gap to the next line is 0.5 s
    expect(first.scale).toBeCloseTo(Math.min(1, (DUST.FLIGHT_SHARE * 0.5) / flight));
    expect(first.readBy).toBeCloseTo(Math.min(DUST.READ_BY, DUST.READ_SHARE * 0.5));
    // every row of the line gets the same timing
    expect(wordTiming(words, 1)).toEqual(first);
    expect(wordTiming(words, 2)).toEqual(first);
    // a slow line keeps the full flight on every row
    const slow = [unit(0, 0, 0, 3), unit(0, 1, 0, 3), unit(1, 0, 3, 5)];
    expect(wordTiming(slow, 0)).toEqual(wordTiming(slow, 1));
    expect(wordTiming(slow, 0).scale).toBe(1);
  });
});

describe("particleShare", () => {
  it("gives fast words fewer particles, slow and last words the full budget", () => {
    const words = [word("a", 0, 0.1), word("b", 0.12, 0.3), word("c", 0.45, 1.5), word("d", 2, 2.4)];
    expect(particleShare(words, 0)).toBe(DUST.SHARE_MIN);
    expect(particleShare(words, 1)).toBeLessThan(1);
    expect(particleShare(words, 2)).toBe(1);
    expect(particleShare(words, 3)).toBe(1);
  });
});

describe("makeParticles", () => {
  it("places targets on the mask points and lands 90% within the read-by time", () => {
    const pts = new Float32Array([0, 0, 30, 15, 60, 30]);
    const frame = { ox: 300, oy: 150, scale: 1.5, cx: 220, cy: 110, halfW: 40, halfH: 20, screenW: 1600, seed: 9 };
    const { data, count, land90 } = makeParticles(pts, frame);
    expect(count).toBe(3);
    const p = particleAt(data, 1);
    expect(p.tx).toBeCloseTo(220);
    expect(p.ty).toBeCloseTo(110);
    expect(land90).toBeLessThanOrEqual(DUST.DELAY_MAX + DUST.DUR_MAX);
    expect(Array.from(makeParticles(pts, frame).data)).toEqual(Array.from(data));
  });
});

describe("line ends and ripples", () => {
  it("dissolves a line before a long pause only", () => {
    const words = [word("a", 0, 0.5), word("b", 0.6, 1, true), word("c", 5, 5.4, true), word("d", 6, 6.5, true)];
    expect(gapDissolveAt(words, 0)).toBe(Infinity);
    expect(gapDissolveAt(words, 1)).toBeCloseTo(Math.max(1 + DUST.GAP_HOLD, 0.6 + DUST.GAP_MIN_SHOW));
    expect(gapDissolveAt(words, 2)).toBe(Infinity); // only a 0.6 s pause
    expect(gapDissolveAt(words, 3)).toBeGreaterThan(6.5); // song end
  });

  it("never fires more than three ripples a second", () => {
    const words = Array.from({ length: 20 }, (_, i) => word("x", i * 0.1, i * 0.1 + 0.1));
    const fires = rippleFires(words);
    const times = words.filter((_, i) => fires[i]).map((w) => w.start);
    for (let i = 1; i < times.length; i++) expect(times[i] - times[i - 1]).toBeGreaterThanOrEqual(DUST.RIPPLE_GAP - 1e-9);
    expect(fires[0]).toBe(true);
  });
});
