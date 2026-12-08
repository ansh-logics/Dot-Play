import { invoke } from "@tauri-apps/api/core";
import chillPhoto from "../assets/moods/chill.webp";
import focusPhoto from "../assets/moods/focus.webp";
import forYouPhoto from "../assets/moods/for-you.webp";
import partyPhoto from "../assets/moods/party.webp";
import romancePhoto from "../assets/moods/romance.webp";
import sadPhoto from "../assets/moods/sad.webp";
import sleepPhoto from "../assets/moods/sleep.webp";
import workoutPhoto from "../assets/moods/workout.webp";
import { likedIds } from "./likes";
import type { StoredHistory } from "./listeningHistory";
import { isTauriEnvironment, type PlaylistDetails, type PlaylistTrack, type SearchResult } from "./search";

/** A mood card on Home. Its id is what the backend knows the mood by. */
export interface MoodTile {
  id: string;
  label: string;
  /** Shown behind the label; also what the tile looks like until it has a photo. */
  gradient: string;
  /** A bundled photo (imported asset URL). Never a remote URL. */
  photo?: string;
}

/** The one tile built from the listener's own plays instead of a YouTube Music mood. */
export const FOR_YOU = "for-you";

export const MOOD_TILES: MoodTile[] = [
  { id: FOR_YOU, label: "For you", gradient: "linear-gradient(135deg, #d71921 0%, #7a1f4f 55%, #1a1a36 100%)", photo: forYouPhoto },
  { id: "workout", label: "Gym", gradient: "linear-gradient(135deg, #ff7a18 0%, #b3261e 60%, #2a0f0f 100%)", photo: workoutPhoto },
  { id: "chill", label: "Chill", gradient: "linear-gradient(135deg, #2bb3a3 0%, #1c6e8c 55%, #0d2233 100%)", photo: chillPhoto },
  { id: "focus", label: "Focus", gradient: "linear-gradient(135deg, #5b6cff 0%, #3a2f8f 55%, #14122e 100%)", photo: focusPhoto },
  { id: "party", label: "Party", gradient: "linear-gradient(135deg, #ff3d9a 0%, #8a2be2 55%, #1d0b33 100%)", photo: partyPhoto },
  { id: "romance", label: "Romance", gradient: "linear-gradient(135deg, #ff6b81 0%, #a8324a 55%, #2b0d18 100%)", photo: romancePhoto },
  { id: "sad", label: "Sad", gradient: "linear-gradient(135deg, #6f8fb3 0%, #3b4f6b 55%, #10161f 100%)", photo: sadPhoto },
  { id: "sleep", label: "Sleep", gradient: "linear-gradient(135deg, #3c3f8f 0%, #1b1f4d 55%, #070818 100%)", photo: sleepPhoto },
];

/** A mix opens as a playlist page; its id is "mood:" + the tile id. */
const MOOD_ID_PREFIX = "mood:";
export const isMoodPlaylistId = (id: string) => id.startsWith(MOOD_ID_PREFIX);
export const moodTileForPlaylistId = (id: string): MoodTile | undefined =>
  isMoodPlaylistId(id) ? MOOD_TILES.find((tile) => tile.id === id.slice(MOOD_ID_PREFIX.length)) : undefined;

/** What the backend gets to know about the listener's taste. */
export interface TasteProfile {
  /** How much each artist is played, 0..1 (the most played artist is 1). */
  artists: Array<{ name: string; weight: number }>;
  likedIds: string[];
  /** Songs to push down in the mix. */
  avoidIds: string[];
}

export interface MoodMix {
  playlist: PlaylistDetails;
  /** The mood's own playlists on YouTube Music. */
  sources: SearchResult[];
}

const DAY_MS = 24 * 60 * 60 * 1000;
/** A play counts half as much after this many days. */
const HALF_LIFE_DAYS = 30;
/** A song in YouTube's history has no time on it; it counts as an old play. */
const YOUTUBE_PLAY_WEIGHT = 0.25;
const MAX_ARTISTS = 40;
const MAX_SEEDS = 5;

/** The listener's local date, "2026-12-09". A mix stays the same for that day. */
export function localDay(now = Date.now()): string {
  const d = new Date(now);
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

const mainArtist = (track: SearchResult) => (track.artists?.[0]?.name ?? track.artist ?? "").trim();

/**
 * Taste from the listening history: plays here count by how recent they are, songs in
 * YouTube's history count a little. `avoid` picks what the mix should push down: songs
 * heard in the last day ("recent"), or every song already heard ("all").
 */
export function buildTasteProfile(
  history: StoredHistory,
  liked: string[],
  now: number,
  avoid: "recent" | "all",
): TasteProfile {
  const weights = new Map<string, number>();
  const add = (track: SearchResult, weight: number) => {
    const name = mainArtist(track);
    if (name) weights.set(name, (weights.get(name) ?? 0) + weight);
  };
  for (const play of history.localPlays) {
    const ageDays = Math.max(0, now - play.playedAt) / DAY_MS;
    add(play.track, 0.5 ** (ageDays / HALF_LIFE_DAYS));
  }
  const youtubeTracks = history.youtube.flatMap((section) => section.items).filter((t) => t.videoId);
  for (const track of youtubeTracks) add(track, YOUTUBE_PLAY_WEIGHT);

  const top = Math.max(0, ...weights.values());
  const artists = [...weights]
    .map(([name, weight]) => ({ name, weight: Math.round((weight / top) * 1000) / 1000 }))
    .sort((a, b) => b.weight - a.weight || a.name.localeCompare(b.name))
    .slice(0, MAX_ARTISTS);

  const avoidIds =
    avoid === "all"
      ? [...history.localPlays.map((p) => p.track.videoId), ...youtubeTracks.map((t) => t.videoId)]
      : history.localPlays.filter((p) => now - p.playedAt < DAY_MS).map((p) => p.track.videoId);

  return { artists, likedIds: liked, avoidIds: [...new Set(avoidIds.filter(Boolean))] };
}

/**
 * The songs "For you" grows from: the latest played here, then the latest from YouTube's
 * history. (The history keeps each song once, at its last play, so there are no play counts.)
 */
export function forYouSeeds(history: StoredHistory): string[] {
  const seeds: string[] = [];
  for (const play of history.localPlays) {
    const id = play.track.videoId;
    if (id && !seeds.includes(id)) seeds.push(id);
  }
  for (const section of history.youtube) {
    for (const track of section.items) {
      if (track.videoId && !seeds.includes(track.videoId)) seeds.push(track.videoId);
    }
  }
  return seeds.slice(0, MAX_SEEDS);
}

/** "For you" needs something to go on. */
export const hasForYou = (history: StoredHistory) => forYouSeeds(history).length > 0;

function toPlaylist(tile: MoodTile, tracks: PlaylistTrack[]): PlaylistDetails {
  const forYou = tile.id === FOR_YOU;
  return {
    id: `${MOOD_ID_PREFIX}${tile.id}`,
    title: forYou ? "For you" : `${tile.label} mix`,
    description: forYou
      ? "New songs close to what you play. Refreshed every day."
      : `The songs YouTube Music's ${tile.label} playlists agree on, ordered for your taste. Refreshed every day.`,
    author: "Made for you",
    kind: "Mix",
    thumbnailUrl: tracks[0]?.thumbnailUrl ?? "",
    trackCount: "",
    tracks,
  };
}

/** Today's mixes, so reopening a tile is instant and the list doesn't change under the listener. */
const cache = new Map<string, MoodMix>();
/** Bumped when the account changes, so a mix still being built for the old one isn't kept. */
let accountEpoch = 0;

/** Forgets every mix: they were ordered for the account that just signed in or out. */
export function clearMoodMixes(): void {
  accountEpoch++;
  cache.clear();
}

/** Builds (or returns today's copy of) the mix behind a tile. Rejects when it can't be built. */
export async function getMoodMix(tile: MoodTile, history: StoredHistory, now = Date.now()): Promise<MoodMix> {
  if (!isTauriEnvironment()) throw new Error("Mood mixes need the desktop app.");
  const day = localDay(now);
  const key = `${tile.id}|${day}`;
  const cached = cache.get(key);
  if (cached) return cached;

  const forYou = tile.id === FOR_YOU;
  const epoch = accountEpoch;
  const taste = buildTasteProfile(history, likedIds(), now, forYou ? "all" : "recent");
  const raw = forYou
    ? await invoke<{ tracks: PlaylistTrack[]; sources: SearchResult[] }>("get_for_you_mix", {
        seeds: forYouSeeds(history),
        day,
        taste,
      })
    : await invoke<{ tracks: PlaylistTrack[]; sources: SearchResult[] }>("get_mood_mix", { mood: tile.id, day, taste });
  if (raw.tracks.length === 0) throw new Error("The mix came back empty.");

  const mix: MoodMix = { playlist: toPlaylist(tile, raw.tracks), sources: raw.sources };
  // Yesterday's mixes are never asked for again.
  for (const old of cache.keys()) if (!old.endsWith(`|${day}`)) cache.delete(old);
  if (epoch === accountEpoch) cache.set(key, mix);
  return mix;
}
