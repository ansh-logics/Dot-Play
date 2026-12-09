import { describe, expect, it } from "vitest";
import type { Anchor } from "./protocol";
import { driftAction, expectedPosition, INITIAL_LEAD_S, learnLead, MAX_HOLD_S, MAX_LEAD_S } from "./timeline";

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
  deckEnded: false,
  anchor: anchor(),
  serverNow: 1180,
  lastCorrectionAt: 0,
  now: 10_000,
  ...over,
});

const paused = anchor({ playing: false });

describe("expectedPosition", () => {
  it("advances position while playing", () => {
    expect(expectedPosition(anchor(), 1180)).toBeCloseTo(90.18, 5);
  });

  it("holds position while paused", () => {
    expect(expectedPosition(paused, 999_999)).toBeCloseTo(90, 5);
  });

  it("never goes below the start of a scheduled start", () => {
    expect(expectedPosition(anchor({ position: 0, at: 5000 }), 4000)).toBe(0);
  });
});

describe("driftAction while the room is playing", () => {
  it("does nothing in sync", () => {
    expect(driftAction(input())).toBe("none");
  });

  it("ignores small drift", () => {
    expect(driftAction(input({ deckPosition: 90.38 }))).toBe("none");
  });

  it("seeks forward when behind", () => {
    expect(driftAction(input({ deckPosition: 89.68 }))).toBe("seek");
  });

  it("waits instead of seeking when a little ahead: a pause doesn't rebuffer and lands exactly", () => {
    expect(driftAction(input({ deckPosition: 90.68 }))).toBe("hold");
    expect(driftAction(input({ deckPosition: 90.18 + MAX_HOLD_S }))).toBe("hold");
  });

  it("seeks back when too far ahead to wait out", () => {
    expect(driftAction(input({ deckPosition: 90.18 + MAX_HOLD_S + 0.5 }))).toBe("seek");
  });

  it("doesn't hold a player that is still loading", () => {
    expect(driftAction(input({ deckPosition: 90.68, deckBuffering: true }))).toBe("seek");
  });

  it("only presses play when the position is already right", () => {
    expect(driftAction(input({ deckPlaying: false }))).toBe("play");
  });

  it("plays and seeks when stopped and off position", () => {
    expect(driftAction(input({ deckPlaying: false, deckPosition: 60 }))).toBe("playAndSeek");
  });

  it("waits for a scheduled start", () => {
    expect(
      driftAction(input({ deckPlaying: false, deckPosition: 0, anchor: anchor({ position: 0, at: 5000 }), serverNow: 4000 })),
    ).toBe("none");
  });

  it("leaves a song that ended here alone until the room moves on", () => {
    // The song is 200 s long and ended here; the room's timeline is at 200.1 s.
    expect(
      driftAction(input({ deckPlaying: false, deckEnded: true, deckPosition: 200, anchor: anchor({ position: 200, at: 1000 }), serverNow: 1100 })),
    ).toBe("none");
  });

  it("restarts an ended song when the room seeks back into it", () => {
    expect(
      driftAction(input({ deckPlaying: false, deckEnded: true, deckPosition: 200, anchor: anchor({ position: 60, at: 1000 }), serverNow: 1100 })),
    ).toBe("playAndSeek");
  });
});

describe("driftAction while the room is paused", () => {
  it("only pauses when already on the spot", () => {
    expect(driftAction(input({ deckPosition: 90.02, anchor: paused }))).toBe("pause");
  });

  it("pauses and seeks to the exact spot when off it", () => {
    expect(driftAction(input({ deckPosition: 90.18, anchor: paused }))).toBe("pauseAndSeek");
  });

  it("lines a paused player up tightly", () => {
    expect(driftAction(input({ deckPlaying: false, deckPosition: 90.1, anchor: paused }))).toBe("seek");
    expect(driftAction(input({ deckPlaying: false, deckPosition: 90.02, anchor: paused }))).toBe("none");
  });
});

describe("driftAction settling time", () => {
  it("never corrects twice within the gap, whatever is wrong", () => {
    const soon = { lastCorrectionAt: 9000 };
    expect(driftAction(input({ ...soon, deckPosition: 85 }))).toBe("none");
    expect(driftAction(input({ ...soon, deckPlaying: false }))).toBe("none");
    expect(driftAction(input({ ...soon, anchor: paused }))).toBe("none");
  });

  it("corrects again once the gap has passed", () => {
    expect(driftAction(input({ lastCorrectionAt: 7000, deckPosition: 85 }))).toBe("seek");
  });
});

describe("learnLead", () => {
  it("moves half way towards where the player landed, so one slow seek doesn't swing it", () => {
    expect(learnLead(0.25, 0.4)).toBeCloseTo(0.45, 5);
  });

  it("shrinks when the player landed ahead", () => {
    expect(learnLead(0.25, -0.2)).toBeCloseTo(0.15, 5);
  });

  it("settles on a steady error over a few seeks", () => {
    // The player always needs 0.6 s; each seek lands (0.6 - lead) behind.
    let lead = 0.25;
    for (let i = 0; i < 4; i++) lead = learnLead(lead, 0.6 - lead);
    expect(lead).toBeGreaterThan(0.5);
    expect(lead).toBeLessThanOrEqual(0.6);
  });

  it("never goes below zero or above the cap", () => {
    expect(learnLead(0.1, -0.5)).toBe(0);
    expect(learnLead(1.8, 1.5)).toBe(MAX_LEAD_S);
  });

  it("ignores tiny errors, stalls and nonsense", () => {
    expect(learnLead(INITIAL_LEAD_S, 0.02)).toBe(INITIAL_LEAD_S);
    expect(learnLead(INITIAL_LEAD_S, 9)).toBe(INITIAL_LEAD_S);
    expect(learnLead(INITIAL_LEAD_S, Number.NaN)).toBe(INITIAL_LEAD_S);
  });
});
