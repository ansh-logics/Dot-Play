package com.anshbhatt.dotmusic.android.data.party

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToLong

sealed interface Correction {
    data object None : Correction
    data object Play : Correction
    data class PlayAndSeek(val to: Double) : Correction
    data class Seek(val to: Double) : Correction
    data class Hold(val ms: Long) : Correction
    data object Pause : Correction
    data class PauseAndSeek(val to: Double) : Correction
}

data class DeckState(
    val position: Double,
    val playing: Boolean,
    val buffering: Boolean,
    val ended: Boolean,
)

object Timeline {
    const val DRIFT_THRESHOLD_S = 0.3
    const val PAUSED_THRESHOLD_S = 0.05
    const val MAX_HOLD_S = 2.0
    const val MIN_CORRECTION_GAP_MS = 3000L

    private const val MAX_LEAD_S = 2.0
    private const val LEAD_LEARN_GAIN = 0.5
    private const val MIN_LEARN_ERROR_S = 0.05

    fun expectedPosition(anchor: Anchor, serverNow: Long): Double {
        if (!anchor.playing) return anchor.position
        return anchor.position + max(0L, serverNow - anchor.at) / 1000.0
    }

    fun startsInMs(anchor: Anchor, serverNow: Long): Long {
        if (!anchor.playing) return 0L
        return max(0L, anchor.at - serverNow)
    }

    fun decide(
        anchor: Anchor,
        deck: DeckState,
        serverNow: Long,
        nowMs: Long,
        lastCorrectionMs: Long?,
        seekLead: Double,
    ): Correction {
        if (anchor.playing && serverNow < anchor.at) {
            return Correction.None
        }
        if (lastCorrectionMs != null && nowMs - lastCorrectionMs < MIN_CORRECTION_GAP_MS) {
            return Correction.None
        }

        val expected = expectedPosition(anchor, serverNow)
        val drift = abs(deck.position - expected)

        if (!anchor.playing) {
            val off = drift >= PAUSED_THRESHOLD_S
            return if (deck.playing) {
                if (off) Correction.PauseAndSeek(expected) else Correction.Pause
            } else {
                if (off) Correction.Seek(expected) else Correction.None
            }
        }

        if (!deck.playing) {
            if (deck.ended && expected >= deck.position - 1.0) {
                return Correction.None
            }
            return if (drift >= DRIFT_THRESHOLD_S) {
                Correction.PlayAndSeek(expected + seekLead)
            } else {
                Correction.Play
            }
        }

        if (drift < DRIFT_THRESHOLD_S) {
            return Correction.None
        }
        val ahead = deck.position - expected
        return if (ahead > 0.0 && ahead <= MAX_HOLD_S && !deck.buffering) {
            Correction.Hold((ahead * 1000.0).roundToLong())
        } else {
            Correction.Seek(expected + seekLead)
        }
    }

    fun learnLead(lead: Double, behind: Double): Double {
        if (!behind.isFinite() || abs(behind) < MIN_LEARN_ERROR_S || abs(behind) > MAX_LEAD_S * 2) {
            return lead
        }
        return (lead + behind * LEAD_LEARN_GAIN).coerceIn(0.0, MAX_LEAD_S)
    }
}
