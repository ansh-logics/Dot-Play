package com.anshbhatt.dotmusic.android.data

import java.io.IOException
import java.security.MessageDigest
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class HistoryTest {

    private val realCall = HomeFeed.call
    private val realGet = HomeFeed.get

    @After
    fun restore() {
        HomeFeed.call = realCall
        HomeFeed.get = realGet
    }

    private val zone: ZoneId = ZoneId.of("Asia/Kolkata")

    /** 2026-12-16T15:00 in Asia/Kolkata. */
    private val now: Long =
        ZonedDateTime.of(2026, 12, 16, 15, 0, 0, 0, zone).toInstant().toEpochMilli()

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    private fun hoursAgo(hours: Long): Long = now - hours * 60L * 60L * 1000L

    private fun daysAgo(days: Long): Long = now - days * 24L * 60L * 60L * 1000L

    private fun song(id: String) = Song(
        videoId = id,
        url = "https://music.youtube.com/watch?v=$id",
        title = "Song $id",
        artist = "Artist",
        durationSec = 200L,
        thumbnail = null,
    )

    private fun play(id: String, at: Long) = LocalPlay(song(id), at)

    private fun item(id: String) = MusicItem(
        kind = ItemKind.SONG,
        id = id,
        title = "Song $id",
        subtitle = "Artist",
        thumbnail = "",
        song = song(id),
    )

    private fun row(videoId: String) = """
        {"musicResponsiveListItemRenderer":{
          "flexColumns":[
            {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Song $videoId",
              "navigationEndpoint":{"watchEndpoint":{"videoId":"$videoId"}}}]}}},
            {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[
              {"text":"Song"},{"text":" • "},{"text":"Artist"}]}}}
          ]
        }}
    """.trimIndent()

    @Test
    fun shelfTitleBuckets() {
        assertEquals("Today", History.shelfTitle(hoursAgo(1), now, zone))
        assertEquals("Yesterday", History.shelfTitle(at(2026, 12, 15, 10), now, zone))
        assertEquals("This week", History.shelfTitle(daysAgo(3), now, zone))
        assertEquals("Last week", History.shelfTitle(daysAgo(10), now, zone))
        assertEquals("September", History.shelfTitle(at(2026, 9, 5, 12), now, zone))
        assertEquals("March 2025", History.shelfTitle(at(2025, 3, 1, 12), now, zone))
    }

    @Test
    fun shelfRankOrders() {
        assertEquals(0, History.shelfRank("Today", now, zone))
        assertEquals(1, History.shelfRank("Yesterday", now, zone))
        assertEquals(2, History.shelfRank("This week", now, zone))
        assertEquals(3, History.shelfRank("Last week", now, zone))
        // One month ago, in December 2026, is November 2026.
        assertEquals(5, History.shelfRank("November", now, zone))
        assertEquals(4 + 21, History.shelfRank("March 2025", now, zone))
        assertEquals(Int.MAX_VALUE, History.shelfRank("Something", now, zone))
    }

    @Test
    fun addLocalPlayDedupesAndCaps() {
        val existing = listOf(play("a", hoursAgo(5)), play("b", hoursAgo(4)))
        val updated = History.addLocalPlay(existing, song("a"), now)
        assertEquals(listOf("a", "b"), updated.map { it.song.videoId })
        assertEquals(2, updated.size)
        assertEquals(now, updated.first().playedAt)
        assertEquals(hoursAgo(4), updated[1].playedAt)

        var plays = emptyList<LocalPlay>()
        for (i in 1..205) {
            plays = History.addLocalPlay(plays, song("s$i"), now + i * 1000L)
        }
        assertEquals(History.MAX_LOCAL, plays.size)
        assertEquals(200, plays.size)
        assertEquals("s205", plays.first().song.videoId)
        assertEquals("s6", plays.last().song.videoId)
        assertEquals(plays.size, plays.map { it.song.videoId }.distinct().size)
        assertEquals(plays.sortedByDescending { it.playedAt }, plays)
    }

    @Test
    fun encodeDecodeRoundTrip() {
        val plays = listOf(play("a", now), play("b", now - 5_000L))
        assertEquals(plays, History.decodePlays(History.encodePlays(plays)))

        assertTrue(History.decodePlays(null).isEmpty())
        assertTrue(History.decodePlays("garbage").isEmpty())

        // A JSON array where one entry has no videoId at all: only the good entry survives.
        val good = History.encodePlays(listOf(play("good", now)))
        val mixed = good.trim().removeSuffix("]") + """,{"playedAt":${now - 5_000L}}]"""
        assertEquals(listOf("good"), History.decodePlays(mixed).map { it.song.videoId })
    }

    @Test
    fun mergePutsLocalPlaysInFrontOfMatchingShelf() {
        val youtube = listOf(
            HistoryShelf("Today", listOf(item("y1"))),
            HistoryShelf("Yesterday", listOf(item("y2"))),
        )
        val local = listOf(play("a", hoursAgo(1)))
        val merged = History.merge(youtube, local, now, zone)

        assertEquals(listOf("Today", "Yesterday"), merged.map { it.title })
        assertEquals(listOf("a", "y1"), merged[0].items.map { it.id })
        assertEquals(listOf("y2"), merged[1].items.map { it.id })
    }

    @Test
    fun mergeInsertsNewShelvesInOrder() {
        val youtube = listOf(
            HistoryShelf("Yesterday", listOf(item("y2"))),
            HistoryShelf("September", listOf(item("y3"))),
        )
        val local = listOf(play("a", hoursAgo(1)), play("b", daysAgo(10)))
        val merged = History.merge(youtube, local, now, zone)

        assertEquals(
            listOf("Today", "Yesterday", "Last week", "September"),
            merged.map { it.title },
        )
    }

    @Test
    fun mergeDedupesKeepingNewest() {
        val youtube = listOf(
            HistoryShelf("Yesterday", listOf(item("a"), item("y2"))),
        )
        val local = listOf(play("a", hoursAgo(1)))
        val merged = History.merge(youtube, local, now, zone)

        assertEquals(listOf("Today", "Yesterday"), merged.map { it.title })
        assertEquals(listOf("a"), merged[0].items.map { it.id })
        assertEquals(listOf("y2"), merged[1].items.map { it.id })

        // The shelf that loses its only song to the newer one disappears.
        val onlyOld = listOf(HistoryShelf("Yesterday", listOf(item("a"))))
        val dropped = History.merge(onlyOld, local, now, zone)
        assertEquals(listOf("Today"), dropped.map { it.title })
        assertEquals(listOf("a"), dropped.single().items.map { it.id })
    }

    @Test
    fun parseReadsDateShelves() {
        val json = """
            {"contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{
              "sectionListRenderer":{"contents":[
                {"musicShelfRenderer":{
                  "title":{"runs":[{"text":"Today"}]},
                  "contents":[${row("v1")}]}},
                {"itemSectionRenderer":{"contents":[
                  {"musicShelfRenderer":{
                    "header":{"musicShelfHeaderRenderer":{"title":{"runs":[{"text":"Yesterday"}]}}},
                    "contents":[${row("v2")}]}}]}},
                {"musicShelfRenderer":{"title":{"runs":[{"text":"Empty"}]},"contents":[]}}
              ]}}}}]}}}
        """.trimIndent()

        val shelves = History.parse(json)
        assertEquals(listOf("Today", "Yesterday"), shelves.map { it.title })
        assertEquals(listOf(listOf("v1"), listOf("v2")), shelves.map { shelf -> shelf.items.map { it.id } })

        assertTrue(History.parse("{}").isEmpty())
    }

    @Test
    fun fetchSignedOutMakesNoRequest() = runBlocking {
        HomeFeed.call = { _, _, _ -> fail("no request expected when signed out"); "" }
        HomeFeed.get = { _, _ -> fail("no request expected when signed out"); "" }

        assertTrue(History.fetch(null, null).isEmpty())
        assertTrue(History.fetch("  ", "0").isEmpty())
    }

    @Test
    fun fetchSendsHistoryBrowse() = runBlocking {
        var seenUrl = ""
        var seenHeaders: Map<String, String> = emptyMap()
        var seenBody = ""
        HomeFeed.call = { url, headers, body ->
            seenUrl = url
            seenHeaders = headers
            seenBody = body
            "{}"
        }

        assertTrue(History.fetch("SAPISID=a", "0").isEmpty())
        assertTrue(seenUrl.endsWith("/youtubei/v1/browse"))
        assertTrue(seenBody.contains("\"browseId\":\"FEmusic_history\""))
        assertTrue(seenHeaders.containsKey("Cookie"))
    }

    @Test
    fun cpnIsSixteenHex() {
        val cpn = History.cpn(123)
        assertEquals(16, cpn.length)
        assertTrue(cpn.all { it in '0'..'9' || it in 'a'..'f' })

        val sha1 = MessageDigest.getInstance("SHA-1")
            .digest("cpn_123".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        assertEquals(sha1.substring(0, 16), cpn)
    }

    private val playerJson = """
        {"playbackTracking":{
          "videostatsPlaybackUrl":{"baseUrl":"https://s.youtube.com/api/stats/playback?ns=yt"},
          "videostatsWatchtimeUrl":{"baseUrl":"https://s.youtube.com/api/stats/watchtime"},
          "atrUrl":{"baseUrl":"https://s.youtube.com/api/stats/atr?x=1"}}}
    """.trimIndent()

    @Test
    fun recordPlaybackPingsTheTrackingUrls() = runBlocking {
        var playerUrl = ""
        var playerBody = ""
        HomeFeed.call = { url, _, body ->
            playerUrl = url
            playerBody = body
            playerJson
        }
        val gets = mutableListOf<String>()
        HomeFeed.get = { url, _ ->
            gets.add(url)
            ""
        }

        History.recordPlayback("v1", 200, 30, "SAPISID=a", "0")

        assertTrue(playerBody.contains("\"videoId\":\"v1\""))
        assertTrue(playerUrl.endsWith("/youtubei/v1/player"))

        assertEquals(3, gets.size)
        assertTrue(gets[0].startsWith("https://s.youtube.com/api/stats/playback?ns=yt&cpn="))
        assertTrue(gets[1].startsWith("https://s.youtube.com/api/stats/watchtime?cpn="))
        assertTrue(gets[1].contains("&cmt=30&len=200&st=0.0&et=30&state=playing"))
        assertTrue(gets[2].startsWith("https://s.youtube.com/api/stats/atr?x=1&cpn="))

        val cpns = gets.map { it.substringAfter("cpn=").substringBefore("&") }
        assertEquals(1, cpns.distinct().size)
        assertEquals(16, cpns.first().length)
    }

    @Test
    fun recordPlaybackSignedOutDoesNothing() = runBlocking {
        HomeFeed.call = { _, _, _ -> fail("no request expected when signed out"); "" }
        HomeFeed.get = { _, _ -> fail("no request expected when signed out"); "" }

        History.recordPlayback("v1", 200, 30, null, null)
        History.recordPlayback("v1", 200, 30, "  ", "0")
    }

    @Test
    fun recordPlaybackNeverThrows() = runBlocking {
        HomeFeed.call = { _, _, _ -> throw IOException("boom") }
        HomeFeed.get = { _, _ -> fail("no ping expected when the player call fails"); "" }

        History.recordPlayback("v1", 200, 30, "SAPISID=a", "0")
    }

    @Test
    fun shelvesRoundTrip() {
        val shelves = listOf(
            HistoryShelf(
                "Today",
                listOf(
                    MusicItem(
                        kind = ItemKind.SONG,
                        id = "s1",
                        title = "Song s1",
                        subtitle = "Artist",
                        thumbnail = "https://example.com/s1.jpg",
                        song = song("s1"),
                    ),
                    MusicItem(
                        kind = ItemKind.ALBUM,
                        id = "MPREb_123",
                        title = "Album Title",
                        subtitle = "Artist",
                        thumbnail = "https://example.com/alb.jpg",
                        song = null,
                    ),
                ),
            ),
        )
        assertEquals(shelves, History.decodeShelves(History.encodeShelves(shelves)))
    }

    @Test
    fun decodeShelvesBadInput() {
        assertTrue(History.decodeShelves(null).isEmpty())
        assertTrue(History.decodeShelves("garbage").isEmpty())

        val json = """
            [
              {
                "title": "Today",
                "items": [
                  {"kind": "SONG", "title": "No Id", "subtitle": "", "thumbnail": ""},
                  {"id": "v1", "title": "No Kind", "subtitle": "", "thumbnail": ""},
                  {"kind": "SONG", "id": "v2", "title": "Valid", "subtitle": "Artist", "thumbnail": ""}
                ]
              },
              {
                "title": "OnlyBad",
                "items": [
                  {"kind": "SONG", "title": "Missing Id"}
                ]
              }
            ]
        """.trimIndent()
        val decoded = History.decodeShelves(json)
        assertEquals(1, decoded.size)
        assertEquals("Today", decoded[0].title)
        assertEquals(listOf("v2"), decoded[0].items.map { it.id })
    }

    @Test
    fun isStale() {
        val t = 1_000_000L
        assertTrue(History.isStale(syncedAt = null, now = t))
        assertFalse(History.isStale(syncedAt = t - 4 * 60_000L, now = t))
        assertTrue(History.isStale(syncedAt = t - 6 * 60_000L, now = t))
    }
}
