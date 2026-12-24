import { describe, expect, it, vi } from "vitest"

vi.mock("@tauri-apps/api/core", () => ({ invoke: vi.fn() }))
vi.mock("@tauri-apps/api/event", () => ({ listen: vi.fn(async () => () => {}) }))
vi.mock("./search", () => ({ isTauriEnvironment: () => true }))

import { isHiRes, playbackSourceFor } from "./playbackSource"

describe("playbackSourceFor", () => {
  it("streams from YouTube unless the song is downloaded", () => {
    expect(playbackSourceFor({ phase: "idle" }).kind).toBe("youtube")
    expect(playbackSourceFor({ phase: "active", progress: 0.5 }).kind).toBe("youtube")
    expect(playbackSourceFor({ phase: "failed", errorMessage: "x" }).kind).toBe("youtube")
    expect(playbackSourceFor({ phase: "completed" }).kind).toBe("youtube")
  })

  it("plays a finished download from the file, marking Hi-Res above CD quality", () => {
    const hi = playbackSourceFor({ phase: "completed", filePath: "/m/a.flac", sampleRate: 96_000, bitDepth: 24 })
    expect(hi).toEqual({
      kind: "download",
      hiRes: true,
      label: "Downloaded",
      detail: "Playing from your downloads · 24-bit / 96 kHz",
    })
    const cd = playbackSourceFor({ phase: "completed", filePath: "/m/b.flac", sampleRate: 44_100, bitDepth: 16 })
    expect(cd.kind).toBe("download")
    expect(cd.hiRes).toBe(false)
  })

  it("calls 24-bit or above-48 kHz Hi-Res, and CD quality not", () => {
    expect(isHiRes(44_100, 24)).toBe(true)
    expect(isHiRes(96_000, 16)).toBe(true)
    expect(isHiRes(48_000, 16)).toBe(false)
    expect(isHiRes(null, null)).toBe(false)
  })
})
