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

/** What the three system-wide keys do, in the order the keys are kept and sent. */
export const GLOBAL_KEY_LABELS = ["Play / pause", "Next song", "Previous song"] as const;

/**
 * The usual keys, as combos (lib/keyBindings.ts): Control and Option on a Mac, Ctrl and Alt
 * elsewhere (where "Mod" is Ctrl), with Space, N and P.
 */
export function defaultGlobalKeys(isMac: boolean): string[] {
  const held = isMac ? "Ctrl+Alt+" : "Mod+Alt+";
  return [`${held}Space`, `${held}N`, `${held}P`];
}

const KEYS_KEY = "dot_global_shortcut_keys";

/** The listener's own keys: three combos ("" for an action without one), or null for the usual ones. */
function readChosenKeys(): string[] | null {
  try {
    const parsed: unknown = JSON.parse(localStorage.getItem(KEYS_KEY) ?? "null");
    return Array.isArray(parsed) && parsed.length === GLOBAL_KEY_LABELS.length && parsed.every((key) => typeof key === "string")
      ? (parsed as string[])
      : null;
  } catch {
    return null;
  }
}

let chosenKeys = readChosenKeys();

function rememberKeys(keys: string[] | null): void {
  chosenKeys = keys;
  try {
    if (keys) localStorage.setItem(KEYS_KEY, JSON.stringify(keys));
    else localStorage.removeItem(KEYS_KEY);
  } catch {
    // Storage unavailable: the keys last for this session.
  }
  listeners.forEach((fn) => fn());
}

/** The listener's own system-wide keys, or null while they use the usual ones. */
export function useChosenGlobalKeys(): string[] | null {
  return useSyncExternalStore(
    (fn) => {
      listeners.add(fn);
      return () => listeners.delete(fn);
    },
    () => chosenKeys,
  );
}

/** The three keys in use: the listener's own, else the usual ones. */
export function globalKeys(isMac: boolean, chosen: string[] | null = chosenKeys): string[] {
  return chosen ?? defaultGlobalKeys(isMac);
}

/** A combo as the system reads it: "Mod+Alt+N" is "Command+Alt+N" on a Mac, "Control+Alt+N" elsewhere. */
export function systemKey(combo: string, isMac: boolean): string {
  if (!combo) return "";
  const parts = combo.split("+");
  const key = parts.pop() ?? "";
  const held = parts.map((part) => {
    if (part === "Mod") return isMac ? "Command" : "Control";
    if (part === "Ctrl") return "Control";
    if (part === "Meta") return "Super";
    return part;
  });
  return [...held, key].join("+");
}

/** Why a combo can't be a system-wide key, or null when it can. */
export function globalKeyProblem(combo: string): string | null {
  const held = combo.split("+").slice(0, -1);
  if (!held.some((part) => part !== "Shift")) {
    return "A system-wide key needs Control, Option/Alt or Command with it, or it would be taken from your typing everywhere.";
  }
  return null;
}

const IS_MAC_HERE = typeof navigator !== "undefined" && navigator.userAgent.includes("Mac");

async function takeKeys(on: boolean, keys: string[]): Promise<void> {
  await invoke("set_global_shortcuts", { enabled: on, keys: keys.map((key) => systemKey(key, IS_MAC_HERE)) });
}

/**
 * Turns the system-wide keys on or off. Resolves to null when it worked, or to the reason
 * it didn't (another app holds one of the keys); the keys are then left off.
 */
export async function setGlobalShortcutsEnabled(on: boolean): Promise<string | null> {
  if (!isTauriEnvironment()) return null;
  try {
    await takeKeys(on, globalKeys(IS_MAC_HERE));
    rememberShortcuts(on);
    return null;
  } catch (e) {
    rememberShortcuts(false);
    return typeof e === "string" ? e : "Couldn't turn the shortcuts on.";
  }
}

/**
 * Changes the system-wide keys (null: back to the usual ones). While the keys are on, the
 * new ones are taken at once; if the system refuses them, the old ones stay and the reason
 * is returned.
 */
export async function setGlobalKeys(keys: string[] | null): Promise<string | null> {
  const next = keys ?? defaultGlobalKeys(IS_MAC_HERE);
  if (shortcutsEnabled && isTauriEnvironment()) {
    try {
      await takeKeys(true, next);
    } catch (e) {
      await takeKeys(true, globalKeys(IS_MAC_HERE)).catch(() => rememberShortcuts(false));
      return typeof e === "string" ? e : "Couldn't use that shortcut.";
    }
  }
  rememberKeys(keys && keys.join("|") !== defaultGlobalKeys(IS_MAC_HERE).join("|") ? keys : null);
  return null;
}

/** At launch: takes the keys again if the listener had them on. */
export function applyGlobalShortcuts(): void {
  if (shortcutsEnabled) void setGlobalShortcutsEnabled(true);
}

/** What the system-wide keys are for; Settings → Shortcuts lists and changes them. */
export function globalShortcutsHint(isMac: boolean, chosen: string[] | null = chosenKeys): string {
  if (chosen) return "Your own keys for play or pause, next and previous (Shortcuts shows them). They work while another app is in front.";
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
