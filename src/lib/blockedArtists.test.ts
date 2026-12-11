import { beforeEach, describe, expect, it } from "vitest";
import {
  artistToBlock,
  blockArtist,
  getBlockedArtists,
  isArtistBlocked,
  isTrackBlocked,
  unblockArtist,
  withoutBlocked,
  type BlockedArtist,
} from "./blockedArtists";
import type { SearchResult } from "./search";

const song = (title: string, artist: string, artists?: SearchResult["artists"]): SearchResult => ({
  videoId: title,
  title,
  artist,
  artists,
  thumbnailUrl: "",
});

const DRAKE: BlockedArtist = { name: "Drake", browseId: "UCdrake" };

beforeEach(() => {
  for (const artist of [...getBlockedArtists()]) unblockArtist(artist);
});

describe("artistToBlock", () => {
  it("takes the first linked artist", () => {
    const track = song("One Dance", "Drake, Wizkid & Kyla", [
      { name: "Drake", browseId: "UCdrake" },
      { name: "Wizkid", browseId: "UCwiz" },
    ]);
    expect(artistToBlock(track)).toEqual(DRAKE);
  });

  it("falls back to the first name in the artist line", () => {
    expect(artistToBlock(song("One Dance", "Drake, Wizkid • 3M views"))).toEqual({ name: "Drake", browseId: "" });
  });

  it("has nothing to offer without an artist", () => {
    expect(artistToBlock(song("Untitled", ""))).toBeNull();
  });
});

describe("isTrackBlocked", () => {
  it("matches a linked artist by id, whatever the name says", () => {
    const track = song("Song", "Drizzy", [{ name: "Drizzy", browseId: "UCdrake" }]);
    expect(isTrackBlocked(track, [DRAKE])).toBe(true);
  });

  it("matches by name when there is no id, ignoring case", () => {
    expect(isTrackBlocked(song("Song", "DRAKE"), [{ name: "drake", browseId: "" }])).toBe(true);
    expect(isTrackBlocked(song("Song", "Future, Drake & 21 Savage"), [DRAKE])).toBe(true);
    expect(isTrackBlocked(song("Song", "Future feat. Drake"), [DRAKE])).toBe(true);
  });

  it("does not match a longer name that only contains the blocked one", () => {
    expect(isTrackBlocked(song("Song", "Nick Drake"), [DRAKE])).toBe(false);
    expect(isTrackBlocked(song("Song", "Drakeo the Ruler"), [DRAKE])).toBe(false);
  });

  it("counts an artist card as that artist", () => {
    const card: SearchResult = { videoId: "", title: "Drake", artist: "Artist", thumbnailUrl: "", itemType: "artist", playlistId: "UCdrake" };
    expect(isTrackBlocked(card, [DRAKE])).toBe(true);
  });

  it("lets everything through when nobody is blocked", () => {
    expect(isTrackBlocked(song("Song", "Drake"), [])).toBe(false);
  });
});

describe("withoutBlocked", () => {
  it("drops blocked artists' songs and keeps the order of the rest", () => {
    const list = [song("a", "Adele"), song("b", "Drake"), song("c", "Sade")];
    expect(withoutBlocked(list, [DRAKE]).map((s) => s.title)).toEqual(["a", "c"]);
  });

  it("returns the same array when nothing is dropped", () => {
    const list = [song("a", "Adele")];
    expect(withoutBlocked(list, [DRAKE])).toBe(list);
    expect(withoutBlocked(list, [])).toBe(list);
  });
});

describe("the saved list", () => {
  it("blocks once, and unblocks by id or by name", () => {
    blockArtist(DRAKE);
    blockArtist({ name: "drake", browseId: "" });
    expect(getBlockedArtists()).toEqual([DRAKE]);
    expect(isArtistBlocked({ name: "Someone else", browseId: "UCdrake" })).toBe(true);

    unblockArtist({ name: "DRAKE", browseId: "" });
    expect(getBlockedArtists()).toEqual([]);
  });

  it("ignores an empty name", () => {
    blockArtist({ name: "  ", browseId: "" });
    expect(getBlockedArtists()).toEqual([]);
  });
});
