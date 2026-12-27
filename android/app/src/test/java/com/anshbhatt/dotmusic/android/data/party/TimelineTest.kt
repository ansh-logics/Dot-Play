package com.anshbhatt.dotmusic.android.data.party

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineTest {

    private fun anchor(
        entryId: String = "e1",
        playing: Boolean = true,
        position: Double = 90.0,
        at: Long = 1000L,
    ) = Anchor(entryId = entryId, playing = playing, position = position, at = at)

    private fun deck(
        position: Double = 90.18,
        playing: Boolean = true,
        buffering: Boolean = false,
        ended: Boolean = false,
    ) = DeckState(position = position, playing = playing, buffering = buffering, ended = ended)

    private val paused = anchor(playing = false)

    private val defaultSeekLead = 0.25

    private fun decide(
        deck: DeckState = deck(),
        anchor: Anchor = anchor(),
        serverNow: Long = 1180L,
        nowMs: Long = 10_000L,
        lastCorrectionMs: Long? = 0L,
        seekLead: Double = defaultSeekLead,
    ): Correction = Timeline.decide(
        anchor = anchor,
        deck = deck,
        serverNow = serverNow,
        nowMs = nowMs,
        lastCorrectionMs = lastCorrectionMs,
        seekLead = seekLead,
    )

    // --- expectedPosition & startsInMs ---

    @Test
    fun expectedPositionAdvancesWhilePlaying() {
        assertEquals(90.18, Timeline.expectedPosition(anchor(), 1180L), 1e-5)
    }

    @Test
    fun expectedPositionHoldsWhilePaused() {
        assertEquals(90.0, Timeline.expectedPosition(paused, 999_999L), 1e-5)
    }

    @Test
    fun expectedPositionNeverGoesBelowScheduledStart() {
        assertEquals(0.0, Timeline.expectedPosition(anchor(position = 0.0, at = 5000L), 4000L), 1e-5)
        assertEquals(90.0, Timeline.expectedPosition(anchor(position = 90.0, at = 5000L), 4000L), 1e-5)
    }

    @Test
    fun startsInMsReturnsRemainingDelayOnlyForFuturePlayingAnchor() {
        assertEquals(1000L, Timeline.startsInMs(anchor(position = 0.0, at = 5000L), 4000L))
        assertEquals(0L, Timeline.startsInMs(anchor(position = 0.0, at = 1000L), 4000L))
        assertEquals(0L, Timeline.startsInMs(anchor(playing = false, position = 0.0, at = 5000L), 4000L))
    }

    // --- decide while the room is playing ---

    @Test
    fun doesNothingInSync() {
        assertEquals(Correction.None, decide())
    }

    @Test
    fun ignoresSmallDrift() {
        assertEquals(Correction.None, decide(deck = deck(position = 90.38)))
    }

    @Test
    fun seeksForwardWithLeadWhenBehind() {
        val correction = decide(deck = deck(position = 89.68))
        assertTrue(correction is Correction.Seek)
        assertEquals(90.18 + defaultSeekLead, (correction as Correction.Seek).to, 1e-5)
    }

    @Test
    fun holdsInsteadOfSeekingWhenALittleAhead() {
        val smallAhead = decide(deck = deck(position = 90.68))
        assertTrue(smallAhead is Correction.Hold)
        assertEquals(500L, (smallAhead as Correction.Hold).ms)

        val maxAhead = decide(deck = deck(position = 90.18 + Timeline.MAX_HOLD_S))
        assertTrue(maxAhead is Correction.Hold)
        assertEquals(2000L, (maxAhead as Correction.Hold).ms)
    }

    @Test
    fun seeksBackWhenTooFarAheadToWaitOut() {
        val correction = decide(deck = deck(position = 90.18 + Timeline.MAX_HOLD_S + 0.5))
        assertTrue(correction is Correction.Seek)
        assertEquals(90.18 + defaultSeekLead, (correction as Correction.Seek).to, 1e-5)
    }

    @Test
    fun doesNotHoldAPlayerThatIsStillBuffering() {
        val correction = decide(deck = deck(position = 90.68, buffering = true))
        assertTrue(correction is Correction.Seek)
        assertEquals(90.18 + defaultSeekLead, (correction as Correction.Seek).to, 1e-5)
    }

    @Test
    fun onlyPressesPlayWhenPositionIsAlreadyRight() {
        assertEquals(Correction.Play, decide(deck = deck(playing = false)))
    }

    @Test
    fun playsAndSeeksWhenStoppedAndOffPosition() {
        val correction = decide(deck = deck(playing = false, position = 60.0))
        assertTrue(correction is Correction.PlayAndSeek)
        assertEquals(90.18 + defaultSeekLead, (correction as Correction.PlayAndSeek).to, 1e-5)
    }

    @Test
    fun waitsForAScheduledStart() {
        val correction = decide(
            deck = deck(playing = false, position = 0.0),
            anchor = anchor(position = 0.0, at = 5000L),
            serverNow = 4000L,
        )
        assertEquals(Correction.None, correction)
    }

    @Test
    fun leavesEndedSongAloneUntilRoomMovesOn() {
        val correction = decide(
            deck = deck(playing = false, ended = true, position = 200.0),
            anchor = anchor(position = 200.0, at = 1000L),
            serverNow = 1100L,
        )
        assertEquals(Correction.None, correction)
    }

    @Test
    fun restartsEndedSongWhenRoomSeeksBackIntoIt() {
        val correction = decide(
            deck = deck(playing = false, ended = true, position = 200.0),
            anchor = anchor(position = 60.0, at = 1000L),
            serverNow = 1100L,
        )
        assertTrue(correction is Correction.PlayAndSeek)
        assertEquals(60.1 + defaultSeekLead, (correction as Correction.PlayAndSeek).to, 1e-5)
    }

    // --- decide while the room is paused ---

    @Test
    fun onlyPausesWhenAlreadyOnTheSpot() {
        assertEquals(
            Correction.Pause,
            decide(deck = deck(position = 90.02), anchor = paused),
        )
    }

    @Test
    fun pausesAndSeeksToExactSpotWhenOffIt() {
        val correction = decide(deck = deck(position = 90.18), anchor = paused)
        assertTrue(correction is Correction.PauseAndSeek)
        assertEquals(90.0, (correction as Correction.PauseAndSeek).to, 1e-5)
    }

    @Test
    fun linesPausedPlayerUpTightly() {
        val off = decide(deck = deck(playing = false, position = 90.1), anchor = paused)
        assertTrue(off is Correction.Seek)
        assertEquals(90.0, (off as Correction.Seek).to, 1e-5)

        val closeEnough = decide(deck = deck(playing = false, position = 90.02), anchor = paused)
        assertEquals(Correction.None, closeEnough)
    }

    // --- settling time ---

    @Test
    fun neverCorrectsTwiceWithinGapWhateverIsWrong() {
        val recent = 9000L
        assertEquals(Correction.None, decide(lastCorrectionMs = recent, deck = deck(position = 85.0)))
        assertEquals(Correction.None, decide(lastCorrectionMs = recent, deck = deck(playing = false)))
        assertEquals(Correction.None, decide(lastCorrectionMs = recent, anchor = paused))
    }

    @Test
    fun correctsAgainOnceGapHasPassedAndWhenLastCorrectionIsNull() {
        val afterGap = decide(lastCorrectionMs = 7000L, deck = deck(position = 85.0))
        assertTrue(afterGap is Correction.Seek)

        val firstEver = decide(lastCorrectionMs = null, deck = deck(position = 85.0))
        assertTrue(firstEver is Correction.Seek)
    }

    // --- learnLead ---

    @Test
    fun learnLeadMovesHalfWayTowardsWherePlayerLanded() {
        assertEquals(0.45, Timeline.learnLead(0.25, 0.4), 1e-5)
    }

    @Test
    fun learnLeadShrinksWhenPlayerLandedAhead() {
        assertEquals(0.15, Timeline.learnLead(0.25, -0.2), 1e-5)
    }

    @Test
    fun learnLeadSettlesOnSteadyErrorOverAFewSeeks() {
        var lead = 0.25
        repeat(4) {
            lead = Timeline.learnLead(lead, 0.6 - lead)
        }
        assertTrue(lead > 0.5)
        assertTrue(lead <= 0.6)
    }

    @Test
    fun learnLeadClampsBetweenZeroAndTwo() {
        assertEquals(0.0, Timeline.learnLead(0.1, -0.5), 1e-5)
        assertEquals(2.0, Timeline.learnLead(1.8, 1.5), 1e-5)
    }

    @Test
    fun learnLeadIgnoresTinyErrorsStallsAndNonFiniteValues() {
        assertEquals(0.25, Timeline.learnLead(0.25, 0.02), 1e-5)
        assertEquals(0.25, Timeline.learnLead(0.25, -0.02), 1e-5)
        assertEquals(0.25, Timeline.learnLead(0.25, 9.0), 1e-5)
        assertEquals(0.25, Timeline.learnLead(0.25, -5.0), 1e-5)
        assertEquals(0.25, Timeline.learnLead(0.25, Double.NaN), 1e-5)
        assertEquals(0.25, Timeline.learnLead(0.25, Double.POSITIVE_INFINITY), 1e-5)
    }
}
