import { describe, expect, it } from "vitest";
import { frameGate } from "./windowAway";

const drawn = (fps: number, screen: number) => {
  const gate = frameGate(fps);
  let count = 0;
  let time = 0;
  for (let i = 0; i < screen; i++) {
    const since = gate(1000 / screen);
    if (since !== null) {
      count++;
      time += since;
    }
  }
  return { count, time };
};

describe("frameGate", () => {
  it("draws no more often than asked on fast screens, and loses no time", () => {
    expect(drawn(30, 60).count).toBe(30);
    const fast = drawn(60, 144);
    expect(fast.count).toBeLessThanOrEqual(72);
    expect(fast.time).toBeGreaterThan(980);
  });

  it("draws every frame of a screen that is slower than that", () => {
    expect(drawn(60, 60).count).toBe(60);
  });

  it("doesn't jump after a long pause", () => {
    expect(frameGate(60)(5000)).toBe(100);
  });
});
