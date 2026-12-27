package com.anshbhatt.dotmusic.android.data.lyrics

import com.anshbhatt.dotmusic.android.data.HomeFeed
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsProvidersTest {

    private val realGet = LyricsProviders.get
    private val realCall = HomeFeed.call

    @After
    fun restore() {
        LyricsProviders.get = realGet
        HomeFeed.call = realCall
    }

    private fun query(
        title: String = "Song",
        artist: String = "Artist",
        durationSec: Double = 200.0,
        videoId: String? = null,
        album: String? = null,
    ) = LyricsQuery(
        videoId = videoId,
        title = title,
        artist = artist,
        album = album,
        durationSec = durationSec,
    )

    // Trimmed from Unison's real answer for "Tum Se Tum Tak" by Niyam (2026-11-29).
    private val ttml =
        """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Word"><head><metadata><ttm:agent xml:id="v1" type="person"><ttm:name>Lead</ttm:name></ttm:agent></metadata></head><body dur="2:37.022"><div><p begin="0:10.670" end="0:12.451" itunes:key="L1" ttm:agent="v1"><span begin="0:10.670" end="0:11.086">Jogi</span> <span begin="0:11.086" end="0:11.280">tu</span> <span begin="0:11.280" end="0:11.996">musafir</span></p></div></body></tt>"""

    @Test
    fun lrclibPrefersSyncedThenTheClosestLength() {
        val results = """
            [
              {"id":1,"trackName":"Song","artistName":"Artist","duration":200.0,"plainLyrics":"a"},
              {"id":2,"trackName":"Song","artistName":"Artist","duration":204.0,"syncedLyrics":"[00:01.00]a"},
              {"id":3,"trackName":"Song","artistName":"Artist","duration":201.0,"syncedLyrics":"[00:01.00]b"},
              {"id":4,"trackName":"Song (Live)","artistName":"Artist","duration":200.0,"syncedLyrics":"[00:01.00]c"}
            ]
        """.trimIndent()
        val picked = LyricsProviders.pickLrclib(results, query())
        assertNotNull(picked)
        assertEquals("[00:01.00]b", picked!!.syncedLyrics)
        assertNull(picked.plainLyrics)
    }

    @Test
    fun lrclibFallsBackToPlainAndMarksInstrumentals() {
        val q = query()
        val plain = LyricsProviders.pickLrclib(
            """[{"id":1,"trackName":"Song","artistName":"Artist","duration":200.0,"plainLyrics":"words"}]""",
            q,
        )
        assertNotNull(plain)
        assertEquals("words", plain!!.plainLyrics)
        assertNull(plain.syncedLyrics)

        val instrumental = LyricsProviders.pickLrclib(
            """{"instrumental":true,"plainLyrics":null}""",
            q,
        )
        assertNotNull(instrumental)
        assertTrue(instrumental!!.instrumental)

        assertNull(LyricsProviders.pickLrclib("""{"syncedLyrics":"  "}""", q))
        assertNull(LyricsProviders.pickLrclib("""{"syncedLyrics":"  ","plainLyrics":""}""", q))
    }

    @Test
    fun youtubeMusicLyricsTabAndTextAreFound() {
        val next = """
            {"contents":{"singleColumnMusicWatchNextResultsRenderer":{"tabbedRenderer":{
              "watchNextTabbedResultsRenderer":{"tabs":[
                {"tabRenderer":{"title":"Up next"}},
                {"tabRenderer":{"title":"Lyrics","endpoint":{"browseEndpoint":{"browseId":"MPLYt_abc"}}}},
                {"tabRenderer":{"title":"Related","endpoint":{"browseEndpoint":{"browseId":"MPTRt_xyz"}}}}
              ]}}}}}
        """.trimIndent()
        assertEquals("MPLYt_abc", LyricsProviders.youtubeLyricsBrowseId(next))

        val noLyrics = """
            {"contents":{"singleColumnMusicWatchNextResultsRenderer":{"tabbedRenderer":{
              "watchNextTabbedResultsRenderer":{"tabs":[{"tabRenderer":{"title":"Lyrics","unselectable":true}}]}}}}}
        """.trimIndent()
        assertNull(LyricsProviders.youtubeLyricsBrowseId(noLyrics))

        val browse = """
            {"contents":{"sectionListRenderer":{"contents":[
              {"musicDescriptionShelfRenderer":{"description":{"runs":[{"text":"Line one\nLine two\n"}]},
                "footer":{"runs":[{"text":"Source: LyricFind"}]}}}
            ]}}}
        """.trimIndent()
        assertEquals("Line one\nLine two", LyricsProviders.youtubeLyricsText(browse))
    }

    @Test
    fun readsWordTimedTtmlFromTheDataWrapper() {
        val json = """{"success":true,"data":{"song":"Tum Se Tum Tak","lyrics":${JsonPrimitive(ttml)},"format":"ttml","syncType":"richsync"}}"""
        val payload = LyricsProviders.parseUnison(json)
        assertNotNull(payload)
        assertEquals(ttml, payload!!.ttml)
        assertNull(payload.syncedLyrics)
        assertNull(payload.plainLyrics)
    }

    @Test
    fun spotsTtmlEvenWithoutAFormatField() {
        val json = """{"data":{"lyrics":${JsonPrimitive(ttml)}}}"""
        val payload = LyricsProviders.parseUnison(json)
        assertNotNull(payload)
        assertEquals(ttml, payload!!.ttml)
    }

    @Test
    fun lineSyncedAndPlainLyricsStillWork() {
        val lrc = "[00:10.67] Jogi tu musafir"

        val timed = LyricsProviders.parseUnison("""{"data":{"lyrics":"$lrc","format":"lrc"}}""")
        assertNotNull(timed)
        assertEquals(lrc, timed!!.syncedLyrics)

        val plain = LyricsProviders.parseUnison("""{"data":{"lyrics":"Jogi tu musafir","format":"plain"}}""")
        assertNotNull(plain)
        assertEquals("Jogi tu musafir", plain!!.plainLyrics)

        // The old top-level shape.
        val old = LyricsProviders.parseUnison("""{"syncedLyrics":"$lrc"}""")
        assertNotNull(old)
        assertEquals(lrc, old!!.syncedLyrics)

        val both = LyricsProviders.parseUnison("""{"syncedLyrics":"$lrc","lyrics":"Jogi tu musafir"}""")
        assertNotNull(both)
        assertEquals(lrc, both!!.syncedLyrics)
        assertNull(both.plainLyrics)
    }

    @Test
    fun nothingFoundGivesNone() {
        assertNull(LyricsProviders.parseUnison("""{"success":false,"data":null}"""))
        assertNull(LyricsProviders.parseUnison("""{"data":{"lyrics":"   "}}"""))
    }

    @Test
    fun isPublicHttps() {
        assertTrue(LyricsProviders.isPublicHttps("https://lyrics.example.com/a.ttml"))
        assertFalse(LyricsProviders.isPublicHttps("http://lyrics.example.com/a.ttml"))
        assertFalse(LyricsProviders.isPublicHttps("https://127.0.0.1/a"))
        assertFalse(LyricsProviders.isPublicHttps("https://[::1]/a"))
        assertFalse(LyricsProviders.isPublicHttps("https://localhost:8080/a"))
        assertFalse(LyricsProviders.isPublicHttps("https://router.local/a"))
        assertFalse(LyricsProviders.isPublicHttps("not a url"))
    }

    @Test
    fun versionMarkersMustMatch() {
        assertFalse(
            LyricsProviders.isMatching(Candidate("Song (Live)", "A", 200.0), "Song", "A", 200.0),
        )
        assertTrue(
            LyricsProviders.isMatching(Candidate("Song", "A", 200.0), "Song", "A", 200.0),
        )
        assertFalse(
            LyricsProviders.isMatching(Candidate("Song", "A", 210.0), "Song", "A", 200.0),
        )
        assertTrue(
            LyricsProviders.isMatching(Candidate("Song", null, null), "Song", "A", 200.0),
        )
    }

    @Test
    fun bestPicksClosestDuration() {
        val candidates = listOf(
            Candidate("Song", "Artist", 190.0),
            Candidate("Song", "Artist", 199.0),
            Candidate("Song", "Artist", 230.0),
        )
        val picked = LyricsProviders.best(candidates, { it }, "Song", "Artist", 200.0)
        assertNotNull(picked)
        assertEquals(199.0, picked!!.durationSec ?: -1.0, 0.0)

        val withUnknown = listOf(
            Candidate("Song", "Artist", null),
            Candidate("Song", "Artist", 202.0),
        )
        val pickedKnown = LyricsProviders.best(withUnknown, { it }, "Song", "Artist", 200.0)
        assertNotNull(pickedKnown)
        assertEquals(202.0, pickedKnown!!.durationSec ?: -1.0, 0.0)
    }

    @Test
    fun simpMusicPicksClosestWithinTen() {
        val json = """
            {"data":[
              {"duration":230,"syncedLyrics":"[00:01.00]a"},
              {"durationSeconds":"203","richSyncLyrics":"[...]","plainLyrics":"p"}
            ]}
        """.trimIndent()

        val at200 = LyricsProviders.parseSimpMusic(json, 200.0)
        assertNotNull(at200)
        assertEquals("SimpMusic", at200!!.source)
        assertEquals("[...]", at200.richSyncJson)
        assertEquals("p", at200.plainLyrics)
        assertNull(at200.syncedLyrics)

        // With no duration (0), tracks are not filtered out.
        assertNotNull(LyricsProviders.parseSimpMusic(json, 0.0))
        val firstOnly = """{"data":[{"duration":230,"syncedLyrics":"[00:01.00]a"}]}"""
        val untimed = LyricsProviders.parseSimpMusic(firstOnly, 0.0)
        assertNotNull(untimed)
        assertEquals("[00:01.00]a", untimed!!.syncedLyrics)
    }

    @Test
    fun betterAndLyricsPlusReadFields() {
        val ttmlPayload = LyricsProviders.parseBetter("""{"ttml":"<tt>…</tt>"}""")
        assertNotNull(ttmlPayload)
        assertEquals("<tt>…</tt>", ttmlPayload!!.ttml)

        val syncedPayload = LyricsProviders.parseBetter("""{"syncedLyrics":"[00:01.00]x"}""")
        assertNotNull(syncedPayload)
        assertEquals("[00:01.00]x", syncedPayload!!.syncedLyrics)

        val plainPayload = LyricsProviders.parseBetter("""{"lyrics":"plain"}""")
        assertNotNull(plainPayload)
        assertEquals("plain", plainPayload!!.plainLyrics)

        assertNull(LyricsProviders.parseBetter("{}"))

        val plusTtml = LyricsProviders.parseLyricsPlus("""{"ttml":"<tt>…</tt>"}""")
        assertNotNull(plusTtml)
        assertEquals("<tt>…</tt>", plusTtml!!.ttml)

        val plusSynced = LyricsProviders.parseLyricsPlus("""{"syncedLyrics":"[00:01.00]x"}""")
        assertNotNull(plusSynced)
        assertEquals("[00:01.00]x", plusSynced!!.syncedLyrics)

        val plusPlain = LyricsProviders.parseLyricsPlus("""{"lyrics":"plain"}""")
        assertNotNull(plusPlain)
        assertEquals("plain", plusPlain!!.plainLyrics)

        assertNull(LyricsProviders.parseLyricsPlus("{}"))
    }

    @Test
    fun fetchReturnsHighestPriorityWithPayload() = runBlocking {
        val lrclibSearch =
            """[{"id":1,"trackName":"Song","artistName":"Artist","duration":200.0,"syncedLyrics":"[00:01.00]a"}]"""
        val simpMusicNoMatch = """{"data":[{"duration":230,"syncedLyrics":"[00:01.00]x"}]}"""
        LyricsProviders.get = { url ->
            val lower = url.lowercase()
            when {
                lower.contains("lrclib.net") -> HttpResult(200, lrclibSearch)
                lower.contains("simpmusic") -> HttpResult(200, simpMusicNoMatch)
                else -> HttpResult(404, "")
            }
        }
        HomeFeed.call = { _, _, _ -> throw IOException("offline") }

        val outcome = LyricsProviders.fetch(query(videoId = "dQw4w9WgXcQ"))

        assertNotNull(outcome.payload)
        assertEquals("LRCLIB", outcome.payload!!.source)
        assertTrue(outcome.answered)
    }

    @Test
    fun fetchWaitsForHigherPriority() = runBlocking {
        val lrclibSearch =
            """[{"id":1,"trackName":"Song","artistName":"Artist","duration":200.0,"syncedLyrics":"[00:01.00]l"}]"""
        LyricsProviders.get = { url ->
            val lower = url.lowercase()
            when {
                lower.contains("simpmusic") -> {
                    delay(300)
                    HttpResult(200, """{"data":[{"duration":200,"syncedLyrics":"[00:01.00]s"}]}""")
                }
                lower.contains("lrclib.net") -> HttpResult(200, lrclibSearch)
                else -> HttpResult(404, "")
            }
        }

        val outcome = LyricsProviders.fetch(
            query(videoId = "dQw4w9WgXcQ"),
            order = listOf("SimpMusic", "LRCLIB"),
        )

        assertNotNull(outcome.payload)
        assertEquals("SimpMusic", outcome.payload!!.source)
        assertEquals("[00:01.00]s", outcome.payload!!.syncedLyrics)
    }

    @Test
    fun fetchDeadline() = runBlocking {
        LyricsProviders.get = { _ ->
            delay(5000)
            HttpResult(200, "{}")
        }
        HomeFeed.call = { _, _, _ -> throw IOException("offline") }

        val started = System.nanoTime()
        val outcome = LyricsProviders.fetch(
            query(),
            order = listOf("LRCLIB", "BetterLyrics"),
            deadlineMs = 200L,
        )
        val elapsedMs = (System.nanoTime() - started) / 1_000_000L

        assertNull(outcome.payload)
        assertFalse(outcome.answered)
        assertTrue("fetch took ${elapsedMs}ms", elapsedMs < 1000L)
    }

    @Test
    fun bestKeepsApiOrderWhenDurationUnknown() {
        val items = listOf(
            Candidate("Blinding Lights", "The Weeknd", 200.0),
            Candidate("Blinding Lights / Breaking your heart (Mixed)", "The Weeknd, Apache 207", 76.0),
        )
        val picked = LyricsProviders.best(items, { it }, "Blinding Lights", "The Weeknd", 0.0)
        assertEquals(items[0], picked)
    }

    @Test
    fun bestPrefersExactTitleOverLongerTitle() {
        val withLive = listOf(
            Candidate("Blinding Lights (Live at the Garden)", "The Weeknd", 76.0),
            Candidate("Blinding Lights", "The Weeknd", 250.0),
        )
        assertEquals(
            withLive[1],
            LyricsProviders.best(withLive, { it }, "Blinding Lights", "The Weeknd", 0.0),
        )

        val withExtra = listOf(
            Candidate("Blinding Lights Extra", "The Weeknd", 76.0),
            Candidate("Blinding Lights", "The Weeknd", 250.0),
        )
        assertEquals(
            withExtra[1],
            LyricsProviders.best(withExtra, { it }, "Blinding Lights", "The Weeknd", 0.0),
        )
    }

    @Test
    fun mixedIsAVersionMarker() {
        assertFalse(
            LyricsProviders.isMatching(
                Candidate("Blinding Lights (Mixed)", "The Weeknd", 200.0),
                "Blinding Lights",
                "The Weeknd",
                200.0,
            ),
        )
        assertTrue(
            LyricsProviders.isMatching(
                Candidate("Blinding Lights", "The Weeknd", 200.0),
                "Blinding Lights",
                "The Weeknd",
                200.0,
            ),
        )
    }

    @Test
    fun bestStillUsesDurationWhenKnown() {
        val items = listOf(
            Candidate("Blinding Lights", "The Weeknd", 230.0),
            Candidate("Blinding Lights", "The Weeknd", 201.0),
        )
        val picked = LyricsProviders.best(items, { it }, "Blinding Lights", "The Weeknd", 200.0)
        assertEquals(items[1], picked)
    }
}
