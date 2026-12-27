package com.anshbhatt.dotmusic.android.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class SavedQueueTest {
    @Test
    fun `a song goes on where it was left`() {
        assertEquals(82_000L, resumeAt(82_000L, 198_000L))
    }

    @Test
    fun `a song that had hardly started begins again`() {
        assertEquals(0L, resumeAt(4_900L, 198_000L))
        assertEquals(0L, resumeAt(-1L, 198_000L))
    }

    @Test
    fun `a song that had all but ended begins again`() {
        assertEquals(0L, resumeAt(190_000L, 198_000L))
        assertEquals(0L, resumeAt(500_000L, 198_000L))
    }

    @Test
    fun `an unknown length is no reason to begin again`() {
        assertEquals(500_000L, resumeAt(500_000L, 0L))
    }
}
