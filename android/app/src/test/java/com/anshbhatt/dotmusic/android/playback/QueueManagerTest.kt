package com.anshbhatt.dotmusic.android.playback

import com.anshbhatt.dotmusic.android.data.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QueueManagerTest {

    private fun song(id: String) =
        Song(id, "https://music.youtube.com/watch?v=$id", "Title $id", "Artist $id", 200L, null)

    private fun upcomingIds(session: QueueSession): List<String> =
        session.upcoming.map { it.song.videoId }

    private fun songIds(songs: List<Song>): List<String> =
        songs.map { it.videoId }

    @Test
    fun pushHistoryKeepsOnlyLast50Songs() {
        var history = emptyList<Song>()
        for (i in 0 until QueueManager.MAX_HISTORY + 5) {
            history = QueueManager.pushHistory(history, song("s$i"))
        }
        assertEquals(QueueManager.MAX_HISTORY, history.size)
        assertEquals("s5", history.first().videoId)
        assertEquals("s${QueueManager.MAX_HISTORY + 4}", history.last().videoId)
    }

    @Test
    fun pushHistoryIgnoresInvalidSongs() {
        assertEquals(emptyList<Song>(), QueueManager.pushHistory(emptyList(), song("")))
        assertEquals(emptyList<Song>(), QueueManager.pushHistory(emptyList(), song("   ")))
        assertEquals(emptyList<Song>(), QueueManager.pushHistory(emptyList(), null))
    }

    @Test
    fun aTappedSongPlaysAndTheQueueStays() {
        val waiting = listOf(QueuedSong(song("a")), QueuedSong(song("b"), userQueued = true), QueuedSong(song("c"), suggested = true))
        val next = QueueManager.playAlone(QueueSession(current = song("x"), upcoming = waiting), song("new"))
        assertEquals("new", next.current?.videoId)
        assertEquals(waiting, next.upcoming)
        assertEquals(listOf("x"), songIds(next.history))
    }

    @Test
    fun aSongTappedInTheQueueLeavesTheOthersInTheirOrder() {
        val base = QueueSession(current = song("x"), upcoming = listOf("a", "b", "c", "d").map { QueuedSong(song(it)) })
        val next = QueueManager.playAlone(base, song("c"))
        assertEquals("c", next.current?.videoId)
        assertEquals(listOf("a", "b", "d"), upcomingIds(next))
    }

    @Test
    fun aTapOnTheSongThatPlaysChangesNothing() {
        val base = QueueSession(history = listOf(song("h")), current = song("x"), upcoming = listOf(QueuedSong(song("a"))))
        assertEquals(base, QueueManager.playAlone(base, song("x")))
    }

    @Test
    fun onlyAnEmptyQueueOrSuggestionsGiveWayToATap() {
        val empty = QueueSession(current = song("x"))
        val suggested = empty.copy(upcoming = listOf(QueuedSong(song("a"), suggested = true)))
        val chosen = suggested.copy(upcoming = suggested.upcoming + QueuedSong(song("b")))
        assertFalse(QueueManager.tapKeepsQueue(empty, wholeList = false))
        assertFalse(QueueManager.tapKeepsQueue(empty, wholeList = true))
        assertTrue(QueueManager.tapKeepsQueue(suggested, wholeList = false))
        assertFalse(QueueManager.tapKeepsQueue(suggested, wholeList = true))
        assertTrue(QueueManager.tapKeepsQueue(chosen, wholeList = false))
        assertTrue(QueueManager.tapKeepsQueue(chosen, wholeList = true))
    }

    @Test
    fun autoplaySongsAreMarkedAsSuggestions() {
        val list = listOf("a", "b", "c").map(::song)
        assertTrue(QueueManager.playTrack(QueueSession(), list[0], context = list, isAutoplay = true).upcoming.all { it.suggested })
        assertTrue(QueueManager.playTrack(QueueSession(), list[0], context = list).upcoming.none { it.suggested })
    }

    @Test
    fun aStepBackKeepsSuggestionsSuggestions() {
        val base = QueueSession(history = listOf(song("h")), current = song("x"), upcoming = listOf(QueuedSong(song("a"), suggested = true)))
        val back = QueueManager.rewind(base, song("h"))
        assertEquals(listOf("x", "a"), upcomingIds(back))
        assertTrue(back.upcoming.all { it.suggested })
    }

    @Test
    fun addToUpcomingAppendsOnceAndMarksUserQueued() {
        val base = QueueSession(upcoming = listOf(QueuedSong(song("a"))))
        val first = QueueManager.addToUpcoming(base, song("b"))
        assertTrue(first.accepted)
        assertFalse(first.playedNow)
        assertEquals(listOf("a", "b"), upcomingIds(first.session))
        assertTrue(first.session.upcoming[1].userQueued)
    }

    @Test
    fun addRejectsDuplicateInUpcoming() {
        val base = QueueSession(upcoming = listOf(QueuedSong(song("a")), QueuedSong(song("b"), userQueued = true)))
        val result = QueueManager.addToUpcoming(base, song("b"))
        assertFalse(result.accepted)
        assertEquals(base, result.session)
    }

    @Test
    fun playNextGoesFirstWhenPlaying() {
        val base = QueueSession(
            current = song("x"),
            upcoming = listOf(QueuedSong(song("a"))),
        )
        val result = QueueManager.playNext(base, song("b"))
        assertTrue(result.accepted)
        assertFalse(result.playedNow)
        assertEquals(listOf("b", "a"), upcomingIds(result.session))
        assertTrue(result.session.upcoming[0].userQueued)

        val duplicate = QueueManager.playNext(result.session, song("b"))
        assertFalse(duplicate.accepted)
        assertEquals(result.session, duplicate.session)
    }

    @Test
    fun playNextPlaysAtOnceWhenNothingIsPlaying() {
        val idle = QueueSession(isAutoplay = true)
        val result = QueueManager.playNext(idle, song("b"))
        assertTrue(result.accepted)
        assertTrue(result.playedNow)
        assertEquals("b", result.session.current?.videoId)
        assertFalse(result.session.isAutoplay)
    }

    @Test
    fun appendAllAppendsPlaylistWithoutDuplicates() {
        val base = QueueSession(upcoming = listOf(QueuedSong(song("a"))))
        val next = QueueManager.appendAll(base, listOf(song("a"), song("b"), song("b"), song("c")))
        assertEquals(listOf("a", "b", "c"), upcomingIds(next))
        assertTrue(next.upcoming[1].userQueued)
        assertTrue(next.upcoming[2].userQueued)
    }

    @Test
    fun reorderAndRemoveIgnoreBadIndexes() {
        val base = QueueSession(
            upcoming = listOf(QueuedSong(song("a")), QueuedSong(song("b")), QueuedSong(song("c"))),
        )
        assertEquals(listOf("c", "a", "b"), upcomingIds(QueueManager.reorder(base, 2, 0)))
        assertEquals(base, QueueManager.reorder(base, 5, 0))
        assertEquals(base, QueueManager.reorder(base, -1, 0))

        assertEquals(listOf("a", "c"), upcomingIds(QueueManager.remove(base, 1)))
        assertEquals(base, QueueManager.remove(base, -1))
        assertEquals(base, QueueManager.remove(base, 5))
    }

    @Test
    fun playTrackMovesCurrentToHistoryAndTakesContextAfterChosen() {
        val playlist = listOf(song("a"), song("b"), song("c"), song("d"))
        val next = QueueManager.playTrack(
            QueueSession(current = song("x")),
            song("b"),
            context = playlist,
        )
        assertEquals("b", next.current?.videoId)
        assertEquals(listOf("c", "d"), upcomingIds(next))
        assertEquals(listOf("x"), songIds(next.history))
    }

    @Test
    fun playTrackKeepUserQueuedOnlyDropsAutoplaySuggestions() {
        val before = QueueSession(
            current = song("x"),
            upcoming = listOf(
                QueuedSong(song("auto1"), userQueued = false),
                QueuedSong(song("mine"), userQueued = true),
                QueuedSong(song("auto2"), userQueued = false),
            ),
        )
        val next = QueueManager.playTrack(before, song("new"), keepUserQueuedOnly = true)
        assertEquals("new", next.current?.videoId)
        assertEquals(listOf("mine"), upcomingIds(next))
        assertEquals(listOf("x"), songIds(next.history))
    }

    @Test
    fun goingBackPutsTheSongThatWasOnNext() {
        val next = QueueManager.rewind(
            QueueSession(
                history = listOf(song("a"), song("b"), song("c")),
                current = song("d"),
                upcoming = listOf(QueuedSong(song("e")), QueuedSong(song("f"), userQueued = true)),
            ),
            song("c"),
        )
        assertEquals("c", next.current?.videoId)
        assertEquals(listOf("a", "b"), songIds(next.history))
        assertEquals(listOf("d", "e", "f"), upcomingIds(next))
        assertEquals(listOf(false, false, true), next.upcoming.map { it.userQueued })
    }

    @Test
    fun goingBackSeveralSongsKeepsTheirOrder() {
        val next = QueueManager.rewind(
            QueueSession(history = listOf(song("a"), song("b"), song("c")), current = song("d"), upcoming = listOf(QueuedSong(song("e")))),
            song("a"),
        )
        assertEquals("a", next.current?.videoId)
        assertEquals(emptyList<String>(), songIds(next.history))
        assertEquals(listOf("b", "c", "d", "e"), upcomingIds(next))
    }

    @Test
    fun goingBackQueuesNoSongTwice() {
        val next = QueueManager.rewind(
            QueueSession(
                history = listOf(song("a"), song("b"), song("c")),
                current = song("c"),
                upcoming = listOf(QueuedSong(song("c")), QueuedSong(song("b")), QueuedSong(song("e"))),
            ),
            song("b"),
        )
        assertEquals(listOf("c", "e"), upcomingIds(next))
    }

    @Test
    fun goingBackToASongThatIsNotInHistoryChangesNothing() {
        val start = QueueSession(history = listOf(song("a")), current = song("b"), upcoming = listOf(QueuedSong(song("c"))))
        assertEquals(start, QueueManager.rewind(start, song("z")))
        assertEquals(start, QueueManager.rewind(start, song("")))
    }

    @Test
    fun advancePlaysNextSong() {
        val result = QueueManager.advance(
            QueueSession(
                current = song("a"),
                upcoming = listOf(QueuedSong(song("b")), QueuedSong(song("c"))),
            ),
            RepeatMode.OFF,
        )
        assertEquals("b", result.session.current?.videoId)
        assertEquals(listOf("c"), upcomingIds(result.session))
        assertEquals(listOf("a"), songIds(result.session.history))
        assertFalse(result.needsAutoplay)
    }

    @Test
    fun advanceAsksForAutoplayWhenQueueIsEmpty() {
        val result = QueueManager.advance(QueueSession(current = song("a")), RepeatMode.OFF)
        assertNull(result.session.current)
        assertTrue(result.needsAutoplay)
        assertEquals(listOf("a"), songIds(result.session.history))
    }

    @Test
    fun advanceRepeatAllSendsFinishedSongToEnd() {
        val result = QueueManager.advance(
            QueueSession(current = song("a"), upcoming = listOf(QueuedSong(song("b")))),
            RepeatMode.ALL,
        )
        assertEquals("b", result.session.current?.videoId)
        assertEquals(listOf("a"), upcomingIds(result.session))
        assertEquals(listOf("a"), songIds(result.session.history))
        assertFalse(result.needsAutoplay)
    }

    @Test
    fun sanitizeDropsBrokenEntriesAndDuplicates() {
        val dirty = QueueSession(
            history = listOf(song("h"), song("")),
            current = song("   "),
            upcoming = listOf(
                QueuedSong(song("a")),
                QueuedSong(song("a")),
                QueuedSong(song("")),
                QueuedSong(song("b")),
            ),
        )
        val restored = QueueManager.sanitize(dirty)
        assertEquals(listOf("h"), songIds(restored.history))
        assertNull(restored.current)
        assertEquals(listOf("a", "b"), upcomingIds(restored))
    }

    @Test
    fun restorePutsRemovedSongBackInPlace() {
        val queue = listOf("a", "b", "c", "d").map { QueuedSong(song(it)) }
        val after = QueueManager.remove(QueueSession(upcoming = queue), 1)
        val back = QueueManager.restore(after, listOf(1 to queue[1]))
        assertEquals(listOf("a", "b", "c", "d"), upcomingIds(back))
    }

    @Test
    fun restoreBringsClearedQueueBackInOrder() {
        val queue = listOf("a", "b", "c", "d").map { QueuedSong(song(it)) }
        val cleared = QueueManager.clear(QueueSession(upcoming = queue))
        val back = QueueManager.restore(cleared, queue.mapIndexed { index, item -> index to item })
        assertEquals(listOf("a", "b", "c", "d"), upcomingIds(back))
    }

    @Test
    fun restoreSkipsPlayingOrAlreadyBack() {
        val queue = listOf("a", "b", "c", "d").map { QueuedSong(song(it)) }
        val playingA = QueueSession(current = queue[0].song, upcoming = emptyList())
        val back = QueueManager.restore(playingA, queue.mapIndexed { index, item -> index to item })
        assertEquals(listOf("b", "c", "d"), upcomingIds(back))

        val hasC = QueueSession(upcoming = listOf(queue[2]))
        assertEquals(hasC, QueueManager.restore(hasC, listOf(0 to queue[2])))
    }

    @Test
    fun shuffleKeepsSongsBeforeFromAndKeepsEverySong() {
        val upcoming = listOf("u1", "u2", "a", "b", "c", "d", "e", "f").map { QueuedSong(song(it)) }
        val random = Random(42)
        for (run in 0 until 20) {
            val next = QueueManager.shuffle(QueueSession(upcoming = upcoming), 2, random)
            assertEquals(listOf("u1", "u2"), upcomingIds(next).take(2))
            assertEquals(
                upcoming.map { it.song.videoId }.sorted(),
                upcomingIds(next).sorted(),
            )
        }
    }

    @Test
    fun unshuffleRestoresSavedOrderAndAppendsNewOnes() {
        val savedOrder = listOf("a", "b", "c")
        val initial = QueueSession(upcoming = savedOrder.map { QueuedSong(song(it)) })
        val shuffled = QueueManager.shuffle(initial, 0, Random(42))
        val withAdded = QueueManager.addToUpcoming(shuffled, song("d")).session

        val unshuffled = QueueManager.unshuffle(withAdded, savedOrder)
        assertEquals(listOf("a", "b", "c", "d"), upcomingIds(unshuffled))

        val indexToRemove = upcomingIds(withAdded).indexOf("b")
        val withRemoved = QueueManager.remove(withAdded, indexToRemove)
        val unshuffledAfterRemoval = QueueManager.unshuffle(withRemoved, savedOrder)
        assertEquals(listOf("a", "c", "d"), upcomingIds(unshuffledAfterRemoval))
    }
}
