package com.anshbhatt.dotmusic.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverWashTest {
    private val n = CoverWashMath.SIZE

    @Test fun aWhiteCoverNeverHidesWhiteText() {
        val out = CoverWashMath.wash(IntArray(n * n) { 0xFFFFFFFF.toInt() }, n, n)
        for (p in out) {
            val contrast = 1.05f / (CoverWashMath.luminance(p) + 0.05f)
            assertTrue("contrast was $contrast", contrast >= 6f)
        }
    }

    @Test fun aBlackCoverStillHasDepth() {
        val out = CoverWashMath.wash(IntArray(n * n) { 0xFF000000.toInt() }, n, n)
        assertTrue(out.all { CoverWashMath.luminance(it) > 0.005f })
    }

    @Test fun aWhiteMoonDoesNotGreyOutItsSky() {
        // A white disc on a purple sky: its middle still leans purple.
        val px = IntArray(n * n) { i ->
            val dx = i % n - n / 2
            val dy = i / n - n / 2
            if (dx * dx + dy * dy < 24 * 24) 0xFFF4F0FF.toInt() else 0xFF4A2FC0.toInt()
        }
        val mid = CoverWashMath.wash(px, n, n)[n / 2 * n + n / 2]
        val blue = mid and 0xFF
        val green = mid ushr 8 and 0xFF
        assertTrue("blue $blue green $green", blue > green * 1.7f)
    }

    @Test fun aGreyCoverStaysGrey() {
        for (p in CoverWashMath.wash(IntArray(n * n) { if (it % 7 < 3) 0xFF303030.toInt() else 0xFFB0B0B0.toInt() }, n, n)) {
            assertEquals((p ushr 16 and 0xFF).toDouble(), (p and 0xFF).toDouble(), 2.0)
        }
    }

    @Test fun keepsColoursWhereTheyAre() {
        // Red on the left, blue on the right.
        val out = CoverWashMath.wash(IntArray(n * n) { if (it % n < n / 2) 0xFFE02020.toInt() else 0xFF2040E0.toInt() }, n, n)
        val left = out[n / 2 * n]
        val right = out[n / 2 * n + n - 1]
        assertTrue((left ushr 16 and 0xFF) > (left and 0xFF))
        assertTrue((right and 0xFF) > (right ushr 16 and 0xFF))
        assertEquals(n * n, out.size)
    }

    @Test fun oneColourMeltsIntoTheNext() {
        // Green over brown, sky over sand, pink over orange: wherever two colours meet, no line may show. A row is a hundredth of the screen.
        val pairs = listOf(0xFFB6F24A to 0xFF7A3408, 0xFF9BE15D to 0xFFE08A1E, 0xFF6EC6FF to 0xFFE6C15A, 0xFFFF9AA8 to 0xFFFF8A1E, 0xFFFFE000 to 0xFF30B000)
        for ((top, bottom) in pairs) {
            val out = CoverWashMath.wash(IntArray(n * n) { (if (it / n < n / 2) top else bottom).toInt() }, n, n)
            for (y in 1 until n) for (shift in listOf(16, 8, 0)) {
                val step = kotlin.math.abs((out[y * n] ushr shift and 0xFF) - (out[(y - 1) * n] ushr shift and 0xFF))
                assertTrue("a step of $step at row $y between ${top.toString(16)} and ${bottom.toString(16)}", step <= 12)
            }
        }
    }

    @Test fun greenGivesWayToRustGradually() {
        var last = CoverWashMath.rust(0.02f)
        var ratio = 0.02f
        while (ratio < 4f) {
            ratio *= 1.01f
            val now = CoverWashMath.rust(ratio)
            assertTrue("at $ratio: $last to $now", now >= last && now / last < 1.03f)
            last = now
        }
        // Orange turns to rust, real green stays.
        assertTrue(CoverWashMath.rust(0.5f) < 0.24f)
        assertEquals(3f, CoverWashMath.rust(3f), 0.001f)
    }
}
