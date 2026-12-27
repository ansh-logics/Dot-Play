package com.anshbhatt.dotmusic.android.widget

import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetPlacesTest {
    private val upright = Place(372f, 212f)
    private val onItsSide = Place(480f, 130f)

    @Test fun uprightOnlyTheUprightPictureIsDrawn() {
        assertEquals(listOf(upright), heldNow(listOf(upright, onItsSide), landscape = false))
        assertEquals(listOf(upright), heldNow(listOf(onItsSide, upright), landscape = false))
    }

    @Test fun onItsSideBothAreAsMostHomeScreensStayUpright() {
        assertEquals(listOf(upright, onItsSide), heldNow(listOf(upright, onItsSide), landscape = true))
    }

    @Test fun whenItCannotTellItDrawsAll() {
        val three = listOf(upright, onItsSide, Place(300f, 180f))
        assertEquals(three, heldNow(three, landscape = false))
        val odd = listOf(Place(100f, 100f), Place(200f, 200f))
        assertEquals(odd, heldNow(odd, landscape = false))
        assertEquals(listOf(upright), heldNow(listOf(upright), landscape = true))
    }

    @Test fun sizesOfNothingAreIgnored() {
        assertEquals(listOf(upright), places(listOf(Place(0f, 0f), upright, upright, Place(372f, 0f)), density = 2f))
        assertTrue(places(listOf(Place(0f, 0f)), density = 2f).isEmpty())
        assertEquals(8, places(List(20) { Place(100f + it, 100f) }, density = 2f).size)
    }

    @Test fun sizesAreWholePixels() {
        for (density in listOf(1f, 1.5f, 2f, 2.55f, 2.625f, 2.822f, 3f, 3.5f)) for (dp in listOf(57f, 82f, 149.7f, 150f, 177.3f, 372f)) {
            val (w, h) = places(listOf(Place(dp, 100f)), density).single()
            assertEquals((w * density).roundToInt() / density, w, 0f)
            assertEquals((h * density).roundToInt() / density, h, 0f)
            assertEquals(dp, w, 0.51f / density)
        }
    }

    @Test fun picturesStayWithinTheirShareOfMemory() {
        assertEquals(1f, shrinkTo(1_000_000.0, 2_600_000), 0f)
        val by = shrinkTo(10_400_000.0, 2_600_000)
        assertEquals(0.5f, by, 0.001f)
        assertTrue(10_400_000.0 * by * by <= 2_600_001.0)
    }
}
