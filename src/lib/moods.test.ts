import { describe, expect, it } from "vitest";
import type { StoredHistory } from "./listeningHistory";
import { MOOD_TILES, buildTasteProfile, forYouSeeds, hasForYou, isMoodPlaylistId, localDay, moodTileForPlaylistId } from "./moods";
import type { SearchResult } from "./search";

const DAY = 24 * 60 * 60 * 1000;
const NOW = new Date(2026, 11, 9, 15, 0, 0).getTime();

const song = (videoId: string, artist: string): SearchResult => ({
  videoId,
  title: `Song ${videoId}`,
  artist,
  thumbnailUrl: "",
});

const history = (plays: Array<[SearchResult, number]>, youtube: SearchResult[] = []): StoredHistory => ({
  localPlays: plays.map(([track, daysAgo]) => ({ track, playedAt: NOW - daysAgo * DAY })),
  youtube: youtube.length > 0 ? [{ title: "Last week", items: youtube }] : [],
  syncedAt: null,
});

describe("mood tiles", () => {
  it("gives the local date as year-month-day", () => {
    expect(localDay(NOW)).toBe("2026-12-09");
    expect(localDay(new Date(2026, 0, 5, 0, 0, 1).getTime())).toBe("2026-01-05");
  });

  it("maps a mix's playlist id back to its tile", () => {
    expect(isMoodPlaylistId("mood:workout")).toBe(true);
    expect(isMoodPlaylistId("VLmood:workout")).toBe(false);
    expect(moodTileForPlaylistId("mood:workout")?.label).toBe("Gym");
    expect(moodTileForPlaylistId("mood:nope")).toBeUndefined();
    expect(moodTileForPlaylistId("PL123")).toBeUndefined();
    expect(new Set(MOOD_TILES.map((t) => t.id)).size).toBe(MOOD_TILES.length);
  });
});

describe("taste profile", () => {
  it("weighs a recent play above an old one, with the top artist at 1", () => {
    const taste = buildTasteProfile(
      history([
        [song("a", "Recent"), 0],
        [song("b", "Old"), 30],
      ]),
      [],
      NOW,
      "recent",
    );
    expect(taste.artists).toEqual([
      { name: "Recent", weight: 1 },
      { name: "Old", weight: 0.5 },
    ]);
  });

  it("counts YouTube history a little and uses the first credited artist", () => {
    const credited: SearchResult = { ...song("c", "Lead & Guest"), artists: [{ name: "Lead", browseId: "UC1" }] };
    const taste = buildTasteProfile(history([[song("a", "Here"), 0]], [credited]), [], NOW, "recent");
    expect(taste.artists).toEqual([
      { name: "Here", weight: 1 },
      { name: "Lead", weight: 0.25 },
    ]);
  });

  it("avoids songs heard in the last day, or every heard song for For you", () => {
    const h = history(
      [
        [song("today", "A"), 0.5],
        [song("lastweek", "B"), 7],
        [song("today", "A"), 0.2],
      ],
      [song("yt", "C")],
    );
    expect(buildTasteProfile(h, ["liked1"], NOW, "recent")).toMatchObject({ likedIds: ["liked1"], avoidIds: ["today"] });
    expect(buildTasteProfile(h, [], NOW, "all").avoidIds).toEqual(["today", "lastweek", "yt"]);
  });

  it("is empty for an empty history", () => {
    const empty: StoredHistory = { localPlays: [], youtube: [], syncedAt: null };
    expect(buildTasteProfile(empty, [], NOW, "recent")).toEqual({ artists: [], likedIds: [], avoidIds: [] });
    expect(forYouSeeds(empty)).toEqual([]);
    expect(hasForYou(empty)).toBe(false);
  });
});

describe("For you seeds", () => {
  it("starts from the latest songs played here, then YouTube history, each song once", () => {
    const h = history(
      [
        [song("new", "A"), 0],
        [song("mid", "B"), 1],
        [song("old", "C"), 3],
      ],
      [song("yt1", "D"), song("mid", "B"), song("yt2", "E"), song("yt3", "F")],
    );
    expect(forYouSeeds(h)).toEqual(["new", "mid", "old", "yt1", "yt2"]);
    expect(hasForYou(h)).toBe(true);
  });
});
