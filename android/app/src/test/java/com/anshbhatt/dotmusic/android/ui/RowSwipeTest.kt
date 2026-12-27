package com.anshbhatt.dotmusic.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RowSwipeTest {
    private val catch = 72f
    private val most = 112f

    @Test fun `the screen's sides belong to the system`() {
        assertFalse(maySwipe(0f, 411f, 24f))
        assertFalse(maySwipe(23f, 411f, 24f))
        assertTrue(maySwipe(24f, 411f, 24f))
        assertTrue(maySwipe(387f, 411f, 24f))
        assertFalse(maySwipe(388f, 411f, 24f))
    }

    @Test fun `only a clearly sideways move swipes`() {
        assertEquals(SwipeStart.WAIT, swipeStart(6f, 7f, 8f))
        assertEquals(SwipeStart.SWIPE, swipeStart(12f, 3f, 8f))
        assertEquals(SwipeStart.SWIPE, swipeStart(-12f, 3f, 8f))
        assertEquals(SwipeStart.LEAVE, swipeStart(3f, 12f, 8f))
        assertEquals("in doubt the list scrolls", SwipeStart.LEAVE, swipeStart(12f, 9f, 8f))
    }

    @Test fun `the row goes with the finger, then holds back`() {
        assertEquals(0f, swipeOffset(0f, catch, most), 0f)
        assertEquals(36f, swipeOffset(40f, catch, most), 0.01f)
        assertEquals(-36f, swipeOffset(-40f, catch, most), 0.01f)
        val far = swipeOffset(200f, catch, most)
        assertTrue(far > catch && far < 200f * 0.9f)
        var last = 0f
        for (drag in 1..600) {
            val now = swipeOffset(drag.toFloat(), catch, most)
            assertTrue("always a little further", now >= last)
            assertTrue("never past the end", now <= most)
            last = now
        }
    }

    @Test fun `it catches once and lets go a little later`() {
        val row = RowSwipe()
        assertFalse(row.moveTo(60f, catch))
        assertTrue(row.moveTo(73f, catch))
        assertFalse("only once", row.moveTo(80f, catch))
        assertFalse(row.moveTo(64f, catch))
        assertTrue("still caught just below", row.caught)
        row.moveTo(60f, catch)
        assertFalse(row.caught)
        assertTrue("and again", row.moveTo(75f, catch))
    }

    @Test fun `the side decides what happens`() {
        val row = RowSwipe()
        assertNull(row.side)
        row.moveTo(10f, catch)
        assertEquals(SwipeSide.PLAY_NEXT, row.side)
        row.moveTo(-90f, catch)
        assertEquals(SwipeSide.QUEUE, row.side)
        assertTrue(row.caught)
    }

    @Test fun `the time makes room on narrow screens and with large text`() {
        assertTrue(fitsTime(411, 1f))
        assertTrue(fitsTime(360, 1f))
        assertFalse(fitsTime(360, 1.3f))
        assertFalse(fitsTime(411, 1.3f))
        assertFalse(fitsTime(320, 1f))
    }
}
