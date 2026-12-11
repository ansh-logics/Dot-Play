import { beforeEach, describe, expect, it } from "vitest";
import { MAX_PINS, getPinnedPlaylists, isPinned, pinAsCard, pinPlaylist, unpinPlaylist } from "./pinnedPlaylists";

const card = (id: string, title = id, itemType: "playlist" | "album" = "playlist") => ({
  playlistId: id,
  title,
  thumbnailUrl: `${id}.jpg`,
  itemType,
});

beforeEach(() => {
  for (const pin of [...getPinnedPlaylists()]) unpinPlaylist(pin.playlistId);
});

describe("pinned playlists", () => {
  it("pins in order, once each", () => {
    pinPlaylist(card("PL1", "Road trip"));
    pinPlaylist(card("MPREb_1", "Discovery", "album"));
    pinPlaylist(card("PL1", "Road trip again"));
    expect(getPinnedPlaylists().map((p) => [p.playlistId, p.title, p.itemType])).toEqual([
      ["PL1", "Road trip", "playlist"],
      ["MPREb_1", "Discovery", "album"],
    ]);
    expect(isPinned("PL1")).toBe(true);
    expect(isPinned("PL9")).toBe(false);
    expect(isPinned(undefined)).toBe(false);
  });

  it("unpins", () => {
    pinPlaylist(card("PL1"));
    unpinPlaylist("PL1");
    expect(getPinnedPlaylists()).toEqual([]);
  });

  it("ignores a card without a playlist id, and names an untitled one", () => {
    pinPlaylist({ playlistId: "", title: "Nothing", thumbnailUrl: "", itemType: "playlist" });
    pinPlaylist({ playlistId: "PL2", title: "  ", thumbnailUrl: "", itemType: "playlist" });
    expect(getPinnedPlaylists().map((p) => p.title)).toEqual(["Playlist"]);
  });

  it("makes room by dropping the oldest pin", () => {
    for (let i = 0; i <= MAX_PINS; i += 1) pinPlaylist(card(`PL${i}`));
    const ids = getPinnedPlaylists().map((p) => p.playlistId);
    expect(ids).toHaveLength(MAX_PINS);
    expect(ids[0]).toBe("PL1");
    expect(ids[ids.length - 1]).toBe(`PL${MAX_PINS}`);
  });

  it("turns a pin back into a card the menu understands", () => {
    pinPlaylist(card("MPREb_1", "Discovery", "album"));
    expect(pinAsCard(getPinnedPlaylists()[0])).toEqual({
      videoId: "",
      title: "Discovery",
      artist: "Album",
      thumbnailUrl: "MPREb_1.jpg",
      playlistId: "MPREb_1",
      itemType: "album",
    });
  });
});
