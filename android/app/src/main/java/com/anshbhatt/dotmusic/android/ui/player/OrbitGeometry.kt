package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * The maths of the Orbit player. Sizes are in dp, measured from the middle of the ring. Places
 * round the ring are in turns: shares of a full circle, clockwise from the top, so 0.25 is the
 * right side and 0.5 the bottom, where the ring is open.
 */

private const val TAU = (2 * PI).toFloat()

/** The song as a ring that is open at the bottom. [opening] is half the opening, in turns. */
@Immutable
class RingGauge(val opening: Float) {
    /** Where the song starts: the left end of the opening. */
    val start = 0.5f + opening

    /** How much of the circle the whole song takes. */
    val span = 1f - 2f * opening

    /** How far clockwise from the start a turn is, 0 until 1. */
    fun past(turn: Float): Float {
        val t = (turn - start) % 1f
        return if (t < 0f) t + 1f else t
    }

    /** The place in the song (0..1) at a turn. In the opening it is the nearer end. */
    fun placeAt(turn: Float): Float {
        val p = past(turn)
        return when {
            p <= span -> p / span
            p < (1f + span) / 2f -> 1f
            else -> 0f
        }
    }

    /** The turn of a place in the song. */
    fun turnOf(place: Float): Float = start + place.coerceIn(0f, 1f) * span

    /** Whether a turn is on the ring, or at most [slack] turns past one of its ends. */
    fun covers(turn: Float, slack: Float): Boolean = past(turn).let { it <= span + slack || it >= 1f - slack }

    companion object {
        /** The turn at which a point lies. */
        fun turnAt(x: Float, y: Float): Float {
            val t = atan2(x, -y) / TAU
            return if (t < 0f) t + 1f else t
        }

        /** The point at [turn] on a circle. */
        fun pointAt(turn: Float, radius: Float) = Offset(radius * sin(turn * TAU), -radius * cos(turn * TAU))
    }
}

/**
 * A finger going round the ring. The two ends lie close together, so going on past one of them
 * holds the song there; it moves again once the finger has come back the same way.
 */
class RingDrag(private val gauge: RingGauge, turn: Float) {
    private var past = gauge.past(turn)

    /** 1 beyond the end, -1 before the start. A touch in the opening beside the start is before it. */
    private var side = if (past > (1f + gauge.span) / 2f) -1 else 0

    val place: Float
        get() = when {
            side > 0 -> 1f
            side < 0 -> 0f
            else -> (past / gauge.span).coerceAtMost(1f)
        }

    fun move(turn: Float): Float {
        val now = gauge.past(turn)
        // `past` begins again at 0 where the song starts, so a big jump means the finger went over that point.
        if (now - past < -0.5f) side = (side + 1).coerceAtMost(1)
        if (now - past > 0.5f) side = (side - 1).coerceAtLeast(-1)
        past = now
        return place
    }
}

/** Every size in an Orbit follows from the radius of its ring. */
@Immutable
class OrbitSizes(val ring: Float) {
    val cover = ring - (ring * 0.112f).coerceAtLeast(14f)

    val play = (ring * 0.46f).coerceIn(56f, 76f)
    val step = (ring * 0.32f).coerceIn(44f, 54f)

    /** The buttons' middles lie on a circle just outside the cover's edge. */
    private val controls = ring * 0.915f
    private val stepTurn = 2f * asin(((play + step) / 2f + CLEAR) / (2f * controls)) / TAU
    val playAt = Offset(0f, controls)
    val previousAt = RingGauge.pointAt(0.5f + stepTurn, controls)
    val nextAt = RingGauge.pointAt(0.5f - stepTurn, controls)

    val gauge = RingGauge((stepTurn + (step / 2f + END_CLEAR) / ring / TAU).coerceAtLeast(0.13f))

    /** How far it all reaches from the middle: to the top and sides (the knob), and down (the play button). */
    val reach = ring + KNOB
    val down = controls + play / 2f

    /** Whether a finger there takes hold of the ring: near its line, and not between the buttons in the opening. */
    fun onRing(at: Offset): Boolean =
        abs(at.getDistance() - ring) <= BAND && gauge.covers(RingGauge.turnAt(at.x, at.y), 12f / ring / TAU)

    /** How long the ring is from the start of the song to its end. */
    val length = gauge.span * TAU * ring

    /** The ring as a row of fine dots about [apart] from each other, from the start of the song to its end. */
    fun dots(apart: Float): List<Offset> {
        val steps = (length / apart).roundToInt()
        return List(steps + 1) { RingGauge.pointAt(gauge.turnOf(it / steps.toFloat()), ring) }
    }

    /** Where a time stands under the ring's end, as far from the middle as it needs to be to clear the buttons. */
    fun timeX(width: Float): Float =
        maxOf(ring * sin(gauge.opening * TAU), -previousAt.x + step / 2f + 8f + width / 2f)
    val timeY = ring * cos(gauge.opening * TAU) + 18f

    /** The cover's outline: a circle that bends round the buttons with the same gap everywhere. */
    fun coverOutline(): List<OrbitArc> = bentCircle(
        radius = cover,
        buttons = listOf(
            Bite(nextAt.x, nextAt.y, step / 2f + CLEAR),
            Bite(playAt.x, playAt.y, play / 2f + CLEAR),
            Bite(previousAt.x, previousAt.y, step / 2f + CLEAR),
        ),
        shoulder = 20f,
        between = 9f,
    )

    /** How far below the top of its space the middle must be for the ring to clear the round buttons in the corners. */
    fun lowestTop(width: Float): Float {
        val clear = reach + CORNER_BUTTON / 2f + 6f
        // From the middle to the inner of the two buttons on the right.
        val dx = width / 2f - CORNER_INSET - CORNER_BUTTON * 1.5f - 8f
        val dy = if (abs(dx) < clear) sqrt(clear * clear - dx * dx) else 0f
        return (CORNER_INSET + CORNER_BUTTON / 2f + dy).coerceAtLeast(reach + 8f)
    }

    companion object {
        /** The gap between the buttons, and between them and the cover. */
        const val CLEAR = 10f

        /** The knob's radius under a finger. */
        const val KNOB = 11f

        /** How far from the ring's line a finger still takes hold of it. */
        const val BAND = 24f

        /** From a side button to the ring's end. */
        private const val END_CLEAR = 20f

        const val CORNER_INSET = 14f
        const val CORNER_BUTTON = 44f

        /** The largest Orbit that fits a space with round buttons in its top corners. */
        fun fitting(width: Float, height: Float): OrbitSizes {
            var ring = ((width - 24f) / 2f - KNOB).coerceAtMost(210f)
            while (ring > 72f) {
                val s = OrbitSizes(ring)
                if (s.lowestTop(width) + s.down <= height) return s
                ring -= 1f
            }
            return OrbitSizes(72f)
        }
    }
}

/**
 * How Orbit shares out an upright space of [width] x [height] dp. The ring is as big as it fits
 * above the title ([words] high) and the row of small buttons; what is left over becomes air, and
 * on a tall phone a line about the next song.
 */
@Immutable
class OrbitPlan(width: Float, height: Float, words: Float) {
    /** Whether the row fits. Where another app shares the screen the ring needs its room. */
    val row: Boolean
    val sizes: OrbitSizes

    /** From the top to the ring's middle. */
    val middle: Float

    /** Air above the title, above the row of buttons and above the next song. */
    val overWords: Float
    val overRow: Float
    val overNext: Float
    val upNext: Boolean

    init {
        val text = MIN_GAP + words + MIN_GAP
        val withRow = OrbitSizes.fitting(width, height - text - ROW)
        row = withRow.ring > 80f
        val below = if (row) text + ROW else text
        sizes = if (row) withRow else OrbitSizes.fitting(width, height - text)
        val top = sizes.lowestTop(width)
        val left = height - top - sizes.down - below
        upNext = left >= NEXT + 28f
        val air = (if (upNext) left - NEXT else left).coerceAtLeast(0f)
        middle = top + air * 0.3f
        overWords = MIN_GAP + air * 0.17f
        overRow = air * 0.15f
        overNext = air * 0.13f
    }

    companion object {
        const val ROW = 44f
        const val NEXT = 48f
        private const val MIN_GAP = 8f
    }
}

/** A piece of a circle. Angles are the canvas's: in degrees, 0 on the right, clockwise. */
@Immutable
class OrbitArc(val x: Float, val y: Float, val radius: Float, val from: Float, val sweep: Float) {
    fun pointAt(share: Float): Offset {
        val a = (from + sweep * share) / 360f * TAU
        return Offset(x + radius * cos(a), y + radius * sin(a))
    }
}

/**
 * A circle round (0, 0) that bends round [buttons], which lie on its edge and are listed
 * clockwise. Every corner is an arc of its own that touches both its neighbours: [shoulder] where
 * the circle turns into a bend, [between] where two bends meet.
 */
fun bentCircle(radius: Float, buttons: List<Bite>, shoulder: Float, between: Float): List<OrbitArc> {
    val centre = Bite(0f, 0f, radius)
    val inside = centre.sized(radius - shoulder)
    // How far clockwise from a button a point is, seen from the centre: below 0 it comes before it.
    fun after(b: Bite, p: Bite) = (angle(centre, p) - angle(centre, b) + 540f) % 360f - 180f
    val corners = buildList {
        add(meet(inside, buttons.first().grown(shoulder)).minBy { after(buttons.first(), it) })
        for (i in 1 until buttons.size) {
            add(meet(buttons[i - 1].grown(between), buttons[i].grown(between)).minBy { hypot(it.x, it.y) })
        }
        add(meet(inside, buttons.last().grown(shoulder)).maxBy { after(buttons.last(), it) })
    }
    val first = corners.first()
    val last = corners.last()
    return buildList {
        add(arc(centre, angle(centre, last), angle(centre, first), clockwise = true))
        add(arc(first.sized(shoulder), angle(centre, first), angle(first, buttons.first()), clockwise = true))
        for (i in buttons.indices) {
            add(arc(buttons[i], angle(buttons[i], corners[i]), angle(buttons[i], corners[i + 1]), clockwise = false))
            val c = corners[i + 1]
            if (i < buttons.lastIndex) add(arc(c.sized(between), angle(c, buttons[i]), angle(c, buttons[i + 1]), clockwise = true))
        }
        add(arc(last.sized(shoulder), angle(last, buttons.last()), angle(centre, last), clockwise = true))
    }
}

private fun Bite.grown(by: Float) = copy(radius = radius + by)
private fun Bite.sized(r: Float) = copy(radius = r)

/** The direction from one middle to another, in the canvas's degrees (0 until 360). */
private fun angle(from: Bite, to: Bite): Float {
    val a = atan2(to.y - from.y, to.x - from.x) / TAU * 360f
    return if (a < 0f) a + 360f else a
}

private fun arc(c: Bite, from: Float, to: Float, clockwise: Boolean): OrbitArc {
    val round = ((to - from) % 360f + 360f) % 360f
    return OrbitArc(c.x, c.y, c.radius, from, if (clockwise) round else round - 360f)
}

/** The two points where two circles cross. */
private fun meet(a: Bite, b: Bite): List<Bite> {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val d = hypot(dx, dy)
    val along = (d * d + a.radius * a.radius - b.radius * b.radius) / (2f * d)
    val aside = sqrt((a.radius * a.radius - along * along).coerceAtLeast(0f))
    val mx = a.x + dx / d * along
    val my = a.y + dy / d * along
    return listOf(
        Bite(mx - dy / d * aside, my + dx / d * aside, 0f),
        Bite(mx + dy / d * aside, my - dx / d * aside, 0f),
    )
}

/** Joined arcs as a closed path: [scale] pixels to a dp, with (0, 0) at ([dx], [dy]). */
fun List<OrbitArc>.toPath(scale: Float, dx: Float, dy: Float): Path = Path().also { path ->
    forEachIndexed { i, a ->
        path.arcTo(Rect(Offset(a.x * scale + dx, a.y * scale + dy), a.radius * scale), a.from, a.sweep, forceMoveTo = i == 0)
    }
    path.close()
}
