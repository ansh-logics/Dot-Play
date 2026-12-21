/**
 * The app's light / dark look (the Signature theme). The page sheet follows it; the frame,
 * the sidebar, Now Playing and menus stay dark in both.
 *
 * "system" follows the computer's setting and changes with it. The choice is stored, and the
 * result is written to <html data-theme="light|dark"> for the CSS (styles/signature.css).
 * The app's look (Signature, the default, or Glass) goes to <html data-app-skin>; light and dark
 * only change anything in Signature.
 */

import { useSyncExternalStore } from "react";

export type ThemeChoice = "system" | "light" | "dark";
export type AppTheme = "light" | "dark";
/** The whole app's look: Signature (the default from 2.0) or Glass (the look before it). */
export type AppSkin = "signature" | "glass";
/** Signature's colour family, as on Android: Classic (chalk / black), Coffee, Grey. */
export type ThemeFamily = "classic" | "coffee" | "grey";

const STORAGE_KEY = "dot_app_theme";
const SKIN_KEY = "dot_app_skin";
const FAMILY_KEY = "dot_app_family";
const listeners = new Set<() => void>();
const media = typeof window !== "undefined" ? window.matchMedia?.("(prefers-color-scheme: light)") : undefined;

export function loadThemeChoice(): ThemeChoice {
  try {
    const value = localStorage.getItem(STORAGE_KEY);
    return value === "light" || value === "dark" ? value : "system";
  } catch {
    return "system";
  }
}

export function loadAppSkin(): AppSkin {
  try {
    return localStorage.getItem(SKIN_KEY) === "glass" ? "glass" : "signature";
  } catch {
    return "signature";
  }
}

export function loadFamily(): ThemeFamily {
  try {
    const value = localStorage.getItem(FAMILY_KEY);
    return value === "coffee" || value === "grey" ? value : "classic";
  } catch {
    return "classic";
  }
}

export function saveFamily(family: ThemeFamily): void {
  try {
    localStorage.setItem(FAMILY_KEY, family);
  } catch {
    // storage unavailable: the choice lasts until the app closes
  }
  apply();
}

/** The theme the app shows for a choice, right now. */
export function resolveTheme(choice: ThemeChoice, systemPrefersLight: boolean): AppTheme {
  if (choice === "system") return systemPrefersLight ? "light" : "dark";
  return choice;
}

function apply(): void {
  if (typeof document === "undefined") return;
  document.documentElement.dataset.appSkin = loadAppSkin();
  document.documentElement.dataset.family = loadFamily();
  document.documentElement.dataset.theme = resolveTheme(loadThemeChoice(), media?.matches ?? false);
  listeners.forEach((fn) => fn());
}

export function saveAppSkin(skin: AppSkin): void {
  try {
    localStorage.setItem(SKIN_KEY, skin);
  } catch {
    // storage unavailable: the choice lasts until the app closes
  }
  apply();
}

export function saveThemeChoice(choice: ThemeChoice): void {
  try {
    localStorage.setItem(STORAGE_KEY, choice);
  } catch {
    // storage unavailable: the choice lasts until the app closes
  }
  apply();
}

/** Notifies when the shown theme changes (a new choice, or the system switching). */
export function subscribeTheme(listener: () => void): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

/** The app's look (Signature or Glass), kept up to date. */
export function useAppSkin(): AppSkin {
  return useSyncExternalStore(subscribeTheme, loadAppSkin, () => "signature");
}

/** Signature's colour family, kept up to date for Settings. */
export function useFamily(): ThemeFamily {
  return useSyncExternalStore(subscribeTheme, loadFamily, () => "classic");
}

/** The stored choice (system, light or dark), kept up to date for Settings. */
export function useThemeChoice(): ThemeChoice {
  return useSyncExternalStore(subscribeTheme, loadThemeChoice, () => "system");
}

apply();
media?.addEventListener?.("change", apply);
