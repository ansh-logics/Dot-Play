import { describe, expect, it } from "vitest";
import type { KineticWord } from "./kineticWords";
import { MOTION, buildMotionTrack, cameraAt, glyphUnits, hash32, isFiller, leadIndex, phaseAt, swingHalf, wordHit } from "./kineticMotion";

type Spec = [text: string, start: number, end: number, line: number];

function mk(specs: Spec[]): KineticWord[] {
  return specs.map(([text, start, end, line], i) => ({
    text,
    start,
    end,
    line,
    first: i === 0 || specs[i - 1][3] !== line,
    last: i === specs.length - 1 || specs[i + 1][3] !== line,
  }));
}

const TEXTS = ["river", "stone", "light", "glass", "ember", "night", "cloud", "storm"];

/** Evenly spaced words, eight to a line. */
function steady(count: number, spacing: number, dur: number, t0 = 1, line0 = 0): Spec[] {
  return Array.from({ length: count }, (_, i) => [
    TEXTS[i % TEXTS.length],
    t0 + i * spacing,
    t0 + i * spacing + dur,
    line0 + Math.floor(i / 8),
  ]);
}

const fast = () => buildMotionTrack(mk(steady(40, 0.2, 0.18)));
const slow = () => buildMotionTrack(mk(steady(40, 0.9, 0.5)));

/** About 20 s: a fast run, a long gap, a slow run with one held word. */
function mixed(): KineticWord[] {
  const a = steady(32, 0.2, 0.18, 1, 0);
  const b = steady(10, 0.9, 0.5, 10.5, 10);
  b[4] = ["forever", b[4][1], b[4][1] + 0.85, b[4][3]];
  const c = steady(8, 0.35, 0.3, 20, 20);
  return mk([...a, ...b, ...c]);
}

describe("helpers", () => {
  it("hash32 is stable and depends on the index", () => {
    expect(hash32(3, "hello")).toBe(hash32(3, "hello"));
    expect(hash32(0, "a")).not.toBe(hash32(1, "a"));
  });

  it("isFiller spots small connecting words", () => {
    for (const w of ["the", "The,", "I", "ka"]) expect(isFiller(w)).toBe(true);
    expect(isFiller("midnight")).toBe(false);
  });

  it("swingHalf is one swing per four words, within limits", () => {
    expect(swingHalf(0.2)).toBeCloseTo(0.8);
    expect(swingHalf(0.5)).toBeCloseTo(2);
    expect(swingHalf(0.05)).toBe(MOTION.HALF_LO);
    expect(swingHalf(2)).toBe(MOTION.HALF_HI);
  });

  it("glyphUnits counts wide scripts as wider", () => {
    expect(glyphUnits("hello")).toBe(5);
    expect(glyphUnits("사랑해")).toBeCloseTo(4.65);
    expect(glyphUnits("ありがとう")).toBeCloseTo(7.75);
    expect(glyphUnits("愛 me")).toBeCloseTo(4.55);
  });
});

describe("buildMotionTrack tempo", () => {
  it("handles empty input", () => {
    const track = buildMotionTrack([]);
    expect(track.n).toBe(0);
    expect(cameraAt(track, 5)).toEqual({ x: 0, y: 0, tilt: 0, roll: 0, scale: 1 });
  });

  it("maps word speed to swing speed", () => {
    const f = fast();
    const s = slow();
    const fh = f.half[f.n - 1];
    const sh = s.half[s.n - 1];
    expect(f.energy[f.n - 1]).toBeGreaterThan(0.9);
    expect(fh).toBeCloseTo(0.8, 5);
    expect(s.energy[s.n - 1]).toBeLessThan(0.1);
    expect(sh).toBeCloseTo(MOTION.HALF_HI, 5);
    expect(fh).toBeLessThan(sh / 2);
  });

  it("sways faster for every step up in word speed", () => {
    const halves = [0.9, 0.7, 0.6, 0.5, 0.4, 0.35, 0.3, 0.25, 0.2, 0.15].map((spacing) => {
      const track = buildMotionTrack(mk(steady(40, spacing, spacing * 0.8)));
      return track.half[track.n - 1];
    });
    for (let k = 1; k < halves.length; k++) expect(halves[k]).toBeLessThanOrEqual(halves[k - 1]);
    // the common singing range is spread out, not bunched
    expect(halves[2] / halves[8]).toBeGreaterThan(2.5);
    expect(halves[halves.length - 1]).toBeGreaterThanOrEqual(MOTION.HALF_LO);
  });

  it("eases into a new tempo instead of stepping", () => {
    const a = steady(16, 0.6, 0.5, 1, 0);
    const b = steady(32, 0.2, 0.18, 1 + 16 * 0.6, 2);
    const c = steady(16, 0.6, 0.5, b[31][1] + 0.6, 6);
    const track = buildMotionTrack(mk([...a, ...b, ...c]));
    expect(track.half[4]).toBeGreaterThan(2 * track.half[40]);
    const dt = 1 / 120;
    const end = c[15][2] + 3;
    let prevPhase = phaseAt(track, 0);
    let prevVel = NaN;
    for (let t = dt; t <= end; t += dt) {
      const p = phaseAt(track, t);
      const v = (p - prevPhase) / dt;
      expect(v).toBeGreaterThan(0);
      if (!Number.isNaN(prevVel)) expect(Math.abs(v - prevVel)).toBeLessThan(0.05);
      prevPhase = p;
      prevVel = v;
    }
  });

  it("phase always moves forward", () => {
    const track = buildMotionTrack(mixed());
    expect(track.phase.length).toBe(track.n + 1);
    for (let i = 0; i < track.n; i++) expect(track.phase[i + 1]).toBeGreaterThan(track.phase[i]);
  });

  it("drifts slowly across a long gap", () => {
    const a = steady(8, 0.3, 0.25, 1, 0);
    const b = steady(8, 0.3, 0.25, a[7][1] + 8, 1);
    const track = buildMotionTrack(mk([...a, ...b]));
    const adv = track.phase[8] - track.phase[7];
    const gap = track.gap[7];
    const idle = 1 / MOTION.IDLE_HALF;
    // two ramps to and from the idle speed, idle in between
    const plain = (MOTION.RAMP * (track.vel[7] + idle)) / 2 + (gap - 2 * MOTION.RAMP) * idle + (MOTION.RAMP * (idle + track.vel[8])) / 2;
    expect(Math.abs(adv - plain)).toBeLessThanOrEqual(0.5 + 1e-9);
    expect(adv).toBeLessThan(gap * idle + 1.5);
  });

  it("survives words that start together", () => {
    // a duet: the second voice doubles some words at the same instant
    const specs = steady(24, 0.3, 0.25, 1, 0);
    const doubled: Spec[] = [];
    specs.forEach((w, i) => {
      doubled.push(w);
      if (i % 3 === 1) doubled.push([w[0], w[1], w[2] + 0.1, w[3]]);
    });
    const track = buildMotionTrack(mk(doubled));
    for (let i = 0; i < track.n; i++) {
      expect(track.phase[i + 1]).toBeGreaterThanOrEqual(track.phase[i]);
      expect(Number.isFinite(track.half[i])).toBe(true);
      expect(Number.isFinite(track.energy[i])).toBe(true);
    }
    for (const w of doubled) {
      for (const t of [w[1] - 0.001, w[1], w[1] + 0.001]) {
        const c = cameraAt(track, t);
        expect(Number.isFinite(c.x)).toBe(true);
        expect(Number.isFinite(c.scale)).toBe(true);
        expect(Math.abs(c.x)).toBeLessThanOrEqual(1);
      }
    }
    const dt = 1 / 120;
    let prev = cameraAt(track, 0).x;
    for (let t = dt; t <= 10; t += dt) {
      const x = cameraAt(track, t).x;
      expect(Math.abs(x - prev)).toBeLessThan(0.12);
      prev = x;
    }
  });

  it("copes with a song that has no usable intervals", () => {
    // single-word lines three seconds apart
    const specs: Spec[] = Array.from({ length: 8 }, (_, i) => [TEXTS[i], 2 + i * 3, 2.6 + i * 3, i]);
    const track = buildMotionTrack(mk(specs));
    for (let i = 0; i < track.n; i++) {
      expect(track.half[i]).toBeGreaterThanOrEqual(MOTION.HALF_LO);
      expect(track.half[i]).toBeLessThanOrEqual(MOTION.HALF_HI);
      expect(track.energy[i]).toBeGreaterThanOrEqual(0);
      expect(track.energy[i]).toBeLessThanOrEqual(1);
      expect(track.phase[i + 1]).toBeGreaterThan(track.phase[i]);
    }
    expect(track.cards).toHaveLength(8);
    for (let t = 0; t <= 30; t += 0.05) {
      const c = cameraAt(track, t);
      expect(Math.abs(c.x)).toBeLessThanOrEqual(1);
      expect(c.scale).toBeGreaterThanOrEqual(1);
      expect(c.scale).toBeLessThanOrEqual(1.111);
    }
  });

  it("lands a new line on a camera reversal", () => {
    const a = steady(8, 0.3, 0.25, 1, 0);
    // a gap whose natural landing is close enough to a reversal to be nudged onto it
    const b = steady(8, 0.3, 0.25, a[7][1] + 1.6, 1);
    const track = buildMotionTrack(mk([...a, ...b]));
    const p = track.phase[8];
    expect(track.nudge[7]).not.toBe(0);
    expect(Math.abs(p - Math.floor(p) - 0.5)).toBeLessThan(1e-9);
    expect(phaseAt(track, b[0][1])).toBeCloseTo(p, 9);
  });

  it("ignores evenly split lines for tempo", () => {
    const a = steady(16, 0.3, 0.25, 1, 0);
    const t0 = a[15][1] + 0.3;
    const even: Spec[] = Array.from({ length: 6 }, (_, i) => [TEXTS[i], t0 + i * 0.6, t0 + (i + 1) * 0.6, 2]);
    const b = steady(16, 0.3, 0.25, t0 + 3.6, 3);
    const track = buildMotionTrack(mk([...a, ...even, ...b]));
    for (let i = 16; i < 22; i++) expect(track.half[i]).toBe(track.half[15]);
  });
});

describe("cameraAt", () => {
  it("is continuous and bounded", () => {
    const track = buildMotionTrack(mixed());
    const dt = 1 / 120;
    let prev = cameraAt(track, 0).x;
    for (let t = dt; t <= 24; t += dt) {
      const c = cameraAt(track, t);
      expect(Math.abs(c.x - prev)).toBeLessThan(0.12);
      expect(Math.abs(c.x)).toBeLessThanOrEqual(1);
      expect(c.scale).toBeGreaterThanOrEqual(1);
      expect(c.scale).toBeLessThanOrEqual(1.111);
      prev = c.x;
    }
  });

  it("is a pure function of time", () => {
    const track = buildMotionTrack(mixed());
    const early = cameraAt(track, 3.21);
    expect(cameraAt(track, 3.21)).toEqual(early);
    const late = cameraAt(track, 15.5);
    expect(cameraAt(track, 3.21)).toEqual(early);
    expect(cameraAt(track, 15.5)).toEqual(late);
  });

  it("stays sane outside the lyrics", () => {
    const track = buildMotionTrack(mixed());
    const before = cameraAt(track, 0.2);
    const after = cameraAt(track, 90);
    expect(Number.isFinite(before.x)).toBe(true);
    expect(before.scale).toBe(1);
    expect(Number.isFinite(after.x)).toBe(true);
  });

  it("scales camera motion by amount", () => {
    const track1 = buildMotionTrack(mixed(), { amount: 1 });
    const track03 = buildMotionTrack(mixed(), { amount: 0.3 });
    expect(track1.amount).toBe(1);
    expect(track03.amount).toBe(0.3);

    for (let t = 0; t <= 24; t += 0.1) {
      const c1 = cameraAt(track1, t);
      const c03 = cameraAt(track03, t);

      expect(Math.abs(c03.x)).toBeLessThanOrEqual(0.3 * Math.abs(c1.x) + 1e-9);
      expect(c03.scale - 1).toBeLessThanOrEqual(0.3 * (c1.scale - 1) + 1e-9);
    }
  });
});

describe("cards", () => {
  it("cover every word, stay in one line, and vary placement", () => {
    const words = mixed();
    const track = buildMotionTrack(words);
    let next = 0;
    track.cards.forEach((card, ci) => {
      expect(card.from).toBe(next);
      expect(card.to).toBeGreaterThanOrEqual(card.from);
      expect(card.to - card.from + 1).toBeLessThanOrEqual(7);
      for (let i = card.from; i <= card.to; i++) {
        expect(words[i].line).toBe(words[card.from].line);
        expect(track.cardOf[i]).toBe(ci);
      }
      if (ci > 0) expect(card.align).not.toBe(track.cards[ci - 1].align);
      next = card.to + 1;
    });
    expect(next).toBe(track.n);
  });

  it("still cover every word when two lines interleave", () => {
    // two voices whose words alternate
    const specs: Spec[] = Array.from({ length: 16 }, (_, i) => [TEXTS[i % 8], 1 + i * 0.25, 1.2 + i * 0.25, i % 2]);
    const words = mk(specs);
    const track = buildMotionTrack(words);
    let next = 0;
    track.cards.forEach((card, ci) => {
      expect(card.from).toBe(next);
      let rowNext = card.from;
      for (const row of card.rows) {
        expect(row.from).toBe(rowNext);
        rowNext = row.to + 1;
      }
      expect(rowNext).toBe(card.to + 1);
      for (let i = card.from; i <= card.to; i++) {
        expect(track.cardOf[i]).toBe(ci);
        expect(words[i].line).toBe(words[card.from].line);
      }
      next = card.to + 1;
    });
    expect(next).toBe(track.n);
  });

  it("size wide-script rows so they fit", () => {
    const lyric: Spec[] = [
      ["사랑해", 1, 1.2, 0],
      ["너를", 1.25, 1.45, 0],
      ["정말", 1.5, 1.7, 0],
      ["많이", 1.75, 1.95, 0],
    ];
    const hangul = buildMotionTrack(mk(lyric));
    for (const card of hangul.cards) {
      for (const row of card.rows) {
        let units = row.to - row.from; // spaces
        for (let i = row.from; i <= row.to; i++) units += glyphUnits(lyric[i][0]);
        expect(row.chars).toBeCloseTo(units);
      }
    }
    const kana = buildMotionTrack(mk([["ありがとうございます", 1, 2, 0]]));
    // ten kana are about ten em wide: the row must count at least 15 Latin units
    expect(kana.cards[0].rows[0].chars).toBeCloseTo(15.5);
    for (const card of hangul.cards) {
      for (const row of card.rows) if (row.tier !== "hero" && row.to > row.from) expect(row.chars).toBeLessThanOrEqual(14);
    }
  });

  it("break on a pause inside a line", () => {
    const track = buildMotionTrack(
      mk([
        ["river", 1, 1.2, 0],
        ["stone", 1.25, 1.45, 0],
        ["light", 2.3, 2.5, 0],
        ["glass", 2.55, 2.75, 0],
      ]),
    );
    expect(track.cardOf[2]).not.toBe(track.cardOf[1]);
  });

  it("make a held word the hero", () => {
    const words = mk([
      ["and", 1, 1.25, 0],
      ["then", 1.3, 1.55, 0],
      ["falling", 1.6, 2.8, 0],
      ["down", 2.85, 3.1, 0],
      ["again", 3.15, 3.4, 0],
    ]);
    const track = buildMotionTrack(words);
    const card = track.cards[track.cardOf[2]];
    expect(card.hero).toBe(2);
    expect(card.rows.find((r) => r.from === 2)).toMatchObject({ from: 2, to: 2, tier: "hero", heavy: true });
    expect(track.motion[2].entrance).toBe("snap");
    expect(track.motion[2].hold).toBeGreaterThan(0);
    for (const c of track.cards) if (c.hero >= 0) expect(isFiller(words[c.hero].text)).toBe(false);
  });

  it("never picks a filler as hero, even when held", () => {
    const words = mk([
      ["walking", 1, 1.25, 0],
      ["home", 1.3, 1.55, 0],
      ["to", 1.6, 2.8, 0],
      ["sleep", 2.85, 3.1, 0],
    ]);
    const track = buildMotionTrack(words);
    for (const c of track.cards) expect(c.hero).not.toBe(2);
  });

  it("lay out rows by size and filler", () => {
    const words = mk([
      ["of", 1, 1.18, 0],
      ["the", 1.2, 1.38, 0],
      ["midnight", 1.4, 1.58, 0],
      ["city", 1.6, 1.78, 0],
    ]);
    const track = buildMotionTrack(words);
    expect(track.cards).toHaveLength(1);
    expect(track.cards[0].rows[0]).toMatchObject({ from: 0, to: 1, tier: "small", heavy: false, chars: 6 });
    expect(track.cards[0].rows[1]).toMatchObject({ from: 2, to: 3, tier: "main" });

    for (const card of buildMotionTrack(mixed()).cards) {
      for (const row of card.rows) {
        if (row.tier !== "hero") expect(row.to - row.from + 1).toBeLessThanOrEqual(3);
      }
    }
  });
});

describe("entrances", () => {
  it("are soft on slow songs", () => {
    const track = slow();
    track.motion.forEach((m, i) => {
      if (i !== track.cards[track.cardOf[i]].hero) expect(m.entrance).toBe("soft");
    });
  });

  it("are quick on fast songs and never repeat back to back", () => {
    const track = fast();
    track.motion.forEach((m, i) => {
      const card = track.cards[track.cardOf[i]];
      if (i === card.hero) return;
      expect(["cut", "stretch", "zoom"]).toContain(m.entrance);
      const prev = track.motion[i - 1];
      if (prev && prev.entrance !== "snap" && prev.entrance !== "soft") expect(m.entrance).not.toBe(prev.entrance);
    });
  });

  it("keep durations in range and are deterministic", () => {
    const track = buildMotionTrack(mixed());
    const range: Record<string, [number, number]> = {
      cut: [0.06, 0.06],
      snap: [0.14, 0.36],
      soft: [0.35, 0.6],
      slam: [0.09, 0.32],
      punch: [0.09, 0.32],
      rise: [0.09, 0.32],
      drop: [0.09, 0.32],
      skew: [0.09, 0.32],
      flip: [0.09, 0.32],
      stretch: [0.07, 0.22],
      zoom: [0.07, 0.22],
    };
    for (const m of track.motion) {
      const [lo, hi] = range[m.entrance];
      expect(m.dur).toBeGreaterThanOrEqual(lo);
      expect(m.dur).toBeLessThanOrEqual(hi);
      expect(Math.abs(m.dir)).toBe(1);
    }
    expect(buildMotionTrack(mixed())).toEqual(track);
  });

  it("uses provided entrances for non-hero words with energy >= 0.3", () => {
    const allowed = ["soft", "rise", "flip"] as const;
    const track = buildMotionTrack(mixed(), { entrances: [...allowed] });

    let checked = 0;
    for (let i = 0; i < track.n; i++) {
      const card = track.cards[track.cardOf[i]];
      if (i !== card.hero && track.energy[i] >= 0.3) {
        expect(allowed).toContain(track.motion[i].entrance);
        checked++;
      }
    }
    expect(checked).toBeGreaterThan(0);
  });
});

/** Many short lines at a mid tempo, so cards have several layouts and moves to choose from. */
function lines(count: number): KineticWord[] {
  const specs: Spec[] = [];
  let t = 1;
  for (let l = 0; l < count; l++) {
    const len = 3 + (l % 2);
    for (let k = 0; k < len; k++) {
      specs.push([TEXTS[(l * 3 + k) % TEXTS.length], t, t + 0.3, l]);
      t += 0.35;
    }
    t += 0.8;
  }
  return mk(specs);
}

describe("variety", () => {
  const track = buildMotionTrack(lines(30));

  it("never uses the same layout on two cards in a row", () => {
    for (let k = 1; k < track.cards.length; k++) expect(track.cards[k].layout).not.toBe(track.cards[k - 1].layout);
  });

  it("never uses the same camera move on two cards in a row", () => {
    for (let k = 1; k < track.cards.length; k++) expect(track.cards[k].move).not.toBe(track.cards[k - 1].move);
  });

  it("uses more than two layouts and moves across a song", () => {
    expect(new Set(track.cards.map((c) => c.layout)).size).toBeGreaterThan(2);
    expect(new Set(track.cards.map((c) => c.move)).size).toBeGreaterThan(2);
  });

  it("puts one word per row in ladder and stair cards", () => {
    for (const c of track.cards) {
      if (c.layout !== "ladder" && c.layout !== "stair") continue;
      for (const row of c.rows) expect(row.to).toBe(row.from);
    }
  });

  it("keeps the camera finite, with no lift or roll before the first word", () => {
    for (let t = 0; t <= 60; t += 0.05) {
      const c = cameraAt(track, t);
      for (const v of [c.x, c.y, c.tilt, c.roll, c.scale]) expect(Number.isFinite(v)).toBe(true);
      if (t < track.start[0]) {
        expect(c.y).toBe(0);
        expect(c.roll).toBe(0);
      }
    }
  });
});

describe("preferred layouts", () => {
  it("keeps every card on the only preferred layout", () => {
    const track = buildMotionTrack(mixed(), { layouts: ["stack"] });
    expect(track.cards.length).toBeGreaterThan(3);
    for (const c of track.cards) expect(c.layout).toBe("stack");
  });
});

describe("entrance lead", () => {
  /** Nine words on two lines with uneven gaps: 0.5 s, 0.15 s, 0.15 s, 0.5 s, a 2 s pause, then 0.5 s, 0.15 s, 0.5 s. */
  const track = buildMotionTrack(
    mk([
      ["river", 1, 1.2, 0],
      ["stone", 1.5, 1.7, 0],
      ["light", 1.65, 1.75, 0],
      ["glass", 1.8, 1.95, 0],
      ["ember", 2.3, 2.5, 0],
      ["night", 4.3, 4.5, 1],
      ["cloud", 4.8, 5.0, 1],
      ["storm", 4.95, 5.05, 1],
      ["after", 5.45, 5.65, 1],
    ]),
  );

  it("gives every word a lead within the tuning range", () => {
    expect(track.n).toBe(9);
    for (const m of track.motion) {
      expect(m.lead).toBeGreaterThanOrEqual(0);
      expect(m.lead).toBeLessThanOrEqual(MOTION.LEAD_MAX);
    }
  });

  it("never eats more than half of the previous gap", () => {
    for (let i = 1; i < track.n; i++) expect(track.motion[i].lead).toBeLessThanOrEqual(0.5 * track.gap[i - 1] + 1e-9);
  });

  it("keeps start minus lead in word order", () => {
    for (let i = 1; i < track.n; i++) {
      expect(track.start[i] - track.motion[i].lead).toBeGreaterThanOrEqual(track.start[i - 1] - track.motion[i - 1].lead);
    }
  });

  it("reports -1 before the song and the last word after it", () => {
    expect(leadIndex(track, track.start[0] - 5)).toBe(-1);
    expect(leadIndex(track, track.start[track.n - 1] + 5)).toBe(track.n - 1);
  });

  it("shows a word no later than its own lead time or onset", () => {
    for (let i = 0; i < track.n; i++) {
      expect(leadIndex(track, track.start[i] - track.motion[i].lead + 1e-6)).toBeGreaterThanOrEqual(i);
      expect(leadIndex(track, track.start[i])).toBeGreaterThanOrEqual(i);
    }
  });

  it("never goes backwards as time moves on", () => {
    let prev = leadIndex(track, track.start[0] - 2);
    for (let t = track.start[0] - 2 + 0.01; t <= track.start[track.n - 1] + 2; t += 0.01) {
      const i = leadIndex(track, t);
      expect(i).toBeGreaterThanOrEqual(prev);
      prev = i;
    }
  });
});

describe("wordHit", () => {
  const track = buildMotionTrack(
    mk([
      ["forever", 1, 2, 0],
      ["one", 2.3, 2.45, 0],
      ["two", 2.6, 2.75, 0],
      ["three", 2.9, 3.05, 0],
      ["four", 3.2, 3.35, 0],
      ["five", 3.5, 3.65, 0],
      ["six", 3.8, 3.95, 0],
      ["seven", 4.1, 4.25, 0],
    ]),
  );

  it("is zero for an empty track and before the first word", () => {
    const empty = buildMotionTrack(mk([]));
    expect(wordHit(empty, 0)).toBe(0);
    expect(wordHit(empty, 5)).toBe(0);
    expect(wordHit(track, track.start[0] - 0.5)).toBe(0);
  });

  it("stays within 0 and 1 across a song", () => {
    for (let t = 0; t <= 6; t += 0.01) {
      const hit = wordHit(track, t);
      expect(hit).toBeGreaterThanOrEqual(0);
      expect(hit).toBeLessThanOrEqual(1);
    }
  });

  it("is a full hit when a hero word lands", () => {
    expect(track.cards.some((c) => c.hero >= 0)).toBe(true);
    for (const c of track.cards) {
      if (c.hero < 0) continue;
      expect(wordHit(track, track.start[c.hero])).toBeCloseTo(1, 6);
    }
  });

  it("fades well below a hit two seconds after the last word", () => {
    const t = track.start[track.n - 1] + 2;
    expect(wordHit(track, t)).toBeLessThan(0.01);
  });
});
