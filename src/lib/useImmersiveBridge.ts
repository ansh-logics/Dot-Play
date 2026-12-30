import { useEffect, useState } from "react"
import { emit, listen } from "@tauri-apps/api/event"
import { cleanDisplayTitle } from "./displayText"
import type { FlowCardInfo, ImmersiveState } from "./immersive"
import type { PlayerSkinId } from "./playerSkins"
import type { PlaybackClock } from "./playbackClock"
import { isTauriEnvironment, type SearchResult } from "./search"

interface ImmersiveBridgeOptions {
  skin: PlayerSkinId
  upcoming: SearchResult[]
  /** Songs already played, oldest first. */
  history: SearchResult[]
  clock: PlaybackClock
  playing: boolean
  videoId: string | null
  thumbnailUrl: string | undefined
}

/** A fresh playback position for the immersive windows (see useFreshNowPlaying). */
export interface ImmersivePosition { position: number; atMs: number; videoId: string }

/**
 * Feeds the immersive windows the player style and the next song, and sends a fresh
 * position once a second while playing. Track info and playback already reach them
 * through `now-playing`. Nothing is sent while immersive mode is closed (Rust reports
 * open/closed with `immersive-visibility`).
 */
export function useImmersiveBridge({ skin, upcoming, history, clock, playing, videoId, thumbnailUrl }: ImmersiveBridgeOptions) {
  const enabled = isTauriEnvironment()
  const [open, setOpen] = useState(false)
  // Bumped each time an immersive window has loaded and is listening.
  const [readyCount, setReadyCount] = useState(0)

  useEffect(() => {
    if (!enabled) return
    let disposed = false
    const unlisteners: Array<() => void> = []
    const keep = (fn: () => void) => (disposed ? fn() : unlisteners.push(fn))

    void listen<{ open: boolean }>("immersive-visibility", ({ payload }) => setOpen(payload.open)).then(keep)
    void listen("immersive-ready", () => {
      setOpen(true)
      setReadyCount((n) => n + 1)
    }).then(keep)

    return () => {
      disposed = true
      unlisteners.forEach((fn) => fn())
    }
  }, [enabled])

  const next = upcoming[0]
  const nextTitle = next ? cleanDisplayTitle(next.title) : null
  const nextArtist = next?.artist ?? ""

  const savedCover = videoId && thumbnailUrl && !/^https?:/.test(thumbnailUrl) ? thumbnailUrl : null

  // The Flow fan's neighbours: three played songs and four coming up. Kept as one string so
  // the effect below only re-sends when a card really changes.
  const flowKey =
    skin === "flow"
      ? JSON.stringify({
          before: history.slice(-3).map(toFlowCard),
          after: upcoming.slice(0, 4).map(toFlowCard),
        })
      : ""

  useEffect(() => {
    if (!enabled || !open) return
    const state: ImmersiveState = {
      skin,
      next: nextTitle ? { title: nextTitle, artist: nextArtist } : null,
      ...(videoId && savedCover ? { cover: { videoId, url: savedCover } } : {}),
      ...(flowKey ? { flow: JSON.parse(flowKey) as ImmersiveState["flow"] } : {}),
    }
    void emit("immersive-state", state).catch(() => {})
  }, [enabled, open, readyCount, skin, nextTitle, nextArtist, videoId, savedCover, flowKey])

  // The clock changes right after each read of the player (10 a second), so a sample taken in
  // its listener is fresh. One a second is enough: the immersive lyric clock runs between them.
  useEffect(() => {
    if (!enabled || !open || !playing || !videoId) return
    let lastSent = 0
    const send = () => {
      const now = Date.now()
      if (now - lastSent < 1000) return
      lastSent = now
      const sample: ImmersivePosition = { position: clock.get(), atMs: now, videoId }
      void emit("immersive-position", sample).catch(() => {})
    }
    return clock.subscribe(send)
  }, [enabled, open, playing, videoId, clock])
}

function toFlowCard(track: SearchResult): FlowCardInfo {
  return { videoId: track.videoId, title: track.title, artist: track.artist, thumbnailUrl: track.thumbnailUrl }
}
