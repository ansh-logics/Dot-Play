import { describe, expect, it } from "vitest"
import { fromFile } from "./deviceLyrics"
import { getFallbackArtwork, optimizeThumbnailUrl } from "./imagePipeline"
import { deviceSourceFor } from "./playbackSource"
import { buildListen } from "./scrobble"
import { shareUrl } from "./shareLink"
import { cacheTrack, getCachedTrack } from "./trackCache"

const track = { videoId: "device:abc", title: "River", artist: "Asha", thumbnailUrl: "asset://localhost/a.jpg" }

describe("a song from this computer", () => {
  it("never becomes a YouTube address", () => {
    expect(shareUrl(track)).toBeNull()
    expect(getFallbackArtwork(track.videoId)).toBe("")
    expect(optimizeThumbnailUrl("", track.videoId, "hero")).toBe("")
    expect(buildListen(track, 200, 1).videoId).toBeUndefined()
    cacheTrack(track)
    expect(getCachedTrack(track.videoId)).toBeNull()
  })

  it("says where it plays from and in which quality", () => {
    expect(deviceSourceFor({ format: "FLAC", sampleRate: 96_000, bitDepth: 24 })).toMatchObject({
      hiRes: true,
      label: "On device",
      detail: "Playing from your files · FLAC · 24-bit / 96 kHz",
    })
    expect(deviceSourceFor({ format: "MP3", sampleRate: 44_100, bitDepth: null }).hiRes).toBe(false)
  })

  it("tells timed words from plain ones", () => {
    expect(fromFile("[00:01.00]One")).toMatchObject({ timed: true, payload: { syncedLyrics: "[00:01.00]One" } })
    expect(fromFile("[Chorus]\nOne")).toMatchObject({ timed: false, payload: { plainLyrics: "[Chorus]\nOne" } })
    expect(fromFile("  ").payload).toBeNull()
  })
})
