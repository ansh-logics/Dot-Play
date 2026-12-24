import { describe, expect, it, vi } from "vitest"

vi.mock("@tauri-apps/api/core", () => ({ invoke: vi.fn(), convertFileSrc: (p: string) => p }))
vi.mock("@tauri-apps/api/event", () => ({ listen: vi.fn(async () => () => {}) }))

import { coverCandidates, lyricsToLrc, needsExtras, saveFirstCover } from "./offlineExtras"
import type { TrackLyrics } from "./lyrics"

const line = (startTime: number, text: string) => ({ id: startTime, startTime, endTime: startTime + 2, text })

describe("lyricsToLrc", () => {
  it("writes timed lines for synced lyrics", () => {
    const lyrics: TrackLyrics = {
      synced: true,
      hasWordTiming: false,
      syncType: "line",
      lines: [line(1.5, "First"), line(65.25, "Second")],
      source: "x",
    }
    expect(lyricsToLrc(lyrics, "Song", "Artist")).toBe("[ti:Song]\n[ar:Artist]\n[00:01.50]First\n[01:05.25]Second\n")
  })

  it("writes the plain text for unsynced lyrics, and nothing when there are none", () => {
    const plain: TrackLyrics = { synced: false, hasWordTiming: false, syncType: "plain", lines: [], plainText: "la la\nla", source: "x" }
    expect(lyricsToLrc(plain, "S", "A")).toBe("[ti:S]\n[ar:A]\nla la\nla\n")
    const none: TrackLyrics = { synced: false, hasWordTiming: false, syncType: "unavailable", lines: [], source: "unavailable" }
    expect(lyricsToLrc(none, "S", "A")).toBeNull()
  })
})

describe("needsExtras", () => {
  const day = 24 * 60 * 60 * 1000
  it("saves a song never tried, and nothing once both parts are saved", () => {
    expect(needsExtras(null, 0)).toBe(true)
    expect(needsExtras({ cover: "/c.jpg", lyrics: true, at: 0 }, 10 * day)).toBe(false)
  })

  it("tries a missing part again only after a day", () => {
    expect(needsExtras({ cover: "/c.jpg", lyrics: false, at: 0 }, day - 1)).toBe(false)
    expect(needsExtras({ cover: "/c.jpg", lyrics: false, at: 0 }, day)).toBe(true)
  })
})

describe("saving covers", () => {
  it("falls back from the song's artwork to its video frame", () => {
    const urls = coverCandidates("https://example.com/a.jpg", "dQw4w9WgXcQ")
    expect(urls).toContain("https://example.com/a.jpg")
    expect(urls.at(-1)).toBe("https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg")
    expect(coverCandidates("", "direct-1")).toEqual([])
  })

  it("tries the next address, then goes round again", async () => {
    const tried: string[] = []
    const save = async (url: string) => {
      tried.push(url)
      if (tried.length === 1) throw new Error("offline")
      return tried.length === 4 ? "/m/a.jpg" : null
    }
    expect(await saveFirstCover(["a", "b"], save, [0, 1])).toBe("/m/a.jpg")
    expect(tried).toEqual(["a", "b", "a", "b"])
  })

  it("gives up after the last round, and always retries a missing cover later", async () => {
    expect(await saveFirstCover(["a"], async () => null, [0, 1])).toBeNull()
    expect(needsExtras({ cover: null, lyrics: true, at: 0 }, 1)).toBe(true)
  })
})
