package com.anshbhatt.dotmusic.android.ui.skins

import org.junit.Assert.assertEquals
import org.junit.Test

class WheelMathTest {
    // Screen coordinates: x right, y DOWN. Angle 0 = right, 90 = down (clockwise positive).
    @Test
    fun angleOfPoints() {
        assertEquals(0f, WheelMath.angle(10f, 0f), 0.01f)
        assertEquals(90f, WheelMath.angle(0f, 10f), 0.01f)
        assertEquals(180f, WheelMath.angle(-10f, 0f), 0.01f)
        assertEquals(270f, WheelMath.angle(0f, -10f), 0.01f)
    }

    @Test
    fun clockwiseDeltaIsPositive() = assertEquals(20f, WheelMath.delta(10f, 30f), 0.01f)

    @Test
    fun counterClockwiseDeltaIsNegative() = assertEquals(-20f, WheelMath.delta(30f, 10f), 0.01f)

    @Test
    fun deltaWrapsAcrossZero() {
        assertEquals(20f, WheelMath.delta(350f, 10f), 0.01f)
        assertEquals(-20f, WheelMath.delta(10f, 350f), 0.01f)
    }

    @Test
    fun detentsCountWholeStepsAndKeepTheRemainder() {
        val r = WheelMath.detents(accumulated = 5f, delta = 40f, step = 15f)
        assertEquals(3, r.first)          // 45 degrees = 3 clicks
        assertEquals(0f, r.second, 0.01f) // nothing left over
        val back = WheelMath.detents(accumulated = 0f, delta = -20f, step = 15f)
        assertEquals(-1, back.first)
        assertEquals(-5f, back.second, 0.01f)
    }

    @Test
    fun ringHitTest() {
        // Ring between 40% and 100% of the radius; the centre button inside 40%.
        assertEquals(WheelZone.CENTER, WheelMath.zone(0f, 0f, radius = 100f))
        assertEquals(WheelZone.CENTER, WheelMath.zone(30f, 0f, radius = 100f))
        assertEquals(WheelZone.RIGHT, WheelMath.zone(70f, 5f, radius = 100f))
        assertEquals(WheelZone.LEFT, WheelMath.zone(-70f, 5f, radius = 100f))
        assertEquals(WheelZone.TOP, WheelMath.zone(5f, -70f, radius = 100f))
        assertEquals(WheelZone.BOTTOM, WheelMath.zone(5f, 70f, radius = 100f))
        assertEquals(WheelZone.OUTSIDE, WheelMath.zone(120f, 0f, radius = 100f))
    }
}
