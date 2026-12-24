import type { DownloadedTrack, QualityTier } from "./downloads";
import { artistNames } from "./listeningStats";
import { isHiRes } from "./playbackSource";

/**
 * The Downloads page as a library: the downloaded songs with what the page needs to know
 * about each (Hi-Res or not, times played, credited artists), the totals for the header, the
 * quality and artist breakdowns, and the mixes ("Just added", "Most played", …).
 *
 * Everything on the page is a lens on one song list: a mix, an artist or a quality picks which
 * songs the list shows; search and sorting narrow and order them. Plain data in, plain data
 * out, so the rules are tested without the app.
 */

const DAY_MS = 86_400_000;

/** "Just added" and "added this week" look this many days back. */
export const RECENT_DAYS = 7;
/** "Just added" shows the newest this many when little was added this week. */
export const RECENT_FALLBACK = 12;
/** A mix needs at least this many songs to be offered. */
export const MIX_MIN = 3;
/** "Most played" holds at most this many songs. */
export const TOP_MAX = 25;
/** "Rediscover" is for songs last played at least this many days ago. */
export const REDISCOVER_DAYS = 30;

/** Times played and the last play (ms since 1970), from the listening stats. */
export interface PlayTally {
  plays: number;
  last: number;
}

/** A downloaded song with what the page shows and sorts by. */
export interface LibraryTrack extends DownloadedTrack {
  /** Above CD quality, by the rule the player's Hi-Res tag uses. */
  hiRes: boolean;
  /** Times played (0 when never). */
  plays: number;
  /** When it was last played (ms since 1970), or 0. */
  lastPlayed: number;
  /** Every credited artist. */
  artists: string[];
  /** The first credited artist: what "sort by artist" groups on. */
  mainArtist: string;
}

/** Which songs the list shows. */
export type Lens =
  | { kind: "all" }
  | { kind: "recent" }
  | { kind: "top" }
  | { kind: "fresh" }
  | { kind: "rediscover" }
  | { kind: "quality"; tier: QualityTier }
  | { kind: "artist"; name: string };

/** A ready-made set of songs to play, shown as a tile. */
export interface Mix {
  id: string;
  lens: Lens;
  title: string;
  /** A few words on what is in it. */
  hint: string;
  tracks: LibraryTrack[];
  /** Total length of its songs whose length is known. */
  durationMs: number;
}

export interface QualityShare {
  tier: QualityTier;
  label: string;
  count: number;
  bytes: number;
  /** Its part of all songs, 0..1. */
  share: number;
}

export interface ArtistGroup {
  name: string;
  count: number;
  bytes: number;
  /** The newest download with this artist (seconds since 1970). */
  latest: number;
}

export interface LibraryTotals {
  count: number;
  bytes: number;
  /** Total length of the songs whose length is known. */
  durationMs: number;
  /** Songs with no known length (left out of durationMs). */
  unknownDurations: number;
  artists: number;
  hiRes: number;
  addedThisWeek: number;
  /** Songs played at least once. */
  played: number;
}

export interface Library {
  /** Every downloaded song, newest download first. */
  tracks: LibraryTrack[];
  totals: LibraryTotals;
  /** Hi-Res, Lossless, Standard, leaving out the ones with no songs. */
  quality: QualityShare[];
  /** The highest bit depth and sample rate among the files, when any is known. */
  bestSpec: { sampleRate: number; bitDepth: number } | null;
  /** Artists with the most songs first. */
  artists: ArtistGroup[];
  mixes: Mix[];
  /** The biggest file. */
  largest: LibraryTrack | null;
}

export const ALL_SONGS: Lens = { kind: "all" };

function bytesOf(track: DownloadedTrack): number {
  return Number.isFinite(track.fileBytes) && track.fileBytes > 0 ? track.fileBytes : 0;
}

function lengthOf(track: DownloadedTrack): number {
  return track.durationMs && track.durationMs > 0 ? track.durationMs : 0;
}

function totalLength(tracks: LibraryTrack[]): number {
  return tracks.reduce((sum, t) => sum + lengthOf(t), 0);
}

const collator = new Intl.Collator(undefined, { sensitivity: "base", numeric: true });

function byNewest(a: LibraryTrack, b: LibraryTrack): number {
  return b.downloadedAtUnix - a.downloadedAtUnix || collator.compare(a.title, b.title);
}

/** Every credited artist of a credit line ("A, B & C"), or "Unknown artist". */
export function creditedArtists(artist: string): string[] {
  const names = artistNames({ videoId: "", title: "", artist, thumbnailUrl: "" });
  return names.length > 0 ? names : ["Unknown artist"];
}

/**
 * The tier a song counts as on this page: Hi-Res only when the file's own numbers are above
 * CD quality (so the page and the player's Hi-Res tag always agree), Standard as stored, and
 * Lossless otherwise.
 */
export function tierOf(track: Pick<LibraryTrack, "hiRes" | "quality">): QualityTier {
  if (track.hiRes) return "hi_res_lossless";
  return track.quality === "standard" ? "standard" : "lossless";
}

export function tierName(tier: QualityTier): string {
  switch (tier) {
    case "hi_res_lossless":
      return "Hi-Res";
    case "lossless":
      return "Lossless";
    case "standard":
      return "Standard";
  }
}

/** A stable name for a lens (mix ids, React keys, "is this one selected"). */
export function lensId(lens: Lens): string {
  switch (lens.kind) {
    case "quality":
      return `quality:${lens.tier}`;
    case "artist":
      return `artist:${lens.name.trim().toLowerCase()}`;
    default:
      return lens.kind;
  }
}

export function sameLens(a: Lens, b: Lens): boolean {
  return lensId(a) === lensId(b);
}

export function lensTitle(lens: Lens): string {
  switch (lens.kind) {
    case "all":
      return "All songs";
    case "recent":
      return "Just added";
    case "top":
      return "Most played";
    case "fresh":
      return "Not played yet";
    case "rediscover":
      return "Rediscover";
    case "quality":
      return tierName(lens.tier);
    case "artist":
      return lens.name;
  }
}

function mix(lens: Lens, hint: string, tracks: LibraryTrack[]): Mix {
  return { id: lensId(lens), lens, title: lensTitle(lens), hint, tracks, durationMs: totalLength(tracks) };
}

/**
 * The mixes offered as tiles, in this order:
 * 1. All songs, always.
 * 2. Just added: downloaded in the last week; when that is fewer than MIX_MIN or it is every
 *    song, the newest RECENT_FALLBACK instead.
 * 3. Most played: songs with at least one play, most plays first, at most TOP_MAX.
 * 4. Not played yet.
 * 5. Rediscover: played before, but not in the last REDISCOVER_DAYS; longest ago first.
 * 6. Hi-Res.
 * Each needs MIX_MIN songs, and (except Most played, whose order is its point) must leave
 * some songs out: a mix that is just "all songs" again is not offered.
 */
function buildMixes(tracks: LibraryTrack[], now: number): Mix[] {
  const total = tracks.length;
  const out: Mix[] = [mix(ALL_SONGS, "Everything, newest first", tracks)];
  const offer = (candidate: Mix, mayHoldAll = false) => {
    if (candidate.tracks.length < MIX_MIN) return;
    if (!mayHoldAll && candidate.tracks.length >= total) return;
    out.push(candidate);
  };

  const weekAgo = now - RECENT_DAYS * DAY_MS;
  const thisWeek = tracks.filter((t) => t.downloadedAtUnix * 1000 >= weekAgo);
  offer(
    thisWeek.length >= MIX_MIN && thisWeek.length < total
      ? mix({ kind: "recent" }, "Downloaded this week", thisWeek)
      : mix({ kind: "recent" }, "Your newest downloads", tracks.slice(0, RECENT_FALLBACK)),
  );

  const played = tracks.filter((t) => t.plays > 0);
  offer(
    mix(
      { kind: "top" },
      "Your favourites",
      [...played].sort((a, b) => b.plays - a.plays || b.lastPlayed - a.lastPlayed || byNewest(a, b)).slice(0, TOP_MAX),
    ),
    true,
  );

  offer(mix({ kind: "fresh" }, "Still unheard", tracks.filter((t) => t.plays === 0)));

  const longAgo = now - REDISCOVER_DAYS * DAY_MS;
  offer(
    mix(
      { kind: "rediscover" },
      "Not played in a month",
      played.filter((t) => t.lastPlayed > 0 && t.lastPlayed < longAgo).sort((a, b) => a.lastPlayed - b.lastPlayed),
    ),
  );

  offer(mix({ kind: "quality", tier: "hi_res_lossless" }, "Above CD quality", tracks.filter((t) => t.hiRes)));
  return out;
}

const TIERS: QualityTier[] = ["hi_res_lossless", "lossless", "standard"];

/** The library for the downloaded songs; `plays` is keyed by track id. */
export function buildLibrary(
  saved: DownloadedTrack[],
  plays: Record<string, PlayTally> = {},
  now = Date.now(),
): Library {
  const tracks: LibraryTrack[] = saved
    .map((t) => {
      const tally = Object.prototype.hasOwnProperty.call(plays, t.trackId) ? plays[t.trackId] : undefined;
      const artists = creditedArtists(t.artist);
      return {
        ...t,
        hiRes: isHiRes(t.sampleRate, t.bitDepth),
        plays: tally && tally.plays > 0 ? tally.plays : 0,
        lastPlayed: tally && tally.last > 0 ? tally.last : 0,
        artists,
        mainArtist: artists[0],
      };
    })
    .sort(byNewest);

  const weekAgo = now - RECENT_DAYS * DAY_MS;
  const totals: LibraryTotals = {
    count: tracks.length,
    bytes: 0,
    durationMs: 0,
    unknownDurations: 0,
    artists: 0,
    hiRes: 0,
    addedThisWeek: 0,
    played: 0,
  };
  const tierCount = new Map<QualityTier, { count: number; bytes: number }>();
  const artistMap = new Map<string, ArtistGroup>();
  let bestSpec: Library["bestSpec"] = null;
  let largest: LibraryTrack | null = null;

  for (const t of tracks) {
    const bytes = bytesOf(t);
    totals.bytes += bytes;
    const length = lengthOf(t);
    if (length > 0) totals.durationMs += length;
    else totals.unknownDurations += 1;
    if (t.hiRes) totals.hiRes += 1;
    if (t.downloadedAtUnix * 1000 >= weekAgo) totals.addedThisWeek += 1;
    if (t.plays > 0) totals.played += 1;

    const tier = tierOf(t);
    const tally = tierCount.get(tier) ?? { count: 0, bytes: 0 };
    tally.count += 1;
    tally.bytes += bytes;
    tierCount.set(tier, tally);

    for (const name of t.artists) {
      const key = name.toLowerCase();
      const group = artistMap.get(key) ?? { name, count: 0, bytes: 0, latest: 0 };
      group.count += 1;
      group.bytes += bytes;
      group.latest = Math.max(group.latest, t.downloadedAtUnix);
      artistMap.set(key, group);
    }

    if (t.sampleRate && t.bitDepth) {
      if (
        !bestSpec ||
        t.bitDepth > bestSpec.bitDepth ||
        (t.bitDepth === bestSpec.bitDepth && t.sampleRate > bestSpec.sampleRate)
      ) {
        bestSpec = { sampleRate: t.sampleRate, bitDepth: t.bitDepth };
      }
    }
    if (!largest || bytes > bytesOf(largest)) largest = t;
  }

  const artists = [...artistMap.values()].sort(
    (a, b) => b.count - a.count || b.latest - a.latest || collator.compare(a.name, b.name),
  );
  totals.artists = artists.length;

  const quality: QualityShare[] = TIERS.flatMap((tier) => {
    const tally = tierCount.get(tier);
    if (!tally) return [];
    return [{ tier, label: tierName(tier), count: tally.count, bytes: tally.bytes, share: tally.count / tracks.length }];
  });

  return { tracks, totals, quality, bestSpec, artists, mixes: buildMixes(tracks, now), largest };
}

/** The songs a lens shows. A mix that is no longer offered shows every song. */
export function lensTracks(library: Library, lens: Lens): LibraryTrack[] {
  switch (lens.kind) {
    case "quality":
      return library.tracks.filter((t) => tierOf(t) === lens.tier);
    case "artist": {
      const key = lens.name.trim().toLowerCase();
      return library.tracks.filter((t) => t.artists.some((name) => name.toLowerCase() === key));
    }
    default:
      return library.mixes.find((m) => m.lens.kind === lens.kind)?.tracks ?? library.tracks;
  }
}

/** Whether a lens still has something of its own to show (else the page goes back to All songs). */
export function lensAvailable(library: Library, lens: Lens): boolean {
  switch (lens.kind) {
    case "all":
      return true;
    case "quality":
    case "artist":
      return lensTracks(library, lens).length > 0;
    default:
      return library.mixes.some((m) => m.lens.kind === lens.kind);
  }
}

/** Lower-cased with accents dropped, so "beyonce" finds "Beyoncé". */
function fold(text: string): string {
  return text.normalize("NFD").replace(/\p{M}+/gu, "").toLowerCase();
}

/** Each song's searchable words, folded once and kept while the song is around. */
const searchText = new WeakMap<LibraryTrack, string>();

function searchable(track: LibraryTrack): string {
  let text = searchText.get(track);
  if (text === undefined) {
    text = fold(`${track.title} ${track.artist} ${track.album ?? ""}`);
    searchText.set(track, text);
  }
  return text;
}

/** Songs whose title, artist or album holds every word of the query (case and accents ignored). */
export function searchTracks(tracks: LibraryTrack[], query: string): LibraryTrack[] {
  const words = fold(query).split(/\s+/).filter(Boolean);
  if (words.length === 0) return tracks;
  return tracks.filter((t) => {
    const text = searchable(t);
    return words.every((word) => text.includes(word));
  });
}

export type SortKey = "added" | "title" | "artist" | "size" | "length" | "plays" | "unplayed";

export const SORT_CHOICES: { value: SortKey; label: string }[] = [
  { value: "added", label: "Newest" },
  { value: "title", label: "Title" },
  { value: "artist", label: "Artist" },
  { value: "plays", label: "Most played" },
  { value: "unplayed", label: "Longest unplayed" },
  { value: "length", label: "Longest" },
  { value: "size", label: "Largest" },
];

/** The order a lens opens in: a mix whose order is its point keeps it, the rest are newest first. */
export function defaultSort(lens: Lens): SortKey {
  if (lens.kind === "top") return "plays";
  if (lens.kind === "rediscover") return "unplayed";
  return "added";
}

/** A sorted copy. */
export function sortTracks(tracks: LibraryTrack[], key: SortKey): LibraryTrack[] {
  const out = [...tracks];
  switch (key) {
    case "added":
      return out.sort(byNewest);
    case "title":
      return out.sort((a, b) => collator.compare(a.title, b.title) || byNewest(a, b));
    case "artist":
      return out.sort(
        (a, b) => collator.compare(a.mainArtist, b.mainArtist) || collator.compare(a.title, b.title) || byNewest(a, b),
      );
    case "size":
      return out.sort((a, b) => bytesOf(b) - bytesOf(a) || byNewest(a, b));
    case "length":
      return out.sort((a, b) => lengthOf(b) - lengthOf(a) || byNewest(a, b));
    case "plays":
      return out.sort((a, b) => b.plays - a.plays || b.lastPlayed - a.lastPlayed || byNewest(a, b));
    case "unplayed":
      // Never played first, then the ones played longest ago.
      return out.sort((a, b) => a.lastPlayed - b.lastPlayed || byNewest(a, b));
  }
}

export interface TrackGroup {
  key: string;
  /** The heading above the group; "" for a list with no headings. */
  label: string;
  tracks: LibraryTrack[];
}

function startOfDay(ms: number): number {
  const d = new Date(ms);
  d.setHours(0, 0, 0, 0);
  return d.getTime();
}

/** Which "added" heading a download falls under. */
function addedBucket(unixSeconds: number, now: number): { key: string; label: string } {
  const today = startOfDay(now);
  const at = unixSeconds * 1000;
  if (at >= today) return { key: "today", label: "Today" };
  if (at >= today - DAY_MS) return { key: "yesterday", label: "Yesterday" };
  if (at >= today - 6 * DAY_MS) return { key: "week", label: "Last 7 days" };
  if (at >= today - 29 * DAY_MS) return { key: "month", label: "Last 30 days" };
  return { key: "earlier", label: "Earlier" };
}

/**
 * Splits an already sorted list under headings: by when it was added for "Newest" (Today,
 * Yesterday, Last 7 days, Last 30 days, Earlier), by first artist for "Artist". Other orders
 * are one group with no heading. Neighbours with the same heading share a group, so the order
 * given is kept. Artist names the sort treats as one ("Beyonce", "Beyoncé") share a group,
 * so a heading never comes twice.
 */
export function groupTracks(tracks: LibraryTrack[], key: SortKey, now = Date.now()): TrackGroup[] {
  if (key !== "added" && key !== "artist") {
    return tracks.length > 0 ? [{ key: "all", label: "", tracks }] : [];
  }
  const groups: TrackGroup[] = [];
  for (const t of tracks) {
    const head =
      key === "added"
        ? addedBucket(t.downloadedAtUnix, now)
        : { key: `artist:${t.mainArtist.toLowerCase()}`, label: t.mainArtist };
    const last = groups[groups.length - 1];
    const same =
      last !== undefined && (key === "added" ? last.key === head.key : collator.compare(last.label, head.label) === 0);
    if (same) last.tracks.push(t);
    else groups.push({ key: head.key, label: head.label, tracks: [t] });
  }
  return groups;
}

/**
 * Splits a meter of `cells` cells between parts by their sizes: every part above zero gets at
 * least one cell, the rest go by size (largest remainders first), and the cells always add up
 * to `cells` when there are that many to give.
 */
export function meterCells(sizes: number[], cells: number): number[] {
  const live = sizes.map((size) => (Number.isFinite(size) && size > 0 ? size : 0));
  const total = live.reduce((sum, size) => sum + size, 0);
  const parts = live.filter((size) => size > 0).length;
  if (total <= 0 || cells < parts) return live.map(() => 0);
  const exact = live.map((size) => (size / total) * cells);
  const out = exact.map((value, i) => (live[i] > 0 ? Math.max(1, Math.floor(value)) : 0));
  let left = cells - out.reduce((sum, n) => sum + n, 0);
  const byRemainder = exact
    .map((value, i) => ({ i, rest: value - Math.floor(value) }))
    .filter(({ i }) => live[i] > 0)
    .sort((a, b) => b.rest - a.rest || live[b.i] - live[a.i]);
  for (let k = 0; left > 0; k += 1, left -= 1) out[byRemainder[k % byRemainder.length].i] += 1;
  // The one-cell minimum can overshoot: take the extra back from the biggest parts.
  while (left < 0) {
    const biggest = out.indexOf(Math.max(...out));
    out[biggest] -= 1;
    left += 1;
  }
  return out;
}

/** A song's length as "3:45" (or "1:02:07"); "" when unknown. */
export function formatLength(ms: number | null | undefined): string {
  if (!ms || ms <= 0) return "";
  const total = Math.round(ms / 1000);
  const hours = Math.floor(total / 3600);
  const minutes = Math.floor((total % 3600) / 60);
  const seconds = String(total % 60).padStart(2, "0");
  return hours > 0 ? `${hours}:${String(minutes).padStart(2, "0")}:${seconds}` : `${minutes}:${seconds}`;
}

/** A length in pieces for big numbers: 9 h 12 min is [{9, h}, {12, min}]; under an hour, only minutes. */
export function timeParts(ms: number): { value: string; unit: string }[] {
  const minutes = Math.max(0, Math.round(ms / 60_000));
  const hours = Math.floor(minutes / 60);
  if (hours === 0) return [{ value: String(minutes), unit: "min" }];
  const rest = minutes % 60;
  return rest === 0
    ? [{ value: String(hours), unit: "h" }]
    : [
        { value: String(hours), unit: "h" },
        { value: String(rest), unit: "min" },
      ];
}

/** "48 min", "9 h 12 min". */
export function formatTotalTime(ms: number): string {
  return timeParts(ms)
    .map((part) => `${part.value} ${part.unit}`)
    .join(" ");
}

/** A size as a number and its unit, for big numbers: 4.21 GB, 812 MB, 96.4 MB. */
export function sizeParts(bytes: number): { value: string; unit: string } {
  if (!Number.isFinite(bytes) || bytes <= 0) return { value: "0", unit: "MB" };
  const mb = bytes / (1024 * 1024);
  if (mb < 1) return { value: String(Math.max(1, Math.round(bytes / 1024))), unit: "KB" };
  if (mb < 100) return { value: mb.toFixed(1), unit: "MB" };
  if (mb < 1024) return { value: String(Math.round(mb)), unit: "MB" };
  const gb = mb / 1024;
  return { value: gb < 10 ? gb.toFixed(2) : gb.toFixed(1), unit: "GB" };
}

/** "4.21 GB". */
export function formatSize(bytes: number): string {
  const { value, unit } = sizeParts(bytes);
  return `${value} ${unit}`;
}

/** When a song was downloaded, in a few words: Today, Yesterday, 3 days ago, 12 Dec, 12 Dec 2025. */
export function addedLabel(unixSeconds: number, now = Date.now()): string {
  if (!unixSeconds) return "";
  const days = Math.round((startOfDay(now) - startOfDay(unixSeconds * 1000)) / DAY_MS);
  if (days <= 0) return "Today";
  if (days === 1) return "Yesterday";
  if (days < 7) return `${days} days ago`;
  const date = new Date(unixSeconds * 1000);
  const sameYear = date.getFullYear() === new Date(now).getFullYear();
  return date.toLocaleDateString(
    undefined,
    sameYear ? { day: "numeric", month: "short" } : { day: "numeric", month: "short", year: "numeric" },
  );
}

/** When a song was last played: "Played 3 days ago", "Played 2 Nov", or "Not played". */
export function playedLabel(lastPlayedMs: number, now = Date.now()): string {
  if (!(lastPlayedMs > 0)) return "Not played";
  const when = addedLabel(Math.floor(lastPlayedMs / 1000), now);
  return `Played ${when === "Today" || when === "Yesterday" ? when.toLowerCase() : when}`;
}

/** The play counts the library needs, picked out of the listening stats' songs. */
export function playTallies(
  statTracks: Record<string, { p: number; last: number }>,
  trackIds: string[],
): Record<string, PlayTally> {
  const out: Record<string, PlayTally> = {};
  for (const id of trackIds) {
    if (!Object.prototype.hasOwnProperty.call(statTracks, id)) continue;
    const entry = statTracks[id];
    if (entry && entry.p > 0) out[id] = { plays: entry.p, last: entry.last };
  }
  return out;
}
