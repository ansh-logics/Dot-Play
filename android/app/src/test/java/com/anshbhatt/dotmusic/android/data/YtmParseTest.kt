package com.anshbhatt.dotmusic.android.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YtmParseTest {

    private val realCall = HomeFeed.call

    @After
    fun restore() {
        HomeFeed.call = realCall
    }

    @Test
    fun songFromTwoRowCard() {
        val json = """
            {"musicTwoRowItemRenderer":{
              "title":{"runs":[{"text":"One More Time"}]},
              "subtitle":{"runs":[
                {"text":"Song"},
                {"text":" • "},
                {"text":"Daft Punk","navigationEndpoint":{"browseEndpoint":{
                  "browseId":"UCdp",
                  "browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_ARTIST"}}
                }}}
              ]},
              "thumbnailRenderer":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[
                {"url":"https://lh3.googleusercontent.com/a=w60-h60-l90-rj"},
                {"url":"https://lh3.googleusercontent.com/a=w120-h120-l90-rj"}
              ]}}},
              "navigationEndpoint":{"watchEndpoint":{"videoId":"vid1"}}
            }}
        """.trimIndent()

        val item = Ytm.parseItem(Json.parseToJsonElement(json))
        assertNotNull(item)
        assertEquals(ItemKind.SONG, item!!.kind)
        assertEquals("vid1", item.id)
        assertEquals("One More Time", item.title)
        assertEquals("Daft Punk", item.subtitle)
        assertEquals("https://lh3.googleusercontent.com/a=w800-h800-l90-rj", item.thumbnail)
        assertNotNull(item.song)
        assertEquals("vid1", item.song!!.videoId)
        assertEquals("https://music.youtube.com/watch?v=vid1", item.song!!.url)
    }

    @Test
    fun songFromListRow() {
        val json = """
            {"musicResponsiveListItemRenderer":{
              "flexColumns":[
                {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[
                  {"text":"Get Lucky","navigationEndpoint":{"watchEndpoint":{"videoId":"vid2"}}}
                ]}}},
                {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[
                  {"text":"Daft Punk","navigationEndpoint":{"browseEndpoint":{
                    "browseId":"UCdp",
                    "browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_ARTIST"}}
                  }}},
                  {"text":" • "},
                  {"text":"Random Access Memories"},
                  {"text":" • "},
                  {"text":"6:09"}
                ]}}}
              ],
              "fixedColumns":[
                {"musicResponsiveListItemFixedColumnRenderer":{"text":{"runs":[{"text":"6:09"}]}}}
              ]
            }}
        """.trimIndent()

        val item = Ytm.parseItem(Json.parseToJsonElement(json))
        assertNotNull(item)
        assertEquals(ItemKind.SONG, item!!.kind)
        assertEquals("vid2", item.id)
        assertEquals("Get Lucky", item.title)
        assertEquals("Daft Punk", item.subtitle)
        assertNotNull(item.song)
        assertEquals(369L, item.song!!.durationSec)
    }

    @Test
    fun albumCard() {
        val json = """
            {"musicTwoRowItemRenderer":{
              "title":{"runs":[{"text":"Discovery"}]},
              "subtitle":{"runs":[
                {"text":"Album"},
                {"text":" • "},
                {"text":"Daft Punk","navigationEndpoint":{"browseEndpoint":{
                  "browseId":"UCdp",
                  "browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_ARTIST"}}
                }}}
              ]},
              "navigationEndpoint":{"browseEndpoint":{
                "browseId":"MPREb_album",
                "browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_ALBUM"}}
              }}
            }}
        """.trimIndent()

        val item = Ytm.parseItem(Json.parseToJsonElement(json))
        assertNotNull(item)
        assertEquals(ItemKind.ALBUM, item!!.kind)
        assertEquals("MPREb_album", item.id)
        assertEquals("Discovery", item.title)
        assertEquals("Daft Punk", item.subtitle)
        assertNull(item.song)
    }

    @Test
    fun playlistCardStripsVL() {
        val json = """
            {"musicTwoRowItemRenderer":{
              "title":{"runs":[{"text":"Favorites"}]},
              "subtitle":{"runs":[{"text":"Playlist"},{"text":" • "},{"text":"Someone"}]},
              "navigationEndpoint":{"browseEndpoint":{
                "browseId":"VLPLabc",
                "browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_PLAYLIST"}}
              }}
            }}
        """.trimIndent()

        val item = Ytm.parseItem(Json.parseToJsonElement(json))
        assertNotNull(item)
        assertEquals(ItemKind.PLAYLIST, item!!.kind)
        assertEquals("PLabc", item.id)
        assertEquals("Someone", item.subtitle)
        assertNull(item.song)
    }

    @Test
    fun artistRow() {
        val json = """
            {"musicResponsiveListItemRenderer":{
              "flexColumns":[
                {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Daft Punk"}]}}},
                {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[
                  {"text":"Artist"},{"text":" • "},{"text":"10M subscribers"}
                ]}}}
              ],
              "navigationEndpoint":{"browseEndpoint":{
                "browseId":"UCdp",
                "browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_ARTIST"}}
              }}
            }}
        """.trimIndent()

        val item = Ytm.parseItem(Json.parseToJsonElement(json))
        assertNotNull(item)
        assertEquals(ItemKind.ARTIST, item!!.kind)
        assertEquals("UCdp", item.id)
        assertEquals("Daft Punk", item.title)
        assertNull(item.song)
    }

    @Test
    fun songBadgeWinsOverBrowse() {
        val json = """
            {"musicTwoRowItemRenderer":{
              "title":{"runs":[{"text":"Instant Crush"}]},
              "subtitle":{"runs":[{"text":"Song"},{"text":" • "},{"text":"Daft Punk"}]},
              "navigationEndpoint":{"browseEndpoint":{"browseId":"MPREb_x"}},
              "thumbnailOverlay":{"musicItemThumbnailOverlayRenderer":{"content":{
                "musicPlayButtonRenderer":{"playNavigationEndpoint":{"watchEndpoint":{"videoId":"vid3"}}}
              }}}
            }}
        """.trimIndent()

        val item = Ytm.parseItem(Json.parseToJsonElement(json))
        assertNotNull(item)
        assertEquals(ItemKind.SONG, item!!.kind)
        assertEquals("vid3", item.id)
        assertNotNull(item.song)
        assertEquals("vid3", item.song!!.videoId)
    }

    @Test
    fun missingIdsDropsItem() {
        val json = """{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"Title Only"}]}}}"""
        assertNull(Ytm.parseItem(Json.parseToJsonElement(json)))
        assertNull(Ytm.parseItem(null))
    }

    @Test
    fun hqdefaultFallback() {
        val json = """
            {"musicTwoRowItemRenderer":{
              "title":{"runs":[{"text":"One More Time"}]},
              "subtitle":{"runs":[{"text":"Song"},{"text":" • "},{"text":"Daft Punk"}]},
              "navigationEndpoint":{"watchEndpoint":{"videoId":"vid1"}}
            }}
        """.trimIndent()

        val item = Ytm.parseItem(Json.parseToJsonElement(json))
        assertNotNull(item)
        assertEquals("https://i.ytimg.com/vi/vid1/hqdefault.jpg", item!!.thumbnail)
    }

    @Test
    fun artistFromRunsJoinsLinkedArtists() {
        val linkedRuns = """
            [
              {"text":"A","navigationEndpoint":{"browseEndpoint":{
                "browseId":"UCa",
                "browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_ARTIST"}}
              }}},
              {"text":" & "},
              {"text":"B","navigationEndpoint":{"browseEndpoint":{
                "browseId":"UCb",
                "browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_ARTIST"}}
              }}},
              {"text":" • "},
              {"text":"3:00"}
            ]
        """.trimIndent()
        assertEquals("A, B", Ytm.artistFromRuns(Json.parseToJsonElement(linkedRuns).jsonArray))

        val plainRuns = """[{"text":"Song"},{"text":" • "},{"text":"Plain Artist"},{"text":" • "},{"text":"2019"}]"""
        assertEquals("Plain Artist", Ytm.artistFromRuns(Json.parseToJsonElement(plainRuns).jsonArray))
    }

    @Test
    fun durationSecParses() {
        assertEquals(225L, Ytm.durationSec("3:45"))
        assertEquals(3723L, Ytm.durationSec("1:02:03"))
        assertEquals(0L, Ytm.durationSec(""))
        assertEquals(0L, Ytm.durationSec(null))
        assertEquals(0L, Ytm.durationSec("abc"))
    }

    @Test
    fun postBuildsRequest() = runBlocking {
        var seenUrl = ""
        var seenBody = ""
        HomeFeed.call = { url, _, body ->
            seenUrl = url
            seenBody = body
            "{}"
        }

        Ytm.post(
            endpoint = "browse",
            body = buildJsonObject { put("browseId", "X") },
            query = mapOf("continuation" to "a=b+c"),
            cookie = null,
            authUser = null,
        )

        assertEquals("https://music.youtube.com/youtubei/v1/browse?continuation=a%3Db%2Bc", seenUrl)
        assertTrue(seenBody.contains("\"browseId\":\"X\""))
        assertTrue(seenBody.contains("\"WEB_REMIX\""))
    }
}
