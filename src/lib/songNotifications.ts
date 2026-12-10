import { useSyncExternalStore } from "react";
import { invoke } from "@tauri-apps/api/core";
import { cleanDisplayTitle } from "./displayText";
import { isTauriEnvironment, type SearchResult } from "./search";

/**
 * A system notification when a new song starts while the app is not in front.
 * Off until the listener turns it on in Settings.
 */

const STORAGE_KEY = "dot_song_notifications";
const listeners = new Set<() => void>();

function readEnabled(): boolean {
  try {
    return localStorage.getItem(STORAGE_KEY) === "1";
  } catch {
    return false;
  }
}

let enabled = readEnabled();

export function setSongNotificationsEnabled(on: boolean): void {
  enabled = on;
  try {
    if (on) localStorage.setItem(STORAGE_KEY, "1");
    else localStorage.removeItem(STORAGE_KEY);
  } catch {
    // Storage unavailable: the choice lasts for this session.
  }
  listeners.forEach((fn) => fn());
}

export function useSongNotificationsEnabled(): boolean {
  return useSyncExternalStore(
    (fn) => {
      listeners.add(fn);
      return () => listeners.delete(fn);
    },
    () => enabled,
  );
}

/** Whether a song that just started should be announced: only when on, and only when the app isn't in front. */
export function shouldAnnounce(on: boolean, windowInFront: boolean, track: Pick<SearchResult, "videoId" | "title"> | null): boolean {
  return on && !windowInFront && Boolean(track?.videoId) && Boolean(track?.title.trim());
}

/** Announces `track` if notifications are on and the app is in the background. */
export function announceSong(track: SearchResult | null): void {
  if (!isTauriEnvironment() || !track) return;
  if (!shouldAnnounce(enabled, document.hasFocus(), track)) return;
  void invoke("notify_song", { title: cleanDisplayTitle(track.title), artist: track.artist }).catch(() => {});
}
