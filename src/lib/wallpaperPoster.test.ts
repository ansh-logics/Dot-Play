import { describe, expect, it } from "vitest";
import { boxBlur, coverCrop, glowMask, posterArtworkUrl, posterBase, posterCacheKey, posterLayout, posterStyle } from "./wallpaperPoster";

describe("wallpaper poster", () => {
  it("draws Vinyl and Cassette as the Apple poster until they have their own", () => {
    expect(posterStyle("apple")).toBe("apple");
    expect(posterStyle("nothing")).toBe("nothing");
    expect(posterStyle("vinyl")).toBe("apple");
    expect(posterStyle("cassette")).toBe("apple");
  });

  it("puts the song name below the cover, the artist just under it, both centred", () => {
    for (const [width, height] of [
      [1440, 900],
      [5120, 2880],
      [2560, 1600],
    ]) {
      const { title, artist } = posterLayout(width, height);
      expect(Math.abs(title.y + title.h / 2 - 0.705 * height)).toBeLessThan(0.01 * height);
      expect(artist.y).toBeGreaterThanOrEqual(title.y + title.h);
      expect(artist.y + artist.h).toBeLessThan(0.8 * height);
      for (const rect of [title, artist]) {
        expect(Math.abs(rect.x + rect.w / 2 - width / 2)).toBeLessThan(1);
      }
    }
  });

  it("puts a square cover in the middle, below the lock screen clock and above the song name", () => {
    for (const [width, height] of [
      [1440, 900],
      [5120, 2880],
      [1080, 1920],
    ]) {
      const { art, title } = posterLayout(width, height);
      expect(art.w).toBe(art.h);
      expect(art.w).toBeLessThanOrEqual(0.5 * width);
      expect(Math.abs(art.x + art.w / 2 - width / 2)).toBeLessThan(1);
      expect(art.y + art.h).toBeLessThan(title.y);
      expect(art.y).toBeGreaterThanOrEqual(0.25 * height);
    }
  });

  it("blurs a bright dot into a soft spot that keeps its total light", () => {
    const size = 9;
    const data = new Uint8ClampedArray(size * size * 4);
    const centre = (4 * size + 4) * 4;
    data.set([255, 255, 255, 255], centre);
    boxBlur(data, size, size, 1);
    expect(data[centre + 3]).toBeGreaterThan(0);
    expect(data[centre + 3]).toBeLessThan(255);
    expect(data[(3 * size + 3) * 4 + 3]).toBeGreaterThan(0);
    expect(data[0 + 3]).toBe(0);
  });

  it("keeps the whole glow in the middle and fades it out smoothly to nothing at the edge", () => {
    expect(glowMask(0, 0)).toBe(1);
    expect(glowMask(1, 0)).toBe(0);
    expect(glowMask(0, -1)).toBe(0);
    expect(glowMask(1, 1)).toBe(0);
    let last = 1;
    for (let x = 0; x <= 1; x += 0.05) {
      const value = glowMask(x, 0);
      expect(value).toBeLessThanOrEqual(last);
      last = value;
    }
    // Rounded square, not a circle: the diagonal at the same distance keeps more light.
    expect(glowMask(0.45, 0.45)).toBeGreaterThan(glowMask(0.64, 0));
  });

  it("crops a square cover to fill a wide screen from its middle", () => {
    expect(coverCrop(1200, 1200, 2880, 1800, 1)).toEqual({ x: 0, y: 225, w: 1200, h: 750 });
  });

  it("crops past letterbox bars when the cover has them", () => {
    expect(coverCrop(480, 360, 1440, 900, 1.25)).toEqual({ x: 48, y: 60, w: 384, h: 240 });
  });

  it("asks Google's image server for the largest cover and leaves other addresses alone", () => {
    expect(posterArtworkUrl("https://lh3.googleusercontent.com/abc=w120-h120-l90-rj")).toBe(
      "https://lh3.googleusercontent.com/abc=w2400-h2400-l90-rj",
    );
    expect(posterArtworkUrl("https://yt3.ggpht.com/xyz=s88-c-k")).toBe("https://yt3.ggpht.com/xyz=w2400-h2400-l90-rj");
    expect(posterArtworkUrl("https://example.com/cover.jpg")).toBe("https://example.com/cover.jpg");
  });

  it("asks YouTube for the wide, bar-free thumbnail of a video", () => {
    expect(posterArtworkUrl("https://i.ytimg.com/vi/abc_123/hqdefault.jpg")).toBe("https://i.ytimg.com/vi/abc_123/maxresdefault.jpg");
    expect(posterArtworkUrl("https://i.ytimg.com/vi/abc/sddefault.jpg?sqp=x")).toBe("https://i.ytimg.com/vi/abc/maxresdefault.jpg");
    expect(posterArtworkUrl("https://i.ytimg.com/vi/abc/maxresdefault.jpg")).toBe("https://i.ytimg.com/vi/abc/maxresdefault.jpg");
  });

  it("lightens the album's base colour for the poster background", () => {
    expect(posterBase("hsl(210 45% 9%)")).toBe("hsl(210 45% 14%)");
    expect(posterBase("hsl(0 0% 9%)")).toBe("hsl(0 0% 14%)");
    expect(posterBase("#050505")).toBe("#050505");
  });

  it("gives each song, style, colour mode and screen size its own cache key", async () => {
    const base = { videoId: "abc", skin: "apple" as const, theme: "artwork" as const, width: 2880, height: 1800 };
    const key = await posterCacheKey(base);
    expect(key).toMatch(/^[0-9a-f]{32}$/);
    expect(await posterCacheKey({ ...base })).toBe(key);
    const variants = await Promise.all([
      posterCacheKey({ ...base, videoId: "abd" }),
      posterCacheKey({ ...base, skin: "nothing" }),
      posterCacheKey({ ...base, theme: "fixed" }),
      posterCacheKey({ ...base, width: 1920, height: 1080 }),
    ]);
    expect(new Set([key, ...variants]).size).toBe(5);
  });
});
