package com.anshbhatt.dotmusic.android.data

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LibraryTest {

    private val realCall = HomeFeed.call

    @After
    fun restore() {
        HomeFeed.call = realCall
    }

    private fun albumCard(title: String) = """
        {"musicTwoRowItemRenderer":{
          "title":{"runs":[{"text":"$title"}]},
          "subtitle":{"runs":[{"text":"Album"}]},
          "navigationEndpoint":{"browseEndpoint":{"browseId":"MPREb_album"}}
        }}
    """.trimIndent()

    private fun songRow(videoId: String, title: String, artist: String) = """
        {"musicResponsiveListItemRenderer":{
          "playlistItemData":{"videoId":"$videoId"},
          "flexColumns":[
            {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"$title"}]}}},
            {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"$artist"}]}}}
          ]
        }}
    """.trimIndent()

    @Test
    fun onlyKnownTabsHaveAPage() {
        assertEquals("FEmusic_liked_albums", LibraryTab.ALBUMS.browseId)
        assertEquals("FEmusic_library_corpus_artists", LibraryTab.ARTISTS.browseId)
        assertEquals("FEmusic_liked_videos", LibraryTab.SONGS.browseId)
        assertNull(LibraryTab.PLAYLISTS.browseId)
    }

    @Test
    fun libraryItemsComeFromGridsAndListsAlike() {
        val card = albumCard("Discovery")
        val row = songRow("vid1", "One More Time", "Daft Punk")
        val page = """
            {
              "header":{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"Not an item"}]}}},
              "contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[
                {"gridRenderer":{"items":[$card]}},
                {"musicShelfRenderer":{"contents":[$row]}}
              ]}}}}]}}
            }
        """.trimIndent()

        assertEquals(listOf("Discovery", "One More Time"), Library.items(page).map { it.title })
        assertTrue(Library.items("{}").isEmpty())
    }

    @Test
    fun nextPageTokenIsFoundInEveryShape() {
        val grid = """
            {"contents":{"sectionListRenderer":{"contents":[
              {"gridRenderer":{"items":[],"continuations":[{"nextContinuationData":{"continuation":"GRID"}}]}}
            ]}}}
        """.trimIndent()
        assertEquals("GRID", Library.nextToken(grid))

        val shelf = """
            {"continuationContents":{"musicShelfContinuation":{
              "contents":[],"continuations":[{"nextContinuationData":{"continuation":"SHELF"}}]
            }}}
        """.trimIndent()
        assertEquals("SHELF", Library.nextToken(shelf))

        val appended = """
            {"onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[
              {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"ITEM"}}}}
            ]}}]}
        """.trimIndent()
        assertEquals("ITEM", Library.nextToken(appended))

        val last = """
            {"header":{"nextContinuationData":{"continuation":"MENU"}},"continuationContents":{"gridContinuation":{"items":[]}}}
        """.trimIndent()
        assertNull(Library.nextToken(last))
    }

    @Test
    fun laterPagesGiveTheirItemsToo() {
        val gridPage = """
            {"continuationContents":{"gridContinuation":{"items":[${albumCard("Homework")},${albumCard("Discovery")}]}}}
        """.trimIndent()
        assertEquals(listOf("Homework", "Discovery"), Library.items(gridPage).map { it.title })

        val appended = """
            {"onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[${albumCard("Alive 2007")}]}}]}
        """.trimIndent()
        assertEquals(1, Library.items(appended).size)
    }

    @Test
    fun tabWithoutCookieThrows() = runBlocking {
        HomeFeed.call = { _, _, _ -> fail("no request expected when signed out"); "" }
        try {
            Library.tab(LibraryTab.SONGS, null, null)
            fail("expected IllegalStateException")
        } catch (e: IllegalStateException) {
            assertEquals("Sign in to see your library", e.message)
        }
    }

    @Test
    fun tabFollowsPagesUntilNoToken() = runBlocking {
        val requests = mutableListOf<Pair<String, String>>()
        val page1 = """
            {"contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[
              {"musicShelfRenderer":{"contents":[${songRow("vid1", "Song 1", "Artist 1")}]}},
              {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"P2"}}}}
            ]}}}}]}}}
        """.trimIndent()
        val page2 = """
            {"continuationContents":{"musicShelfContinuation":{"contents":[${songRow("vid2", "Song 2", "Artist 2")}]}}}
        """.trimIndent()

        HomeFeed.call = { url, _, body ->
            requests += url to body
            if (requests.size == 1) page1 else page2
        }

        val items = Library.tab(LibraryTab.SONGS, "SAPISID=x", "0")
        assertEquals(2, items.size)
        assertEquals(2, requests.size)
        assertTrue(requests[1].first.contains("continuation=P2"))
        assertTrue(requests[1].first.contains("ctoken=P2"))
        assertTrue(requests[1].second.contains("\"continuation\":\"P2\""))
    }

    @Test
    fun tabKeepsItemsWhenLaterPageFails() = runBlocking {
        var calls = 0
        val page1 = """
            {"contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[
              {"musicShelfRenderer":{"contents":[${songRow("vid1", "Song 1", "Artist 1")}]}},
              {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"P2"}}}}
            ]}}}}]}}}
        """.trimIndent()

        HomeFeed.call = { _, _, _ ->
            calls++
            if (calls == 1) page1 else throw IOException("network error")
        }

        val items = Library.tab(LibraryTab.SONGS, "SAPISID=x", "0")
        assertEquals(1, items.size)
    }

    @Test
    fun playlistsFallBackToLibraryLanding() = runBlocking {
        val playlistCard = """
            {"musicTwoRowItemRenderer":{
              "title":{"runs":[{"text":"My Playlist"}]},
              "subtitle":{"runs":[{"text":"Playlist"},{"text":" • "},{"text":"Me"}]},
              "navigationEndpoint":{"browseEndpoint":{
                "browseId":"VLPLabc",
                "browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_PLAYLIST"}}
              }}
            }}
        """.trimIndent()
        val landing = """
            {"contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{
              "gridRenderer":{"items":[$playlistCard]}
            }}}]}}}
        """.trimIndent()

        HomeFeed.call = { _, _, body ->
            when {
                body.contains("FEmusic_liked_playlists") -> "{}"
                body.contains("FEmusic_library_landing") -> landing
                else -> { fail("unexpected browseId in body: $body"); "" }
            }
        }

        val items = Library.tab(LibraryTab.PLAYLISTS, "SAPISID=x", "0")
        assertEquals(1, items.size)
        assertEquals(ItemKind.PLAYLIST, items[0].kind)
    }
}
