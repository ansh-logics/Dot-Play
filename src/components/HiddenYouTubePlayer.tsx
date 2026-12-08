import { useCallback, useEffect, useRef, useState } from "react"
import { getPlayerServerUrl } from "../lib/search"
import type { PlaybackState } from "../lib/engine/deck"

export interface YouTubePlayerInstance {
  destroy: () => void
  getCurrentTime: () => number
  getDuration: () => number
  pauseVideo: () => void
  playVideo: () => void
  seekTo: (seconds: number, allowSeekAhead: boolean) => void
  nextVideo: () => void
  previousVideo: () => void
  cueVideoById?: (videoId: string | { videoId: string; startSeconds?: number }) => void
  loadVideoById?: (videoId: string | { videoId: string; startSeconds?: number }) => void
  playVideoAt?: (index: number) => void
  getVideoData: () => { video_id?: string; title?: string; author?: string }
  getPlaylist?: () => string[]
  getPlaylistIndex?: () => number
  mute?: () => void
  unMute?: () => void
  isMuted?: () => boolean
  setVolume?: (volume: number) => void
  getVolume?: () => number
  /** Playback speed; YouTube allows 0.25–2. Not every engine (a linked TV) supports it. */
  setPlaybackRate?: (rate: number) => void
  /** Share of the song buffered, 0–1 (the IFrame API's getVideoLoadedFraction). */
  getVideoLoadedFraction?: () => number
  /** The quality name YouTube reports ("small", "hd720"…), or "unknown". */
  getPlaybackQuality?: () => string
  /** The speed the player is actually running at. */
  getPlaybackRate?: () => number
  /** State changes, for the deck's stats; the IFrame API's own subscription. */
  addEventListener?: (event: "onStateChange", listener: (event: { data: number }) => void) => void
}

type YouTubePlaybackState = PlaybackState

declare global {
  interface Window {
    YT?: {
      Player: new (
        element: HTMLElement,
        options: {
          events: {
            onError: (event: { data: number }) => void
            onReady: (event: { target: YouTubePlayerInstance }) => void
            onStateChange: (event: { data: number; target: YouTubePlayerInstance }) => void
          }
          playerVars: Record<string, number | string>
          videoId?: string
        },
      ) => YouTubePlayerInstance
    }
    onYouTubeIframeAPIReady?: () => void
  }
}

let iframeApiPromise: Promise<void> | null = null

function loadIframeApi(): Promise<void> {
  if (typeof window === "undefined") return Promise.resolve()
  if (window.YT?.Player) return Promise.resolve()
  if (iframeApiPromise) return iframeApiPromise

  iframeApiPromise = new Promise((resolve, reject) => {
    const checkReady = () => {
      if (window.YT?.Player) {
        resolve()
        return true
      }
      return false
    }

    if (checkReady()) return

    const previousReady = window.onYouTubeIframeAPIReady
    window.onYouTubeIframeAPIReady = () => {
      previousReady?.()
      resolve()
    }

    const existingScript = document.querySelector(
      'script[src*="youtube.com/iframe_api"]',
    )
    if (!existingScript) {
      const script = document.createElement("script")
      script.src = "https://www.youtube.com/iframe_api"
      script.async = true
      script.onerror = () => reject(new Error("Unable to load the YouTube player API."))
      document.head.appendChild(script)
    }

    const interval = setInterval(() => {
      if (checkReady()) {
        clearInterval(interval)
      }
    }, 100)

    setTimeout(() => {
      clearInterval(interval)
      if (!window.YT?.Player) {
        reject(new Error("YouTube Player API timed out."))
      }
    }, 10000)
  })

  return iframeApiPromise
}

export interface HiddenYouTubePlayerProps {
  onError: (code: number) => void
  onReady: (player: YouTubePlayerInstance) => void
  onStateChange: (state: YouTubePlaybackState) => void
  onTrackChange?: (trackInfo: { videoId: string; title?: string; artist?: string }) => void
  videoId?: string
  initialSeconds?: number
  autoPlayOnMount?: boolean
}

function getPlaybackState(stateCode: number): YouTubePlaybackState {
  if (stateCode === 1) return "playing"
  if (stateCode === 2) return "paused"
  if (stateCode === 3) return "buffering"
  if (stateCode === 0) return "ended"
  if (stateCode === 5) return "cued"
  return "unstarted"
}

export function HiddenYouTubePlayer({
  onError,
  onReady,
  onStateChange,
  onTrackChange,
  videoId,
  initialSeconds = 0,
  autoPlayOnMount = true,
}: HiddenYouTubePlayerProps) {
  const containerRef = useRef<HTMLDivElement>(null)
  const iframeRef = useRef<HTMLIFrameElement>(null)
  const playerRef = useRef<YouTubePlayerInstance | null>(null)
  const currentVideoIdRef = useRef<string | undefined>(undefined)
  const isInitializingRef = useRef(false)
  const isFirstMountPlaybackHandled = useRef(false)
  /** True once the current song has reached "playing" (see the watchdog below). */
  const startedSinceLoadRef = useRef(false)
  const isBridgeReadyRef = useRef(false)
  const pendingActionsRef = useRef<Array<Record<string, unknown>>>([])

  const currentTimeRef = useRef(0)
  // The bridge reports the position 4 times a second. Between reports it is worked out from
  // when the last one arrived, so callers (lyrics, Listen Together sync) get the position
  // now, not one up to a quarter second old.
  const currentTimeAtRef = useRef(0)
  const bridgePlayingRef = useRef(false)
  const bridgeRateRef = useRef(1)
  const durationRef = useRef(0)
  const volumeRef = useRef(100)
  const isMutedRef = useRef(false)
  const videoDataRef = useRef<{ video_id?: string; title?: string; author?: string }>({})
  /** State listeners the deck registered through the bridge player (see addEventListener). */
  const stateListenersRef = useRef<Array<(event: { data: number }) => void>>([])

  const [bridgeUrl, setBridgeUrl] = useState<string | null>(null)
  const [useFallbackDirect, setUseFallbackDirect] = useState(false)

  const bridgeOriginRef = useRef<string | null>(null)

  const callbacksRef = useRef({ onError, onReady, onStateChange, onTrackChange })
  useEffect(() => {
    callbacksRef.current = { onError, onReady, onStateChange, onTrackChange }
  })

  // Use the bridge only for Tauri's custom protocol. Both Vite and the packaged
  // localhost server can use the direct IFrame API with their own HTTP origin.
  useEffect(() => {
    const needsBridge =
      window.location.protocol === "tauri:" ||
      window.location.hostname === "tauri.localhost"

    if (!needsBridge) {
      setUseFallbackDirect(true)
      return
    }

    let isMounted = true
    getPlayerServerUrl().then((url) => {
      if (!isMounted) return
      if (url) {
        try {
          const parentOrigin = window.location.origin
          const parsed = new URL(url)
          parsed.searchParams.set("parentOrigin", parentOrigin)
          bridgeOriginRef.current = parsed.origin
          setBridgeUrl(parsed.toString())
        } catch {
          bridgeOriginRef.current = null
          setBridgeUrl(url)
        }
      } else {
        setUseFallbackDirect(true)
      }
    })
    return () => {
      isMounted = false
    }
  }, [])

  const postToBridge = useCallback((actionObj: Record<string, unknown>) => {
    if (isBridgeReadyRef.current && iframeRef.current?.contentWindow && bridgeOriginRef.current) {
      iframeRef.current.contentWindow.postMessage(actionObj, bridgeOriginRef.current)
    } else {
      pendingActionsRef.current.push(actionObj)
    }
  }, [])

  // Create bridge player instance
  const bridgePlayerInstance = useRef<YouTubePlayerInstance>({
    playVideo: () => postToBridge({ action: "play" }),
    pauseVideo: () => postToBridge({ action: "pause" }),
    seekTo: (seconds, allowSeekAhead) => {
      currentTimeRef.current = seconds
      currentTimeAtRef.current = performance.now()
      postToBridge({ action: "seekTo", seconds, allowSeekAhead: allowSeekAhead !== false })
    },
    getCurrentTime: () => {
      if (!bridgePlayingRef.current) return currentTimeRef.current
      // At most one second ahead of the last report, in case reports stop arriving.
      const elapsed = Math.min(1, Math.max(0, (performance.now() - currentTimeAtRef.current) / 1000))
      const now = currentTimeRef.current + elapsed * bridgeRateRef.current
      return durationRef.current > 0 ? Math.min(now, durationRef.current) : now
    },
    getDuration: () => durationRef.current,
    loadVideoById: (opts) => {
      const vid = typeof opts === "string" ? opts : opts.videoId
      const start = typeof opts === "string" ? 0 : (opts.startSeconds ?? 0)
      currentTimeRef.current = start
      currentTimeAtRef.current = performance.now()
      bridgePlayingRef.current = false
      currentVideoIdRef.current = vid
      postToBridge({ action: "loadVideo", videoId: vid, startSeconds: start, autoplay: true })
    },
    cueVideoById: (opts) => {
      const vid = typeof opts === "string" ? opts : opts.videoId
      const start = typeof opts === "string" ? 0 : (opts.startSeconds ?? 0)
      currentTimeRef.current = start
      currentTimeAtRef.current = performance.now()
      bridgePlayingRef.current = false
      currentVideoIdRef.current = vid
      postToBridge({ action: "cueVideo", videoId: vid, startSeconds: start })
    },
    nextVideo: () => {},
    previousVideo: () => {},
    getVideoData: () => videoDataRef.current,
    setVolume: (vol) => {
      volumeRef.current = vol
      postToBridge({ action: "setVolume", volume: vol })
    },
    getVolume: () => volumeRef.current,
    setPlaybackRate: (rate) => {
      bridgeRateRef.current = rate
      postToBridge({ action: "setPlaybackRate", rate })
    },
    // The bridge reports state changes as messages; the deck subscribes here to count
    // buffering, and those messages are dispatched from the handler below.
    addEventListener: (eventName, listener) => {
      if (eventName === "onStateChange") stateListenersRef.current.push(listener)
    },
    isMuted: () => isMutedRef.current,
    mute: () => {
      isMutedRef.current = true
      postToBridge({ action: "mute" })
    },
    unMute: () => {
      isMutedRef.current = false
      postToBridge({ action: "unMute" })
    },
    destroy: () => {
      postToBridge({ action: "destroy" })
    },
  }).current

  // Listen to messages from bridge iframe
  useEffect(() => {
    if (!bridgeUrl) return

    const handleMessage = (event: MessageEvent) => {
      if (bridgeOriginRef.current && event.origin !== bridgeOriginRef.current) {
        return
      }
      // Two players can be mounted at once (crossfade); each listens only to its own iframe.
      if (iframeRef.current && event.source !== iframeRef.current.contentWindow) {
        return
      }

      const data = event.data
      if (!data || typeof data !== "object" || !data.type) return

      switch (data.type) {
        case "ready": {
          isBridgeReadyRef.current = true
          playerRef.current = bridgePlayerInstance
          callbacksRef.current.onReady(bridgePlayerInstance)

          // Flush queued actions
          while (pendingActionsRef.current.length > 0) {
            const act = pendingActionsRef.current.shift()
            if (act && iframeRef.current?.contentWindow && bridgeOriginRef.current) {
              iframeRef.current.contentWindow.postMessage(act, bridgeOriginRef.current)
            }
          }

          // Initial track playback if available
          const cleanId = videoId?.trim()
          if (cleanId && !isFirstMountPlaybackHandled.current) {
            currentVideoIdRef.current = cleanId
            if (autoPlayOnMount) {
              bridgePlayerInstance.loadVideoById?.({ videoId: cleanId, startSeconds: initialSeconds })
            } else {
              bridgePlayerInstance.cueVideoById?.({ videoId: cleanId, startSeconds: initialSeconds })
            }
            isFirstMountPlaybackHandled.current = true
          }
          break
        }

        case "stateChange": {
          const state = getPlaybackState(data.stateCode)
          if (state === "playing") startedSinceLoadRef.current = true
          // Count forward only while it plays, starting from this moment.
          currentTimeAtRef.current = performance.now()
          bridgePlayingRef.current = state === "playing"
          for (const listener of stateListenersRef.current) {
            try {
              listener({ data: data.stateCode })
            } catch {}
          }
          callbacksRef.current.onStateChange(state)
          break
        }

        case "timeUpdate":
          if (typeof data.currentTime === "number") {
            currentTimeRef.current = data.currentTime
            currentTimeAtRef.current = performance.now()
          }
          if (typeof data.duration === "number" && data.duration > 0) {
            durationRef.current = data.duration
          }
          if (typeof data.volume === "number") {
            volumeRef.current = data.volume
          }
          if (typeof data.isMuted === "boolean") {
            isMutedRef.current = data.isMuted
          }
          break

        case "trackChange":
          videoDataRef.current = {
            video_id: data.videoId,
            title: data.title,
            author: data.artist,
          }
          currentVideoIdRef.current = data.videoId
          callbacksRef.current.onTrackChange?.({
            videoId: data.videoId,
            title: data.title,
            artist: data.artist,
          })
          break

        case "error":
          callbacksRef.current.onError(data.code)
          break
      }
    }

    window.addEventListener("message", handleMessage)
    return () => {
      window.removeEventListener("message", handleMessage)
    }
  }, [bridgeUrl, videoId, initialSeconds, autoPlayOnMount, bridgePlayerInstance])

  // Track watcher for bridge mode
  useEffect(() => {
    if (!bridgeUrl) return
    const cleanId = videoId?.trim()
    if (!cleanId) return

    if (cleanId === currentVideoIdRef.current) return
    currentVideoIdRef.current = cleanId

    if (!isFirstMountPlaybackHandled.current) return

    if (isBridgeReadyRef.current) {
      bridgePlayerInstance.loadVideoById?.({ videoId: cleanId, startSeconds: 0 })
      bridgePlayerInstance.playVideo?.()
    } else {
      postToBridge({ action: "loadVideo", videoId: cleanId, startSeconds: 0, autoplay: true })
    }
  }, [videoId, bridgeUrl, bridgePlayerInstance, postToBridge])

  // Direct fallback mode for pure web development without Tauri
  const checkTrackChangeDirect = useCallback((instance: YouTubePlayerInstance) => {
    if (typeof instance.getVideoData === "function") {
      const data = instance.getVideoData()
      if (data && data.video_id && data.video_id !== currentVideoIdRef.current) {
        currentVideoIdRef.current = data.video_id
        callbacksRef.current.onTrackChange?.({
          videoId: data.video_id,
          title: data.title,
          artist: data.author,
        })
      }
    }
  }, [])

  const initDirectPlayer = useCallback((targetVideoId: string) => {
    if (playerRef.current || isInitializingRef.current || !containerRef.current) return
    isInitializingRef.current = true

    const placeholder = document.createElement("div")
    containerRef.current.appendChild(placeholder)

    void loadIframeApi()
      .then(() => {
        if (!window.YT?.Player) return

        const playerVars: Record<string, number | string> = {
          autoplay: autoPlayOnMount ? 1 : 0,
          controls: 0,
          enablejsapi: 1,
          playsinline: 1,
          rel: 0,
        }

        if (window.location.protocol.startsWith("http")) {
          playerVars.origin = window.location.origin
        }

        const player = new window.YT.Player(placeholder, {
          videoId: targetVideoId,
          playerVars,
          events: {
            onError: (event) => callbacksRef.current.onError(event.data),
            onReady: (event) => {
              const instance = event.target || player
              if (instance) {
                playerRef.current = instance
                currentVideoIdRef.current = targetVideoId
                // Like the bridge player, remember what the app itself loads or cues, so the
                // videoId effect below doesn't load (and start) the same song again when the prop
                // catches up.
                const tracked = new Proxy(instance, {
                  get(target, prop) {
                    if (prop === "loadVideoById" || prop === "cueVideoById") {
                      return (opts: string | { videoId: string; startSeconds?: number }) => {
                        currentVideoIdRef.current = typeof opts === "string" ? opts : opts.videoId
                        if (prop === "loadVideoById") target.loadVideoById?.(opts)
                        else target.cueVideoById?.(opts)
                      }
                    }
                    const value = Reflect.get(target, prop)
                    return typeof value === "function" ? value.bind(target) : value
                  },
                })
                callbacksRef.current.onReady(tracked)

                if (autoPlayOnMount) {
                  instance.loadVideoById?.({ videoId: targetVideoId, startSeconds: initialSeconds })
                  instance.playVideo?.()
                } else {
                  instance.cueVideoById?.({ videoId: targetVideoId, startSeconds: initialSeconds })
                }
                isFirstMountPlaybackHandled.current = true
                checkTrackChangeDirect(instance)
              }
            },
            onStateChange: (event) => {
              const state = getPlaybackState(event.data)
              if (state === "playing") startedSinceLoadRef.current = true
              callbacksRef.current.onStateChange(state)
              const instance = event.target || player || playerRef.current
              if (instance) checkTrackChangeDirect(instance)
            },
          },
        })
      })
      .catch((err) => {
        isInitializingRef.current = false
        callbacksRef.current.onError(-1)
        console.error("Failed to load direct YouTube API:", err)
      })
  }, [checkTrackChangeDirect, autoPlayOnMount, initialSeconds])

  useEffect(() => {
    if (!useFallbackDirect) return
    const cleanId = videoId?.trim()
    if (!cleanId) return

    if (!playerRef.current) {
      initDirectPlayer(cleanId)
    } else {
      if (cleanId === currentVideoIdRef.current) return
      currentVideoIdRef.current = cleanId
      playerRef.current.loadVideoById?.({ videoId: cleanId, startSeconds: 0 })
      playerRef.current.playVideo?.()
    }
  }, [useFallbackDirect, videoId, initDirectPlayer])

  // Watchdog: ensure track doesn't freeze in unstarted/paused state when auto-advancing.
  // Once the song has started, any pause is the listener's, so it is left alone.
  // Only a new song resets it: a crossfade's incoming player becomes the active one (and gets
  // autoPlayOnMount) while already playing the song it buffered.
  const watchedVideoIdRef = useRef<string | undefined>(undefined)
  useEffect(() => {
    if (watchedVideoIdRef.current !== videoId) {
      watchedVideoIdRef.current = videoId
      startedSinceLoadRef.current = false
    }
    if (!videoId || !autoPlayOnMount || !isFirstMountPlaybackHandled.current) return
    const timer = setTimeout(() => {
      if (startedSinceLoadRef.current) return
      const instance = playerRef.current
      if (instance && typeof instance.playVideo === "function") {
        instance.playVideo()
      }
    }, 1500)
    return () => clearTimeout(timer)
  }, [videoId, autoPlayOnMount])

  // Clean up on component unmount
  useEffect(() => {
    return () => {
      try {
        playerRef.current?.destroy()
      } catch {}
      playerRef.current = null
      isInitializingRef.current = false
      isBridgeReadyRef.current = false
    }
  }, [])

  return (
    <div
      ref={containerRef}
      className="hidden-youtube-player"
      aria-hidden="true"
      style={{
        position: "fixed",
        top: -9999,
        left: -9999,
        width: 200,
        height: 200,
        opacity: 0.001,
        pointerEvents: "none",
        overflow: "hidden",
        zIndex: -999,
      }}
    >
      {bridgeUrl && (
        <iframe
          ref={iframeRef}
          src={bridgeUrl}
          title="DOT Music Audio Engine"
          allow="autoplay; encrypted-media"
          referrerPolicy="strict-origin-when-cross-origin"
          tabIndex={-1}
          style={{
            width: 200,
            height: 200,
            border: "none",
            pointerEvents: "none",
          }}
        />
      )}
    </div>
  )
}
