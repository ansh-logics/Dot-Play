import { describe, expect, it } from "vitest";
import { LIMITS } from "./protocol";
import type { PublicState, QueueEntry } from "./protocol";
import { roomSession, suggestionDue } from "./suggestions";

const e = (n: number): QueueEntry => ({
  entryId: "e" + n,
  videoId: "v" + n,
  title: "T" + n,
  artist: "A",
  thumb: "",
  duration: 0,
});

const state = (queue: QueueEntry[], current: number): PublicState => ({
  members: {},
  queue,
  current,
  anchor: current >= 0 && queue[current] ? { entryId: queue[current].entryId, playing: true, position: 0, at: 0 } : null,
  seq: 1,
  locked: false,
});

describe("room suggestions", () => {
  it("is due once one song or none is left after the one playing", () => {
    expect(suggestionDue(state([e(1), e(2), e(3)], 0))).toBeNull();
    expect(suggestionDue(state([e(1), e(2), e(3)], 1))).toBe("e2");
    expect(suggestionDue(state([e(1), e(2), e(3)], 2))).toBe("e3");
  });

  it("is not due before the first song or when the queue is full", () => {
    expect(suggestionDue(state([e(1)], -1))).toBeNull();
    const full = Array.from({ length: LIMITS.queue }, (_, i) => e(i));
    expect(suggestionDue(state(full, LIMITS.queue - 1))).toBeNull();
  });

  it("turns the room queue into a session around the song playing", () => {
    const session = roomSession(state([e(1), e(2), e(3)], 1));
    expect(session.history.map((t) => t.videoId)).toEqual(["v1"]);
    expect(session.currentTrack?.videoId).toBe("v2");
    expect(session.upcoming.map((t) => t.videoId)).toEqual(["v3"]);
  });
});
