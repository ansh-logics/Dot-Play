import { useSyncExternalStore } from "react";
import { invoke } from "@tauri-apps/api/core";
import { isTauriEnvironment } from "./search";

/**
 * Desktop habits the listener turns on in Settings: opening the app at login, and playback
 * keys that work while another app is in front. Both are off until asked for.
 */

const SHORTCUTS_KEY = "dot_global_shortcuts";
const listeners = new Set<() => void>();

function readShortcutsEnabled(): boolean {
  try {
    return localStorage.getItem(SHORTCUTS_KEY) === "1";
  } catch {
    return false;
  }
}

let shortcutsEnabled = readShortcutsEnabled();

function rememberShortcuts(on: boolean): void {
  shortcutsEnabled = on;
  try {
    if (on) localStorage.setItem(SHORTCUTS_KEY, "1");
    else localStorage.removeItem(SHORTCUTS_KEY);
  } catch {
    // Storage unavailable: the choice lasts for this session.
  }
  listeners.forEach((fn) => fn());
}

export function useGlobalShortcutsEnabled(): boolean {
  return useSyncExternalStore(
    (fn) => {
      listeners.add(fn);
      return () => listeners.delete(fn);
    },
    () => shortcutsEnabled,
  );
}

/**
 * Turns the system-wide keys on or off. Resolves to null when it worked, or to the reason
 * it didn't (another app holds one of the keys); the keys are then left off.
 */
export async function setGlobalShortcutsEnabled(on: boolean): Promise<string | null> {
  if (!isTauriEnvironment()) return null;
  try {
    await invoke("set_global_shortcuts", { enabled: on });
    rememberShortcuts(on);
    return null;
  } catch (e) {
    rememberShortcuts(false);
    return typeof e === "string" ? e : "Couldn't turn the shortcuts on.";
  }
}

/** At launch: takes the keys again if the listener had them on. */
export function applyGlobalShortcuts(): void {
  if (shortcutsEnabled) void setGlobalShortcutsEnabled(true);
}

/** The three keys, written the way the listener's keyboard shows them. */
export function globalShortcutsHint(isMac: boolean): string {
  const keys = isMac ? "⌃⌥" : "Ctrl+Alt+";
  return `${keys}Space plays or pauses, ${keys}N is next, ${keys}P is previous. They work while another app is in front.`;
}

export async function getLaunchAtLogin(): Promise<boolean> {
  if (!isTauriEnvironment()) return false;
  try {
    return await invoke<boolean>("get_launch_at_login");
  } catch {
    return false;
  }
}

export async function setLaunchAtLogin(on: boolean): Promise<void> {
  await invoke("set_launch_at_login", { enabled: on });
}
