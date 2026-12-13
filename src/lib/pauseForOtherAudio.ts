import { invoke } from "@tauri-apps/api/core";
import { useSyncExternalStore } from "react";
import { isTauriEnvironment } from "./search";

/**
 * Settings → Playback → "Pause when another app plays". On by default. The watching happens in
 * the backend (src-tauri/src/other_playback.rs), which pauses through the same path as a media
 * key; this only stores the choice and tells the backend.
 */

const KEY = "dot_pause_for_other_audio_v1";

function load(): boolean {
  try {
    return typeof localStorage === "undefined" || localStorage.getItem(KEY) !== "0";
  } catch {
    return true;
  }
}

let enabled = load();
const listeners = new Set<() => void>();

function tellBackend(): void {
  if (isTauriEnvironment()) void invoke("set_pause_for_other_audio", { enabled }).catch(() => {});
}

/** Tells the backend the saved choice; call once at start-up. */
export function syncPauseForOtherAudio(): void {
  tellBackend();
}

export function getPauseForOtherAudio(): boolean {
  return enabled;
}

export function setPauseForOtherAudio(on: boolean): void {
  enabled = on;
  try {
    if (typeof localStorage !== "undefined") localStorage.setItem(KEY, on ? "1" : "0");
  } catch {
    // Storage unavailable: the choice lasts for this session.
  }
  tellBackend();
  listeners.forEach((fn) => fn());
}

export function usePauseForOtherAudio(): boolean {
  return useSyncExternalStore(
    (fn) => {
      listeners.add(fn);
      return () => listeners.delete(fn);
    },
    getPauseForOtherAudio,
    getPauseForOtherAudio,
  );
}
