package com.anshbhatt.dotmusic.android.ui.player

import com.anshbhatt.dotmusic.android.data.lyrics.LyricLine
import com.anshbhatt.dotmusic.android.data.lyrics.Lyrics
import com.anshbhatt.dotmusic.android.data.lyrics.SyncType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SungLinesTest {
    private fun line(start: Double, end: Double, text: String = "la la") = LyricLine(start, end, text)
    private fun lines(vararg l: LyricLine, sync: SyncType = SyncType.WORD) = SungLines(Lyrics(l.toList(), sync, null))

    private val song = lines(
        line(20.0, 23.0),
        line(23.5, 27.0),
        // A short break: the line before it stays.
        line(32.0, 35.0),
        // A long one: the place is the title's.
        line(60.0, 63.0),
    )

    @Test fun beforeTheSingingThePlaceIsTheTitles() {
        assertEquals(-1, song.at(0.0))
        assertEquals(-1, song.at(19.3))
        assertEquals(0, song.at(19.45))
    }

    @Test fun aLineComesALittleBeforeItsFirstWord() {
        assertEquals(0, song.at(23.2))
        assertEquals(1, song.at(23.3))
    }

    @Test fun aShortBreakChangesNothing() {
        assertTrue(song.goesOn(1))
        assertEquals(1, song.at(30.0))
        assertEquals(2, song.at(31.8))
    }

    @Test fun inALongBreakTheTitleComesBack() {
        assertFalse(song.goesOn(2))
        assertEquals(2, song.at(35.9))
        assertEquals(-1, song.at(36.1))
        assertEquals(-1, song.at(59.3))
        assertEquals(3, song.at(59.5))
    }

    @Test fun afterTheLastLineTheTitleComesBack() {
        assertEquals(3, song.at(65.4))
        assertEquals(-1, song.at(65.6))
        assertEquals(-1, song.at(500.0))
    }

    @Test fun lyricsWithoutTimesHaveNoLineForThePlace() {
        assertEquals(0, lines(line(0.0, 0.0), line(0.0, 0.0), sync = SyncType.NONE).size)
        assertEquals(0, lines(line(0.0, 0.0), line(0.0, 0.0), sync = SyncType.LINE).size)
        assertEquals(-1, lines(line(0.0, 0.0), sync = SyncType.LINE).at(3.0))
        assertEquals(-1, lines().at(3.0))
    }

    @Test fun aNoteBetweenTheLinesIsNotSung() {
        val s = lines(line(10.0, 14.0), line(15.0, 30.0, "♪"), line(30.0, 34.0, "da"), sync = SyncType.LINE)
        assertEquals(2, s.size)
        assertEquals("da", s[1].text)
        assertEquals(-1, s.at(25.0))
        assertEquals(1, s.at(30.0))
    }

    @Test fun aLineOnlyWaitsUnderAnotherInItsOwnPlace() {
        // The next line rests one step below; the one before is gone.
        assertEquals(54f, Ticker.y(1f, under = true, step = 54f), 0f)
        assertEquals(1f, Ticker.alpha(1f, under = true), 0f)
        assertEquals(0f, Ticker.alpha(1f, under = false), 0f)
        assertEquals(0f, Ticker.alpha(2f, under = true), 0f)
        assertEquals(1f, Ticker.alpha(0f, under = false), 0f)
        assertEquals(0f, Ticker.alpha(-1f, under = true), 0f)
    }
}
