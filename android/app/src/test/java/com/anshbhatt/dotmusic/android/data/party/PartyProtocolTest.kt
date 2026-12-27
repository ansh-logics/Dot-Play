package com.anshbhatt.dotmusic.android.data.party

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PartyProtocolTest {

    private val roomId = "0123456789abcdef0123456789abcdef"

    private val sampleTrack = Track(
        videoId = "v1",
        title = "Song",
        artist = "Artist",
        thumb = "https://example.com/t.jpg",
        duration = 180.0,
    )

    private fun parseJson(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    // --- IDs & URLs ---

    @Test
    fun idGeneratorsProduceLowercaseHexOfExpectedLengthsAndDistinctSecrets() {
        assertTrue(Regex("^[a-f0-9]{32}$").matches(PartyProtocol.newRoomId()))
        assertTrue(Regex("^[a-f0-9]{16}$").matches(PartyProtocol.newMemberId()))
        val s1 = PartyProtocol.newSecret()
        val s2 = PartyProtocol.newSecret()
        assertTrue(Regex("^[a-f0-9]{64}$").matches(s1))
        assertTrue(Regex("^[a-f0-9]{64}$").matches(s2))
        assertNotEquals(s1, s2)
    }

    @Test
    fun socketUrlAndInviteUrlBuildExpectedUrls() {
        val id = "a".repeat(32)
        assertEquals(
            "wss://dot-music-remote.anshbhatt140.workers.dev/party/$id",
            PartyProtocol.socketUrl(id),
        )
        assertEquals(
            "wss://custom.relay.dev/party/$id",
            PartyProtocol.socketUrl(id, "https://custom.relay.dev"),
        )
        assertEquals(
            "ws://localhost:8787/party/$id",
            PartyProtocol.socketUrl(id, "http://localhost:8787"),
        )
        assertEquals(
            "https://dot-music-remote.anshbhatt140.workers.dev/party/$id",
            PartyProtocol.inviteUrl(id),
        )
    }

    @Test
    fun parseInviteAcceptsBareIdFullUrlTrailingSeparatorsAndUppercase() {
        val invite = PartyProtocol.inviteUrl(roomId)
        assertEquals(roomId, PartyProtocol.parseInvite(roomId))
        assertEquals(roomId, PartyProtocol.parseInvite(invite))
        assertEquals(roomId, PartyProtocol.parseInvite("$invite/"))
        assertEquals(roomId, PartyProtocol.parseInvite("$invite?x=1"))
        assertEquals(roomId, PartyProtocol.parseInvite("$invite#section"))
        assertEquals(roomId, PartyProtocol.parseInvite("  ${roomId.uppercase()}  "))
        assertEquals(roomId, PartyProtocol.parseInvite("  ${invite.uppercase()}?foo=bar  "))
    }

    @Test
    fun parseInviteRejectsJunkInputs() {
        assertNull(PartyProtocol.parseInvite("hello"))
        assertNull(PartyProtocol.parseInvite("a".repeat(31)))
        assertNull(PartyProtocol.parseInvite("https://example.com/party/xyz"))
        assertNull(PartyProtocol.parseInvite("${PartyProtocol.inviteUrl(roomId)}f"))
        assertNull(PartyProtocol.parseInvite(""))
    }

    // --- Outbound frames ---

    @Test
    fun joinTrimsAndCapsNameTo32CodePoints() {
        val obj = parseJson(PartyProtocol.join("m1", "sec1", "  Riya  ", create = true))
        assertEquals("join", obj["t"]?.jsonPrimitive?.content)
        assertEquals("m1", obj["memberId"]?.jsonPrimitive?.content)
        assertEquals("sec1", obj["secret"]?.jsonPrimitive?.content)
        assertEquals("Riya", obj["name"]?.jsonPrimitive?.content)
        assertEquals(true, obj["create"]?.jsonPrimitive?.boolean)

        val longAscii = parseJson(PartyProtocol.join("m1", "sec1", "  ${"x".repeat(50)}  ", create = false))
        assertEquals("x".repeat(32), longAscii["name"]?.jsonPrimitive?.content)
        assertEquals(false, longAscii["create"]?.jsonPrimitive?.boolean)

        val longEmoji = parseJson(PartyProtocol.join("m1", "sec1", "🎵".repeat(35), create = false))
        val parsedName = longEmoji["name"]?.jsonPrimitive?.content!!
        assertEquals(32, parsedName.codePointCount(0, parsedName.length))
    }

    @Test
    fun pingProducesExpectedJson() {
        assertEquals(
            parseJson("""{"t":"ping","c":12.5}"""),
            parseJson(PartyProtocol.ping(12.5)),
        )
    }

    @Test
    fun clientControlFramesProduceExpectedShapes() {
        assertEquals(
            parseJson("""{"t":"play","position":12.5,"at":1000}"""),
            parseJson(PartyProtocol.play(12.5, 1000L)),
        )
        assertEquals(
            parseJson("""{"t":"pause","position":42.0}"""),
            parseJson(PartyProtocol.pause(42.0)),
        )
        assertEquals(
            parseJson("""{"t":"seek","position":99.5,"at":2000}"""),
            parseJson(PartyProtocol.seek(99.5, 2000L)),
        )
        assertEquals(
            parseJson(
                """{"t":"setTrack","track":{"videoId":"v1","title":"Song","artist":"Artist","thumb":"https://example.com/t.jpg","duration":180.0},"position":15.0,"paused":true}""",
            ),
            parseJson(PartyProtocol.setTrack(sampleTrack, position = 15.0, paused = true)),
        )
        assertEquals(
            parseJson(
                """{"t":"queueAdd","tracks":[{"videoId":"v1","title":"Song","artist":"Artist","thumb":"https://example.com/t.jpg","duration":180.0}],"next":true}""",
            ),
            parseJson(PartyProtocol.queueAdd(listOf(sampleTrack), next = true)),
        )
        assertEquals(
            parseJson("""{"t":"queueMove","entryId":"e1","toIndex":2}"""),
            parseJson(PartyProtocol.queueMove("e1", 2)),
        )
        assertEquals(
            parseJson("""{"t":"ended","entryId":"e1"}"""),
            parseJson(PartyProtocol.ended("e1")),
        )
        assertEquals(
            parseJson("""{"t":"grant","memberId":"m2"}"""),
            parseJson(PartyProtocol.grant("m2")),
        )
        assertEquals(
            parseJson("""{"t":"kick","memberId":"m2"}"""),
            parseJson(PartyProtocol.kick("m2")),
        )
        assertEquals(
            parseJson("""{"t":"leave"}"""),
            parseJson(PartyProtocol.leave()),
        )
    }

    // --- Inbound frames ---

    private val fullStateJson = """
        {
          "members": {
            "m1": {"id":"m1","name":"Host","role":"host","joinedAt":100,"controlSince":100,"online":true},
            "m2": {"id":"m2","name":"Listener","role":"listener","joinedAt":200,"online":true}
          },
          "queue": [
            {"entryId":"e1","videoId":"v1","title":"Song 1","artist":"Artist 1","thumb":"u1","duration":180.0,"addedBy":"m1"},
            {"entryId":"e2","videoId":"v2","title":"Song 2","artist":"Artist 2","thumb":"u2","duration":200.0,"addedBy":"m2"}
          ],
          "current": 0,
          "anchor": {"entryId":"e1","playing":true,"position":12.5,"at":4900},
          "seq": 5,
          "locked": false
        }
    """.trimIndent()

    @Test
    fun parseWelcomeDecodesFullPublicState() {
        val raw = """{"t":"welcome","you":"m1","state":$fullStateJson,"serverTime":5000}"""
        val msg = PartyProtocol.parse(raw)
        assertTrue(msg is ServerMessage.Welcome)
        val welcome = msg as ServerMessage.Welcome
        assertEquals("m1", welcome.you)
        assertEquals(5000L, welcome.serverTime)

        val state = welcome.state
        assertEquals(2, state.members.size)
        assertEquals(Role.HOST, state.members["m1"]?.role)
        assertEquals(Role.LISTENER, state.members["m2"]?.role)
        assertEquals(2, state.queue.size)
        assertEquals("e1", state.queue[0].entryId)
        assertEquals("v1", state.queue[0].track.videoId)
        assertEquals("m1", state.queue[0].addedBy)
        assertEquals(0, state.current)
        assertEquals(state.queue[0], state.currentEntry)
        assertEquals(Anchor("e1", true, 12.5, 4900L), state.anchor)
        assertEquals(5L, state.seq)
        assertFalse(state.locked)
    }

    @Test
    fun parseUpdatePongAndError() {
        val updateRaw = """{"t":"update","seq":6,"by":"m1","kind":"play","state":$fullStateJson}"""
        val update = PartyProtocol.parse(updateRaw) as ServerMessage.Update
        assertEquals(6L, update.seq)
        assertEquals("m1", update.by)
        assertEquals("play", update.kind)
        assertEquals(5L, update.state.seq)

        val pong = PartyProtocol.parse("""{"t":"pong","c":12.5,"s":5010}""")
        assertEquals(ServerMessage.Pong(c = 12.5, s = 5010L), pong)

        val error = PartyProtocol.parse("""{"t":"error","code":"noRoom"}""")
        assertEquals(ServerMessage.Error(code = "noRoom"), error)
    }

    @Test
    fun parseReturnsNullForPlainPongAndGarbage() {
        assertNull(PartyProtocol.parse("pong"))
        assertNull(PartyProtocol.parse("{not valid json"))
        assertNull(PartyProtocol.parse(""))
        assertNull(PartyProtocol.parse("""{"t":"unknown"}"""))
    }

    // --- Close codes & terminal errors ---

    @Test
    fun closeCodesAndTerminalErrorsMatchSpec() {
        assertTrue(PartyProtocol.isTerminalClose(4001))
        assertFalse(PartyProtocol.isTerminalClose(1006))

        assertTrue("kicked" in PartyProtocol.TERMINAL_ERRORS)
        assertFalse("notAllowed" in PartyProtocol.TERMINAL_ERRORS)
    }
}
