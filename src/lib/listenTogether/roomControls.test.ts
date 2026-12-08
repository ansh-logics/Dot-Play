import { describe, expect, it } from "vitest";
import type { SearchResult } from "../search";
import type { PublicState, QueueEntry, Role } from "./protocol";
import { reorderFrames, routeIntent, toSearchResult, toTrack } from "./roomControls";

const e = (n: number): QueueEntry => ({
  entryId: "e" + n,
  videoId: "v" + n,
  title: "T" + n,
  artist: "A",
  thumb: "",
  duration: 0,
});

const state = (over: Partial<PublicState> = {}): PublicState => ({
  members: {},
  queue: [e(1), e(2), e(3), e(4)],
  current: 0,
  anchor: { entryId: "e1", playing: true, position: 10, at: 1000 },
  seq: 1,
  locked: false,
  ...over,
});

const sr = (n: number): SearchResult => toSearchResult(e(n));

const ctx = (over: Partial<{ role: Role; state: PublicState; serverNow: number | null }> = {}) => ({
  role: "controller" as const,
  state: state(),
  serverNow: 3000,
  ...over,
});

describe("roomControls", () => {
  it("refuses localOnly for host too", () => {
    expect(routeIntent({ kind: "localOnly", what: "shuffle" }, ctx({ role: "host" }))).toEqual({
      refuse: "localOnly",
    });
  });

  it("refuses listener controls", () => {
    expect(routeIntent({ kind: "next" }, ctx({ role: "listener" }))).toEqual({
      refuse: "notController",
    });
  });

  it("pause sends the expected position", () => {
    expect(routeIntent({ kind: "togglePlayPause" }, ctx())).toEqual({
      send: [{ t: "pause", position: 12 }],
    });
  });

  it("plays from paused", () => {
    expect(
      routeIntent(
        { kind: "togglePlayPause" },
        ctx({
          state: state({
            anchor: { entryId: "e1", playing: false, position: 42, at: 1000 },
          }),
        }),
      ),
    ).toEqual({
      send: [{ t: "play", position: 42, at: 3000 }],
    });
  });

  it("refuses seek as notReady without a clock", () => {
    expect(routeIntent({ kind: "seek", seconds: 30 }, ctx({ serverNow: null }))).toEqual({
      refuse: "notReady",
    });
  });

  it("sends seek with serverNow", () => {
    expect(routeIntent({ kind: "seek", seconds: 30 }, ctx())).toEqual({
      send: [{ t: "seek", position: 30, at: 3000 }],
    });
  });

  it("starts the queue when nothing is playing yet", () => {
    expect(
      routeIntent(
        { kind: "togglePlayPause" },
        ctx({ state: state({ anchor: null, current: -1 }) }),
      ),
    ).toEqual({
      send: [{ t: "next" }],
    });
  });

  it("selectUpcoming finds the entry or falls back to setTrack", () => {
    expect(routeIntent({ kind: "selectUpcoming", track: sr(3) }, ctx())).toEqual({
      send: [{ t: "playEntry", entryId: "e3" }],
    });

    expect(routeIntent({ kind: "selectUpcoming", track: sr(9) }, ctx())).toEqual({
      send: [{ t: "setTrack", track: toTrack(sr(9)) }],
    });
  });

  it("queues playNext at the front of upcoming", () => {
    expect(routeIntent({ kind: "playNext", track: sr(9) }, ctx())).toEqual({
      send: [{ t: "queueAdd", tracks: [toTrack(sr(9))], next: true }],
    });
  });

  it("removes an upcoming entry by index or sends nothing if missing", () => {
    expect(routeIntent({ kind: "removeUpcoming", index: 1 }, ctx())).toEqual({
      send: [{ t: "queueRemove", entryId: "e3" }],
    });

    expect(routeIntent({ kind: "removeUpcoming", index: 9 }, ctx())).toEqual({
      send: [],
    });
  });

  it("clears upcoming", () => {
    expect(routeIntent({ kind: "clearUpcoming" }, ctx())).toEqual({
      send: [{ t: "queueClear" }],
    });
  });

  it("handles reorderFrames drag up, drag down, no change, and different lengths", () => {
    const before = [e(2), e(3), e(4)];

    expect(reorderFrames(before, [sr(4), sr(2), sr(3)], 0)).toEqual([
      { t: "queueMove", entryId: "e4", toIndex: 1 },
    ]);

    expect(reorderFrames(before, [sr(3), sr(4), sr(2)], 0)).toEqual([
      { t: "queueMove", entryId: "e2", toIndex: 3 },
    ]);

    expect(reorderFrames(before, [sr(2), sr(3), sr(4)], 0)).toEqual([]);
    expect(reorderFrames(before, [sr(2), sr(3)], 0)).toEqual([]);
  });

  it("round-trips toTrack and toSearchResult", () => {
    const original: SearchResult = {
      videoId: "vid123",
      title: "Song Title",
      artist: "Artist Name",
      thumbnailUrl: "https://example.com/thumb.jpg",
      itemType: "song",
    };

    const roundTripped = toSearchResult({
      entryId: "entry1",
      ...toTrack(original),
    });

    expect(roundTripped.videoId).toBe(original.videoId);
    expect(roundTripped.title).toBe(original.title);
    expect(roundTripped.artist).toBe(original.artist);
    expect(roundTripped.thumbnailUrl).toBe(original.thumbnailUrl);
  });
});
