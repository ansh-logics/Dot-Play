import type { SearchResult } from "./search";

/** The Library's tabs. "playlists" is the page as it always was; the others load on demand. */
export type LibraryTab = "playlists" | "albums" | "artists" | "songs" | "uploads";

export const LIBRARY_TABS: Array<{ id: LibraryTab; label: string }> = [
  { id: "playlists", label: "Playlists" },
  { id: "albums", label: "Albums" },
  { id: "artists", label: "Artists" },
  { id: "songs", label: "Songs" },
  { id: "uploads", label: "Uploads" },
];

/** "recent" keeps YouTube Music's order (most recently added first). */
export type LibrarySort = "recent" | "az";

/** The items whose title or artist contains `query`, in the chosen order. */
export function findAndSort(items: SearchResult[], query: string, sort: LibrarySort): SearchResult[] {
  const needle = query.trim().toLowerCase();
  const found = needle
    ? items.filter((item) => item.title.toLowerCase().includes(needle) || item.artist.toLowerCase().includes(needle))
    : items;
  if (sort === "recent") return found;
  return [...found].sort((a, b) => a.title.localeCompare(b.title, undefined, { sensitivity: "base" }));
}
