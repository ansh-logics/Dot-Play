import { describe, expect, it } from "vitest";
import { ballAt, heightOn, hopsOf, landingsOf, rideOver, type Spot } from "./ball";

const R = 60;
const spot = (start: number, end: number, left: number, width = 500): Spot => ({
  word: { text: "another", start, end, on: start, off: end },
  left,
  width,
  size: 200,
});
const landings = (spots: Spot[], rtl = false) => landingsOf(spots, { r: R, k: 1, rtl });
const at = (spots: Spot[], t: number) => ballAt(hopsOf(landings(spots), 60), t, { base: 660, r: R, k: 1, life: 1, rest: 0 });

describe("landingsOf", () => {
  it("lets the ball ride along a long word, from its first letters to its last, until it has been sung", () => {
    const [long, next] = landings([spot(1, 2.4, 0), spot(3, 3.3, 600)]);
    expect(long.x).toBeLessThan(80);
    expect(long.to).toBeGreaterThan(420);
    expect(long.leave).toBeCloseTo(2.4);
    // A short word is only touched, in its middle.
    expect([next.x, next.to, next.leave]).toEqual([850, 850, 3]);
  });

  it("leaves in time for the next word when there is no gap, and takes longer for that after a longer word", () => {
    const leap = (sung: number) => {
      const [long, next] = landings([spot(1, 1 + sung, 0), spot(1 + sung, 9, 600)]);
      return next.start - long.leave;
    };
    expect(leap(1)).toBeCloseTo(0.4);
    expect(leap(2)).toBeGreaterThan(leap(1));
    expect(leap(6)).toBeLessThan(0.6);
  });

  it("lands further in rather than race along a wide word", () => {
    const [long] = landings([spot(1, 1.75, 0, 1200), spot(1.75, 2, 1300)]);
    expect((long.to - long.x) / (long.leave - long.start)).toBeLessThan(1000);
    expect(long.to).toBeGreaterThan(1100);
  });

  it("rides from right to left where a word is read that way", () => {
    const [long] = landings([spot(1, 2.4, 0), spot(3, 3.3, -400)], true);
    expect(long.x).toBeGreaterThan(420);
    expect(long.to).toBeLessThan(80);
  });

  it("only touches a word too narrow to roll on, and shares one hop between words sung very fast", () => {
    expect(landings([spot(1, 3, 0, 70)])[0].leave).toBe(1);
    expect(landings([spot(1, 1.1, 0), spot(1.1, 1.3, 600), spot(1.3, 2, 1200)]).map((stop) => stop.start)).toEqual([1, 1.3]);
  });
});

describe("hopsOf", () => {
  const starts = (spots: Spot[], end: number) => hopsOf(landings(spots), end).map((stop) => stop.start);

  it("keeps hopping slowly on the word while nobody sings, and never leaves it for longer than a slow hop", () => {
    const stops = hopsOf(landings([spot(3, 3.3, 0), spot(3.4, 3.8, 600), spot(20, 20.4, 0)]), 60);
    const between = stops.filter((stop) => stop.start > 3.4 && stop.start < 20);
    expect(between.length).toBeGreaterThan(8);
    expect(between.every((stop) => stop.x === 850 && stop.slow)).toBe(true);
    const all = stops.map((stop) => stop.start);
    expect(Math.max(...all.slice(1).map((start, i) => start - all[i]))).toBeLessThan(1.8);
    // Before the first word it waits there, and after the last one it goes on until the end.
    expect(stops[0].start).toBeLessThanOrEqual(0);
    expect(stops[0].x).toBe(250);
    expect(all[all.length - 1]).toBeGreaterThan(55);
  });

  it("leaves words that follow each other alone", () => {
    expect(starts([spot(0, 0.4, 0), spot(0.4, 0.9, 600), spot(1.5, 1.6, 0)], 1.7)).toEqual([0, 0.4, 1.5]);
  });

  it("waits at the end of a long word, not back at its beginning", () => {
    const stops = hopsOf(landings([spot(1, 3, 0), spot(12, 12.4, 600)]), 14);
    const waiting = stops.filter((stop) => stop.start > 3 && stop.start < 12);
    expect(waiting.length).toBeGreaterThan(4);
    expect(waiting.every((stop) => stop.x === stops.find((s) => s.start === 1)!.to)).toBe(true);
  });
});

describe("ballAt", () => {
  const song = [spot(1, 2.6, 0), spot(2.6, 3, 600)];

  it("stays a ball on a long word", () => {
    for (let t = 1; t < 2.1; t += 0.01) {
      const { rx, ry } = at(song, t);
      expect(rx / ry).toBeLessThan(1.5);
    }
    const rolling = at(song, 1.7);
    expect([rolling.rx, rolling.ry]).toEqual([expect.closeTo(R, 1), expect.closeTo(R, 1)]);
  });

  it("moves on all the time, slower and slower, and is on the next word when that is sung", () => {
    const xs = Array.from({ length: 160 }, (_, i) => at(song, 1 + i * 0.01).x);
    expect(xs.every((x, i) => i === 0 || x > xs[i - 1])).toBe(true);
    expect(xs[30] - xs[10]).toBeGreaterThan(xs[90] - xs[70]);
    expect(at(song, 2.6).x).toBeCloseTo(850, 0);
  });

  it("never jumps", () => {
    let last = at(song, 0.5);
    for (let t = 0.5; t < 4; t += 0.002) {
      const now = at(song, t);
      expect(Math.hypot(now.x - last.x, now.y - last.y)).toBeLessThan(12);
      last = now;
    }
  });

  it("bounces on after the landing, lower each time, and slower on a longer word", () => {
    const bounces = (sung: number) => {
      const spots = [spot(1, 1 + sung, 0), spot(1 + sung, 9, 600)];
      const [{ leave }] = landings(spots);
      const ground = at(spots, leave - 0.02).y;
      const tops: Array<{ t: number; height: number }> = [];
      for (let t = 1.02; t < leave; t += 0.005) {
        const [before, now, after] = [t - 0.005, t, t + 0.005].map((time) => at(spots, time).y);
        if (now < before && now <= after && ground - now > 2) tops.push({ t: t - 1, height: ground - now });
      }
      return tops;
    };
    const [first, second] = bounces(1.6);
    expect(first.height).toBeGreaterThan(20);
    expect(second.height).toBeLessThan(first.height * 0.5);
    expect(first.t).toBeGreaterThan(bounces(1)[0].t);
  });

  it("rolls without sliding, and lands upright", () => {
    const [from, to] = [at(song, 1.7), at(song, 1.9)];
    expect(to.spin - from.spin).toBeCloseTo((to.x - from.x) / R, 3);
    expect(Math.cos(at(song, 2.6).spin)).toBeCloseTo(1, 3);
    expect(at([spot(1, 1.4, 0), spot(1.4, 1.8, 600)], 1.2).spin).toBe(0);
  });
});

describe("heightOn", () => {
  const tops = (...heights: number[]) => heights.flatMap((height) => new Array<number>(50).fill(height));

  it("lets the ball lie on the letters", () => {
    expect(heightOn(tops(0.7, 0.7), 200, R, 100)).toBeCloseTo(140 + R, 0);
    // On small letters it lies lower, and next to a tall one it already leans on that.
    expect(heightOn(tops(0.5, 0.5, 0.7), 200, R, 60)).toBeCloseTo(100 + R, 0);
    expect(heightOn(tops(0.5, 0.5, 0.7), 200, R, 180)).toBeGreaterThan(100 + R + 10);
  });

  it("doesn't fall into a gap", () => {
    expect(heightOn(tops(0, 0, 0), 200, R, 150)).toBeCloseTo(100 + R, 0);
  });
});

describe("rideOver", () => {
  it("is never inside the letters, and falls no faster than the ball could", () => {
    const ground = [...new Array<number>(30).fill(100), ...new Array<number>(10).fill(150), ...new Array<number>(30).fill(100)];
    const way = rideOver(ground, 0.02, 3000);
    expect(way.every((height, i) => height >= ground[i])).toBe(true);
    expect([way[0], way[35], way[69]]).toEqual([100, 150, 100]);
    // It rises before the step and comes down after it.
    expect(way[28]).toBeGreaterThan(105);
    expect(way[42]).toBeGreaterThan(105);
    for (let i = 41; i < 68; i++) expect(way[i + 1] - 2 * way[i] + way[i - 1]).toBeGreaterThan(-3000 * 0.02 ** 2 - 1e-6);
  });
});
