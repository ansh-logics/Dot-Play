import { useSyncExternalStore } from "react";
import { IS_MAC } from "./immersive";

/**
 * Which key does what, and the listener's changes to that (Settings → Shortcuts). A key is
 * written as a combo: optional "Mod" (⌘ on a Mac, Ctrl elsewhere), "Alt" and "Shift", then
 * the key itself: "N", "Space", "ArrowUp", "Mod+[", "Shift+ArrowUp", "?".
 */

export type KeyAction =
  | "playPause"
  | "seekBack"
  | "seekForward"
  | "next"
  | "previous"
  | "volumeUp"
  | "volumeDown"
  | "mute"
  | "shuffle"
  | "repeat"
  | "like"
  | "goBack"
  | "goForward"
  | "nowPlaying"
  | "immersive"
  | "search"
  | "shortcuts"
  | "palette"
  | "npLyrics"
  | "npQueue"
  | "npStyle";

export interface KeyActionInfo {
  id: KeyAction;
  label: string;
  /** "app": works everywhere in the window. "nowPlaying": only while Now Playing is open. */
  scope: "app" | "nowPlaying";
  defaultCombo: string;
}

export const KEY_ACTIONS: KeyActionInfo[] = [
  { id: "playPause", label: "Play / pause", scope: "app", defaultCombo: "Space" },
  { id: "seekBack", label: "Back 5 seconds", scope: "app", defaultCombo: "ArrowLeft" },
  { id: "seekForward", label: "Forward 5 seconds", scope: "app", defaultCombo: "ArrowRight" },
  { id: "next", label: "Next song", scope: "app", defaultCombo: "N" },
  { id: "previous", label: "Previous song", scope: "app", defaultCombo: "P" },
  { id: "volumeUp", label: "Volume up", scope: "app", defaultCombo: "Shift+ArrowUp" },
  { id: "volumeDown", label: "Volume down", scope: "app", defaultCombo: "Shift+ArrowDown" },
  { id: "mute", label: "Mute", scope: "app", defaultCombo: "M" },
  { id: "shuffle", label: "Shuffle", scope: "app", defaultCombo: "S" },
  { id: "repeat", label: "Repeat: off, all, one", scope: "app", defaultCombo: "R" },
  { id: "like", label: "Like the song playing", scope: "app", defaultCombo: "H" },
  { id: "goBack", label: "Back through the pages you opened", scope: "app", defaultCombo: "Mod+[" },
  { id: "goForward", label: "Forward through the pages you opened", scope: "app", defaultCombo: "Mod+]" },
  { id: "nowPlaying", label: "Now Playing", scope: "app", defaultCombo: "F" },
  { id: "immersive", label: "Immersive mode (clock and song on your displays)", scope: "app", defaultCombo: "I" },
  { id: "search", label: "Search", scope: "app", defaultCombo: "/" },
  { id: "shortcuts", label: "The shortcut list", scope: "app", defaultCombo: "?" },
  { id: "palette", label: "Go to anything (pages, actions, playlists)", scope: "app", defaultCombo: "Mod+K" },
  { id: "npLyrics", label: "Lyrics", scope: "nowPlaying", defaultCombo: "L" },
  { id: "npQueue", label: "Queue", scope: "nowPlaying", defaultCombo: "Q" },
  { id: "npStyle", label: "Player style", scope: "nowPlaying", defaultCombo: "T" },
];

const ACTION_IDS = new Set<string>(KEY_ACTIONS.map((action) => action.id));
const DEFAULTS = Object.fromEntries(KEY_ACTIONS.map((action) => [action.id, action.defaultCombo])) as Record<KeyAction, string>;

/** Keys that keep their usual job and can't be given to an action. */
const RESERVED_KEYS = new Set(["Escape", "Enter", "Tab", "Backspace", "Delete"]);
const MODIFIER_KEYS = new Set(["Shift", "Control", "Alt", "Meta", "AltGraph", "CapsLock", "Fn", "Dead", "Process", "Unidentified"]);

type KeyEventLike = Pick<KeyboardEvent, "key" | "code" | "metaKey" | "ctrlKey" | "altKey" | "shiftKey">;

/**
 * The combo a key press makes, or null for a modifier alone. A letter is upper case; a symbol
 * typed with Shift ("?", "+") is the symbol itself, without "Shift".
 */
export function eventCombo(e: KeyEventLike, isMac: boolean = IS_MAC): string | null {
  if (MODIFIER_KEYS.has(e.key) || e.key === "") return null;
  const isLetter = e.key.length === 1 && e.key.toLowerCase() !== e.key.toUpperCase();
  const key = e.code === "Space" || e.key === " " ? "Space" : e.key.length === 1 ? e.key.toUpperCase() : e.key;
  const symbol = key.length === 1 && !isLetter && !/[0-9]/.test(key);
  const parts: string[] = [];
  if (isMac ? e.metaKey : e.ctrlKey) parts.push("Mod");
  if (isMac && e.ctrlKey) parts.push("Ctrl");
  // The Windows key: never part of an app shortcut by default, so it must not pass as plain.
  if (!isMac && e.metaKey) parts.push("Meta");
  if (e.altKey) parts.push("Alt");
  if (e.shiftKey && !symbol) parts.push("Shift");
  parts.push(key);
  return parts.join("+");
}

/** Why a combo can't be used, or null when it can. */
export function comboProblem(combo: string): string | null {
  const key = combo.split("+").pop() ?? "";
  if (RESERVED_KEYS.has(key)) return `${key === "Escape" ? "Esc" : key} keeps its usual job.`;
  return null;
}

const PRETTY_KEYS: Record<string, string> = {
  ArrowUp: "↑",
  ArrowDown: "↓",
  ArrowLeft: "←",
  ArrowRight: "→",
  Escape: "Esc",
};

/** A combo as the keycaps to show: "Mod+Shift+K" is ⌘ ⇧ K on a Mac, Ctrl Shift K elsewhere. */
export function comboKeys(combo: string, isMac: boolean = IS_MAC): string[] {
  const parts = combo === "+" ? ["+"] : combo.endsWith("++") ? [...combo.slice(0, -2).split("+"), "+"] : combo.split("+");
  return parts.map((part, index) => {
    if (index === parts.length - 1) return PRETTY_KEYS[part] ?? part;
    if (part === "Mod") return isMac ? "⌘" : "Ctrl";
    if (part === "Ctrl") return isMac ? "⌃" : "Ctrl";
    if (part === "Meta") return "Win";
    if (part === "Alt") return isMac ? "⌥" : "Alt";
    if (part === "Shift") return isMac ? "⇧" : "Shift";
    return part;
  });
}

/** The listener's changes: an action's own combo, or null when they took its key away. */
export type KeyOverrides = Partial<Record<KeyAction, string | null>>;

const STORAGE_KEY = "dot_key_bindings";
const listeners = new Set<() => void>();

function read(): KeyOverrides {
  try {
    const parsed: unknown = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? "{}");
    if (typeof parsed !== "object" || parsed === null || Array.isArray(parsed)) return {};
    const overrides: KeyOverrides = {};
    for (const [id, combo] of Object.entries(parsed)) {
      if (ACTION_IDS.has(id) && (combo === null || (typeof combo === "string" && combo !== ""))) {
        overrides[id as KeyAction] = combo;
      }
    }
    return overrides;
  } catch {
    return {};
  }
}

let overrides: KeyOverrides = read();

function remember(next: KeyOverrides): void {
  overrides = next;
  try {
    if (Object.keys(next).length === 0) localStorage.removeItem(STORAGE_KEY);
    else localStorage.setItem(STORAGE_KEY, JSON.stringify(next));
  } catch {
    // Storage unavailable: the keys last for this session.
  }
  listeners.forEach((fn) => fn());
}

export function getKeyOverrides(): KeyOverrides {
  return overrides;
}

export function useKeyOverrides(): KeyOverrides {
  return useSyncExternalStore(
    (fn) => {
      listeners.add(fn);
      return () => listeners.delete(fn);
    },
    () => overrides,
  );
}

/** The combo an action answers to now, or null when it has none. */
export function comboFor(action: KeyAction, changes: KeyOverrides = overrides): string | null {
  return action in changes ? (changes[action] ?? null) : DEFAULTS[action];
}

/** An action's key for a tooltip: " (F)", or nothing when it has no key. */
export function keyHint(action: KeyAction, changes: KeyOverrides = overrides): string {
  const combo = comboFor(action, changes);
  return combo ? ` (${comboKeys(combo).join(" ")})` : "";
}

/** The action a combo triggers. A Now Playing key only counts while Now Playing is open. */
export function actionForCombo(
  combo: string,
  scope: "app" | "nowPlaying",
  changes: KeyOverrides = overrides,
): KeyAction | null {
  return KEY_ACTIONS.find((action) => action.scope === scope && comboFor(action.id, changes) === combo)?.id ?? null;
}

/**
 * The action a key press triggers. A letter pressed with Shift also answers to the plain
 * letter's action when nothing is set for the shifted one, as it always has.
 */
export function actionForEvent(e: KeyEventLike, scope: "app" | "nowPlaying", changes: KeyOverrides = overrides): KeyAction | null {
  const combo = eventCombo(e);
  if (!combo) return null;
  const exact = actionForCombo(combo, scope, changes);
  if (exact || !combo.includes("Shift+")) return exact;
  const key = combo.split("+").pop() ?? "";
  const isLetter = key.length === 1 && key.toLowerCase() !== key.toUpperCase();
  return isLetter ? actionForCombo(combo.replace("Shift+", ""), scope, changes) : null;
}

/** Another action already answering to this combo (in either scope: both can be live at once). */
export function conflictFor(action: KeyAction, combo: string, changes: KeyOverrides = overrides): KeyActionInfo | null {
  return KEY_ACTIONS.find((other) => other.id !== action && comboFor(other.id, changes) === combo) ?? null;
}

/** Gives an action a combo (null takes its key away). An action that had the combo loses it. */
export function setCombo(action: KeyAction, combo: string | null): void {
  const next: KeyOverrides = { ...overrides };
  if (combo !== null) {
    const taken = conflictFor(action, combo, next);
    if (taken) next[taken.id] = null;
  }
  if (combo === DEFAULTS[action]) delete next[action];
  else next[action] = combo;
  remember(next);
}

/** Back to the action's own key. An action that had taken that key loses it. */
export function resetCombo(action: KeyAction): void {
  setCombo(action, DEFAULTS[action]);
}

export function resetAllCombos(): void {
  remember({});
}

export function isDefaultCombo(action: KeyAction, changes: KeyOverrides = overrides): boolean {
  return !(action in changes);
}
