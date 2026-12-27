package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class OrbitGeometryTest {
    private val gauge = RingGauge(0.14f)

    /** Every hero size from a very small phone to a very large one. */
    private val heroes = (320..480 step 20).flatMap { w -> (480..1000 step 40).map { h -> w.toFloat() to h.toFloat() } }

    // --- the ring as the song

    @Test fun everyPlaceIsFoundAgainAtItsTurn() {
        for (i in 0..100) assertEquals(i / 100f, gauge.placeAt(gauge.turnOf(i / 100f) % 1f), 0.0001f)
    }

    @Test fun theSongRunsClockwiseFromTheLeftEndOverTheTop() {
        assertEquals(0.5f, gauge.placeAt(0f), 0.0001f)
        assertTrue(gauge.placeAt(0.75f) < 0.5f)
        assertTrue(gauge.placeAt(0.25f) > 0.5f)
        val from = RingGauge.pointAt(gauge.turnOf(0f), 100f)
        val to = RingGauge.pointAt(gauge.turnOf(1f), 100f)
        assertTrue(from.x < 0f && from.y > 0f)
        assertEquals(-from.x, to.x, 0.01f)
        assertEquals(from.y, to.y, 0.01f)
    }

    @Test fun inTheOpeningTheNearerEndCounts() {
        // Just left of the bottom is nearer to the start, just right of it to the end.
        assertEquals(0f, gauge.placeAt(0.51f), 0f)
        assertEquals(1f, gauge.placeAt(0.49f), 0f)
    }

    @Test fun aPointKnowsItsTurn() {
        assertEquals(0f, RingGauge.turnAt(0f, -10f), 0.0001f)
        assertEquals(0.25f, RingGauge.turnAt(10f, 0f), 0.0001f)
        assertEquals(0.5f, RingGauge.turnAt(0f, 10f), 0.0001f)
        assertEquals(0.75f, RingGauge.turnAt(-10f, 0f), 0.0001f)
        for (t in listOf(0.02f, 0.3f, 0.5f, 0.68f, 0.97f)) {
            val p = RingGauge.pointAt(t, 60f)
            assertEquals(t, RingGauge.turnAt(p.x, p.y), 0.0001f)
        }
    }

    // --- a finger on the ring

    /** The places a finger passes from one turn to another, clockwise when [to] is larger. */
    private fun RingDrag.go(from: Float, to: Float, steps: Int = 40): List<Float> =
        (1..steps).map { move((((from + (to - from) * it / steps) % 1f) + 1f) % 1f) }

    @Test fun aFingerPullsTheSongAlong() {
        val finger = RingDrag(gauge, gauge.turnOf(0.2f) % 1f)
        val places = finger.go(gauge.turnOf(0.2f), gauge.turnOf(0.7f))
        assertTrue(places.zipWithNext().all { (a, b) -> b > a })
        assertEquals(0.7f, places.last(), 0.001f)
    }

    @Test fun goingOnPastTheEndStaysAtTheEnd() {
        val end = gauge.turnOf(1f)
        val finger = RingDrag(gauge, gauge.turnOf(0.9f) % 1f)
        finger.go(gauge.turnOf(0.9f), end)
        // Through the opening, over the start and on to a third of the song.
        val beyond = finger.go(end, gauge.turnOf(0.35f) + 1f)
        assertTrue(beyond.all { it == 1f })
        // It moves again only once the finger is back where it left the ring.
        val back = finger.go(gauge.turnOf(0.35f) + 1f, gauge.turnOf(0.8f), steps = 80)
        assertEquals(0.8f, back.last(), 0.001f)
        assertTrue(back.zipWithNext().all { (a, b) -> b <= a })
    }

    @Test fun goingBackPastTheStartStaysAtTheStart() {
        val finger = RingDrag(gauge, gauge.turnOf(0.1f) % 1f)
        finger.go(gauge.turnOf(0.1f), gauge.turnOf(0f))
        val beyond = finger.go(gauge.turnOf(0f), gauge.turnOf(0.7f) - 1f)
        assertTrue(beyond.all { it == 0f })
        val back = finger.go(gauge.turnOf(0.7f) - 1f, gauge.turnOf(0.3f), steps = 80)
        assertEquals(0.3f, back.last(), 0.001f)
    }

    @Test fun aQuickFingerCannotJumpAcrossTheOpening() {
        val finger = RingDrag(gauge, gauge.turnOf(0.97f) % 1f)
        // From just before the end to just after the start in one step.
        assertEquals(1f, finger.move(gauge.turnOf(0.03f) % 1f), 0f)
        assertEquals(1f, finger.move(gauge.turnOf(0.10f) % 1f), 0f)
        assertEquals(0.95f, finger.move(gauge.turnOf(0.95f) % 1f), 0.001f)
    }

    @Test fun aTouchBesideAnEndStartsAtThatEnd() {
        assertEquals(0f, RingDrag(gauge, gauge.start - 0.02f).place, 0f)
        assertEquals(1f, RingDrag(gauge, gauge.turnOf(1f) % 1f + 0.02f).place, 0f)
    }

    // --- sizes

    @Test fun theRingIsTakenHoldOfOnlyNearItsLine() {
        val s = OrbitSizes(178f)
        for (place in listOf(0f, 0.3f, 0.5f, 1f)) {
            val p = RingGauge.pointAt(s.gauge.turnOf(place), s.ring)
            assertTrue(s.onRing(p))
            assertTrue(s.onRing(p * ((s.ring + 20f) / s.ring)))
            assertFalse(s.onRing(p * ((s.ring - 30f) / s.ring)))
        }
        // Around the buttons a finger that just misses one must not jump to an end of the song.
        for (b in listOf(s.previousAt, s.playAt, s.nextAt)) for (d in listOf(-34f, 34f)) {
            assertFalse(s.onRing(Offset(b.x + d * 0.8f, b.y)))
            assertFalse(s.onRing(Offset(b.x, b.y + d)))
        }
    }

    @Test fun theDotsRunFromEndToEndEvenly() {
        val s = OrbitSizes(178f)
        val dots = s.dots(7f)
        assertEquals(0f, (dots.first() - RingGauge.pointAt(s.gauge.turnOf(0f), s.ring)).getDistance(), 0.01f)
        assertEquals(0f, (dots.last() - RingGauge.pointAt(s.gauge.turnOf(1f), s.ring)).getDistance(), 0.01f)
        val gaps = dots.zipWithNext { a, b -> (b - a).getDistance() }
        assertTrue(gaps.all { it in 6.8f..7.2f })
        assertTrue(gaps.max() - gaps.min() < 0.01f)
    }

    @Test fun theButtonsAndTheRingKeepClearOfEachOther() {
        for (ring in 72..210) {
            val s = OrbitSizes(ring.toFloat())
            assertTrue(s.play >= 56f && s.step >= 44f)
            assertEquals((s.play + s.step) / 2f + OrbitSizes.CLEAR, (s.nextAt - s.playAt).getDistance(), 0.02f)
            assertEquals(-s.previousAt.x, s.nextAt.x, 0.01f)
            val end = RingGauge.pointAt(s.gauge.turnOf(1f), s.ring)
            assertTrue((end - s.nextAt).getDistance() >= s.step / 2f + OrbitSizes.KNOB)
            // A time of five figures beside a side button.
            assertTrue(s.timeX(40f) - 20f >= s.nextAt.x + s.step / 2f + 7.9f)
        }
    }

    @Test fun theCoverBendsRoundTheButtonsWithAnEvenGap() {
        for (ring in 72..210) {
            val s = OrbitSizes(ring.toFloat())
            val outline = s.coverOutline()
            // One closed line.
            outline.indices.forEach { i ->
                val next = outline[(i + 1) % outline.size]
                assertEquals("arc $i of ring $ring", 0f, (outline[i].pointAt(1f) - next.pointAt(0f)).getDistance(), 0.05f)
            }
            val points = outline.flatMap { arc -> (0..60).map { arc.pointAt(it / 60f) } }
            assertTrue("ring $ring", points.all { it.getDistance() <= s.cover + 0.02f })
            // Its left side is the mirror of the right one.
            assertEquals("ring $ring", -points.minOf { it.x }, points.maxOf { it.x }, 0.05f)
            assertEquals("ring $ring", -s.cover, points.minOf { it.y }, 0.05f)
            for ((at, size) in listOf(s.previousAt to s.step, s.playAt to s.play, s.nextAt to s.step)) {
                val gaps = points.map { hypot(it.x - at.x, it.y - at.y) - size / 2f }
                assertEquals(OrbitSizes.CLEAR, gaps.min(), 0.02f)
                // A good part of the edge follows the button.
                assertTrue(gaps.count { abs(it - OrbitSizes.CLEAR) < 0.05f } > 30)
            }
        }
    }

    // --- in the player

    @Test fun everythingFitsOnEveryPhone() {
        for ((w, h) in heroes) for (words in listOf(58f, 76f)) {
            val plan = OrbitPlan(w, h, words)
            val s = plan.sizes
            val at = "$w x $h, words $words"
            assertTrue(at, s.reach * 2f <= w)
            assertTrue(at, plan.middle - s.reach >= 0f)
            val title = plan.middle + s.down + plan.overWords
            assertTrue(at, plan.overWords >= 8f)
            assertTrue(at, plan.row)
            val row = title + words + plan.overRow
            val bottom = row + OrbitPlan.ROW + if (plan.upNext) plan.overNext + OrbitPlan.NEXT else 0f
            assertTrue(at, bottom <= h - 8f + 0.01f)
            // The round buttons in the top corners.
            for (x in listOf(-(w / 2f - 36f), w / 2f - 36f, w / 2f - 88f)) {
                assertTrue(at, hypot(x, plan.middle - 36f) >= s.reach + 22f + 5f)
            }
        }
    }

    @Test fun theRingIsBigAndTheNextSongIsTheFirstToGo() {
        val tall = OrbitPlan(395f, 816f, 58f)
        assertTrue(tall.upNext)
        assertTrue(tall.sizes.reach * 2f >= 365f)
        val small = OrbitPlan(344f, 542f, 58f)
        assertFalse(small.upNext)
        assertTrue(small.sizes.reach * 2f >= 280f)
    }

    @Test fun whereAnotherAppSharesTheScreenTheRowGivesWay() {
        for ((w, least) in listOf(344f to 270, 395f to 260)) for (h in least..470 step 10) {
            val plan = OrbitPlan(w, h.toFloat(), 58f)
            val title = plan.middle + plan.sizes.down + plan.overWords
            val bottom = title + 58f + if (plan.row) plan.overRow + OrbitPlan.ROW else 0f
            assertTrue("$w x $h", bottom <= h)
            assertFalse("$w x $h", plan.upNext)
        }
        assertFalse(OrbitPlan(395f, 300f, 58f).row)
        assertTrue(OrbitPlan(395f, 342f, 58f).row)
    }

    @Test fun heldSidewaysItFitsUnderTheRoundButtons() {
        for ((w, h) in listOf(409f to 399f, 283f to 348f, 340f to 360f)) {
            val s = OrbitSizes.fitting(w, h - 8f)
            assertTrue("$w x $h", s.lowestTop(w) + s.down <= h - 8f)
            assertTrue("$w x $h", s.reach * 2f <= w)
        }
    }
}
