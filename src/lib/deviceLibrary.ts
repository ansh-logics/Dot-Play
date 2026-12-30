import { UNKNOWN_ARTIST } from "./deviceId"
import { artistNames } from "./listeningStats"

/**
 * The songs in the listener's own folders, arranged: by folder, title, album and artist, with
 * search, and what plays next when a queue runs out. Plain data in, plain data out.
 */

/** A song file as the app's backend reads it (device_library.rs). */
export interface DeviceSong {
  /** "device:…", the same for the same file from scan to scan. */
  id: string
  path: string
  /** The folder the file is in. */
  folder: string
  title: string
  artist: string | null
  album: string | null
  albumArtist: string | null
  track: number | null
  disc: number | null
  year: number | null
  durationMs: number | null
  sampleRate: number | null
  bitDepth: number | null
  /** "FLAC", "MP3", … */
  format: string
  bytes: number
  /** Seconds since 1970. */
  added: number
  /** A picture file, or null. */
  cover: string | null
}

export interface DeviceFolder {
  path: string
  name: string
  /** False: a disk that isn't connected, or a folder that is gone or may not be read. */
  available: boolean
  wholeComputer: boolean
}

/** A set of songs with a name: a folder, an album or an artist. */
export interface SongGroup {
  key: string
  name: string
  /** A second line: the folder it lies in, or the album's artist. */
  hint: string
  songs: DeviceSong[]
  durationMs: number
}

const collator = new Intl.Collator(undefined, { sensitivity: "base", numeric: true })

/** Lower case, no accents: "Beyoncé" is found by "beyonce". */
export function fold(text: string): string {
  return text.normalize("NFD").replace(/\p{M}+/gu, (mark) => (/[\u0300-\u036f]/.test(mark) ? "" : mark)).toLowerCase()
}

/** Compares names as a listener would: no "The", and names that start with a sign or number last. */
export function compareNames(a: string, b: string): number {
  const [x, y] = [sortName(a), sortName(b)]
  const [letterX, letterY] = [/^\p{L}/u.test(x), /^\p{L}/u.test(y)]
  if (letterX !== letterY) return letterX ? -1 : 1
  return collator.compare(x, y)
}

function sortName(name: string): string {
  const plain = name.trim().replace(/^["'“‘([{.\s]+/u, "")
  return plain.replace(/^the\s+(?=\S)/i, "") || name
}

export const artistOf = (song: DeviceSong): string => song.artist ?? UNKNOWN_ARTIST

function lengthOf(songs: DeviceSong[]): number {
  return songs.reduce((sum, song) => sum + (song.durationMs ?? 0), 0)
}

/** The parts of a path, whichever way its slashes lean. */
const partsOf = (path: string): string[] => path.split(/[\\/]+/).filter(Boolean)

const byPath = (a: DeviceSong, b: DeviceSong) => collator.compare(a.path, b.path)
const byTitle = (a: DeviceSong, b: DeviceSong) => compareNames(a.title, b.title) || byPath(a, b)
const byNewest = (a: DeviceSong, b: DeviceSong) => b.added - a.added || byTitle(a, b)
/** The order on the record; songs without a number after the ones with. */
const byTrack = (a: DeviceSong, b: DeviceSong) =>
  (a.disc ?? 1) - (b.disc ?? 1) || (a.track ?? 1e6) - (b.track ?? 1e6) || byPath(a, b)

export type SongOrder = "title" | "newest" | "artist"

export function sortSongs(songs: DeviceSong[], order: SongOrder): DeviceSong[] {
  if (order === "newest") return [...songs].sort(byNewest)
  if (order === "artist") return [...songs].sort((a, b) => compareNames(artistOf(a), artistOf(b)) || byTitle(a, b))
  return [...songs].sort(byTitle)
}

function collect(songs: DeviceSong[], keysOf: (song: DeviceSong) => string[]): Map<string, DeviceSong[]> {
  const groups = new Map<string, DeviceSong[]>()
  for (const song of songs) {
    for (const key of keysOf(song)) {
      const group = groups.get(key)
      if (group) group.push(song)
      else groups.set(key, [song])
    }
  }
  return groups
}

/** Every folder that holds songs itself, with the folder it lies in as its second line. */
export function foldersOf(songs: DeviceSong[]): SongGroup[] {
  return [...collect(songs, (song) => [song.folder])]
    .map(([key, group]) => {
      const parts = partsOf(key)
      return {
        key,
        name: parts[parts.length - 1] ?? key,
        hint: parts[parts.length - 2] ?? "",
        // One record: in its own order. Anything else: as the files are named.
        songs: group.sort(group.every((song) => song.album && song.album === group[0].album) ? byTrack : byPath),
        durationMs: lengthOf(group),
      }
    })
    .sort((a, b) => compareNames(a.name, b.name) || collator.compare(a.key, b.key))
}

/**
 * Albums, told apart by name and album artist. Songs with no album artist belong together when
 * they lie in the same folder (a mix of artists on one record), else by their own artist.
 */
export function albumsOf(songs: DeviceSong[]): SongGroup[] {
  const groups = collect(songs, (song) => {
    if (!song.album) return []
    return [`${fold(song.album)}\u0000${song.albumArtist ? fold(song.albumArtist) : `\u0000${song.folder}`}`]
  })
  return [...groups]
    .map(([key, group]) => {
      const named = group.find((song) => song.albumArtist)?.albumArtist
      const artists = new Set(group.map((song) => fold(artistOf(song))))
      return {
        key,
        name: group[0].album ?? "",
        hint: named ?? (artists.size === 1 ? artistOf(group[0]) : "Various artists"),
        songs: group.sort(byTrack),
        durationMs: lengthOf(group),
      }
    })
    .sort((a, b) => compareNames(a.name, b.name) || compareNames(a.hint, b.hint))
}

/** Everyone credited on a song. */
export function creditsOf(song: DeviceSong): string[] {
  if (!song.artist) return []
  const names = artistNames({ videoId: song.id, title: song.title, artist: song.artist, thumbnailUrl: "" })
  // "A, B, and C": the last one is C.
  return names.map((name, i) => (i > 0 ? name.replace(/^and\s+/i, "") : name))
}

/** Artists with every song they are credited on. */
export function artistsOf(songs: DeviceSong[]): SongGroup[] {
  const names = new Map<string, string>()
  const groups = collect(songs, (song) => {
    const keys = creditsOf(song).map((name) => {
      const key = fold(name)
      if (!names.has(key)) names.set(key, name)
      return key
    })
    return [...new Set(keys)]
  })
  return [...groups]
    .map(([key, group]) => ({
      key,
      name: names.get(key) ?? key,
      hint: "",
      songs: group.sort((a, b) => compareNames(a.album ?? "", b.album ?? "") || byTrack(a, b)),
      durationMs: lengthOf(group),
    }))
    .sort((a, b) => compareNames(a.name, b.name))
}

/** Songs whose title, artist, album or folder holds every word of the query. */
export function findSongs(songs: DeviceSong[], query: string): DeviceSong[] {
  const words = fold(query).split(/\s+/).filter(Boolean)
  if (words.length === 0) return songs
  return songs.filter((song) => {
    const parts = partsOf(song.folder)
    const text = fold(`${song.title} ${artistOf(song)} ${song.album ?? ""} ${song.albumArtist ?? ""} ${parts[parts.length - 1] ?? ""}`)
    return words.every((word) => text.includes(word))
  })
}

/** Groups whose name holds every word, or that hold a song that matches. */
export function findGroups(groups: SongGroup[], query: string): SongGroup[] {
  const words = fold(query).split(/\s+/).filter(Boolean)
  if (words.length === 0) return groups
  return groups.filter((group) => {
    const text = fold(`${group.name} ${group.hint}`)
    return words.every((word) => text.includes(word)) || findSongs(group.songs, query).length > 0
  })
}

/**
 * What plays when the queue runs out after a song of the listener's own: more by the same artist
 * or from the same album first, then the rest, each part shuffled, none heard in this queue.
 */
export function moreAfter(
  songs: DeviceSong[],
  currentId: string,
  heard: ReadonlySet<string>,
  limit: number,
  random: () => number = Math.random,
): DeviceSong[] {
  const current = songs.find((song) => song.id === currentId)
  const names = new Set(current ? creditsOf(current).map(fold) : [])
  const near: DeviceSong[] = []
  const rest: DeviceSong[] = []
  for (const song of shuffle(songs, random)) {
    if (song.id === currentId || heard.has(song.id)) continue
    const sameAlbum = Boolean(current?.album && song.album === current.album)
    const close = sameAlbum || creditsOf(song).some((name) => names.has(fold(name)))
    ;(close ? near : rest).push(song)
  }
  return [...near, ...rest].slice(0, limit)
}

/** A shuffled copy. */
export function shuffle<T>(items: T[], random: () => number = Math.random): T[] {
  const out = [...items]
  for (let i = out.length - 1; i > 0; i -= 1) {
    const j = Math.floor(random() * (i + 1))
    ;[out[i], out[j]] = [out[j], out[i]]
  }
  return out
}
