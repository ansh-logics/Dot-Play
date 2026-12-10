import { useSyncExternalStore } from "react";
import type { ArtistRef, SearchResult } from "./search";

/**
 * Artists the listener doesn't want played for them. Their songs are left out of what the
 * app picks by itself (radio, autoplay, Home); searching for them or playing them on purpose
 * still works. Kept on this computer only: YouTube Music has no such setting to sync with.
 */

export interface BlockedArtist {
  name: string;
  /** The artist's channel id, when the song named one. Empty for a name-only block. */
  browseId: string;
}

const STORAGE_KEY = "dot_blocked_artists";
const listeners = new Set<() => void>();

const sameName = (a: string, b: string) => a.trim().toLowerCase() === b.trim().toLowerCase();

function isBlockedArtist(value: unknown): value is BlockedArtist {
  if (typeof value !== "object" || value === null) return false;
  const entry = value as Record<string, unknown>;
  return typeof entry.name === "string" && entry.name.trim() !== "" && typeof entry.browseId === "string";
}

function read(): BlockedArtist[] {
  try {
    const parsed: unknown = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? "[]");
    return Array.isArray(parsed) ? parsed.filter(isBlockedArtist) : [];
  } catch {
    return [];
  }
}

let blocked: BlockedArtist[] = read();

function remember(next: BlockedArtist[]): void {
  blocked = next;
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(next));
  } catch {
    // Storage unavailable: the list lasts for this session.
  }
  listeners.forEach((fn) => fn());
}

const matches = (entry: BlockedArtist, artist: BlockedArtist) =>
  (entry.browseId !== "" && entry.browseId === artist.browseId) || sameName(entry.name, artist.name);

export function getBlockedArtists(): BlockedArtist[] {
  return blocked;
}

export function useBlockedArtists(): BlockedArtist[] {
  return useSyncExternalStore(
    (fn) => {
      listeners.add(fn);
      return () => listeners.delete(fn);
    },
    () => blocked,
  );
}

export function isArtistBlocked(artist: BlockedArtist, list: BlockedArtist[] = blocked): boolean {
  return list.some((entry) => matches(entry, artist));
}

export function blockArtist(artist: BlockedArtist): void {
  const name = artist.name.trim();
  if (!name || isArtistBlocked(artist)) return;
  remember([...blocked, { name, browseId: artist.browseId }]);
}

export function unblockArtist(artist: BlockedArtist): void {
  const next = blocked.filter((entry) => !matches(entry, artist));
  if (next.length !== blocked.length) remember(next);
}

/** Names in an artist line without links: "A, B & C" or "A • 3M views" gives A, B and C. */
function namesInLine(line: string): string[] {
  const [credit] = line.split(" • ");
  return credit
    .split(/,|&| feat\.? | ft\.? | x /i)
    .map((name) => name.trim())
    .filter(Boolean);
}

/** The artist a song's menu offers to block: its first linked artist, else the first name. */
export function artistToBlock(track: Pick<SearchResult, "artist" | "artists">): BlockedArtist | null {
  const linked = track.artists?.find((artist: ArtistRef) => artist.name.trim() !== "");
  if (linked) return { name: linked.name.trim(), browseId: linked.browseId ?? "" };
  const [first] = namesInLine(track.artist ?? "");
  return first ? { name: first, browseId: "" } : null;
}

/** Whether any artist credited on the item is blocked. An artist card counts as that artist. */
export function isTrackBlocked(
  track: Pick<SearchResult, "artist" | "artists" | "itemType" | "playlistId" | "title">,
  list: BlockedArtist[] = blocked,
): boolean {
  if (list.length === 0) return false;
  if (track.itemType === "artist") {
    return isArtistBlocked({ name: track.title, browseId: track.playlistId ?? "" }, list);
  }
  const linked = track.artists ?? [];
  if (linked.some((artist) => isArtistBlocked({ name: artist.name, browseId: artist.browseId ?? "" }, list))) {
    return true;
  }
  return namesInLine(track.artist ?? "").some((name) => isArtistBlocked({ name, browseId: "" }, list));
}

/** The items with blocked artists' ones left out. The same array comes back when none is. */
export function withoutBlocked<T extends Pick<SearchResult, "artist" | "artists" | "itemType" | "playlistId" | "title">>(
  items: T[],
  list: BlockedArtist[] = blocked,
): T[] {
  if (list.length === 0) return items;
  const kept = items.filter((item) => !isTrackBlocked(item, list));
  return kept.length === items.length ? items : kept;
}
