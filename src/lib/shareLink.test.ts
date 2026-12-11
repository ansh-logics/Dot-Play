import { describe, expect, it } from "vitest";
import { shareUrl } from "./shareLink";

describe("shareUrl", () => {
  it("links a song to its watch page", () => {
    expect(shareUrl({ videoId: "khnokW3Mw24", itemType: "song" })).toBe(
      "https://music.youtube.com/watch?v=khnokW3Mw24",
    );
    // A song without a type (old saved queues) is still a song.
    expect(shareUrl({ videoId: "khnokW3Mw24" })).toBe("https://music.youtube.com/watch?v=khnokW3Mw24");
  });

  it("links a song by its video even when it came from a playlist", () => {
    expect(shareUrl({ videoId: "abc", playlistId: "PL123", itemType: "song" })).toBe(
      "https://music.youtube.com/watch?v=abc",
    );
  });

  it("links an artist to their channel", () => {
    expect(shareUrl({ videoId: "", playlistId: "UCRr1xG_2WIDs18a6cIiCxeA", itemType: "artist" })).toBe(
      "https://music.youtube.com/channel/UCRr1xG_2WIDs18a6cIiCxeA",
    );
  });

  it("links an album to its browse page", () => {
    expect(shareUrl({ videoId: "", playlistId: "MPREb_K8qWMWVqXGi", itemType: "album" })).toBe(
      "https://music.youtube.com/browse/MPREb_K8qWMWVqXGi",
    );
  });

  it("links a playlist, also when its card can play a first song", () => {
    expect(shareUrl({ videoId: "", playlistId: "PLbest", itemType: "playlist" })).toBe(
      "https://music.youtube.com/playlist?list=PLbest",
    );
    expect(shareUrl({ videoId: "abc", playlistId: "PLbest", itemType: "playlist" })).toBe(
      "https://music.youtube.com/playlist?list=PLbest",
    );
  });

  it("has no link for things that only exist in this app", () => {
    expect(shareUrl({ videoId: "", playlistId: "local:1a2b", itemType: "playlist" })).toBeNull();
    expect(shareUrl({ videoId: "", playlistId: "mood:chill", itemType: "playlist" })).toBeNull();
    expect(shareUrl({ videoId: "", playlistId: "FEmusic_liked_playlists", itemType: "playlist" })).toBeNull();
    expect(shareUrl({ videoId: "" })).toBeNull();
  });
});
