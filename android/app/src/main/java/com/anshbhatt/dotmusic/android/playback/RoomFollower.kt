package com.anshbhatt.dotmusic.android.playback

import android.os.SystemClock
import com.anshbhatt.dotmusic.android.data.Radio
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.data.party.Correction
import com.anshbhatt.dotmusic.android.data.party.DeckState
import com.anshbhatt.dotmusic.android.data.party.PartyClient
import com.anshbhatt.dotmusic.android.data.party.PublicState
import com.anshbhatt.dotmusic.android.data.party.QueueEntry
import com.anshbhatt.dotmusic.android.data.party.Role
import com.anshbhatt.dotmusic.android.data.party.Suggestions
import com.anshbhatt.dotmusic.android.data.party.Timeline
import com.anshbhatt.dotmusic.android.data.party.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

object RoomFollower {
    private const val TICK_MS = 500L
    private const val INITIAL_SEEK_LEAD_S = 0.25
    private const val ANSWER_WAIT_MS = 2000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var loopJob: Job? = null
    private var stateJob: Job? = null
    private var pendingPlayJob: Job? = null
    private var suggestionJob: Job? = null

    private var lastAnchorKey: String? = null
    private var lastCorrectionMs: Long? = null
    private var seekLead: Double = INITIAL_SEEK_LEAD_S
    private var awaitingLearn = false
    private var endedSentForEntry: String? = null
    private var lastSuggestedFor: String? = null

    /** This phone keeps quiet while the room plays on. */
    private var quiet = false

    /** When the room was asked to play or pause. Until it answers, what was pressed here stands. */
    private var askedAt: Long? = null

    /** What came of a press on play or pause. */
    enum class Press { DONE, ONLY_HERE, NOT_ALLOWED }

    /**
     * Play or pause: for the whole room if this person may, otherwise only on their own phone.
     */
    fun toggle(): Press {
        val roomPlays = roomPlays()
        return when {
            quiet && roomPlays -> {
                listenAgain()
                Press.DONE
            }
            PartyClient.canControl() -> {
                quiet = false
                ask(play = !roomPlays)
                Press.DONE
            }
            roomPlays -> {
                hush()
                Press.ONLY_HERE
            }
            else -> {
                quiet = false
                Press.NOT_ALLOWED
            }
        }
    }

    /** Stops the music on this phone only, until somebody presses play on it. */
    fun hush() {
        quiet = true
        pendingPlayJob?.cancel()
        pendingPlayJob = null
        QueueStore.pauseLocal()
    }

    /**
     * The player was started or stopped, and not by the room: on the lock screen, a headset, a
     * widget ([byPerson]), or because the headphones came out or another app took the sound. The
     * last two must not bring the music back a moment later, on the loudspeaker.
     */
    internal fun pressedOutside(play: Boolean, byPerson: Boolean) {
        if (play) {
            if (quiet) listenAgain()
            when {
                roomPlays() -> Unit
                PartyClient.canControl() -> ask(play = true)
                // Later, because the player is still telling its listeners about the press.
                else -> scope.launch(Dispatchers.Main) { QueueStore.pauseLocal() }
            }
        } else if (roomPlays() && !quiet) {
            if (byPerson && PartyClient.canControl()) ask(play = false) else quiet = true
        }
    }

    /** Somebody dragged the line on the lock screen: the room comes along, or the song goes back. */
    internal fun soughtOutside(positionMs: Long) {
        val serverNow = PartyClient.serverNow() ?: return
        if (PartyClient.canControl()) {
            askedAt = SystemClock.elapsedRealtime()
            PartyClient.seek(positionMs / 1000.0, serverNow)
        } else {
            lastCorrectionMs = null
        }
    }

    private fun roomPlays(): Boolean = PartyClient.state.value?.anchor?.playing == true

    private fun listenAgain() {
        quiet = false
        lastCorrectionMs = null
        scope.launch(Dispatchers.Main) { sync() }
    }

    private fun ask(play: Boolean) {
        val anchor = PartyClient.state.value?.anchor
        val serverNow = PartyClient.serverNow() ?: return
        askedAt = SystemClock.elapsedRealtime()
        if (play || anchor == null) {
            PartyClient.play(anchor?.position ?: 0.0, serverNow)
        } else {
            PartyClient.pause(Timeline.expectedPosition(anchor, serverNow))
        }
    }

    fun start() {
        stopJobs()
        quiet = false
        askedAt = null
        lastAnchorKey = null
        lastCorrectionMs = null
        seekLead = INITIAL_SEEK_LEAD_S
        awaitingLearn = false
        endedSentForEntry = null
        lastSuggestedFor = null

        // First, so that what the computer was playing is what the person goes back to.
        if (Devices.isRemote()) {
            Devices.select(Device.Phone)
        }
        QueueStore.setRoomMode(true)

        stateJob = scope.launch {
            PartyClient.state.collect {
                sync()
            }
        }
        loopJob = scope.launch {
            while (isActive) {
                delay(TICK_MS)
                sync()
            }
        }
    }

    fun stop() {
        stopJobs()
        lastAnchorKey = null
        lastCorrectionMs = null
        awaitingLearn = false
        endedSentForEntry = null
        lastSuggestedFor = null
        quiet = false
        askedAt = null
        QueueStore.setRoomMode(false)
    }

    private fun stopJobs() {
        loopJob?.cancel()
        loopJob = null
        stateJob?.cancel()
        stateJob = null
        pendingPlayJob?.cancel()
        pendingPlayJob = null
        suggestionJob?.cancel()
        suggestionJob = null
    }

    private fun sync() {
        val state = PartyClient.state.value ?: return
        val entry = state.currentEntry
        val anchor = state.anchor
        val serverNow = PartyClient.serverNow() ?: return

        if (entry == null || anchor == null) {
            pendingPlayJob?.cancel()
            pendingPlayJob = null
            QueueStore.pauseLocal()
            return
        }

        val anchorKey = "${anchor.entryId}|${anchor.playing}|${anchor.position}|${anchor.at}"
        if (anchorKey != lastAnchorKey) {
            lastAnchorKey = anchorKey
            lastCorrectionMs = null
            awaitingLearn = false
            askedAt = null
            pendingPlayJob?.cancel()
            pendingPlayJob = null
        }

        val nowMs = SystemClock.elapsedRealtime()
        val startsIn = Timeline.startsInMs(anchor, serverNow)

        if (QueueStore.session.value.current?.videoId != entry.track.videoId) {
            val song = entry.track.toSong()
            val startAt = if (anchor.playing && startsIn == 0L) {
                Timeline.expectedPosition(anchor, serverNow) + seekLead
            } else {
                anchor.position
            }
            val playNow = anchor.playing && startsIn == 0L && !quiet
            QueueStore.loadForRoom(song, (startAt * 1000.0).toLong().coerceAtLeast(0L), playNow = playNow)
            if (quiet) {
                Unit
            } else if (startsIn > 0L) {
                schedulePlay(startsIn)
            } else if (playNow) {
                awaitingLearn = true
            }
            lastCorrectionMs = nowMs
        } else if (!quiet && nowMs - (askedAt ?: -ANSWER_WAIT_MS) >= ANSWER_WAIT_MS) {
            if (anchor.playing && startsIn > 0L && pendingPlayJob == null) {
                schedulePlay(startsIn)
            }

            if (awaitingLearn && anchor.playing && serverNow >= anchor.at &&
                QueueStore.isPlayingLocal() && !QueueStore.isBufferingLocal()
            ) {
                val expected = Timeline.expectedPosition(anchor, serverNow)
                val pos = QueueStore.positionMs() / 1000.0
                seekLead = Timeline.learnLead(seekLead, expected - pos)
                awaitingLearn = false
            }

            val deck = DeckState(
                position = QueueStore.positionMs() / 1000.0,
                playing = QueueStore.isPlayingLocal(),
                buffering = QueueStore.isBufferingLocal(),
                ended = QueueStore.isEndedLocal(),
            )
            val correction = Timeline.decide(anchor, deck, serverNow, nowMs, lastCorrectionMs, seekLead)
            applyCorrection(correction, anchor.playing)
            if (correction !is Correction.None) {
                lastCorrectionMs = nowMs
            }
        }

        if (QueueStore.isEndedLocal() && endedSentForEntry != entry.entryId) {
            endedSentForEntry = entry.entryId
            PartyClient.ended(entry.entryId)
        }

        maybeSuggest(state, entry)
    }

    private fun schedulePlay(startsInMs: Long) {
        pendingPlayJob?.cancel()
        val delayMs = (startsInMs - (seekLead * 1000.0).toLong()).coerceAtLeast(0L)
        pendingPlayJob = scope.launch {
            delay(delayMs)
            QueueStore.resumeLocal()
            awaitingLearn = true
        }
    }

    private fun applyCorrection(correction: Correction, anchorPlaying: Boolean) {
        when (correction) {
            Correction.None -> Unit
            Correction.Play -> QueueStore.resumeLocal()
            is Correction.PlayAndSeek -> {
                QueueStore.seekToMs((correction.to * 1000.0).toLong().coerceAtLeast(0L))
                QueueStore.resumeLocal()
                awaitingLearn = true
            }
            is Correction.Seek -> {
                QueueStore.seekToMs((correction.to * 1000.0).toLong().coerceAtLeast(0L))
                if (anchorPlaying) awaitingLearn = true
            }
            is Correction.Hold -> {
                QueueStore.pauseLocal()
                pendingPlayJob?.cancel()
                pendingPlayJob = scope.launch {
                    delay(correction.ms)
                    QueueStore.resumeLocal()
                }
            }
            Correction.Pause -> QueueStore.pauseLocal()
            is Correction.PauseAndSeek -> {
                QueueStore.pauseLocal()
                QueueStore.seekToMs((correction.to * 1000.0).toLong().coerceAtLeast(0L))
            }
        }
    }

    private fun maybeSuggest(state: PublicState, entry: QueueEntry) {
        if (PartyClient.myRole() != Role.HOST) return
        if (!Suggestions.due(state, lastSuggestedFor)) return

        lastSuggestedFor = entry.entryId
        val seed = entry.track.toSong()
        val heard = state.queue.map { it.track.toSong() }
        val existingIds = state.queue.mapTo(HashSet()) { it.track.videoId }

        suggestionJob?.cancel()
        suggestionJob = scope.launch {
            val related = Radio.related(seed, heard = heard, cookie = null, authUser = null, limit = 10)
            val tracks = related
                .filter { it.videoId !in existingIds }
                .map { s ->
                    Track(
                        videoId = s.videoId,
                        title = s.title,
                        artist = s.artist,
                        thumb = s.thumbnail ?: "",
                        duration = s.durationSec.toDouble(),
                    )
                }
            if (tracks.isNotEmpty() && PartyClient.inRoom() && PartyClient.myRole() == Role.HOST) {
                PartyClient.queueAdd(tracks)
            }
        }
    }

    private fun Track.toSong(): Song = Song(
        videoId = videoId,
        url = "https://music.youtube.com/watch?v=$videoId",
        title = title,
        artist = artist,
        durationSec = duration.toLong().coerceAtLeast(0L),
        thumbnail = thumb.ifBlank { null },
    )
}
