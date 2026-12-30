import { isDeviceId } from "./deviceId"
import type { DeviceSong } from "./deviceLibrary"
import { useDeviceSong } from "./deviceSongs"
import { DOWNLOADS } from "./features"
import { formatQualityLabel, useTrackDownloadState, type TrackDownloadState } from "./downloads"
import { isTauriEnvironment } from "./search"

/** Where the song that's playing comes from. */
export interface PlaybackSourceInfo {
  kind: "youtube" | "download" | "device"
  /** A file above CD quality (more than 16-bit or 48 kHz). */
  hiRes: boolean
  /** Short words for the badge. */
  label: string
  /** The longer sentence for its tooltip. */
  detail: string
}

const YOUTUBE: PlaybackSourceInfo = {
  kind: "youtube",
  hiRes: false,
  label: "YouTube",
  detail: "Streaming from YouTube",
}

/** Above CD quality: more than 16 bits, or a sample rate above 48 kHz. */
export function isHiRes(sampleRate?: number | null, bitDepth?: number | null): boolean {
  return (bitDepth ?? 0) > 16 || (sampleRate ?? 0) > 48_000
}

/**
 * The source for a song's download state, by the same rule the player uses: a finished
 * download plays from its file, everything else streams from YouTube.
 */
export function playbackSourceFor(state: TrackDownloadState): PlaybackSourceInfo {
  if (state.phase !== "completed" || !state.filePath) return YOUTUBE
  const hiRes = isHiRes(state.sampleRate, state.bitDepth)
  const quality = formatQualityLabel(state.sampleRate, state.bitDepth)
  return {
    kind: "download",
    hiRes,
    label: "Downloaded",
    detail: quality ? `Playing from your downloads · ${quality}` : "Playing from your downloads",
  }
}

/** The source for a song from the listener's own folders. */
export function deviceSourceFor(song: Pick<DeviceSong, "sampleRate" | "bitDepth" | "format"> | undefined): PlaybackSourceInfo {
  const quality = formatQualityLabel(song?.sampleRate, song?.bitDepth)
  return {
    kind: "device",
    hiRes: isHiRes(song?.sampleRate, song?.bitDepth),
    label: "On device",
    detail: ["Playing from your files", song?.format, quality].filter(Boolean).join(" · "),
  }
}

/** Where the song with this id plays from (YouTube outside the desktop app). */
export function usePlaybackSource(videoId: string | undefined): PlaybackSourceInfo {
  const onDevice = isDeviceId(videoId)
  const song = useDeviceSong(videoId)
  const state = useTrackDownloadState(DOWNLOADS && !onDevice && isTauriEnvironment() ? videoId : undefined)
  return onDevice ? deviceSourceFor(song) : playbackSourceFor(state)
}
