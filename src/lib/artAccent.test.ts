import { describe, expect, it } from "vitest";
import { artAccent, artAccentStyle } from "./artAccent";

const palette = (colors: string[]) => ({ colors: colors as [string, string, string, string], base: "hsl(0 0% 9%)", zoom: 1 });

describe("artAccent", () => {
  it("takes the most prominent colourful hue, at a lightness for each theme", () => {
    const a = artAccent(palette(["hsl(30 60% 40%)", "hsl(200 70% 40%)", "hsl(0 0% 30%)", "hsl(0 0% 20%)"]))!;
    expect(a.dark).toBe("hsl(30 60% 66%)");
    expect(a.light).toBe("hsl(30 60% 38%)");
  });

  it("skips grey colours for a colourful one further down", () => {
    const a = artAccent(palette(["hsl(0 5% 40%)", "hsl(210 50% 40%)", "hsl(0 0% 30%)", "hsl(0 0% 20%)"]))!;
    expect(a.dark).toBe("hsl(210 50% 66%)");
  });

  it("gives nothing for a grey cover or no palette", () => {
    expect(artAccent(palette(["hsl(0 0% 44%)", "hsl(0 0% 40%)", "hsl(0 0% 36%)", "hsl(0 0% 32%)"]))).toBeNull();
    expect(artAccent(null)).toBeNull();
    expect(artAccentStyle(null)).toEqual({});
  });

  it("keeps saturation in a readable band", () => {
    const a = artAccent(palette(["hsl(120 100% 40%)", "hsl(0 0% 1%)", "hsl(0 0% 1%)", "hsl(0 0% 1%)"]))!;
    expect(a.dark).toBe("hsl(120 85% 66%)");
  });
});
