import { describe, expect, it } from "vitest";
import { parseMusicLink } from "./musicLink";
import { shareUrl } from "./shareLink";

describe("parseMusicLink", () => {
  it("reads song links from YouTube Music, YouTube and youtu.be", () => {
    const song = { kind: "song", videoId: "khnokW3Mw24" };
    expect(parseMusicLink("https://music.youtube.com/watch?v=khnokW3Mw24&si=abc")).toEqual(song);
    expect(parseMusicLink("https://www.youtube.com/watch?v=khnokW3Mw24&t=42s")).toEqual(song);
    expect(parseMusicLink("https://youtu.be/khnokW3Mw24?si=abc")).toEqual(song);
    expect(parseMusicLink("  music.youtube.com/watch?v=khnokW3Mw24  ")).toEqual(song);
  });

  it("prefers the song when a watch link also names a playlist", () => {
    expect(parseMusicLink("https://music.youtube.com/watch?v=khnokW3Mw24&list=PLabc")).toEqual({
      kind: "song",
      videoId: "khnokW3Mw24",
    });
  });

  it("reads playlist, album and artist links", () => {
    expect(parseMusicLink("https://music.youtube.com/playlist?list=PLbest123")).toEqual({ kind: "playlist", id: "PLbest123" });
    expect(parseMusicLink("https://music.youtube.com/browse/VLPLbest123")).toEqual({ kind: "playlist", id: "PLbest123" });
    expect(parseMusicLink("https://music.youtube.com/browse/MPREb_K8qWMWVqXGi")).toEqual({ kind: "album", id: "MPREb_K8qWMWVqXGi" });
    expect(parseMusicLink("https://music.youtube.com/channel/UCRr1xG_2WIDs18a6cIiCxeA")).toEqual({
      kind: "artist",
      id: "UCRr1xG_2WIDs18a6cIiCxeA",
    });
  });

  it("reads back every link Copy Link makes", () => {
    const items = [
      { videoId: "khnokW3Mw24", itemType: "song" as const },
      { videoId: "", playlistId: "UCRr1xG_2WIDs18a6cIiCxeA", itemType: "artist" as const },
      { videoId: "", playlistId: "MPREb_K8qWMWVqXGi", itemType: "album" as const },
      { videoId: "", playlistId: "PLbest123", itemType: "playlist" as const },
    ];
    for (const item of items) {
      expect(parseMusicLink(shareUrl(item) ?? "")).not.toBeNull();
    }
  });

  it("ignores search text, other sites and broken links", () => {
    for (const text of [
      "",
      "daft punk",
      "get lucky youtube.com",
      "https://open.spotify.com/track/abc",
      "https://music.youtube.com/",
      "https://music.youtube.com/watch?v=short",
      "https://music.youtube.com/browse/FEmusic_home",
      "https://evil.example/music.youtube.com/watch?v=khnokW3Mw24",
    ]) {
      expect(parseMusicLink(text)).toBeNull();
    }
  });
});
