import { describe, expect, it } from "vitest";
import type { LocalPlaylist, LocalTrack } from "./imports";
import { ownsPlaylist, playlistEditKind, withoutLocalSong } from "./playlistEdit";

describe("playlistEditKind", () => {
  it("lets imported playlists be edited", () => {
    expect(playlistEditKind("local:1a2b")).toBe("local");
  });

  it("treats a normal YouTube Music playlist as possibly the user's own", () => {
    expect(playlistEditKind("PLabc123")).toBe("account");
    expect(playlistEditKind("VLPLabc123")).toBe("account");
  });

  it("never edits albums, radios, mixes, Liked Music or mood mixes", () => {
    for (const id of ["MPREb_K8qWMWVqXGi", "OLAK5uy_abc", "RDCLAK5uy_abc", "RDAMVMabc", "LM", "VLLM", "mood:chill", ""]) {
      expect(playlistEditKind(id)).toBeNull();
    }
  });
});

describe("ownsPlaylist", () => {
  const own = [{ playlistId: "PLmine" }, { playlistId: "VLPLalso" }];

  it("matches with or without the VL prefix", () => {
    expect(ownsPlaylist("PLmine", own)).toBe(true);
    expect(ownsPlaylist("VLPLmine", own)).toBe(true);
    expect(ownsPlaylist("PLalso", own)).toBe(true);
  });

  it("is false for someone else's playlist", () => {
    expect(ownsPlaylist("PLtheirs", own)).toBe(false);
    expect(ownsPlaylist("PLmine", [])).toBe(false);
  });
});

describe("withoutLocalSong", () => {
  const track = (title: string, videoId: string | null): LocalTrack => ({
    title,
    artist: "Someone",
    album: "",
    durationMs: 0,
    coverUrl: "",
    match: videoId ? { videoId, title, artist: "Someone", thumbnailUrl: "", duration: "", confidence: 1 } : null,
  });
  const playlist: LocalPlaylist = {
    id: "local:1",
    source: "spotify",
    sourceUrl: "",
    kind: "Playlist",
    title: "Mix",
    description: "",
    owner: "",
    cover: "",
    importedAt: 0,
    tracks: [track("One", "a"), track("Lost", null), track("Two", "b"), track("One again", "a")],
  };

  it("drops every copy of the song and keeps the rest in order", () => {
    const next = withoutLocalSong(playlist, "a");
    expect(next.tracks.map((t) => t.title)).toEqual(["Lost", "Two"]);
    expect(next.id).toBe("local:1");
  });

  it("leaves the original untouched", () => {
    withoutLocalSong(playlist, "a");
    expect(playlist.tracks).toHaveLength(4);
  });
});
