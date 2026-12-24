import { invoke } from "@tauri-apps/api/core"
import {
  ensureDownloadsLoaded,
  offlineTracks,
  onDownloadCompleted,
  onDownloadRemoved,
  remoteArtFor,
  setLocalCover,
  type DownloadedTrack,
} from "./downloads"
import { optimizeThumbnailUrl } from "./imagePipeline"
import { fetchLyricsMultiProvider, type TrackLyrics } from "./lyrics"
import { isTauriEnvironment } from "./search"

/**
 * Saves each downloaded song's cover and lyrics next to its file as soon as it finishes
 * downloading (and fills them in for songs downloaded before this existed), and removes them
 * with the song. What was saved is remembered on this device so it isn't fetched twice.
 */

const INDEX_KEY = "dot_offline_extras_v1"
/** Lyrics that weren't found are looked for again after a day (a missing cover, every time). */
const RETRY_AFTER_MS = 24 * 60 * 60 * 1000

export interface ExtrasRecord {
  /** The saved cover file, or null when none could be saved. */
  cover: string | null
  /** Whether lyrics were saved. */
  lyrics: boolean
  /** When it was last tried (ms). */
  at: number
}

let index: Record<string, ExtrasRecord> | null = null

function readIndex(): Record<string, ExtrasRecord> {
  if (index) return index
  let parsed: unknown = null
  try {
    const raw = typeof localStorage !== "undefined" ? localStorage.getItem(INDEX_KEY) : null
    parsed = raw ? JSON.parse(raw) : null
  } catch {
    parsed = null
  }
  index = parsed && typeof parsed === "object" && !Array.isArray(parsed) ? (parsed as Record<string, ExtrasRecord>) : {}
  return index
}

function writeIndex(next: Record<string, ExtrasRecord>) {
  index = next
  try {
    localStorage.setItem(INDEX_KEY, JSON.stringify(next))
  } catch {
    // Storage full: the files are still saved; they'd just be looked for again next time.
  }
}

function recordFor(trackId: string): ExtrasRecord | null {
  const all = readIndex()
  return Object.prototype.hasOwnProperty.call(all, trackId) ? all[trackId] : null
}

/** Whether a song still needs its cover or lyrics saved (never tried, no cover, or no lyrics for a day). */
export function needsExtras(record: ExtrasRecord | null, now: number): boolean {
  if (!record) return true
  // A missing cover is a failure, not an answer: always worth another try.
  if (!record.cover) return true
  if (record.lyrics) return false
  return now - record.at >= RETRY_AFTER_MS
}

function lrcTime(seconds: number): string {
  const safe = Math.max(0, seconds)
  const mins = Math.floor(safe / 60)
  const secs = safe - mins * 60
  return `${String(mins).padStart(2, "0")}:${secs.toFixed(2).padStart(5, "0")}`
}

/** Lyrics as an .lrc file any player can read: timed lines when synced, else the plain text. */
export function lyricsToLrc(lyrics: TrackLyrics, title: string, artist: string): string | null {
  if (lyrics.syncType === "unavailable") return null
  const header = [`[ti:${title}]`, `[ar:${artist}]`]
  if (lyrics.synced && lyrics.lines.length > 0) {
    const body = lyrics.lines.map((line) => `[${lrcTime(line.startTime)}]${line.text}`)
    return [...header, ...body].join("\n") + "\n"
  }
  const plain = lyrics.plainText ?? lyrics.lines.map((line) => line.text).join("\n")
  return plain.trim() ? [...header, plain.trim()].join("\n") + "\n" : null
}

/** Waits before each further round of cover attempts. */
const COVER_RETRY_DELAYS_MS = [0, 2_000, 6_000]

/**
 * Cover addresses to try, best first: the song's own artwork at its largest size, the same
 * artwork as given, then its video frame (big, then the size every video has).
 */
export function coverCandidates(remote: string, trackId: string): string[] {
  const urls = remote ? [optimizeThumbnailUrl(remote, undefined, "hero"), remote] : []
  if (/^[A-Za-z0-9_-]{11}$/.test(trackId)) {
    urls.push(`https://i.ytimg.com/vi/${trackId}/maxresdefault.jpg`, `https://i.ytimg.com/vi/${trackId}/hqdefault.jpg`)
  }
  return [...new Set(urls)].filter((url) => url.startsWith("https://"))
}

/**
 * Runs `save` on each address until one gives a saved file, going round the whole list again
 * after a pause when all fail (a dropped connection). Null when every round failed.
 */
export async function saveFirstCover(
  urls: string[],
  save: (url: string) => Promise<string | null>,
  delays: number[] = COVER_RETRY_DELAYS_MS,
): Promise<string | null> {
  if (urls.length === 0) return null
  for (const delay of delays) {
    if (delay > 0) await new Promise((resolve) => setTimeout(resolve, delay))
    for (const url of urls) {
      const path = await save(url).catch(() => null)
      if (path) return path
    }
  }
  return null
}

interface SaveTarget {
  trackId: string
  filePath: string
  title: string
  artist: string
  durationMs?: number | null
}

async function saveExtras(target: SaveTarget): Promise<void> {
  const previous = recordFor(target.trackId)
  const wantCover = !previous?.cover
  const wantLyrics = !previous?.lyrics

  let lyricsJson: string | null = null
  let lrc: string | null = null
  if (wantLyrics) {
    try {
      const duration = target.durationMs ? target.durationMs / 1000 : undefined
      const lyrics = await fetchLyricsMultiProvider(target.title, target.artist, duration, target.trackId)
      if (lyrics.syncType !== "unavailable") {
        lyricsJson = JSON.stringify(lyrics)
        lrc = lyricsToLrc(lyrics, target.title, target.artist)
      }
    } catch {
      // No lyrics this time; tried again later.
    }
  }

  type Saved = { coverPath: string | null; lyricsSaved: boolean }
  const save = (parts: { coverUrl?: string; lyricsJson?: string | null; lrc?: string | null }) =>
    invoke<Saved>("offline_extras_save", {
      audioPath: target.filePath,
      coverUrl: parts.coverUrl ?? null,
      lyricsJson: parts.lyricsJson ?? null,
      lrc: parts.lrc ?? null,
    })

  // Saved separately, so a slow or failing cover never costs the lyrics.
  let lyrics = Boolean(previous?.lyrics)
  if (lyricsJson) {
    lyrics = await save({ lyricsJson, lrc }).then((r) => r.lyricsSaved || lyrics, () => lyrics)
  }
  let cover = previous?.cover ?? null
  if (wantCover) {
    const urls = coverCandidates(remoteArtFor(target.trackId), target.trackId)
    cover = await saveFirstCover(urls, async (url) => (await save({ coverUrl: url })).coverPath)
  }

  // Deleted while this was running: keep no record of it.
  if (!pending.has(target.trackId)) return
  writeIndex({ ...readIndex(), [target.trackId]: { cover, lyrics, at: Date.now() } })
  if (cover) setLocalCover(target.trackId, cover)
}

/** One save at a time, so a big playlist doesn't fire dozens of lookups at once. */
let chain: Promise<void> = Promise.resolve()
const pending = new Set<string>()

function queueSave(target: SaveTarget) {
  if (pending.has(target.trackId)) return
  pending.add(target.trackId)
  chain = chain
    .then(() => saveExtras(target))
    .catch(() => undefined)
    .finally(() => pending.delete(target.trackId))
}

function targetFromTrack(entry: DownloadedTrack): SaveTarget {
  return {
    trackId: entry.trackId,
    filePath: entry.filePath,
    title: entry.title,
    artist: entry.artist,
    durationMs: entry.durationMs,
  }
}

let started = false

/** Starts saving covers and lyrics for downloads (once; later calls do nothing). */
export function startOfflineExtras(): void {
  if (started || !isTauriEnvironment()) return
  started = true

  // Saved covers are shown straight away, before anything else loads.
  for (const [trackId, record] of Object.entries(readIndex())) {
    if (record?.cover) setLocalCover(trackId, record.cover)
  }

  onDownloadCompleted((job) => {
    if (job.status.state !== "completed") return
    queueSave({
      trackId: job.track.id,
      filePath: job.status.file_path,
      title: job.track.title,
      artist: job.track.artist,
      durationMs: job.track.durationMs,
    })
  })

  onDownloadRemoved((entry) => {
    pending.delete(entry.trackId)
    const { [entry.trackId]: _removed, ...rest } = readIndex()
    void _removed
    writeIndex(rest)
    setLocalCover(entry.trackId, null)
    void invoke("offline_extras_remove", { audioPath: entry.filePath }).catch(() => undefined)
  })

  // Fills in whatever is missing: now, and whenever the connection comes back.
  const fillIn = () => {
    void ensureDownloadsLoaded().then(() => {
      if (typeof navigator !== "undefined" && navigator.onLine === false) return
      const now = Date.now()
      for (const entry of offlineTracks()) {
        if (needsExtras(recordFor(entry.trackId), now)) queueSave(targetFromTrack(entry))
      }
    })
  }
  fillIn()
  window.addEventListener("online", fillIn)
}

/** Test helper: forget the in-memory index and start state. */
export function resetOfflineExtrasForTest(): void {
  index = null
  started = false
  pending.clear()
  chain = Promise.resolve()
}
