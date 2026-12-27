package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.anshbhatt.dotmusic.android.data.Hsl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/** The placement rules of Wave and of the S-Curve beside the lyrics, on screens from 320 x 480 to 480 x 1000 dp. The upright S-Curve has its own in FlowPlanTest. */
class CurvedCoverTest {
    private class Case(val name: String, val w: Float, val h: Float, val dp: Float, val cover: CurvedCover)

    private val screens = listOf(320f to 480f, 320f to 568f, 360f to 640f, 360f to 800f, 393f to 851f, 411f to 914f, 430f to 932f, 480f to 1000f)
    private val densities = listOf(1.5f, 2f, 2.625f, 3.5f)

    private val waves = cases { sw, sh -> listOf(sw to (sh - 92f) - 200f, sw to (sh - 92f) * 0.80f) }
        .map { (w, h, dp) -> Case("wave $w x $h @$dp", w * dp, h * dp, dp, waveCover(w * dp, h * dp, dp)) }

    /** On its side: the left 46% of the screen, all of its height, also beside navigation buttons. Narrower screens show the cards. */
    private val sideways = densities.flatMap { dp ->
        screens.filter { (_, b) -> b >= 600f }.flatMap { (a, b) -> listOf(0f, 48f).map { bar -> Triple((b - 24f - bar) * 0.46f, a - 12f, dp) } }
    }
    private val sideCurves = sideways.map { (w, h, dp) -> Case("side s $w x $h @$dp", w * dp, h * dp, dp, sideCurveCover(w * dp, h * dp, dp)) }
    private val sideWaves = sideways.map { (w, h, dp) -> Case("side wave $w x $h @$dp", w * dp, (h - 42f) * dp, dp, waveCover(w * dp, (h - 42f) * dp, dp)) }
    private val all = waves + sideCurves + sideWaves

    private fun cases(areas: (Float, Float) -> List<Pair<Float, Float>>) =
        densities.flatMap { dp -> screens.flatMap { (w, h) -> areas(w, h).map { Triple(it.first, it.second, dp) } } }

    private val CurvedCover.buttons get() = listOfNotNull(play, previous, next)

    @Test
    fun `the line keeps its distance to every button`() {
        for (c in all) for (b in c.cover.buttons) {
            val gap = (c.cover.line.distanceTo(b.x, b.y) - b.radius) / c.dp
            assertTrue("${c.name}: line ${gap}dp from a button", gap >= CurveRoom.BUTTON - 0.6f)
        }
    }

    @Test
    fun `the cover keeps its distance to every button`() {
        for (c in all) for (b in c.cover.buttons) {
            val gap = (c.cover.cut.distanceTo(b.x, b.y) - b.radius) / c.dp
            assertTrue("${c.name}: cover ${gap}dp from a button", gap >= CurveRoom.BUTTON + CurveRoom.COVER - 0.6f)
        }
    }

    @Test
    fun `line and cover run side by side everywhere`() {
        for (c in all) for (i in c.cover.line.xs.indices) {
            val gap = c.cover.cut.distanceTo(c.cover.line.xs[i], c.cover.line.ys[i]) / c.dp
            assertEquals(c.name, CurveRoom.COVER, gap, 0.5f)
        }
    }

    @Test
    fun `buttons, line and knob stay inside`() {
        for (c in all) {
            for (b in c.cover.buttons) {
                val room = listOf(b.x - b.radius, c.w - b.x - b.radius, b.y - b.radius, c.h - b.y - b.radius).min() / c.dp
                assertTrue("${c.name}: a button is ${room}dp from the side", room >= 5.4f)
            }
            val knob = CurveRoom.KNOB_HELD * c.dp
            assertTrue(c.name, c.cover.line.xs.min() - knob >= 0f && c.cover.line.xs.max() + knob <= c.w)
            assertTrue(c.name, c.cover.line.ys.min() - knob >= 0f && c.cover.line.ys.max() + knob <= c.h)
        }
    }

    @Test
    fun `the line and next end on the same right edge`() {
        for (c in waves + sideWaves) {
            val next = c.cover.next!!
            assertEquals(c.name, next.x + next.radius, c.cover.line.xs.max() + CurveRoom.LINE / 2f * c.dp, 3f * c.dp)
        }
    }

    @Test
    fun `the buttons on top of the S in its card fit beside each other and keep clear of the cut`() {
        for (c in sideCurves) {
            val (width, inset) = c.cover.topRow(c.dp)
            val size = 44f * c.dp
            val gap = c.cover.cut.distanceTo(width - inset - size / 2f, inset + size / 2f) - size / 2f
            assertEquals("${c.name}: from the cut", inset / c.dp, gap / c.dp, 0.5f)
            // The first gap takes what is left; the second is always 8 dp.
            val first = (width - 2 * inset - 3 * size) / c.dp - 8f
            assertTrue("${c.name}: ${first}dp between the first two", first >= 5f)
        }
    }

    @Test
    fun `buttons never touch each other`() {
        for (c in all) for (a in c.cover.buttons) for (b in c.cover.buttons) if (a !== b) {
            assertTrue(c.name, hypot(a.x - b.x, a.y - b.y) - a.radius - b.radius >= 8f * c.dp)
        }
    }

    @Test
    fun `the three buttons of a wave are all as far from its crest`() {
        for (c in waves + sideWaves) {
            val gaps = c.cover.buttons.map { (c.cover.line.distanceTo(it.x, it.y) - it.radius) / c.dp }
            assertTrue("${c.name}: $gaps", gaps.max() - gaps.min() < 4f)
        }
    }

    @Test
    fun `the line only ever goes on, so a finger is on one place of it`() {
        for (c in all) {
            val along = if (c.cover.down) c.cover.line.ys else c.cover.line.xs
            for (i in 1 until along.size) assertTrue("${c.name} turns back at $i", along[i] >= along[i - 1])
        }
    }

    @Test
    fun `the knob under a finger is level with it`() {
        for (c in all) for (step in 0..40) {
            val f = step / 40f
            val at = c.cover.line.pointAt(f)
            assertEquals(c.name, f, c.cover.fractionAt(at + Offset(if (c.cover.down) 30f else 0f, if (c.cover.down) 0f else 30f)), 0.004f)
        }
        val cover = all.first().cover
        assertEquals(0f, cover.fractionAt(Offset(-50f, -50f)), 0f)
        assertEquals(1f, cover.fractionAt(Offset(9999f, 9999f)), 0f)
    }

    @Test
    fun `one arc passes all three buttons`() {
        val behind = cradle(big = 37f, small = 25f, spacing = 72f, back = 22f)
        assertEquals(behind + 37f, hypot(72f, behind - 22f) + 25f, 0.01f)
    }

    @Test
    fun `buttons sit on whole pixels`() {
        for (c in all) for (b in c.cover.buttons) assertEquals(0f, abs((b.x - b.radius) % 1f), 0f)
    }

    @Test
    fun `every cover's accent stands out on every light page`() {
        val pages = listOf(Color(0xFFF0EDE6) to Color(0xFF151413), Color(0xFFD9C3A9) to Color(0xFF2A1D15), Color(0xFFECECEA) to Color(0xFF1A1B1C))
        for ((page, ink) in pages) {
            for (hue in 0 until 360 step 5) for (s in listOf(0.45f, 0.65f, 0.85f)) {
                val accent = accentOnPage(Color(Hsl(hue.toFloat(), s, 0.66f).toArgb()), page, ink)
                val contrast = (page.luminance() + 0.05f) / (accent.luminance() + 0.05f)
                assertTrue("hue $hue: $contrast", contrast >= 3.5f)
            }
            assertEquals(ink, accentOnPage(page, page, ink))
        }
    }
}
