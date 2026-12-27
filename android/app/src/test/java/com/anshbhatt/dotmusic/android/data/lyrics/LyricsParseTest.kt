package com.anshbhatt.dotmusic.android.data.lyrics

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsParseTest {

    private fun payload(
        ttml: String? = null,
        syncedLyrics: String? = null,
        plainLyrics: String? = null,
        richSyncJson: String? = null,
        instrumental: Boolean = false,
    ) = LyricsPayload(
        source = "test",
        ttml = ttml,
        syncedLyrics = syncedLyrics,
        plainLyrics = plainLyrics,
        richSyncJson = richSyncJson,
        instrumental = instrumental,
    )

    /** An LRC block with one numbered line per start time (seconds). */
    private fun lrc(vararg times: Double): String =
        times.mapIndexed { i, t ->
            val m = t.toInt() / 60
            val s = t % 60.0
            "[%02d:%05.2f]Line %d".format(Locale.US, m, s, i + 1)
        }.joinToString("\n")

    // --- parseLrc ---

    @Test
    fun lrcReadsLineTimestampsInOrder() {
        val lines = LyricsParse.parseLrc("[00:12.50]First\n[00:20.00]Second")
        assertEquals(2, lines.size)
        assertEquals(12.5, lines[0].start, 0.001)
        assertEquals("First", lines[0].text)
        assertEquals(20.0, lines[1].start, 0.001)
        assertEquals("Second", lines[1].text)
    }

    @Test
    fun lrcRepeatsLineWithMultipleTimestampsSortedByTime() {
        val lines = LyricsParse.parseLrc("[00:10.00][01:10.00]Chorus\n[00:40.00]Verse")
        assertEquals(3, lines.size)
        assertEquals(10.0, lines[0].start, 0.001)
        assertEquals("Chorus", lines[0].text)
        assertEquals(40.0, lines[1].start, 0.001)
        assertEquals("Verse", lines[1].text)
        assertEquals(70.0, lines[2].start, 0.001)
        assertEquals("Chorus", lines[2].text)
    }

    @Test
    fun lrcAppliesOffsetTagInMilliseconds() {
        val lines = LyricsParse.parseLrc("[offset:+500]\n[00:10.00]Line")
        assertEquals(10.5, lines[0].start, 0.001)
    }

    @Test
    fun lrcReadsWordTimingTags() {
        val lines = LyricsParse.parseLrc("[00:10.00]<00:10.00>Hello <00:10.80>world")
        val line = lines[0]
        assertEquals("Hello world", line.text)
        assertEquals(2, line.words.size)
        assertEquals(10.0, line.words[0].start, 0.001)
        assertEquals(10.8, line.words[1].start, 0.001)
    }

    @Test
    fun lrcEndsEachLineWhereNextBegins() {
        val lines = LyricsParse.parseLrc("[00:10.00]A\n[00:13.00]B")
        assertEquals(13.0, lines[0].end, 0.001)
    }

    @Test
    fun lrcFractionWithColonAndThreeDigitMinutes() {
        val lines = LyricsParse.parseLrc("[100:05:50]Long")
        assertEquals(1, lines.size)
        assertEquals(6005.5, lines[0].start, 0.001)
        assertEquals("Long", lines[0].text)
    }

    @Test
    fun lrcEmptyTextBecomesNote() {
        val lines = LyricsParse.parseLrc("[00:12.00]")
        assertEquals(1, lines.size)
        assertEquals("♪", lines[0].text)
    }

    @Test
    fun lrcIgnoresTagLines() {
        val lines = LyricsParse.parseLrc("[ar:Someone]\n[00:01.00]Hi")
        assertEquals(1, lines.size)
        assertEquals("Hi", lines[0].text)
        assertEquals(1.0, lines[0].start, 0.001)
    }

    // --- parsePlain ---

    @Test
    fun plainDropsBlankLinesAndGivesEveryLineTimeZero() {
        val lines = LyricsParse.parsePlain("One\n\n  Two  \n")
        assertEquals(listOf("One", "Two"), lines.map { it.text })
        assertTrue(lines.all { it.start == 0.0 })
    }

    // --- parseTtml ---

    @Test
    fun ttmlReadsLinesWordsAndBackground() {
        val ttml =
            """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body><div><p begin="00:01.000" end="00:03.000" ttm:agent="v1"><span begin="00:01.000" end="00:01.500">Hel</span><span begin="00:01.500" end="00:02.000">lo</span> <span begin="00:02.100" end="00:02.900">world</span><span ttm:role="x-bg"><span begin="00:02.200" end="00:02.800">(ooh)</span></span></p><p begin="4.5s" end="6000ms">Second</p></div></body></tt>"""
        val lines = LyricsParse.parseTtml(ttml)
        assertEquals(2, lines.size)

        val first = lines[0]
        assertEquals(1.0, first.start, 0.001)
        assertEquals(3.0, first.end, 0.001)
        assertEquals("v1", first.agent)
        assertEquals("Hello world", first.text)
        assertEquals(listOf("Hel", "lo", " world", "(ooh)"), first.words.map { it.text })
        assertFalse(first.words[0].background)
        assertFalse(first.words[1].background)
        assertFalse(first.words[2].background)
        assertTrue(first.words[3].background)

        val second = lines[1]
        assertEquals(4.5, second.start, 0.001)
        assertEquals(6.0, second.end, 0.001)
        assertEquals("Second", second.text)
    }

    @Test
    fun ttmlTimeFormats() {
        val ttml =
            """<tt xmlns="http://www.w3.org/ns/ttml"><body><div><p begin="01:02:03.500" end="01:02:05.000">Hms</p><p begin="1234ms" end="2000ms">Ms</p><p begin="12" end="15">Bare</p></div></body></tt>"""
        val lines = LyricsParse.parseTtml(ttml)
        assertEquals(3, lines.size)
        assertEquals(3723.5, lines.first { it.text == "Hms" }.start, 0.001)
        assertEquals(1.234, lines.first { it.text == "Ms" }.start, 0.001)
        assertEquals(12.0, lines.first { it.text == "Bare" }.start, 0.001)
    }

    // --- parseRichSync ---

    @Test
    fun richSyncParsesMsAndWords() {
        val json =
            """[{"text":"Hi there","startTime":1200,"endTime":2500,"words":[{"text":"Hi","startTime":1200,"endTime":1500},{"text":"there","startTime":1500,"endTime":2500}]}]"""
        val lines = LyricsParse.parseRichSync(json)
        assertEquals(1, lines.size)
        assertEquals(1.2, lines[0].start, 0.001)
        assertEquals(2.5, lines[0].end, 0.001)
        assertEquals(2, lines[0].words.size)

        val fallback = LyricsParse.parseRichSync("[00:01.00]X")
        assertEquals(1, fallback.size)
        assertEquals("X", fallback[0].text)
        assertEquals(1.0, fallback[0].start, 0.001)
    }

    // --- hasRealTiming ---

    @Test
    fun hasRealTimingAcceptsLyricsThatMoveThroughSong() {
        assertTrue(LyricsParse.hasRealTiming(LyricsParse.parseLrc(lrc(12.0, 18.0, 25.0, 31.0, 40.0, 52.0))))
    }

    @Test
    fun hasRealTimingRejectsEveryLineStampedZero() {
        assertFalse(LyricsParse.hasRealTiming(LyricsParse.parseLrc(lrc(0.0, 0.0, 0.0, 0.0, 0.0))))
    }

    @Test
    fun hasRealTimingRejectsMostLinesSharingOneStamp() {
        assertFalse(LyricsParse.hasRealTiming(LyricsParse.parseLrc(lrc(5.0, 5.0, 5.0, 5.0, 5.0, 5.0, 30.0, 60.0))))
    }

    // --- timingFitsSong ---

    @Test
    fun timingFitsSongChecksDurationAndIntroPosition() {
        val lines = LyricsParse.parseLrc(lrc(20.0, 60.0, 120.0, 200.0))
        assertTrue(LyricsParse.timingFitsSong(lines, 240.0))
        assertFalse(LyricsParse.timingFitsSong(lines, 150.0))
        assertTrue(LyricsParse.timingFitsSong(lines, 0.0))
        assertFalse(LyricsParse.timingFitsSong(LyricsParse.parseLrc(lrc(170.0, 180.0, 190.0)), 220.0))
    }

    // --- process ---

    @Test
    fun processKeepsRealLineTimingSynced() {
        val result = LyricsParse.process(payload(syncedLyrics = lrc(12.0, 18.0, 25.0, 31.0, 40.0)), 200.0)
        assertEquals(SyncType.LINE, result.syncType)
    }

    @Test
    fun processUsesSourcePlainLyricsWhenEveryStampIsZero() {
        val result = LyricsParse.process(
            payload(syncedLyrics = lrc(0.0, 0.0, 0.0, 0.0), plainLyrics = "Verse one\n\nVerse two"),
            200.0,
        )
        assertEquals(SyncType.NONE, result.syncType)
        assertEquals(listOf("Verse one", "Verse two"), result.lines.map { it.text })
    }

    @Test
    fun processFallsBackToUntimedLinesInOrderWithNoPlainText() {
        val result = LyricsParse.process(payload(syncedLyrics = lrc(0.0, 0.0, 0.0)), 200.0)
        assertEquals(SyncType.NONE, result.syncType)
        assertEquals(listOf("Line 1", "Line 2", "Line 3"), result.lines.map { it.text })
        assertTrue(result.lines.all { it.start == 0.0 && it.words.isEmpty() })
    }

    @Test
    fun processShowsLyricsTimedForLongerVersionAsPlain() {
        val result = LyricsParse.process(payload(syncedLyrics = lrc(20.0, 60.0, 120.0, 200.0, 260.0, 330.0)), 240.0)
        assertEquals(SyncType.NONE, result.syncType)
    }

    @Test
    fun processKeepsPlainOnlyLyricsPlain() {
        val result = LyricsParse.process(payload(plainLyrics = "a\nb"), 200.0)
        assertEquals(SyncType.NONE, result.syncType)
        assertEquals(2, result.lines.size)
    }

    @Test
    fun processReportsNoLyricsWhenEmpty() {
        assertTrue(LyricsParse.process(payload(), 200.0).lines.isEmpty())
    }

    @Test
    fun processPrefersTtmlThenRichThenSynced() {
        val wordTtml =
            """<tt xmlns="http://www.w3.org/ns/ttml"><body><div><p begin="00:01.000" end="00:03.000"><span begin="00:01.000" end="00:02.000">From</span> <span begin="00:02.000" end="00:03.000">TTML</span></p></div></body></tt>"""
        val lineTtml =
            """<tt xmlns="http://www.w3.org/ns/ttml"><body><div><p begin="00:01.000" end="00:03.000">Plain TTML</p></div></body></tt>"""
        val richJson = """[{"text":"From Rich","startTime":1000,"endTime":3000}]"""
        val lrcText = "[00:01.00]From LRC"

        val wordResult = LyricsParse.process(
            payload(ttml = wordTtml, richSyncJson = richJson, syncedLyrics = lrcText),
            200.0,
        )
        assertEquals(SyncType.WORD, wordResult.syncType)
        assertEquals(listOf("From TTML"), wordResult.lines.map { it.text })

        val lineResult = LyricsParse.process(
            payload(ttml = lineTtml, richSyncJson = richJson, syncedLyrics = lrcText),
            200.0,
        )
        assertEquals(SyncType.LINE, lineResult.syncType)
        assertEquals(listOf("Plain TTML"), lineResult.lines.map { it.text })
    }

    @Test
    fun processInstrumental() {
        val result = LyricsParse.process(LyricsPayload(source = "x", instrumental = true), 200.0)
        assertEquals(SyncType.NONE, result.syncType)
        assertEquals(1, result.lines.size)
        assertEquals("♪ Instrumental Track", result.lines[0].text)
    }

    // --- buildRows / activeRowIndex ---

    @Test
    fun buildRowsAddsIntroBreakAndLongGapBreaks() {
        val lines = LyricsParse.parseLrc(lrc(10.0, 14.0, 30.0, 34.0))
        val rows = LyricsParse.buildRows(Lyrics(lines, SyncType.LINE))
        assertEquals(
            listOf(
                RowKind.INTERLUDE,
                RowKind.LINE,
                RowKind.LINE,
                RowKind.INTERLUDE,
                RowKind.LINE,
                RowKind.LINE,
            ),
            rows.map { it.kind },
        )
    }

    @Test
    fun activeRowIndexFindsCurrentRowWithoutJumpingToEndAtStart() {
        val lines = LyricsParse.parseLrc(lrc(10.0, 14.0, 30.0, 34.0))
        val rows = LyricsParse.buildRows(Lyrics(lines, SyncType.LINE))
        assertEquals(0, LyricsParse.activeRowIndex(rows, 0.0))
        assertEquals(2, LyricsParse.activeRowIndex(rows, 15.0))
        assertEquals(rows.size - 1, LyricsParse.activeRowIndex(rows, 100.0))
    }

    @Test
    fun plainActiveIndexIsMinusOne() {
        val plain = Lyrics(LyricsParse.parsePlain("One\nTwo"), SyncType.NONE)
        val rows = LyricsParse.buildRows(plain)
        assertEquals(2, rows.size)
        assertEquals(-1, LyricsParse.activeRowIndex(rows, 50.0))
    }
}
