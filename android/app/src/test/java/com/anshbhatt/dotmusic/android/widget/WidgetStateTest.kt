package com.anshbhatt.dotmusic.android.widget

import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.data.lyrics.LyricLine
import com.anshbhatt.dotmusic.android.data.lyrics.Lyrics
import com.anshbhatt.dotmusic.android.data.lyrics.LyricsParse
import com.anshbhatt.dotmusic.android.data.lyrics.SyncType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetStateTest {
    private val song = Song("night", "", "Night Swim", "Low Harbour", 200, null)
    private val playing = WidgetState(song, playing = true, positionMs = 50_000, durationMs = 200_000)

    @Test fun theFirstDotIsLitAtOnceAndTheLastOneBeforeTheEnd() {
        assertEquals(1, litDots(0, 200_000, 40))
        assertEquals(1, litDots(4_999, 200_000, 40))
        assertEquals(2, litDots(5_000, 200_000, 40))
        assertEquals(40, litDots(199_000, 200_000, 40))
        assertEquals(40, litDots(200_000, 200_000, 40))
        assertEquals(40, litDots(260_000, 200_000, 40))
    }

    @Test fun anUnknownLengthLightsOneDot() {
        assertEquals(1, litDots(90_000, 0, 40))
        assertEquals(0, litDots(90_000, 200_000, 0))
        assertNull(untilNextDot(90_000, 0, 40))
    }

    @Test fun waitingForTheNextDotIsExact() {
        for (count in listOf(12, 37, 60, 100)) for (duration in listOf(61_003L, 198_000L, 3_600_001L)) {
            var at = 0L
            var steps = 1
            while (true) {
                val wait = untilNextDot(at, duration, count) ?: break
                assertEquals("just before", steps, litDots(at + wait - 1, duration, count))
                at += wait
                steps++
                assertEquals("then", steps, litDots(at, duration, count))
            }
            assertEquals(count, steps)
        }
    }

    @Test fun nothingToDrawUntilSomethingCanBeSeen() {
        val now = playing.frame(WidgetKind.DOT, 40)
        assertEquals(now, playing.copy(positionMs = 54_900).frame(WidgetKind.DOT, 40))
        assertNotEquals(now, playing.copy(positionMs = 55_000).frame(WidgetKind.DOT, 40))
        assertNotEquals(now, playing.copy(playing = false).frame(WidgetKind.DOT, 40))
        assertNotEquals(now, playing.copy(song = song.copy(title = "Undertow")).frame(WidgetKind.DOT, 40))
    }

    @Test fun onlyTheLyricsWidgetCaresForWords() {
        val sung = playing.copy(singing = Singing("Hold on", null, true))
        assertEquals(playing.frame(WidgetKind.CURVE, 40), sung.frame(WidgetKind.CURVE, 40))
        assertNotEquals(playing.frame(WidgetKind.LYRICS, 40), sung.frame(WidgetKind.LYRICS, 40))
    }

    private fun rows(vararg lines: Triple<Double, Double, String>) =
        LyricsParse.buildRows(Lyrics(lines.map { LyricLine(it.first, it.second, it.third) }, SyncType.LINE))

    private val words = rows(Triple(20.0, 23.0, "One"), Triple(23.0, 26.0, "Two"), Triple(60.0, 63.0, "Three"))

    @Test fun theLineBeingSungAndTheNext() {
        assertEquals(Singing("One", "Two", sung = true), singingAt(words, 21.0))
        assertEquals(Singing("Two", "Three", sung = true), singingAt(words, 23.0))
        assertEquals(Singing("Three", null, sung = true), singingAt(words, 61.0))
    }

    @Test fun beforeTheWordsAndInALongBreakTheNextLineWaits() {
        assertEquals(Singing("One", "Two", sung = false), singingAt(words, 3.0))
        assertEquals(Singing("Three", null, sung = false), singingAt(words, 45.0))
    }

    @Test fun wordsWithoutTimesAreNoUse() {
        assertNull(singingAt(rows(Triple(0.0, 0.0, "One"), Triple(0.0, 0.0, "Two")), 10.0))
        assertNull(singingAt(emptyList(), 10.0))
    }

    @Test fun waitingForTheNextWordsIsExact() {
        var at = 0.0
        var changes = 0
        while (true) {
            val wait = untilNextWords(words, at) ?: break
            val before = singingAt(words, at)
            assertEquals(before, singingAt(words, at + wait / 1000.0 - 0.01))
            at += wait / 1000.0
            changes++
            assertNotEquals("at $at", before, singingAt(words, at))
        }
        assertTrue("$changes changes", changes >= 3)
    }

    @Test fun saysWhatItShows() {
        assertEquals("Night Swim by Low Harbour, playing", playing.spoken())
        assertEquals("Night Swim by Low Harbour, paused", playing.copy(playing = false).spoken())
        assertEquals("Night Swim, playing", playing.copy(song = song.copy(artist = "")).spoken())
        assertEquals("dot(.)music, nothing played yet", WidgetState().spoken())
    }

    @Test fun aButtonSaysWhatItDoes() {
        assertEquals("Pause", playing.spoken(Tap.TOGGLE, WidgetKind.CURVE, alone = false))
        assertEquals("Play", playing.copy(playing = false).spoken(Tap.TOGGLE, WidgetKind.CURVE, alone = false))
        assertEquals("Night Swim by Low Harbour, playing. Pause", playing.spoken(Tap.TOGGLE, WidgetKind.DOT, alone = true))
        val sung = playing.copy(singing = Singing("Hold on", null, true))
        assertEquals("Night Swim by Low Harbour, playing. Hold on", sung.spoken(Tap.OPEN, WidgetKind.LYRICS, alone = false))
        assertFalse(sung.spoken(Tap.OPEN, WidgetKind.CURVE, alone = false).contains("Hold on"))
    }

    @Test fun drawingsStayTwoSecondsApart() {
        val pace = Pace()
        var now = 10_000L
        val times = List(30) {
            now += pace.wait(now)
            pace.drew(now)
            now
        }
        assertEquals("the first comes at once", 10_000L, times.first())
        assertTrue(times.zipWithNext().all { (a, b) -> b - a >= 900 })
        // One may come early, but over any time it is no more than one every two seconds.
        for (i in times.indices) for (j in i + 1 until times.size) assertTrue(times[j] - times[i] >= (j - i - 1) * 2_000L)
    }

    @Test fun afterACalmMomentALineMayComeEarly() {
        val pace = Pace()
        pace.drew(0)
        pace.drew(20_000)
        assertEquals(900L, pace.wait(20_000))
        assertEquals(0L, pace.wait(21_000))
        pace.drew(21_000)
        assertEquals(1_000L, pace.wait(21_000))
    }
}
