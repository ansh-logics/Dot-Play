import { describe, expect, it } from "vitest";
import { PLAYER_ART_MAX, PLAYER_ART_MIN, playerArtSize, sharpCoverUrl } from "./playerArtSize";

describe("playerArtSize", () => {
  it("sizes the cover to the window on a Retina screen", () => {
    // 1728pt MacBook window at 2x: 1728 * 0.55 * 2 = 1900.8, rounded up to 2000.
    expect(playerArtSize(1728, 2)).toBe(2000);
  });

  it("never goes below the card size or above the cap", () => {
    expect(playerArtSize(600, 1)).toBe(PLAYER_ART_MIN);
    expect(playerArtSize(3840, 2)).toBe(PLAYER_ART_MAX);
  });
});

describe("sharpCoverUrl", () => {
  it("resizes a Google cover with width and height", () => {
    expect(sharpCoverUrl("https://lh3.googleusercontent.com/abc=w800-h800-l90-rj", 2000)).toBe(
      "https://lh3.googleusercontent.com/abc=w2000-h2000-l90-rj",
    );
  });

  it("resizes a Google cover with a single size", () => {
    expect(sharpCoverUrl("https://yt3.ggpht.com/abc=s800-l90-rj", 1600)).toBe("https://yt3.ggpht.com/abc=s1600-l90-rj");
  });

  it("leaves video frames and empty urls alone", () => {
    const frame = "https://i.ytimg.com/vi/xyz/maxresdefault.jpg";
    expect(sharpCoverUrl(frame, 2000)).toBe(frame);
    expect(sharpCoverUrl("", 2000)).toBe("");
  });
});
