import { beforeEach, describe, expect, it, vi } from "vitest"

vi.mock("@tauri-apps/api/core", () => ({ invoke: vi.fn(), convertFileSrc: (p: string) => p }))
vi.mock("@tauri-apps/api/event", () => ({ listen: vi.fn(async () => () => {}) }))

import {
  DEFAULT_DOWNLOAD_SETTINGS,
  readDownloadSettings,
  resetDownloadSettingsForTest,
  sanitizeDownloadSettings,
  saveDownloadSettings,
} from "./downloadSettings"
import { secondsBeforeAutoDownload } from "./useAutoDownload"

describe("download settings", () => {
  beforeEach(() => {
    const data = new Map<string, string>()
    vi.stubGlobal("localStorage", {
      getItem: (k: string) => data.get(k) ?? null,
      setItem: (k: string, v: string) => void data.set(k, v),
      removeItem: (k: string) => void data.delete(k),
    })
    resetDownloadSettingsForTest()
  })

  it("starts with Hi-Res, lower quality allowed and auto-download off", () => {
    expect(readDownloadSettings()).toEqual(DEFAULT_DOWNLOAD_SETTINGS)
    expect(DEFAULT_DOWNLOAD_SETTINGS).toMatchObject({ quality: "hi_res_lossless", allowLower: true, autoDownload: false })
  })

  it("keeps changes across a restart", () => {
    saveDownloadSettings({ quality: "lossless", autoDownload: true, autoAfter: 0.5 })
    resetDownloadSettingsForTest()
    expect(readDownloadSettings()).toMatchObject({ quality: "lossless", autoDownload: true, autoAfter: 0.5 })
  })

  it("keeps the number of downloads at once between 1 and 4", () => {
    expect(sanitizeDownloadSettings({ concurrency: 9 }).concurrency).toBe(4)
    expect(sanitizeDownloadSettings({ concurrency: 0 }).concurrency).toBe(1)
    expect(sanitizeDownloadSettings({ concurrency: 3 }).concurrency).toBe(3)
    expect(sanitizeDownloadSettings({ concurrency: "fast" }).concurrency).toBe(2)
  })

  it("puts anything broken back to its default", () => {
    expect(sanitizeDownloadSettings({ quality: "ultra", allowLower: "yes", autoAfter: 0.42, autoQuality: 5 })).toEqual(
      DEFAULT_DOWNLOAD_SETTINGS,
    )
    expect(sanitizeDownloadSettings("nope")).toEqual(DEFAULT_DOWNLOAD_SETTINGS)
  })
})

describe("secondsBeforeAutoDownload", () => {
  it("is the chosen share of the song", () => {
    expect(secondsBeforeAutoDownload(200, 0.3)).toBe(60)
    expect(secondsBeforeAutoDownload(200, 0.5)).toBe(100)
  })

  it("is all but the last 2 seconds for the whole song", () => {
    expect(secondsBeforeAutoDownload(200, 1)).toBe(198)
  })

  it("is never under 10 seconds, and never for an unknown length", () => {
    expect(secondsBeforeAutoDownload(20, 0.3)).toBe(10)
    expect(secondsBeforeAutoDownload(0, 0.3)).toBeNull()
  })
})
