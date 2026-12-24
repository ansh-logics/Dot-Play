import { invoke } from "@tauri-apps/api/core"
import { offlineFileFor } from "./downloads"
import type { TrackLyrics } from "./lyrics"
import { isTauriEnvironment } from "./search"

const SYNC_TYPES = new Set(["word", "line", "plain"])

/** Saved lyrics JSON back into TrackLyrics; null for anything that isn't usable lyrics. */
export function parseSavedLyrics(text: string | null | undefined): TrackLyrics | null {
  if (!text) return null
  let value: unknown
  try {
    value = JSON.parse(text)
  } catch {
    return null
  }
  if (!value || typeof value !== "object") return null
  const lyrics = value as Partial<TrackLyrics>
  if (!Array.isArray(lyrics.lines) || typeof lyrics.syncType !== "string" || !SYNC_TYPES.has(lyrics.syncType)) {
    return null
  }
  if (lyrics.lines.length === 0 && !lyrics.plainText) return null
  return {
    synced: Boolean(lyrics.synced),
    hasWordTiming: Boolean(lyrics.hasWordTiming),
    syncType: lyrics.syncType,
    lines: lyrics.lines,
    ...(typeof lyrics.plainText === "string" ? { plainText: lyrics.plainText } : {}),
    source: typeof lyrics.source === "string" && lyrics.source ? lyrics.source : "Downloaded",
    ...(typeof lyrics.isrc === "string" ? { isrc: lyrics.isrc } : {}),
  }
}

/**
 * The lyrics saved with a downloaded song, or null (not downloaded, nothing saved, not the
 * desktop app). Doesn't load the downloads list itself: the player has done that by the time
 * lyrics are asked for, and a song not known as downloaded just looks its lyrics up online.
 */
export async function readOfflineLyrics(videoId: string): Promise<TrackLyrics | null> {
  if (!videoId || !isTauriEnvironment()) return null
  const file = offlineFileFor(videoId)
  if (!file) return null
  try {
    const text = await invoke<string | null>("offline_extras_read_lyrics", { audioPath: file.filePath })
    return parseSavedLyrics(text)
  } catch {
    return null
  }
}
