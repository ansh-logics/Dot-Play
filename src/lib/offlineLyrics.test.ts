import { describe, expect, it, vi } from "vitest"

vi.mock("@tauri-apps/api/core", () => ({ invoke: vi.fn(), convertFileSrc: (p: string) => p }))
vi.mock("@tauri-apps/api/event", () => ({ listen: vi.fn(async () => () => {}) }))

import { parseSavedLyrics } from "./offlineLyrics"

describe("parseSavedLyrics", () => {
  it("reads saved lyrics back, keeping word timing", () => {
    const saved = {
      synced: true,
      hasWordTiming: true,
      syncType: "word",
      lines: [{ id: 1, startTime: 1, endTime: 2, text: "Hi", words: [{ text: "Hi", startTime: 1, endTime: 2 }] }],
      source: "lrc.red",
    }
    expect(parseSavedLyrics(JSON.stringify(saved))).toEqual(saved)
  })

  it("rejects anything that isn't usable lyrics", () => {
    expect(parseSavedLyrics(null)).toBeNull()
    expect(parseSavedLyrics("{oops")).toBeNull()
    expect(parseSavedLyrics(JSON.stringify({ syncType: "unavailable", lines: [] }))).toBeNull()
    expect(parseSavedLyrics(JSON.stringify({ syncType: "line", lines: [] }))).toBeNull()
    expect(parseSavedLyrics(JSON.stringify([1, 2]))).toBeNull()
  })
})
