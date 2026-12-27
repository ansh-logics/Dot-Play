package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import kotlin.math.abs
import kotlin.math.hypot

/*
 * Shape maths for the players that draw the song along a curve (S-Curve, Wave) and for the
 * covers that bend round their buttons. The same maths as the desktop's curveGeometry.ts.
 */

/** One cubic piece of a curve, in the units of its box (0..1 on both axes). */
class Cubic(
    val x0: Float, val y0: Float,
    val cx1: Float, val cy1: Float,
    val cx2: Float, val cy2: Float,
    val x1: Float, val y1: Float,
)

/** A round button on the edge of a cover; the cover bends round it, keeping [radius] clear. */
data class Bite(val x: Float, val y: Float, val radius: Float)

/**
 * A curve as points in pixels, each with its share of the whole length. The progress line, its
 * knob and the finger are all measured on the same points, so they can never drift apart.
 */
class Curve(val xs: FloatArray, val ys: FloatArray) {
    val size: Int get() = xs.size

    /** Length in pixels. */
    val length: Float

    /** Share of the length reached at each point: 0 at the start, 1 at the end. */
    val at: FloatArray = FloatArray(xs.size)

    init {
        require(xs.size == ys.size && xs.size >= 2) { "a curve needs at least two points" }
        var sum = 0f
        for (i in 1 until xs.size) {
            sum += hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1])
            at[i] = sum
        }
        length = sum
        if (sum > 0f) for (i in at.indices) at[i] = at[i] / sum
        at[at.lastIndex] = 1f
    }

    /** The point at [fraction] of the length. */
    fun pointAt(fraction: Float): Offset {
        val f = fraction.coerceIn(0f, 1f)
        val i = indexFor(f)
        if (i <= 0) return Offset(xs[0], ys[0])
        val span = at[i] - at[i - 1]
        val t = if (span <= 0f) 0f else (f - at[i - 1]) / span
        return Offset(xs[i - 1] + (xs[i] - xs[i - 1]) * t, ys[i - 1] + (ys[i] - ys[i - 1]) * t)
    }

    /** The first point at or past [f], found by halving. */
    private fun indexFor(f: Float): Int {
        var lo = 0
        var hi = at.lastIndex
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (at[mid] >= f) hi = mid else lo = mid + 1
        }
        return lo
    }

    /** The share of the length nearest a point: where a finger is on the curve, or on the part of it between [from] and [to]. */
    fun fractionNear(x: Float, y: Float, from: Float = 0f, to: Float = 1f): Float {
        var best = from.coerceIn(0f, 1f)
        var bestD = Float.MAX_VALUE
        for (i in 1 until xs.size) {
            if (at[i] < from || at[i - 1] > to) continue
            val ax = xs[i - 1]
            val ay = ys[i - 1]
            val dx = xs[i] - ax
            val dy = ys[i] - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 <= 0f) 0f else (((x - ax) * dx + (y - ay) * dy) / len2).coerceIn(0f, 1f)
            val ex = x - (ax + dx * t)
            val ey = y - (ay + dy * t)
            val d = ex * ex + ey * ey
            if (d < bestD) {
                bestD = d
                best = at[i - 1] + (at[i] - at[i - 1]) * t
            }
        }
        // Not coerceIn: rounding may have left the ends the wrong way round.
        return best.coerceAtMost(to).coerceAtLeast(from.coerceAtLeast(0f))
    }

    /** How far a point is from the curve, in pixels. */
    fun distanceTo(x: Float, y: Float): Float {
        val p = pointAt(fractionNear(x, y))
        return hypot(p.x - x, p.y - y)
    }

    /** The point whose x is closest to [x], for placing buttons along a wave. */
    fun pointAtX(x: Float): Offset {
        var best = 0
        for (i in xs.indices) if (abs(xs[i] - x) < abs(xs[best] - x)) best = i
        return Offset(xs[best], ys[best])
    }

    /** The point whose y is closest to [y], for placing buttons down an S. */
    fun pointAtY(y: Float): Offset {
        var best = 0
        for (i in ys.indices) if (abs(ys[i] - y) < abs(ys[best] - y)) best = i
        return Offset(xs[best], ys[best])
    }

    /** The point furthest left among those at or below [minY]: the bottom of the S's bend. */
    fun leftmost(minY: Float = Float.NEGATIVE_INFINITY): Offset {
        var best = -1
        for (i in xs.indices) if (ys[i] >= minY && (best < 0 || xs[i] < xs[best])) best = i
        return if (best < 0) Offset(xs[0], ys[0]) else Offset(xs[best], ys[best])
    }

    /** The same curve moved sideways by [distance]: to the right for a curve going down, up for one going right. */
    fun parallel(distance: Float): Curve {
        val nx = FloatArray(size)
        val ny = FloatArray(size)
        for (i in xs.indices) {
            val a = (i - 1).coerceAtLeast(0)
            val b = (i + 1).coerceAtMost(size - 1)
            val dx = xs[b] - xs[a]
            val dy = ys[b] - ys[a]
            val len = hypot(dx, dy).coerceAtLeast(1e-6f)
            nx[i] = xs[i] + dy / len * distance
            ny[i] = ys[i] - dx / len * distance
        }
        return Curve(nx, ny)
    }

    fun moved(dx: Float, dy: Float) = Curve(FloatArray(size) { xs[it] + dx }, FloatArray(size) { ys[it] + dy })

    /**
     * Bends the curve smoothly round circles: any point within `radius + fillet` of a centre is
     * pushed out to at least `radius`, with the bend rounded over [fillet].
     */
    fun bentAround(bites: List<Bite>, fillet: Float): Curve {
        val nx = xs.copyOf()
        val ny = ys.copyOf()
        for (i in nx.indices) {
            for (b in bites) {
                val dx = nx[i] - b.x
                val dy = ny[i] - b.y
                val d = hypot(dx, dy)
                if (d > 0f && d < b.radius + fillet) {
                    val pushed = smoothMax(d, b.radius, fillet)
                    nx[i] = b.x + dx / d * pushed
                    ny[i] = b.y + dy / d * pushed
                }
            }
        }
        return Curve(nx, ny)
    }

    /**
     * Adds the curve to [path] from its start up to [fraction] of its length, ending exactly at
     * pointAt(fraction). With [connect] it goes on from where the path is, else it starts anew.
     */
    fun addTo(path: Path, fraction: Float = 1f, connect: Boolean = false) {
        val f = fraction.coerceIn(0f, 1f)
        if (connect) path.lineTo(xs[0], ys[0]) else path.moveTo(xs[0], ys[0])
        for (i in 1 until size) {
            if (at[i] >= f) break
            path.lineTo(xs[i], ys[i])
        }
        val end = pointAt(f)
        path.lineTo(end.x, end.y)
    }

    /** Adds the whole curve backwards, going on from where [path] is. */
    fun addReversedTo(path: Path) {
        for (i in size - 1 downTo 0) path.lineTo(xs[i], ys[i])
    }
}

/** Points along joined cubics, scaled to a [w] x [h] box and moved by [dx], [dy] pixels. */
fun sampleCurve(pieces: List<Cubic>, w: Float, h: Float, dx: Float = 0f, dy: Float = 0f, steps: Int = 90): Curve {
    val n = pieces.size * steps + 1
    val xs = FloatArray(n)
    val ys = FloatArray(n)
    var k = 0
    pieces.forEachIndexed { index, p ->
        for (s in (if (index == 0) 0 else 1)..steps) {
            val t = s.toFloat() / steps
            val u = 1f - t
            val a = u * u * u
            val b = 3f * u * u * t
            val c = 3f * u * t * t
            val d = t * t * t
            xs[k] = (a * p.x0 + b * p.cx1 + c * p.cx2 + d * p.x1) * w + dx
            ys[k] = (a * p.y0 + b * p.cy1 + c * p.cy2 + d * p.y1) * h + dy
            k++
        }
    }
    return Curve(xs, ys)
}

/** Smooth maximum: max(a, b) with the corner rounded over [k]. */
fun smoothMax(a: Float, b: Float, k: Float): Float {
    val h = (0.5f + 0.5f * (b - a) / k).coerceIn(0f, 1f)
    return a + (b - a) * h + k * h * (1f - h)
}
