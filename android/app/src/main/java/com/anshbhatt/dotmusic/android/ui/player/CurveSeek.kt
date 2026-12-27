package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.hypot

/*
 * Moving the song along a line of any shape. S-Curve and Wave only ever go down or across, so there
 * the finger's height or side is enough; a loop crosses itself, so here the finger is followed
 * piece by piece along the line.
 */

private fun Curve.farFrom(p: Offset, fraction: Float): Float {
    val at = pointAt(fraction)
    return hypot(at.x - p.x, at.y - p.y)
}

/** Where a tap at [p] means. Where two parts of the line meet, it is the part the song is on ([now]), if that is not much further. */
fun Curve.tapped(p: Offset, now: Float, slack: Float): Float {
    val nearest = fractionNear(p.x, p.y)
    val own = fractionNear(p.x, p.y, now - 0.12f, now + 0.12f)
    return if (farFrom(p, own) <= farFrom(p, nearest) + slack) own else nearest
}

/**
 * Where a finger that was at [from] is now that it is at [p]. It stays on its own part of the line,
 * [step] pixels to each side at a time, so it goes round a loop with the finger. Only when it is
 * more than [off] pixels from there and clearly on another part, it goes over to that.
 */
fun Curve.follow(p: Offset, from: Float, step: Float, off: Float): Float {
    val share = step / length
    val own = fractionNear(p.x, p.y, from - share, from + share)
    if (farFrom(p, own) <= off) return own
    val nearest = fractionNear(p.x, p.y)
    return if (farFrom(p, nearest) < off / 2f) nearest else own
}

/** Which way the line goes at [fraction], as a step of length 1. */
fun Curve.wayAt(fraction: Float): Offset {
    val a = pointAt(fraction - 0.004f)
    val b = pointAt(fraction + 0.004f)
    val length = hypot(b.x - a.x, b.y - a.y).coerceAtLeast(1e-6f)
    return Offset((b.x - a.x) / length, (b.y - a.y) / length)
}

/** A line to seek on and the buttons near it, in pixels, and how close to the line a finger has to come down. */
internal class SeekPlace(val line: Curve, val buttons: List<Disc>, val reach: Dp = 24.dp)

/**
 * Drag along [line] to move the song, tap it to jump. Only a finger that comes down close to the
 * line and not on one of the [buttons] counts, and it is seen here before the cover and the page
 * see it. A move across the line is left to them. [lower] is how far the line is moved down now.
 */
internal fun Modifier.seekOn(line: Curve, seek: SeekState, buttons: List<Disc>, lower: () -> Float = { 0f }): Modifier {
    val place = SeekPlace(line, buttons)
    return seekOn(seek, line to buttons, lower) { place }
}

/** The same where the line itself changes: [place] is asked when a finger comes down. [key] says when all of it is another one. */
internal fun Modifier.seekOn(seek: SeekState, key: Any, lower: () -> Float = { 0f }, place: () -> SeekPlace): Modifier = pointerInput(key, seek) {
    val grip = 28.dp.toPx()
    val step = 48.dp.toPx()
    val off = 22.dp.toPx()
    val slack = 6.dp.toPx()
    val slop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val here = place()
        val line = here.line
        fun onLine(p: Offset) = Offset(p.x, p.y - lower())
        val from = onLine(down.position)
        if (line.distanceTo(from.x, from.y) > here.reach.toPx() || here.buttons.any { it.holds(from.x, from.y) }) return@awaitEachGesture
        // The cover's own hold must not start while a finger rests on the line.
        down.consume()
        val tap = line.tapped(from, seek.fraction, slack)
        // Grabbed by the knob, it moves with the finger instead of jumping to it first.
        val apart = line.pointAt(seek.fraction) - from
        val gripped = apart.getDistance() < grip
        val held = if (gripped) apart else Offset.Zero
        var at = if (gripped) seek.fraction else tap
        val way = line.wayAt(at)
        var moving = false
        while (true) {
            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
            if (change == null || change.isConsumed) {
                if (moving) seek.cancel()
                break
            }
            if (change.changedToUpIgnoreConsumed()) {
                change.consume()
                if (moving) seek.end() else seek.jump(tap)
                break
            }
            if (!moving) {
                val by = onLine(change.position) - from
                val along = abs(by.x * way.x + by.y * way.y)
                val across = abs(by.x * way.y - by.y * way.x)
                if (across > slop && across > along) break
                moving = along > slop
            }
            if (moving) {
                change.consume()
                at = line.follow(onLine(change.position) + held, at, step, off)
                seek.move(at)
            }
        }
    }
}
