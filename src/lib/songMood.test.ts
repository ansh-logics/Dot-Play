import { describe, expect, it } from "vitest";
import {
  heroFontFor,
  MOOD_ORDER,
  MOODS,
  accentFor,
  NEUTRAL_ACCENT,
  contrastRatio,
  getMoodOverride,
  isIndic,
  getMotionLevel,
  moodFromTags,
  moodFromWords,
  motionAmount,
  setMoodOverride,
  setMotionLevel,
} from "./songMood";
import type { KineticWord } from "./kineticWords";
import type { ArtworkPalette } from "./useArtworkPalette";
import { parseHsl } from "./artworkTheme";

function makeWords(count: number, duration: number): KineticWord[] {
  if (count === 0) return [];
  const span = duration / count;
  return Array.from({ length: count }, (_, i) => ({
    text: `word${i}`,
    start: i * span,
    end: (i + 1) * span,
    line: 0,
    first: i === 0,
    last: i === count - 1,
  }));
}

describe("moodFromTags", () => {
  it("picks moods according to ranked genre tags and keywords", () => {
    expect(moodFromTags(["hip hop", "pop"])).toBe("hiphop");
    expect(moodFromTags(["trap"])).toBe("hiphop");
    expect(moodFromTags(["therapy"])).toBeNull();
    expect(moodFromTags(["alternative rock"])).toBe("rock");
    expect(moodFromTags(["r&b"])).toBe("romantic");
    expect(moodFromTags(["bollywood"])).toBe("desi");
    expect(moodFromTags(["deep house"])).toBe("electronic");
    expect(moodFromTags(["indie folk"])).toBe("indie");
    expect(moodFromTags([])).toBeNull();
    expect(moodFromTags(["seen live", "female vocalists", "soul"])).toBe("romantic");
  });

  it("knows desi and sufi tags", () => {
    expect(moodFromTags(["qawwali"])).toBe("sufi");
    expect(moodFromTags(["ghazal"])).toBe("sufi");
    expect(moodFromTags(["punjabi hip hop"])).toBe("hiphop");
    expect(moodFromTags(["punjabi pop"])).toBe("desi");
    expect(moodFromTags(["filmi"])).toBe("desi");
    expect(moodFromTags(["dance pop"])).toBe("pop");
  });

  it("handles whole-word keywords properly", () => {
    expect(moodFromTags(["memo"])).toBeNull();
    expect(moodFromTags(["midwest emo"])).toBe("rock");
    expect(moodFromTags(["emo"])).toBe("rock");
    expect(moodFromTags(["rap"])).toBe("hiphop");
    expect(moodFromTags(["gangsta rap"])).toBe("hiphop");
    expect(moodFromTags(["edm"])).toBe("electronic");
  });

  it("maps Apple Music genres to moods", () => {
    expect(moodFromTags(["hip-hop/rap"])).toBe("hiphop");
    expect(moodFromTags(["r&b/soul"])).toBe("romantic");
    expect(moodFromTags(["bollywood"])).toBe("desi");
    expect(moodFromTags(["indian pop"])).toBe("desi");
    expect(moodFromTags(["devotional & spiritual"])).toBe("sufi");
    expect(moodFromTags(["alternative"])).toBe("indie");
    expect(moodFromTags(["alternative rock"])).toBe("rock");
    expect(moodFromTags(["singer/songwriter"])).toBe("indie");
    expect(moodFromTags(["dance"])).toBe("pop");
    expect(moodFromTags(["electronic"])).toBe("electronic");
    expect(moodFromTags(["tamil"])).toBe("desi");
  });
});

describe("moodFromWords", () => {
  it("calculates fallback mood from lyric speed", () => {
    expect(moodFromWords(makeWords(40, 10))).toBe("hiphop");
    expect(moodFromWords(makeWords(10, 10))).toBe("romantic");
    expect(moodFromWords(makeWords(20, 10))).toBe("pop");
    expect(moodFromWords([])).toBe("pop");
  });

  it("calls mostly Indic lyrics desi whatever the speed", () => {
    const words = makeWords(40, 10).map((w, i) => ({ ...w, text: i % 4 === 0 ? "love" : "दिल" }));
    expect(moodFromWords(words)).toBe("desi");
    const half = makeWords(40, 10).map((w, i) => ({ ...w, text: i % 2 === 0 ? "love" : "ਦਿਲ" }));
    expect(moodFromWords(half)).toBe("hiphop");
  });
});

describe("isIndic", () => {
  it("spots Indian scripts", () => {
    expect(isIndic("दिल")).toBe(true);
    expect(isIndic("ਦਿਲ")).toBe(true);
    expect(isIndic("இதயம்")).toBe(true);
    expect(isIndic("love")).toBe(false);
    expect(isIndic("")).toBe(false);
  });
});

const pal = (colors: string[], base: string): ArtworkPalette => ({
  colors: colors as [string, string, string, string],
  base,
  zoom: 1,
});

describe("accentFor", () => {
  it("always reads at 4.5:1 against the base", () => {
    for (const hue of [0, 30, 60, 120, 200, 240, 280, 330]) {
      for (const base of ["hsl(0 0% 9%)", `hsl(${hue} 40% 6%)`, `hsl(${hue} 60% 14%)`, `hsl(${(hue + 180) % 360} 30% 18%)`]) {
        for (const sat of [0.2, 0.5, 0.9]) {
          const p = pal(
            [`hsl(${hue} ${sat * 100}% 40%)`, `hsl(${(hue + 40) % 360} 50% 36%)`, `hsl(${hue} 30% 32%)`, "hsl(0 0% 44%)"],
            base,
          );
          for (const mood of MOOD_ORDER) {
            const accent = accentFor(p, mood);
            expect(contrastRatio(accent, base)).toBeGreaterThanOrEqual(4.5);
          }
        }
      }
    }
  });

  it("uses the mood accent for a grey cover, and a neutral white when the cover is unknown", () => {
    const grey = pal(["hsl(0 0% 44%)", "hsl(0 0% 40%)", "hsl(0 5% 36%)", "hsl(0 10% 32%)"], "hsl(0 0% 9%)");
    expect(accentFor(grey, "rock")).toBe(MOODS.rock.accent);
    // An unread cover is not a grey one: no mood colour that may clash with the artwork.
    expect(accentFor(null, "romantic")).toBe(NEUTRAL_ACCENT);
  });

  it("keeps a muted cover muted instead of pushing it to a bright, different-looking colour", () => {
    // A dusty brown cover: lifting it to 55% saturation turned it salmon pink.
    const brown = pal(["hsl(22 30% 30%)", "hsl(200 12% 20%)", "hsl(25 25% 26%)", "hsl(30 20% 22%)"], "hsl(20 20% 8%)");
    const [, s] = parseHsl(accentFor(brown, "romantic"))!;
    expect(s).toBeLessThanOrEqual(0.4);
    // A vivid cover still gets a vivid accent.
    const vivid = pal(["hsl(200 80% 40%)", "hsl(210 70% 36%)", "hsl(190 60% 32%)", "hsl(220 50% 30%)"], "hsl(205 40% 8%)");
    expect(parseHsl(accentFor(vivid, "pop"))![1]).toBeGreaterThanOrEqual(0.8);
  });

  it("every mood's fallback accent reads at 4.5:1 on the default base", () => {
    for (const mood of MOOD_ORDER) {
      expect(contrastRatio(MOODS[mood].accent, "hsl(0 0% 8%)")).toBeGreaterThanOrEqual(4.5);
    }
  });

  it("stays in the cover's own colour family instead of jumping to a contrasting hue", () => {
    // pinkish-red dominant, with a more vivid blue elsewhere on the cover
    const cover = pal(["hsl(345 45% 40%)", "hsl(220 85% 40%)", "hsl(340 40% 34%)", "hsl(0 30% 30%)"], "hsl(345 30% 8%)");
    const hsl = parseHsl(accentFor(cover, "pop"));
    expect(hsl![0]).toBe(345);
  });

  it("lifts a red cover into a bright accent, the same every time", () => {
    const red = pal(["hsl(0 70% 38%)", "hsl(5 60% 34%)", "hsl(350 50% 32%)", "hsl(10 40% 30%)"], "hsl(0 50% 8%)");
    const a = accentFor(red, "pop");
    const hsl = parseHsl(a);
    expect(hsl).not.toBeNull();
    expect(hsl![2]).toBeGreaterThanOrEqual(0.55);
    expect(accentFor(red, "pop")).toBe(a);
  });

  it("measures contrast like WCAG", () => {
    expect(contrastRatio("#ffffff", "#000000")).toBeCloseTo(21, 1);
    expect(contrastRatio("hsl(0 0% 100%)", "hsl(0 0% 0%)")).toBeCloseTo(21, 1);
    expect(contrastRatio("#777777", "#777777")).toBeCloseTo(1, 5);
  });
});

describe("motionAmount", () => {
  it("calm returns preset value; lively is bigger but never above 1", () => {
    for (const mood of MOOD_ORDER) {
      const calm = motionAmount(mood, "calm");
      expect(calm).toBe(MOODS[mood].motion);

      const lively = motionAmount(mood, "lively");
      expect(lively).toBeGreaterThan(MOODS[mood].motion);
      expect(lively).toBeLessThanOrEqual(1);
      expect(lively).toBe(Math.min(1, MOODS[mood].motion * 1.6));
    }
  });
});

describe("MOODS presets", () => {
  it("every MOODS entrance exists in the 11 kinetic motion entrances", () => {
    const ALL_ENTRANCES = [
      "cut",
      "slam",
      "punch",
      "rise",
      "snap",
      "soft",
      "drop",
      "zoom",
      "skew",
      "flip",
      "stretch",
    ];

    for (const mood of MOOD_ORDER) {
      const preset = MOODS[mood];
      expect(preset.entrances.length).toBeGreaterThan(0);
      for (const entrance of preset.entrances) {
        expect(ALL_ENTRANCES).toContain(entrance);
      }
    }
  });

  it("every mood has a style in ['edit', 'lens', 'typewriter', 'fade']", () => {
    const VALID_STYLES = ["edit", "lens", "typewriter", "fade"];
    for (const mood of MOOD_ORDER) {
      expect(VALID_STYLES).toContain(MOODS[mood].style);
    }
  });

  it("romantic songs fade, rap stays kinetic (Edit)", () => {
    expect(MOODS.romantic.style).toBe("fade");
    expect(MOODS.hiphop.style).toBe("edit");
  });

  it("maps moods to expected kinetic styles", () => {
    expect(MOODS.indie.style).toBe("typewriter");
    expect(MOODS.pop.style).toBe("lens");
  });
});

describe("mood override store", () => {
  it("stores and clears mood overrides per track", () => {
    expect(getMoodOverride(undefined)).toBeNull();
    expect(getMoodOverride("track_unknown")).toBeNull();

    setMoodOverride("track_a", "electronic");
    expect(getMoodOverride("track_a")).toBe("electronic");

    setMoodOverride("track_a", null);
    expect(getMoodOverride("track_a")).toBeNull();
  });
});

describe("motion level store", () => {
  it("stores and updates motion level", () => {
    setMotionLevel("lively");
    expect(getMotionLevel()).toBe("lively");

    setMotionLevel("calm");
    expect(getMotionLevel()).toBe("calm");
  });
});

describe("heroFontFor", () => {
  it("gives hip hop a display face, stable per title, with the mood font as fallback", () => {
    const a = heroFontFor(MOODS.hiphop, "Still D.R.E.");
    expect(a).toBeDefined();
    expect(heroFontFor(MOODS.hiphop, "Still D.R.E.")).toEqual(a);
    expect(a!.font.endsWith(MOODS.hiphop.font)).toBe(true);
  });

  it("uses every face in the pool across titles", () => {
    const seen = new Set(Array.from({ length: 60 }, (_, i) => heroFontFor(MOODS.hiphop, `song ${i}`)!.font));
    expect(seen.size).toBe(MOODS.hiphop.heroFonts!.length);
  });

  it("gives moods without display faces nothing", () => {
    expect(heroFontFor(MOODS.romantic, "x")).toBeUndefined();
  });
});
