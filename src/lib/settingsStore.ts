import { invoke } from "@tauri-apps/api/core";
import { isTauriEnvironment } from "./search";

/**
 * Keeps the listener's choices in a file (settings.json in the app's data folder).
 *
 * The web view's own storage belongs to the address the app is served from, port included, so a
 * start on another port begins with an empty one. The file is copied into it before the app reads
 * anything, and every change is written back. A stamp in both says which of the two is newer.
 */

export interface SavedSettings {
  stamp: number;
  values: Record<string, string>;
}
type Store = Pick<Storage, "length" | "key" | "getItem" | "setItem" | "removeItem">;

const STAMP_KEY = "dot_settings_stamp";
/** Rebuilt by themselves, saved elsewhere, or only good for one sitting. */
const NOT_KEPT = new Set([STAMP_KEY, "dot_music_queue_session", "dot_radio_resolved", "dot_download_art_v1", "dot.listenTogether.room"]);
const MAX_LENGTH = 400_000;
const SAVE_AFTER_MS = 400;
const LOAD_TIMEOUT_MS = 3000;

export const isKept = (key: string): boolean => /^dot[._-]/.test(key) && !key.includes("_cache") && !NOT_KEPT.has(key);

function keysOf(store: Store): string[] {
  return Array.from({ length: store.length }, (_, i) => store.key(i)).filter((key): key is string => key !== null);
}

export function snapshot(store: Store): Record<string, string> {
  const values: Record<string, string> = {};
  for (const key of keysOf(store).filter(isKept).sort()) {
    const value = store.getItem(key);
    if (value !== null && value.length <= MAX_LENGTH) values[key] = value;
  }
  return values;
}

/** Copies the file's choices into the web view's storage, unless that one is as new. */
export function restore(store: Store, saved: SavedSettings): boolean {
  if (Number(store.getItem(STAMP_KEY) ?? 0) >= saved.stamp) return false;
  for (const key of Object.keys(snapshot(store))) if (!(key in saved.values)) store.removeItem(key);
  for (const [key, value] of Object.entries(saved.values)) if (isKept(key)) store.setItem(key, value);
  store.setItem(STAMP_KEY, String(saved.stamp));
  return true;
}

function keepSaving(lastSaved: string) {
  const { setItem, removeItem } = Storage.prototype;
  let last = lastSaved;
  let timer: number | undefined;
  let writing: Promise<unknown> = Promise.resolve();

  const save = () => {
    window.clearTimeout(timer);
    timer = undefined;
    const values = snapshot(localStorage);
    const text = JSON.stringify(values);
    if (text === last) return;
    last = text;
    const stamp = Math.max(Date.now(), Number(localStorage.getItem(STAMP_KEY) ?? 0) + 1);
    writing = writing
      .then(() => invoke("save_settings", { settings: { stamp, values } }))
      .then(() => setItem.call(localStorage, STAMP_KEY, String(stamp)))
      .catch((error: unknown) => {
        last = "";
        console.warn("Settings weren't saved to their file:", error);
      });
  };
  const changed = (key: string) => {
    if (isKept(key)) timer ??= window.setTimeout(save, SAVE_AFTER_MS);
  };

  Storage.prototype.setItem = function (key, value) {
    setItem.call(this, key, value);
    if (this === localStorage) changed(String(key));
  };
  Storage.prototype.removeItem = function (key) {
    removeItem.call(this, key);
    if (this === localStorage) changed(String(key));
  };
  // Changes made in the menu bar player and the immersive windows.
  window.addEventListener("storage", (event) => event.key && changed(event.key));
  window.addEventListener("pagehide", save);
  save();
}

/** Call before anything reads a setting. Never fails: without the file the app starts as it is. */
export async function openSettings(): Promise<void> {
  if (!isTauriEnvironment()) return;
  try {
    const saved = await Promise.race([
      invoke<SavedSettings | null>("load_settings"),
      new Promise<never>((_, fail) => window.setTimeout(() => fail(new Error("timed out")), LOAD_TIMEOUT_MS)),
    ]);
    if (saved) restore(localStorage, saved);
    keepSaving(saved ? JSON.stringify(saved.values) : "");
  } catch (error) {
    // The file may hold good choices, so it isn't written over this time.
    console.warn("Settings file not read:", error);
  }
}
