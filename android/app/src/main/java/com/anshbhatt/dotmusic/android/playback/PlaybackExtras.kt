package com.anshbhatt.dotmusic.android.playback

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

sealed interface SleepTimer {
    data class At(val deadline: Long, val minutes: Int) : SleepTimer
    data object EndOfTrack : SleepTimer
}

/**
 * Pure playback speed and sleep timer calculations.
 */
object PlaybackExtras {
    val RATES: List<Float> = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
    val SLEEP_PRESETS_MIN: List<Int> = listOf(15, 30, 45, 60)
    const val SLEEP_FADE_MS = 30_000L

    fun normalizeRate(value: Any?): Float {
        val n = when (value) {
            is Number -> value.toDouble()
            is String -> value.trim().toDoubleOrNull() ?: return 1f
            else -> return 1f
        }
        if (!n.isFinite() || n <= 0.0) return 1f
        return RATES.fold(1f) { best, r ->
            if (abs(r.toDouble() - n) < abs(best.toDouble() - n)) r else best
        }
    }

    fun formatRate(rate: Float): String {
        val rounded = (rate * 100.0).roundToInt() / 100.0
        val text = if (rounded == rounded.toInt().toDouble()) {
            rounded.toInt().toString()
        } else {
            String.format(Locale.US, "%.2f", rounded).trimEnd('0').trimEnd('.')
        }
        return "${text}×"
    }

    fun sleepAfter(minutes: Int, now: Long): SleepTimer.At {
        val m = minutes.coerceIn(1, 720)
        return SleepTimer.At(deadline = now + m * 60_000L, minutes = m)
    }

    fun sleepRemainingMs(timer: SleepTimer?, now: Long): Long? = when (timer) {
        is SleepTimer.At -> max(0L, timer.deadline - now)
        SleepTimer.EndOfTrack, null -> null
    }

    fun sleepFadeGain(remainingMs: Long?): Float {
        if (remainingMs == null || remainingMs >= SLEEP_FADE_MS) return 1f
        if (remainingMs <= 0L) return 0f
        return sin((remainingMs.toDouble() / SLEEP_FADE_MS) * (PI / 2.0)).toFloat()
    }

    fun formatSleepRemaining(ms: Long): String {
        val total = ceil(ms / 1000.0).toLong().coerceAtLeast(0L)
        if (total >= 10L * 60L) {
            val mins = ceil(total / 60.0).toLong()
            return "$mins min"
        }
        val m = total / 60L
        val s = total % 60L
        return "$m:${s.toString().padStart(2, '0')}"
    }
}
