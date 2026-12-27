package com.anshbhatt.dotmusic.android.ui.kinetic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Widths/heights are what the row measures at font size 1 (so width at size s is unitWidth * s). */
class KineticFitTest {
    private fun row(chars: Int, tier: Tier, heavy: Boolean = false) =
        FitRow(unitWidth = chars * 0.56f, unitHeight = 1.0f, tier = tier, heavy = heavy)

    private fun assertFits(rows: List<FitRow>, w: Float, h: Float, gap: Float = 12f) {
        val sizes = KineticFit.sizes(rows, w, h, gap)
        assertEquals(rows.size, sizes.size)
        rows.zip(sizes).forEach { (r, s) ->
            assertTrue("size must be positive", s > 0f)
            val scale = if (r.tier == Tier.hero) KineticFit.HERO_SCALE else 1f
            assertTrue("row wider than box: ${r.unitWidth * s * scale} > $w", r.unitWidth * s * scale <= w + 0.01f)
        }
        val total = rows.zip(sizes).sumOf { (r, s) -> (r.unitHeight * s).toDouble() }.toFloat() +
            gap * (rows.size - 1)
        assertTrue("card taller than box: $total > $h", total <= h + 0.01f)
    }

    @Test
    fun portraitCardFitsWidthAndHeight() = assertFits(
        listOf(row(4, Tier.small), row(6, Tier.hero), row(14, Tier.main), row(22, Tier.main)), 1000f, 1400f,
    )

    @Test
    fun landscapeCardFitsTheShortHeight() = assertFits(
        listOf(row(4, Tier.small), row(6, Tier.hero), row(14, Tier.main), row(22, Tier.main)), 2200f, 700f,
    )

    @Test
    fun veryLongRowStillFitsTheWidth() = assertFits(listOf(row(60, Tier.main)), 1000f, 1400f)

    @Test
    fun manyRowsShrinkTogetherToFitTheHeight() = assertFits(List(9) { row(10, Tier.main) }, 2200f, 500f)

    @Test
    fun aShortHeroWordIsCappedNotBlownUp() {
        // "I" would fit the width at a giant size; the hero cap is a share of the box's short side.
        val s = KineticFit.sizes(listOf(row(1, Tier.hero)), 1000f, 1400f, 12f).single()
        assertEquals(1000f * KineticFit.CAP_HERO, s, 0.01f)
    }

    @Test
    fun tiersKeepTheirOrderWhenNothingIsTight() {
        val s = KineticFit.sizes(listOf(row(3, Tier.hero), row(3, Tier.main), row(3, Tier.small)), 1000f, 3000f, 12f)
        assertTrue(s[0] > s[1] && s[1] > s[2])
        assertEquals(1000f * KineticFit.CAP_MAIN, s[1], 0.01f)
        assertEquals(1000f * KineticFit.CAP_SMALL, s[2], 0.01f)
    }

    @Test
    fun heavyRowsAreTenPercentSmaller() {
        val plain = KineticFit.sizes(listOf(row(3, Tier.main)), 1000f, 3000f, 12f).single()
        val heavy = KineticFit.sizes(listOf(row(3, Tier.main, heavy = true)), 1000f, 3000f, 12f).single()
        assertEquals(plain * 0.9f, heavy, 0.01f)
    }

    @Test
    fun emptyCardGivesNoSizes() = assertTrue(KineticFit.sizes(emptyList(), 1000f, 1400f, 12f).isEmpty())

    @Test
    fun cameraShiftIsClampedToTheFreeMargin() {
        // Content 800 wide in a 1000 box leaves 100 each side.
        assertEquals(100f, KineticFit.clampShift(250f, content = 800f, box = 1000f), 0.01f)
        assertEquals(-100f, KineticFit.clampShift(-250f, content = 800f, box = 1000f), 0.01f)
        assertEquals(40f, KineticFit.clampShift(40f, content = 800f, box = 1000f), 0.01f)
        assertEquals(0f, KineticFit.clampShift(40f, content = 1200f, box = 1000f), 0.01f)
    }
}
