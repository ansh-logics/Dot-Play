package com.anshbhatt.dotmusic.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DotLoaderMathTest {

    @Test
    fun ringOrderRunsClockwiseFromTopLeft() {
        // 3x3 grid cells are numbered row by row: 0 1 2 / 3 4 5 / 6 7 8.
        assertEquals(listOf(0, 1, 2, 5, 8, 7, 6, 3), DotLoaderMath.RING)
    }

    @Test
    fun headCellIsFullyLit() {
        // phase 0 puts the head on ring position 0 (cell 0); phase 3.5 on ring position 3 (cell 5).
        assertEquals(1f, DotLoaderMath.alpha(cell = 0, phase = 0f), 0.0001f)
        assertEquals(1f, DotLoaderMath.alpha(cell = 5, phase = 3.5f), 0.0001f)
    }

    @Test
    fun trailFadesBehindTheHead() {
        // Head at ring position 3 (cell 5): one step behind is cell 2, two steps is cell 1.
        assertEquals(0.78f, DotLoaderMath.alpha(cell = 2, phase = 3f), 0.0001f)
        assertEquals(0.56f, DotLoaderMath.alpha(cell = 1, phase = 3f), 0.0001f)
        assertEquals(0.34f, DotLoaderMath.alpha(cell = 0, phase = 3f), 0.0001f)
    }

    @Test
    fun farCellsRestAtTheFloor() {
        // Head at ring position 3: cell 8 (ring position 4) is 7 steps behind, so it rests dim.
        assertEquals(DotLoaderMath.FLOOR, DotLoaderMath.alpha(cell = 8, phase = 3f), 0.0001f)
    }

    @Test
    fun phaseWrapsAroundTheRing() {
        // phase 8 is a full lap, the same as phase 0; phase 9 is the same as phase 1.
        assertEquals(1f, DotLoaderMath.alpha(cell = 0, phase = 8f), 0.0001f)
        assertEquals(1f, DotLoaderMath.alpha(cell = 1, phase = 9f), 0.0001f)
        // Head on cell 0 (ring position 0): one step behind wraps to cell 3 (ring position 7).
        assertEquals(0.78f, DotLoaderMath.alpha(cell = 3, phase = 0f), 0.0001f)
    }

    @Test
    fun centreCellStaysDim() {
        assertEquals(DotLoaderMath.CENTRE, DotLoaderMath.alpha(cell = 4, phase = 0f), 0.0001f)
        assertEquals(DotLoaderMath.CENTRE, DotLoaderMath.alpha(cell = 4, phase = 5.2f), 0.0001f)
    }
}
