package com.anshbhatt.dotmusic.android.data

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PagesTest {

    private val realCall = HomeFeed.call

    @After
    fun restore() {
        HomeFeed.call = realCall
    }

    // ---- fixture helpers ----

    private fun runs(vararg texts: String): String =
        texts.joinToString(",", "[", "]") { """{"text":"$it"}""" }

    /**
     * A musicResponsiveListItemRenderer row. `id` null produces a row with no videoId
     * anywhere, like an unavailable track.
     */
    private fun playlistRow(
        id: String?,
        title: String,
        artist: String = "Artist",
        artistId: String? = "UCartist",
        duration: String? = null,
        thumbnail: String? = null,
        setVideoId: String? = null,
    ): String {
        val fields = mutableListOf<String>()
        if (id != null) {
            val dataFields = mutableListOf(""""videoId":"$id"""")
            if (setVideoId != null) {
                dataFields += """"playlistSetVideoId":"$setVideoId""""
            }
            fields += """"playlistItemData":{${dataFields.joinToString(",")}}"""
        }
        val artistRun = if (artistId != null) {
            """{"text":"$artist","navigationEndpoint":{"browseEndpoint":{"browseId":"$artistId"}}}"""
        } else {
            """{"text":"$artist"}"""
        }
        fields += """"flexColumns":[
            {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"$title"}]}}},
            {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[$artistRun]}}}
        ]"""
        if (duration != null) {
            fields += """"fixedColumns":[{"musicResponsiveListItemFixedColumnRenderer":{"text":{"runs":[{"text":"$duration"}]}}}]"""
        }
        if (thumbnail != null) {
            fields += """"thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"$thumbnail"}]}}}"""
        }
        return """{"musicResponsiveListItemRenderer":{${fields.joinToString(",")}}}"""
    }

    private fun continuationItem(token: String): String =
        """{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"$token"}}}}"""

    private fun playlistJson(header: String, shelfItems: List<String>): String =
        """{"header":{"musicResponsiveHeaderRenderer":$header},"contents":{"twoColumnBrowseResultsRenderer":{"secondaryContents":{"sectionListRenderer":{"contents":[{"musicPlaylistShelfRenderer":{"contents":[${shelfItems.joinToString(",")}]}}]}}}}}"""

    private fun card(title: String, endpoint: String): String =
        """{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"$title"}]},"subtitle":{"runs":[{"text":"Sub"}]},"navigationEndpoint":$endpoint}}"""

    private fun carousel(title: String, items: List<String>): String =
        """{"musicCarouselShelfRenderer":{"header":{"musicCarouselShelfBasicHeaderRenderer":{"title":{"runs":[{"text":"$title"}]}}},"contents":[${items.joinToString(",")}]}}"""

    private fun watchPlaylistItem(id: String): String =
        """{"menuNavigationItemRenderer":{"navigationEndpoint":{"watchPlaylistEndpoint":{"playlistId":"$id"}}}}"""

    private fun bookmarkButton(toggled: Boolean, extra: String? = null): String {
        val fields = mutableListOf(
            """"isToggled":$toggled""",
            """"defaultIcon":{"iconType":"BOOKMARK_BORDER"}""",
        )
        if (extra != null) fields += extra
        return """{"toggleButtonRenderer":{${fields.joinToString(",")}}}"""
    }

    // ---- pages helpers ----

    @Test
    fun browseIdForAddsVL() {
        assertEquals("VLPLx", Pages.browseIdFor("PLx"))
        assertEquals("VLPLx", Pages.browseIdFor("VLPLx"))
        assertEquals("MPREb_a", Pages.browseIdFor("MPREb_a"))
        assertEquals("VLRDCLAKx", Pages.browseIdFor(" RDCLAKx "))
        assertEquals("VLLM", Pages.browseIdFor("LM"))
    }

    @Test
    fun validatesArtistId() {
        assertTrue(Pages.isValidArtistId("UCabc_-1"))
        assertFalse(Pages.isValidArtistId("PLabc"))
        assertFalse(Pages.isValidArtistId("UC a"))
        assertFalse(Pages.isValidArtistId("UC" + "x".repeat(70)))
    }

    // ---- playlist / album parsing ----

    @Test
    fun parsesPlaylistHeaderAndTracks() {
        val header = """{
            "title":{"runs":${runs("Road Trip")}},
            "subtitle":{"runs":${runs("Playlist", " • ", "Ansh")}},
            "secondSubtitle":{"runs":${runs("2 songs", " • ", "7 minutes")}},
            "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[
                {"url":"https://lh3.googleusercontent.com/p=w120-h120"}
            ]}}}
        }""".trimIndent()

        val json = playlistJson(
            header,
            listOf(
                playlistRow(
                    id = "a",
                    title = "Song A",
                    artist = "Artist A",
                    artistId = "UCa",
                    duration = "3:00",
                    thumbnail = "https://lh3.googleusercontent.com/a=w60-h60-l90-rj",
                ),
                playlistRow(id = "b", title = "Song B"),
                playlistRow(id = null, title = "Removed Song", artist = "Unknown", artistId = null),
            ),
        )

        val page = Pages.parsePlaylist(json, "PLx")!!
        assertEquals("Road Trip", page.title)
        assertEquals("Playlist • Ansh", page.author)
        assertEquals("2 songs • 7 minutes", page.countText)
        assertEquals("Playlist", page.kind)
        assertEquals(listOf("a", "b"), page.tracks.map { it.videoId })

        val first = page.tracks[0]
        assertEquals("Song A", first.title)
        assertEquals("Artist A", first.artist)
        assertEquals(180L, first.durationSec)

        val expectedHeaderThumb = "https://lh3.googleusercontent.com/p=w800-h800-l90-rj"
        assertEquals(expectedHeaderThumb, page.tracks[1].thumbnail)
    }

    @Test
    fun albumTracksTakeTheAlbumCover() {
        val header = """{
            "title":{"runs":${runs("Discovery")}},
            "subtitle":{"runs":${runs("Album", " • ", "2013")}},
            "straplineTextOne":{"runs":[{"text":"Daft Punk","navigationEndpoint":{"browseEndpoint":{"browseId":"UCdp"}}}]},
            "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[
                {"url":"https://lh3.googleusercontent.com/album=w120-h120"}
            ]}}}
        }""".trimIndent()

        val json = playlistJson(
            header,
            listOf(
                playlistRow(id = "t1", title = "One More Time", artist = "Daft Punk", artistId = "UCdp"),
                playlistRow(id = "t2", title = "Aerodynamic", artist = "Daft Punk", artistId = "UCdp"),
            ),
        )

        val page = Pages.parsePlaylist(json, "MPREb_discovery")!!
        assertEquals("Discovery", page.title)
        assertEquals("Album", page.kind)
        assertEquals("2013", page.year)
        assertEquals("Daft Punk", page.author)
        assertEquals(2, page.tracks.size)

        val expectedCover = "https://lh3.googleusercontent.com/album=w800-h800-l90-rj"
        assertTrue(page.tracks.all { it.thumbnail == expectedCover })
    }

    @Test
    fun radioIdFromHeader() {
        val header = """{
            "title":{"runs":${runs("Mix")}},
            "subtitle":{"runs":${runs("Playlist")}},
            "buttons":[{"menuRenderer":{"items":[
                {"menuNavigationItemRenderer":{"navigationEndpoint":{"watchPlaylistEndpoint":{"playlistId":"OLAK5uy_album"}}}},
                {"menuNavigationItemRenderer":{"navigationEndpoint":{"watchPlaylistEndpoint":{"playlistId":"RDAMPLOLAK5uy_album"}}}}
            ]}}]
        }""".trimIndent()

        val page = Pages.parsePlaylist(playlistJson(header, listOf(playlistRow("a", "Song A"))), "MPREb_album")!!
        assertEquals("RDAMPLOLAK5uy_album", page.radioId)
    }

    @Test
    fun newerContinuationsAreFollowed() {
        val json = """{"onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[
            ${playlistRow("a", "Song a")},
            ${playlistRow("b", "Song b")},
            ${continuationItem("NEXT")}
        ]}}]}"""

        val (songs, token) = Pages.parsePlaylistMore(json)
        assertEquals(listOf("a", "b"), songs.map { it.videoId })
        assertEquals("NEXT", token)
    }

    @Test
    fun olderContinuationsAreFollowedAndTheLastPageEnds() {
        val page = """{"continuationContents":{"musicPlaylistShelfContinuation":{
            "contents":[${playlistRow("c", "Song c")}],
            "continuations":[{"nextContinuationData":{"continuation":"OLD"}}]
        }}}"""

        val (songs, token) = Pages.parsePlaylistMore(page)
        assertEquals(listOf("c"), songs.map { it.videoId })
        assertEquals("OLD", token)

        val last = """{"continuationContents":{"musicPlaylistShelfContinuation":{
            "contents":[${playlistRow("d", "Song d")}]
        }}}"""
        val (lastSongs, lastToken) = Pages.parsePlaylistMore(last)
        assertEquals(listOf("d"), lastSongs.map { it.videoId })
        assertNull(lastToken)
    }

    @Test
    fun firstPageContinuationToken() {
        val header = """{"title":{"runs":${runs("Mix")}},"subtitle":{"runs":${runs("Playlist")}}}"""
        val json = playlistJson(
            header,
            listOf(playlistRow("a", "Song A"), continuationItem("T1")),
        )

        val page = Pages.parsePlaylist(json, "PLx")!!
        assertEquals("T1", page.continuation)
    }

    // ---- artist parsing ----

    @Test
    fun parsesArtistPage() {
        val sample = """
            {
              "header": {
                "musicImmersiveHeaderRenderer": {
                  "title": { "runs": [{ "text": "Test Artist" }] },
                  "description": { "runs": [{ "text": "An indie artist biography." }] },
                  "thumbnail": {
                    "musicThumbnailRenderer": {
                      "thumbnail": {
                        "thumbnails": [
                          { "url": "https://lh3.googleusercontent.com/small" },
                          { "url": "https://lh3.googleusercontent.com/large=w544-h544-l90-rj" }
                        ]
                      }
                    }
                  },
                  "subscriptionButton": {
                    "subscribeButtonRenderer": {
                      "subscriberCountText": {
                        "runs": [{ "text": "1.2M subscribers" }]
                      }
                    }
                  }
                }
              },
              "contents": {
                "singleColumnBrowseResultsRenderer": {
                  "tabs": [
                    {
                      "tabRenderer": {
                        "content": {
                          "sectionListRenderer": {
                            "contents": [
                              {
                                "musicShelfRenderer": {
                                  "title": {
                                    "runs": [
                                      {
                                        "text": "Top songs",
                                        "navigationEndpoint": {
                                          "browseEndpoint": { "browseId": "VLPL_songs_123" }
                                        }
                                      }
                                    ]
                                  },
                                  "contents": [
                                    {
                                      "musicResponsiveListItemRenderer": {
                                        "playlistItemData": { "videoId": "song_vid_1" },
                                        "flexColumns": [
                                          {
                                            "musicResponsiveListItemFlexColumnRenderer": {
                                              "text": { "runs": [{ "text": "Song Title" }] }
                                            }
                                          },
                                          {
                                            "musicResponsiveListItemFlexColumnRenderer": {
                                              "text": {
                                                "runs": [
                                                  {
                                                    "text": "Test Artist",
                                                    "navigationEndpoint": {
                                                      "browseEndpoint": {
                                                        "browseId": "UCxxxx",
                                                        "browseEndpointContextSupportedConfigs": {
                                                          "browseEndpointContextMusicConfig": {
                                                            "pageType": "MUSIC_PAGE_TYPE_ARTIST"
                                                          }
                                                        }
                                                      }
                                                    }
                                                  }
                                                ]
                                              }
                                            }
                                          }
                                        ],
                                        "fixedColumns": [
                                          {
                                            "musicResponsiveListItemFixedColumnRenderer": {
                                              "text": { "runs": [{ "text": "3:45" }] }
                                            }
                                          }
                                        ],
                                        "thumbnail": {
                                          "musicThumbnailRenderer": {
                                            "thumbnail": {
                                              "thumbnails": [
                                                { "url": "https://lh3.googleusercontent.com/track=w120-h120-l90-rj" }
                                              ]
                                            }
                                          }
                                        }
                                      }
                                    }
                                  ]
                                }
                              },
                              {
                                "musicCarouselShelfRenderer": {
                                  "header": {
                                    "musicCarouselShelfBasicHeaderRenderer": {
                                      "title": { "runs": [{ "text": "Albums" }] }
                                    }
                                  },
                                  "contents": [
                                    {
                                      "musicTwoRowItemRenderer": {
                                        "title": { "runs": [{ "text": "Debut Album" }] },
                                        "subtitle": { "runs": [{ "text": "2023 • Album" }] },
                                        "navigationEndpoint": {
                                          "browseEndpoint": {
                                            "browseId": "MPREb_debut_album",
                                            "browseEndpointContextSupportedConfigs": {
                                              "browseEndpointContextMusicConfig": {
                                                "pageType": "MUSIC_PAGE_TYPE_ALBUM"
                                              }
                                            }
                                          }
                                        },
                                        "thumbnailRenderer": {
                                          "musicThumbnailRenderer": {
                                            "thumbnail": {
                                              "thumbnails": [
                                                { "url": "https://lh3.googleusercontent.com/album=w544-h544-l90-rj" }
                                              ]
                                            }
                                          }
                                        }
                                      }
                                    }
                                  ]
                                }
                              }
                            ]
                          }
                        }
                      }
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val page = Pages.parseArtist(sample, "UCxxxx")!!
        assertEquals("Test Artist", page.name)
        assertEquals("1.2M subscribers", page.subscribers)
        assertEquals("An indie artist biography.", page.description)
        assertEquals(1, page.albums.size)
        assertEquals("Debut Album", page.albums[0].title)
        assertEquals("MPREb_debut_album", page.albums[0].id)
        assertEquals(ItemKind.ALBUM, page.albums[0].kind)
        assertEquals(listOf("song_vid_1"), page.songs.map { it.videoId })
        assertEquals("Song Title", page.songs[0].title)
        assertEquals("PL_songs_123", page.songsPlaylistId)
    }

    @Test
    fun appendsSubscribersWhenNumericOnly() {
        val sample = """
            {
              "header": {
                "musicVisualHeaderRenderer": {
                  "title": { "runs": [{ "text": "Band" }] },
                  "subscriptionButton": {
                    "subscribeButtonRenderer": {
                      "subscriberCountText": {
                        "runs": [{ "text": "450" }]
                      }
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val page = Pages.parseArtist(sample, "UC123")!!
        assertEquals("450 subscribers", page.subscribers)
    }

    @Test
    fun otherShelvesAreKeptInPageOrder() {
        val albumEndpoint = """{"browseEndpoint":{"browseId":"MPREb_album"}}"""
        val videoEndpoint = """{"watchEndpoint":{"videoId":"vid1"}}"""
        val artistEndpoint = """{"browseEndpoint":{"browseId":"UCjustice","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_ARTIST"}}}}"""
        val singleEndpoint = """{"browseEndpoint":{"browseId":"MPREb_single"}}"""

        val sections = listOf(
            carousel("Albums", listOf(card("Discovery", albumEndpoint))),
            carousel("Videos", listOf(card("Around the World", videoEndpoint))),
            carousel("Fans might also like", listOf(card("Justice", artistEndpoint))),
            carousel("Empty shelf", emptyList()),
            carousel("Singles & EPs", listOf(card("One More Time", singleEndpoint))),
        ).joinToString(",")

        val json = """{
            "header":{"musicImmersiveHeaderRenderer":{"title":{"runs":${runs("Daft Punk")}}}},
            "contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{
                "sectionListRenderer":{"contents":[$sections]}
            }}}]}}
        }""".trimIndent()

        val page = Pages.parseArtist(json, "UCbrowse")!!

        assertEquals(1, page.albums.size)
        assertEquals("MPREb_album", page.albums[0].id)
        assertEquals(1, page.singles.size)
        assertEquals("MPREb_single", page.singles[0].id)

        assertEquals(listOf("Videos", "Fans might also like"), page.sections.map { it.first })

        val video = page.sections[0].second[0]
        assertEquals("vid1", video.id)
        assertEquals(ItemKind.SONG, video.kind)

        val similar = page.sections[1].second[0]
        assertEquals("UCjustice", similar.id)
        assertEquals(ItemKind.ARTIST, similar.kind)
    }

    @Test
    fun artistRadioFromHeader() {
        val sample = """{
            "header":{"musicImmersiveHeaderRenderer":{
                "title":{"runs":${runs("Daft Punk")}},
                "startRadioButton":{"buttonRenderer":{"navigationEndpoint":{"watchEndpoint":{
                    "videoId":"v",
                    "playlistId":"RDEMabc"
                }}}}
            }}
        }""".trimIndent()

        val page = Pages.parseArtist(sample, "UCdp")!!
        assertEquals("RDEMabc", page.radioPlaylistId)
        assertEquals("v", page.radioVideoId)
    }

    @Test
    fun notAnArtistPageIsNull() {
        assertNull(Pages.parseArtist("{}", "UCx"))
    }

    // ---- network flows ----

    @Test
    fun playlistFollowsContinuations() = runBlocking {
        var calls = 0
        val urls = mutableListOf<String>()
        val bodies = mutableListOf<String>()
        HomeFeed.call = { url, _, body ->
            calls++
            urls += url
            bodies += body
            if (calls == 1) {
                val header = """{"title":{"runs":${runs("Road Trip")}},"subtitle":{"runs":${runs("Playlist")}}}"""
                playlistJson(
                    header,
                    listOf(
                        playlistRow("a", "Song A"),
                        playlistRow("b", "Song B"),
                        continuationItem("T1"),
                    ),
                )
            } else {
                """{"onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[${playlistRow("c", "Song C")}]}}]}"""
            }
        }

        val page = Pages.playlist("PLx", null, null)

        assertEquals(listOf("a", "b", "c"), page.tracks.map { it.videoId })
        assertEquals(3, page.tracks.size)
        assertEquals(2, calls)
        assertTrue(bodies[0].contains("\"browseId\":\"VLPLx\""))
        assertTrue(urls[1].contains("ctoken=T1"))
        assertTrue(urls[1].contains("continuation=T1"))
        assertTrue(urls[1].contains("type=next"))
    }

    @Test
    fun playlistStopsOnRepeatedToken() = runBlocking {
        var calls = 0
        HomeFeed.call = { _, _, _ ->
            calls++
            if (calls == 1) {
                val header = """{"title":{"runs":${runs("Road Trip")}}}"""
                playlistJson(
                    header,
                    listOf(playlistRow("a", "Song A"), continuationItem("SAME")),
                )
            } else {
                """{"continuationContents":{"musicPlaylistShelfContinuation":{"contents":[
                    ${playlistRow("b", "Song B")},
                    ${continuationItem("SAME")}
                ]}}}"""
            }
        }

        val page = Pages.playlist("PLx", null, null)

        assertEquals(2, calls)
        assertEquals(2, page.tracks.size)
    }

    @Test
    fun radioRequiresRdPrefix() = runBlocking {
        var calls = 0
        HomeFeed.call = { _, _, _ ->
            calls++
            "{}"
        }

        assertTrue(Pages.radio("PLx", null, null, null).isEmpty())
        assertEquals(0, calls)

        var seenUrl = ""
        var seenBody = ""
        HomeFeed.call = { url, _, body ->
            seenUrl = url
            seenBody = body
            "{}"
        }

        Pages.radio("RDEMabc", "v", null, null)

        assertTrue(seenUrl.endsWith("/youtubei/v1/next"))
        assertTrue(seenBody.contains("\"playlistId\":\"RDEMabc\""))
        assertTrue(seenBody.contains("\"videoId\":\"v\""))
        assertTrue(seenBody.contains("\"isAudioOnly\":true"))
    }

    // ---- playlist save / setVideoId (playlist.rs ports) ----

    @Test
    fun anAlbumIsSavedByItsPlaylistIdAndHasARadio() {
        val header = """{"buttons":[
            ${bookmarkButton(toggled = false)},
            {"musicPlayButtonRenderer":{"playNavigationEndpoint":{"watchPlaylistEndpoint":{"playlistId":"OLAK5uy_album"}}}},
            {"menuRenderer":{"items":[${watchPlaylistItem("OLAK5uy_album")},${watchPlaylistItem("RDAMPLOLAK5uy_album")}]}}
        ]}"""
        val page = Pages.parsePlaylist(playlistJson(header, emptyList()), "MPREb_album")!!
        assertEquals(false, page.saved)
        assertEquals("OLAK5uy_album", page.saveId)
        assertEquals("RDAMPLOLAK5uy_album", page.radioId)
    }

    @Test
    fun aPlaylistIsSavedByItsOwnId() {
        val header = """{"buttons":[
            ${bookmarkButton(toggled = true)},
            {"menuRenderer":{"items":[${watchPlaylistItem("RDCLAK5uy_list")},${watchPlaylistItem("RDAMPLRDCLAK5uy_list")}]}}
        ]}"""
        val page = Pages.parsePlaylist(playlistJson(header, emptyList()), "VLRDCLAK5uy_list")!!
        assertEquals(true, page.saved)
        assertEquals("RDCLAK5uy_list", page.saveId)
        assertEquals("RDAMPLRDCLAK5uy_list", page.radioId)
    }

    @Test
    fun aSignedInSaveButtonNamesWhatItSaves() {
        val header = """{"buttons":[${bookmarkButton(
            toggled = false,
            extra = """"defaultServiceEndpoint":{"likeEndpoint":{"status":"LIKE","target":{"playlistId":"OLAK5uy_named"}}}""",
        )}]}"""
        val page = Pages.parsePlaylist(playlistJson(header, emptyList()), "MPREb_album")!!
        assertEquals("OLAK5uy_named", page.saveId)
        assertEquals(false, page.saved)
    }

    @Test
    fun aPageWithoutASaveButtonCannotBeSaved() {
        val ownHeader = """{"buttons":[
            {"toggleButtonRenderer":{"isToggled":false,"defaultIcon":{"iconType":"EDIT"}}},
            {"menuRenderer":{"items":[${watchPlaylistItem("RDAMPLPLmine")}]}}
        ]}"""
        val own = Pages.parsePlaylist(playlistJson(ownHeader, emptyList()), "VLPLmine")!!
        assertNull(own.saved)
        assertNull(own.saveId)
        assertEquals("RDAMPLPLmine", own.radioId)

        val noHeader = Pages.parsePlaylist("{}", "VLPLmine")!!
        assertNull(noHeader.saved)
        assertNull(noHeader.saveId)
        assertNull(noHeader.radioId)
    }

    @Test
    fun aPlaylistRowCarriesItsOwnId() {
        val header = """{"title":{"runs":${runs("Mix")}}}"""
        val withoutSetId = Pages.parsePlaylist(
            playlistJson(header, listOf(playlistRow("a", "Song A"))),
            "PLx",
        )!!
        assertEquals(listOf<String?>(null), withoutSetId.setVideoIds)

        val withSetId = Pages.parsePlaylist(
            playlistJson(header, listOf(playlistRow("a", "Song A", setVideoId = "56B44F6D10557CC6"))),
            "PLx",
        )!!
        assertEquals(listOf<String?>("56B44F6D10557CC6"), withSetId.setVideoIds)
    }

    // ---- artist subscribe / radio (artist.rs ports) ----

    @Test
    fun readsSubscribeAndRadioFromTheHeader() {
        val json = """{
            "header":{"musicImmersiveHeaderRenderer":{
                "title":{"runs":${runs("Daft Punk")}},
                "subscriptionButton":{"subscribeButtonRenderer":{
                    "subscribed":true,
                    "channelId":"UC_channel",
                    "subscriberCountText":{"runs":[{"text":"7.23M"}]}
                }},
                "startRadioButton":{"buttonRenderer":{"navigationEndpoint":{"watchEndpoint":{
                    "videoId":"gdfEIQ7QdLw",
                    "playlistId":"RDEMni3jl65KF37F9JYsJM8DGg"
                }}}}
            }}
        }""".trimIndent()
        val artist = Pages.parseArtist(json, "UCbrowse")!!
        assertEquals(true, artist.subscribed)
        assertEquals("UC_channel", artist.channelId)
        assertEquals("gdfEIQ7QdLw", artist.radioVideoId)
        assertEquals("RDEMni3jl65KF37F9JYsJM8DGg", artist.radioPlaylistId)
    }

    @Test
    fun aHeaderWithoutThoseButtonsOffersNeither() {
        val json = """{"header":{"musicImmersiveHeaderRenderer":{"title":{"runs":${runs("Someone")}}}}}"""
        val artist = Pages.parseArtist(json, "UCbrowse")!!
        assertNull(artist.subscribed)
        assertNull(artist.channelId)
        assertNull(artist.radioVideoId)
        assertNull(artist.radioPlaylistId)
    }
}
