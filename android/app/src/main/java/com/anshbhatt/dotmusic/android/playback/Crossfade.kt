package com.anshbhatt.dotmusic.android.playback

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class CrossfadeStep { WAIT, PREPARE, FADE }

/**
 * Pure timing and equal-power volume maths for crossfading between tracks.
 */
object Crossfade {
    val CHOICES: List<Int> = listOf(0, 3, 6, 9, 12)
    const val MIN_TRACK_S = 30.0
    const val PREPARE_LEAD_S = 15.0
    const val HANDOFF_AT = 0.5
    const val HANDOFF_GUARD_S = 0.4

    fun normalize(value: Any?): Int {
        val n = when (value) {
            is Int -> value
            is Number -> {
                val d = value.toDouble()
                if (d.isFinite() && d == d.toInt().toDouble()) d.toInt() else return 0
            }
            is String -> {
                val trimmed = value.trim()
                trimmed.toIntOrNull() ?: trimmed.toDoubleOrNull()?.let { d ->
                    if (d.isFinite() && d == d.toInt().toDouble()) d.toInt() else null
                } ?: return 0
            }
            else -> return 0
        }
        return if (n in CHOICES) n else 0
    }

    /**
     * Equal-power (outgoing, incoming) volumes at [progress] (clamped 0..1), scaled to [volume].
     */
    fun volumes(progress: Double, volume: Float): Pair<Float, Float> {
        val p = progress.coerceIn(0.0, 1.0)
        val angle = p * (PI / 2.0)
        return (volume * cos(angle)).toFloat() to (volume * sin(angle)).toFloat()
    }

    /**
     * Real seconds left in the track at playback [rate].
     */
    fun secondsLeft(position: Double, duration: Double, rate: Double): Double {
        if (!(duration > 0.0)) return Double.POSITIVE_INFINITY
        val effectiveRate = if (rate > 0.0) rate else 1.0
        return max(0.0, duration - position) / effectiveRate
    }

    fun step(fade: Int, position: Double, duration: Double, rate: Double): CrossfadeStep {
        if (fade <= 0 || !(duration >= MIN_TRACK_S)) return CrossfadeStep.WAIT
        val left = secondsLeft(position, duration, rate)
        if (left <= fade.toDouble()) return CrossfadeStep.FADE
        if (left <= fade.toDouble() + PREPARE_LEAD_S) return CrossfadeStep.PREPARE
        return CrossfadeStep.WAIT
    }

    /**
     * Fade length capped so it never covers more than a third of a short incoming track.
     */
    fun span(fade: Int, incomingDuration: Double): Double {
        val cap = if (incomingDuration > 0.0) incomingDuration / 3.0 else Double.POSITIVE_INFINITY
        return max(0.5, min(fade.toDouble(), cap))
    }

    /**
     * Fade progress (0..1) driven by incoming playback, or pushed on as the outgoing track ends.
     */
    fun progress(incomingPlayed: Double, outgoingLeft: Double, span: Double): Double {
        val byIncoming = incomingPlayed / span
        val byEnd = if (outgoingLeft.isFinite()) (span - outgoingLeft) / span else 0.0
        return min(1.0, max(0.0, max(byIncoming, byEnd)))
    }
}
