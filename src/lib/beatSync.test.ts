import { describe, expect, it } from "vitest";
import {
  BEAT_IDLE,
  applyFrame,
  beatPulse,
  beatTimes,
  cameraHit,
  cappedBeats,
  recentBeats,
  snapToGrid,
  type BeatFrame,
  type BeatLive,
  type Kick,
} from "./beatSync";

const frame = (patch: Partial<BeatFrame> = {}): BeatFrame => ({
  bpm: 120,
  confidence: 0.8,
  beatIndex: 10,
  onset: false,
  bass: 1,
  mid: 0.5,
  high: 0.25,
  nextBeatIn: 0.2,
  nowAge: 0.01,
  ...patch,
});

describe("beatTimes", () => {
  it("walks back (and on) from the prediction, oldest first", () => {
    expect(beatTimes(1000, 500, 0, 1000)).toEqual([0, 500, 1000]);
    expect(beatTimes(1000, 500, 100, 1600)).toEqual([500, 1000, 1500]);
  });

  it("is empty without a usable period or window", () => {
    expect(beatTimes(1000, 0, 0, 1000)).toEqual([]);
    expect(beatTimes(1000, 500, 600, 900)).toEqual([]);
  });
});

describe("cappedBeats", () => {
  it("keeps every beat when they are far enough apart", () => {
    const times = [0, 500, 1000, 1500];
    expect(cappedBeats(times)).toEqual(times);
  });

  it("keeps at most three a second at 200 BPM", () => {
    const period = 60000 / 200; // 300 ms
    const times = beatTimes(10_000, period, 0, 10_000);
    const kept = cappedBeats(times, 334, 0);
    for (let i = 1; i < kept.length; i++) expect(kept[i] - kept[i - 1]).toBeGreaterThanOrEqual(334);
    for (let s = 0; s + 1000 <= 10_000; s += 50) {
      expect(kept.filter((t) => t >= s && t < s + 1000).length).toBeLessThanOrEqual(3);
    }
  });

  it("keeps the same beats by index parity, whatever window they come in", () => {
    const period = 300;
    // Beat n is at n * 300; the first time in each window is beat (from / 300).
    const a = cappedBeats(beatTimes(3000, period, 0, 3000), 334, 0);
    const b = cappedBeats(beatTimes(3000, period, 300, 3000), 334, 1);
    expect(a).toEqual([0, 600, 1200, 1800, 2400, 3000]);
    expect(b).toEqual([600, 1200, 1800, 2400, 3000]);
  });
});

describe("beatPulse", () => {
  it("is 1 on the beat and decays after it", () => {
    expect(beatPulse(1000, [500, 1000], 140)).toBe(1);
    expect(beatPulse(1140, [500, 1000], 140)).toBeCloseTo(Math.exp(-1), 6);
  });

  it("uses the latest beat at or before now, and is 0 before any", () => {
    expect(beatPulse(1100, [1000, 1200], 100)).toBeCloseTo(Math.exp(-1), 6);
    expect(beatPulse(900, [1000], 100)).toBe(0);
    expect(beatPulse(900, [], 100)).toBe(0);
  });
});

describe("applyFrame", () => {
  it("goes live with a confident tempo and turns seconds into performance.now() times", () => {
    const b = applyFrame(BEAT_IDLE, frame(), 5000);
    expect(b.live).toBe(true);
    expect(b.nextBeatAt).toBeCloseTo(5200, 6);
    expect(b.period).toBeCloseTo(500, 6);
    expect(b.beatIndex).toBe(10);
    expect(b.lastFrameAt).toBe(5000);
  });

  it("is not live below half confidence or without a prediction", () => {
    expect(applyFrame(BEAT_IDLE, frame({ confidence: 0.4 }), 1).live).toBe(false);
    expect(applyFrame(BEAT_IDLE, frame({ nextBeatIn: null }), 1).live).toBe(false);
    expect(applyFrame(BEAT_IDLE, frame({ bpm: null }), 1).live).toBe(false);
  });

  it("lets the bands rise at once and fall over about 120 ms, so glow never lags the kick", () => {
    const quiet = applyFrame(BEAT_IDLE, frame({ bass: 0.1 }), 1000);
    const kick = applyFrame(quiet, frame({ bass: 0.9 }), 1021);
    expect(kick.bass).toBeCloseTo(0.9, 6);
    const after = applyFrame(kick, frame({ bass: 0.1 }), 1021 + 120);
    expect(after.bass).toBeCloseTo(0.1 + 0.8 * Math.exp(-1), 6);
  });

  it("takes off the time a frame spent in transit", () => {
    // Sent 30 ms before it was handled: the beat is 30 ms sooner than "now + nextBeatIn".
    const b = applyFrame(BEAT_IDLE, frame({ nextBeatIn: 0.5, sentAtMs: 1000 }), 5000, { wallNow: 1030 });
    expect(b.nextBeatAt).toBeCloseTo(5470, 6);
  });

  it("applies the listener's timing offset", () => {
    const b = applyFrame(BEAT_IDLE, frame({ nextBeatIn: 0.5 }), 5000, { offsetMs: 40 });
    expect(b.nextBeatAt).toBeCloseTo(5540, 6);
  });

  it("holds a steady grid when frames arrive with jittery delays", () => {
    // True beats every 500 ms on a grid through 10_000; frames every ~21 ms, each up to ±15 ms off.
    const truth = (t: number) => 10_000 + Math.ceil((t - 10_000) / 500) * 500;
    let b = BEAT_IDLE;
    let worst = 0;
    for (let i = 0; i < 200; i++) {
      const at = 9_000 + i * 21.3;
      const jitter = ((i * 7919) % 31) - 15; // deterministic, -15..15 ms
      const next = truth(at + 1);
      b = applyFrame(b, frame({ nextBeatIn: (next - at + jitter) / 1000 }), at);
      if (i >= 40) {
        const off = b.nextBeatAt! - next - Math.round((b.nextBeatAt! - next) / 500) * 500;
        worst = Math.max(worst, Math.abs(off));
      }
    }
    expect(worst).toBeLessThan(5);
  });

  it("follows the beat at once when it really moves", () => {
    const steady = applyFrame(BEAT_IDLE, frame({ nextBeatIn: 0.2 }), 5000);
    // A seek: the new beat sits half a period away from the old grid.
    const moved = applyFrame(steady, frame({ nextBeatIn: 0.45 }), 5010);
    expect(moved.nextBeatAt).toBeCloseTo(5460, 6);
  });
});

describe("recentBeats", () => {
  it("keeps the same beats as the prediction moves on at 200 BPM", () => {
    const at = (nextBeatAt: number, beatIndex: number): BeatLive => ({
      ...BEAT_IDLE,
      live: true,
      nextBeatAt,
      period: 300,
      beatIndex,
    });
    // One beat later the prediction is 300 ms on and its index one higher.
    const before = recentBeats(at(3000, 10), 2900, 1200);
    const after = recentBeats(at(3300, 11), 3100, 1200);
    const overlap = (t: number) => t >= 1900 && t <= 2900;
    expect(after.filter(overlap)).toEqual(before.filter(overlap));
    expect(before.length).toBeGreaterThan(0);
  });
});

describe("applyFrame kicks", () => {
  const kickFrame = (kickIn: number | null, kickStrength = 0.5, patch: Partial<BeatFrame> = {}) =>
    frame({ kickIn, kickStrength, ...patch });

  it("schedules a kick with the same transit and offset maths as the beat", () => {
    const b = applyFrame(BEAT_IDLE, kickFrame(0.05, 0.7, { sentAtMs: 5000 }), 1000, { wallNow: 5020, offsetMs: 10 });
    expect(b.kicks).toHaveLength(1);
    expect(b.kicks[0].at).toBeCloseTo(1040, 6);
    expect(b.kicks[0].strength).toBeCloseTo(0.7, 6);
  });

  it("fires a kick that was already heard now", () => {
    const b = applyFrame(BEAT_IDLE, kickFrame(-0.02), 1000);
    expect(b.kicks).toEqual([{ at: 1000, strength: 0.5, strong: false }]);
  });

  it("merges a repeated report of the same kick, keeping its time and the higher strength", () => {
    const first = applyFrame(BEAT_IDLE, kickFrame(0, 0.4), 1000);
    const grown = applyFrame(first, kickFrame(0, 0.9), 1021);
    expect(grown.kicks).toEqual([{ at: 1000, strength: 0.9, strong: false }]);
    const lower = applyFrame(grown, kickFrame(0, 0.3), 1042);
    expect(lower.kicks).toEqual([{ at: 1000, strength: 0.9, strong: false }]);
    const next = applyFrame(lower, kickFrame(0, 0.6), 1120);
    expect(next.kicks).toEqual([
      { at: 1000, strength: 0.9, strong: false },
      { at: 1120, strength: 0.6, strong: false },
    ]);
  });

  it("merges a late growth report by the kick's own time, not by when it arrived", () => {
    const first = applyFrame(BEAT_IDLE, kickFrame(-0.02, 0.4, { sentAtMs: 5000 }), 1000, { wallNow: 5000 });
    // The same kick again, held up 50 ms in a busy window: still one kick.
    const grown = applyFrame(first, kickFrame(-0.04, 0.9, { sentAtMs: 5020 }), 1070, { wallNow: 5070 });
    expect(grown.kicks).toEqual([{ at: 1000, strength: 0.9, strong: false }]);
  });

  it("keeps kicks when there is no tempo", () => {
    const b = applyFrame(BEAT_IDLE, kickFrame(0, 1, { confidence: 0, bpm: null, nextBeatIn: null }), 1000);
    expect(b.live).toBe(false);
    expect(b.kicks).toEqual([{ at: 1000, strength: 1, strong: false }]);
  });

  it("adds nothing without a kick, and clamps the strength to 0..1", () => {
    expect(applyFrame(BEAT_IDLE, kickFrame(null, 0), 1000).kicks).toEqual([]);
    expect(applyFrame(BEAT_IDLE, frame(), 1000).kicks).toEqual([]);
    expect(applyFrame(BEAT_IDLE, kickFrame(0, 3), 1000).kicks[0].strength).toBe(1);
    expect(applyFrame(BEAT_IDLE, frame({ kickIn: 0 }), 1000).kicks[0].strength).toBe(0);
  });

  it("keeps at most 8 kicks, drops old ones and leaves the previous list alone", () => {
    let b = BEAT_IDLE;
    for (let i = 0; i < 12; i++) b = applyFrame(b, kickFrame(0), 1000 + i * 100);
    expect(b.kicks).toHaveLength(8);
    expect(b.kicks[0].at).toBe(1400);
    expect(b.kicks[7].at).toBe(2100);

    const before = b.kicks.map((k) => ({ ...k }));
    const held = b.kicks;
    const later = applyFrame(b, kickFrame(null, 0), 3000);
    // 1500 ms back from 3000: the kick at 1500 goes, the one at 1600 stays.
    expect(later.kicks.map((k) => k.at)).toEqual([1600, 1700, 1800, 1900, 2000, 2100]);
    const merged = applyFrame(b, kickFrame(0, 1), 2110);
    expect(merged.kicks[merged.kicks.length - 1]).toEqual({ at: 2100, strength: 1, strong: false });
    expect(held).toEqual(before);
    expect(BEAT_IDLE.kicks).toEqual([]);
  });

  it("stores kickStrong true as strong, keeps strong on merge if either report was strong, and defaults missing to false", () => {
    const missing = applyFrame(BEAT_IDLE, kickFrame(0, 0.5), 1000);
    expect(missing.kicks[0].strong).toBe(false);

    const strong = applyFrame(BEAT_IDLE, kickFrame(0, 0.5, { kickStrong: true }), 1000);
    expect(strong.kicks[0].strong).toBe(true);

    const weakFirst = applyFrame(BEAT_IDLE, kickFrame(0, 0.4, { kickStrong: false }), 1000);
    expect(weakFirst.kicks[0].strong).toBe(false);
    const mergedWithStrong = applyFrame(weakFirst, kickFrame(0, 0.6, { kickStrong: true }), 1020);
    expect(mergedWithStrong.kicks).toHaveLength(1);
    expect(mergedWithStrong.kicks[0].strong).toBe(true);

    const strongFirst = applyFrame(BEAT_IDLE, kickFrame(0, 0.4, { kickStrong: true }), 2000);
    expect(strongFirst.kicks[0].strong).toBe(true);
    const mergedWithWeak = applyFrame(strongFirst, kickFrame(0, 0.6, { kickStrong: false }), 2020);
    expect(mergedWithWeak.kicks).toHaveLength(1);
    expect(mergedWithWeak.kicks[0].strong).toBe(true);
  });

  it("snaps a strong kick 40 ms off the grid onto it when live, and does NOT snap a weak kick or when not live", () => {
    // bpm 120 -> period 500 ms; at 5000 with nextBeatIn 0.2 -> nextBeatAt 5200.
    // Kick heard at 5240 (kickIn: 0.24) is 40 ms off grid beat 5200.
    const strongLive = applyFrame(
      BEAT_IDLE,
      frame({ kickIn: 0.24, kickStrength: 0.8, kickStrong: true }),
      5000,
    );
    expect(strongLive.live).toBe(true);
    expect(strongLive.kicks).toHaveLength(1);
    expect(strongLive.kicks[0].at).toBe(5200);

    const weakLive = applyFrame(
      BEAT_IDLE,
      frame({ kickIn: 0.24, kickStrength: 0.8, kickStrong: false }),
      5000,
    );
    expect(weakLive.kicks[0].at).toBeCloseTo(5240, 6);

    const strongNotLive = applyFrame(
      BEAT_IDLE,
      frame({ confidence: 0.3, kickIn: 0.24, kickStrength: 0.8, kickStrong: true }),
      5000,
    );
    expect(strongNotLive.live).toBe(false);
    expect(strongNotLive.kicks[0].at).toBeCloseTo(5240, 6);
  });
});

describe("snapToGrid", () => {
  it("snaps 50 ms before a beat to the beat", () => {
    expect(snapToGrid(950, 1000, 500)).toBe(1000);
  });

  it("does not snap when 90 ms away", () => {
    expect(snapToGrid(910, 1000, 500)).toBe(910);
    expect(snapToGrid(1090, 1000, 500)).toBe(1090);
  });

  it("returns the input when grid is null", () => {
    expect(snapToGrid(950, null, 500)).toBe(950);
    expect(snapToGrid(950, 1000, null)).toBe(950);
    expect(snapToGrid(950, null, null)).toBe(950);
  });
});

describe("cameraHit", () => {
  it("is zero with no kicks", () => {
    expect(cameraHit(1000, [])).toEqual({ zoom: 0, dx: 0, dy: 0 });
  });

  it("ignores weak (strong: false) kicks", () => {
    expect(cameraHit(1000, [{ at: 1000, strength: 1, strong: false }])).toEqual({ zoom: 0, dx: 0, dy: 0 });
  });

  it("with everyKick, weak kicks hit too, at 0.6 of a strong one", () => {
    const hit = cameraHit(1000, [{ at: 1000, strength: 1, strong: false }], { everyKick: true });
    expect(hit.zoom).toBeCloseTo(0.03 * 0.6, 6);
    expect(Math.abs(hit.dx)).toBeCloseTo(1.5 * 0.6, 6);
    const strong = cameraHit(1000, [{ at: 1000, strength: 1, strong: true }], { everyKick: true });
    expect(strong.zoom).toBeCloseTo(0.03, 6);
  });

  it("at the hit with strength 1 has zoom 0.03, |dx| 1.5, dy 0.5, and ~e^-1 of that after 170 ms", () => {
    const kicks: Kick[] = [{ at: 1000, strength: 1, strong: true }];
    const hit = cameraHit(1000, kicks);
    expect(hit.zoom).toBeCloseTo(0.03, 6);
    expect(Math.abs(hit.dx)).toBeCloseTo(1.5, 6);
    expect(hit.dy).toBeCloseTo(0.5, 6);

    const later = cameraHit(1170, kicks);
    expect(later.zoom).toBeCloseTo(0.03 * Math.exp(-1), 6);
    expect(Math.abs(later.dx)).toBeCloseTo(1.5 * Math.exp(-1), 6);
    expect(later.dy).toBeCloseTo(0.5 * Math.exp(-1), 6);
  });

  it("never produces negative zoom over 0..800 ms and clears after 800 ms", () => {
    const kicks: Kick[] = [{ at: 1000, strength: 1, strong: true }];
    for (let t = 1000; t < 1800; t += 10) {
      const h = cameraHit(t, kicks);
      expect(h.zoom).toBeGreaterThanOrEqual(0);
    }
    expect(cameraHit(1800, kicks)).toEqual({ zoom: 0, dx: 0, dy: 0 });
  });

  it("gives opposite dx signs for two kicks with different at/10 parity (e.g. 1000 and 1510)", () => {
    const h1 = cameraHit(1000, [{ at: 1000, strength: 1, strong: true }]);
    const h2 = cameraHit(1510, [{ at: 1510, strength: 1, strong: true }]);
    expect(h1.dx).toBeCloseTo(1.5, 6);
    expect(h2.dx).toBeCloseTo(-1.5, 6);
    expect(Math.sign(h1.dx)).toBe(-Math.sign(h2.dx));
  });
});

describe("bassSmooth", () => {
  it("takes frame.bass directly on the first frame", () => {
    const first = applyFrame(BEAT_IDLE, frame({ bass: 0.8 }), 1000);
    expect(first.bassSmooth).toBeCloseTo(0.8, 6);
  });

  it("from 0 with frame bass 1 after 220 ms reaches 1 - e^-1", () => {
    const initial: BeatLive = {
      ...BEAT_IDLE,
      bassSmooth: 0,
      lastFrameAt: 1000,
    };
    const next = applyFrame(initial, frame({ bass: 1 }), 1220);
    expect(next.bassSmooth).toBeCloseTo(1 - Math.exp(-1), 6);
  });
});
