package com.anshbhatt.dotmusic.android.data.innertube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerClientTest {

    @Test
    fun forStreamUrl_matchesWebRemixHeaders() {
        val client = PlayerClient.forStreamUrl(
            "https://rr1---sn-test.googlevideo.com/videoplayback?c=WEB_REMIX&cver=1.20260707.12.00&clen=4000000",
        )
        val headers = client.mediaHeaders()
        assertEquals("WEB_REMIX", client.clientName)
        assertEquals("https://music.youtube.com", headers["Origin"])
        assertEquals("https://music.youtube.com/", headers["Referer"])
    }

    @Test
    fun forStreamUrl_matchesNativeIosWithoutOrigin() {
        val client = PlayerClient.forStreamUrl(
            "https://rr1---sn-test.googlevideo.com/videoplayback?c=IOS&cver=21.29.1&clen=4000000",
        )
        val headers = client.mediaHeaders()
        assertEquals("IOS", client.clientName)
        assertEquals("21.29.1", client.clientVersion)
        assertNull(headers["Origin"])
        assertNull(headers["Referer"])
    }

    @Test
    fun rangeBytesFor_narrowsVrAndUsesOneMibOtherwise() {
        assertEquals(
            512L * 1024L,
            PlayerClient.rangeBytesFor("https://rr1.googlevideo.com/videoplayback?c=ANDROID_VR"),
        )
        assertEquals(
            1024L * 1024L,
            PlayerClient.rangeBytesFor("https://rr1.googlevideo.com/videoplayback?c=IOS"),
        )
        assertEquals(
            Long.MAX_VALUE,
            PlayerClient.rangeBytesFor("https://example.com/audio.m4a"),
        )
    }
}
