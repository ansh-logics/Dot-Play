package com.anshbhatt.dotmusic.android.data.scrobble

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.security.MessageDigest

class LastFmTest {

    private lateinit var originalPost: suspend (String, Map<String, String>) -> Pair<Int, String>

    @Before
    fun savePost() {
        originalPost = LastFm.post
    }

    @After
    fun restorePost() {
        LastFm.post = originalPost
    }

    private fun md5hex(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    @Test
    fun signsSortedParamsWithoutFormat() {
        val params = mapOf(
            "method" to "auth.getSession",
            "api_key" to "KEY",
            "token" to "TOKEN",
            "format" to "json",
        )
        val expected = md5hex("api_keyKEYmethodauth.getSessiontokenTOKENSECRET")
        assertEquals(32, expected.length)
        assertEquals(expected, LastFm.signature(params, "SECRET"))
    }

    @Test
    fun indexedParamsSortAsStrings() {
        val params = mapOf(
            "artist[2]" to "B",
            "artist[10]" to "A",
        )
        val expected = md5hex("artist[10]Aartist[2]BSECRET")
        assertEquals(expected, LastFm.signature(params, "SECRET"))
    }

    @Test
    fun classifyErrors() {
        assertEquals(LastFmResult.SIGNED_OUT, LastFm.classify(9))
        assertEquals(LastFmResult.SIGNED_OUT, LastFm.classify(4))
        assertEquals(LastFmResult.SIGNED_OUT, LastFm.classify(14))
        assertEquals(LastFmResult.RETRY, LastFm.classify(29))
        assertEquals(LastFmResult.RETRY, LastFm.classify(11))
        assertEquals(LastFmResult.REJECTED, LastFm.classify(6))
    }

    @Test
    fun numbersBatchedScrobbles() {
        val first = Listen("Artist 0", "Song 0", album = "Album 0", durationSec = 180L, startedAt = 1_700_000_000L)
        val second = Listen("Artist 1", "Song 1", album = null, durationSec = 200L, startedAt = 1_700_000_100L)
        val params = LastFm.scrobbleParams(listOf(first, second))

        assertEquals("Artist 1", params["artist[1]"])
        assertEquals("200", params["duration[1]"])
        assertEquals("1700000100", params["timestamp[1]"])
        assertFalse(params.containsKey("album[1]"))
    }

    @Test
    fun authUrlFormat() {
        assertEquals(
            "https://www.last.fm/api/auth/?api_key=KEY&token=TOK",
            LastFm.authUrl("KEY", "TOK"),
        )
    }

    @Test
    fun getTokenSignsAndReads() = runBlocking {
        var capturedForm: Map<String, String>? = null
        LastFm.post = { _, form ->
            capturedForm = form
            200 to """{"token":"T1"}"""
        }

        val token = LastFm.getToken("KEY", "SECRET")
        assertEquals("T1", token)

        val form = requireNotNull(capturedForm)
        assertEquals("auth.getToken", form["method"])
        assertEquals("KEY", form["api_key"])
        assertEquals("json", form["format"])
        val unsigned = form.filterKeys { it != "api_sig" && it != "format" }
        assertEquals(LastFm.signature(unsigned, "SECRET"), form["api_sig"])
    }

    @Test
    fun getSessionPendingIsNull() = runBlocking {
        LastFm.post = { _, _ -> 200 to """{"error":14,"message":"Unauthorized Token"}""" }
        assertNull(LastFm.getSession("KEY", "SECRET", "TOKEN"))

        LastFm.post = { _, _ -> 200 to """{"session":{"name":"ansh","key":"SK"}}""" }
        assertEquals(LastFmSession("ansh", "SK"), LastFm.getSession("KEY", "SECRET", "TOKEN"))
    }

    @Test
    fun scrobbleResults() = runBlocking {
        val listen = Listen("Artist", "Song", durationSec = 200L, startedAt = 1_700_000_000L)
        var capturedForm: Map<String, String>? = null

        LastFm.post = { _, form ->
            capturedForm = form
            200 to """{"scrobbles":{}}"""
        }
        assertEquals(LastFmResult.OK, LastFm.scrobble("KEY", "SECRET", "SK", listOf(listen)))
        assertEquals("SK", capturedForm?.get("sk"))
        assertEquals("track.scrobble", capturedForm?.get("method"))

        LastFm.post = { _, _ -> 200 to """{"error":9}""" }
        assertEquals(LastFmResult.SIGNED_OUT, LastFm.scrobble("KEY", "SECRET", "SK", listOf(listen)))

        LastFm.post = { _, _ -> 503 to "" }
        assertEquals(LastFmResult.RETRY, LastFm.scrobble("KEY", "SECRET", "SK", listOf(listen)))

        LastFm.post = { _, _ -> throw IOException("network down") }
        assertEquals(LastFmResult.RETRY, LastFm.scrobble("KEY", "SECRET", "SK", listOf(listen)))

        LastFm.post = { _, _ -> 200 to """{"error":6}""" }
        assertEquals(LastFmResult.REJECTED, LastFm.scrobble("KEY", "SECRET", "SK", listOf(listen)))
    }

    @Test
    fun nowPlayingParams() = runBlocking {
        val listen = Listen("Artist", "Song", durationSec = 200L, startedAt = 1_700_000_000L)
        var capturedForm: Map<String, String>? = null
        LastFm.post = { _, form ->
            capturedForm = form
            200 to """{"nowplaying":{}}"""
        }

        val result = LastFm.nowPlaying("KEY", "SECRET", "SK", listen)
        assertEquals(LastFmResult.OK, result)

        val form = requireNotNull(capturedForm)
        assertEquals("track.updateNowPlaying", form["method"])
        assertEquals("Artist", form["artist"])
        assertEquals("Song", form["track"])
        assertFalse(form.containsKey("timestamp"))
    }
}
