package com.anshbhatt.dotmusic.android.widget

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every widget in every size a launcher could think of. */
class WidgetLayoutTest {
    private class Case(val name: String, val w: Float, val h: Float, val contents: Contents, val layout: WidgetLayout)

    /** Tells about everything that is wrong, not only the first. */
    private fun all(check: Case.() -> Unit) {
        val wrong = cases.mapNotNull { case ->
            try {
                case.check()
                null
            } catch (e: AssertionError) {
                e.message
            }
        }
        assertTrue("${wrong.size} are wrong:\n${wrong.take(40).joinToString("\n")}", wrong.isEmpty())
    }

    private fun Box.holds(b: Box) =
        b.left >= left - 0.01f && b.top >= top - 0.01f && b.right <= right + 0.01f && b.bottom <= bottom + 0.01f

    private fun Box.meets(b: Box) = left < b.right - 0.01f && b.left < right - 0.01f && top < b.bottom - 0.01f && b.top < bottom - 0.01f

    /** How far away from the box a point is; 0 inside it. */
    private fun Box.from(x: Float, y: Float) = hypot(max(max(left - x, x - right), 0f), max(max(top - y, y - bottom), 0f))

    /** How far inside the ground's outline a point is; below zero it is outside. */
    private fun Ground.depth(x: Float, y: Float): Float {
        val r = min(corner, min(box.width, box.height) / 2f)
        val dx = max(box.left + r - x, x - (box.right - r))
        val dy = max(box.top + r - y, y - (box.bottom - r))
        val toSide = min(min(x - box.left, box.right - x), min(y - box.top, box.bottom - y))
        return if (dx > 0f && dy > 0f) r - hypot(dx, dy) else toSide
    }

    @Test fun everythingIsInsideTheWidget() = all {
        assertTrue("$name ground", Box(0f, 0f, w, h).holds(layout.ground.box))
        layout.areas.forEach { assertTrue("$name ${it.tap} ${it.box}", layout.ground.box.holds(it.box)) }
        layout.texts.forEach { assertTrue("$name text ${it.box}", layout.ground.box.holds(it.box) && it.box.width > 0f && it.box.height > 0f) }
        layout.wave?.let { assertTrue("$name wave", layout.ground.box.holds(it)) }
        layout.buttons.forEach { assertTrue("$name ${it.tap} hangs out", it.bare || layout.ground.depth(it.x, it.y) >= it.radius + 1.5f) }
    }

    @Test fun buttonsAreLargeEnoughAndNeverOnTopOfEachOther() = all {
        val areas = layout.areas.filter { it.tap != Tap.OPEN }
        areas.forEach { assertTrue("$name ${it.tap} ${it.box}", it.box.width >= TOUCH - 0.01f && it.box.height >= TOUCH - 0.01f) }
        for (i in areas.indices) for (j in i + 1 until areas.size) {
            assertTrue("$name ${areas[i]} on ${areas[j]}", !areas[i].box.meets(areas[j].box))
        }
        val discs = layout.buttons.filter { !it.bare }
        for (i in discs.indices) for (j in i + 1 until discs.size) {
            assertTrue("$name discs touch", hypot(discs[i].x - discs[j].x, discs[i].y - discs[j].y) >= discs[i].radius + discs[j].radius + 2.5f)
        }
    }

    @Test fun whatIsDrawnAsAButtonIsOne() = all {
        if (contents.song) {
            layout.buttons.forEach { knob -> assertEquals(name, knob.tap, layout.areas.last { it.box.from(knob.x, knob.y) == 0f }.tap) }
        }
    }

    @Test fun withoutASongEveryTapOpensTheApp() = all {
        if (!contents.song) {
            assertEquals(name, listOf(Area(Tap.OPEN, layout.ground.box)), layout.areas)
            assertTrue(name, layout.buttons.none { it.tap == Tap.PREVIOUS || it.tap == Tap.NEXT })
        }
    }

    @Test fun dotsStayClearOfTheEdge() = all {
        val dots = layout.dots ?: return@all
        // On a Curve one row high the button leaves room for only two or three above and below it.
        val least = if (layout.cover is CoverShape.Cut && h < 84f) 4 else 8
        assertTrue("$name has ${dots.size} dots", dots.size >= least)
        for (i in 0 until dots.size) {
            val depth = layout.ground.depth(dots.xs[i], dots.ys[i])
            assertTrue("$name dot $i is $depth inside", depth >= dots.lit + 2f)
        }
    }

    @Test fun dotsStayClearOfButtonsAndEachOther() = all {
        val dots = layout.dots ?: return@all
        for (i in 0 until dots.size) {
            for (knob in layout.buttons) if (!knob.bare) {
                val space = hypot(dots.xs[i] - knob.x, dots.ys[i] - knob.y) - knob.radius - dots.lit
                assertTrue("$name dot $i is $space from ${knob.tap}", space >= 1.5f)
            }
            if (i > 0) assertTrue("$name dots $i touch", hypot(dots.xs[i] - dots.xs[i - 1], dots.ys[i] - dots.ys[i - 1]) >= dots.lit * 2f + 0.8f)
        }
    }

    @Test fun wordsStayClearOfButtonsAndDots() = all {
        for (box in layout.texts.map { it.box }) {
            for (knob in layout.buttons) {
                // A bare button is only its sign, about 26 wide.
                val space = box.from(knob.x, knob.y) - if (knob.bare) 13f else knob.radius
                assertTrue("$name $box is $space from ${knob.tap}", space >= 3f)
            }
            val dots = layout.dots?.takeIf { layout.wave == null } ?: continue
            for (i in 0 until dots.size) {
                val space = box.from(dots.xs[i], dots.ys[i]) - dots.lit
                assertTrue("$name $box is $space from dot $i", space >= 3f)
            }
        }
        val texts = layout.texts
        for (i in texts.indices) for (j in i + 1 until texts.size) assertTrue("$name texts", !texts[i].box.meets(texts[j].box))
    }

    @Test fun theUsualSizesHaveAllTheirButtons() {
        fun taps(kind: WidgetKind, w: Float, h: Float) = widgetLayout(kind, w, h).areas.map { it.tap }.toSet()
        val all = Tap.entries.toSet()
        assertEquals(setOf(Tap.TOGGLE), taps(WidgetKind.DOT, 82f, 100f))
        assertEquals(all, taps(WidgetKind.PILL, 372f, 100f))
        assertEquals(all, taps(WidgetKind.PILL, 354f, 78f))
        assertEquals(setOf(Tap.TOGGLE), taps(WidgetKind.MATRIX, 177f, 212f))
        assertEquals(all, taps(WidgetKind.ORBIT, 177f, 212f))
        assertEquals(all, taps(WidgetKind.ORBIT, 172f, 172f))
        assertEquals(all, taps(WidgetKind.CURVE, 372f, 212f))
        assertEquals(all, taps(WidgetKind.CURVE, 354f, 172f))
        assertEquals(setOf(Tap.OPEN, Tap.TOGGLE), taps(WidgetKind.LYRICS, 372f, 212f))
    }

    @Test fun squareWidgetsStaySquareInTallCells() {
        for (kind in listOf(WidgetKind.DOT, WidgetKind.MATRIX, WidgetKind.ORBIT)) {
            val box = widgetLayout(kind, 177f, 212f).ground.box
            assertEquals(box.width, box.height, 0.01f)
            assertEquals(17.5f, box.top, 0.01f)
        }
    }

    @Test fun theMatrixIsEvenAndHasAMiddle() {
        for (w in 120..1500 step 7) for (h in listOf(120, 263, 465, 556, 1000)) {
            val g = matrixGrid(w, h, 2.625f)
            assertEquals(1, g.columns % 2)
            assertEquals(1, g.rows % 2)
            assertTrue("$w x $h $g", g.left >= 0 && g.top >= 0)
            assertTrue("left and right", w - 2 * g.left - g.columns * g.pitch in 0..1)
            assertTrue("top and bottom", h - 2 * g.top - g.rows * g.pitch in 0..1)
        }
        assertEquals("as on the back of a Nothing Phone", 25, matrixGrid(465, 465, 2.625f).columns)
        assertEquals(25, matrixGrid(452, 452, 2.625f).columns)
    }

    private companion object {
        val widths = listOf(57f, 66f, 78f, 82f, 92f, 100f, 110f, 124f, 138f, 150f, 166f, 177f, 200f, 230f, 250f, 276f, 320f, 354f, 372f, 420f, 480f, 600f)
        val heights = listOf(57f, 66f, 72f, 78f, 84f, 90f, 100f, 110f, 120f, 128f, 142f, 150f, 172f, 190f, 212f, 250f, 280f, 330f, 372f, 420f)
        val contents = listOf(Contents(), Contents(words = false), Contents(song = false, words = false))

        val cases by lazy {
            WidgetKind.entries.flatMap { kind ->
                widths.flatMap { w ->
                    heights.flatMap { h ->
                        contents.flatMap { c ->
                            listOf(16f, 28f).map { corner -> Case("$kind ${w.toInt()}x${h.toInt()} $c corner $corner", w, h, c, widgetLayout(kind, w, h, c, corner)) }
                        }
                    }
                }
            }
        }
    }
}
