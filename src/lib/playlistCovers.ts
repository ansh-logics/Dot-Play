/**
 * A playlist without a cover of its own shows its first song's artwork instead. The first
 * song is only known once the playlist has been opened or looked up, so what was found is
 * remembered per playlist for the places that only have the playlist's card (Library, the
 * sidebar pins).
 */

const STORAGE_KEY = "dot_playlist_covers";
/** Oldest entries go first once the list is longer than this. */
const MAX_REMEMBERED = 300;

/** YouTube Music's stand-in pictures for a playlist with no cover. */
const PLACEHOLDER_MARKERS = ["gstatic.com/youtube/media/ytm/images", "playlist-empty-state", "/img/no_thumbnail"];

/** Whether a playlist's cover is absent: no address, or one of YouTube Music's stand-ins. */
export function isMissingCover(url: string | undefined | null): boolean {
  const clean = (url ?? "").trim();
  return clean === "" || PLACEHOLDER_MARKERS.some((marker) => clean.includes(marker));
}

/** The artwork of the first song that has one. */
export function firstSongCover(tracks: ReadonlyArray<{ thumbnailUrl?: string }>): string {
  return tracks.find((track) => (track.thumbnailUrl ?? "").trim() !== "")?.thumbnailUrl ?? "";
}

function read(): Map<string, string> {
  try {
    const parsed: unknown = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? "[]");
    if (!Array.isArray(parsed)) return new Map();
    return new Map(
      parsed.filter(
        (entry): entry is [string, string] =>
          Array.isArray(entry) && entry.length === 2 && typeof entry[0] === "string" && typeof entry[1] === "string",
      ),
    );
  } catch {
    return new Map();
  }
}

let remembered = read();

/** Keeps a playlist's first-song cover for later. An empty cover is not kept. */
export function rememberCover(playlistId: string, cover: string): void {
  if (!playlistId || !cover.trim() || remembered.get(playlistId) === cover) return;
  remembered.delete(playlistId);
  remembered.set(playlistId, cover);
  while (remembered.size > MAX_REMEMBERED) {
    const oldest = remembered.keys().next().value;
    if (oldest === undefined) break;
    remembered.delete(oldest);
  }
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify([...remembered]));
  } catch {
    // Storage unavailable: the covers last for this session.
  }
}

export function rememberedCover(playlistId: string | undefined): string {
  return (playlistId && remembered.get(playlistId)) || "";
}

/** The cover to show: the playlist's own, else its remembered first-song cover, else nothing. */
export function coverOrFirstSong(playlistId: string | undefined, cover: string | undefined): string {
  return isMissingCover(cover) ? rememberedCover(playlistId) : (cover ?? "");
}

/** Forgets everything (tests). */
export function clearRememberedCovers(): void {
  remembered = new Map();
  try {
    localStorage.removeItem(STORAGE_KEY);
  } catch {
    // Nothing to clear.
  }
}
