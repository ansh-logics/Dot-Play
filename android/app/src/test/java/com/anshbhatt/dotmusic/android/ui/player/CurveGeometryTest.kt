package com.anshbhatt.dotmusic.android.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class CurveGeometryTest {
    private val s = listOf(
        Cubic(0.92f, 0f, 1.03f, 0.28f, 0.78f, 0.48f, 0.88f, 0.74f),
        Cubic(0.88f, 0.74f, 0.94f, 0.88f, 0.98f, 0.96f, 0.92f, 1f),
    )
    private val curve = sampleCurve(s, 400f, 560f)

    @Test fun startsAndEndsWhereItsPiecesDo() {
        assertEquals(368f, curve.pointAt(0f).x, 0.01f)
        assertEquals(0f, curve.pointAt(0f).y, 0.01f)
        assertEquals(368f, curve.pointAt(1f).x, 0.01f)
        assertEquals(560f, curve.pointAt(1f).y, 0.01f)
    }

    @Test fun sharesOfLengthOnlyGrow() {
        for (i in 1 until curve.size) assertTrue(curve.at[i] >= curve.at[i - 1])
        assertEquals(0f, curve.at.first(), 0f)
        assertEquals(1f, curve.at.last(), 0f)
        assertTrue(curve.length > 560f)
    }

    @Test fun aFingerOnTheCurveFindsItsPlaceAgain() {
        for (f in listOf(0f, 0.13f, 0.4f, 0.5f, 0.77f, 1f)) {
            val p = curve.pointAt(f)
            assertEquals(f, curve.fractionNear(p.x, p.y), 0.002f)
            assertEquals(0f, curve.distanceTo(p.x, p.y), 0.05f)
        }
    }

    @Test fun aFingerBesideTheCurveUsesTheNearestPlace() {
        val p = curve.pointAt(0.5f)
        assertEquals(0.5f, curve.fractionNear(p.x + 14f, p.y), 0.03f)
    }

    @Test fun fractionsOutsideTheSongStopAtItsEnds() {
        assertEquals(curve.pointAt(0f), curve.pointAt(-3f))
        assertEquals(curve.pointAt(1f), curve.pointAt(7f))
    }

    @Test fun aBendKeepsTheButtonClear() {
        val dip = curve.leftmost(minY = 120f)
        val bite = Bite(dip.x + 20f, dip.y, 46f)
        val bent = curve.bentAround(listOf(bite), 26f)
        for (i in 0 until bent.size) {
            assertTrue(hypot(bent.xs[i] - bite.x, bent.ys[i] - bite.y) >= 46f - 0.01f)
        }
        // Far from the button nothing moves.
        assertEquals(curve.xs[0], bent.xs[0], 0f)
        assertEquals(curve.ys[0], bent.ys[0], 0f)
    }

    @Test fun aParallelCurveKeepsItsDistance() {
        val line = sampleCurve(listOf(Cubic(0.5f, 0f, 0.5f, 0.33f, 0.5f, 0.66f, 0.5f, 1f)), 100f, 300f)
        val right = line.parallel(12f)
        assertEquals(62f, right.pointAt(0.5f).x, 0.01f)
        val flat = sampleCurve(listOf(Cubic(0f, 0.5f, 0.33f, 0.5f, 0.66f, 0.5f, 1f, 0.5f)), 100f, 100f)
        assertEquals(38f, flat.parallel(12f).pointAt(0.5f).y, 0.01f)
    }

    @Test fun smoothMaxIsNeverBelowTheLargerOne() {
        for (a in listOf(0f, 10f, 40f, 46f, 60f, 90f)) assertTrue(smoothMax(a, 46f, 26f) >= maxOf(a, 46f) - 0.001f)
        assertEquals(90f, smoothMax(90f, 46f, 26f), 0f)
    }
}
