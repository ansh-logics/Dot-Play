import { useEffect, useState } from "react";
import { searchAll } from "./search";

/**
 * Artist photos by name, for places that only know an artist's name (the Stats page). Found by
 * searching YouTube Music's artists: the exact name if it is there, else the first artist.
 * Kept on this device so each artist is looked up once; a miss is remembered for a day.
 */

const STORAGE_KEY = "dot_artist_photos_v1";
const MISS_RETRY_MS = 86_400_000;

type Entry = { url: string } | { miss: number };

function load(): Record<string, Entry> {
  try {
    const v: unknown = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? "{}");
    return v && typeof v === "object" ? (v as Record<string, Entry>) : {};
  } catch {
    return {};
  }
}

let cache: Record<string, Entry> | null = null;
const inFlight = new Map<string, Promise<string | null>>();

function save() {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(cache));
  } catch {
    // storage full: photos are looked up again next time
  }
}

/** The picked search result for an artist name, from a list of artist results. */
export function pickArtist<T extends { title: string }>(name: string, found: T[]): T | null {
  const wanted = name.trim().toLowerCase();
  return found.find((a) => a.title.trim().toLowerCase() === wanted) ?? found[0] ?? null;
}

/** A photo URL for an artist (cached), or null if none is found. */
export function artistPhoto(name: string): Promise<string | null> {
  cache ??= load();
  const key = name.trim().toLowerCase();
  const hit = cache[key];
  if (hit && "url" in hit) return Promise.resolve(hit.url);
  if (hit && "miss" in hit && Date.now() - hit.miss < MISS_RETRY_MS) return Promise.resolve(null);
  const pending = inFlight.get(key);
  if (pending) return pending;
  const job = searchAll(name, "artist")
    .then((r) => pickArtist(name, r.artists)?.thumbnailUrl || null)
    .catch(() => null)
    .then((url) => {
      cache![key] = url ? { url } : { miss: Date.now() };
      save();
      return url;
    })
    .finally(() => inFlight.delete(key));
  inFlight.set(key, job);
  return job;
}

/** Photos for a list of artist names, filled in as they arrive. */
export function useArtistPhotos(names: string[]): Record<string, string> {
  const [photos, setPhotos] = useState<Record<string, string>>({});
  const joined = names.join("\u0000");
  useEffect(() => {
    let cancelled = false;
    for (const name of names) {
      void artistPhoto(name).then((url) => {
        if (!cancelled && url) setPhotos((p) => (p[name] === url ? p : { ...p, [name]: url }));
      });
    }
    return () => {
      cancelled = true;
    };
    // The list's contents, not its identity.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [joined]);
  return photos;
}
