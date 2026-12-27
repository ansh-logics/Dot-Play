package com.anshbhatt.dotmusic.android.data.scrobble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.round

class ScrobbleTest {

    private fun play(tracker: ListenTracker, from: Double, to: Double, playing: Boolean = true) {
        var t = from
        while (t <= to + 1e-9) {
            tracker.update(round(t * 10.0) / 10.0, playing)
            t += 0.1
        }
    }

    @Test
    fun thresholdFollowsHalfDurationCappedAtFourMinutes() {
        assertEquals(100.0, requireNotNull(Scrobble.threshold(200.0)), 1e-9)
        assertEquals(240.0, requireNotNull(Scrobble.threshold(600.0)), 1e-9)
        assertNull(Scrobble.threshold(30.0))
        assertNull(Scrobble.threshold(12.0))
        assertEquals(240.0, requireNotNull(Scrobble.threshold(0.0)), 1e-9)
    }

    @Test
    fun listenTrackerCountsMusicHeard() {
        val tracker = ListenTracker()
        play(tracker, 0.0, 30.0)
        assertEquals(30.0, tracker.heard, 0.2)
    }

    @Test
    fun listenTrackerIgnoresForwardSeek() {
        val tracker = ListenTracker()
        play(tracker, 0.0, 10.0)
        play(tracker, 100.0, 110.0)
        assertEquals(20.0, tracker.heard, 0.2)
    }

    @Test
    fun listenTrackerIgnoresPausedReadings() {
        val tracker = ListenTracker()
        play(tracker, 0.0, 10.0)
        play(tracker, 10.0, 20.0, playing = false)
        assertEquals(10.0, tracker.heard, 0.2)
    }

    @Test
    fun listenTrackerDetectsRestart() {
        val tracker = ListenTracker()
        play(tracker, 0.0, 60.0)
        assertTrue(tracker.update(0.2, true))
        assertEquals(0.0, tracker.heard, 1e-9)
    }

    @Test
    fun buildListenCleansTitleAndArtistAndRoundsTimes() {
        val listen = Scrobble.buildListen(
            title = "Song (Official Video)",
            artist = "Artist - Topic",
            durationSec = 199.6,
            startedAt = 1_700_000_000.4,
            videoId = "abc",
        )
        assertEquals(
            Listen(
                artist = "Artist",
                track = "Song",
                album = null,
                durationSec = 200L,
                startedAt = 1_700_000_000L,
                videoId = "abc",
            ),
            listen,
        )
    }

    @Test
    fun cleanTitleAndArtistHandleExtraCases() {
        assertEquals("Kesariya", Scrobble.cleanTitle("Kesariya (From \"Brahmastra\")"))
        assertEquals("Song", Scrobble.cleanTitle("Song - Official Music Video"))
        assertEquals("(Official Video)", Scrobble.cleanTitle("  (Official Video)  "))
        assertEquals("Arijit Singh", Scrobble.cleanArtist("Arijit Singh • Album"))
        assertEquals("A & B", Scrobble.cleanArtist("A & B"))
    }

    @Test
    fun enqueueKeepsNewest1000AndSkipsInvalidOrDisabled() {
        val valid = Listen("A", "T0", startedAt = 1L)
        assertTrue(Scrobble.enqueue(emptyList(), Pending(valid, lastfm = false)).isEmpty())
        assertTrue(Scrobble.enqueue(emptyList(), Pending(Listen("", "T0", startedAt = 1L), lastfm = true)).isEmpty())
        assertTrue(Scrobble.enqueue(emptyList(), Pending(Listen("A", "T0", startedAt = 0L), lastfm = true)).isEmpty())

        var queue = emptyList<Pending>()
        for (n in 0 until Scrobble.QUEUE_MAX + 5) {
            queue = Scrobble.enqueue(
                queue,
                Pending(Listen("A", "T$n", startedAt = n.toLong() + 1L), lastfm = true),
            )
        }
        assertEquals(Scrobble.QUEUE_MAX, queue.size)
        assertEquals("T5", queue.first().listen.track)
        assertEquals(6L, queue.first().listen.startedAt)
    }

    @Test
    fun batchCapsAt50LastfmItems() {
        val queue = (1..60).map { n ->
            Pending(Listen("A", "T$n", startedAt = n.toLong()), lastfm = n != 2)
        }
        val batch = Scrobble.batch(queue)
        assertEquals(Scrobble.BATCH, batch.size)
        assertFalse(batch.any { it.track == "T2" })
        assertEquals("T1", batch.first().track)
        assertEquals("T51", batch.last().track)
    }

    @Test
    fun markSentRemovesByContentAfterQueueShift() {
        val p1 = Pending(Listen("A", "T1", startedAt = 1L), lastfm = true)
        val p2 = Pending(Listen("A", "T2", startedAt = 2L), lastfm = true)
        val p3 = Pending(Listen("A", "T3", startedAt = 3L), lastfm = true)
        val queue = listOf(p1, p2, p3)
        val sent = listOf(p1.listen, p3.listen)

        // Front item removed while the batch was in flight.
        val shifted = queue.drop(1)
        val remaining = Scrobble.markSent(shifted, sent)
        assertEquals(listOf(p2), remaining)
    }

    @Test
    fun listenIsValidRequiresArtistTitleAndPositiveTime() {
        assertTrue(Listen("A", "T", startedAt = 1L).isValid())
        assertFalse(Listen("  ", "T", startedAt = 1L).isValid())
        assertFalse(Listen("A", "  ", startedAt = 1L).isValid())
        assertFalse(Listen("A", "T", startedAt = 0L).isValid())
        assertFalse(Listen("A", "T", startedAt = -5L).isValid())
    }

    @Test
    fun queueRoundTrip() {
        val queue = listOf(
            Pending(Listen("Artist", "Song", "Album", 200L, 1_700_000_000L, "vid1"), lastfm = true),
            Pending(Listen("Artist 2", "Song 2", startedAt = 2L), lastfm = false),
        )
        val encoded = Scrobble.encodeQueue(queue)
        assertEquals(queue, Scrobble.decodeQueue(encoded))
        assertTrue(Scrobble.decodeQueue("junk").isEmpty())
    }
}
