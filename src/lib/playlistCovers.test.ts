import { beforeEach, describe, expect, it } from "vitest";
import {
  clearRememberedCovers,
  coverOrFirstSong,
  firstSongCover,
  isMissingCover,
  rememberCover,
  rememberedCover,
} from "./playlistCovers";

beforeEach(() => clearRememberedCovers());

describe("isMissingCover", () => {
  it("counts no address and YouTube Music's stand-in pictures as missing", () => {
    expect(isMissingCover("")).toBe(true);
    expect(isMissingCover("   ")).toBe(true);
    expect(isMissingCover(undefined)).toBe(true);
    expect(isMissingCover("https://www.gstatic.com/youtube/media/ytm/images/pbg/playlist-empty-state-@576.png")).toBe(true);
  });

  it("keeps a real cover", () => {
    expect(isMissingCover("https://lh3.googleusercontent.com/abc=w544-h544")).toBe(false);
    expect(isMissingCover("https://i.ytimg.com/vi/abc/hqdefault.jpg")).toBe(false);
  });
});

describe("firstSongCover", () => {
  it("takes the first song that has artwork", () => {
    expect(firstSongCover([{ thumbnailUrl: "" }, { thumbnailUrl: "b.jpg" }, { thumbnailUrl: "c.jpg" }])).toBe("b.jpg");
  });

  it("gives nothing for an empty playlist", () => {
    expect(firstSongCover([])).toBe("");
    expect(firstSongCover([{}])).toBe("");
  });
});

describe("remembered covers", () => {
  it("fills in only when the playlist has no cover of its own", () => {
    rememberCover("PL1", "first.jpg");
    expect(coverOrFirstSong("PL1", "")).toBe("first.jpg");
    expect(coverOrFirstSong("PL1", "own.jpg")).toBe("own.jpg");
    expect(coverOrFirstSong("PL2", "")).toBe("");
    expect(coverOrFirstSong(undefined, "")).toBe("");
  });

  it("does not keep an empty cover, and the newest one wins", () => {
    rememberCover("PL1", " ");
    expect(rememberedCover("PL1")).toBe("");
    rememberCover("PL1", "old.jpg");
    rememberCover("PL1", "new.jpg");
    expect(rememberedCover("PL1")).toBe("new.jpg");
  });

  it("drops the oldest once there are too many", () => {
    for (let i = 0; i <= 300; i += 1) rememberCover(`PL${i}`, `${i}.jpg`);
    expect(rememberedCover("PL0")).toBe("");
    expect(rememberedCover("PL1")).toBe("1.jpg");
    expect(rememberedCover("PL300")).toBe("300.jpg");
  });
});
