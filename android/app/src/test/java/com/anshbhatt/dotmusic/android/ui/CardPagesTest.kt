package com.anshbhatt.dotmusic.android.ui

import com.anshbhatt.dotmusic.android.data.party.PublicState
import com.anshbhatt.dotmusic.android.data.party.QueueEntry
import com.anshbhatt.dotmusic.android.data.party.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardPagesTest {
    @Test fun `answers stand beside each other only while the widest fits`() {
        assertTrue(besideEachOther(3, widest = 100f, room = 300f))
        assertFalse(besideEachOther(3, widest = 101f, room = 300f))
        assertFalse(besideEachOther(5, widest = 80f, room = 360f))
    }

    @Test fun `skins stand in one row until a name gets too wide`() {
        // 5 thumbs of 60 with gaps of 10.
        assertEquals(5, inARow(5, widest = 60f, room = 340f, gap = 10f))
        assertEquals(3, inARow(5, widest = 61f, room = 340f, gap = 10f))
        assertEquals(2, inARow(4, widest = 200f, room = 340f, gap = 10f))
    }

    @Test fun `crossfade and Last fm say what they do`() {
        assertEquals("Off: one song ends, then the next begins.", crossfadeText(0))
        assertEquals("The last 6 seconds of a song blend into the next one.", crossfadeText(6))
        assertEquals("What you play shows up in your profile.", waitingText(0))
        assertEquals("1 song is waiting to be sent.", waitingText(1))
        assertEquals("12 songs are waiting to be sent.", waitingText(12))
    }

    @Test fun `up next in a room is what comes after the current song`() {
        val queue = (1..4).map { QueueEntry("$it", Track("v$it", "t", "a", "", 100.0), null) }
        fun room(current: Int) = PublicState(emptyMap(), queue, current, null, 1, false)
        assertEquals(listOf("3", "4"), comingUp(room(1)).map { it.entryId })
        assertEquals(emptyList<String>(), comingUp(room(3)).map { it.entryId })
        assertEquals(emptyList<String>(), comingUp(room(-1)).map { it.entryId })
        assertEquals(emptyList<QueueEntry>(), comingUp(null))
    }

    @Test fun `a person is shown by a whole first letter`() {
        assertEquals("A", initial("ansh"))
        assertEquals("\u0928\u0947", initial("\u0928\u0947\u0939\u093e"))
        assertEquals("É", initial(" élodie "))
        assertEquals("\uD83D\uDE00", initial("\uD83D\uDE00 smile"))
        assertEquals("?", initial("  "))
    }
}
