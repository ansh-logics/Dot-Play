import { describe, expect, it } from "vitest";
import { EDGE_DIP, ORB_AT, SPINE_PATH, SPINE_SAMPLES, coverClipPath, spineFractionNear, spinePathUpTo, spinePointAt } from "./scurveSpine";

describe("S-curve spine", () => {
  it("is the path the SVG draws", () => {
    expect(SPINE_PATH).toBe("M 950,20 C 1060,280 810,480 910,740 C 970,880 1010,960 950,985");
  });

  it("runs from the top of the cover to its foot", () => {
    expect(spinePointAt(0)).toEqual({ x: 950, y: 20 });
    const end = spinePointAt(1);
    expect(end.x).toBeCloseTo(950);
    expect(end.y).toBeCloseTo(985);
  });

  it("measures by length, always moving forward", () => {
    for (let i = 1; i < SPINE_SAMPLES.length; i++) expect(SPINE_SAMPLES[i].at).toBeGreaterThan(SPINE_SAMPLES[i - 1].at);
    expect(spinePointAt(0.5).y).toBeGreaterThan(spinePointAt(0.25).y);
  });

  it("finds the share nearest a point, round trip", () => {
    for (const f of [0, 0.2, 0.5, 0.8, 1]) {
      const p = spinePointAt(f);
      expect(spineFractionNear(p.x, p.y)).toBeCloseTo(f, 1);
    }
  });

  it("clamps outside 0..1", () => {
    expect(spinePointAt(-1)).toEqual(spinePointAt(0));
    expect(spinePointAt(2)).toEqual(spinePointAt(1));
  });
});

describe("cover clip around the play button", () => {
  const w = 1000;
  const h = 800;
  const cx = 934;
  const cy = 302;
  const pointsOf = (path: string) =>
    [...path.matchAll(/L ([\d.]+) ([\d.]+)/g)].map((m) => ({ x: Number(m[1]), y: Number(m[2]) }));

  it("is a closed path from the top-left corner", () => {
    const path = coverClipPath(w, h, cx, cy, 46, 20);
    expect(path.startsWith("M 0 0 L 920 0")).toBe(true);
    expect(path.endsWith(`L 0 ${h} Z`)).toBe(true);
  });

  it("keeps every edge point clear of the button", () => {
    for (const p of pointsOf(coverClipPath(w, h, cx, cy, 46, 20))) {
      expect(Math.hypot(p.x - cx, p.y - cy)).toBeGreaterThanOrEqual(45.9);
    }
  });

  it("leaves the edge alone far from the button", () => {
    const plain = pointsOf(coverClipPath(w, h, cx, cy, 0.001, 0.001));
    const bent = pointsOf(coverClipPath(w, h, cx, cy, 46, 20));
    expect(bent[0]).toEqual(plain[0]);
    expect(bent[bent.length - 2]).toEqual(plain[plain.length - 2]);
  });
});

describe("play button placement", () => {
  it("sits at the dip of the curve, on the spine", () => {
    expect(EDGE_DIP.y).toBeGreaterThan(0.45);
    expect(EDGE_DIP.y).toBeLessThan(0.7);
    expect(ORB_AT.y).toBe(EDGE_DIP.y);
    expect(ORB_AT.x).toBeCloseTo(EDGE_DIP.x + 0.03);
  });
});

describe("filled spine", () => {
  it("ends exactly at the knob", () => {
    for (const f of [0, 0.1, 0.37, 0.8, 1]) {
      const end = spinePathUpTo(f).split(" L ").pop()!.split(",").map(Number);
      const knob = spinePointAt(f);
      expect(end[0]).toBeCloseTo(knob.x, 0);
      expect(end[1]).toBeCloseTo(knob.y, 0);
    }
  });

  it("starts at the top of the spine", () => {
    expect(spinePathUpTo(0.5).startsWith("M 950,20 L")).toBe(true);
  });
});
