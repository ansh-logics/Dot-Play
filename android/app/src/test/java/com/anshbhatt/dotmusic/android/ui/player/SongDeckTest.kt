package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.runtime.BroadcastFrameClock
import com.anshbhatt.dotmusic.android.data.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SongDeckTest {
    private val songs = ('a'..'j').map { Song("$it", "", "$it", "", 200, null) }

    /** A deck in a queue of its own, with a clock that is moved on by hand. */
    private inner class Stage(var at: Int = 1, var queue: List<Song> = songs, knowsBefore: Boolean = true) {
        private val clock = BroadcastFrameClock()
        private var now = 0L
        val skips = mutableListOf<Int>()
        val deck = SongDeck(queue[at], queue.drop(at + 1), before(knowsBefore), CoroutineScope(Dispatchers.Unconfined + clock), null)
            .also { it.onSkip = { way -> skips += way } }

        private fun before(known: Boolean = true) = if (known) queue.getOrNull(at - 1) else null

        fun wait(ms: Int = 2500) = repeat(ms / 8) {
            now += 8_000_000L
            clock.sendFrame(now)
        }

        /** The song at [index] of the queue starts to play. */
        fun play(index: Int) {
            at = index
            deck.play(queue[at], queue.drop(at + 1), before())
        }

        fun flick(cards: Float, speed: Float = 0f) {
            deck.grab()
            repeat(10) { deck.drag(cards / 10f) }
            deck.letGo(speed)
        }

        /** The ids of the cards on screen by their place, rounded to a tenth. */
        fun shown(): Map<String, Float> = deck.cards
            .associate { it.song.videoId to deck.placeOf(it) }
            .filterValues { it > -1f && it < 4f }

        val front get() = deck.cards.minBy { kotlin.math.abs(deck.placeOf(it)) }.song.videoId
    }

    // --- what letting go does

    @Test fun aLongDragSkipsAndAShortOneDoesNot() {
        assertEquals(0, flickWay(0.2f, 0f))
        assertEquals(1, flickWay(0.3f, 0f))
        assertEquals(-1, flickWay(-0.3f, 0f))
    }

    @Test fun aQuickFlickSkipsHoweverShort() {
        assertEquals(1, flickWay(0.05f, 3f))
        assertEquals(-1, flickWay(-0.05f, -3f))
    }

    @Test fun flickingBackTakesItBack() {
        assertEquals(0, flickWay(0.4f, -3f))
        assertEquals(0, flickWay(-0.4f, 3f))
    }

    // --- the cards

    @Test fun atRestEveryCardIsInItsPlace() {
        assertEquals(mapOf("b" to 0f, "c" to 1f, "d" to 2f, "e" to 3f), Stage().shown())
    }

    @Test fun theCardsFollowTheFinger() {
        val s = Stage()
        s.deck.grab()
        s.deck.drag(0.4f)
        assertEquals(-0.4f, s.shown().getValue("b"), 0.0001f)
        assertEquals(0.6f, s.shown().getValue("c"), 0.0001f)
        assertEquals(2.6f, s.shown().getValue("e"), 0.0001f)
    }

    @Test fun aShortDragSpringsBack() {
        val s = Stage()
        s.flick(0.2f)
        s.wait()
        assertEquals(emptyList<Int>(), s.skips)
        assertEquals(0f, s.deck.turn, 0f)
        assertEquals("b", s.front)
    }

    @Test fun afterAFlickTheNextCardIsInFrontAndWaitsForItsSong() {
        val s = Stage()
        s.flick(0.4f)
        assertEquals(listOf(1), s.skips)
        s.wait()
        assertEquals("c", s.front)
        assertEquals(mapOf("c" to 0f, "d" to 1f, "e" to 2f, "f" to 3f), s.shown())
        assertEquals(1, s.deck.waiting)
    }

    @Test fun nothingMovesOnScreenAtTheMomentTheSongChanges() {
        val s = Stage()
        s.flick(0.4f)
        s.wait(80)
        val before = s.shown()
        s.play(2)
        val after = s.shown()
        for ((id, place) in before) assertEquals(id, place, after.getValue(id), 0.0001f)
        s.wait()
        assertEquals(0, s.deck.waiting)
        assertEquals(0f, s.deck.turn, 0f)
        assertEquals(mapOf("c" to 0f, "d" to 1f, "e" to 2f, "f" to 3f), s.shown())
    }

    @Test fun aCardKeepsItsCoverAsItMovesUp() {
        val s = Stage()
        val c = s.deck.cards.first { it.song.videoId == "c" }
        s.flick(0.4f)
        s.play(2)
        s.wait()
        assertSame(c, s.deck.cards[s.deck.front])
    }

    @Test fun ifTheSongNeverComesTheCardComesBack() {
        val s = Stage()
        s.flick(0.4f)
        s.wait()
        s.deck.giveUp()
        s.wait()
        assertEquals(0f, s.deck.turn, 0f)
        assertEquals("b", s.front)
        // And it can be tried again.
        s.flick(0.4f)
        assertEquals(listOf(1, 1), s.skips)
    }

    @Test fun aButtonOrTheEndOfASongMovesTheCardsTheSameWay() {
        val s = Stage()
        s.play(2)
        assertEquals(0f, s.shown().getValue("b"), 0.0001f)
        assertEquals(1f, s.shown().getValue("c"), 0.0001f)
        s.wait(120)
        assertTrue(s.shown().getValue("b") in -0.95f..-0.05f)
        s.wait()
        assertEquals(mapOf("c" to 0f, "d" to 1f, "e" to 2f, "f" to 3f), s.shown())
        assertEquals(emptyList<Int>(), s.skips)
    }

    @Test fun twoQuickFlicksEndTwoSongsOn() {
        val s = Stage()
        s.flick(0.3f, speed = 4f)
        s.wait(120)
        s.flick(0.3f, speed = 4f)
        assertEquals(2, s.deck.waiting)
        s.play(2)
        assertEquals(1, s.deck.waiting)
        s.wait()
        assertEquals("d", s.front)
        s.play(3)
        s.wait()
        assertEquals(0, s.deck.waiting)
        assertEquals(mapOf("d" to 0f, "e" to 1f, "f" to 2f, "g" to 3f), s.shown())
    }

    @Test fun toTheRightTheSongBeforeComesBack() {
        val s = Stage(at = 2)
        s.flick(-0.4f)
        assertEquals(listOf(-1), s.skips)
        s.wait()
        assertEquals("b", s.front)
        s.play(1)
        s.wait()
        assertEquals(mapOf("b" to 0f, "c" to 1f, "d" to 2f, "e" to 3f), s.shown())
    }

    @Test fun withoutASongBeforeItOnlyStartsAgain() {
        val s = Stage(at = 0)
        s.flick(-0.5f)
        // The song is started again, the card stays.
        assertEquals(listOf(-1), s.skips)
        assertEquals(0, s.deck.waiting)
        s.wait()
        assertEquals("a", s.front)
        assertEquals(0f, s.deck.turn, 0f)
    }

    @Test fun atTheLastSongTheCardOnlyGivesWay() {
        val s = Stage(at = songs.lastIndex)
        s.deck.grab()
        s.deck.drag(3f)
        assertTrue(s.deck.turn in 0.05f..0.16f)
        s.deck.letGo(5f)
        s.wait()
        assertEquals(emptyList<Int>(), s.skips)
        assertEquals(0f, s.deck.turn, 0f)
    }

    @Test fun aSongPickedFurtherDownComesToTheFront() {
        val s = Stage()
        s.play(4)
        s.wait()
        assertEquals(mapOf("e" to 0f, "f" to 1f, "g" to 2f, "h" to 3f), s.shown())
    }

    @Test fun aSongFromElsewhereComesToTheFront() {
        val s = Stage()
        s.queue = songs.reversed()
        s.play(3)
        s.wait()
        assertEquals(mapOf("g" to 0f, "f" to 1f, "e" to 2f, "d" to 3f), s.shown())
    }

    @Test fun aNewOrderBehindLeavesTheFrontCardAlone() {
        val s = Stage()
        val front = s.deck.cards[s.deck.front]
        s.queue = listOf(songs[0], songs[1], songs[7], songs[3], songs[2])
        s.play(1)
        assertSame(front, s.deck.cards[s.deck.front])
        assertEquals(mapOf("b" to 0f, "h" to 1f, "d" to 2f, "c" to 3f), s.shown())
        assertEquals(0f, s.deck.turn, 0f)
    }

    @Test fun theSameSongTwiceInTheQueueIsStillASkip() {
        val s = Stage(at = 1, queue = listOf(songs[0], songs[1], songs[1], songs[2], songs[3]))
        s.flick(0.4f)
        s.wait()
        s.play(2)
        assertEquals(0, s.deck.waiting)
        s.wait()
        assertEquals(0f, s.deck.turn, 0f)
        assertEquals(listOf("b", "c", "d"), s.deck.cards.drop(s.deck.front).map { it.song.videoId })
    }

    @Test fun aFingerThatHoldsTheCardsIsNotDisturbedByANewSong() {
        val s = Stage()
        s.deck.grab()
        s.deck.drag(0.3f)
        s.play(2)
        val held = s.shown().getValue("b")
        s.wait(200)
        assertEquals(held, s.shown().getValue("b"), 0f)
        // What the finger did was for the song before: letting go doesn't skip the new one, too.
        s.deck.letGo(0f)
        s.wait()
        assertEquals("c", s.front)
        assertEquals(emptyList<Int>(), s.skips)
        // The next flick counts again.
        s.flick(0.4f)
        assertEquals(listOf(1), s.skips)
    }

    @Test fun aSecondFlickCountsEvenWhenTheFirstSongStartsMeanwhile() {
        val s = Stage()
        s.flick(0.4f)
        s.deck.grab()
        s.deck.drag(0.2f)
        s.play(2)
        s.deck.drag(0.2f)
        s.deck.letGo(0f)
        assertEquals(listOf(1, 1), s.skips)
        s.wait()
        assertEquals("d", s.front)
    }

    @Test fun onlyTheLastSongPlayedIsKept() {
        val s = Stage(at = 0)
        for (i in 1..5) {
            s.play(i)
            s.wait()
        }
        assertEquals(1, s.deck.front)
        assertEquals("e", s.deck.cards[0].song.videoId)
    }
}
