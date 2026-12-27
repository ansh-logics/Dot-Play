package com.anshbhatt.dotmusic.android.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class CrossfadeTest {

    @Test
    fun crossesVolumesOnAnEqualPowerCurve() {
        val (out0, in0) = Crossfade.volumes(0.0, 80f)
        assertEquals(80f, out0, 0.01f)
        assertEquals(0f, in0, 0.01f)

        val (out1, in1) = Crossfade.volumes(1.0, 80f)
        assertEquals(0f, out1, 0.01f)
        assertEquals(80f, in1, 0.01f)

        // Halfway, each is at about 70.71%, not 50%: the sum of their power stays the same.
        val (outHalf, inHalf) = Crossfade.volumes(0.5, 100f)
        assertEquals(70.71f, outHalf, 0.01f)
        assertEquals(70.71f, inHalf, 0.01f)

        val (outClamped, inClamped) = Crossfade.volumes(2.0, 50f)
        assertEquals(0f, outClamped, 0.01f)
        assertEquals(50f, inClamped, 0.01f)
    }

    @Test
    fun countsRealSecondsLeftAtThePlaybackSpeed() {
        assertEquals(30.0, Crossfade.secondsLeft(170.0, 200.0, 1.0), 1e-6)
        assertEquals(15.0, Crossfade.secondsLeft(170.0, 200.0, 2.0), 1e-6)
        assertEquals(Double.POSITIVE_INFINITY, Crossfade.secondsLeft(10.0, 0.0, 1.0), 0.0)
    }

    @Test
    fun preparesTheNextSongAheadThenFades() {
        fun at(position: Double): CrossfadeStep =
            Crossfade.step(fade = 6, position = position, duration = 200.0, rate = 1.0)

        assertEquals(CrossfadeStep.WAIT, at(100.0))
        assertEquals(CrossfadeStep.PREPARE, at(180.0))
        assertEquals(CrossfadeStep.FADE, at(194.0))
    }

    @Test
    fun staysOffWhenSettingIsOffOrSongIsShort() {
        assertEquals(CrossfadeStep.WAIT, Crossfade.step(fade = 0, position = 195.0, duration = 200.0, rate = 1.0))
        assertEquals(CrossfadeStep.WAIT, Crossfade.step(fade = 6, position = 20.0, duration = 25.0, rate = 1.0))
        assertEquals(CrossfadeStep.WAIT, Crossfade.step(fade = 6, position = 0.0, duration = 0.0, rate = 1.0))
    }

    @Test
    fun onlyAcceptsOfferedLengths() {
        assertEquals(6, Crossfade.normalize("6"))
        assertEquals(0, Crossfade.normalize(7))
        assertEquals(0, Crossfade.normalize(null))
    }

    @Test
    fun followsTheIncomingSongNotTheWallClock() {
        // Still buffering: the blend waits, the current song stays loud.
        assertEquals(0.0, Crossfade.progress(incomingPlayed = 0.0, outgoingLeft = 6.0, span = 6.0), 1e-6)
        assertEquals(0.5, Crossfade.progress(incomingPlayed = 3.0, outgoingLeft = 5.0, span = 6.0), 1e-6)
        // The current song is running out: pushed on so it reaches silence at its end.
        assertEquals(0.75, Crossfade.progress(incomingPlayed = 1.0, outgoingLeft = 1.5, span = 6.0), 1e-6)
        assertEquals(1.0, Crossfade.progress(incomingPlayed = 9.0, outgoingLeft = 0.0, span = 6.0), 1e-6)
    }

    @Test
    fun keepsAShortNextSongFromBeingSwallowedByTheFade() {
        assertEquals(12.0, Crossfade.span(12, 240.0), 1e-6)
        assertEquals(6.0, Crossfade.span(12, 18.0), 1e-6)
        assertEquals(6.0, Crossfade.span(6, 0.0), 1e-6)
    }
}
