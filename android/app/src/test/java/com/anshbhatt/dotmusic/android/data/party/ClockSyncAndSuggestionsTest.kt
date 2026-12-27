package com.anshbhatt.dotmusic.android.data.party

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockSyncAndSuggestionsTest {

    // --- ClockSync ---

    @Test
    fun offsetComputesMidpointAdjustedClockOffset() {
        val sample = ClockSample(sent = 100.0, received = 200.0, server = 5150L)
        assertEquals(5000.0, ClockSync.offset(sample), 1e-6)
    }

    @Test
    fun bestOffsetReturnsNullForEmptySamples() {
        assertNull(ClockSync.bestOffset(emptyList()))
    }

    @Test
    fun bestOffsetPicksOffsetOfLowestRttSample() {
        val samples = listOf(
            ClockSample(sent = 0.0, received = 80.0, server = 50L),  // rtt = 80, offset = 10
            ClockSample(sent = 0.0, received = 20.0, server = 40L),  // rtt = 20, offset = 30
            ClockSample(sent = 0.0, received = 50.0, server = 45L),  // rtt = 50, offset = 20
        )
        assertEquals(30.0, ClockSync.bestOffset(samples)!!, 1e-6)
    }

    @Test
    fun bestOffsetKeepsFirstSampleOnATie() {
        val samples = listOf(
            ClockSample(sent = 0.0, received = 20.0, server = 11L),  // rtt = 20, offset = 1
            ClockSample(sent = 0.0, received = 20.0, server = 12L),  // rtt = 20, offset = 2
        )
        assertEquals(1.0, ClockSync.bestOffset(samples)!!, 1e-6)
    }

    // --- Suggestions ---

    private fun entry(n: Int) = QueueEntry(
        entryId = "e$n",
        track = Track(
            videoId = "v$n",
            title = "T$n",
            artist = "A",
            thumb = "",
            duration = 0.0,
        ),
        addedBy = null,
    )

    private fun state(
        queue: List<QueueEntry>,
        current: Int,
        playing: Boolean = true,
        withAnchor: Boolean = current >= 0 && current < queue.size,
    ): PublicState {
        val anchor = if (withAnchor) {
            Anchor(entryId = queue[current].entryId, playing = playing, position = 0.0, at = 0L)
        } else {
            null
        }
        return PublicState(
            members = emptyMap(),
            queue = queue,
            current = current,
            anchor = anchor,
            seq = 1L,
            locked = false,
        )
    }

    @Test
    fun suggestionsDueOnceOneSongOrNoneLeftAfterCurrent() {
        val q = listOf(entry(1), entry(2), entry(3))
        assertFalse(Suggestions.due(state(q, current = 0), alreadySuggestedFor = null))
        assertTrue(Suggestions.due(state(q, current = 1), alreadySuggestedFor = null))
        assertTrue(Suggestions.due(state(q, current = 2), alreadySuggestedFor = null))
    }

    @Test
    fun suggestionsNotDueBeforeFirstSongOrWhenQueueIsFull() {
        assertFalse(Suggestions.due(state(listOf(entry(1)), current = -1), alreadySuggestedFor = null))

        val full = List(200) { entry(it) }
        assertFalse(Suggestions.due(state(full, current = 199), alreadySuggestedFor = null))
    }

    @Test
    fun suggestionsNotDueWhenAlreadySuggestedForCurrentEntryOrNotPlaying() {
        val q = listOf(entry(1), entry(2))
        assertFalse(Suggestions.due(state(q, current = 1), alreadySuggestedFor = "e2"))
        assertTrue(Suggestions.due(state(q, current = 1), alreadySuggestedFor = "e1"))
        assertFalse(Suggestions.due(state(q, current = 1, playing = false), alreadySuggestedFor = null))
        assertFalse(Suggestions.due(state(q, current = 1, withAnchor = false), alreadySuggestedFor = null))
    }
}
