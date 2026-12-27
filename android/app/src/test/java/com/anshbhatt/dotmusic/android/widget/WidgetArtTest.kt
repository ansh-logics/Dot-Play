package com.anshbhatt.dotmusic.android.widget

import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetArtTest {
    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun Int.parts() = listOf((this ushr 16) and 0xFF, (this ushr 8) and 0xFF, this and 0xFF)

    @Test fun eachDotIsTheAverageOfItsPart() {
        val px = IntArray(16) { if (it % 4 < 2) rgb(200, 0, 0) else rgb(0, 0, 100) }
        assertEquals(listOf(rgb(200, 0, 0), rgb(0, 0, 100), rgb(200, 0, 0), rgb(0, 0, 100)), MatrixMath.cells(px, 4, 2, 2).toList())
        assertEquals(rgb(100, 0, 50), MatrixMath.cells(px, 4, 1, 1).single())
    }

    @Test fun aLongMatrixCropsThePicture() {
        // Two rows of a square picture for a grid twice as wide as high: only its middle is used.
        val px = IntArray(64) { if (it / 8 in 2..5) rgb(10, 200, 10) else rgb(255, 0, 0) }
        assertTrue(MatrixMath.cells(px, 8, 4, 2).all { it == rgb(10, 200, 10) })
    }

    @Test fun aDarkCoverStillShowsItsPicture() {
        val levels = MatrixMath.levels(IntArray(100) { rgb(it / 2, it / 2, it / 2) })
        assertTrue(levels.first() < 0.2f && levels.last() > 0.7f)
        assertTrue(levels.toList().zipWithNext().all { (a, b) -> b >= a })
        assertTrue("one colour stays even", MatrixMath.levels(IntArray(50) { rgb(90, 90, 90) }).all { abs(it - 0.5f) < 0.001f })
    }

    @Test fun lightsGlowAndInkIsDeep() {
        for (r in 0..255 step 51) for (g in 0..255 step 51) for (b in 0..255 step 51) for (level in listOf(0f, 0.5f, 1f)) {
            assertTrue(MatrixMath.glowing(rgb(r, g, b), level).parts().max() >= 94)
            val ink = MatrixMath.printed(rgb(r, g, b), level).parts()
            val lightness = (ink.max() + ink.min()) / 510f
            assertTrue("$r $g $b is $lightness", lightness <= 0.59f)
        }
    }

    @Test fun thePlaySignIsATriangleInItsClearing() {
        for (reach in 4..30) {
            val sign = MatrixMath.playSign(reach)
            val dots = (-reach..reach).flatMap { y -> (-reach..reach).filter { sign.has(it, y) }.map { it to y } }
            assertTrue("$reach", dots.all { (x, y) -> hypot(x.toFloat(), y.toFloat()) <= sign.clearing })
            assertTrue("$reach clears more than the grid", sign.clearing <= reach)
            assertTrue("same above and below", dots.all { (x, y) -> sign.has(x, -y) })
            val columns = dots.groupBy { it.first }.toSortedMap().values.map { it.size }
            assertTrue("$reach narrows to the right: $columns", columns.zipWithNext().all { (a, b) -> b <= a })
            assertEquals("ends in one dot", 1, columns.last())
            val middle = dots.map { it.first }.average()
            assertTrue("$reach is $middle off", abs(middle) <= reach * 0.06 + 0.3)
        }
    }

    @Test fun aSongAlwaysHasTheSameWave() {
        val wave = waveHeights("night".hashCode(), 60)
        assertEquals(wave.toList(), waveHeights("night".hashCode(), 60).toList())
        assertTrue(wave.toList() != waveHeights("paper".hashCode(), 60).toList())
        assertTrue(wave.all { it in 0f..1f })
        assertTrue("thin at both ends", wave.first() < 0.2f && wave.last() < 0.2f)
        assertTrue("and alive between", wave.max() > 0.5f)
    }

    @Test fun coloursMixAndFade() {
        assertEquals(rgb(50, 100, 128), rgb(0, 0, 0).mix(rgb(100, 200, 255), 0.5f))
        assertEquals(0x80112233.toInt(), 0xFF112233.toInt().withAlpha(0.5f))
        assertEquals(0x00112233, 0xFF112233.toInt().withAlpha(-1f))
    }
}
