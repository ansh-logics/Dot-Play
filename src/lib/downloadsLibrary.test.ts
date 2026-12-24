import { describe, expect, it } from "vitest";
import type { DownloadedTrack } from "./downloads";
import {
  ALL_SONGS,
  MIX_MIN,
  RECENT_FALLBACK,
  TOP_MAX,
  addedLabel,
  buildLibrary,
  creditedArtists,
  defaultSort,
  formatLength,
  formatSize,
  formatTotalTime,
  groupTracks,
  lensAvailable,
  lensId,
  lensTitle,
  lensTracks,
  meterCells,
  playTallies,
  playedLabel,
  sameLens,
  searchTracks,
  sizeParts,
  sortTracks,
  tierOf,
  timeParts,
  type PlayTally,
} from "./downloadsLibrary";

/** Noon on 23 Dec 2026, local time. */
const NOW = new Date(2026, 11, 23, 12, 0, 0).getTime();
const DAY = 86_400_000;
const MB = 1024 * 1024;

/** Seconds since 1970 for 10:00 local time, `daysAgo` days before NOW's day. */
function at(daysAgo: number, hour = 10): number {
  return Math.floor(new Date(2026, 11, 23 - daysAgo, hour, 0, 0).getTime() / 1000);
}

function song(id: string, over: Partial<DownloadedTrack> = {}): DownloadedTrack {
  return {
    trackId: id,
    title: `Song ${id}`,
    artist: "Artist",
    album: null,
    durationMs: 200_000,
    providerId: "p",
    filePath: `/music/${id}.flac`,
    quality: "lossless",
    sampleRate: 44_100,
    bitDepth: 16,
    fileBytes: 30 * MB,
    verified: true,
    downloadedAtUnix: at(0),
    ...over,
  };
}

const ids = (tracks: { trackId: string }[]) => tracks.map((t) => t.trackId);

describe("creditedArtists", () => {
  it("splits a credit line into its artists", () => {
    expect(creditedArtists("Pritam, Arijit Singh & Shreya Ghoshal")).toEqual(["Pritam", "Arijit Singh", "Shreya Ghoshal"]);
    expect(creditedArtists("Drake feat. Rihanna")).toEqual(["Drake", "Rihanna"]);
  });

  it("names an empty credit Unknown artist", () => {
    expect(creditedArtists("  ")).toEqual(["Unknown artist"]);
  });
});

describe("buildLibrary", () => {
  it("lists the newest download first and adds up the totals", () => {
    const lib = buildLibrary(
      [
        song("old", { downloadedAtUnix: at(20), fileBytes: 10 * MB, durationMs: 100_000 }),
        song("new", { downloadedAtUnix: at(0), fileBytes: 50 * MB, durationMs: null, sampleRate: 96_000, bitDepth: 24 }),
        song("mid", { downloadedAtUnix: at(3), fileBytes: 20 * MB, durationMs: 300_000, artist: "Other" }),
      ],
      { mid: { plays: 4, last: NOW - DAY } },
      NOW,
    );

    expect(ids(lib.tracks)).toEqual(["new", "mid", "old"]);
    expect(lib.totals).toEqual({
      count: 3,
      bytes: 80 * MB,
      durationMs: 400_000,
      unknownDurations: 1,
      artists: 2,
      hiRes: 1,
      addedThisWeek: 2,
      played: 1,
    });
    expect(lib.largest?.trackId).toBe("new");
    expect(lib.tracks[1]).toMatchObject({ plays: 4, lastPlayed: NOW - DAY, mainArtist: "Other" });
    expect(lib.tracks[0]).toMatchObject({ plays: 0, lastPlayed: 0, hiRes: true });
  });

  it("is empty for no downloads", () => {
    const lib = buildLibrary([], {}, NOW);
    expect(lib.tracks).toEqual([]);
    expect(lib.totals.count).toBe(0);
    expect(lib.quality).toEqual([]);
    expect(lib.bestSpec).toBeNull();
    expect(lib.largest).toBeNull();
    expect(lib.mixes.map((m) => m.id)).toEqual(["all"]);
  });

  it("ignores a broken file size and a play tally from an inherited key", () => {
    const lib = buildLibrary([song("a", { fileBytes: Number.NaN }), song("toString")], {}, NOW);
    expect(lib.totals.bytes).toBe(30 * MB);
    expect(lib.tracks.every((t) => t.plays === 0)).toBe(true);
  });

  it("counts Hi-Res only from the file's own numbers", () => {
    expect(tierOf({ hiRes: true, quality: "lossless" })).toBe("hi_res_lossless");
    expect(tierOf({ hiRes: false, quality: "hi_res_lossless" })).toBe("lossless");
    expect(tierOf({ hiRes: false, quality: "standard" })).toBe("standard");

    const lib = buildLibrary(
      [
        song("hi", { sampleRate: 192_000, bitDepth: 24, fileBytes: 90 * MB }),
        song("hi2", { sampleRate: 48_000, bitDepth: 24, fileBytes: 60 * MB }),
        song("cd"),
        song("claimed", { quality: "hi_res_lossless", sampleRate: null, bitDepth: null }),
        song("lossy", { quality: "standard", sampleRate: 44_100, bitDepth: null, fileBytes: 5 * MB }),
      ],
      {},
      NOW,
    );

    expect(lib.quality).toEqual([
      { tier: "hi_res_lossless", label: "Hi-Res", count: 2, bytes: 150 * MB, share: 2 / 5 },
      { tier: "lossless", label: "Lossless", count: 2, bytes: 60 * MB, share: 2 / 5 },
      { tier: "standard", label: "Standard", count: 1, bytes: 5 * MB, share: 1 / 5 },
    ]);
    expect(lib.bestSpec).toEqual({ sampleRate: 192_000, bitDepth: 24 });
  });

  it("leaves out a quality nobody has", () => {
    const lib = buildLibrary([song("a"), song("b")], {}, NOW);
    expect(lib.quality.map((q) => q.tier)).toEqual(["lossless"]);
  });

  it("groups artists by every credited name, most songs first", () => {
    const lib = buildLibrary(
      [
        song("1", { artist: "Pritam, Arijit Singh", downloadedAtUnix: at(5), fileBytes: 10 * MB }),
        song("2", { artist: "arijit singh", downloadedAtUnix: at(1), fileBytes: 20 * MB }),
        song("3", { artist: "Pritam", downloadedAtUnix: at(2), fileBytes: 40 * MB }),
        song("4", { artist: "Zed", downloadedAtUnix: at(0), fileBytes: 1 * MB }),
      ],
      {},
      NOW,
    );

    expect(lib.artists).toEqual([
      // Two songs each: the one with the newer download comes first, spelled as that download spells it.
      { name: "arijit singh", count: 2, bytes: 30 * MB, latest: at(1) },
      { name: "Pritam", count: 2, bytes: 50 * MB, latest: at(2) },
      { name: "Zed", count: 1, bytes: 1 * MB, latest: at(0) },
    ]);
    expect(lib.totals.artists).toBe(3);
  });
});

describe("mixes", () => {
  const many = (count: number, over: (i: number) => Partial<DownloadedTrack>) =>
    Array.from({ length: count }, (_, i) => song(`s${String(i).padStart(2, "0")}`, over(i)));

  it("offers Just added for this week's downloads when some are older", () => {
    const lib = buildLibrary(
      many(6, (i) => ({ downloadedAtUnix: at(i < 3 ? i : 20 + i) })),
      {},
      NOW,
    );
    const recent = lib.mixes.find((m) => m.id === "recent");
    expect(recent?.hint).toBe("Downloaded this week");
    expect(ids(recent?.tracks ?? [])).toEqual(["s00", "s01", "s02"]);
    expect(recent?.durationMs).toBe(600_000);
  });

  it("falls back to the newest downloads when little is new this week", () => {
    const lib = buildLibrary(
      many(20, (i) => ({ downloadedAtUnix: at(10 + i) })),
      {},
      NOW,
    );
    const recent = lib.mixes.find((m) => m.id === "recent");
    expect(recent?.hint).toBe("Your newest downloads");
    expect(recent?.tracks).toHaveLength(RECENT_FALLBACK);
    expect(recent?.tracks[0].trackId).toBe("s00");
  });

  it("uses the newest downloads when everything is from this week", () => {
    const lib = buildLibrary(
      many(20, (i) => ({ downloadedAtUnix: at(0, 11) - i * 60 })),
      {},
      NOW,
    );
    const recent = lib.mixes.find((m) => m.id === "recent");
    expect(recent?.hint).toBe("Your newest downloads");
    expect(recent?.tracks).toHaveLength(RECENT_FALLBACK);
  });

  it("does not offer a mix that would be every song again", () => {
    const lib = buildLibrary(
      many(5, (i) => ({ downloadedAtUnix: at(i), sampleRate: 96_000, bitDepth: 24 })),
      {},
      NOW,
    );
    // All five are from this week, none played, all Hi-Res.
    expect(lib.mixes.map((m) => m.id)).toEqual(["all"]);
  });

  it("orders Most played by plays, caps it, and offers it even when every song was played", () => {
    const saved = many(30, (i) => ({ downloadedAtUnix: at(i) }));
    const plays: Record<string, PlayTally> = {};
    saved.forEach((t, i) => {
      plays[t.trackId] = { plays: i + 1, last: NOW - i * 1000 };
    });
    const lib = buildLibrary(saved, plays, NOW);
    const top = lib.mixes.find((m) => m.id === "top");
    expect(top?.tracks).toHaveLength(TOP_MAX);
    expect(ids(top?.tracks ?? []).slice(0, 3)).toEqual(["s29", "s28", "s27"]);

    const few = buildLibrary(saved.slice(0, 3), plays, NOW);
    expect(few.mixes.map((m) => m.id)).toEqual(["all", "top"]);
    expect(ids(few.mixes[1].tracks)).toEqual(["s02", "s01", "s00"]);
  });

  it("breaks a tie in plays by the most recent play", () => {
    const lib = buildLibrary(
      [song("a"), song("b"), song("c")],
      { a: { plays: 2, last: 100 }, b: { plays: 2, last: 300 }, c: { plays: 2, last: 200 } },
      NOW,
    );
    expect(ids(lib.mixes.find((m) => m.id === "top")?.tracks ?? [])).toEqual(["b", "c", "a"]);
  });

  it("offers Not played yet, Rediscover and Hi-Res when each has enough songs", () => {
    const saved = [
      ...many(3, (i) => ({ downloadedAtUnix: at(40 + i) })), // s00..s02: played long ago
      ...["n1", "n2", "n3"].map((id, i) => song(id, { downloadedAtUnix: at(50 + i) })), // never played
      ...["h1", "h2", "h3"].map((id, i) => song(id, { downloadedAtUnix: at(60 + i), sampleRate: 96_000, bitDepth: 24 })),
    ];
    const plays: Record<string, PlayTally> = {
      s00: { plays: 1, last: NOW - 45 * DAY },
      s01: { plays: 1, last: NOW - 90 * DAY },
      s02: { plays: 1, last: NOW - 31 * DAY },
      h1: { plays: 5, last: NOW - DAY },
      h2: { plays: 5, last: NOW - 2 * DAY },
      h3: { plays: 5, last: NOW - 3 * DAY },
    };
    const lib = buildLibrary(saved, plays, NOW);

    expect(lib.mixes.map((m) => m.id)).toEqual(["all", "top", "fresh", "rediscover", "quality:hi_res_lossless"]);
    expect(ids(lib.mixes.find((m) => m.id === "fresh")?.tracks ?? [])).toEqual(["n1", "n2", "n3"]);
    // Longest ago first.
    expect(ids(lib.mixes.find((m) => m.id === "rediscover")?.tracks ?? [])).toEqual(["s01", "s00", "s02"]);
    expect(ids(lib.mixes.find((m) => m.id === "quality:hi_res_lossless")?.tracks ?? [])).toEqual(["h1", "h2", "h3"]);
  });

  it(`needs ${MIX_MIN} songs for a mix`, () => {
    const lib = buildLibrary(
      [
        song("a", { downloadedAtUnix: at(50) }),
        song("b", { downloadedAtUnix: at(51) }),
        song("c", { downloadedAtUnix: at(52), sampleRate: 96_000, bitDepth: 24 }),
        song("d", { downloadedAtUnix: at(53), sampleRate: 96_000, bitDepth: 24 }),
      ],
      { a: { plays: 3, last: NOW }, b: { plays: 1, last: NOW } },
      NOW,
    );
    // Two played, two unplayed, two Hi-Res: none reaches three.
    expect(lib.mixes.map((m) => m.id)).toEqual(["all"]);
  });
});

describe("lenses", () => {
  const lib = buildLibrary(
    [
      song("1", { artist: "Pritam, Arijit Singh", downloadedAtUnix: at(1) }),
      song("2", { artist: "Arijit Singh", downloadedAtUnix: at(2), sampleRate: 96_000, bitDepth: 24 }),
      song("3", { artist: "Zed", downloadedAtUnix: at(3), quality: "standard" }),
    ],
    {},
    NOW,
  );

  it("names and identifies each lens", () => {
    expect(lensId(ALL_SONGS)).toBe("all");
    expect(lensId({ kind: "artist", name: " Arijit Singh " })).toBe("artist:arijit singh");
    expect(lensId({ kind: "quality", tier: "lossless" })).toBe("quality:lossless");
    expect(sameLens({ kind: "artist", name: "ZED" }, { kind: "artist", name: "Zed" })).toBe(true);
    expect(sameLens({ kind: "recent" }, { kind: "top" })).toBe(false);
    expect(lensTitle({ kind: "fresh" })).toBe("Not played yet");
    expect(lensTitle({ kind: "quality", tier: "hi_res_lossless" })).toBe("Hi-Res");
    expect(lensTitle({ kind: "artist", name: "Zed" })).toBe("Zed");
  });

  it("shows an artist's songs wherever the artist is credited", () => {
    expect(ids(lensTracks(lib, { kind: "artist", name: "arijit singh" }))).toEqual(["1", "2"]);
    expect(ids(lensTracks(lib, { kind: "artist", name: "Pritam" }))).toEqual(["1"]);
  });

  it("shows a quality's songs", () => {
    expect(ids(lensTracks(lib, { kind: "quality", tier: "hi_res_lossless" }))).toEqual(["2"]);
    expect(ids(lensTracks(lib, { kind: "quality", tier: "lossless" }))).toEqual(["1"]);
    expect(ids(lensTracks(lib, { kind: "quality", tier: "standard" }))).toEqual(["3"]);
  });

  it("shows every song for a mix that is not offered, and says the lens is gone", () => {
    expect(ids(lensTracks(lib, { kind: "top" }))).toEqual(["1", "2", "3"]);
    expect(lensAvailable(lib, { kind: "top" })).toBe(false);
    expect(lensAvailable(lib, ALL_SONGS)).toBe(true);
    expect(lensAvailable(lib, { kind: "artist", name: "Zed" })).toBe(true);
    expect(lensAvailable(lib, { kind: "artist", name: "Nobody" })).toBe(false);
  });
});

describe("searchTracks", () => {
  const lib = buildLibrary(
    [
      song("1", { title: "Kesariya", artist: "Arijit Singh", album: "Brahmastra" }),
      song("2", { title: "Blinding Lights", artist: "The Weeknd", album: "After Hours" }),
      song("3", { title: "Starboy", artist: "The Weeknd, Daft Punk", album: null }),
    ],
    {},
    NOW,
  );

  it("matches every word across title, artist and album", () => {
    expect(ids(searchTracks(lib.tracks, "weeknd"))).toEqual(["2", "3"]);
    expect(ids(searchTracks(lib.tracks, "WEEKND after"))).toEqual(["2"]);
    expect(ids(searchTracks(lib.tracks, "brahma"))).toEqual(["1"]);
    expect(searchTracks(lib.tracks, "nothing here")).toEqual([]);
  });

  it("returns the same list for an empty query", () => {
    expect(searchTracks(lib.tracks, "   ")).toBe(lib.tracks);
  });

  it("ignores accents on either side", () => {
    const accented = buildLibrary(
      [song("1", { title: "Déjà Vu", artist: "Beyoncé" }), song("2", { title: "Halo", artist: "Beyonce" })],
      {},
      NOW,
    );
    expect(ids(searchTracks(accented.tracks, "beyonce")).sort()).toEqual(["1", "2"]);
    expect(ids(searchTracks(accented.tracks, "BEYONCÉ deja"))).toEqual(["1"]);
  });
});

describe("sortTracks", () => {
  const lib = buildLibrary(
    [
      song("a", { title: "Zebra", artist: "Beta", downloadedAtUnix: at(3), fileBytes: 10 * MB, durationMs: 100_000 }),
      song("b", { title: "apple", artist: "alpha", downloadedAtUnix: at(1), fileBytes: 30 * MB, durationMs: null }),
      song("c", { title: "Mango 10", artist: "Beta", downloadedAtUnix: at(2), fileBytes: 20 * MB, durationMs: 300_000 }),
      song("d", { title: "Mango 2", artist: "Alpha", downloadedAtUnix: at(4), fileBytes: 40 * MB, durationMs: 200_000 }),
    ],
    { a: { plays: 9, last: 5 }, c: { plays: 2, last: 9 } },
    NOW,
  );

  it("orders by each key without changing the list it was given", () => {
    const before = ids(lib.tracks);
    expect(ids(sortTracks(lib.tracks, "added"))).toEqual(["b", "c", "a", "d"]);
    expect(ids(sortTracks(lib.tracks, "title"))).toEqual(["b", "d", "c", "a"]);
    expect(ids(sortTracks(lib.tracks, "artist"))).toEqual(["b", "d", "c", "a"]);
    expect(ids(sortTracks(lib.tracks, "size"))).toEqual(["d", "b", "c", "a"]);
    // An unknown length goes last.
    expect(ids(sortTracks(lib.tracks, "length"))).toEqual(["c", "d", "a", "b"]);
    expect(ids(sortTracks(lib.tracks, "plays"))).toEqual(["a", "c", "b", "d"]);
    // Never played first (newest of them first), then the ones played longest ago.
    expect(ids(sortTracks(lib.tracks, "unplayed"))).toEqual(["b", "d", "a", "c"]);
    expect(ids(lib.tracks)).toEqual(before);
  });

  it("opens each lens in the order that suits it", () => {
    expect(defaultSort(ALL_SONGS)).toBe("added");
    expect(defaultSort({ kind: "top" })).toBe("plays");
    expect(defaultSort({ kind: "rediscover" })).toBe("unplayed");
    expect(defaultSort({ kind: "artist", name: "Alpha" })).toBe("added");
  });
});

describe("groupTracks", () => {
  it("puts Newest under Today, Yesterday, Last 7 days, Last 30 days and Earlier", () => {
    const lib = buildLibrary(
      [
        song("today", { downloadedAtUnix: at(0, 1) }),
        song("yesterday", { downloadedAtUnix: at(1, 23) }),
        song("week", { downloadedAtUnix: at(6) }),
        song("month-a", { downloadedAtUnix: at(7) }),
        song("month-b", { downloadedAtUnix: at(29) }),
        song("earlier", { downloadedAtUnix: at(30) }),
      ],
      {},
      NOW,
    );
    const groups = groupTracks(sortTracks(lib.tracks, "added"), "added", NOW);
    expect(groups.map((g) => [g.label, ids(g.tracks)])).toEqual([
      ["Today", ["today"]],
      ["Yesterday", ["yesterday"]],
      ["Last 7 days", ["week"]],
      ["Last 30 days", ["month-a", "month-b"]],
      ["Earlier", ["earlier"]],
    ]);
  });

  it("puts Artist under each first artist", () => {
    const lib = buildLibrary(
      [song("1", { artist: "Beta, Alpha" }), song("2", { artist: "alpha" }), song("3", { artist: "Alpha" })],
      {},
      NOW,
    );
    const groups = groupTracks(sortTracks(lib.tracks, "artist"), "artist", NOW);
    expect(groups.map((g) => [g.label, g.tracks.length])).toEqual([
      ["alpha", 2],
      ["Beta", 1],
    ]);
  });

  it("keeps spellings the sort treats as one artist under one heading", () => {
    const lib = buildLibrary(
      [
        song("1", { title: "A", artist: "Beyoncé" }),
        song("2", { title: "B", artist: "Beyonce" }),
        song("3", { title: "C", artist: "Beyoncé" }),
        song("4", { title: "D", artist: "Coldplay" }),
      ],
      {},
      NOW,
    );
    const groups = groupTracks(sortTracks(lib.tracks, "artist"), "artist", NOW);
    expect(groups.map((g) => ids(g.tracks))).toEqual([["1", "2", "3"], ["4"]]);
    expect(new Set(groups.map((g) => g.key)).size).toBe(groups.length);
  });

  it("is one group with no heading for the other orders, and none for no songs", () => {
    const lib = buildLibrary([song("1"), song("2")], {}, NOW);
    expect(groupTracks(lib.tracks, "size", NOW)).toEqual([{ key: "all", label: "", tracks: lib.tracks }]);
    expect(groupTracks([], "added", NOW)).toEqual([]);
    expect(groupTracks([], "title", NOW)).toEqual([]);
  });
});

describe("formatting", () => {
  it("writes a song's length", () => {
    expect(formatLength(225_000)).toBe("3:45");
    expect(formatLength(59_400)).toBe("0:59");
    expect(formatLength(3_727_000)).toBe("1:02:07");
    expect(formatLength(null)).toBe("");
    expect(formatLength(0)).toBe("");
  });

  it("writes a total time in hours and minutes", () => {
    expect(timeParts(0)).toEqual([{ value: "0", unit: "min" }]);
    expect(timeParts(48 * 60_000)).toEqual([{ value: "48", unit: "min" }]);
    expect(timeParts(2 * 3_600_000)).toEqual([{ value: "2", unit: "h" }]);
    expect(formatTotalTime(9 * 3_600_000 + 12 * 60_000)).toBe("9 h 12 min");
    expect(formatTotalTime(48 * 60_000)).toBe("48 min");
  });

  it("writes a size with a fitting unit", () => {
    expect(sizeParts(0)).toEqual({ value: "0", unit: "MB" });
    expect(sizeParts(300 * 1024)).toEqual({ value: "300", unit: "KB" });
    expect(sizeParts(96.4 * MB)).toEqual({ value: "96.4", unit: "MB" });
    expect(sizeParts(812 * MB)).toEqual({ value: "812", unit: "MB" });
    expect(formatSize(4.21 * 1024 * MB)).toBe("4.21 GB");
    expect(formatSize(12.34 * 1024 * MB)).toBe("12.3 GB");
  });

  it("says when a song was added", () => {
    expect(addedLabel(at(0, 1), NOW)).toBe("Today");
    expect(addedLabel(at(1, 23), NOW)).toBe("Yesterday");
    expect(addedLabel(at(3), NOW)).toBe("3 days ago");
    expect(addedLabel(at(6), NOW)).toBe("6 days ago");
    expect(addedLabel(at(7), NOW)).toBe(
      new Date(2026, 11, 16).toLocaleDateString(undefined, { day: "numeric", month: "short" }),
    );
    expect(addedLabel(Math.floor(new Date(2025, 5, 2).getTime() / 1000), NOW)).toBe(
      new Date(2025, 5, 2).toLocaleDateString(undefined, { day: "numeric", month: "short", year: "numeric" }),
    );
    expect(addedLabel(0, NOW)).toBe("");
  });

  it("says when a song was last played", () => {
    expect(playedLabel(0, NOW)).toBe("Not played");
    expect(playedLabel(at(0, 1) * 1000, NOW)).toBe("Played today");
    expect(playedLabel(at(1, 23) * 1000, NOW)).toBe("Played yesterday");
    expect(playedLabel(at(3) * 1000, NOW)).toBe("Played 3 days ago");
    expect(playedLabel(at(40) * 1000, NOW)).toBe(`Played ${addedLabel(at(40), NOW)}`);
  });
});

describe("meterCells", () => {
  const sum = (cells: number[]) => cells.reduce((a, b) => a + b, 0);

  it("shares the cells by size and always fills the meter", () => {
    expect(meterCells([1, 1], 24)).toEqual([12, 12]);
    expect(meterCells([42, 80, 6], 24)).toEqual([8, 15, 1]);
    expect(sum(meterCells([1, 1, 1], 24))).toBe(24);
    expect(sum(meterCells([7, 3, 5], 24))).toBe(24);
  });

  it("gives every part at least one cell, taking it from the biggest", () => {
    expect(meterCells([1000, 1, 1], 24)).toEqual([22, 1, 1]);
    expect(meterCells([1, 0, 999], 24)).toEqual([1, 0, 23]);
  });

  it("is empty for nothing to show or too few cells", () => {
    expect(meterCells([0, 0], 24)).toEqual([0, 0]);
    expect(meterCells([], 24)).toEqual([]);
    expect(meterCells([1, 1, 1], 2)).toEqual([0, 0, 0]);
    expect(meterCells([5, Number.NaN, -3], 10)).toEqual([10, 0, 0]);
  });
});

describe("playTallies", () => {
  it("picks the plays of the given songs, skipping unplayed and inherited keys", () => {
    const stats = {
      a: { p: 3, last: 10, s: 100 },
      b: { p: 0, last: 0, s: 12 },
      other: { p: 9, last: 50, s: 999 },
    };
    expect(playTallies(stats, ["a", "b", "missing", "toString", "__proto__"])).toEqual({ a: { plays: 3, last: 10 } });
  });
});
