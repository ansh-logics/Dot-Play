package com.anshbhatt.dotmusic.android.ui.kinetic

import com.anshbhatt.dotmusic.android.data.lyrics.LyricLine
import com.anshbhatt.dotmusic.android.data.lyrics.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KineticWordsTest {

    private fun richLine(
        startTime: Double,
        endTime: Double,
        text: String,
        words: List<LyricWord> = emptyList(),
        backgroundWords: List<LyricWord> = emptyList(),
        agent: String? = null,
    ): LyricLine = LyricLine(
        start = startTime,
        end = endTime,
        text = text,
        words = words + backgroundWords.map { it.copy(background = true) },
        agent = agent,
    )

    private fun line(text: String, startTime: Double, endTime: Double): LyricLine =
        LyricLine(start = startTime, end = endTime, text = text)

    // --- buildKineticWords ---

    @Test
    fun `joins syllables back into whole words when the source marks word breaks with spaces`() {
        val input = richLine(
            startTime = 1.0,
            endTime = 4.0,
            text = "oh baby",
            words = listOf(
                LyricWord(start = 1.0, end = 1.5, text = "oh"),
                LyricWord(start = 2.0, end = 2.4, text = " bab"),
                LyricWord(start = 2.4, end = 3.2, text = "y"),
            ),
        )
        assertEquals(
            listOf(
                KineticWord(text = "oh", start = 1.0, end = 1.5, line = 0, first = true, last = false),
                KineticWord(text = "baby", start = 2.0, end = 3.2, line = 0, first = false, last = true),
            ),
            KineticWords.buildKineticWords(listOf(input)),
        )
    }

    @Test
    fun `produces lead words with times, ignores background words, sets first and last flags, and skips empty words`() {
        val input = richLine(
            startTime = 5.0,
            endTime = 10.0,
            text = "  Hello world test  ",
            words = listOf(
                LyricWord(start = 5.0, end = 5.2, text = "   "),
                LyricWord(start = 5.2, end = 6.0, text = "Hello"),
                LyricWord(start = 6.0, end = 6.0, text = "world"), // endTime <= startTime fallback
                LyricWord(start = 7.0, end = 8.5, text = "test"),
            ),
            backgroundWords = listOf(
                LyricWord(start = 5.5, end = 6.5, text = "ooh"),
            ),
        )

        val words = KineticWords.buildKineticWords(listOf(input))
        assertEquals(
            listOf(
                KineticWord(text = "Hello", start = 5.2, end = 6.0, line = 0, first = true, last = false),
                KineticWord(text = "world", start = 6.0, end = 6.3, line = 0, first = false, last = false),
                KineticWord(text = "test", start = 7.0, end = 8.5, line = 0, first = false, last = true),
            ),
            words,
        )
    }

    @Test
    fun `handles line-timed line a b c from 10 to 13 with starts 10, 11, 12 and ends 11, 12, 13`() {
        val input = line(text = "a b c", startTime = 10.0, endTime = 13.0)

        val words = KineticWords.buildKineticWords(listOf(input))
        assertEquals(
            listOf(
                KineticWord(text = "a", start = 10.0, end = 11.0, line = 0, first = true, last = false),
                KineticWord(text = "b", start = 11.0, end = 12.0, line = 0, first = false, last = false),
                KineticWord(text = "c", start = 12.0, end = 13.0, line = 0, first = false, last = true),
            ),
            words,
        )
    }

    @Test
    fun `uses a 2 s span for zero-length line-timed line`() {
        val zeroSpanLine = line(text = "one two", startTime = 4.0, endTime = 4.0)

        val words = KineticWords.buildKineticWords(listOf(zeroSpanLine))
        assertEquals(
            listOf(
                KineticWord(text = "one", start = 4.0, end = 5.0, line = 0, first = true, last = false),
                KineticWord(text = "two", start = 5.0, end = 6.0, line = 0, first = false, last = true),
            ),
            words,
        )
    }

    @Test
    fun `skips instrumental note line`() {
        val lines = listOf(
            line(text = "♪", startTime = 0.0, endTime = 4.0),
            line(text = "   ♫ ♩ ♬  ", startTime = 4.0, endTime = 8.0),
            line(text = "Real lyric", startTime = 8.0, endTime = 12.0),
        )

        val words = KineticWords.buildKineticWords(lines)
        assertEquals(
            listOf(
                KineticWord(text = "Real", start = 8.0, end = 10.0, line = 2, first = true, last = false),
                KineticWord(text = "lyric", start = 10.0, end = 12.0, line = 2, first = false, last = true),
            ),
            words,
        )
    }

    @Test
    fun `preserves input order for equal start times`() {
        val lineA = line(text = "first", startTime = 10.0, endTime = 12.0)
        val lineB = line(text = "second", startTime = 10.0, endTime = 12.0)
        val words = KineticWords.buildKineticWords(listOf(lineA, lineB))
        assertEquals(listOf("first", "second"), words.map { it.text })
    }

    // --- activeWordIndex ---

    @Test
    fun `returns -1 before the first start, correct index exactly at a start, last index after the end`() {
        val sampleWords = listOf(
            KineticWord(text = "a", start = 10.0, end = 11.0, line = 0, first = true, last = false),
            KineticWord(text = "b", start = 11.0, end = 12.0, line = 0, first = false, last = false),
            KineticWord(text = "c", start = 12.0, end = 13.0, line = 0, first = false, last = true),
        )

        assertEquals(-1, KineticWords.activeWordIndex(sampleWords, 9.9))
        assertEquals(0, KineticWords.activeWordIndex(sampleWords, 10.0))
        assertEquals(0, KineticWords.activeWordIndex(sampleWords, 10.5))
        assertEquals(1, KineticWords.activeWordIndex(sampleWords, 11.0))
        assertEquals(2, KineticWords.activeWordIndex(sampleWords, 12.0))
        assertEquals(2, KineticWords.activeWordIndex(sampleWords, 15.0))
    }

    // --- wordProgress ---

    @Test
    fun `is 0 before, 0_5 halfway, 1 after, and zero-length word does not divide by zero`() {
        val word = KineticWord(
            text = "word",
            start = 10.0,
            end = 12.0,
            line = 0,
            first = true,
            last = true,
        )

        assertEquals(0.0, KineticWords.wordProgress(word, 9.0), 1e-9)
        assertEquals(0.0, KineticWords.wordProgress(word, 10.0), 1e-9)
        assertEquals(0.5, KineticWords.wordProgress(word, 11.0), 1e-9)
        assertEquals(1.0, KineticWords.wordProgress(word, 12.0), 1e-9)
        assertEquals(1.0, KineticWords.wordProgress(word, 13.0), 1e-9)

        val zeroWord = KineticWord(
            text = "quick",
            start = 10.0,
            end = 10.0,
            line = 0,
            first = true,
            last = true,
        )

        assertTrue(KineticWords.wordProgress(zeroWord, 10.0).isFinite())
        assertEquals(0.0, KineticWords.wordProgress(zeroWord, 9.0), 1e-9)
        assertEquals(0.0, KineticWords.wordProgress(zeroWord, 10.0), 1e-9)
        assertEquals(0.5, KineticWords.wordProgress(zeroWord, 10.025), 0.005)
        assertEquals(1.0, KineticWords.wordProgress(zeroWord, 10.05), 1e-9)
        assertEquals(1.0, KineticWords.wordProgress(zeroWord, 11.0), 1e-9)
    }

    // --- buildLineUnits ---

    @Test
    fun `keeps a short line as one unit`() {
        assertEquals(
            listOf(
                KineticWord(
                    text = "short line",
                    start = 2.0,
                    end = 4.0,
                    line = 0,
                    first = true,
                    last = true,
                    unit = "line",
                ),
            ),
            KineticWords.buildLineUnits(listOf(line("short line", 2.0, 4.0))),
        )
    }

    @Test
    fun `splits a 30-character line into two balanced rows`() {
        val text = "hold me closer tiny dancer now"
        assertEquals(30, text.length)
        val rows = KineticWords.buildLineUnits(listOf(line(text, 0.0, 3.0)))
        assertEquals(listOf("hold me closer", "tiny dancer now"), rows.map { it.text })
    }

    @Test
    fun `splits a long line into three even rows without breaking a word`() {
        val text = "I can see the stars from way up here tonight my love"
        val rows = KineticWords.buildLineUnits(listOf(line(text, 0.0, 5.0)))
        assertEquals(3, rows.size)
        assertEquals(text, rows.joinToString(" ") { it.text })
        val lens = rows.map { it.text.length }
        assertTrue(lens.max() - lens.min() <= 8)
        assertEquals(
            listOf(
                true to false,
                false to false,
                false to true,
            ),
            rows.map { it.first to it.last },
        )
    }

    @Test
    fun `never splits inside a word and never makes more than three rows`() {
        val text = "supercalifragilisticexpialidocious antidisestablishmentarianism pneumonoultramicroscopicsilicovolcanoconiosis floccinaucinihilipilification"
        val rows = KineticWords.buildLineUnits(listOf(line(text, 0.0, 5.0)))
        assertTrue(rows.size <= 3)
        val words = text.split(" ")
        for (r in rows) {
            for (w in r.text.split(" ")) {
                assertTrue(w in words)
            }
        }
        assertEquals(text, rows.joinToString(" ") { it.text })
    }

    @Test
    fun `skips empty and instrumental lines and keeps line indices`() {
        val rows = KineticWords.buildLineUnits(
            listOf(
                line("♪ ♪", 0.0, 2.0),
                line("", 2.0, 3.0),
                line("hello there", 3.0, 5.0),
            ),
        )
        assertEquals(1, rows.size)
        assertEquals(2, rows[0].line)
    }

    @Test
    fun `cascades row starts by 0_06 s and ends them all with the line`() {
        val rows = KineticWords.buildLineUnits(
            listOf(line("I can see the stars from way up here tonight my love", 10.0, 14.0)),
        )
        assertEquals(10.0, rows[0].start, 0.005)
        assertEquals(10.06, rows[1].start, 0.005)
        assertEquals(10.12, rows[2].start, 0.005)
        for (r in rows) {
            assertEquals(14.0, r.end, 1e-9)
            assertEquals("line", r.unit)
        }
    }

    @Test
    fun `gives a line with no length a two-second end`() {
        assertEquals(7.0, KineticWords.buildLineUnits(listOf(line("hey", 5.0, 5.0)))[0].end, 1e-9)
    }
}
