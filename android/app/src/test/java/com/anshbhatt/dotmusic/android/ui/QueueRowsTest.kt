package com.anshbhatt.dotmusic.android.ui

import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.playback.QueueManager
import com.anshbhatt.dotmusic.android.playback.QueueSession
import com.anshbhatt.dotmusic.android.playback.QueuedSong
import org.junit.Assert.assertEquals
import org.junit.Test

class QueueRowsTest {
    private fun song(id: String, sec: Long = 180) = Song(id, "u", id, "a", sec, null)

    @Test
    fun summaryCountsSongsAndMinutes() {
        assertEquals("1 song, 3 min", queueSummary(listOf(song("a"))))
        assertEquals("2 songs, 6 min", queueSummary(listOf(song("a"), song("b"))))
        assertEquals("1 song, 1 min", queueSummary(listOf(song("a", 12))))
        assertEquals("20 songs, 1 h", queueSummary(List(20) { song("s$it") }))
        assertEquals("23 songs, 1 h 9 min", queueSummary(List(23) { song("s$it") }))
    }

    @Test
    fun summaryLeavesTheTimeOutWhenALengthIsMissing() {
        assertEquals("2 songs", queueSummary(listOf(song("a"), song("b", 0))))
    }

    @Test
    fun everyRowHasItsOwnKey() {
        val rows = queueRows(listOf(song("a"), song("b"), song("a"), song("a")))
        assertEquals(listOf("a", "b", "a#2", "a#3"), rows.map { it.key })
    }

    @Test
    fun aClearedQueueCanBePutBackWholeAndInOrder() {
        val before = QueueSession(current = song("x"), upcoming = listOf("a", "b", "c").map { QueuedSong(song(it), it == "b") })
        val back = QueueManager.restore(QueueManager.clear(before), before.upcoming.mapIndexed { i, q -> i to q })
        assertEquals(before, back)
    }
}
