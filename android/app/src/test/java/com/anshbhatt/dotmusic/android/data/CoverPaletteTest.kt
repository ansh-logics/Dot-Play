package com.anshbhatt.dotmusic.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same rules as desktop's useArtworkPalette.choosePalette and artworkTheme.themeVars. */
class CoverPaletteTest {

    private fun near(expected: Float, actual: Float, msg: String = "") =
        assertEquals(msg, expected, actual, 0.011f)

    private fun hueNear(expected: Float, actual: Float) {
        val d = Math.abs(expected - actual) % 360f
        assertTrue("hue $actual, wanted $expected", minOf(d, 360f - d) < 2f)
    }

    @Test
    fun emptyClustersGiveGreySlots() {
        val p = CoverPaletteMath.choosePalette(emptyList())
        assertEquals(4, p.colors.size)
        listOf(0.44f, 0.40f, 0.36f, 0.32f).forEachIndexed { i, l ->
            near(0f, p.colors[i].s); near(l, p.colors[i].l)
        }
        near(0f, p.base.s); near(0.09f, p.base.l)
    }

    @Test
    fun greyCoverKeepsLowSaturationBase() {
        val p = CoverPaletteMath.choosePalette(
            listOf(
                Cluster(Hsl(30f, 0.05f, 0.5f), 10),
                Cluster(Hsl(60f, 0.10f, 0.2f), 40),
            )
        )
        hueNear(60f, p.colors[0].h) // biggest first
        near(0.10f, p.base.s); near(0.09f, p.base.l)
        hueNear(60f, p.base.h)
    }

    @Test
    fun colourfulCoverPicksDistinctHuesAndFills() {
        val p = CoverPaletteMath.choosePalette(
            listOf(
                Cluster(Hsl(0f, 0.8f, 0.5f), 100),
                Cluster(Hsl(220f, 0.7f, 0.4f), 50),
                Cluster(Hsl(10f, 0.75f, 0.5f), 30), // within 28° of red: skipped
            )
        )
        hueNear(0f, p.colors[0].h); hueNear(220f, p.colors[1].h)
        hueNear(24f, p.colors[2].h); hueNear(238f, p.colors[3].h)
        near(0.8f, p.colors[0].s); near(0.44f, p.colors[0].l)
        near(0.7f, p.colors[1].s); near(0.40f, p.colors[1].l)
        hueNear(0f, p.base.h); near(0.6f, p.base.s); near(0.09f, p.base.l)
    }

    @Test
    fun fromPixelsNeedsEnoughOpaquePixels() {
        assertNull(CoverPaletteMath.fromPixels(IntArray(24 * 24) { 0x00FF0000 }))
        assertNull(CoverPaletteMath.fromPixels(IntArray(3) { 0xFFFF0000.toInt() }))
    }

    @Test
    fun fromPixelsFindsBothColoursOfASplitCover() {
        val px = IntArray(24 * 24) { i -> if (i < 288) 0xFFE01010.toInt() else 0xFF1030E0.toInt() }
        val p = assertNotNullAnd(CoverPaletteMath.fromPixels(px))
        val hues = p.colors.take(2).map { it.h }
        assertTrue("hues $hues", hues.any { minOf(it, 360f - it) < 6f })
        assertTrue("hues $hues", hues.any { Math.abs(it - 230f) < 8f })
    }

    @Test
    fun hslToArgbRoundTrips() {
        val c = Hsl(0f, 1f, 0.5f).toArgb()
        assertEquals(0xFFFF0000.toInt(), c)
        val back = CoverPaletteMath.rgbToHsl(0x10, 0x30, 0xE0)
        hueNear(231f, back.h)
    }

    private fun <T> assertNotNullAnd(v: T?): T { assertNotNull(v); return v!! }
}
