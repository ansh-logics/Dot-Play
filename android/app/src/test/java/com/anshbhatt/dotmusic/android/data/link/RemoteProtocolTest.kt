package com.anshbhatt.dotmusic.android.data.link

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteProtocolTest {

    @Test
    fun parseLinkReadsTheQr() {
        val secret = ByteArray(32) { 9 }
        val room = "a".repeat(32)
        val link = "  https://dot-music-remote.example.workers.dev/#r=$room&p=${RemoteCrypto.b64(secret)}&o=mac  \n"

        val parsed = RemoteProtocol.parseLink(link)
        assertNotNull(parsed)
        parsed!!
        assertEquals("https://dot-music-remote.example.workers.dev", parsed.relayOrigin)
        assertEquals(room, parsed.room)
        assertArrayEquals(secret, parsed.pairSecret)
        assertEquals("mac", parsed.os)
    }

    @Test
    fun parseLinkRejectsBadInput() {
        val validSecret = RemoteCrypto.b64(ByteArray(32) { 1 })
        val validRoom = "a".repeat(32)

        assertNull(RemoteProtocol.parseLink("https://dot-music-remote.example.workers.dev/"))
        assertNull(RemoteProtocol.parseLink("https://dot-music-remote.example.workers.dev/#r=${"A".repeat(32)}&p=$validSecret"))
        assertNull(RemoteProtocol.parseLink("https://dot-music-remote.example.workers.dev/#r=${"a".repeat(31)}&p=$validSecret"))
        assertNull(
            RemoteProtocol.parseLink(
                "https://dot-music-remote.example.workers.dev/#r=$validRoom&p=${RemoteCrypto.b64(ByteArray(31) { 1 })}",
            ),
        )
        assertNull(RemoteProtocol.parseLink("ftp://x/#r=$validRoom&p=$validSecret"))
        assertNull(RemoteProtocol.parseLink("plain text"))
    }

    @Test
    fun socketUrlUsesWss() {
        val room = "a".repeat(32)
        val peer = "ff".repeat(16)

        assertEquals(
            "wss://h.example/room/$room?role=client&peer=$peer",
            RemoteProtocol.socketUrl("https://h.example", room, peer),
        )
        assertEquals(
            "ws://h.example/room/$room?role=client&peer=$peer",
            RemoteProtocol.socketUrl("http://h.example", room, peer),
        )
    }

    @Test
    fun newPeerIdIs32Hex() {
        val peerId = RemoteProtocol.newPeerId()
        assertTrue(Regex("^[0-9a-f]{32}$").matches(peerId))
    }

    @Test
    fun nextSeqIsMonotonic() {
        assertEquals(1_000_000L, RemoteProtocol.nextSeq(0L, 1000L))
        assertEquals(5_000_001L, RemoteProtocol.nextSeq(5_000_000L, 1000L))
    }

    @Test
    fun pairFrameOpensWithThePairKey() {
        val secret = ByteArray(32) { 3 }
        val deviceSecret = ByteArray(32) { 4 }
        val peer = "01".repeat(16)

        val frame = RemoteProtocol.pairFrame(secret, peer, "Pixel", deviceSecret)
        val outer = Json.parseToJsonElement(frame).jsonObject
        val sealed = outer["pair"]!!.jsonPrimitive.content

        val pairKey = RemoteCrypto.key(secret, RemoteCrypto.PAIR_INFO)
        val opened = RemoteCrypto.open(pairKey, "$peer|pair", sealed)
        assertNotNull(opened)

        val inner = Json.parseToJsonElement(opened!!).jsonObject
        assertEquals("Pixel", inner["name"]!!.jsonPrimitive.content)
        assertEquals(RemoteCrypto.b64(deviceSecret), inner["secret"]!!.jsonPrimitive.content)
    }

    @Test
    fun messageFrameOpensWithTheDeviceKey() {
        val deviceKey = RemoteCrypto.key(ByteArray(32) { 5 }, RemoteCrypto.DEVICE_INFO)
        val peer = "ab".repeat(16)

        val frame = RemoteProtocol.messageFrame(deviceKey, peer, RemoteProtocol.hello(42L))
        val outer = Json.parseToJsonElement(frame).jsonObject
        val sealed = outer["m"]!!.jsonPrimitive.content

        val opened = RemoteCrypto.open(deviceKey, "$peer|up", sealed)
        assertNotNull(opened)

        val expected = Json.parseToJsonElement("""{"type":"hello","seq":42}""").jsonObject
        assertEquals(expected, Json.parseToJsonElement(opened!!).jsonObject)
    }

    @Test
    fun commandShapes() {
        val actionObj = RemoteProtocol.action(1L, "seek", 12.5)
        val expectedAction = Json.parseToJsonElement("""{"type":"cmd","seq":1,"cmd":{"action":"seek","position":12.5}}""").jsonObject
        assertEquals(expectedAction, actionObj)

        val searchObj = RemoteProtocol.search(2L, 7, "  " + "x".repeat(200))
        assertEquals("search", searchObj["type"]!!.jsonPrimitive.content)
        assertEquals(2, searchObj["seq"]!!.jsonPrimitive.int)
        assertEquals(7, searchObj["id"]!!.jsonPrimitive.int)
        val q = searchObj["q"]!!.jsonPrimitive.content
        assertEquals(120, q.length)
        assertEquals("x".repeat(120), q)

        val trackObj = RemoteProtocol.trackCommand(3L, "queueTrack", "dQw4w9WgXcQ", "T", "A", null)
        assertEquals("cmd", trackObj["type"]!!.jsonPrimitive.content)
        assertEquals(3, trackObj["seq"]!!.jsonPrimitive.int)
        val cmd = trackObj["cmd"]!!.jsonObject
        assertEquals("queueTrack", cmd["type"]!!.jsonPrimitive.content)
        val track = cmd["track"]!!.jsonObject
        assertEquals("dQw4w9WgXcQ", track["videoId"]!!.jsonPrimitive.content)
        assertEquals("T", track["title"]!!.jsonPrimitive.content)
        assertEquals("A", track["artist"]!!.jsonPrimitive.content)

        var threw = false
        try {
            RemoteProtocol.trackCommand(3L, "queueTrack", "bad", "T", "A", null)
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun parseFrameKinds() {
        assertEquals(RemoteProtocol.Incoming.Host(true), RemoteProtocol.parseFrame("""{"host":"online"}"""))
        assertEquals(RemoteProtocol.Incoming.Host(false), RemoteProtocol.parseFrame("""{"host":"offline"}"""))
        assertEquals(RemoteProtocol.Incoming.Sealed("abc"), RemoteProtocol.parseFrame("""{"m":"abc"}"""))
        assertNull(RemoteProtocol.parseFrame("pong"))
        assertNull(RemoteProtocol.parseFrame("{}"))
    }

    @Test
    fun parseMessageKinds() {
        val npJson = """
            {
              "type": "nowPlaying",
              "data": {
                "title": "Song",
                "artist": "A",
                "album": null,
                "duration": 200,
                "position": 10,
                "isPlaying": true,
                "artworkUrl": "https://img.example/1.jpg",
                "videoId": "v",
                "updatedAtMs": 123456,
                "ageMs": 500
              }
            }
        """.trimIndent()
        val npMsg = RemoteProtocol.parseMessage(npJson) as RemoteMessage.NowPlaying
        assertNotNull(npMsg.data)
        val np = npMsg.data!!
        assertEquals("Song", np.title)
        assertEquals("A", np.artist)
        assertNull(np.album)
        assertEquals(200.0, np.duration, 0.0001)
        assertEquals(10.0, np.position, 0.0001)
        assertTrue(np.isPlaying)
        assertEquals(1.0, np.rate, 0.0001)
        assertEquals("https://img.example/1.jpg", np.artworkUrl)
        assertEquals("v", np.videoId)
        assertEquals(500L, np.ageMs)

        assertEquals(RemoteMessage.NowPlaying(null), RemoteProtocol.parseMessage("""{"type":"nowPlaying","data":null}"""))

        val stateJson = """
            {
              "type": "state",
              "data": {
                "upcoming": [
                  {"videoId": "v1", "title": "T1", "artist": "A1", "thumb": "https://img.example/t1.jpg"},
                  {"videoId": "v2", "title": "T2", "artist": "A2", "thumb": null}
                ],
                "shuffle": true,
                "repeat": "all",
                "autoplay": true,
                "volume": 75,
                "muted": false,
                "skin": "default",
                "liked": null,
                "total": 12
              }
            }
        """.trimIndent()
        val stateMsg = RemoteProtocol.parseMessage(stateJson) as RemoteMessage.State
        assertEquals(2, stateMsg.data.upcoming.size)
        assertEquals(75, stateMsg.data.volume)
        assertNull(stateMsg.data.liked)
        assertEquals(true, stateMsg.data.shuffle)
        assertEquals("all", stateMsg.data.repeat)
        assertEquals(false, stateMsg.data.muted)
        assertEquals(12, stateMsg.data.total)

        val searchJson = """
            {
              "type": "search",
              "id": 9,
              "results": [
                {"videoId": "dQw4w9WgXcQ", "title": "Never", "artist": "Rick", "thumbnailUrl": null, "duration": 213.0}
              ]
            }
        """.trimIndent()
        val searchMsg = RemoteProtocol.parseMessage(searchJson) as RemoteMessage.Search
        assertEquals(9, searchMsg.id)
        assertEquals(1, searchMsg.results.size)
        assertEquals("dQw4w9WgXcQ", searchMsg.results[0].videoId)

        assertEquals(RemoteMessage.Paired("My Phone"), RemoteProtocol.parseMessage("""{"type":"paired","name":"My Phone"}"""))
        assertEquals(RemoteMessage.Denied, RemoteProtocol.parseMessage("""{"type":"denied"}"""))
        assertEquals(RemoteMessage.Revoked, RemoteProtocol.parseMessage("""{"type":"revoked"}"""))
        assertEquals(RemoteMessage.Host("mac"), RemoteProtocol.parseMessage("""{"type":"host","os":"mac"}"""))
        assertNull(RemoteProtocol.parseMessage("""{"type":"unknownThing"}"""))
        assertNull(RemoteProtocol.parseMessage("not json at all"))
    }

    @Test
    fun livePositionExtrapolates() {
        val base = RemoteNowPlaying(
            title = "Song",
            artist = "A",
            album = null,
            duration = 200.0,
            position = 10.0,
            isPlaying = true,
            rate = 1.0,
            artworkUrl = null,
            videoId = "v",
            ageMs = 500L,
        )

        assertEquals(12.5, RemoteProtocol.livePosition(base, receivedAtMs = 1000L, nowMs = 3000L), 0.0001)
        assertEquals(11.0, RemoteProtocol.livePosition(base.copy(duration = 11.0), receivedAtMs = 1000L, nowMs = 3000L), 0.0001)
        assertEquals(10.0, RemoteProtocol.livePosition(base.copy(isPlaying = false), receivedAtMs = 1000L, nowMs = 3000L), 0.0001)
        assertEquals(15.0, RemoteProtocol.livePosition(base.copy(rate = 2.0), receivedAtMs = 1000L, nowMs = 3000L), 0.0001)
    }
}
