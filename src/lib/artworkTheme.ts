import { useSyncExternalStore } from "react";
import type { ArtworkPalette } from "./useArtworkPalette";

// --- Settings store ---

/** Supported theme modes: dynamic palette from album artwork or fixed default styling. */
export type ThemeMode = "artwork" | "fixed";

const THEME_MODE_KEY = "dot_theme_mode_v1";
const MESH_BACKDROP_KEY = "dot_theme_mesh_v1";

function normalizeThemeMode(value: unknown): ThemeMode {
  return value === "fixed" ? "fixed" : "artwork";
}

function loadThemeMode(): ThemeMode {
  try {
    if (typeof localStorage === "undefined") return "artwork";
    return normalizeThemeMode(localStorage.getItem(THEME_MODE_KEY));
  } catch {
    return "artwork";
  }
}

function loadMeshBackdrop(): boolean {
  try {
    if (typeof localStorage === "undefined") return true;
    return localStorage.getItem(MESH_BACKDROP_KEY) !== "0";
  } catch {
    return true;
  }
}

let currentThemeMode = loadThemeMode();
const themeModeListeners = new Set<() => void>();

/** Returns the current theme mode setting. */
export function getThemeMode(): ThemeMode {
  return currentThemeMode;
}

/** Updates the theme mode setting, saves to localStorage, and notifies subscribers. */
export function setThemeMode(mode: ThemeMode): void {
  currentThemeMode = normalizeThemeMode(mode);
  try {
    if (typeof localStorage !== "undefined") {
      localStorage.setItem(THEME_MODE_KEY, currentThemeMode);
    }
  } catch {
    // Storage unavailable: choice lasts for this session.
  }
  themeModeListeners.forEach((fn) => fn());
}

/** React hook subscribing to theme mode changes. */
export function useThemeMode(): ThemeMode {
  return useSyncExternalStore(
    (fn) => {
      themeModeListeners.add(fn);
      return () => themeModeListeners.delete(fn);
    },
    () => currentThemeMode,
  );
}

let currentMeshBackdrop = loadMeshBackdrop();
const meshBackdropListeners = new Set<() => void>();

/** Returns whether the animated mesh backdrop is enabled. */
export function getMeshBackdrop(): boolean {
  return currentMeshBackdrop;
}

/** Updates the mesh backdrop switch, saves to localStorage, and notifies subscribers. */
export function setMeshBackdrop(on: boolean): void {
  currentMeshBackdrop = Boolean(on);
  try {
    if (typeof localStorage !== "undefined") {
      localStorage.setItem(MESH_BACKDROP_KEY, currentMeshBackdrop ? "1" : "0");
    }
  } catch {
    // Storage unavailable: choice lasts for this session.
  }
  meshBackdropListeners.forEach((fn) => fn());
}

/** React hook subscribing to mesh backdrop setting changes. */
export function useMeshBackdrop(): boolean {
  return useSyncExternalStore(
    (fn) => {
      meshBackdropListeners.add(fn);
      return () => meshBackdropListeners.delete(fn);
    },
    () => currentMeshBackdrop,
  );
}

// --- Colour maths (pure) ---

const HSL_REGEX = /^hsl\(\s*(\d+(?:\.\d+)?)(?:deg)?(?:\s*,\s*|\s+)(\d+(?:\.\d+)?)%(?:\s*,\s*|\s+)(\d+(?:\.\d+)?)%\s*\)$/i;

/** Parses an HSL color string into [h (0..360), s (0..1), l (0..1)], or null if invalid. */
export function parseHsl(value: string): [number, number, number] | null {
  if (typeof value !== "string") return null;
  const match = value.trim().match(HSL_REGEX);
  if (!match) return null;
  const h = Number(match[1]);
  const s = Number(match[2]) / 100;
  const l = Number(match[3]) / 100;
  if (!Number.isFinite(h) || !Number.isFinite(s) || !Number.isFinite(l)) return null;
  if (h < 0 || h > 360 || s < 0 || s > 1 || l < 0 || l > 1) return null;
  return [h, s, l];
}

const clamp = (v: number, lo: number, hi: number) => Math.min(hi, Math.max(lo, v));
const css = (h: number, s: number, l: number, a = 1) =>
  a === 1
    ? `hsl(${Math.round(h)} ${Math.round(s * 100)}% ${Math.round(l * 100)}%)`
    : `hsl(${Math.round(h)} ${Math.round(s * 100)}% ${Math.round(l * 100)}% / ${a})`;

const clampThemeS = (s: number) => (s < 0.12 ? s : clamp(s, 0.35, 0.8));

/** All CSS variable names that can be set by the artwork theme. */
export const THEME_VAR_NAMES = [
  "--bg-oled",
  "--bg-sidebar",
  "--bg-surface",
  "--bg-elevated",
  "--accent-red",
  "--accent-red-hover",
  "--accent-red-glow",
  "--accent-red-subtle",
  "--theme-a",
  "--theme-b",
  "--theme-c",
] as const;

/** The CSS variables the artwork theme sets on :root, or null when the palette can't be read. */
export function themeVars(palette: ArtworkPalette): Record<string, string> | null {
  if (!palette || !palette.colors || !Array.isArray(palette.colors)) {
    return null;
  }

  const parsed: [number, number, number][] = [];
  for (const color of palette.colors) {
    const hsl = parseHsl(color);
    if (hsl) {
      parsed.push(hsl);
    }
  }

  if (parsed.length === 0) {
    return null;
  }

  const [h0, s0] = parsed[0];
  const bgS = s0 < 0.12 ? s0 : clamp(s0, 0.2, 0.62);

  const vars: Record<string, string> = {
    "--bg-oled": css(h0, bgS, 0.06),
    "--bg-sidebar": css(h0, bgS, 0.045),
    "--bg-surface": css(h0, bgS, 0.08),
    "--bg-elevated": css(h0, bgS * 0.8, 0.13),
  };

  let maxAccent = parsed[0];
  for (let i = 1; i < parsed.length; i++) {
    if (parsed[i][1] > maxAccent[1]) {
      maxAccent = parsed[i];
    }
  }

  const [hAccent, sAccent] = maxAccent;
  if (sAccent >= 0.25) {
    const aS = clamp(sAccent, 0.55, 0.85);
    vars["--accent-red"] = css(hAccent, aS, 0.62);
    vars["--accent-red-hover"] = css(hAccent, aS, 0.68);
    vars["--accent-red-glow"] = css(hAccent, aS, 0.62, 0.45);
    vars["--accent-red-subtle"] = css(hAccent, aS, 0.62, 0.16);
  }

  const [hA, sA_raw] = parsed[0];
  const sA = clampThemeS(sA_raw);

  const [hB, sB_raw] = parsed[1] ?? parsed[0];
  const sB = clampThemeS(sB_raw);

  const [hC, sC_raw] = parsed[2] ?? parsed[1] ?? parsed[0];
  const sC = clampThemeS(sC_raw);

  vars["--theme-a"] = css(hA, sA, 0.42);
  vars["--theme-b"] = css(hB, sB, 0.36);
  vars["--theme-c"] = css(hC, sC, 0.30);

  return vars;
}

/**
 * The palette of the first artwork address that can be read, trying them in order and
 * skipping empty and repeated ones; null when none can (blocked, missing or broken images).
 */
export async function firstPalette(
  urls: Array<string | undefined | null>,
  load: (url: string) => Promise<ArtworkPalette | null>,
): Promise<ArtworkPalette | null> {
  const seen = new Set<string>();
  for (const url of urls) {
    if (!url || seen.has(url)) continue;
    seen.add(url);
    const palette = await load(url);
    if (palette) return palette;
  }
  return null;
}
