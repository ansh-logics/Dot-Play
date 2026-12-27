package com.anshbhatt.dotmusic.android.ui.skins

enum class WheelZone { CENTER, TOP, RIGHT, BOTTOM, LEFT, OUTSIDE }

object WheelMath {
    /** Angle in degrees 0..360 of a point relative to the wheel centre; 0 = right, 90 = down (screen y grows down). */
    fun angle(dx: Float, dy: Float): Float {
        val a = Math.toDegrees(kotlin.math.atan2(dy.toDouble(), dx.toDouble())).toFloat()
        return if (a < 0f) a + 360f else a
    }

    /** Shortest signed change from [from] to [to] in degrees, in -180..180 (clockwise positive). */
    fun delta(from: Float, to: Float): Float {
        var d = (to - from) % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        return d
    }

    /** Adds [delta] to [accumulated] and returns (whole clicks of [step] degrees, what is left over). */
    fun detents(accumulated: Float, delta: Float, step: Float): Pair<Int, Float> {
        val total = accumulated + delta
        val clicks = (total / step).toInt()
        return clicks to (total - clicks * step)
    }

    /** Which part of a wheel of [radius] a point (relative to its centre) falls on; the centre button is the inner 40%. */
    fun zone(dx: Float, dy: Float, radius: Float): WheelZone {
        val r = kotlin.math.hypot(dx, dy)
        if (r > radius) return WheelZone.OUTSIDE
        if (r <= radius * 0.4f) return WheelZone.CENTER
        val a = angle(dx, dy)
        return when {
            a >= 315f || a < 45f -> WheelZone.RIGHT
            a < 135f -> WheelZone.BOTTOM
            a < 225f -> WheelZone.LEFT
            else -> WheelZone.TOP
        }
    }
}
