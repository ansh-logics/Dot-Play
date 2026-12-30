import { useEffect, useSyncExternalStore } from "react"
import { invoke } from "@tauri-apps/api/core"
import { isDeviceId } from "./deviceId"
import { isTauriEnvironment } from "./search"

/** YouTube Music's like states, as its API spells them. */
export type LikeStatus = "LIKE" | "DISLIKE" | "INDIFFERENT"

/**
 * Which songs the signed-in user likes, shared by every heart in the app (player, sidebar,
 * menu bar, right-click menu) so they always agree. Filled in lazily per song from YouTube
 * Music, and changed optimistically: the heart fills at once and springs back if the
 * request fails.
 */
const statuses = new Map<string, LikeStatus>()
const inFlight = new Set<string>()
/** Bumped per song on every change, so a slow answer can't overwrite a newer click. */
const versions = new Map<string, number>()
/** Bumped on sign-out, so a lookup still running for the old account is thrown away. */
let accountEpoch = 0
const listeners = new Set<() => void>()

const notify = () => listeners.forEach((fn) => fn())
const subscribe = (fn: () => void) => {
  listeners.add(fn)
  return () => listeners.delete(fn)
}

function set(videoId: string, status: LikeStatus) {
  if (statuses.get(videoId) === status) return
  statuses.set(videoId, status)
  notify()
}

async function load(videoId: string) {
  if (!isTauriEnvironment() || isDeviceId(videoId) || statuses.has(videoId) || inFlight.has(videoId)) return
  inFlight.add(videoId)
  const version = versions.get(videoId) ?? 0
  const epoch = accountEpoch
  try {
    const status = await invoke<LikeStatus>("get_like_status", { videoId })
    // A click while this was loading already decided the state; a sign-out made it stale.
    if (epoch === accountEpoch && (versions.get(videoId) ?? 0) === version) set(videoId, status)
  } catch {
    // Unknown stays unknown; the next look at this song asks again.
  } finally {
    if (epoch === accountEpoch) inFlight.delete(videoId)
  }
}

/** The like state of a song, fetched the first time it's asked for. Undefined until known. */
export function useLikeStatus(videoId: string | undefined, enabled: boolean): LikeStatus | undefined {
  const status = useSyncExternalStore(subscribe, () => (videoId ? statuses.get(videoId) : undefined))
  useEffect(() => {
    if (enabled && videoId) void load(videoId)
  }, [videoId, enabled])
  return enabled ? status : undefined
}

/** Sets a song's rating. Rejects (after putting the old state back) when YouTube Music refuses. */
async function rate(videoId: string, next: LikeStatus): Promise<void> {
  const previous = statuses.get(videoId)
  const version = (versions.get(videoId) ?? 0) + 1
  versions.set(videoId, version)
  set(videoId, next)
  try {
    await invoke("rate_song", { videoId, rating: next })
  } catch (error) {
    if (versions.get(videoId) === version) {
      if (previous) set(videoId, previous)
      else {
        statuses.delete(videoId)
        notify()
      }
    }
    throw error
  }
}

/** Whether a rating failed because YouTube Music no longer accepts the saved sign-in (library.rs). */
export const isSignInExpired = (error: unknown): boolean => String(error).startsWith("Sign-in expired")

/** Likes or unlikes a song. Rejects (after putting the old state back) when YouTube Music refuses. */
export const setLiked = (videoId: string, liked: boolean): Promise<void> =>
  rate(videoId, liked ? "LIKE" : "INDIFFERENT")

/** Dislikes a song or takes the dislike back. A disliked song is no longer liked. */
export const setDisliked = (videoId: string, disliked: boolean): Promise<void> =>
  rate(videoId, disliked ? "DISLIKE" : "INDIFFERENT")

export const isLiked = (videoId: string) => statuses.get(videoId) === "LIKE"

export const isDisliked = (videoId: string) => statuses.get(videoId) === "DISLIKE"

/** Every song known to be liked so far (songs are looked up as they are shown). */
export const likedIds = (): string[] => [...statuses].filter(([, status]) => status === "LIKE").map(([id]) => id)

/** Forgets every song's state, on sign-out. */
export function clearLikes() {
  accountEpoch++
  statuses.clear()
  versions.clear()
  inFlight.clear()
  notify()
}
