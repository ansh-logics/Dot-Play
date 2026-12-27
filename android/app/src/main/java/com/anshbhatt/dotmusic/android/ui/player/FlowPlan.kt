package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * The upright S-Curve in numbers, in dp: one long line from the top of the screen to its foot, with the cover on one
 * side of it and everything else on the other. The cover's edge is made of four circles that touch each other, and the
 * line beside it of the same four, a little larger or smaller, so the two keep their distance all the way.
 *
 * When the lyrics are pulled up the line flows over to the left, and they take the page beside it.
 */

private const val HALF = PI.toFloat()

/**
 * What the edge turns round: how high the middles of the four circles are, how far the edge comes there, and how the
 * circles [share] the room between them.
 */
internal class Turns(val ys: FloatArray, val xs: FloatArray, val share: Float) {
    /** What the radii of two neighbours add up to when they touch. */
    val sums = FloatArray(3) { i ->
        val across = abs(xs[i + 1] - xs[i])
        val down = ys[i + 1] - ys[i]
        (down * down + across * across) / (2f * across)
    }

    /** The first radius settles the others. Between these two none of them is less than nothing. */
    private val least = max(0f, sums[0] - sums[1])
    private val most = min(sums[0], sums[0] - sums[1] + sums[2])

    fun radii(): FloatArray {
        val first = least + (most - least) * share
        return floatArrayOf(first, sums[0] - first, sums[1] - sums[0] + first, sums[2] - sums[1] + sums[0] - first)
    }

    fun mix(other: Turns, v: Float) = Turns(
        ys = FloatArray(4) { ys[it] + (other.ys[it] - ys[it]) * v },
        xs = FloatArray(4) { xs[it] + (other.xs[it] - xs[it]) * v },
        share = share + (other.share - share) * v,
    )

    companion object {
        /** The same, for a first circle of this radius. */
        fun of(ys: FloatArray, xs: FloatArray, first: Float): Turns {
            val any = Turns(ys, xs, 0f)
            return Turns(ys, xs, (first - any.least) / (any.most - any.least))
        }
    }
}

/**
 * The edge and the line at one moment. The cover is inside the first and the third circle, the page inside the other
 * two. The line comes in at [start] from the left and ends at the height [foot]. Angles are in radians and go round
 * with the clock, as they do on a screen.
 */
internal class FlowCurve(turns: Turns, start: Float, foot: Float) {
    val r: FloatArray = turns.radii()
    val y: FloatArray = turns.ys
    val x = FloatArray(4) { if (it % 2 == 0) turns.xs[it] - r[it] else turns.xs[it] + r[it] }

    /** From each middle to the next one; there the two circles touch. */
    val way = FloatArray(3) { atan2(y[it + 1] - y[it], x[it + 1] - x[it]) }

    private val from = FloatArray(4)
    private val to = FloatArray(4)

    /** How long the line is up to the end of each of its pieces. */
    private val until = FloatArray(4)
    val length: Float get() = until[3]

    init {
        val enters = acos(((start - x[0]) / line(0)).coerceIn(-1f, 1f))
        from[0] = min(enters, way[0])
        to[0] = way[0]
        // On a low screen it may only come in on the second circle.
        from[1] = HALF + if (enters <= way[0]) way[0] else min(way[0], acos(((x[1] - start) / line(1)).coerceIn(-1f, 1f)))
        to[1] = way[1]
        from[2] = way[1] - HALF
        to[2] = way[2]
        from[3] = way[2] - HALF
        val lowest = -HALF - asin(((foot - y[3]) / line(3)).coerceIn(-1f, 1f))
        // It ends sooner where it would run off the screen, so that the knob is whole there, too.
        to[3] = if (x[3] - line(3) >= SIDE) lowest else max(lowest, -acos(((SIDE - x[3]) / line(3)).coerceIn(-1f, 1f)))
        var sum = 0f
        for (i in 0..3) {
            sum += line(i) * abs(to[i] - from[i])
            until[i] = sum
        }
    }

    /** The line's own radius on circle [i]. */
    fun line(i: Int): Float = if (i % 2 == 0) r[i] + GAP else r[i] - GAP

    private fun piece(along: Float): Int {
        for (i in 0..2) if (along < until[i]) return i
        return 3
    }

    private fun angle(i: Int, along: Float): Float {
        val before = if (i == 0) 0f else until[i - 1]
        return from[i] + (to[i] - from[i]) * ((along - before) / (until[i] - before).coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
    }

    /** The point at [fraction] of the line. */
    fun pointAt(fraction: Float): Offset {
        val along = length * fraction.coerceIn(0f, 1f)
        val i = piece(along)
        val a = angle(i, along)
        return Offset(x[i] + line(i) * cos(a), y[i] + line(i) * sin(a))
    }

    /** From that point straight over to the cover, as a step of length 1. */
    fun coverAt(fraction: Float): Offset {
        val along = length * fraction.coerceIn(0f, 1f)
        val i = piece(along)
        val a = angle(i, along)
        val out = if (i % 2 == 0) -1f else 1f
        return Offset(out * cos(a), out * sin(a))
    }

    /** The line from [a] to [b], both measured along it, as pieces of the circles: which one, the angle it starts at and how far it goes round. */
    fun pieces(a: Float, b: Float, draw: (circle: Int, angle: Float, sweep: Float) -> Unit) {
        if (b <= a) return
        var before = 0f
        for (i in 0..3) {
            val first = max(a, before)
            val last = min(b, until[i])
            if (last > first) {
                val begin = angle(i, first)
                draw(i, begin, angle(i, last) - begin)
            }
            before = until[i]
        }
    }

    /** How far right the line is at the height [at], from its second circle down. With another [gap] it is something else beside the edge. */
    fun xAt(at: Float, gap: Float = GAP): Float {
        fun off(i: Int, radius: Float): Float {
            val d = min(abs(at - y[i]), radius)
            return sqrt(radius * radius - d * d)
        }
        val second = r[1] - gap
        if (at < y[1] + second * sin(way[1])) return x[1] - off(1, second)
        val third = r[2] + gap
        if (at < y[2] + third * sin(way[2])) return x[2] + off(2, third)
        return x[3] - off(3, r[3] - gap)
    }

    /** Where the cover's edge is on circle [i]: from the first angle to the second. The last one goes on under the screen. */
    fun edgeFrom(i: Int): Float = when (i) {
        0 -> 0f
        1 -> way[0] + HALF
        else -> way[i - 1] - HALF
    }

    fun edgeTo(i: Int): Float = if (i < 3) way[i] else -1.25f * HALF

    /** How far along the edge the angle [a] on circle [i] is, in circles; null where the edge isn't on that part of it. */
    private fun along(i: Int, a: Float): Float? {
        val from = edgeFrom(i)
        val to = edgeTo(i)
        var turned = a
        while (turned - (from + to) / 2f > HALF) turned -= 2f * HALF
        while (turned - (from + to) / 2f < -HALF) turned += 2f * HALF
        return ((turned - from) / (to - from)).takeIf { it in -0.01f..1.01f }?.plus(i)
    }

    /**
     * How a drop of this [radius] at [at] hangs on the page: on each side of it the edge goes over into it by a rounding of
     * the radius [round]. Null while it is still inside the page, or where the edge ends.
     */
    fun neck(at: Offset, radius: Float, round: Float): Neck? {
        var here = -1f
        var least = Float.MAX_VALUE
        for (i in 0..3) {
            val d = hypot(at.x - x[i], at.y - y[i])
            val place = along(i, atan2(at.y - y[i], at.x - x[i])) ?: continue
            if (abs(d - r[i]) >= least) continue
            least = abs(d - r[i])
            here = place
        }
        if (here < 0f) return null
        var before: NeckSide? = null
        var after: NeckSide? = null
        for (i in 0..3) {
            // The rounding lies on the cover's side of the edge: inside this circle or outside it.
            val a = if (i % 2 == 0) r[i] - round else r[i] + round
            val b = radius + round
            val d = hypot(at.x - x[i], at.y - y[i])
            if (a <= 0f || d >= a + b || d <= abs(a - b)) continue
            val off = acos(((d * d + a * a - b * b) / (2f * d * a)).coerceIn(-1f, 1f))
            val to = atan2(at.y - y[i], at.x - x[i])
            for (angle in floatArrayOf(to - off, to + off)) {
                val place = along(i, angle) ?: continue
                val c = cos(angle)
                val s = sin(angle)
                val middle = Offset(x[i] + a * c, y[i] + a * s)
                val side = NeckSide(
                    place = place,
                    middle = middle,
                    edge = Offset(x[i] + r[i] * c, y[i] + r[i] * s),
                    drop = at + (middle - at) * (radius / b),
                    way = Offset(-s, c),
                    bulges = i % 2 == 0,
                )
                if (place < here && place > (before?.place ?: -1f)) before = side
                if (place > here && place < (after?.place ?: 9f)) after = side
            }
        }
        if (before == null || after == null) return null
        // A point on the page behind the drop, so far back that the way there from both sides is on the page, too.
        val i = here.toInt().coerceIn(0, 3)
        val angle = edgeFrom(i) + (edgeTo(i) - edgeFrom(i)) * (here - i)
        val out = if (i % 2 == 0) 1f else -1f
        val page = Offset(out * cos(angle), out * sin(angle))
        val near = Offset(x[i] + r[i] * cos(angle), y[i] + r[i] * sin(angle))
        var back = 2f
        for (side in listOf(before, after)) if (side.bulges) {
            val across = page.x * side.way.y - page.y * side.way.x
            val from = side.edge - near
            if (abs(across) > 0.05f) back = max(back, (from.x * side.way.y - from.y * side.way.x) / across)
        }
        return Neck(before, after, near + page * (min(back, 90f) + 1f))
    }

    /** One side of a neck: a rounding round [middle] that touches the cover's edge and the drop. */
    class NeckSide(val place: Float, val middle: Offset, val edge: Offset, val drop: Offset, val way: Offset, val bulges: Boolean)

    class Neck(val before: NeckSide, val after: NeckSide, val back: Offset)

    /** The line as points in pixels, for a finger on it. */
    fun points(dp: Float): Curve {
        val n = 160
        val all = Array(n + 1) { pointAt(it.toFloat() / n) }
        return Curve(FloatArray(n + 1) { all[it].x * dp }, FloatArray(n + 1) { all[it].y * dp })
    }

    companion object {
        /** From the cover's edge to the middle of the line. */
        const val GAP = 13f

        /** The least from the screen's side to the end of the line. */
        private const val SIDE = 11f
    }
}

/** One long line down the screen, with the buttons in its bend; the lyrics follow it. */
class FlowPlan(room: PageRoom) : ShapePlan {
    private val k = room.ease
    private val t = room.text
    override val w: Float = room.w
    val h: Float = room.h

    /** The quiet buttons at the foot of the page. */
    val row: Float = room.bottom - max(29f * k, 22f)
    override val words = WordsPlace(first = row - max(52f * k, 26f * t + 13f) - 35f * t, text = t)
    override val titleSize: Float = 34f

    /** The lowest the cover comes before the line turns under it, over the words. */
    private val low = words.small - 12f * t - 23f * k - FlowCurve.GAP

    /** How much of its full height the S has: 1 on most phones. */
    val size: Float = min(1f, (low - room.roof - 70f) / 545f)
    private val s = max(0.7f, size)

    /** The drops that hold play and the two buttons beside it: how large they are round each. */
    val pool: Float = max(45f * s, 35f)
    val pond: Float = max(31f * s, 22f)
    val play: Float = pool - 9f

    /** The size of the two that skip, and how round their drops run into the one of play. */
    val skip: Float = max(56f * s, 44f)
    val melt: Float = 24f * s

    private val shut: Turns
    private val open: Turns
    override val left: Float
    override val width: Float get() = w - PageRoom.SIDE - left

    /** Play on the open page: the buttons are in a row there, a little to the right of the page's middle. */
    private val rowOpen = row - max(86f * k, pool + 30f)
    private val middle = w / 2f + BESIDE

    /** The title and the artist over them, once the lyrics are up. */
    val title: Float = rowOpen - pool - 19f
    override val list = ListPlace(top = room.roof + 110f + 36f * k, bottom = title - 12f * t - 16f, share = 0.267f)

    val playX: Glide
    val playY: Glide
    val previousX: Glide
    val previousY: Glide
    val nextX: Glide
    val nextY: Glide

    private val foot = Glide(room.bottom - 7f, room.bottom - 17f)
    private var last: FlowCurve? = null
    private var lastAt = Float.NaN

    /** The edge and the line while the page is open this far. */
    internal fun curve(v: Float): FlowCurve {
        last?.let { if (lastAt == v) return it }
        val turns = if (v <= 0f) shut else if (v == 1f) open else shut.mix(open, v)
        return bend(turns, foot.at(v)).also {
            last = it
            lastAt = v
        }
    }

    private fun bend(turns: Turns, foot: Float) = FlowCurve(turns, start = w - PageRoom.SIDE - PageRoom.CAP, foot = foot)

    init {
        // Where the edge comes in beside play, and where it swings out under it.
        val dip = w - 44f - 2f * pool
        val swell = w - 42f
        val third = 85f * size
        val y2 = low - third
        val y1 = y2 - 210f * size
        val y0 = y1 - 250f * size
        val sums = Turns(floatArrayOf(y0, y1, y2, low), floatArrayOf(w + 2f, dip, swell, 0f), 0f).sums
        val first = sums[0] - sums[1] + third
        // The foot is as low as it can be with enough room for the words beside it.
        var y3 = room.bottom + 38f
        var turns: Turns
        var beside: Float
        while (true) {
            // Where its middle is on the screen the last circle hangs over the page's side a little, so the edge stays outside down to the foot.
            val over = if (y3 < h) -(h - y3) * (h - y3) / 360f else 0f
            turns = Turns.of(floatArrayOf(y0, y1, y2, y3), floatArrayOf(w + 2f, dip, swell, over), first)
            beside = bend(turns, foot.shut).xAt(words.small - 12f * t) + 12f
            if (w - PageRoom.SIDE - beside >= WORDS || y3 <= room.bottom - 40f) break
            y3 -= 3f
        }
        shut = turns
        left = beside

        val wide = (1f - (412f - w) / 412f * 2f).coerceIn(0.7f, 1.1f)
        val top = room.roof - 4f
        val end = rowOpen + 17f
        val tall = end - top
        open = Turns.of(
            ys = floatArrayOf(top, top + 0.437f * tall, top + 0.6936f * tall, end),
            xs = floatArrayOf(w, 60f * wide, 118f * wide, 40f * wide),
            first = 100f,
        )

        // The two that skip are as far from play as the bend has room for.
        val curve = bend(shut, foot.shut)
        val skipX = w - 14f - pond
        val aside = curve.x[1] - skipX
        val reach = curve.line(1) - PageRoom.CAP - 6f - pond
        val step = min(STEP * s, sqrt(max(0f, reach * reach - aside * aside)))
        playX = Glide(w - PageRoom.SIDE - pool, middle)
        playY = Glide(y1, rowOpen)
        previousX = Glide(skipX, middle - STEP * s)
        previousY = Glide(y1 - step, rowOpen)
        nextX = Glide(skipX, middle + STEP * s)
        nextY = Glide(y1 + step, rowOpen)
    }

    override val tooLow: Boolean = size < 0.58f || list.height < 150f

    /** From the middle of play to the end of the drop beside it, also when that swells under a finger. */
    val pondReach: Float = max(STEP * s, hypot(nextX.shut - playX.shut, nextY.shut - playY.shut)) + pond + 8f

    /**
     * The line flows ahead of what comes up beside it: this far it is once the words are at [v]. So it has made room by
     * the time they, and the buttons on their way down, are where it bends.
     */
    fun lead(v: Float): Float {
        val left = 1f - v.coerceIn(0f, 1f)
        return 1f - left * left * left * left
    }

    /** Where a row of the lyrics starts that stands on [baseline], while the page is open this far: beside the line, whatever that does. */
    fun rowX(baseline: Float, v: Float): Float {
        val c = curve(lead(v))
        // Where the line lies flat it is the head or the feet of the letters that come close to it.
        val beside = max(c.xAt(baseline - 9f) + FROM_LINE, max(c.xAt(baseline - 21f), c.xAt(baseline + 2f)) + 14f)
        // On the shut page they are as far right as the title is; from there they go over to the line.
        return max(beside, left * (1f - v))
    }

    /** All rows have the same width, so they never break anew on the way. Those that fade out at the top may go a little further. */
    override val rowWidth: Float = min(width, w - PageRoom.SIDE - (0..20).maxOf { rowX(list.top + 50f + (list.height - 50f) * it / 20f, 1f) })

    /** The quiet buttons, evenly between the line and the page's side. */
    private val quietFrom = Glide(curve(0f).xAt(row) + 39f, curve(1f).xAt(row) + 29f)
    fun quietX(i: Int): Glide {
        val end = w - PageRoom.SIDE - 12f
        return Glide(quietFrom.shut + (end - quietFrom.shut) * i / 4f, quietFrom.open + (end - quietFrom.open) * i / 4f)
    }

    /** How far the cover's picture, a square as high as the page, is left of the middle. */
    val aside: Float = -0.118f * w

    companion object {
        /** From play to the buttons beside it. */
        const val STEP = 88f

        /** On the open page everything beside the line is so far right of the screen's middle. */
        const val BESIDE = 28f

        /** From the line to the lyrics that follow it. */
        const val FROM_LINE = 20f

        /** The room the title and the words should have. */
        const val WORDS = 244f
    }
}
