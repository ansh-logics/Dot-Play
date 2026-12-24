import { useSyncExternalStore } from "react";

/**
 * Listening stats, kept on this device: real listening time (only while a song is actually
 * playing; pauses, skips and seeks don't count) per day, per song and per artist, plus plays
 * (a song counts as played after 30 seconds of listening). The rules here are plain functions
 * over a plain object, so the phone app can store and read the same shape.
 *
 * Before this was added nothing measured time, so stats can also show an estimate from the
 * listening history (plays x an average song length), always labelled as an estimate.
 */

export interface StatTrack {
  videoId: string;
  title: string;
  artist: string;
  thumbnailUrl: string;
  artists?: { name: string }[];
}

interface Tally {
  /** Seconds listened. */
  s: number;
  /** Plays. */
  p: number;
}

export interface ListeningStats {
  version: 1;
  /** When tracking began (ms). */
  since: number;
  /** By local day, "YYYY-MM-DD". */
  days: Record<string, Tally>;
  tracks: Record<string, Tally & { t: string; a: string; img: string; last: number }>;
  artists: Record<string, Tally>;
}

/** A song counts as played after this much listening. */
export const PLAY_AFTER_SECONDS = 30;
/** An average song, for estimating time before tracking began. */
export const AVERAGE_SONG_SECONDS = 210;
const MAX_TRACKS = 500;
const MAX_ARTISTS = 300;
const KEEP_DAYS = 400;

export function emptyStats(now = Date.now()): ListeningStats {
  return { version: 1, since: now, days: {}, tracks: {}, artists: {} };
}

/** The local calendar day of a time, as "YYYY-MM-DD". */
export function dayKey(ms: number): string {
  const d = new Date(ms);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}

/** Every credited artist's name: the structured list when known, else the credit line split. */
export function artistNames(track: StatTrack): string[] {
  const fromRefs = (track.artists ?? []).map((a) => a.name.trim()).filter(Boolean);
  if (fromRefs.length) return [...new Set(fromRefs)];
  return [
    ...new Set(
      track.artist
        .split(/\s*(?:,|&|\s+x\s+|\s+feat\.?\s+|\s+ft\.?\s+)\s*/i)
        .map((n) => n.trim())
        .filter(Boolean),
    ),
  ];
}

/**
 * The `max` entries with the most listening. The ones just added to (`keep`) always stay:
 * a new song starts with a few seconds, and would otherwise be dropped before it could
 * ever build up.
 */
function keepBiggest<T extends Tally>(map: Record<string, T>, max: number, keep: string[]): Record<string, T> {
  const keys = Object.keys(map);
  if (keys.length <= max) return map;
  const held = new Set(keep.filter((k) => Object.prototype.hasOwnProperty.call(map, k)));
  const rest = keys
    .filter((k) => !held.has(k))
    .sort((a, b) => map[b].s - map[a].s)
    .slice(0, Math.max(0, max - held.size));
  return Object.fromEntries([...held, ...rest].map((k) => [k, map[k]]));
}

function keepRecentDays(days: Record<string, Tally>, now: number): Record<string, Tally> {
  const oldest = dayKey(now - KEEP_DAYS * 86_400_000);
  return Object.fromEntries(Object.entries(days).filter(([k]) => k >= oldest));
}

function bump(stats: ListeningStats, track: StatTrack, seconds: number, plays: number, now: number): ListeningStats {
  const day = dayKey(now);
  const days = { ...stats.days, [day]: { s: (stats.days[day]?.s ?? 0) + seconds, p: (stats.days[day]?.p ?? 0) + plays } };
  const prev = stats.tracks[track.videoId];
  const tracks = {
    ...stats.tracks,
    [track.videoId]: {
      s: (prev?.s ?? 0) + seconds,
      p: (prev?.p ?? 0) + plays,
      t: track.title,
      a: track.artist,
      img: track.thumbnailUrl || prev?.img || "",
      last: now,
    },
  };
  const artists = { ...stats.artists };
  const names = artistNames(track);
  for (const name of names) {
    artists[name] = { s: (artists[name]?.s ?? 0) + seconds, p: (artists[name]?.p ?? 0) + plays };
  }
  return {
    ...stats,
    days: keepRecentDays(days, now),
    tracks: keepBiggest(tracks, MAX_TRACKS, [track.videoId]),
    artists: keepBiggest(artists, MAX_ARTISTS, names),
  };
}

/** Adds seconds of real listening to a song (and its day and artists). */
export function addListening(stats: ListeningStats, track: StatTrack, seconds: number, now = Date.now()): ListeningStats {
  if (!(seconds > 0) || !track.videoId) return stats;
  return bump(stats, track, seconds, 0, now);
}

/** Counts one play of a song. */
export function addPlay(stats: ListeningStats, track: StatTrack, now = Date.now()): ListeningStats {
  if (!track.videoId) return stats;
  return bump(stats, track, 0, 1, now);
}

export interface DayBar {
  key: string;
  /** Short weekday, e.g. "Mon". */
  label: string;
  seconds: number;
  isToday: boolean;
}

export interface StatsSummary {
  totalSeconds: number;
  totalPlays: number;
  todaySeconds: number;
  weekSeconds: number;
  monthSeconds: number;
  /** The last `days` days, oldest first, ending today. */
  recent: DayBar[];
  /** Days in a row with listening, ending today (or yesterday, if nothing yet today). */
  streak: number;
  topTracks: { videoId: string; title: string; artist: string; thumbnailUrl: string; seconds: number; plays: number }[];
  topArtists: { name: string; seconds: number; plays: number }[];
}

export function summarize(stats: ListeningStats, now = Date.now(), days = 14): StatsSummary {
  const dayEntries = Object.entries(stats.days);
  const totalSeconds = dayEntries.reduce((sum, [, t]) => sum + t.s, 0);
  const totalPlays = dayEntries.reduce((sum, [, t]) => sum + t.p, 0);
  const secondsOn = (ms: number) => stats.days[dayKey(ms)]?.s ?? 0;
  const today = dayKey(now);
  const monthPrefix = today.slice(0, 7);

  let weekSeconds = 0;
  for (let i = 0; i < 7; i++) weekSeconds += secondsOn(now - i * 86_400_000);
  const monthSeconds = dayEntries.filter(([k]) => k.startsWith(monthPrefix)).reduce((sum, [, t]) => sum + t.s, 0);

  const recent: DayBar[] = [];
  for (let i = days - 1; i >= 0; i--) {
    const ms = now - i * 86_400_000;
    recent.push({
      key: dayKey(ms),
      label: new Date(ms).toLocaleDateString(undefined, { weekday: "short" }),
      seconds: secondsOn(ms),
      isToday: i === 0,
    });
  }

  // Today without listening yet doesn't break the streak: count back from yesterday then.
  let streak = 0;
  const start = secondsOn(now) > 0 ? 0 : 1;
  while (secondsOn(now - (start + streak) * 86_400_000) > 0) streak++;

  const topTracks = Object.entries(stats.tracks)
    .sort(([, a], [, b]) => b.s - a.s)
    .slice(0, 5)
    .map(([videoId, t]) => ({ videoId, title: t.t, artist: t.a, thumbnailUrl: t.img, seconds: t.s, plays: t.p }));
  const topArtists = Object.entries(stats.artists)
    .sort(([, a], [, b]) => b.s - a.s)
    .slice(0, 5)
    .map(([name, t]) => ({ name, seconds: t.s, plays: t.p }));

  return { totalSeconds, totalPlays, todaySeconds: secondsOn(now), weekSeconds, monthSeconds, recent, streak, topTracks, topArtists };
}

/** Listening before tracking began, estimated from how many songs the history holds. */
export function estimateFromHistory(playCount: number): number {
  return Math.max(0, playCount) * AVERAGE_SONG_SECONDS;
}

/** Minutes, rounded, for display ("1,284"). */
export function formatMinutes(seconds: number): string {
  return Math.round(seconds / 60).toLocaleString();
}

// ---------- Storage (this device) ----------

const STORAGE_KEY = "dot_listening_stats_v1";

function isStats(v: unknown): v is ListeningStats {
  const s = v as ListeningStats;
  return Boolean(s) && s.version === 1 && typeof s.since === "number" && typeof s.days === "object" && typeof s.tracks === "object" && typeof s.artists === "object";
}

export function loadStats(): ListeningStats {
  try {
    const parsed: unknown = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? "null");
    return isStats(parsed) ? parsed : emptyStats();
  } catch {
    return emptyStats();
  }
}

let current: ListeningStats | null = null;
const listeners = new Set<() => void>();

export function getStats(): ListeningStats {
  current ??= loadStats();
  return current;
}

/** Applies a change, saves it and tells the Stats page. */
export function updateStats(change: (stats: ListeningStats) => ListeningStats): void {
  const next = change(getStats());
  if (next === current) return;
  current = next;
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(next));
  } catch {
    // storage full or unavailable: the numbers last until the app closes
  }
  listeners.forEach((fn) => fn());
}

export function subscribeStats(listener: () => void): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

/** The stats, kept up to date. */
export function useListeningStats(): ListeningStats {
  return useSyncExternalStore(subscribeStats, getStats, getStats);
}

/** Forgets the in-memory copy (tests). */
export function resetStatsMemory(): void {
  current = null;
}

// ---------- Before tracking: an estimate from the listening history ----------

const MONTH_NAMES = ["january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december"];

/**
 * A rough date for a history shelf ("Today", "Yesterday", "This week", "Last week", "March",
 * "March 2025"), or null for a title it can't read.
 */
export function shelfDate(title: string, now = Date.now()): number | null {
  const t = title.trim().toLowerCase();
  if (t === "today") return now;
  if (t === "yesterday") return now - 86_400_000;
  if (t === "this week") return now - 3 * 86_400_000;
  if (t === "last week") return now - 10 * 86_400_000;
  const m = /^([a-z]+)(?:\s+(\d{4}))?$/.exec(t);
  const month = m ? MONTH_NAMES.indexOf(m[1]) : -1;
  if (!m || month === -1) return null;
  const current = new Date(now);
  let year = m[2] ? Number(m[2]) : current.getFullYear();
  if (!m[2] && month > current.getMonth()) year -= 1;
  // Mid-month, but never inside the last two weeks (those have their own shelves).
  return Math.min(new Date(year, month, 15, 12).getTime(), now - 15 * 86_400_000);
}

export interface HistoryShelf {
  title: string;
  items: StatTrack[];
}

/**
 * The listening history as stats: each song once, as one play of an average song's length,
 * on its shelf's date. Shelves from the day tracking began onward are left out, so nothing is
 * counted twice.
 */
export function historyEstimate(shelves: HistoryShelf[], since: number, now = Date.now()): ListeningStats {
  let est = emptyStats(since);
  const seen = new Set<string>();
  const sinceDay = dayKey(since);
  for (const shelf of shelves) {
    const at = shelfDate(shelf.title, now);
    if (at === null || dayKey(at) >= sinceDay) continue;
    for (const item of shelf.items) {
      if (!item.videoId || seen.has(item.videoId)) continue;
      seen.add(item.videoId);
      est = addPlay(addListening(est, item, AVERAGE_SONG_SECONDS, at), item, at);
      est.since = Math.min(est.since, at);
    }
  }
  return est;
}

/** Two sets of stats added together (measured + estimated). */
export function mergeStats(a: ListeningStats, b: ListeningStats): ListeningStats {
  const add = <T extends Tally>(x: Record<string, T>, y: Record<string, T>): Record<string, T> => {
    const out: Record<string, T> = { ...x };
    for (const [k, v] of Object.entries(y)) out[k] = out[k] ? { ...out[k], ...v, s: out[k].s + v.s, p: out[k].p + v.p } : v;
    return out;
  };
  return { version: 1, since: Math.min(a.since, b.since), days: add(a.days, b.days), tracks: add(a.tracks, b.tracks), artists: add(a.artists, b.artists) };
}
