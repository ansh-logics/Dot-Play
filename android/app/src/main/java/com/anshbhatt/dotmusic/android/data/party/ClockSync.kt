package com.anshbhatt.dotmusic.android.data.party

data class ClockSample(
    val sent: Double,
    val received: Double,
    val server: Long,
)

object ClockSync {
    const val MAX_SAMPLES = 6

    fun offset(sample: ClockSample): Double {
        val rtt = sample.received - sample.sent
        return sample.server - (sample.sent + rtt / 2.0)
    }

    fun bestOffset(samples: List<ClockSample>): Double? {
        if (samples.isEmpty()) return null
        var best = samples[0]
        var bestRtt = best.received - best.sent
        for (i in 1 until samples.size) {
            val sample = samples[i]
            val rtt = sample.received - sample.sent
            if (rtt < bestRtt) {
                best = sample
                bestRtt = rtt
            }
        }
        return offset(best)
    }
}
