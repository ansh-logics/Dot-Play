import { invoke } from "@tauri-apps/api/core"

/** One of the user's playlists in the "Save to playlist" picker. Mirrors `PlaylistOption` in library.rs. */
export interface PlaylistOption {
  playlistId: string
  title: string
  /** Whether the song is already in it. */
  contains: boolean
  privacy: "PUBLIC" | "UNLISTED" | "PRIVATE" | null
}

/** The user's own playlists, each marked with whether it already holds the song. */
export const getPlaylistsForSong = (videoId: string) =>
  invoke<PlaylistOption[]>("get_playlists_for_song", { videoId })

/** Adds the song to the playlist, or takes it out (`add: false`). */
export const setSongInPlaylist = (playlistId: string, videoId: string, add: boolean) =>
  invoke<void>("set_song_in_playlist", { playlistId, videoId, add })

export type PlaylistPrivacy = NonNullable<PlaylistOption["privacy"]>

/** Creates a playlist (optionally with songs in it) and returns its ID. */
export const createPlaylist = (title: string, privacy: PlaylistPrivacy, videoIds: string[] = []) =>
  invoke<string>("create_playlist", { title, privacy, videoIds })

/** Saves an album or playlist to the library, or takes it out. `saveId` is the page's own. */
export const setPlaylistSaved = (saveId: string, saved: boolean) =>
  invoke<void>("set_playlist_saved", { playlistId: saveId, saved })

/** Subscribes to an artist's channel, or unsubscribes. */
export const setArtistSubscribed = (channelId: string, subscribed: boolean) =>
  invoke<void>("set_artist_subscribed", { channelId, subscribed })

/** What an edit changes; a field left out stays as it is. */
export interface PlaylistChanges {
  title?: string
  description?: string
  privacy?: PlaylistPrivacy
}

/** Renames one of the user's playlists, or changes its description or who can see it. */
export const editPlaylist = (playlistId: string, changes: PlaylistChanges) =>
  invoke<void>("edit_playlist", {
    playlistId,
    title: changes.title ?? null,
    description: changes.description ?? null,
    privacy: changes.privacy ?? null,
  })

/** Deletes one of the user's playlists for good. */
export const deletePlaylist = (playlistId: string) => invoke<void>("delete_playlist", { playlistId })

/**
 * Moves a song within one of the user's playlists: the row `setVideoId` lands above the
 * row `before`, or at the end when `before` is left out.
 */
export const movePlaylistSong = (playlistId: string, setVideoId: string, before?: string) =>
  invoke<void>("move_playlist_song", { playlistId, setVideoId, before: before ?? null })
