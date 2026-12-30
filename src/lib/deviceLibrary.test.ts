import { describe, expect, it } from "vitest"
import { albumsOf, artistsOf, compareNames, findGroups, findSongs, foldersOf, moreAfter, sortSongs, type DeviceSong } from "./deviceLibrary"

const song = (title: string, more: Partial<DeviceSong> = {}): DeviceSong => ({
  id: `device:${title}`,
  path: `${more.folder ?? "/Music"}/${title}.flac`,
  folder: "/Music",
  title,
  artist: null,
  album: null,
  albumArtist: null,
  track: null,
  disc: null,
  year: null,
  durationMs: 1000,
  sampleRate: null,
  bitDepth: null,
  format: "FLAC",
  bytes: 1,
  added: 0,
  cover: null,
  ...more,
})
const titles = (songs: DeviceSong[]) => songs.map((s) => s.title)

describe("arranging songs from this computer", () => {
  it("sorts like a listener: no The, no accents, signs and numbers last", () => {
    expect(["99 Problems", "The Wave", "Écho", "“Zoo”", "apple"].sort(compareNames)).toEqual(["apple", "Écho", "The Wave", "“Zoo”", "99 Problems"])
    expect(compareNames("The The", "Theme")).toBeLessThan(0)
    expect(titles(sortSongs([song("b", { added: 1 }), song("a", { added: 5 })], "newest"))).toEqual(["a", "b"])
  })

  it("groups by the folder a file is in, with the one above it", () => {
    const groups = foldersOf([song("a", { folder: "/Music/Asha/Rivers" }), song("b", { folder: "C:\\Songs\\Mix" }), song("c", { folder: "C:\\Songs\\Mix" })])
    expect(groups.map((g) => [g.name, g.hint, g.songs.length])).toEqual([
      ["Mix", "Songs", 2],
      ["Rivers", "Asha", 1],
    ])
  })

  it("keeps a mixed record together and two records of the same name apart", () => {
    const albums = albumsOf([
      song("2", { album: "Hits", artist: "B", folder: "/x", track: 2 }),
      song("1", { album: "Hits", artist: "A", folder: "/x", track: 1 }),
      song("d2", { album: "Hits", artist: "A", folder: "/x", track: 1, disc: 2 }),
      song("other", { album: "Hits", artist: "C", albumArtist: "C" }),
      song("single"),
    ])
    expect(albums.map((a) => [a.hint, titles(a.songs)])).toEqual([
      ["C", ["other"]],
      ["Various artists", ["1", "2", "d2"]],
    ])
  })

  it("lists a song under everyone credited on it", () => {
    const artists = artistsOf([song("duet", { artist: "Asha & Ravi" }), song("solo", { artist: "asha" }), song("nobody")])
    expect(artists.map((a) => [a.name, a.songs.length])).toEqual([
      ["Asha", 2],
      ["Ravi", 1],
    ])
  })

  it("finds songs by title, artist, album or folder, Hindi signs included", () => {
    const songs = [song("Déjà Vu", { artist: "Asha" }), song("दिल", { folder: "/Music/Old ones" }), song("दाल")]
    expect(titles(findSongs(songs, "deja ASHA"))).toEqual(["Déjà Vu"])
    expect(titles(findSongs(songs, "दिल"))).toEqual(["दिल"])
    expect(findGroups(foldersOf(songs), "दिल").map((g) => g.name)).toEqual(["Old ones"])
  })

  it("goes on with the same artist, then the rest, without what was heard", () => {
    const songs = [song("now", { artist: "Asha" }), song("far"), song("near", { artist: "Ravi, Asha" }), song("heard", { artist: "Asha" })]
    expect(titles(moreAfter(songs, "device:now", new Set(["device:heard"]), 10))).toEqual(["near", "far"])
    expect(moreAfter(songs, "device:gone", new Set(), 2)).toHaveLength(2)
  })
})
