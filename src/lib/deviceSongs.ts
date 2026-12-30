import { useEffect, useSyncExternalStore } from "react"
import { convertFileSrc, invoke } from "@tauri-apps/api/core"
import { listen } from "@tauri-apps/api/event"
import { isDeviceId } from "./deviceId"
import { artistOf, moreAfter, type DeviceFolder, type DeviceSong } from "./deviceLibrary"
import { plainCover } from "./plainCover"
import { isTauriEnvironment, type QueueSession, type SearchResult } from "./search"

/** The songs on this computer, shared by the On device page and the player. */

export interface DeviceState {
  /** The list as last scanned has been read. */
  loaded: boolean
  folders: DeviceFolder[]
  songs: DeviceSong[]
  /** Music files in formats the player can't open. */
  unplayable: number
  cutShort: boolean
  scanning: boolean
  /** Files read so far in this scan. */
  progress: { done: number; total: number } | null
  error: string | null
}

interface DeviceView {
  folders: DeviceFolder[]
  songs: DeviceSong[]
  unplayable: number
  cutShort: boolean
}

let state: DeviceState = {
  loaded: false,
  folders: [],
  songs: [],
  unplayable: 0,
  cutShort: false,
  scanning: false,
  progress: null,
  error: null,
}
let byId = new Map<string, DeviceSong>()
const listeners = new Set<() => void>()
const subscribe = (fn: () => void) => {
  listeners.add(fn)
  return () => void listeners.delete(fn)
}

function update(change: Partial<DeviceState>) {
  state = { ...state, ...change }
  if (change.songs) byId = new Map(change.songs.map((song) => [song.id, song]))
  listeners.forEach((fn) => fn())
}

const messageOf = (error: unknown) => (typeof error === "string" ? error : "Something went wrong while reading your music.")

let loading: Promise<void> | null = null

/** Reads the list as it was last scanned, once. */
export function ensureDeviceSongs(): Promise<void> {
  if (!isTauriEnvironment()) return Promise.resolve()
  loading ??= invoke<DeviceView>("device_library_load").then(
    (view) => {
      // A scan that finished first knows more.
      if (!state.loaded) update({ ...view, loaded: true })
    },
    (error: unknown) => {
      loading = null
      update({ error: messageOf(error) })
    },
  )
  return loading
}

let running: Promise<void> | null = null
let scanAgain = false

/** Looks through the chosen folders. A call during a scan has it run once more after. */
export function scanDeviceSongs(): Promise<void> {
  if (!isTauriEnvironment()) return Promise.resolve()
  if (running) {
    scanAgain = true
    return running
  }
  running = (async () => {
    update({ scanning: true, progress: null, error: null })
    const stop = await listen<{ done: number; total: number }>("device-library-progress", ({ payload }) =>
      update({ progress: payload }),
    ).catch(() => null)
    try {
      do {
        scanAgain = false
        update({ ...(await invoke<DeviceView>("device_library_scan")), loaded: true })
      } while (scanAgain)
    } catch (error) {
      update({ error: messageOf(error) })
    } finally {
      stop?.()
      running = null
      update({ scanning: false, progress: null })
    }
  })()
  return running
}

async function changeFolders(command: string) {
  try {
    if (await invoke<boolean>(command)) await scanDeviceSongs()
  } catch (error) {
    update({ error: messageOf(error) })
  }
}

/** Opens the folder picker; the folders picked are added and read. */
export const addDeviceFolders = () => changeFolders("device_library_add_folders")
/** Adds the whole home folder. */
export const addWholeComputer = () => changeFolders("device_library_add_computer")

/** Stops listing a folder; its files stay where they are. */
export async function removeDeviceFolder(path: string): Promise<void> {
  try {
    const { folders, songs } = await invoke<DeviceView>("device_library_remove_folder", { path })
    update({ folders, songs })
    // A scan already under way was started with the folder still in it.
    if (running) scanAgain = true
  } catch (error) {
    update({ error: messageOf(error) })
  }
}

export function useDeviceState(): DeviceState {
  return useSyncExternalStore(subscribe, () => state)
}

/** The file behind an id; undefined for YouTube songs and files that are gone. */
export function useDeviceSong(id: string | undefined): DeviceSong | undefined {
  const wanted = isDeviceId(id)
  useEffect(() => {
    if (wanted) void ensureDeviceSongs()
  }, [wanted])
  return useSyncExternalStore(subscribe, () => (id ? byId.get(id) : undefined))
}

/** The song with this id, once the list has been read. */
export async function findDeviceSong(id: string): Promise<DeviceSong | null> {
  if (!state.loaded) await ensureDeviceSongs()
  return byId.get(id) ?? null
}

export function deviceSongNow(id: string): DeviceSong | null {
  return byId.get(id) ?? null
}

/** Its picture as an address the page can show, or a drawn one. */
export function deviceCover(song: DeviceSong): string {
  return song.cover ? convertFileSrc(song.cover) : plainCover(song.album ?? song.title)
}

/** The song as the player and the queue know songs. */
export function toPlayable(song: DeviceSong): SearchResult {
  return {
    videoId: song.id,
    title: song.title,
    artist: artistOf(song),
    thumbnailUrl: deviceCover(song),
    itemType: "song",
  }
}

/** What to play after the listener's own songs run out: more of them. */
export async function moreDeviceSongs(session: QueueSession, limit: number): Promise<SearchResult[]> {
  const current = session.currentTrack?.videoId
  if (!current) return []
  await ensureDeviceSongs()
  const heard = new Set([...session.history, ...session.upcoming].map((track) => track.videoId))
  return moreAfter(state.songs, current, heard, limit).map(toPlayable)
}
