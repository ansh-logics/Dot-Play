import { invoke } from "@tauri-apps/api/core";
import { useSyncExternalStore } from "react";
import { isTauriEnvironment } from "./search";

/**
 * Settings → Appearance → Wallpaper (macOS). The song poster on the lock screen is on by
 * default; on the desktop it's off. The backend (src-tauri/src/wallpaper) decides when a
 * poster shows; this only stores the choice and tells the backend.
 */

export interface WallpaperSettings {
  lockScreen: boolean;
  desktop: boolean;
}

const LOCK_KEY = "dot_wallpaper_lock_v1";
const DESKTOP_KEY = "dot_wallpaper_desktop_v1";

function read(key: string, fallback: boolean): boolean {
  try {
    if (typeof localStorage === "undefined") return fallback;
    const saved = localStorage.getItem(key);
    return saved === null ? fallback : saved === "1";
  } catch {
    return fallback;
  }
}

function save(key: string, on: boolean): void {
  try {
    if (typeof localStorage !== "undefined") localStorage.setItem(key, on ? "1" : "0");
  } catch {
    // Storage unavailable: the choice lasts for this session.
  }
}

let current: WallpaperSettings = { lockScreen: read(LOCK_KEY, true), desktop: read(DESKTOP_KEY, false) };
const listeners = new Set<() => void>();

function tellBackend(): void {
  if (isTauriEnvironment()) void invoke("set_wallpaper_settings", { ...current }).catch(() => {});
}

function update(next: WallpaperSettings): void {
  current = next;
  tellBackend();
  listeners.forEach((fn) => fn());
}

/** Tells the backend the saved choice; call once at start-up. */
export function syncWallpaperSettings(): void {
  tellBackend();
}

export function getWallpaperSettings(): WallpaperSettings {
  return current;
}

export function subscribeWallpaperSettings(fn: () => void): () => void {
  listeners.add(fn);
  return () => listeners.delete(fn);
}

export function setWallpaperLockScreen(on: boolean): void {
  save(LOCK_KEY, on);
  update({ ...current, lockScreen: on });
}

export function setWallpaperDesktop(on: boolean): void {
  save(DESKTOP_KEY, on);
  update({ ...current, desktop: on });
}

export function useWallpaperSettings(): WallpaperSettings {
  return useSyncExternalStore(subscribeWallpaperSettings, getWallpaperSettings, getWallpaperSettings);
}
