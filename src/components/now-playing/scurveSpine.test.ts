import { describe, expect, it } from "vitest";
import { SPINE_PATH, SPINE_SAMPLES, spineFractionNear, spinePointAt } from "./scurveSpine";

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
