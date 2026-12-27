package com.anshbhatt.dotmusic.android.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class PileGeometryTest {
    private val heroes = (320..480 step 20).flatMap { w -> (480..1000 step 40).map { h -> w.toFloat() to h.toFloat() } }
    private val piles = listOf("big" to Pile.Big, "small" to Pile.Small)

    /** Where a point of a card (from the middle of its bottom edge, up is negative) comes to lie at a place in the pile. */
    private fun Pile.lies(x: Float, y: Float, place: Float, width: Float): Pair<Float, Float> {
        val a = Math.toRadians(angle(place).toDouble())
        val s = size(place)
        return Pair(
            (s * (x * cos(a) - y * sin(a))).toFloat() + shift(place) * width,
            (s * (x * sin(a) + y * cos(a))).toFloat() - lift(place) * width,
        )
    }

    // --- the cards

    @Test fun theFrontCardLiesFlat() {
        for ((name, pile) in piles) {
            assertEquals(name, 0f, pile.shift(0f), 0f)
            assertEquals(name, 0f, pile.lift(0f), 0f)
            assertEquals(name, 0f, pile.angle(0f), 0f)
            assertEquals(name, 1f, pile.size(0f), 0f)
            assertEquals(name, 0f, pile.shade(0f), 0f)
        }
        assertEquals(1f, Pile.alpha(0f), 0f)
    }

    @Test fun eachCardBehindIsFurtherOutTurnedMoreAndNoBigger() {
        for ((name, pile) in piles) for (place in 1..Pile.BEHIND) {
            val here = place.toFloat()
            val before = here - 1f
            assertTrue(name, pile.shift(here) > pile.shift(before))
            assertTrue(name, pile.angle(here) > pile.angle(before))
            assertTrue(name, pile.size(here) <= pile.size(before))
            assertTrue(name, pile.shade(here) > pile.shade(before))
        }
    }

    @Test fun halfwayBetweenTwoPlacesIsHalfwayBetweenThem() {
        for ((name, pile) in piles) for (i in 0 until Pile.BEHIND) {
            assertEquals(name, (pile.shift(i.toFloat()) + pile.shift(i + 1f)) / 2f, pile.shift(i + 0.5f), 0.0001f)
            assertEquals(name, (pile.angle(i.toFloat()) + pile.angle(i + 1f)) / 2f, pile.angle(i + 0.5f), 0.0001f)
        }
    }

    @Test fun aCardLeavesToTheLeftAndIsGoneAtTheEnd() {
        for ((name, pile) in piles) {
            assertTrue(name, pile.shift(-0.5f) < 0f)
            assertTrue(name, pile.angle(-0.5f) < 0f)
        }
        assertEquals(1f, Pile.alpha(-0.99f), 0f)
        assertEquals(0f, Pile.alpha(-1f), 0f)
        // Its middle has gone further than the card is wide.
        assertTrue(Pile.travel(280f, 350f) > 280f)
    }

    @Test fun onlyThreeCardsShowBehindAndTheFourthFadesIn() {
        assertEquals(1f, Pile.alpha(3f), 0f)
        assertEquals(0.5f, Pile.alpha(3.5f), 0.0001f)
        assertEquals(0f, Pile.alpha(4f), 0f)
    }

    @Test fun aShutFanIsHiddenBehindTheFrontCard() {
        for ((name, pile) in piles) {
            for (place in 1..3) {
                assertEquals(name, 0f, pile.shift(place.toFloat(), fan = 0f), 0f)
                assertEquals(name, 0f, pile.angle(place.toFloat(), fan = 0f), 0f)
                assertEquals(name, 0f, pile.lift(place.toFloat(), fan = 0f), 0f)
            }
            // A card that is leaving doesn't care about the fan.
            assertEquals(name, pile.shift(-0.4f), pile.shift(-0.4f, fan = 0f), 0f)
        }
    }

    @Test fun theCardsBehindEndWhereTheFrontOneDoes() {
        val r = Pile.CORNER
        for ((name, pile) in piles) for (w in if (pile === Pile.Big) listOf(300f, 340f, 370f, 440f) else listOf(200f, 240f, 280f, 320f)) for (place in 1..3) {
            // The lowest point is on the round bottom right corner.
            val low = pile.lies(w / 2f - r, -r, place.toFloat(), w).second + pile.size(place.toFloat()) * r
            assertTrue("card $place of a $name pile $w wide ends at $low", low in -3f..8f)
        }
    }

    @Test fun theFanReachesAsFarAsItsCards() {
        val (w, h) = 280f to 350f
        val r = Pile.CORNER
        for ((name, pile) in piles) {
            val out = (1..3).maxOf { pile.lies(w / 2f - r, -(h - r), it.toFloat(), w).first + pile.size(it.toFloat()) * r }
            assertEquals(name, out - w / 2f, pile.reach(w, h), 0.01f)
        }
    }

    // --- the notch

    @Test fun theButtonsSitInTheNotch() {
        for (w in 190..400) {
            val n = PileNotch(w.toFloat())
            assertTrue(n.play >= 56f && n.step >= 44f)
            assertEquals(n.play + 2 * PileNotch.GAP, n.height, 0f)
            // The card keeps its round corners on either side.
            assertTrue("$w", w / 2f - n.half >= Pile.CORNER + 5f)
            // An icon (half as wide as its box of 28 or 32) has the same room on both sides, and enough of it.
            val glyph = if (n.step >= 48f) 8f else 7f
            val inner = n.stepX - glyph - n.play / 2f
            val outer = n.half - n.stepX - glyph
            assertEquals(inner, outer, 0.01f)
            assertTrue("$w: $inner", inner >= 9f)
        }
    }

    // --- in the player

    @Test fun theBigPileFillsTheTopOfTheScreenAndEverythingElseFitsUnderIt() {
        for ((w, h) in heroes) for (words in listOf(58f, 76f)) for (roof in listOf(24f, 52f)) {
            val at = "$w x $h, words $words, roof $roof"
            if (StackPlan.tooLow(h, words, roof)) {
                assertTrue(at, h < 540f)
                continue
            }
            val plan = StackPlan(w, h, words)
            val p = plan.pile
            assertTrue(at, p.big)
            // From corner to corner: what the front card leaves of the width is its fan, and that goes on over the edge.
            assertEquals(at, 0f, p.left, 0f)
            assertEquals(at, 0f, p.top, 0f)
            assertEquals(at, w, p.width + p.fan, 0.01f)
            assertTrue(at, Pile.Big.reach(p.width + p.over, p.height + p.over) > p.fan)
            // Some of the cover shows between the round buttons and those in the notch.
            assertTrue(at, p.height - p.notch().height - (roof + 64f) >= 55f)
            val bottom = p.bottom + plan.overWords + words + plan.overLine + StackPlan.LINE + plan.overRow + StackPlan.ROW
            assertTrue(at, bottom <= h - 5.9f)
            assertTrue(at, minOf(plan.overWords - 10f, plan.overLine, plan.overRow - 6f) >= 0f)
        }
    }

    @Test fun theNotchOfTheBigPileIsInTheMiddleOfTheScreen() {
        for ((w, h) in heroes) {
            val p = StackPlan(w, h, 58f).pile
            val n = p.notch()
            assertEquals("$w", w / 2f, p.middle, 0.01f)
            // The front card keeps a foot on its right, further from the notch than its round corner.
            assertTrue("$w", p.width - (p.middle + n.half) >= 23.9f)
            assertTrue("$w", n.play >= 56f && n.step >= 44f)
            val inner = n.stepX - (if (n.step >= 48f) 8f else 7f) - n.play / 2f
            assertTrue("$w: $inner", inner >= 9f)
        }
    }

    @Test fun thePileUsesTheWidthOfAPhone() {
        val p = StackPlan(411f, 822f, 58f).pile
        assertEquals("its side is between the two round buttons", 411f - 70f, p.width, 0.01f)
        assertTrue(p.height > p.width * 1.4f)
    }

    @Test fun inALowSpaceThePileIsAboveTheLine() {
        val sideways = listOf(409f to 399f, 283f to 348f, 340f to 360f)
        val shared = listOf(344f, 395f).flatMap { w -> (260..430 step 10).map { h -> w to h.toFloat() } }
        for ((w, h) in shared) assertTrue("$w x $h", StackPlan.tooLow(h, 58f, 24f))
        for ((w, h) in sideways + shared) {
            val p = StackPlan.low(w, h)
            assertTrue("$w x $h", p.top >= 68f)
            assertTrue("$w x $h", p.bottom <= h - StackPlan.LINE_BESIDE - 8f - 6f)
            assertEquals("$w x $h", p.left, w - (p.left + p.width + p.fan), 0.01f)
            // Room for the three buttons, and for some of the cover above them.
            assertTrue("$w x $h", p.width >= 192f)
            assertTrue("$w x $h", p.height >= PileNotch(p.width).height + 50f)
            // Nothing of the cards behind shows over it, also while they move up.
            for (step in 1..12) {
                val r = Pile.CORNER
                val top = p.cards.lies(-(p.width / 2f - r), -(p.height - r), step / 4f, p.width).second - p.cards.size(step / 4f) * r
                assertTrue("$w x $h: ${-p.height - top}", top >= -p.height - 1f)
            }
        }
    }
}
