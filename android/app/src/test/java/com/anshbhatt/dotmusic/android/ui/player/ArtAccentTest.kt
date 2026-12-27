package com.anshbhatt.dotmusic.android.ui.player

import com.anshbhatt.dotmusic.android.data.CoverPalette
import com.anshbhatt.dotmusic.android.data.Hsl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtAccentTest {
    private val base = Hsl(0f, 0f, 0.09f)

    @Test fun takesTheFirstColourThatHasColourInIt() {
        val a = artAccent(CoverPalette(listOf(Hsl(20f, 0.18f, 0.4f), Hsl(255f, 0.7f, 0.4f)), base))!!
        assertEquals(255f, a.onDark.h, 0f)
        assertEquals(0.66f, a.onDark.l, 0f)
        assertEquals(0.80f, a.onGlass.l, 0f)
    }

    @Test fun keepsTheColourWithinReach() {
        assertEquals(0.85f, artAccent(CoverPalette(listOf(Hsl(10f, 1f, 0.4f)), base))!!.onDark.s, 0f)
        assertEquals(0.45f, artAccent(CoverPalette(listOf(Hsl(10f, 0.3f, 0.4f)), base))!!.onDark.s, 0f)
    }

    @Test fun theClockIsDarkOnlyOnACoverWithALightTop() {
        fun cover(top: Long, rest: Long) = IntArray(32 * 32) { if (it < 32 * 2) top.toInt() else rest.toInt() }
        assertTrue(lightTop(cover(0xFFFFFFFF, 0xFF000000), 32))
        assertTrue("a light orange", lightTop(cover(0xFFFFC069, 0xFF2A0A1A), 32))
        assertFalse("only the rest is light", lightTop(cover(0xFF1E1466, 0xFFFFFFFF), 32))
        assertFalse("a strong red", lightTop(cover(0xFFE8453C, 0xFFE8453C), 32))
        assertTrue("one row is enough", lightTop(IntArray(8) { -1 }, 8))
    }

    @Test fun aGreyCoverGivesNone() {
        assertNull(artAccent(CoverPalette(listOf(Hsl(0f, 0.05f, 0.4f), Hsl(0f, 0f, 0.3f)), base)))
        assertNull(artAccent(CoverPalette(emptyList(), base)))
    }
}
