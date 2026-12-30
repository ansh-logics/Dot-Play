import { isDeviceId } from "./deviceId";
import { isLocalPlaylistId } from "./imports";
import { isMoodPlaylistId } from "./moods";
import type { SearchResult } from "./search";

const YTM = "https://music.youtube.com";

/**
 * The YouTube Music link for a song, artist, album or playlist, to copy and share.
 * Null for things that only exist in this app (imported playlists, mood mixes, the listener's
 * own files) or that
 * have no page of their own.
 */
export function shareUrl(item: Pick<SearchResult, "videoId" | "playlistId" | "itemType">): string | null {
  if (isDeviceId(item.videoId)) return null;
  const isPage = item.itemType === "artist" || item.itemType === "album" || item.itemType === "playlist";
  if (item.videoId && !isPage) return `${YTM}/watch?v=${encodeURIComponent(item.videoId)}`;

  const id = item.playlistId;
  if (!id || isLocalPlaylistId(id) || isMoodPlaylistId(id) || id.startsWith("FEmusic_")) return null;
  if (id.startsWith("UC")) return `${YTM}/channel/${encodeURIComponent(id)}`;
  if (id.startsWith("MPRE")) return `${YTM}/browse/${encodeURIComponent(id)}`;
  return `${YTM}/playlist?list=${encodeURIComponent(id)}`;
}
