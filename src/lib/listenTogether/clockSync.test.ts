import { describe, expect, it } from "vitest";
import { bestOffset, sampleFrom } from "./clockSync";

describe("sampleFrom", () => {
  it("computes rtt and midpoint-adjusted offset", () => {
    expect(sampleFrom(100, 5150, 200)).toEqual({ rtt: 100, offset: 5000 });
  });
});

describe("bestOffset", () => {
  it("returns null for empty samples", () => {
    expect(bestOffset([])).toBeNull();
  });

  it("picks the offset of the sample with the smallest rtt", () => {
    expect(
      bestOffset([
        { rtt: 80, offset: 10 },
        { rtt: 20, offset: 30 },
        { rtt: 50, offset: 20 },
      ]),
    ).toBe(30);
  });

  it("keeps the first sample on a tie", () => {
    expect(
      bestOffset([
        { rtt: 20, offset: 1 },
        { rtt: 20, offset: 2 },
      ]),
    ).toBe(1);
  });
});
