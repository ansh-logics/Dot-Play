import { invoke } from "@tauri-apps/api/core"
import { parseSavedLyrics } from "./offlineLyrics"
import type { LyricsPayload, TrackLyrics } from "./lyrics"
import { isTauriEnvironment } from "./search"

const SOURCE = "Your file"

export interface DeviceLyrics {
  /** Lyrics this app saved beside the song. */
  saved: TrackLyrics | null
  /** Words from a .lrc file or the song's own tags, to be parsed like a provider's answer. */
  payload: LyricsPayload | null
  /** Whether those words carry times. */
  timed: boolean
}

const NONE: DeviceLyrics = { saved: null, payload: null, timed: false }

export function fromFile(text: string | null | undefined): Pick<DeviceLyrics, "payload" | "timed"> {
  if (!text?.trim()) return { payload: null, timed: false }
  const timed = /\[\d{1,3}:\d{2}(?:[.:]\d{1,3})?\]/.test(text)
  return { timed, payload: timed ? { source: SOURCE, syncedLyrics: text } : { source: SOURCE, plainLyrics: text } }
}

/** The lyrics that came with a song on this computer. */
export async function readDeviceLyrics(id: string): Promise<DeviceLyrics> {
  if (!isTauriEnvironment()) return NONE
  try {
    const found = await invoke<{ saved: string | null; text: string | null } | null>("device_library_lyrics", { id })
    return found ? { saved: parseSavedLyrics(found.saved), ...fromFile(found.text) } : NONE
  } catch {
    return NONE
  }
}
