import { isLocalPlaylistId, type LocalPlaylist } from "./imports";
import { isMoodPlaylistId } from "./moods";

/**
 * How songs can be taken out of a playlist page:
 * - "local": an imported playlist saved in this app; always the listener's to edit.
 * - "account": a YouTube Music playlist, editable only when the signed-in user owns it.
 * - null: never editable here (albums, radios and mixes, mood mixes, Liked Music, which
 *   is edited by unliking).
 */
export type PlaylistEditKind = "local" | "account" | null;

export function playlistEditKind(playlistId: string): PlaylistEditKind {
  const id = playlistId.startsWith("VL") ? playlistId.slice(2) : playlistId;
  if (!id) return null;
  if (isLocalPlaylistId(id)) return "local";
  if (isMoodPlaylistId(id)) return null;
  if (id === "LM" || id === "SE") return null;
  if (/^(MPRE|OLAK|RD|FEmusic_|UC)/.test(id)) return null;
  return "account";
}

/** Whether `playlistId` is among the user's own playlists (as "Save to playlist" lists them). */
export function ownsPlaylist(playlistId: string, own: { playlistId: string }[]): boolean {
  const bare = (id: string) => (id.startsWith("VL") ? id.slice(2) : id);
  const id = bare(playlistId);
  return own.some((p) => bare(p.playlistId) === id);
}

/** An imported playlist without the song `videoId` (every copy of it). */
export function withoutLocalSong(local: LocalPlaylist, videoId: string): LocalPlaylist {
  return { ...local, tracks: local.tracks.filter((t) => t.match?.videoId !== videoId) };
}
