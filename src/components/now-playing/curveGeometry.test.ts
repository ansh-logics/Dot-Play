import { describe, expect, it } from "vitest";
import { fillArc, gaugeAt, ringPoint } from "./OrbitPlayer";
import { bendAround, curvePathUpTo, fractionNear, pointAt, pointAtX, sampleCurve, type Cubic } from "./curveGeometry";

const WAVE: Cubic[] = [
  [{ x: 0, y: 0.84 }, { x: 0.125, y: 0.74 }, { x: 0.375, y: 0.74 }, { x: 0.5, y: 0.84 }],
  [{ x: 0.5, y: 0.84 }, { x: 0.625, y: 0.94 }, { x: 0.875, y: 0.94 }, { x: 1, y: 0.84 }],
];

describe("curve geometry", () => {
  const s = sampleCurve(WAVE, 1200, 500, 20);

  it("scales to the box and moves down by dy", () => {
    expect(s[0]).toMatchObject({ x: 0, y: 0.84 * 500 + 20, at: 0 });
    expect(s[s.length - 1].x).toBeCloseTo(1200);
    expect(s[s.length - 1].at).toBe(1);
  });

  it("finds a point by length and back again", () => {
    for (const f of [0.1, 0.5, 0.9]) {
      const p = pointAt(s, f);
      expect(fractionNear(s, p.x, p.y)).toBeCloseTo(f, 2);
    }
  });

  it("ends the fill exactly at the knob", () => {
    const end = curvePathUpTo(s, 0.42).split(" L ").pop()!.split(",").map(Number);
    const knob = pointAt(s, 0.42);
    expect(end[0]).toBeCloseTo(knob.x, 0);
    expect(end[1]).toBeCloseTo(knob.y, 0);
  });

  it("places by x, the trough is lowest", () => {
    const trough = pointAtX(s, 900);
    expect(trough.x).toBeCloseTo(900, -1);
    expect(trough.y).toBeGreaterThan(pointAtX(s, 300).y);
  });

  it("bends points clear of a circle and leaves far ones alone", () => {
    const pts = [{ x: 0, y: 0 }, { x: 100, y: 5 }, { x: 400, y: 0 }];
    const bent = bendAround(pts, [{ x: 100, y: 20, radius: 40 }], 10);
    expect(Math.hypot(bent[1].x - 100, bent[1].y - 20)).toBeGreaterThanOrEqual(39.9);
    expect(bent[0]).toEqual(pts[0]);
    expect(bent[2]).toEqual(pts[2]);
  });
});


describe("orbit gauge", () => {
  it("runs from the bottom left, over the top, to the bottom right", () => {
    expect(gaugeAt(0.64)).toBeCloseTo(0);
    expect(gaugeAt(0)).toBeCloseTo(0.5);
    expect(gaugeAt(0.36)).toBeCloseTo(1);
  });

  it("sends a turn in the opening to the nearer end", () => {
    expect(gaugeAt(0.6)).toBe(0);
    expect(gaugeAt(0.4)).toBe(1);
  });

  it("places the start at the lower left", () => {
    const p = ringPoint(0.64);
    expect(p.x).toBeLessThan(50);
    expect(p.y).toBeGreaterThan(50);
  });
});

describe("orbit fill arc", () => {
  it("is empty at the start and a single arc from the gauge's start otherwise", () => {
    expect(fillArc(0)).toBe("");
    const half = fillArc(0.5);
    expect(half.startsWith("M ")).toBe(true);
    expect(half.split(" A ").length).toBe(2);
    expect(fillArc(0.3)).toContain(" 0 0 1 ");
    expect(fillArc(0.9)).toContain(" 0 1 1 ");
  });
});
