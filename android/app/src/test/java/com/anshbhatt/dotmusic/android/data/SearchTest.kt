package com.anshbhatt.dotmusic.android.data

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTest {

    private val realCall = HomeFeed.call

    @After
    fun restore() {
        HomeFeed.call = realCall
    }

    private fun textColumn(runs: String) =
        """{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[$runs]}}}"""

    private fun browseEndpoint(id: String, pageType: String) = """
        {"browseEndpoint":{"browseId":"$id",
          "browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"$pageType"}}}}
    """.trimIndent()

    private fun watchEndpoint(id: String, videoType: String) = """
        {"watchEndpoint":{"videoId":"$id",
          "watchEndpointMusicSupportedConfigs":{"watchEndpointMusicConfig":{"musicVideoType":"$videoType"}}}}
    """.trimIndent()

    private fun pageRow(title: String, subtitle: String, id: String, pageType: String) = """
        {"itemSectionRenderer":{"contents":[{"musicResponsiveListItemRenderer":{
          "flexColumns":[
            ${textColumn("""{"text":"$title"}""")},
            ${textColumn("""{"text":"$subtitle"}""")}
          ],
          "navigationEndpoint":${browseEndpoint(id, pageType)},
          "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[
            {"url":"https://lh3.googleusercontent.com/small=w60-h60"},
            {"url":"https://lh3.googleusercontent.com/big=w120-h120"}
          ]}}}
        }}]}}
    """.trimIndent()

    private fun playRow(title: String, subtitleRuns: String, id: String, videoType: String) = """
        {"musicResponsiveListItemRenderer":{
          "flexColumns":[
            ${textColumn("""{"text":"$title","navigationEndpoint":${watchEndpoint(id, videoType)}}""")},
            ${textColumn(subtitleRuns)}
          ],
          "overlay":{"musicItemThumbnailOverlayRenderer":{"content":{"musicPlayButtonRenderer":{
            "playNavigationEndpoint":${watchEndpoint(id, videoType)}
          }}}}
        }}
    """.trimIndent()

    private fun artistRun(name: String, id: String) =
        """{"text":"$name","navigationEndpoint":${browseEndpoint(id, "MUSIC_PAGE_TYPE_ARTIST")}}"""

    private fun response(sections: String) = """
        {"contents":{"tabbedSearchResultsRenderer":{"tabs":[{"tabRenderer":{"content":{
          "sectionListRenderer":{"contents":[$sections]}
        }}}]}}}
    """.trimIndent()

    private fun mixedResponse(): String {
        val songSubtitle = """{"text":"Song"},{"text":" • "},${artistRun("Daft Punk", "UCdaft")}"""
        val videoSubtitle =
            """{"text":"Video"},{"text":" • "},${artistRun("Daft Punk", "UCdaft")},{"text":" • "},{"text":"143M views"}"""
        return response(
            listOf(
                """
                {"musicCardShelfRenderer":{
                  "title":{"runs":[{"text":"Daft Punk",
                    "navigationEndpoint":${browseEndpoint("UCdaft", "MUSIC_PAGE_TYPE_ARTIST")}}]},
                  "subtitle":{"runs":[{"text":"Artist"},{"text":" • "},{"text":"68.7M monthly audience"}]},
                  "contents":[
                    {"messageRenderer":{}},
                    ${playRow("Instant Crush", """{"text":"Song"},{"text":" • "},{"text":"5:38"}""", "song1", "MUSIC_VIDEO_TYPE_ATV")}
                  ]
                }}
                """.trimIndent(),
                pageRow("The Weeknd", "Artist • 256M monthly audience", "UCweeknd", "MUSIC_PAGE_TYPE_ARTIST"),
                pageRow("Discovery", "Album • Daft Punk • 2001", "MPREb_disc", "MUSIC_PAGE_TYPE_ALBUM"),
                pageRow("Burnin'", "Single • Daft Punk • 2006", "MPREb_burn", "MUSIC_PAGE_TYPE_ALBUM"),
                """{"itemSectionRenderer":{"contents":[${playRow("Fresh", songSubtitle, "song2", "MUSIC_VIDEO_TYPE_ATV")}]}}""",
                """{"itemSectionRenderer":{"contents":[${playRow("Instant Crush", songSubtitle, "song1", "MUSIC_VIDEO_TYPE_ATV")}]}}""",
                """{"itemSectionRenderer":{"contents":[${playRow("Around the World", videoSubtitle, "video1", "MUSIC_VIDEO_TYPE_OMV")}]}}""",
                pageRow("Best Of Daft Punk", "Playlist • misterepicpants • 5.9M views", "VLPLbest", "MUSIC_PAGE_TYPE_PLAYLIST"),
                """{"itemSectionRenderer":{"contents":[${playRow("A podcast episode", """{"text":"Episode"}""", "ep1", "MUSIC_VIDEO_TYPE_PODCAST_EPISODE")}]}}""",
                pageRow("daft punk fan", "Profile • @someone", "UCfan", "MUSIC_PAGE_TYPE_USER_CHANNEL"),
                pageRow("A podcast", "Podcast • Someone", "MPSPPLpod", "MUSIC_PAGE_TYPE_PODCAST_SHOW_DETAIL_PAGE"),
            ).joinToString(","),
        )
    }

    private fun songItem(id: String) = MusicItem(
        kind = ItemKind.SONG,
        id = id,
        title = "Title $id",
        subtitle = "Artist",
        thumbnail = "",
        song = Song(
            videoId = id,
            url = "https://music.youtube.com/watch?v=$id",
            title = "Title $id",
            artist = "Artist",
            durationSec = 180L,
            thumbnail = null,
        ),
    )

    @Test
    fun sortsAMixedResponseIntoGroups() {
        val results = Search.parse(mixedResponse())

        assertEquals(listOf("song1", "song2"), results.songs.map { it.id })
        assertEquals(listOf("video1"), results.videos.map { it.id })
        assertEquals(listOf("UCweeknd"), results.artists.map { it.id })
        assertEquals(listOf("MPREb_disc", "MPREb_burn"), results.albums.map { it.id })
        assertEquals(listOf("PLbest"), results.playlists.map { it.id })
    }

    @Test
    fun theTopResultCanBeAnArtist() {
        val top = Search.parse(mixedResponse()).top
        assertNotNull(top)
        top!!
        assertEquals("Daft Punk", top.title)
        assertEquals(ItemKind.ARTIST, top.kind)
        assertEquals("UCdaft", top.id)
        assertEquals("68.7M monthly audience", top.subtitle)
        assertNull(top.song)
    }

    @Test
    fun rowsCarryTheirTypeArtistAndCover() {
        val results = Search.parse(mixedResponse())

        val album = results.albums[0]
        assertEquals(ItemKind.ALBUM, album.kind)
        assertEquals("Discovery", album.title)
        assertEquals("Daft Punk", album.subtitle)
        assertTrue(album.thumbnail?.contains("big=") == true)

        assertEquals("Daft Punk", results.albums[1].subtitle)
        assertEquals(ItemKind.PLAYLIST, results.playlists[0].kind)
        assertEquals("misterepicpants", results.playlists[0].subtitle)
        assertEquals(ItemKind.ARTIST, results.artists[0].kind)
        assertEquals("256M monthly audience", results.artists[0].subtitle)

        assertEquals("Daft Punk", results.songs[0].song?.artist)

        val song = results.songs[1]
        assertEquals(ItemKind.SONG, song.kind)
        assertEquals("Daft Punk", song.song?.artist)

        assertEquals(ItemKind.SONG, results.videos[0].kind)
        assertEquals("Daft Punk", results.videos[0].song?.artist)
    }

    @Test
    fun aFilteredResponseIsOneShelf() {
        val subtitle =
            """${artistRun("Daft Punk", "UCdaft")},{"text":" • "},{"text":"Random Access Memories"},{"text":" • "},{"text":"5:38"}"""
        val json = response(
            """
            {"musicShelfRenderer":{"contents":[
              ${playRow("Instant Crush", subtitle, "song1", "MUSIC_VIDEO_TYPE_ATV")},
              ${playRow("Get Lucky", subtitle, "song2", "MUSIC_VIDEO_TYPE_ATV")}
            ]}}
            """.trimIndent(),
        )
        val results = Search.parse(json)
        assertNull(results.top)
        assertEquals(2, results.songs.size)
        assertEquals("Daft Punk", results.songs[0].song?.artist)
        assertNull(results.continuation)
    }

    @Test
    fun aShelfWithMoreCarriesItsContinuation() {
        val subtitle = """${artistRun("Daft Punk", "UCdaft")},{"text":" • "},{"text":"5:38"}"""
        val json = response(
            """
            {"musicShelfRenderer":{
              "contents":[${playRow("Instant Crush", subtitle, "song1", "MUSIC_VIDEO_TYPE_ATV")}],
              "continuations":[{"nextContinuationData":{"continuation":"TOKEN1"}}]
            }}
            """.trimIndent(),
        )
        assertEquals("TOKEN1", Search.parse(json).continuation)
    }

    @Test
    fun aContinuationPageIsMoreOfTheSameShelf() {
        val subtitle = """${artistRun("Daft Punk", "UCdaft")},{"text":" • "},{"text":"3:40"}"""
        fun page(continuations: String) = """
            {"continuationContents":{"musicShelfContinuation":{
              "contents":[
                ${playRow("Around the World", subtitle, "song3", "MUSIC_VIDEO_TYPE_ATV")},
                ${playRow("Da Funk", subtitle, "song4", "MUSIC_VIDEO_TYPE_ATV")}
              ],
              "continuations":$continuations
            }}}
        """.trimIndent()

        val (items, token) = Search.parseMore(page("""[{"nextContinuationData":{"continuation":"TOKEN2"}}]"""))
        assertEquals(2, items.size)
        assertEquals("song4", items[1].id)
        assertEquals("TOKEN2", token)

        val (lastItems, lastToken) = Search.parseMore(page("[]"))
        assertEquals(2, lastItems.size)
        assertNull(lastToken)

        val (emptyItems, emptyToken) = Search.parseMore("{}")
        assertTrue(emptyItems.isEmpty())
        assertNull(emptyToken)
    }

    @Test
    fun suggestionsAreTheSuggestedSearchesInOrder() {
        fun suggestion(query: String) = """
            {"searchSuggestionRenderer":{
              "suggestion":{"runs":[{"text":"$query"}]},
              "navigationEndpoint":{"searchEndpoint":{"query":"$query"}}
            }}
        """.trimIndent()

        val json = """
            {"contents":[
              {"searchSuggestionsSectionRenderer":{"contents":[
                ${suggestion("daft punk")},
                ${suggestion("daft punk get lucky")},
                ${suggestion("daft punk")}
              ]}},
              {"searchSuggestionsSectionRenderer":{"contents":[
                {"musicResponsiveListItemRenderer":{}}
              ]}}
            ]}
        """.trimIndent()

        assertEquals(listOf("daft punk", "daft punk get lucky"), Search.parseSuggestions(json))
        assertTrue(Search.parseSuggestions("{}").isEmpty())
    }

    @Test
    fun anEmptyOrUnexpectedResponseGivesNoResults() {
        val results = Search.parse("""{"contents":{}}""")
        assertNull(results.top)
        assertTrue(results.songs.isEmpty() && results.videos.isEmpty() && results.artists.isEmpty())
        assertTrue(results.albums.isEmpty() && results.playlists.isEmpty())
    }

    @Test
    fun onlyKnownFiltersNarrowASearch() {
        for (filter in listOf(
            SearchFilter.SONGS,
            SearchFilter.VIDEOS,
            SearchFilter.ALBUMS,
            SearchFilter.ARTISTS,
            SearchFilter.PLAYLISTS,
        )) {
            assertNotNull(filter.name, filter.params)
        }
        assertNull(SearchFilter.ALL.params)
    }

    @Test
    fun addRecentKeepsTwelveNewestFirst() {
        var recents = emptyList<String>()
        for (i in 1..13) {
            recents = Search.addRecent(recents, "q$i")
        }
        assertEquals(12, recents.size)
        assertEquals((13 downTo 2).map { "q$it" }, recents)

        recents = Search.addRecent(recents, "daft punk")
        recents = Search.addRecent(recents, "other")
        recents = Search.addRecent(recents, "Daft Punk")
        assertEquals("Daft Punk", recents.first())
        assertEquals(1, recents.count { it.equals("daft punk", ignoreCase = true) })

        val beforeBlank = recents
        assertEquals(beforeBlank, Search.addRecent(recents, "   "))
    }

    @Test
    fun appendToAddsToTheFilterGroupWithoutDuplicates() {
        val initial = SearchResults(songs = listOf(songItem("a")), continuation = "T1")
        val updated = Search.appendTo(
            initial,
            SearchFilter.SONGS,
            listOf(songItem("a"), songItem("b")),
            "T2",
        )
        assertEquals(listOf("a", "b"), updated.songs.map { it.id })
        assertEquals("T2", updated.continuation)
    }

    @Test
    fun searchSendsQueryAndParams() = runBlocking {
        var capturedUrl = ""
        var capturedBody = ""
        var capturedHeaders = emptyMap<String, String>()
        HomeFeed.call = { url, headers, body ->
            capturedUrl = url
            capturedHeaders = headers
            capturedBody = body
            "{}"
        }

        Search.search("  daft punk ", SearchFilter.SONGS)

        assertTrue(capturedUrl.endsWith("/youtubei/v1/search"))
        assertTrue(capturedBody.contains(""""query":"daft punk""""))
        assertTrue(capturedBody.contains(SearchFilter.SONGS.params!!))
        assertFalse(capturedHeaders.keys.any { it.equals("Cookie", ignoreCase = true) })
    }

    @Test
    fun blankSearchMakesNoRequest() = runBlocking {
        var called = false
        HomeFeed.call = { _, _, _ ->
            called = true
            "{}"
        }

        val results = Search.search("   ", SearchFilter.ALL)

        assertFalse(called)
        assertEquals(SearchResults(), results)
    }

    @Test
    fun moreSendsContinuationQuery() = runBlocking {
        var capturedUrl = ""
        HomeFeed.call = { url, _, _ ->
            capturedUrl = url
            "{}"
        }

        Search.more("T1")

        assertTrue(capturedUrl.contains("ctoken=T1"))
        assertTrue(capturedUrl.contains("continuation=T1"))
        assertTrue(capturedUrl.contains("type=next"))
    }
}
