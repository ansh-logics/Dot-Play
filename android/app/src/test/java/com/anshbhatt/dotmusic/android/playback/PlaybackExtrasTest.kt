package com.anshbhatt.dotmusic.android.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.sqrt

class PlaybackExtrasTest {

    @Test
    fun snapsToAnOfferedSpeed() {
        assertEquals(1.25f, PlaybackExtras.normalizeRate(1.3), 1e-6f)
        assertEquals(2f, PlaybackExtras.normalizeRate(5), 1e-6f)
        assertEquals(0.5f, PlaybackExtras.normalizeRate(0.1), 1e-6f)
        assertEquals(1.5f, PlaybackExtras.normalizeRate("1.5"), 1e-6f)
    }

    @Test
    fun fallsBackToNormalForJunk() {
        assertEquals(1f, PlaybackExtras.normalizeRate(Double.NaN), 1e-6f)
        assertEquals(1f, PlaybackExtras.normalizeRate(-1), 1e-6f)
        assertEquals(1f, PlaybackExtras.normalizeRate(null), 1e-6f)
    }

    @Test
    fun formatsWithoutTrailingZeros() {
        assertEquals("1×", PlaybackExtras.formatRate(1f))
        assertEquals("1.25×", PlaybackExtras.formatRate(1.25f))
        assertEquals("0.5×", PlaybackExtras.formatRate(0.5f))
    }

    @Test
    fun setsADeadlineClampedToOneMinuteThroughTwelveHours() {
        assertEquals(
            SleepTimer.At(deadline = 1000L + 30L * 60_000L, minutes = 30),
            PlaybackExtras.sleepAfter(30, 1000L),
        )
        assertEquals(1, PlaybackExtras.sleepAfter(0, 0L).minutes)
        assertEquals(720, PlaybackExtras.sleepAfter(10_000, 0L).minutes)
    }

    @Test
    fun countsDownFromTheDeadlineAndNeverBelowZero() {
        val timer = PlaybackExtras.sleepAfter(15, 0L)
        assertEquals(14L * 60_000L, PlaybackExtras.sleepRemainingMs(timer, 60_000L))
        assertEquals(0L, PlaybackExtras.sleepRemainingMs(timer, 99L * 60_000L))
        assertNull(PlaybackExtras.sleepRemainingMs(SleepTimer.EndOfTrack, 0L))
        assertNull(PlaybackExtras.sleepRemainingMs(null, 0L))
    }

    @Test
    fun fadesOnlyInTheLastThirtySeconds() {
        assertEquals(1f, PlaybackExtras.sleepFadeGain(null), 1e-6f)
        assertEquals(1f, PlaybackExtras.sleepFadeGain(PlaybackExtras.SLEEP_FADE_MS + 1L), 1e-6f)
        assertEquals(sqrt(0.5).toFloat(), PlaybackExtras.sleepFadeGain(PlaybackExtras.SLEEP_FADE_MS / 2L), 1e-5f)
        assertEquals(0f, PlaybackExtras.sleepFadeGain(0L), 1e-6f)
    }

    @Test
    fun showsMinutesThenMinutesAndSeconds() {
        assertEquals("29 min", PlaybackExtras.formatSleepRemaining(28L * 60_000L + 1L))
        assertEquals("4:05", PlaybackExtras.formatSleepRemaining(4L * 60_000L + 5_000L))
        assertEquals("0:09", PlaybackExtras.formatSleepRemaining(8_200L))
    }
}
