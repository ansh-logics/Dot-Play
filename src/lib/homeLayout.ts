import { useSyncExternalStore } from "react";

/**
 * The listener's own Home layout (Settings, General): what the Top Picks carousel shows, the
 * order of everything under it (the Moods row and each suggestions shelf), and the order of the
 * mood tiles. Top Picks always stays at the top.
 */

/** What the Top Picks carousel shows. */
export type TopPicksSource = "picks" | "liked" | "recent";

export const TOP_PICKS_SOURCES: { id: TopPicksSource; label: string }[] = [
  { id: "picks", label: "Suggested" },
  { id: "liked", label: "Liked songs" },
  { id: "recent", label: "Recently played" },
];

export interface HomeLayout {
  topPicks: TopPicksSource;
  /** Saved order of the blocks under Top Picks, by block key. Empty: the feed's own order. */
  blocks: string[];
  /** Saved order of the mood tiles, by id. Empty: the built-in order. */
  moods: string[];
}

/** The block key of the row of mood tiles. */
export const MOODS_BLOCK = "moods";
const SHELF_PREFIX = "shelf:";
const KEY = "dot_home_layout_v1";

export const DEFAULT_HOME_LAYOUT: HomeLayout = { topPicks: "picks", blocks: [], moods: [] };

const isSource = (value: unknown): value is TopPicksSource =>
  value === "picks" || value === "liked" || value === "recent";

const strings = (value: unknown): string[] =>
  Array.isArray(value) ? value.filter((item): item is string => typeof item === "string") : [];

function load(): HomeLayout {
  try {
    const raw = typeof localStorage === "undefined" ? null : localStorage.getItem(KEY);
    if (!raw) return DEFAULT_HOME_LAYOUT;
    const parsed = JSON.parse(raw) as Partial<HomeLayout>;
    return {
      topPicks: isSource(parsed.topPicks) ? parsed.topPicks : DEFAULT_HOME_LAYOUT.topPicks,
      blocks: strings(parsed.blocks),
      moods: strings(parsed.moods),
    };
  } catch {
    return DEFAULT_HOME_LAYOUT;
  }
}

let layout = load();
const listeners = new Set<() => void>();

function save(next: HomeLayout): void {
  layout = next;
  try {
    if (typeof localStorage !== "undefined") localStorage.setItem(KEY, JSON.stringify(next));
  } catch {
    // Storage unavailable: the layout lasts for this session.
  }
  listeners.forEach((fn) => fn());
}

export function getHomeLayout(): HomeLayout {
  return layout;
}

/** Changes part of the layout, saves it and updates Home straight away. */
export function setHomeLayout(patch: Partial<HomeLayout>): void {
  save({ ...layout, ...patch });
}

export function resetHomeLayout(): void {
  save(DEFAULT_HOME_LAYOUT);
}

export function useHomeLayout(): HomeLayout {
  return useSyncExternalStore(
    (fn) => {
      listeners.add(fn);
      return () => listeners.delete(fn);
    },
    getHomeLayout,
    getHomeLayout,
  );
}

/**
 * `keys` (in their own order) arranged by the saved order: keys the listener placed keep that
 * order, and any new one (a shelf YouTube Music added today) goes where its own order has it.
 */
export function arrange(keys: string[], saved: string[]): string[] {
  const result = [...new Set(saved.filter((key) => keys.includes(key)))];
  keys.forEach((key, index) => {
    if (!result.includes(key)) result.splice(Math.min(index, result.length), 0, key);
  });
  return result;
}

/** One key per shelf title; a title that repeats gets " #2", " #3"… so each shelf stays its own. */
export function shelfKeys(titles: string[]): string[] {
  const seen = new Map<string, number>();
  return titles.map((title) => {
    const count = (seen.get(title) ?? 0) + 1;
    seen.set(title, count);
    return SHELF_PREFIX + (count === 1 ? title : `${title} #${count}`);
  });
}

/** The blocks under Top Picks, in the listener's order: the Moods row and the shelves. */
export function homeBlocks(shelfTitles: string[], saved: string[]): string[] {
  return arrange([MOODS_BLOCK, ...shelfKeys(shelfTitles)], saved);
}

/** What Settings calls a block. */
export function blockLabel(key: string): string {
  if (key === MOODS_BLOCK) return "Moods";
  return key.startsWith(SHELF_PREFIX) ? key.slice(SHELF_PREFIX.length) : key;
}

/** `list` with the item at `index` swapped with its neighbour `delta` away (-1 up, 1 down). */
export function moveBy<T>(list: T[], index: number, delta: number): T[] {
  const target = index + delta;
  if (index < 0 || index >= list.length || target < 0 || target >= list.length) return list;
  const next = [...list];
  [next[index], next[target]] = [next[target], next[index]];
  return next;
}
