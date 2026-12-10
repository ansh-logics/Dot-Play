import { describe, expect, it } from "vitest";
import { EMPTY_SEARCH_RESULTS, appendSearchResults, type SearchResult, type SearchResults } from "./search";

const song = (videoId: string): SearchResult => ({ videoId, title: videoId, artist: "Someone", thumbnailUrl: "" });
const album = (playlistId: string): SearchResult => ({
  videoId: "",
  playlistId,
  title: playlistId,
  artist: "Someone",
  thumbnailUrl: "",
  itemType: "album",
});

describe("appendSearchResults", () => {
  it("adds the next page after what is already listed", () => {
    const first: SearchResults = { ...EMPTY_SEARCH_RESULTS, songs: [song("a"), song("b")], continuation: "T1" };
    const more: SearchResults = { ...EMPTY_SEARCH_RESULTS, songs: [song("c")], continuation: "T2" };
    const all = appendSearchResults(first, more);
    expect(all.songs.map((s) => s.videoId)).toEqual(["a", "b", "c"]);
    expect(all.continuation).toBe("T2");
  });

  it("skips results the list already has", () => {
    const first: SearchResults = { ...EMPTY_SEARCH_RESULTS, songs: [song("a")], albums: [album("MPRE1")] };
    const more: SearchResults = { ...EMPTY_SEARCH_RESULTS, songs: [song("a"), song("b")], albums: [album("MPRE1")] };
    const all = appendSearchResults(first, more);
    expect(all.songs.map((s) => s.videoId)).toEqual(["a", "b"]);
    expect(all.albums).toHaveLength(1);
  });

  it("ends the list when the last page has no continuation", () => {
    const first: SearchResults = { ...EMPTY_SEARCH_RESULTS, songs: [song("a")], continuation: "T1" };
    expect(appendSearchResults(first, EMPTY_SEARCH_RESULTS).continuation).toBeUndefined();
  });

  it("keeps the top result", () => {
    const first: SearchResults = { ...EMPTY_SEARCH_RESULTS, top: song("top") };
    expect(appendSearchResults(first, EMPTY_SEARCH_RESULTS).top?.videoId).toBe("top");
  });
});
