package com.anshbhatt.dotmusic.android.ui.pod

import org.junit.Assert.*
import org.junit.Test

class PodLogicTest {

    @Test
    fun `move clamps at ends`() {
        val start = PodFrame(PodPage.Main, 0, 0)
        val clampedLow = PodNav.move(start, -1, 5, 3)
        assertEquals(0, clampedLow.selected)
        assertEquals(0, clampedLow.top)

        val clampedHigh = PodNav.move(start, 10, 5, 3)
        assertEquals(4, clampedHigh.selected)
        assertEquals(2, clampedHigh.top)
    }

    @Test
    fun `move scrolls window down and up`() {
        val frame = PodFrame(PodPage.Main, 2, 0)
        val down = PodNav.move(frame, 1, 10, 3)
        assertEquals(3, down.selected)
        assertEquals(1, down.top)

        val up = PodNav.move(down, -3, 10, 3)
        assertEquals(0, up.selected)
        assertEquals(0, up.top)
    }

    @Test
    fun `move empty list`() {
        val moved = PodNav.move(PodFrame(PodPage.Main, 2, 1), 1, 0, 3)
        assertEquals(0, moved.selected)
        assertEquals(0, moved.top)
    }

    @Test
    fun `select jumps and fixes window`() {
        val start = PodFrame(PodPage.Main, 0, 0)
        val jumped = PodNav.select(start, 8, 10, 3)
        assertEquals(8, jumped.selected)
        assertEquals(6, jumped.top)

        val clamped = PodNav.select(start, 99, 10, 3)
        assertEquals(9, clamped.selected)
        assertEquals(7, clamped.top)
    }

    @Test
    fun `indexLetter`() {
        assertEquals('K', PodNav.indexLetter("Kishore Kumar"))
        assertEquals('L', PodNav.indexLetter("the local train"))
        assertEquals('#', PodNav.indexLetter("21 Savage"))
        assertNull(PodNav.indexLetter(""))
        assertNull(PodNav.indexLetter("  "))
    }

    @Test
    fun `stack push pop home`() {
        val initial = PodStack()
        assertFalse(initial.canGoBack)

        val pushed = initial.push(PodPage.Music).push(PodPage.Playlists)
        assertEquals(3, pushed.frames.size)
        assertTrue(pushed.canGoBack)

        val popped = pushed.pop()
        assertEquals(PodPage.Music, popped.current.page)

        val home = pushed.home()
        assertEquals(1, home.frames.size)
        assertEquals(PodPage.Main, home.current.page)
        assertFalse(home.canGoBack)

        val popAtMain = home.pop()
        assertEquals(home, popAtMain)
    }

    @Test
    fun `wheel accel`() {
        assertEquals(1, WheelAccel.rowsPerDetent(100f))
        assertEquals(2, WheelAccel.rowsPerDetent(500f))
        assertEquals(4, WheelAccel.rowsPerDetent(1000f))
        assertEquals(4, WheelAccel.rowsPerDetent(5000f))
    }

    @Test
    fun `gesture decide`() {
        assertEquals(WheelGesture.Mode.ROTARY, WheelGesture.decide(0f, 30f, 100f, 0f, 200f, 20f))
        assertEquals(WheelGesture.Mode.LINEAR, WheelGesture.decide(30f, 0f, 100f, 0f, 200f, 20f))
        assertEquals(WheelGesture.Mode.UNDECIDED, WheelGesture.decide(0f, 5f, 100f, 0f, 200f, 20f))
        assertEquals(WheelGesture.Mode.LINEAR, WheelGesture.decide(0f, 40f, 10f, 0f, 200f, 20f))
    }

    @Test
    fun `linear rows`() {
        val (rows, leftover) = WheelGesture.linearRows(0f, 50f, 22f)
        assertEquals(2, rows)
        assertEquals(6f, leftover, 0.001f)
        assertEquals(-1, WheelGesture.linearRows(0f, -23f, 22f).first)
    }

    @Test
    fun `decay`() {
        assertEquals(1000f, WheelGesture.decay(1000f, 0f), 0.001f)
        assertTrue(WheelGesture.decay(1000f, 1f) < 40f)
    }

    @Test
    fun `now playing mode cycles`() {
        assertEquals(NowPlayingMode.SCRUB, NowPlayingMode.NORMAL.next())
        assertEquals(NowPlayingMode.NORMAL, NowPlayingMode.UP_NEXT.next())
    }

    @Test
    fun `letters apply`() {
        assertEquals("A", PodLetters.apply("", "A"))
        assertEquals("AP ", PodLetters.apply("AP", PodLetters.SPACE))
        assertEquals("AP ", PodLetters.apply("AP ", PodLetters.SPACE))
        assertEquals("", PodLetters.apply("", PodLetters.SPACE))
        assertEquals("A", PodLetters.apply("AP", PodLetters.DELETE))
        assertEquals("", PodLetters.apply("", PodLetters.DELETE))
        assertEquals("AP", PodLetters.apply("AP", PodLetters.KEYBOARD))
        assertEquals(39, PodLetters.KEYS.size)
        assertEquals("A", PodLetters.KEYS.first())
        assertEquals(PodLetters.KEYBOARD, PodLetters.KEYS.last())
    }

    @Test
    fun `letters max length`() {
        val forty = "A".repeat(40)
        assertEquals(forty, PodLetters.apply(forty, "A"))
    }

    @Test
    fun `scrub steps`() {
        assertEquals(0L, PodScrub.seekStepMs(0L))
        assertEquals(1000L, PodScrub.seekStepMs(10_000L))
        assertEquals(4000L, PodScrub.seekStepMs(200_000L))
        assertEquals(10_000L, PodScrub.seekStepMs(3_600_000L))
        assertEquals(0L, PodScrub.clampPosition(-5L, 1000L))
        assertEquals(1000L, PodScrub.clampPosition(5000L, 1000L))
    }

    @Test
    fun `volume index`() {
        assertEquals(8, PodScrub.volumeIndex(5, 3, 15))
        assertEquals(15, PodScrub.volumeIndex(14, 5, 15))
        assertEquals(0, PodScrub.volumeIndex(1, -4, 15))
    }

    @Test
    fun `dial letters`() {
        assertEquals("A", PodDial.letterAt(270f))
        assertEquals("B", PodDial.letterAt(270f + 360f / 26f))
        assertEquals("Z", PodDial.letterAt(270f - 360f / 26f))
        assertEquals("A", PodDial.letterAt(-90f))
        assertEquals(270f, PodDial.angleOf("A"), 0.01f)
        assertEquals("M", PodDial.letterAt(PodDial.angleOf("M")))
    }
}
