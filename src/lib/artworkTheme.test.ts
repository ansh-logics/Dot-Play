import { describe, expect, it } from "vitest";
import { firstPalette, parseHsl, themeVars, THEME_VAR_NAMES } from "./artworkTheme";
import type { ArtworkPalette } from "./useArtworkPalette";

describe("parseHsl", () => {
  it("reads space-separated and comma-separated HSL strings, returning null for invalid strings", () => {
    expect(parseHsl("hsl(210 64% 38%)")).toEqual([210, 0.64, 0.38]);
    expect(parseHsl("hsl(210, 64%, 38%)")).toEqual([210, 0.64, 0.38]);
    expect(parseHsl("red")).toBeNull();
  });
});

describe("themeVars", () => {
  it("generates all 11 CSS variables for a colourful palette with correct lightness and accent hue", () => {
    const colourfulPalette: ArtworkPalette = {
      colors: [
        "hsl(180 50% 40%)",
        "hsl(320 80% 45%)",
        "hsl(60 40% 35%)",
        "hsl(240 30% 30%)",
      ],
      base: "hsl(0 0% 9%)",
      zoom: 1,
    };

    const vars = themeVars(colourfulPalette);
    expect(vars).not.toBeNull();
    if (!vars) return;

    for (const name of THEME_VAR_NAMES) {
      expect(vars).toHaveProperty(name);
    }
    expect(Object.keys(vars)).toHaveLength(11);

    const bgOled = parseHsl(vars["--bg-oled"]);
    expect(bgOled).not.toBeNull();
    expect(bgOled![2]).toBe(0.06);

    const accent = parseHsl(vars["--accent-red"]);
    expect(accent).not.toBeNull();
    expect(accent![2]).toBe(0.62);
    expect(accent![0]).toBe(320);
  });

  it("omits accent variables and preserves background saturation for a grey palette", () => {
    const greyPalette: ArtworkPalette = {
      colors: [
        "hsl(210 8% 40%)",
        "hsl(210 6% 35%)",
        "hsl(210 7% 30%)",
        "hsl(210 5% 25%)",
      ],
      base: "hsl(0 0% 9%)",
      zoom: 1,
    };

    const vars = themeVars(greyPalette);
    expect(vars).not.toBeNull();
    if (!vars) return;

    expect(vars).not.toHaveProperty("--accent-red");
    expect(vars).not.toHaveProperty("--accent-red-hover");
    expect(vars).not.toHaveProperty("--accent-red-glow");
    expect(vars).not.toHaveProperty("--accent-red-subtle");

    const bgOled = parseHsl(vars["--bg-oled"]);
    expect(bgOled).not.toBeNull();
    expect(bgOled![1]).toBe(0.08);
  });

  it("clamps background saturation to 62% for high saturation and 20% for low non-grey saturation", () => {
    const highSatPalette: ArtworkPalette = {
      colors: [
        "hsl(150 95% 40%)",
        "hsl(150 50% 40%)",
        "hsl(150 50% 40%)",
        "hsl(150 50% 40%)",
      ],
      base: "hsl(0 0% 9%)",
      zoom: 1,
    };
    const highVars = themeVars(highSatPalette);
    expect(highVars).not.toBeNull();
    const highOled = parseHsl(highVars!["--bg-oled"]);
    expect(highOled).not.toBeNull();
    expect(highOled![1]).toBe(0.62);

    const lowSatPalette: ArtworkPalette = {
      colors: [
        "hsl(150 15% 40%)",
        "hsl(150 15% 40%)",
        "hsl(150 15% 40%)",
        "hsl(150 15% 40%)",
      ],
      base: "hsl(0 0% 9%)",
      zoom: 1,
    };
    const lowVars = themeVars(lowSatPalette);
    expect(lowVars).not.toBeNull();
    const lowOled = parseHsl(lowVars!["--bg-oled"]);
    expect(lowOled).not.toBeNull();
    expect(lowOled![1]).toBe(0.2);
  });

  it("returns null for an unparseable palette where colors do not match", () => {
    const unparseablePalette: ArtworkPalette = {
      colors: ["nope", "nope", "nope", "nope"],
      base: "hsl(0 0% 9%)",
      zoom: 1,
    };
    expect(themeVars(unparseablePalette)).toBeNull();
  });
});

describe("firstPalette", () => {
  const good: ArtworkPalette = { colors: ["hsl(10 60% 40%)", "hsl(20 60% 38%)", "hsl(30 60% 36%)", "hsl(40 60% 34%)"], base: "hsl(10 30% 9%)", zoom: 1 };

  it("skips artwork that can't be read and returns the first that can", async () => {
    const tried: string[] = [];
    const load = async (url: string) => {
      tried.push(url);
      return url === "b" ? good : null;
    };
    expect(await firstPalette(["a", "b", "c"], load)).toBe(good);
    expect(tried).toEqual(["a", "b"]);
  });

  it("ignores empty and repeated addresses, and gives null when nothing works", async () => {
    const tried: string[] = [];
    const load = async (url: string) => {
      tried.push(url);
      return null;
    };
    expect(await firstPalette(["", "a", "a", undefined, "b"], load)).toBeNull();
    expect(tried).toEqual(["a", "b"]);
  });
});
