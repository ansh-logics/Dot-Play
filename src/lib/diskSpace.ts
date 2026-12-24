import { useCallback, useEffect, useState } from "react"
import { invoke } from "@tauri-apps/api/core"
import { isTauriEnvironment } from "./search"

/** Free and total space on the disk downloads are saved to. */
export interface DiskSpace {
  availableBytes: number
  totalBytes: number
}

/** Shares of the bar on the Downloads page, each 0..1 and adding up to at most 1. */
export interface StorageShares {
  downloads: number
  other: number
  free: number
}

/** Splits the disk into downloads, everything else, and free space (for the storage bar). */
export function storageShares(space: DiskSpace, downloadsBytes: number): StorageShares {
  const total = space.totalBytes
  if (!(total > 0)) return { downloads: 0, other: 0, free: 0 }
  const free = Math.min(1, Math.max(0, space.availableBytes / total))
  const used = 1 - free
  const downloads = Math.min(used, Math.max(0, downloadsBytes / total))
  return { downloads, other: Math.max(0, used - downloads), free }
}

/** Asks the app for the downloads disk's space; null outside the desktop app or on failure. */
export async function getDownloadsDiskSpace(): Promise<DiskSpace | null> {
  if (!isTauriEnvironment()) return null
  try {
    const space = await invoke<DiskSpace | null>("storage_downloads_space")
    return space && space.totalBytes > 0 ? space : null
  } catch {
    return null
  }
}

/** Disk space, read on mount and again whenever `refreshKey` changes (e.g. the downloads' size). */
export function useDownloadsDiskSpace(refreshKey: number): { space: DiskSpace | null; refresh: () => void } {
  const [space, setSpace] = useState<DiskSpace | null>(null)
  const [tick, setTick] = useState(0)
  const refresh = useCallback(() => setTick((t) => t + 1), [])

  useEffect(() => {
    let cancelled = false
    void getDownloadsDiskSpace().then((next) => {
      if (!cancelled) setSpace(next)
    })
    return () => {
      cancelled = true
    }
  }, [refreshKey, tick])

  return { space, refresh }
}
