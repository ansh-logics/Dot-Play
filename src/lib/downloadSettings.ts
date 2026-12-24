import { useCallback, useEffect, useState, useSyncExternalStore } from "react"
import { invoke } from "@tauri-apps/api/core"
import type { QualityTier } from "./downloads"
import { isTauriEnvironment } from "./search"

/** How downloads behave, chosen on the Downloads page and kept on this device. */
export interface DownloadSettings {
  /** The quality asked for first. */
  quality: QualityTier
  /** When that quality isn't there, take the next one down instead of failing. */
  allowLower: boolean
  /** Download songs by themselves once enough of them has been heard. */
  autoDownload: boolean
  /** Share of a song heard before it downloads by itself (0.3, 0.5 or 1 for the whole song). */
  autoAfter: number
  /** Quality for those automatic downloads (often smaller than manual ones). */
  autoQuality: QualityTier
  /** Optional server ID to download from manually, or null for automatic order. */
  preferredProvider: string | null
  /** How many downloads run at the same time (1 to 4). */
  concurrency: number
}

export const DEFAULT_DOWNLOAD_SETTINGS: DownloadSettings = {
  quality: "hi_res_lossless",
  allowLower: true,
  autoDownload: false,
  autoAfter: 0.3,
  autoQuality: "lossless",
  preferredProvider: null,
  concurrency: 2,
}

export const AUTO_AFTER_CHOICES = [0.3, 0.5, 1] as const

const KEY = "dot_download_settings_v1"
const TIERS: QualityTier[] = ["hi_res_lossless", "lossless", "standard"]

/** Settings from stored JSON, with anything missing or wrong set to its default. */
export function sanitizeDownloadSettings(value: unknown): DownloadSettings {
  const raw = value && typeof value === "object" && !Array.isArray(value) ? (value as Partial<DownloadSettings>) : {}
  const tier = (v: unknown, fallback: QualityTier) => (TIERS.includes(v as QualityTier) ? (v as QualityTier) : fallback)
  return {
    quality: tier(raw.quality, DEFAULT_DOWNLOAD_SETTINGS.quality),
    allowLower: typeof raw.allowLower === "boolean" ? raw.allowLower : DEFAULT_DOWNLOAD_SETTINGS.allowLower,
    autoDownload: typeof raw.autoDownload === "boolean" ? raw.autoDownload : DEFAULT_DOWNLOAD_SETTINGS.autoDownload,
    autoAfter: AUTO_AFTER_CHOICES.includes(raw.autoAfter as (typeof AUTO_AFTER_CHOICES)[number])
      ? (raw.autoAfter as number)
      : DEFAULT_DOWNLOAD_SETTINGS.autoAfter,
    autoQuality: tier(raw.autoQuality, DEFAULT_DOWNLOAD_SETTINGS.autoQuality),
    preferredProvider:
      typeof raw.preferredProvider === "string" && raw.preferredProvider.trim().length > 0
        ? raw.preferredProvider.trim()
        : null,
    concurrency:
      typeof raw.concurrency === "number" && Number.isFinite(raw.concurrency)
        ? Math.min(4, Math.max(1, Math.round(raw.concurrency)))
        : DEFAULT_DOWNLOAD_SETTINGS.concurrency,
  }
}

let current: DownloadSettings | null = null
const listeners = new Set<() => void>()

/** The current settings (read once from storage). */
export function readDownloadSettings(): DownloadSettings {
  if (current) return current
  let parsed: unknown = null
  try {
    const raw = typeof localStorage !== "undefined" ? localStorage.getItem(KEY) : null
    parsed = raw ? JSON.parse(raw) : null
  } catch {
    parsed = null
  }
  current = sanitizeDownloadSettings(parsed)
  return current
}

/** Changes some settings and keeps them. */
export function saveDownloadSettings(patch: Partial<DownloadSettings>): DownloadSettings {
  current = sanitizeDownloadSettings({ ...readDownloadSettings(), ...patch })
  try {
    localStorage.setItem(KEY, JSON.stringify(current))
  } catch {
    // Kept for this session only.
  }
  listeners.forEach((fn) => fn())
  return current
}

export function useDownloadSettings(): DownloadSettings {
  return useSyncExternalStore(
    (fn) => {
      listeners.add(fn)
      return () => listeners.delete(fn)
    },
    readDownloadSettings,
  )
}

// ---------- Download folder (kept by the app itself; picked with the system picker) ----------

export interface DownloadFolder {
  path: string
  /** The listener chose it; false means the app's own folder. */
  isCustom: boolean
}

/** The folder new downloads are saved to, once known; null means "the app's default". */
let saveDir: string | null = null

/** Where enqueue should save to: the chosen folder, or undefined for the app's default. */
export function chosenSaveDir(): string | undefined {
  return saveDir ?? undefined
}

function remember(folder: DownloadFolder | null): DownloadFolder | null {
  saveDir = folder?.isCustom ? folder.path : null
  return folder
}

export async function getDownloadFolder(): Promise<DownloadFolder | null> {
  if (!isTauriEnvironment()) return null
  try {
    return remember(await invoke<DownloadFolder | null>("storage_download_folder"))
  } catch {
    return null
  }
}

/** Opens the folder picker. Resolves to the new folder, or null when nothing was picked. */
export async function chooseDownloadFolder(): Promise<DownloadFolder | null> {
  const folder = await invoke<DownloadFolder | null>("storage_choose_download_folder")
  return folder ? remember(folder) : null
}

export async function resetDownloadFolder(): Promise<DownloadFolder | null> {
  return remember(await invoke<DownloadFolder | null>("storage_reset_download_folder"))
}

/** The folder, plus choose/reset with an error message when one fails. */
export function useDownloadFolder() {
  const [folder, setFolder] = useState<DownloadFolder | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    let cancelled = false
    void getDownloadFolder().then((f) => {
      if (!cancelled) setFolder(f)
    })
    return () => {
      cancelled = true
    }
  }, [])

  const run = useCallback(async (action: () => Promise<DownloadFolder | null>, keepOnNull: boolean) => {
    setBusy(true)
    setError(null)
    try {
      const next = await action()
      if (next || !keepOnNull) setFolder(next)
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setBusy(false)
    }
  }, [])

  const choose = useCallback(() => run(chooseDownloadFolder, true), [run])
  const reset = useCallback(() => run(resetDownloadFolder, false), [run])
  return { folder, error, busy, choose, reset }
}

/** Test helper. */
export function resetDownloadSettingsForTest(): void {
  current = null
  saveDir = null
  listeners.clear()
}
