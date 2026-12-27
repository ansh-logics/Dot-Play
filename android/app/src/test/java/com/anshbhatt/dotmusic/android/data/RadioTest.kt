package com.anshbhatt.dotmusic.android.data

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioTest {

    private val realCall = HomeFeed.call

    @After
    fun restore() {
        HomeFeed.call = realCall
    }

    private fun song(id: String, title: String = "T $id", artist: String = "A $id") =
        Song(id, "https://music.youtube.com/watch?v=$id", title, artist, 0L, null)

    private val automix = """{"automixPreviewVideoRenderer":{}}"""

    private fun item(
        id: String,
        title: String = "Kesariya",
        artist: String = "Arijit Singh",
        duration: String = "4:28",
        thumbnail: Boolean = true,
    ): String {
        val thumb = if (thumbnail) {
            ""","thumbnail":{"thumbnails":[{"url":"https://lh3.googleusercontent.com/k=w60-h60-l90-rj"},{"url":"https://lh3.googleusercontent.com/k=w120-h120-l90-rj"}]}"""
        } else {
            ""
        }
        return """{"playlistPanelVideoRenderer":{"videoId":"$id","title":{"runs":[{"text":"$title"}]},"longBylineText":{"runs":[{"text":"$artist","navigationEndpoint":{"browseEndpoint":{"browseId":"UCx"}}},{"text":" • "},{"text":"Brahmastra"},{"text":" • "},{"text":"2022"}]},"lengthText":{"runs":[{"text":"$duration"}]}${thumb}}}"""
    }

    private fun panel(contents: String, continuation: String?): String {
        val cont = if (continuation == null) {
            ""
        } else {
            ""","continuations":[{"nextRadioContinuationData":{"continuation":"$continuation"}}]"""
        }
        return """{"playlistPanelRenderer":{"contents":[$contents]$cont}}"""
    }

    private fun watchNext(contents: String, continuation: String?): String =
        """{"contents":{"singleColumnMusicWatchNextResultsRenderer":{"tabbedRenderer":{"watchNextTabbedResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"musicQueueRenderer":{"content":""" +
            panel(contents, continuation) +
            // closes musicQueueRenderer, content, tabRenderer, tab, then tabs, watchNext, tabbedRenderer, singleColumn, contents, root
            "}}}}]}}}}}"

    private fun next(vararg items: String, continuation: String? = "RTOK"): String =
        watchNext(items.joinToString(","), continuation)

    private fun continuationPage(vararg items: String): String =
        """{"continuationContents":{"playlistPanelContinuation":{"contents":[${items.joinToString(",")}]}}}"""

    @Test
    fun cleanTitleCutsMarkers() {
        assertEquals("Kesariya", Radio.cleanTitle("Kesariya (Official Video)"))
        assertEquals("Song", Radio.cleanTitle("Song [Lyric Video] x"))
        assertEquals("Plain", Radio.cleanTitle("Plain"))
    }

    @Test
    fun primaryArtistTakesFirstName() {
        assertEquals("Arijit Singh", Radio.primaryArtist("Arijit Singh - Topic"))
        assertEquals("A", Radio.primaryArtist("A & B"))
        assertEquals("A", Radio.primaryArtist("A, B"))
        assertEquals("A", Radio.primaryArtist("A feat. B"))
        assertEquals("A", Radio.primaryArtist("A • Album • 2020"))
    }

    @Test
    fun songKeyIgnoresVersionsAndCase() {
        val key = Radio.songKey("Kesariya (From Brahmastra)", "Arijit Singh - Topic")
        assertEquals("kesariya|arijitsingh", key)
        assertEquals(key, Radio.songKey("KESARIYA", "arijit singh"))
    }

    @Test
    fun parseNextReadsSongs() {
        val json = next(item("v1"), automix, item("v2", "Apna Bana Le"))
        val page = Radio.parseNext(json)
        assertEquals(listOf("v1", "v2"), page.songs.map { it.videoId })

        val first = page.songs.first()
        assertEquals("Kesariya", first.title)
        assertEquals("Arijit Singh", first.artist)
        assertEquals(268L, first.durationSec)
        assertEquals("https://lh3.googleusercontent.com/k=w800-h800-l90-rj", first.thumbnail)
        assertEquals("https://music.youtube.com/watch?v=v1", first.url)
        assertEquals("RTOK", page.continuation)
    }

    @Test
    fun parseNextFallsBackToHqdefault() {
        val page = Radio.parseNext(next(item("v1", thumbnail = false)))
        assertEquals("https://i.ytimg.com/vi/v1/hqdefault.jpg", page.songs.single().thumbnail)
    }

    @Test
    fun parseBadJsonIsEmpty() {
        assertTrue(Radio.parseNext("{}").songs.isEmpty())
        assertNull(Radio.parseNext("{}").continuation)
        assertTrue(Radio.parseNext("not json").songs.isEmpty())
    }

    @Test
    fun parseContinuationReadsSongs() {
        val page = Radio.parseContinuation(continuationPage(item("v3")))
        assertEquals(listOf("v3"), page.songs.map { it.videoId })
    }

    @Test
    fun pickSkipsHeardAndDuplicates() {
        val a = song("a")
        val b = song("b")
        val c = song("c", "C Title", "C Artist")
        val d = song("d", a.title, a.artist)
        val picked = Radio.pick(
            candidates = listOf(a, b, c, d),
            excludeIds = setOf("b"),
            excludeKeys = setOf(Radio.songKey(c.title, c.artist)),
            limit = 10,
        )
        assertEquals(listOf("a"), picked.map { it.videoId })
    }

    @Test
    fun pickRespectsLimit() {
        val candidates = (1..5).map { song("p$it") }
        val picked = Radio.pick(candidates, emptySet(), emptySet(), 2)
        assertEquals(listOf("p1", "p2"), picked.map { it.videoId })
    }

    @Test
    fun relatedSendsRadioRequest() = runBlocking {
        var seenUrl = ""
        var seenHeaders: Map<String, String> = emptyMap()
        var seenBody = ""
        HomeFeed.call = { url, headers, body ->
            seenUrl = url
            seenHeaders = headers
            seenBody = body
            next(item("v1"), item("v2", "Apna Bana Le"), continuation = null)
        }

        val picked = Radio.related(song("s1"), emptyList(), cookie = null, authUser = null)

        assertEquals(listOf("v1", "v2"), picked.map { it.videoId })
        assertEquals("https://music.youtube.com/youtubei/v1/next", seenUrl)
        assertTrue(seenBody.contains("\"videoId\":\"s1\""))
        assertTrue(seenBody.contains("\"playlistId\":\"RDAMVMs1\""))
        assertTrue(seenBody.contains("\"isAudioOnly\":true"))
        assertTrue(seenBody.contains("\"WEB_REMIX\""))
        assertFalse(seenHeaders.containsKey("Cookie"))
        assertFalse(seenHeaders.containsKey("Authorization"))
        assertEquals("https://music.youtube.com", seenHeaders["Origin"])
    }

    @Test
    fun relatedExcludesSeedAndHeard() = runBlocking {
        HomeFeed.call = { _, _, _ ->
            next(item("s1"), item("h1"), item("v1"), continuation = null)
        }

        val picked = Radio.related(
            seed = song("s1"),
            heard = listOf(song("h1")),
            cookie = null,
            authUser = null,
        )

        assertEquals(listOf("v1"), picked.map { it.videoId })
    }

    @Test
    fun relatedFollowsOneContinuationWhenFewPicks() = runBlocking {
        var calls = 0
        var secondBody = ""
        HomeFeed.call = { _, _, body ->
            calls++
            if (body.contains("\"continuation\":\"RTOK\"")) {
                secondBody = body
                continuationPage(item("v5", title = "Song Five"), item("v6", title = "Song Six"))
            } else {
                next(item("s1"))
            }
        }

        val picked = Radio.related(song("s1"), emptyList(), cookie = null, authUser = null, limit = 10)

        assertEquals(listOf("v5", "v6"), picked.map { it.videoId })
        assertEquals(2, calls)
        assertTrue(secondBody.contains("\"continuation\":\"RTOK\""))
    }

    @Test
    fun relatedSendsAuthWhenSignedIn() = runBlocking {
        var seen: Map<String, String> = emptyMap()
        HomeFeed.call = { _, headers, _ ->
            seen = headers
            next(item("v1"), continuation = null)
        }

        val cookie = "SAPISID=abc; X=1"
        Radio.related(song("s1"), emptyList(), cookie = cookie, authUser = "2")

        assertEquals(cookie, seen["Cookie"])
        assertTrue(seen["Authorization"]!!.startsWith("SAPISIDHASH "))
        assertEquals("2", seen["X-Goog-AuthUser"])
    }

    @Test
    fun relatedReturnsEmptyOnFailure() = runBlocking {
        HomeFeed.call = { _, _, _ -> throw IOException("boom") }
        assertTrue(Radio.related(song("s1"), emptyList(), cookie = null, authUser = null).isEmpty())
    }
}
