package com.anshbhatt.dotmusic.android.data

import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class HomeFeedTest {

    private val realCall = HomeFeed.call

    @After
    fun restore() {
        HomeFeed.call = realCall
    }

    private fun song(
        id: String,
        title: String,
        subtitleRuns: String,
        extra: String = "",
    ) = """
        {"musicTwoRowItemRenderer":{
          "title":{"runs":[{"text":"$title"}]},
          "subtitle":{"runs":[$subtitleRuns]},
          "thumbnailRenderer":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[
            {"url":"https://lh3.googleusercontent.com/abc=w60-h60-l90-rj"},
            {"url":"https://lh3.googleusercontent.com/abc=w120-h120-l90-rj"}]}}},
          "navigationEndpoint":{"watchEndpoint":{"videoId":"$id"}}
          $extra
        }}
    """.trimIndent()

    private val artistRun =
        """{"text":"Arijit Singh","navigationEndpoint":{"browseEndpoint":{"browseId":"UCabc"}}}"""

    private val album = """
        {"musicTwoRowItemRenderer":{
          "title":{"runs":[{"text":"Some Album"}]},
          "subtitle":{"runs":[{"text":"Album"},{"text":" • "},{"text":"Someone"}]},
          "navigationEndpoint":{"browseEndpoint":{"browseId":"MPREb_x",
            "browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_ALBUM"}}}}
        }}
    """.trimIndent()

    private fun carousel(title: String, items: String) = """
        {"musicCarouselShelfRenderer":{
          "header":{"musicCarouselShelfBasicHeaderRenderer":{"title":{"runs":[{"text":"$title"}]}}},
          "contents":[$items]}}
    """.trimIndent()

    private fun home(shelves: String, sectionExtra: String = "") = """
        {"contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{
          "sectionListRenderer":{"contents":[$shelves]$sectionExtra}}}}]}}}
    """.trimIndent()

    @Test
    fun parsesCarouselSongs() {
        val json = home(
            carousel(
                "Quick picks",
                song("vid1", "Tum Hi Ho", """{"text":"Song"},{"text":" • "},$artistRun,{"text":" • "},{"text":"3:41"}"""),
            ),
        )
        val feed = HomeFeed.parseHome(json)
        assertEquals(1, feed.shelves.size)
        val shelf = feed.shelves[0]
        assertEquals("Quick picks", shelf.title)
        val s = shelf.items.single()
        assertEquals("vid1", s.videoId)
        assertEquals("Tum Hi Ho", s.title)
        assertEquals("Arijit Singh", s.artist)
        assertEquals(221L, s.durationSec)
        assertEquals("https://music.youtube.com/watch?v=vid1", s.url)
        assertEquals("https://lh3.googleusercontent.com/abc=w800-h800-l90-rj", s.thumbnail)
    }

    @Test
    fun keepsAlbumAndPlaylistShelves() {
        val json = home(
            carousel("Albums for you", album) + "," +
                carousel("Mixed", album + "," + song("vid2", "Kesariya", "{\"text\":\"Song\"},{\"text\":\" • \"},$artistRun")),
        )
        val feed = HomeFeed.parseHome(json)
        assertEquals(listOf("Albums for you", "Mixed"), feed.shelves.map { it.title })
        // songs stay in `items`; every card (songs, albums, playlists, artists) is in `all`
        assertEquals(emptyList<String>(), feed.shelves[0].items.map { it.videoId })
        assertEquals(listOf(ItemKind.ALBUM), feed.shelves[0].all.map { it.kind })
        assertEquals(listOf("MPREb_x"), feed.shelves[0].all.map { it.id })
        assertEquals(listOf("vid2"), feed.shelves[1].items.map { it.videoId })
        assertEquals(listOf(ItemKind.ALBUM, ItemKind.SONG), feed.shelves[1].all.map { it.kind })
    }

    @Test
    fun keepsSongWithBrowseEndpointWhenSubtitleSaysSong() {
        val item = song(
            "vid3",
            "Apna Bana Le",
            "{\"text\":\"Song\"},{\"text\":\" • \"},$artistRun",
            extra = ""","menu":{},"title2":{"runs":[{"text":"x","navigationEndpoint":{"browseEndpoint":{"browseId":"MPREb_y"}}}]}""",
        )
        val withBrowse = item.replace(
            "\"navigationEndpoint\":{\"watchEndpoint\":{\"videoId\":\"vid3\"}}",
            "\"navigationEndpoint\":{\"browseEndpoint\":{\"browseId\":\"MPREb_y\"}}," +
                "\"thumbnailOverlay\":{\"musicItemThumbnailOverlayRenderer\":{\"content\":{\"musicPlayButtonRenderer\":" +
                "{\"playNavigationEndpoint\":{\"watchEndpoint\":{\"videoId\":\"vid3\"}}}}}}",
        )
        val feed = HomeFeed.parseHome(home(carousel("Picks", withBrowse)))
        assertEquals(listOf("vid3"), feed.shelves.single().items.map { it.videoId })
    }

    @Test
    fun findsContinuationInTrailingItem() {
        val json = home(
            carousel("Picks", song("vid4", "A", "{\"text\":\"Song\"}")) +
                """,{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"TOK1"}}}}""",
        )
        assertEquals("TOK1", HomeFeed.parseHome(json).continuation)
    }

    @Test
    fun findsContinuationInContinuations() {
        val json = home(
            carousel("Picks", song("vid5", "B", "{\"text\":\"Song\"}")),
            sectionExtra = ""","continuations":[{"nextContinuationData":{"continuation":"TOK2"}}]""",
        )
        assertEquals("TOK2", HomeFeed.parseHome(json).continuation)
    }

    @Test
    fun parsesMoreResponse() {
        val json = """
            {"continuationContents":{"sectionListContinuation":{
              "contents":[${carousel("More", song("vid6", "C", "{\"text\":\"Song\"}"))}],
              "continuations":[{"nextContinuationData":{"continuation":"TOK3"}}]}}}
        """.trimIndent()
        val feed = HomeFeed.parseMore(json)
        assertEquals("More", feed.shelves.single().title)
        assertEquals("TOK3", feed.continuation)
    }

    @Test
    fun parsesListShelfInsideItemSection() {
        val row = """
            {"musicResponsiveListItemRenderer":{
              "flexColumns":[
                {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Chaleya",
                  "navigationEndpoint":{"watchEndpoint":{"videoId":"vid7"}}}]}}},
                {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[$artistRun]}}}],
              "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"https://lh3.googleusercontent.com/q=s120"}]}}}
            }}
        """.trimIndent()
        val shelf = """{"itemSectionRenderer":{"contents":[{"musicShelfRenderer":{"title":{"runs":[{"text":"Listen again"}]},"contents":[$row]}}]}}"""
        val feed = HomeFeed.parseHome(home(shelf))
        val s = feed.shelves.single().items.single()
        assertEquals("Listen again", feed.shelves.single().title)
        assertEquals("vid7", s.videoId)
        assertEquals("Chaleya", s.title)
        assertEquals("Arijit Singh", s.artist)
        assertEquals("https://lh3.googleusercontent.com/q=s800-l90-rj", s.thumbnail)
    }

    @Test
    fun emptyResponseGivesNoShelves() {
        val feed = HomeFeed.parseHome("{}")
        assertTrue(feed.shelves.isEmpty())
        assertNull(feed.continuation)
    }

    @Test
    fun loadWithoutCookieMakesNoCall() = runBlocking {
        HomeFeed.call = { _, _, _ -> fail("no request expected when signed out"); "" }
        val feed = HomeFeed.load(null, null)
        assertTrue(feed.shelves.isEmpty())
        val blank = HomeFeed.load("  ", "0")
        assertTrue(blank.shelves.isEmpty())
    }

    @Test
    fun loadSendsAuthHeaders() = runBlocking {
        var seen: Map<String, String> = emptyMap()
        var seenUrl = ""
        var seenBody = ""
        HomeFeed.call = { url, headers, body -> seenUrl = url; seen = headers; seenBody = body; "{}" }
        HomeFeed.load("A=1; SAPISID=xyz; B=2", "1")
        assertEquals("https://music.youtube.com/youtubei/v1/browse", seenUrl)
        assertEquals("A=1; SAPISID=xyz; B=2", seen["Cookie"])
        assertTrue(seen["Authorization"]!!.startsWith("SAPISIDHASH "))
        assertEquals("1", seen["X-Goog-AuthUser"])
        assertEquals("https://music.youtube.com", seen["X-Origin"])
        assertTrue(seenBody.contains("\"FEmusic_home\""))
        assertTrue(seenBody.contains("\"WEB_REMIX\""))
    }

    @Test
    fun sapisidHashFormat() {
        val expected = MessageDigest.getInstance("SHA-1")
            .digest("1700000000 abc https://music.youtube.com".toByteArray())
            .joinToString("") { "%02x".format(it) }
        assertEquals("1700000000_$expected", HomeFeed.sapisidHash("abc", 1700000000L))
    }
}
