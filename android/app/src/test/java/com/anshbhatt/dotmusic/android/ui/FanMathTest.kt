package com.anshbhatt.dotmusic.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FanMathTest {
    private val min = 40f

    @Test
    fun straightUpPicksFirst() = assertEquals(0, FanMath.pick(0f, -100f, min))

    @Test
    fun sixtyDegreesPicksSecond() = assertEquals(1, FanMath.pick(50f, -86.6f, min))

    @Test
    fun thirtyDegreesPicksThird() = assertEquals(2, FanMath.pick(86.6f, -50f, min))

    @Test
    fun straightRightPicksLast() = assertEquals(3, FanMath.pick(100f, 0f, min))

    @Test
    fun slightlyBelowRightStillPicksLast() = assertEquals(3, FanMath.pick(100f, 20f, min))

    @Test
    fun slightlyLeftOfUpStillPicksFirst() = assertEquals(0, FanMath.pick(-20f, -100f, min))

    @Test
    fun tooCloseToCentrePicksNothing() = assertNull(FanMath.pick(10f, -20f, min))

    @Test
    fun downLeftPicksNothing() = assertNull(FanMath.pick(-60f, 60f, min))
}
