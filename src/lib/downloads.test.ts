import { beforeEach, describe, expect, it, vi } from "vitest"
import type { SearchResult } from "./search"

const invokeMock = vi.fn()
const listenMock = vi.fn<(...args: unknown[]) => Promise<() => void>>(async () => () => {})

vi.mock("@tauri-apps/api/core", () => ({
  invoke: (...args: unknown[]) => invokeMock(...args),
  convertFileSrc: (path: string) => `asset://localhost/${path}`,
}))

vi.mock("@tauri-apps/api/event", () => ({
  listen: (...args: unknown[]) => listenMock(...args),
}))

vi.mock("./search", () => ({
  isTauriEnvironment: () => true,
}))

import type { DownloadJob, DownloadedTrack } from "./downloads"
import {
  applyJobUpdate,
  buildDownloadsPage,
  cancelDownload,
  clearAllDownloads,
  pendingDownloads,
  resumeDownloads,
  downloadAll,
  downloadSummary,
  onDownloadCompleted,
  onDownloadRemoved,
  removeOfflineTrack,
  setLocalCover,
  offlineFileFor,
  refreshDownloads,
  dismissDownload,
  downloadArtFor,
  downloadPhaseLabel,
  rememberDownloadArt,
  enqueueDownload,
  setDownloadConcurrency,
  formatBytes,
  formatDownloadError,
  formatHeaderDuration,
  formatQualityLabel,
  resetDownloadsForTest,
  trackToDownloadRef,
} from "./downloads"

const sampleTrack: SearchResult = {
  videoId: "abc123",
  title: "Midnight City",
  artist: "M83",
  thumbnailUrl: "https://example.com/art.jpg",
}

describe("downloads store", () => {
  beforeEach(() => {
    invokeMock.mockReset()
    listenMock.mockClear()
    resetDownloadsForTest()
  })

  it("maps SearchResult to canonical TrackRef", () => {
    expect(trackToDownloadRef(sampleTrack)).toEqual({
      id: "abc123",
      title: "Midnight City",
      artist: "M83",
    })
  })

  it("formats quality labels cleanly", () => {
    expect(formatQualityLabel(96_000, 24)).toBe("24-bit / 96 kHz")
    expect(formatQualityLabel(44_100, 16)).toBe("16-bit / 44.1 kHz")
    expect(formatQualityLabel(null, 24)).toBeNull()
  })

  it("formats structured backend errors", () => {
    expect(formatDownloadError({ kind: "not_found" })).toMatch(/No download source/)
    expect(formatDownloadError({ kind: "network", message: "offline" })).toBe("Network error: offline")
  })

  it("formats bytes and header duration accurately", () => {
    expect(formatBytes(0)).toBe("0 B")
    expect(formatBytes(1536)).toBe("1.5 KB")
    expect(formatBytes(10 * 1024 * 1024)).toBe("10.00 MB")
    expect(
      formatHeaderDuration({
        container: "flac",
        sampleRate: 96_000,
        bitDepth: 24,
        channels: 2,
        totalSamples: 96_000 * 185,
        detectedTier: "hi_res_lossless",
      }),
    ).toBe("3:05")
  })

  it("never lets a stale queued return value overwrite a newer terminal event", () => {
    const track = trackToDownloadRef(sampleTrack)
    expect(
      applyJobUpdate({
        jobId: "dl-race",
        track,
        targetQuality: "hi_res_lossless",
        providerId: null,
        status: { state: "failed", error: { kind: "not_found" } },
      }),
    ).toBe(true)

    expect(
      applyJobUpdate({
        jobId: "dl-race",
        track,
        targetQuality: "hi_res_lossless",
        providerId: null,
        status: { state: "queued" },
      }),
    ).toBe(false)
  })

  it("enqueues Hi-Res download and cancels via Tauri commands", async () => {
    invokeMock.mockImplementation(async (cmd: string) => {
      if (cmd === "downloads_list_offline") return []
      if (cmd === "downloads_enqueue") {
        return {
          jobId: "dl-1",
          track: trackToDownloadRef(sampleTrack),
          targetQuality: "hi_res_lossless",
          providerId: null,
          status: { state: "queued" },
        }
      }
      if (cmd === "downloads_cancel") return true
      return null
    })

    const job = await enqueueDownload(sampleTrack)
    expect(job?.jobId).toBe("dl-1")
    expect(invokeMock).toHaveBeenCalledWith("downloads_enqueue", {
      track: { id: "abc123", title: "Midnight City", artist: "M83" },
      quality: "hi_res_lossless",
      // The default from Download settings: a lower quality when Hi-Res isn't there.
      allowQualityFallback: true,
    })

    const cancelled = await cancelDownload("dl-1")
    expect(cancelled).toBe(true)
    expect(invokeMock).toHaveBeenCalledWith("downloads_cancel", { jobId: "dl-1" })
  })

  it("accepts progress and completion updates without throwing", () => {
    expect(() =>
      applyJobUpdate({
        jobId: "dl-2",
        track: trackToDownloadRef(sampleTrack),
        targetQuality: "hi_res_lossless",
        providerId: "direct_url",
        status: { state: "downloading", bytes_received: 50, total_bytes: 100 },
      }),
    ).not.toThrow()
    expect(() =>
      applyJobUpdate({
        jobId: "dl-2",
        track: trackToDownloadRef(sampleTrack),
        targetQuality: "hi_res_lossless",
        providerId: "direct_url",
        status: {
          state: "completed",
          file_path: "/tmp/song.flac",
          verification: {
            valid: true,
            meetsTargetQuality: true,
            header: {
              container: "flac",
              sampleRate: 96_000,
              bitDepth: 24,
              channels: 2,
              totalSamples: 96_000,
              detectedTier: "hi_res_lossless",
            },
            reason: null,
          },
        },
      }),
    ).not.toThrow()
  })
})

const job = (jobId: string, trackId: string, status: DownloadJob["status"]): DownloadJob => ({
  jobId,
  track: { id: trackId, title: `Song ${trackId}`, artist: "Artist" },
  targetQuality: "hi_res_lossless",
  providerId: "secret-source",
  status,
})

const saved = (trackId: string, at: number, bytes = 1000): DownloadedTrack => ({
  trackId,
  title: `Song ${trackId}`,
  artist: "Artist",
  album: null,
  durationMs: null,
  providerId: "secret-source",
  filePath: `/music/${trackId}.flac`,
  quality: "lossless",
  sampleRate: 44_100,
  bitDepth: 16,
  fileBytes: bytes,
  verified: true,
  downloadedAtUnix: at,
})

describe("downloads page model", () => {
  beforeEach(() => {
    invokeMock.mockReset()
    resetDownloadsForTest()
  })

  it("lists running jobs oldest first with their step and progress", () => {
    // jobs arrive newest first, as the store gives them
    const page = buildDownloadsPage(
      [
        job("j3", "c", { state: "verifying" }),
        job("j2", "b", { state: "downloading", bytes_received: 250, total_bytes: 1000 }),
        job("j1", "a", { state: "queued" }),
      ],
      [],
    )
    expect(page.active.map((r) => r.job.jobId)).toEqual(["j1", "j2", "j3"])
    expect(page.active.map((r) => r.phase)).toEqual(["waiting", "downloading", "finishing"])
    expect(page.active[1].progress).toBe(0.25)
    expect(page.active[0].progress).toBeNull()
  })

  it("has no progress when the total size is unknown", () => {
    const page = buildDownloadsPage([job("j1", "a", { state: "downloading", bytes_received: 50, total_bytes: null })], [])
    expect(page.active[0].progress).toBeNull()
    expect(page.active[0].bytesReceived).toBe(50)
  })

  it("leaves completed and cancelled jobs out of the running list", () => {
    const verification = { valid: true, meetsTargetQuality: true, header: null, reason: null }
    const page = buildDownloadsPage(
      [
        job("j2", "b", { state: "cancelled" }),
        job("j1", "a", { state: "completed", file_path: "/x.flac", verification }),
      ],
      [],
    )
    expect(page.active).toEqual([])
    expect(page.failed).toEqual([])
  })

  it("shows only the newest failure per track, and none once it is running again or saved", () => {
    const page = buildDownloadsPage(
      [
        job("j5", "a", { state: "failed", error: { kind: "timeout" } }),
        job("j4", "a", { state: "failed", error: { kind: "not_found" } }),
        job("j3", "b", { state: "queued" }),
        job("j2", "b", { state: "failed", error: { kind: "timeout" } }),
        job("j1", "c", { state: "failed", error: { kind: "timeout" } }),
      ],
      [saved("c", 10)],
    )
    expect(page.failed.map((r) => r.job.jobId)).toEqual(["j5"])
    expect(page.failed[0].message).toBe("Download timed out")
  })

  it("sorts saved tracks newest first and adds up their size", () => {
    const page = buildDownloadsPage([], [saved("a", 10, 100), saved("b", 30, 200), saved("c", 20, 300)])
    expect(page.saved.map((t) => t.trackId)).toEqual(["b", "c", "a"])
    expect(page.savedBytes).toBe(600)
  })

  it("names each step without source or quality", () => {
    expect(["waiting", "starting", "downloading", "finishing"].map((p) => downloadPhaseLabel(p as never))).toEqual([
      "Waiting",
      "Starting",
      "Downloading",
      "Finishing",
    ])
  })

  it("dismissing a failed job removes it and keeps it hidden from later updates", () => {
    applyJobUpdate(job("j1", "a", { state: "failed", error: { kind: "timeout" } }))
    dismissDownload("j1")
    expect(applyJobUpdate(job("j1", "a", { state: "failed", error: { kind: "timeout" } }))).toBe(false)
  })
})

describe("download artwork", () => {
  beforeEach(() => {
    const data = new Map<string, string>()
    vi.stubGlobal("localStorage", {
      getItem: (k: string) => data.get(k) ?? null,
      setItem: (k: string, v: string) => void data.set(k, v),
      removeItem: (k: string) => void data.delete(k),
    })
    resetDownloadsForTest()
  })

  it("changes download concurrency and clamps it to 1..4", async () => {
    invokeMock.mockImplementation(async (cmd: string, args?: { maxConcurrency?: number }) => {
      if (cmd === "downloads_set_max_concurrency") return args?.maxConcurrency
      return undefined
    })
    expect(await setDownloadConcurrency(9)).toBe(4)
    expect(await setDownloadConcurrency(0)).toBe(1)
    expect(await setDownloadConcurrency(3)).toBe(3)
    const calls = invokeMock.mock.calls
      .filter((c) => c[0] === "downloads_set_max_concurrency")
      .map((c) => c[1])
    expect(calls).toEqual([{ maxConcurrency: 4 }, { maxConcurrency: 1 }, { maxConcurrency: 3 }])
  })

  it("remembers a cover, falls back to the YouTube frame, else nothing", () => {
    rememberDownloadArt("abc123", "https://example.com/art.jpg")
    expect(downloadArtFor("abc123")).toBe("https://example.com/art.jpg")
    expect(downloadArtFor("dQw4w9WgXcQ")).toBe("https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg")
    expect(downloadArtFor("direct-123")).toBe("")
    expect(downloadArtFor("__proto__")).toBe("")
  })

  it("keeps covers across a restart", () => {
    rememberDownloadArt("abc123", "https://example.com/art.jpg")
    resetDownloadsForTest()
    expect(downloadArtFor("abc123")).toBe("https://example.com/art.jpg")
  })
})

describe("clear all downloads", () => {
  beforeEach(() => {
    invokeMock.mockReset()
    resetDownloadsForTest()
  })

  it("deletes every saved song and counts the ones that fail", async () => {
    invokeMock.mockImplementation(async (cmd: string, args?: { trackId?: string }) => {
      if (cmd === "downloads_get_queue") return { maxConcurrency: 1, jobs: [] }
      if (cmd === "downloads_list_offline") return [saved("a", 1), saved("b", 2), saved("c", 3)]
      if (cmd === "downloads_list_providers") return []
      if (cmd === "downloads_remove_offline" && args?.trackId === "b") throw new Error("locked")
      return undefined
    })
    await refreshDownloads()
    expect(await clearAllDownloads()).toBe(1)
    const removed = invokeMock.mock.calls.filter((c) => c[0] === "downloads_remove_offline").map((c) => c[1])
    expect(removed).toEqual([
      { trackId: "a", deleteFile: true },
      { trackId: "b", deleteFile: true },
      { trackId: "c", deleteFile: true },
    ])
    expect(offlineFileFor("a")).toBeNull()
    expect(offlineFileFor("b")).not.toBeNull()
  })
})

describe("download hooks, covers and Download all", () => {
  beforeEach(() => {
    invokeMock.mockReset()
    resetDownloadsForTest()
  })

  const verification = { valid: true, meetsTargetQuality: true, header: null, reason: null }

  it("tells listeners once when a download finishes", () => {
    const seen: string[] = []
    onDownloadCompleted((j) => seen.push(j.jobId))
    applyJobUpdate(job("j1", "a", { state: "downloading", bytes_received: 1, total_bytes: 10 }))
    applyJobUpdate(job("j1", "a", { state: "completed", file_path: "/m/a.flac", verification }))
    applyJobUpdate(job("j1", "a", { state: "completed", file_path: "/m/a.flac", verification }))
    expect(seen).toEqual(["j1"])
  })

  it("tells listeners which song was deleted, with its file", async () => {
    invokeMock.mockImplementation(async (cmd: string) => {
      if (cmd === "downloads_get_queue") return { maxConcurrency: 1, jobs: [] }
      if (cmd === "downloads_list_offline") return [saved("a", 1)]
      if (cmd === "downloads_list_providers") return []
      return undefined
    })
    await refreshDownloads()
    const removed: string[] = []
    onDownloadRemoved((e) => removed.push(e.filePath))
    await removeOfflineTrack("a", true)
    expect(removed).toEqual(["/music/a.flac"])
  })

  it("shows a saved cover file before the web one", () => {
    rememberDownloadArt("abc123", "https://example.com/art.jpg")
    setLocalCover("abc123", "/music/abc123.jpg")
    expect(downloadArtFor("abc123")).toBe("asset://localhost//music/abc123.jpg")
    setLocalCover("abc123", null)
    expect(downloadArtFor("abc123")).toBe("https://example.com/art.jpg")
  })

  it("Download all queues only songs not downloaded or on their way", async () => {
    invokeMock.mockImplementation(async (cmd: string, args?: { track?: { id: string } }) => {
      if (cmd === "downloads_get_queue") return { maxConcurrency: 1, jobs: [] }
      if (cmd === "downloads_list_offline") return [saved("a", 1)]
      if (cmd === "downloads_list_providers") return []
      if (cmd === "downloads_enqueue") return job(`job-${args?.track?.id}`, args!.track!.id, { state: "queued" })
      return undefined
    })
    await refreshDownloads()
    const tracks = ["a", "b", "c"].map((id) => ({ videoId: id, title: id, artist: "x", thumbnailUrl: "" }))
    expect(await downloadAll(tracks)).toBe(2)
    expect(await downloadAll(tracks)).toBe(0)
    expect(downloadSummary(["a", "b", "c", "d"])).toEqual({ total: 4, done: 1, active: 2 })
  })
})

describe("resuming unfinished downloads", () => {
  beforeEach(() => {
    const data = new Map<string, string>()
    vi.stubGlobal("localStorage", {
      getItem: (k: string) => data.get(k) ?? null,
      setItem: (k: string, v: string) => void data.set(k, v),
      removeItem: (k: string) => void data.delete(k),
    })
    invokeMock.mockReset()
    resetDownloadsForTest()
  })

  const verification = { valid: true, meetsTargetQuality: true, header: null, reason: null }

  it("keeps queued songs until they finish, then forgets them", async () => {
    invokeMock.mockImplementation(async (cmd: string, args?: { track?: { id: string } }) => {
      if (cmd === "downloads_get_queue") return { maxConcurrency: 1, jobs: [] }
      if (cmd === "downloads_list_offline" || cmd === "downloads_list_providers") return []
      if (cmd === "downloads_enqueue") return job(`job-${args!.track!.id}`, args!.track!.id, { state: "queued" })
      return undefined
    })
    await enqueueDownload({ videoId: "a", title: "A", artist: "x", thumbnailUrl: "" })
    await enqueueDownload({ videoId: "b", title: "B", artist: "x", thumbnailUrl: "" })
    expect(pendingDownloads().map((p) => p.track.id)).toEqual(["a", "b"])
    applyJobUpdate(job("job-a", "a", { state: "completed", file_path: "/m/a.flac", verification }))
    applyJobUpdate(job("job-b", "b", { state: "failed", error: { kind: "timeout" } }))
    expect(pendingDownloads()).toEqual([])
  })

  it("re-queues unfinished songs after a restart, skipping ones already downloaded", async () => {
    localStorage.setItem(
      "dot_download_pending_v1",
      JSON.stringify({
        b: { track: { id: "b", title: "B", artist: "x" }, quality: "lossless", allowLower: false, at: 2 },
        a: { track: { id: "a", title: "A", artist: "x" }, quality: "hi_res_lossless", allowLower: true, at: 1 },
        c: { track: { id: "c", title: "C", artist: "x" }, quality: "lossless", allowLower: true, at: 3 },
      }),
    )
    invokeMock.mockImplementation(async (cmd: string, args?: { track?: { id: string } }) => {
      if (cmd === "downloads_get_queue") return { maxConcurrency: 1, jobs: [] }
      if (cmd === "downloads_list_offline") return [saved("c", 1)]
      if (cmd === "downloads_list_providers") return []
      if (cmd === "downloads_enqueue") return job(`job-${args!.track!.id}`, args!.track!.id, { state: "queued" })
      return null
    })
    expect(await resumeDownloads()).toBe(2)
    const enqueued = invokeMock.mock.calls.filter((c) => c[0] === "downloads_enqueue").map((c) => c[1])
    expect(enqueued).toEqual([
      { track: { id: "a", title: "A", artist: "x" }, quality: "hi_res_lossless", allowQualityFallback: true },
      { track: { id: "b", title: "B", artist: "x" }, quality: "lossless", allowQualityFallback: false },
    ])
    expect(await resumeDownloads()).toBe(0)
  })
})
