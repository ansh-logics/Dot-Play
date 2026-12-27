package com.anshbhatt.dotmusic.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PosterTextTest {
    @Test
    fun oneWordStaysOneLine() {
        assertEquals(listOf("Saiyaara"), cutLines(listOf("Saiyaara"), 1))
    }

    @Test
    fun twoWordsSplitInTwo() {
        assertEquals(listOf("Uncut", "Bollywood"), cutLines(listOf("Uncut", "Bollywood"), 2))
    }

    @Test
    fun longTitlesBalanceOverThreeLines() {
        val lines = cutLines("Bollywood Hits of the 90s and 2000s".split(" "), 3)
        assertEquals(3, lines.size)
        assertEquals("Bollywood Hits of the 90s and 2000s", lines.joinToString(" "))
    }

    @Test
    fun detailsDropWhatTheLabelSays() {
        assertEquals(
            "100 songs  ·  5 hours, 51 minutes",
            detailsWithout("Playlist • 2026", "100 songs • 5 hours, 51 minutes · 2026"),
        )
        assertEquals("12 songs", detailsWithout(null, "12 songs"))
    }
}
