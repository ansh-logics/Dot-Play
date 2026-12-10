import { useSyncExternalStore } from "react";
import type { SearchResult } from "./search";

/**
 * Playlists and albums the listener pinned to the sidebar, in the order they were pinned.
 * Kept on this computer: YouTube Music has no pins to sync with.
 */

export interface PinnedPlaylist {
  playlistId: string;
  title: string;
  thumbnailUrl: string;
  itemType: "playlist" | "album";
}

const STORAGE_KEY = "dot_pinned_playlists";
/** The sidebar is short; past this, the oldest pin makes room. */
export const MAX_PINS = 12;
const listeners = new Set<() => void>();

function isPin(value: unknown): value is PinnedPlaylist {
  if (typeof value !== "object" || value === null) return false;
  const pin = value as Record<string, unknown>;
  return (
    typeof pin.playlistId === "string" &&
    pin.playlistId !== "" &&
    typeof pin.title === "string" &&
    typeof pin.thumbnailUrl === "string" &&
    (pin.itemType === "playlist" || pin.itemType === "album")
  );
}

function read(): PinnedPlaylist[] {
  try {
    const parsed: unknown = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? "[]");
    return Array.isArray(parsed) ? parsed.filter(isPin).slice(0, MAX_PINS) : [];
  } catch {
    return [];
  }
}

let pins: PinnedPlaylist[] = read();

function remember(next: PinnedPlaylist[]): void {
  pins = next;
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(next));
  } catch {
    // Storage unavailable: the pins last for this session.
  }
  listeners.forEach((fn) => fn());
}

export function getPinnedPlaylists(): PinnedPlaylist[] {
  return pins;
}

export function usePinnedPlaylists(): PinnedPlaylist[] {
  return useSyncExternalStore(
    (fn) => {
      listeners.add(fn);
      return () => listeners.delete(fn);
    },
    () => pins,
  );
}

export function isPinned(playlistId: string | undefined, list: PinnedPlaylist[] = pins): boolean {
  return Boolean(playlistId) && list.some((pin) => pin.playlistId === playlistId);
}

/** Pins a playlist or album card. Pinning one that is already there changes nothing. */
export function pinPlaylist(item: Pick<SearchResult, "playlistId" | "title" | "thumbnailUrl" | "itemType">): void {
  if (!item.playlistId || isPinned(item.playlistId)) return;
  const pin: PinnedPlaylist = {
    playlistId: item.playlistId,
    title: item.title.trim() || "Playlist",
    thumbnailUrl: item.thumbnailUrl ?? "",
    itemType: item.itemType === "album" ? "album" : "playlist",
  };
  remember([...pins, pin].slice(-MAX_PINS));
}

export function unpinPlaylist(playlistId: string): void {
  const next = pins.filter((pin) => pin.playlistId !== playlistId);
  if (next.length !== pins.length) remember(next);
}

/** A pin as the card the song menu and the pages work with. */
export function pinAsCard(pin: PinnedPlaylist): SearchResult {
  return {
    videoId: "",
    title: pin.title,
    artist: pin.itemType === "album" ? "Album" : "Playlist",
    thumbnailUrl: pin.thumbnailUrl,
    playlistId: pin.playlistId,
    itemType: pin.itemType,
  };
}
