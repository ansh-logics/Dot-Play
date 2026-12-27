package com.anshbhatt.dotmusic.android.playback

/** The queue as it was left, and where in its song. */
data class SavedQueue(val session: QueueSession, val positionMs: Long)

/**
 * Where to pick a song up again that was left at [positionMs]: from the beginning when it had
 * hardly started or had all but ended. [durationMs] is 0 when it isn't known.
 */
internal fun resumeAt(positionMs: Long, durationMs: Long): Long = when {
    positionMs < 5_000L -> 0L
    durationMs > 0L && positionMs > durationMs - 10_000L -> 0L
    else -> positionMs
}
