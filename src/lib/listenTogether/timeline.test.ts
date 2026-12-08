import { describe, expect, it } from "vitest";
import type { Anchor } from "./protocol";
import { driftAction, expectedPosition } from "./timeline";

const anchor = (over: Partial<Anchor> = {}): Anchor => ({
  entryId: "e1",
  playing: true,
  position: 90,
  at: 1000,
  ...over,
});

const input = (over: Partial<Parameters<typeof driftAction>[0]> = {}) => ({
  deckPosition: 90.18,
  deckPlaying: true,
  anchor: anchor(),
  serverNow: 1180,
  lastCorrectionAt: 0,
  now: 10_000,
  ...over,
});

describe("expectedPosition", () => {
  it("advances position while playing", () => {
    expect(expectedPosition(anchor(), 1180)).toBeCloseTo(90.18, 5);
  });

  it("holds position while paused", () => {
    expect(expectedPosition(anchor({ playing: false }), 999_999)).toBeCloseTo(90, 5);
  });

  it("does not go below position before scheduled start", () => {
    expect(expectedPosition(anchor({ position: 0, at: 5000 }), 4000)).toBeCloseTo(0, 5);
  });
});

describe("driftAction", () => {
  it("returns none when in sync", () => {
    expect(driftAction(input())).toBe("none");
  });

  it("ignores small drift below threshold", () => {
    expect(driftAction(input({ deckPosition: 90.38 }))).toBe("none");
  });

  it("seeks when ahead past threshold", () => {
    expect(driftAction(input({ deckPosition: 90.68 }))).toBe("seek");
  });

  it("seeks when behind past threshold", () => {
    expect(driftAction(input({ deckPosition: 89.68 }))).toBe("seek");
  });

  it("skips correction when called too soon after last correction", () => {
    expect(driftAction(input({ deckPosition: 90.68, lastCorrectionAt: 9000 }))).toBe("none");
  });

  it("returns play when anchor is playing and deck is paused", () => {
    expect(driftAction(input({ deckPlaying: false }))).toBe("play");
  });

  it("returns pause when anchor is paused and deck is playing", () => {
    expect(driftAction(input({ anchor: anchor({ playing: false }) }))).toBe("pause");
  });

  it("seeks when both are paused and position is off", () => {
    expect(
      driftAction(input({ deckPlaying: false, deckPosition: 80, anchor: anchor({ playing: false }) })),
    ).toBe("seek");
  });

  it("waits for scheduled start without playing", () => {
    expect(
      driftAction(
        input({
          deckPlaying: false,
          deckPosition: 0,
          anchor: anchor({ position: 0, at: 5000 }),
          serverNow: 4000,
        }),
      ),
    ).toBe("none");
  });
});
