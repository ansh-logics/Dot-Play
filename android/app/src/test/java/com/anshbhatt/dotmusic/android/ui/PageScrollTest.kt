package com.anshbhatt.dotmusic.android.ui

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageScrollTest {
    private val frames = BroadcastFrameClock()
    private val header = HeaderSlide(CoroutineScope(Dispatchers.Unconfined + frames), distance = 100f)
    private val scroll = PageScroll().also { it.header = header }
    private var now = 0L

    /** One frame with the finger moving by [y], of which the list took [taken]. */
    private fun drag(y: Float, taken: Float = y) {
        scroll.onPreScroll(Offset(0f, y), NestedScrollSource.UserInput)
        scroll.onPostScroll(Offset(0f, taken), Offset(0f, y - taken), NestedScrollSource.UserInput)
        now += 16_000_000L
        frames.sendFrame(now)
    }

    @Test
    fun theHeaderGoesWithThePageAndComesBackWithIt() {
        repeat(5) { drag(-30f) }
        assertEquals(1f, header.away, 0.001f)
        assertTrue(scroll.scrolled)
        drag(50f)
        assertEquals(0.5f, header.away, 0.001f)
    }

    @Test
    fun aShortPageBringsTheHeaderBackWhileTheFingerPulls() {
        repeat(5) { drag(-30f) }
        // Other, shorter content: nothing can move any more.
        repeat(60) { drag(4f, taken = 0f) }
        assertFalse(scroll.scrolled)
        assertEquals(0f, header.away, 0.02f)
    }

    @Test
    fun sentToTheTopItShowsTheHeader() {
        repeat(5) { drag(-30f) }
        scroll.toTop()
        repeat(60) { now += 16_000_000L; frames.sendFrame(now) }
        assertFalse(scroll.scrolled)
        assertEquals(0f, header.away, 0.02f)
    }
}
