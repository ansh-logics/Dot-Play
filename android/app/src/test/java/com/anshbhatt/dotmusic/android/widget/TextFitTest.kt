package com.anshbhatt.dotmusic.android.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextFitTest {
    private val title = TextSpec(Words.TITLE, listOf(30f, 24f, 18f, 14f), 3)
    private val artist = TextSpec(Words.ARTIST, listOf(18f, 15f, 12f), 2, quiet = true)

    /** Letters are half as wide as they are high, and only spaces break a line. */
    private fun measure(width: Float, texts: Map<Words, String>) = { spec: TextSpec, size: Float, lines: Int ->
        val per = size / 2f
        var used = 1
        var x = 0f
        var whole = true
        for (word in texts.getValue(spec.words).split(" ")) {
            val w = word.length * per
            if (w > width) whole = false
            if (x > 0f && x + per + w > width) {
                used++
                x = w
            } else {
                x += (if (x > 0f) per else 0f) + w
            }
        }
        Measured(minOf(used, lines) * size * 1.2f, whole && used <= lines)
    }

    private fun fit(width: Float, height: Float, titleText: String, artistText: String, specs: List<TextSpec> = listOf(title, artist)) =
        fitStack(specs, height, 4f, measure(width, mapOf(Words.TITLE to titleText, Words.ARTIST to artistText)))

    @Test fun aShortTitleIsAsLargeAsItGets() {
        assertEquals(listOf(30f, 18f), fit(200f, 100f, "Undertow", "Pier Eleven").map { it.size })
    }

    @Test fun aLongTitleGetsSmallerBeforeTheArtistLeaves() {
        val fitted = fit(150f, 90f, "The Longest Summer We Never Had", "Ida Morrow")
        assertEquals(2, fitted.size)
        assertEquals(18f, fitted[0].size)
    }

    @Test fun withLittleRoomOnlyTheTitleIsLeft() {
        assertEquals(listOf(Words.TITLE), fit(150f, 24f, "Undertow", "Pier Eleven").map { it.spec.words })
    }

    @Test fun theArtistRatherGetsSmallerThanASecondLine() {
        val fitted = fit(90f, 200f, "Undertow", "Pier Eleven")
        assertEquals(15f, fitted[1].size)
        assertEquals(1, fitted[1].lines)
    }

    @Test fun aLineMayGetMoreLinesBeforeItIsCut() {
        val line = TextSpec(Words.TITLE, listOf(20f, 14f), 2, most = 5)
        val fitted = fit(60f, 100f, "never ever touching the ground", "x", listOf(line)).single()
        assertEquals(14f, fitted.size)
        assertEquals(5, fitted.lines)
    }

    @Test fun whatMayNotBeCutIsLeftOut() {
        val quiet = TextSpec(Words.ARTIST, listOf(14f), 1, cut = false)
        assertEquals(1, fit(60f, 200f, "Undertow", "The Paper Lantern Choir", listOf(title, quiet)).size)
        assertEquals(2, fit(60f, 200f, "Undertow", "The Paper Lantern Choir", listOf(title, quiet.copy(cut = true))).size)
        assertTrue(fit(60f, 200f, "The Longest Summer", "x", listOf(TextSpec(Words.TITLE, listOf(20f), 1, cut = false))).isEmpty())
    }

    @Test fun nothingEverStandsOutOfItsBox() {
        for (width in 40..400 step 24) for (height in 16..300 step 12) {
            for (text in listOf("Undertow", "The Longest Summer We Never Quite Remembered", "A")) {
                val fitted = fit(width.toFloat(), height.toFloat(), text, "Marlowe Finch and the Paper Lantern Choir")
                val used = fitted.sumOf { it.height.toDouble() } + 4.0 * (fitted.size - 1).coerceAtLeast(0)
                assertTrue("$width x $height $text: $used", used <= height + 0.01)
            }
        }
    }

    @Test fun aTimeKeepsItsDotsOnTheGrid() {
        // Five columns for a figure and one for the colon, each with an empty one after it but the last.
        assertEquals(19, timeColumns("3:18"))
        assertEquals(25, timeColumns("12:05"))
    }
}
