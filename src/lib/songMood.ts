import { useSyncExternalStore } from "react";
import type { KineticWord } from "./kineticWords";
import type { Entrance, Layout } from "./kineticMotion";
import { parseHsl } from "./artworkTheme";
import type { ArtworkPalette } from "./useArtworkPalette";

/** Visual moods available for kinetic lyrics display. */
export type Mood = "hiphop" | "romantic" | "rock" | "pop" | "electronic" | "indie" | "desi" | "sufi";

/** Kinetic lyric presentation styles. */
export type KineticStyle = "edit" | "lens" | "dust" | "typewriter" | "fade" | "cascade";

/** Display and cycle order for mood options in the UI. */
export const MOOD_ORDER: Mood[] = ["hiphop", "romantic", "rock", "pop", "electronic", "indie", "desi", "sufi"];

/** Visual presentation preset defining typography, case, motion, entrances and the look around them. */
export interface MoodPreset {
  label: string; // shown in the UI
  font: string; // CSS font-family list
  weight: number; // normal rows
  heavy: number; // hero and heavy rows
  italic: boolean;
  upper: boolean; // uppercase lyrics
  tracking: string; // CSS letter-spacing
  motion: number; // 0..1, how much the camera moves
  entrances: Entrance[]; // pool for ordinary words (heroes still "snap", slow words still "soft")
  backdrop: string; // CSS filter for the album backdrop
  grain: number; // front film-grain opacity
  texture: "none" | "halftone" | "glow";
  layouts?: Layout[]; // preferred card layouts; undefined = all
  accent: string; // fallback accent when the cover is grey
  style: KineticStyle; // style used when the listener leaves the style on Auto
  heroFonts?: HeroFont[]; // display faces for the hero word; one is picked per song
}

/** A display face for the hero word of a card. */
export interface HeroFont {
  font: string; // CSS font-family list (the mood's own font is appended as fallback)
  upper: boolean; // blackletter reads badly in capitals, graffiti reads fine
}

/** The hero-word face for a song: stable per seed (the title), undefined when the mood has none. */
export function heroFontFor(preset: MoodPreset, seed: string): HeroFont | undefined {
  const pool = preset.heroFonts;
  if (!pool || pool.length === 0) return undefined;
  let h = 0;
  for (let i = 0; i < seed.length; i++) h = (h * 31 + seed.charCodeAt(i)) >>> 0;
  const pick = pool[h % pool.length];
  return { font: `${pick.font}, ${preset.font}`, upper: pick.upper };
}

/** Configuration presets for each supported song mood. */
export const MOODS: Record<Mood, MoodPreset> = {
  hiphop: {
    label: "Hip hop",
    font: "'Anton', 'Teko', 'Anek Gurmukhi', sans-serif",
    weight: 400,
    heavy: 400,
    italic: false,
    upper: true,
    tracking: "0.01em",
    motion: 0.8,
    entrances: ["cut", "slam", "stretch", "zoom", "drop"],
    backdrop: "saturate(0.45) brightness(0.7)",
    grain: 0.08,
    texture: "none",
    layouts: ["hero", "side", "stack"],
    accent: "#ffcf3f",
    style: "edit",
    heroFonts: [
      { font: "'Pirata One'", upper: false }, // blackletter
      { font: "'UnifrakturCook'", upper: false }, // heavy blackletter
      { font: "'Sedgwick Ave Display'", upper: true }, // graffiti handstyle
      { font: "'Rubik Spray Paint'", upper: true }, // spray paint
    ],
  },
  romantic: {
    label: "Romantic",
    font: "'Cormorant Garamond', 'Playfair Display', 'Tiro Devanagari Hindi', 'Tiro Gurmukhi', serif",
    weight: 500,
    heavy: 600,
    italic: true,
    upper: false,
    tracking: "-0.01em",
    motion: 0.35,
    entrances: ["soft", "rise", "flip"],
    backdrop: "saturate(0.8) brightness(0.9) sepia(0.15)",
    grain: 0.07,
    texture: "glow",
    layouts: ["stack"],
    accent: "#ff8fa3",
    style: "fade",
  },
  rock: {
    label: "Rock",
    font: "'Archivo Black', 'Khand', 'Braah One', sans-serif",
    weight: 400,
    heavy: 400,
    italic: false,
    upper: true,
    tracking: "-0.02em",
    motion: 0.7,
    entrances: ["slam", "punch", "drop", "skew", "cut"],
    backdrop: "grayscale(0.85) contrast(1.15)",
    grain: 0.14,
    texture: "halftone",
    layouts: ["hero", "stair", "stack"],
    accent: "#ff4d5a",
    style: "edit",
  },
  pop: {
    label: "Pop",
    font: "'Outfit', 'Baloo 2', 'Baloo Paaji 2', sans-serif",
    weight: 600,
    heavy: 900,
    italic: false,
    upper: false,
    tracking: "-0.02em",
    motion: 0.6,
    entrances: ["punch", "rise", "zoom", "drop", "flip"],
    backdrop: "saturate(1.25)",
    grain: 0.03,
    texture: "none",
    accent: "#ff5ccd",
    style: "lens",
  },
  electronic: {
    label: "Electronic",
    font: "'Unbounded', 'Rajdhani', 'Anek Gurmukhi', sans-serif",
    weight: 500,
    heavy: 800,
    italic: false,
    upper: true,
    tracking: "0.04em",
    motion: 0.6,
    entrances: ["cut", "stretch", "skew", "zoom"],
    backdrop: "saturate(1.5) contrast(1.1)",
    grain: 0.05,
    texture: "glow",
    layouts: ["split", "stair", "stack"],
    accent: "#3cf2ff",
    style: "lens",
  },
  indie: {
    label: "Indie",
    font: "'Courier Prime', 'Kalam', 'Mukta Mahee', monospace",
    weight: 400,
    heavy: 700,
    italic: false,
    upper: false,
    tracking: "0em",
    motion: 0.3,
    entrances: ["soft", "rise", "cut"],
    backdrop: "saturate(0.6) sepia(0.2)",
    grain: 0.12,
    texture: "none",
    layouts: ["ladder", "stack"],
    accent: "#b5d99c",
    style: "typewriter",
  },
  desi: {
    label: "Desi",
    font: "'Rozha One', 'Baloo Paaji 2', 'Mukta', serif",
    weight: 400,
    heavy: 400,
    italic: false,
    upper: false,
    tracking: "0em",
    motion: 0.55,
    entrances: ["punch", "rise", "zoom", "drop", "slam"],
    backdrop: "saturate(1.1)",
    grain: 0.05,
    texture: "none",
    accent: "#ffb347",
    style: "lens",
  },
  sufi: {
    label: "Sufi",
    font: "'Tiro Devanagari Hindi', 'Tiro Gurmukhi', 'Gulzar', serif",
    weight: 400,
    heavy: 400,
    italic: false,
    upper: false,
    tracking: "0em",
    motion: 0.2,
    entrances: ["soft", "rise"],
    backdrop: "sepia(0.3) saturate(0.8) brightness(0.85)",
    grain: 0.07,
    texture: "glow",
    layouts: ["stack"],
    accent: "#ffd7a0",
    style: "edit",
  },
};

/** Genre keywords per mood, checked in this order for each tag. */
const KEYWORDS: Array<[Mood, string[]]> = [
  ["hiphop", ["hip hop", "hip-hop", "hiphop", "rap", "trap", "drill", "grime", "gangsta"]],
  ["sufi", ["sufi", "qawwali", "devotional", "bhajan", "ghazal", "kirtan", "gurbani"]],
  ["rock", ["rock", "metal", "punk", "grunge", "emo", "hardcore"]],
  ["electronic", ["electronic", "edm", "house", "techno", "trance", "dubstep", "drum and bass", "dnb", "synthwave", "electro", "future bass"]],
  ["romantic", ["romantic", "love", "ballad", "soul", "r&b", "rnb", "rhythm and blues", "slow jam", "jazz"]],
  ["indie", ["indie", "folk", "acoustic", "lo-fi", "lofi", "singer-songwriter", "singer/songwriter", "alternative", "chill", "ambient", "dream pop", "bedroom pop"]],
  ["desi", ["bollywood", "filmi", "hindi", "punjabi", "bhangra", "desi", "indian", "regional indian", "tamil", "telugu", "malayalam", "kannada", "marathi", "bengali", "gujarati"]],
  ["pop", ["pop", "dance", "k-pop", "latin", "reggaeton"]],
];

/** Specific keywords that require whole-word boundary matching rather than substring inclusion. */
const WHOLE_WORD_RES: Record<string, RegExp> = {
  rap: /\brap\b/i,
  emo: /\bemo\b/i,
  edm: /\bedm\b/i,
};

function matchesKeyword(tagLower: string, kw: string): boolean {
  const re = WHOLE_WORD_RES[kw];
  if (re) {
    return re.test(tagLower);
  }
  return tagLower.includes(kw);
}

/**
 * Determines a song mood from genre tags, checking tags and keyword groups in order.
 */
export function moodFromTags(tags: string[]): Mood | null {
  for (const tag of tags) {
    const lower = tag.toLowerCase();
    for (const [mood, keywords] of KEYWORDS) {
      for (const kw of keywords) {
        if (matchesKeyword(lower, kw)) {
          return mood;
        }
      }
    }
  }
  return null;
}

/**
 * Fallback mood derived from lyric delivery speed when no genre tags match.
 */
export function moodFromWords(words: KineticWord[]): Mood {
  if (words.length === 0) return "pop";
  let indic = 0;
  for (const w of words) if (isIndic(w.text)) indic++;
  if (indic * 2 > words.length) return "desi";
  const span = words[words.length - 1].end - words[0].start;
  if (span <= 0) return "pop";
  const rate = words.length / span;
  if (rate >= 2.8) return "hiphop";
  if (rate < 1.3) return "romantic";
  return "pop";
}

// Devanagari, Bengali, Gurmukhi, Gujarati, Oriya, Tamil, Telugu, Kannada, Malayalam.
const INDIC_RE =
  /[\p{Script=Devanagari}\p{Script=Bengali}\p{Script=Gurmukhi}\p{Script=Gujarati}\p{Script=Oriya}\p{Script=Tamil}\p{Script=Telugu}\p{Script=Kannada}\p{Script=Malayalam}]/u;

/** True when the text contains letters from a major Indian script. */
export function isIndic(text: string): boolean {
  return INDIC_RE.test(text);
}

const MOOD_OVERRIDE_KEY = "dot_kinetic_mood_v1";

const VALID_MOODS = new Set<string>(MOOD_ORDER);

function isMood(value: unknown): value is Mood {
  return typeof value === "string" && VALID_MOODS.has(value);
}

function loadMoodOverrides(): Record<string, Mood> {
  try {
    const raw = localStorage.getItem(MOOD_OVERRIDE_KEY);
    if (!raw) return {};
    const parsed = JSON.parse(raw);
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) return {};
    const result: Record<string, Mood> = {};
    for (const [k, v] of Object.entries(parsed)) {
      if (isMood(v)) {
        result[k] = v;
      }
    }
    return result;
  } catch {
    return {};
  }
}

let moodOverrides: Record<string, Mood> = loadMoodOverrides();
const overrideListeners = new Set<() => void>();

/**
 * Returns any persisted mood override for a track, or null if unset.
 */
export function getMoodOverride(trackKey: string | undefined): Mood | null {
  if (!trackKey) return null;
  return moodOverrides[trackKey] ?? null;
}

/**
 * Sets or removes (when null) the mood override for a track and persists it.
 */
export function setMoodOverride(trackKey: string, mood: Mood | null): void {
  if (!trackKey) return;
  const next = { ...moodOverrides };
  if (mood !== null && isMood(mood)) {
    next[trackKey] = mood;
  } else {
    delete next[trackKey];
  }
  moodOverrides = next;
  try {
    if (Object.keys(moodOverrides).length === 0) {
      localStorage.removeItem(MOOD_OVERRIDE_KEY);
    } else {
      localStorage.setItem(MOOD_OVERRIDE_KEY, JSON.stringify(moodOverrides));
    }
  } catch {
    // Storage unavailable: the choice lasts for this session.
  }
  overrideListeners.forEach((fn) => fn());
}

/**
 * React hook that subscribes to the mood override for a track key.
 */
export function useMoodOverride(trackKey: string | undefined): Mood | null {
  return useSyncExternalStore(
    (fn) => {
      overrideListeners.add(fn);
      return () => overrideListeners.delete(fn);
    },
    () => (trackKey ? (moodOverrides[trackKey] ?? null) : null),
  );
}

/** User preference for camera motion intensity. */
export type MotionLevel = "calm" | "lively";

const MOTION_LEVEL_KEY = "dot_kinetic_motion_v1";

function loadMotionLevel(): MotionLevel {
  try {
    const raw = localStorage.getItem(MOTION_LEVEL_KEY);
    return raw === "lively" ? "lively" : "calm";
  } catch {
    return "calm";
  }
}

let currentMotionLevel: MotionLevel = loadMotionLevel();
const motionListeners = new Set<() => void>();

/**
 * Returns the current global motion intensity preference.
 */
export function getMotionLevel(): MotionLevel {
  return currentMotionLevel;
}

/**
 * Sets the global motion intensity preference and persists it.
 */
export function setMotionLevel(level: MotionLevel): void {
  currentMotionLevel = level === "lively" ? "lively" : "calm";
  try {
    localStorage.setItem(MOTION_LEVEL_KEY, currentMotionLevel);
  } catch {
    // Storage unavailable: setting lasts for this session.
  }
  motionListeners.forEach((fn) => fn());
}

/**
 * React hook that subscribes to the global motion intensity preference.
 */
export function useMotionLevel(): MotionLevel {
  return useSyncExternalStore(
    (fn) => {
      motionListeners.add(fn);
      return () => motionListeners.delete(fn);
    },
    () => currentMotionLevel,
  );
}

/**
 * Calculates the motion multiplier for a mood given the active motion intensity level.
 */
export function motionAmount(mood: Mood, level: MotionLevel): number {
  const base = MOODS[mood].motion;
  return level === "lively" ? Math.min(1, base * 1.6) : base;
}

// --- Accent colour ---

type Rgb = [number, number, number];

function hslToRgb(h: number, s: number, l: number): Rgb {
  const k = (n: number) => (n + h / 30) % 12;
  const a = s * Math.min(l, 1 - l);
  const f = (n: number) => l - a * Math.max(-1, Math.min(k(n) - 3, Math.min(9 - k(n), 1)));
  return [f(0), f(8), f(4)];
}

function toRgb(color: string): Rgb | null {
  const hex = /^#([0-9a-f]{6})$/i.exec(color.trim());
  if (hex) {
    const v = parseInt(hex[1], 16);
    return [((v >> 16) & 255) / 255, ((v >> 8) & 255) / 255, (v & 255) / 255];
  }
  const hsl = parseHsl(color);
  return hsl ? hslToRgb(hsl[0], hsl[1], hsl[2]) : null;
}

function luminance([r, g, b]: Rgb): number {
  const lin = (c: number) => (c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4));
  return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b);
}

/** WCAG contrast ratio between two colours (hsl() or #rrggbb); 1 if either fails to parse. */
export function contrastRatio(a: string, b: string): number {
  const ra = toRgb(a);
  const rb = toRgb(b);
  if (!ra || !rb) return 1;
  const la = luminance(ra);
  const lb = luminance(rb);
  return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
}

/**
 * A readable accent drawn from the cover, in its own colour family: the most prominent coloured
 * swatch, lifted until it reads at 4.5:1 on the base.
 * Grey covers fall back to the mood's own accent.
 */
/** The accent while the cover's colours are unknown. */
export const NEUTRAL_ACCENT = "hsl(0 0% 92%)";

export function accentFor(palette: ArtworkPalette | null, mood: Mood): string {
  const fallback = MOODS[mood].accent;
  // An unread cover is not a grey one: a neutral never clashes with the artwork behind it.
  if (!palette) return NEUTRAL_ACCENT;
  const parsed: [number, number, number][] = [];
  for (const c of palette.colors) {
    const hsl = parseHsl(c);
    if (hsl) parsed.push(hsl);
  }
  if (parsed.length === 0 || parsed.every(([, s]) => s < 0.15)) return fallback;

  const [bh, bs, bl] = parseHsl(palette.base) ?? [0, 0, 0.08];
  const bg = `hsl(${bh} ${bs * 100}% ${bl * 100}%)`;
  // Monochrome: the most prominent coloured swatch (the palette is ordered by prominence),
  // lifted until it reads, so the accent stays in the cover's own colour family.
  const best = parsed.find(([, s]) => s >= 0.15) ?? parsed[0];

  const h = Math.round(best[0]) % 360;
  // Lift the cover's own saturation a little; forcing it up made muted browns read as pink.
  const s = Math.round(Math.min(0.85, best[1] * 1.2) * 100);
  // integer percent steps, so the string we test is exactly the one we return
  for (let l = 55; l <= 85; l += 2) {
    const out = `hsl(${h} ${s}% ${l}%)`;
    if (contrastRatio(out, bg) >= 4.5) return out;
  }
  return `hsl(${h} ${s}% 85%)`;
}
