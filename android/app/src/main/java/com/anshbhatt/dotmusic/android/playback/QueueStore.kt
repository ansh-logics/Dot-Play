package com.anshbhatt.dotmusic.android.playback

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.anshbhatt.dotmusic.android.data.BlockedArtists
import com.anshbhatt.dotmusic.android.data.History
import com.anshbhatt.dotmusic.android.data.HistoryStore
import com.anshbhatt.dotmusic.android.data.Radio
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.data.scrobble.Scrobbler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.random.Random

object QueueStore {

    /** The preferences file the queue is kept in. */
    const val PREFS = "dot_queue"
    private const val KEY_SESSION = "session"
    private const val KEY_POSITION = "position"
    private const val KEY_POSITION_OF = "position_of"
    private const val KEY_CROSSFADE = "crossfade"
    private const val KEY_RATE = "rate"
    private const val MAX_PERSISTED_UPCOMING = 200
    private const val MAX_RECOMMENDED_RING = 200
    private const val MAX_CONSECUTIVE_ERRORS = 5
    private const val PREVIOUS_RESTART_MS = 3000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _session = MutableStateFlow(QueueSession())
    val session: StateFlow<QueueSession> = _session.asStateFlow()

    private val _repeat = MutableStateFlow(RepeatMode.OFF)
    val repeat: StateFlow<RepeatMode> = _repeat.asStateFlow()

    private val _shuffle = MutableStateFlow(false)
    val shuffle: StateFlow<Boolean> = _shuffle.asStateFlow()

    private val _autoplay = MutableStateFlow(true)
    val autoplay: StateFlow<Boolean> = _autoplay.asStateFlow()

    private val _crossfade = MutableStateFlow(0)
    val crossfade: StateFlow<Int> = _crossfade.asStateFlow()

    private val _rate = MutableStateFlow(1f)
    val rate: StateFlow<Float> = _rate.asStateFlow()

    private val _sleep = MutableStateFlow<SleepTimer?>(null)
    val sleep: StateFlow<SleepTimer?> = _sleep.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var player: ExoPlayer? = null
    private var prefs: SharedPreferences? = null
    private var newPlayer: (() -> ExoPlayer)? = null
    private var setSessionPlayer: ((Player) -> Unit)? = null
    private var remotePlayer: RemotePlayer? = null
    private var auth: (() -> Pair<String?, String?>)? = null
    private var pendingStart = false
    private var pendingSeekMs: Long? = null
    private var savedOrder: List<String> = emptyList()

    /** What the last remove or clear took out, and from where. */
    private var takenOut: List<Pair<Int, QueuedSong>> = emptyList()
    private var consecutiveErrors = 0
    private var prefetchedForVideoId: String? = null
    private var prefetchJob: Job? = null
    private var radioPlayJob: Job? = null
    private var prefetchObserverJob: Job? = null
    private var recordedFor: String? = null
    private var roomMode = false

    /** What the person was listening to, put aside while a room decides what plays. */
    private class OwnQueue(val session: QueueSession, val positionMs: Long, val rate: Float)
    private var own: OwnQueue? = null

    /** True while [RoomFollower] works the player, so that its pauses aren't taken for somebody's. */
    private var byRoom = false
    private var tickJob: Job? = null
    private var extrasJob: Job? = null
    private val recommendedRing = ArrayDeque<String>(MAX_RECOMMENDED_RING)

    private var spare: ExoPlayer? = null
    private var incoming: ExoPlayer? = null
    private var outgoing: ExoPlayer? = null
    private var preparedFor: String? = null
    private var noFadeFor: String? = null
    private var fading = false
    private var handedOff = false
    private var fadeJob: Job? = null

    private val incomingErrorListener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            noFadeFor = preparedFor
            discardIncoming()
        }
    }

    // Only the active player holds audio focus. The incoming one plays without it during the fade,
    // otherwise Android would tell the outgoing player it lost focus and pause it mid-fade.
    private val musicAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build()

    private val fadeGuard = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // The song ran out before the next one had taken over, so it takes over now.
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && fading && !handedOff) handOff()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying && fading && !handedOff) {
                cancelCrossfade()
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK && fading && !handedOff) {
                cancelCrossfade()
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (roomMode) return
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT ||
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED
            ) {
                return
            }
            val s = _session.value
            val on = s.upcoming.firstOrNull { it.song.videoId == mediaItem?.mediaId }?.song
            if (on != null) {
                consecutiveErrors = 0
                val advanced = if (on == s.upcoming.first().song) {
                    QueueManager.advance(s, _repeat.value).session
                } else {
                    // Picked further down the queue in a car or on a watch: the same as a tap on it here.
                    QueueManager.playTrack(s, on, context = s.upcoming.map { it.song }, keepUserQueuedOnly = true)
                }
                updateSession(advanced)
                recordedFor = recordedFor?.takeIf { it == advanced.current?.videoId }
                syncUpcoming()
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && _sleep.value is SleepTimer.EndOfTrack) {
                    player?.pause()
                    _sleep.value = null
                    emitMessage("Sleep timer: stopped after the song.")
                }
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (roomMode && !byRoom) {
                RoomFollower.pressedOutside(playWhenReady, byPerson = reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_READY -> {
                    consecutiveErrors = 0
                    pendingSeekMs?.let { ms ->
                        pendingSeekMs = null
                        player?.seekTo(ms)
                    }
                }
                Player.STATE_ENDED -> {
                    if (_sleep.value is SleepTimer.EndOfTrack) {
                        _sleep.value = null
                        if (roomMode) RoomFollower.hush()
                        emitMessage("Sleep timer: stopped after the song.")
                    } else if (!roomMode && _session.value.upcoming.isEmpty() && _autoplay.value) {
                        fetchRadioAndPlay()
                    }
                }
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK && (fading || preparedFor != null || incoming != null)) {
                cancelCrossfade()
            }
            if (reason == Player.DISCONTINUITY_REASON_SEEK && roomMode && !byRoom) RoomFollower.soughtOutside(newPosition.positionMs)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) savePosition()
            if (!isPlaying && (fading || preparedFor != null || incoming != null)) {
                cancelCrossfade()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            // The song that was left on couldn't be got ready. Nobody asked for music, so nothing
            // starts and the queue stays where it is; pressing play tries again.
            if (player?.playWhenReady != true) return
            consecutiveErrors++
            if (consecutiveErrors < MAX_CONSECUTIVE_ERRORS) {
                next()
            } else {
                consecutiveErrors = 0
                player?.stop()
                emitMessage("Couldn't play these songs")
            }
        }
    }

    fun attach(
        player: ExoPlayer,
        prefs: SharedPreferences,
        newPlayer: () -> ExoPlayer,
        setSessionPlayer: (Player) -> Unit,
        auth: () -> Pair<String?, String?>,
    ) {
        this.player?.removeListener(playerListener)
        this.player = player
        this.prefs = prefs
        this.newPlayer = newPlayer
        this.setSessionPlayer = setSessionPlayer
        this.auth = auth

        val cf = Crossfade.normalize(prefs.getInt(KEY_CROSSFADE, 0))
        val r = if (roomMode) 1f else PlaybackExtras.normalizeRate(prefs.getFloat(KEY_RATE, 1f))
        _crossfade.value = cf
        _rate.value = r
        player.setPlaybackSpeed(r)
        applyVolumes()

        player.repeatMode = if (_repeat.value == RepeatMode.ONE) {
            Player.REPEAT_MODE_ONE
        } else {
            Player.REPEAT_MODE_OFF
        }
        player.shuffleModeEnabled = _shuffle.value
        player.addListener(playerListener)

        val currentSession = _session.value
        val isEmpty = currentSession.current == null &&
            currentSession.upcoming.isEmpty() &&
            currentSession.history.isEmpty()

        if (isEmpty && !pendingStart) {
            val restored = loadSession(prefs)
            _session.value = restored
            if (restored.current != null) {
                player.playWhenReady = false
                player.setMediaItems(playlistItems(restored), 0, savedPosition(prefs, restored))
            }
        } else if (pendingStart) {
            startCurrent()
        } else if (player.mediaItemCount == 0 && currentSession.current != null) {
            player.playWhenReady = false
            player.setMediaItems(playlistItems(currentSession), 0, savedPosition(prefs, currentSession))
        }

        startPrefetchObserver()

        tickJob?.cancel()
        tickJob = scope.launch {
            var ticks = 0
            while (isActive) {
                delay(2000)
                checkRecord()
                // Now and then while it plays too, in case the phone ends the app without a word.
                if (++ticks % 5 == 0 && isPlayingLocal()) savePosition()
            }
        }

        extrasJob?.cancel()
        extrasJob = scope.launch {
            while (isActive) {
                delay(250)
                extrasTick()
            }
        }
    }

    /**
     * Loads the song that was left on, so that it starts at once. Not part of [attach], because
     * the phone also starts the service only to ask what was last on.
     */
    fun warmUp() {
        val p = player ?: return
        if (p.playbackState == Player.STATE_IDLE && p.mediaItemCount > 0) p.prepare()
    }

    fun detach() {
        savePosition()
        cancelCrossfade()
        incoming?.let {
            it.removeListener(incomingErrorListener)
            it.stop()
            it.release()
        }
        incoming = null
        spare?.let {
            it.stop()
            it.release()
        }
        spare = null
        player?.removeListener(playerListener)
        // The service lets go of the player its session has: the computer's, not this one.
        if (remotePlayer != null) player?.release()
        player = null
        remotePlayer?.dispose()
        remotePlayer = null
        prefs = null
        newPlayer = null
        setSessionPlayer = null
        auth = null
        prefetchJob?.cancel()
        prefetchJob = null
        prefetchedForVideoId = null
        radioPlayJob?.cancel()
        radioPlayJob = null
        prefetchObserverJob?.cancel()
        prefetchObserverJob = null
        tickJob?.cancel()
        tickJob = null
        extrasJob?.cancel()
        extrasJob = null
    }

    fun setCrossfade(seconds: Int) {
        val normalized = Crossfade.normalize(seconds)
        _crossfade.value = normalized
        prefs?.edit()?.putInt(KEY_CROSSFADE, normalized)?.apply()
        if (normalized == 0) {
            cancelCrossfade()
        }
    }

    fun setRate(r: Float) {
        val normalized = PlaybackExtras.normalizeRate(r)
        _rate.value = normalized
        if (!roomMode) prefs?.edit()?.putFloat(KEY_RATE, normalized)?.apply()
        player?.setPlaybackSpeed(normalized)
        incoming?.setPlaybackSpeed(normalized)
    }

    fun setSleepMinutes(minutes: Int) {
        val timer = PlaybackExtras.sleepAfter(minutes, System.currentTimeMillis())
        _sleep.value = timer
        val remaining = PlaybackExtras.sleepRemainingMs(timer, System.currentTimeMillis())
        if (remaining != null && remaining <= 60_000L) {
            cancelCrossfade()
        }
        applyVolumes()
    }

    fun setSleepEndOfTrack() {
        _sleep.value = SleepTimer.EndOfTrack
        cancelCrossfade()
        applyVolumes()
    }

    fun cancelSleep() {
        _sleep.value = null
        applyVolumes()
    }

    fun playFrom(songs: List<Song>, index: Int) {
        cancelCrossfade()
        if (index !in songs.indices) return
        val chosen = songs[index]
        if (!QueueManager.isValid(chosen)) return

        radioPlayJob?.cancel()
        consecutiveErrors = 0

        var next = QueueManager.playTrack(
            session = _session.value,
            song = chosen,
            context = songs,
            keepUserQueuedOnly = true,
        )
        if (_shuffle.value) {
            savedOrder = next.upcoming.map { it.song.videoId }
            val firstNonUser = next.upcoming.indexOfFirst { !it.userQueued }
            if (firstNonUser != -1) {
                next = QueueManager.shuffle(next, from = firstNonUser, random = Random.Default)
            }
        } else {
            savedOrder = emptyList()
        }
        updateSession(next)
        startCurrent()
    }

    /** Plays one song at once and leaves what is waiting as it is. */
    fun playAlone(song: Song) {
        if (!QueueManager.isValid(song)) return
        cancelCrossfade()
        radioPlayJob?.cancel()
        consecutiveErrors = 0
        updateSession(QueueManager.playAlone(_session.value, song))
        startCurrent()
    }

    /** Plays a song out of the queue. The others stay where they are. */
    fun playQueued(index: Int) {
        playAlone(_session.value.upcoming.getOrNull(index)?.song ?: return)
    }

    fun playNext(song: Song) {
        val result = QueueManager.playNext(_session.value, song)
        if (!result.accepted) {
            emitMessage("Already in your queue")
            return
        }
        if (result.playedNow) {
            cancelCrossfade()
            updateSession(result.session)
            consecutiveErrors = 0
            startCurrent()
        } else {
            updateSession(result.session)
            syncUpcoming()
            emitMessage("Playing next")
        }
    }

    fun addToQueue(song: Song) {
        val result = QueueManager.addToUpcoming(_session.value, song)
        if (!result.accepted) {
            emitMessage("Already in your queue")
            return
        }
        updateSession(result.session)
        syncUpcoming()
        emitMessage("Added to queue")
    }

    fun remove(index: Int) {
        cancelCrossfade()
        val s = _session.value
        val next = QueueManager.remove(s, index)
        if (next == s) return
        takenOut = listOf(index to s.upcoming[index])
        updateSession(next)
        syncUpcoming()
    }

    /** Puts what was last removed or cleared from the queue back in its place. */
    fun undoRemove() {
        val back = takenOut
        takenOut = emptyList()
        val next = QueueManager.restore(_session.value, back)
        if (next == _session.value) return
        cancelCrossfade()
        updateSession(next)
        syncUpcoming()
    }

    fun move(from: Int, to: Int) {
        cancelCrossfade()
        val next = QueueManager.reorder(_session.value, from, to)
        if (next == _session.value) return
        updateSession(next)
        syncUpcoming()
    }

    fun clear() {
        cancelCrossfade()
        val s = _session.value
        val next = QueueManager.clear(s)
        if (next == s) return
        takenOut = s.upcoming.mapIndexed { i, item -> i to item }
        updateSession(next)
        syncUpcoming()
    }

    fun next() {
        cancelCrossfade()
        var s = _session.value
        val cur = s.current
        if (_repeat.value == RepeatMode.ALL && cur != null && QueueManager.isValid(cur)) {
            if (s.upcoming.none { it.song.videoId == cur.videoId }) {
                s = s.copy(upcoming = s.upcoming + QueuedSong(cur))
            }
        }
        if (s.upcoming.isNotEmpty()) {
            radioPlayJob?.cancel()
            val nextSession = QueueManager.playTrack(s, s.upcoming[0].song)
            updateSession(nextSession)
            startCurrent()
        } else if (_autoplay.value) {
            fetchRadioAndPlay()
        }
    }

    fun previous() {
        cancelCrossfade()
        val p = player
        if (p != null && p.currentPosition > PREVIOUS_RESTART_MS) {
            p.seekTo(0L)
            return
        }
        val s = _session.value
        if (s.history.isNotEmpty()) {
            radioPlayJob?.cancel()
            consecutiveErrors = 0
            // With shuffle off again, the song that goes back in the queue comes before the others.
            val leaving = s.current?.videoId
            if (_shuffle.value && leaving != null && leaving !in savedOrder) savedOrder = listOf(leaving) + savedOrder
            val nextSession = QueueManager.rewind(s, s.history.last())
            updateSession(nextSession)
            startCurrent()
        } else {
            p?.seekTo(0L)
        }
    }

    fun toggleShuffle() {
        cancelCrossfade()
        val newShuffle = !_shuffle.value
        _shuffle.value = newShuffle
        player?.shuffleModeEnabled = newShuffle
        val s = _session.value
        val nextSession = if (newShuffle) {
            savedOrder = s.upcoming.map { it.song.videoId }
            QueueManager.shuffle(s, 0, Random.Default)
        } else {
            val restored = QueueManager.unshuffle(s, savedOrder)
            savedOrder = emptyList()
            restored
        }
        updateSession(nextSession)
        syncUpcoming()
    }

    fun cycleRepeat() {
        val nextRepeat = when (_repeat.value) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        _repeat.value = nextRepeat
        player?.repeatMode = if (nextRepeat == RepeatMode.ONE) {
            Player.REPEAT_MODE_ONE
        } else {
            Player.REPEAT_MODE_OFF
        }
    }

    fun setAutoplay(on: Boolean) {
        if (!on) {
            cancelCrossfade()
        }
        _autoplay.value = on
    }

    /** Hands the player to a room, and afterwards takes up the person's own queue where they left it. */
    fun setRoomMode(on: Boolean) {
        if (on == roomMode) return
        if (on) {
            cancelCrossfade()
            prefetchJob?.cancel()
            radioPlayJob?.cancel()
            savePosition()
            own = OwnQueue(_session.value, pendingSeekMs ?: positionMs(), _rate.value)
            pendingSeekMs = null
            roomMode = true
            setRate(1f)
        } else {
            forRoom { player?.pause() }
            roomMode = false
            val back = own ?: return
            own = null
            setRate(back.rate)
            if (back.session.current == null) return
            _session.value = back.session
            player?.setMediaItems(playlistItems(back.session), 0, back.positionMs)
            player?.prepare()
        }
    }

    private inline fun forRoom(work: () -> Unit) {
        byRoom = true
        try {
            work()
        } finally {
            byRoom = false
        }
    }

    fun loadForRoom(song: Song, positionMs: Long, playNow: Boolean) {
        _session.value = QueueSession(history = _session.value.history, current = song, upcoming = emptyList())
        val p = player ?: return
        forRoom {
            p.setMediaItems(listOf(song.toMediaItem()), 0, positionMs)
            p.prepare()
            p.playWhenReady = playNow
        }
    }

    fun pauseLocal() {
        cancelCrossfade()
        forRoom { player?.pause() }
    }

    fun resumeLocal() = forRoom {
        warmUp()
        player?.play()
    }

    fun seekToMs(ms: Long) = forRoom { player?.seekTo(ms) }

    fun isPlayingLocal(): Boolean = player?.isPlaying == true

    fun isBufferingLocal(): Boolean = player?.playbackState == Player.STATE_BUFFERING

    fun isEndedLocal(): Boolean = player?.playbackState == Player.STATE_ENDED

    fun useRemotePlayer() {
        cancelCrossfade()
        player?.pause()
        val rp = remotePlayer ?: RemotePlayer().also { remotePlayer = it }
        setSessionPlayer?.invoke(rp)
    }

    fun useLocalPlayer() {
        remotePlayer?.let {
            it.dispose()
            remotePlayer = null
        }
        player?.let { setSessionPlayer?.invoke(it) }
    }

    fun positionMs(): Long = (player?.currentPosition ?: 0L).coerceAtLeast(0L)

    fun seekWhenReady(ms: Long) {
        pendingSeekMs = ms
    }

    private fun extrasTick() {
        val now = System.currentTimeMillis()
        val remaining = PlaybackExtras.sleepRemainingMs(_sleep.value, now)
        if (remaining == 0L) {
            cancelCrossfade()
            val wasPlaying = player?.isPlaying == true
            if (roomMode) RoomFollower.hush() else player?.pause()
            _sleep.value = null
            applyVolumes()
            if (wasPlaying) {
                emitMessage("Sleep timer: playback paused.")
            }
        } else {
            applyVolumes()
        }

        if (!fading && crossfadeAllowed()) {
            val active = player ?: return
            val durMs = active.duration
            if (durMs > 0L && durMs != C.TIME_UNSET) {
                val posSec = active.currentPosition.coerceAtLeast(0L) / 1000.0
                val durSec = durMs / 1000.0
                when (Crossfade.step(_crossfade.value, posSec, durSec, _rate.value.toDouble())) {
                    CrossfadeStep.PREPARE -> prepareIncoming()
                    CrossfadeStep.FADE -> {
                        prepareIncoming()
                        if (incomingReady()) startFade()
                    }
                    CrossfadeStep.WAIT -> Unit
                }
            }
        }
        Scrobbler.onPlayback(_session.value.current, (player?.currentPosition ?: 0L) / 1000.0, player?.isPlaying == true)
    }

    private fun sleepGain(now: Long = System.currentTimeMillis()): Float {
        val remaining = PlaybackExtras.sleepRemainingMs(_sleep.value, now)
        return PlaybackExtras.sleepFadeGain(remaining)
    }

    private fun applyVolumes() {
        if (fading) return
        val gain = sleepGain()
        player?.volume = gain
        incoming?.volume = 0f
    }

    private fun crossfadeAllowed(): Boolean {
        if (roomMode) return false
        if (_crossfade.value <= 0) return false
        val active = player ?: return false
        if (!active.isPlaying) return false
        val dur = active.duration
        if (dur <= 0L || dur == C.TIME_UNSET) return false
        val s = _session.value
        val current = s.current ?: return false
        if (_repeat.value == RepeatMode.ONE) return false
        val sl = _sleep.value
        if (sl is SleepTimer.EndOfTrack) return false
        if (sl is SleepTimer.At) {
            val remaining = PlaybackExtras.sleepRemainingMs(sl, System.currentTimeMillis()) ?: 0L
            if (remaining <= 60_000L) return false
        }
        val next = s.upcoming.firstOrNull() ?: return false
        if (next.song.videoId == current.videoId) return false
        if (next.song.videoId == noFadeFor) return false
        return true
    }

    private fun prepareIncoming() {
        val s = _session.value
        val next = s.upcoming.firstOrNull() ?: return
        val nextId = next.song.videoId
        if (preparedFor == nextId && incoming != null) return
        if (incoming != null) {
            discardIncoming()
        }
        val build = newPlayer ?: return
        val inc = spare ?: build()
        spare = null
        incoming = inc
        preparedFor = nextId
        inc.setAudioAttributes(musicAttributes, false)
        inc.setPlaybackSpeed(_rate.value)
        inc.volume = 0f
        inc.playWhenReady = false
        inc.addListener(incomingErrorListener)
        inc.setMediaItems(s.upcoming.map { it.song.toMediaItem() }, 0, 0L)
        inc.prepare()
    }

    private fun incomingReady(): Boolean {
        val inc = incoming ?: return false
        val nextId = _session.value.upcoming.firstOrNull()?.song?.videoId ?: return false
        return preparedFor == nextId && inc.playbackState == Player.STATE_READY
    }

    @OptIn(UnstableApi::class)
    private fun startFade() {
        val out = player ?: return
        val inc = incoming ?: return
        fading = true
        outgoing = out
        handedOff = false

        // It may not go on to the next song by itself. That song stays in its list, though: without
        // one the phone's controls lose their "next" for as long as this player is the one they show.
        out.pauseAtEndOfMediaItems = true
        out.removeListener(playerListener)
        out.addListener(fadeGuard)
        inc.play()

        fadeJob?.cancel()
        fadeJob = scope.launch {
            while (isActive) {
                val incDurMs = inc.duration
                val incDurSec = if (incDurMs > 0L && incDurMs != C.TIME_UNSET) incDurMs / 1000.0 else 0.0
                val span = Crossfade.span(_crossfade.value, incDurSec)
                val incomingPlayed = inc.currentPosition.coerceAtLeast(0L) / 1000.0
                val outDurMs = out.duration
                val outDurSec = if (outDurMs > 0L && outDurMs != C.TIME_UNSET) outDurMs / 1000.0 else 0.0
                val outgoingLeft = Crossfade.secondsLeft(
                    out.currentPosition.coerceAtLeast(0L) / 1000.0,
                    outDurSec,
                    _rate.value.toDouble(),
                )
                val p = Crossfade.progress(incomingPlayed, outgoingLeft, span)
                val gain = sleepGain()
                val (vo, vi) = Crossfade.volumes(p, gain)
                out.volume = vo
                inc.volume = vi
                if (!handedOff && (p >= Crossfade.HANDOFF_AT || outgoingLeft <= Crossfade.HANDOFF_GUARD_S)) {
                    handOff()
                }
                if (p >= 1.0) {
                    finishFade()
                    break
                }
                delay(50)
            }
        }
    }

    private fun handOff() {
        val inc = incoming ?: return
        val out = outgoing
        handedOff = true
        out?.removeListener(fadeGuard)
        inc.removeListener(incomingErrorListener)
        player = inc
        inc.repeatMode = if (_repeat.value == RepeatMode.ONE) {
            Player.REPEAT_MODE_ONE
        } else {
            Player.REPEAT_MODE_OFF
        }
        inc.shuffleModeEnabled = _shuffle.value
        inc.setPlaybackSpeed(_rate.value)
        inc.addListener(playerListener)
        setSessionPlayer?.invoke(inc)

        val advanced = QueueManager.advance(_session.value, _repeat.value).session
        updateSession(advanced)
        recordedFor = recordedFor?.takeIf { it == advanced.current?.videoId }
        consecutiveErrors = 0
        syncUpcoming()
    }

    @OptIn(UnstableApi::class)
    private fun finishFade() {
        val out = outgoing
        if (out != null) {
            out.removeListener(fadeGuard)
            out.pause()
            out.stop()
            out.clearMediaItems()
            out.pauseAtEndOfMediaItems = false
            out.setAudioAttributes(musicAttributes, false)
            out.volume = 1f
            spare = out
        }
        outgoing = null
        player?.setAudioAttributes(musicAttributes, true)
        player?.volume = sleepGain()
        fading = false
        handedOff = false
        preparedFor = null
        incoming = null
        fadeJob?.cancel()
        fadeJob = null
    }

    private fun cancelCrossfade() {
        if (fading && handedOff) {
            finishFade()
        } else if (fading) {
            fadeJob?.cancel()
            fadeJob = null
            incoming?.let { inc ->
                inc.removeListener(incomingErrorListener)
                inc.stop()
                inc.clearMediaItems()
                inc.volume = 0f
                spare = inc
            }
            incoming = null
            outgoing?.let { out ->
                out.removeListener(fadeGuard)
                out.removeListener(playerListener)
                out.addListener(playerListener)
                out.pauseAtEndOfMediaItems = false
                out.volume = sleepGain()
            }
            outgoing = null
            fading = false
            handedOff = false
            syncUpcoming()
        } else if (incoming != null || preparedFor != null) {
            discardIncoming()
        }
        preparedFor = null
    }

    private fun discardIncoming() {
        val inc = incoming
        if (inc != null) {
            inc.removeListener(incomingErrorListener)
            inc.stop()
            inc.clearMediaItems()
            inc.volume = 0f
            spare = inc
            incoming = null
        }
        preparedFor = null
    }

    private fun startCurrent() {
        val s = _session.value
        recordedFor = recordedFor?.takeIf { it == s.current?.videoId }
        val p = player
        if (p == null) {
            pendingStart = true
            return
        }
        pendingStart = false
        if (s.current != null) {
            p.setMediaItems(playlistItems(s), 0, 0L)
            p.prepare()
            p.play()
        } else {
            p.stop()
            p.clearMediaItems()
        }
    }

    /** Counts a play once it is ten seconds in: one per song, saved locally and reported to YouTube. */
    private fun checkRecord() {
        val p = player ?: return
        val song = _session.value.current ?: return
        if (recordedFor == song.videoId) return
        if (p.isPlaying && p.currentPosition >= 10_000) {
            recordedFor = song.videoId
            HistoryStore.record(song)
            val (cookie, authUser) = auth?.invoke() ?: (null to null)
            val elapsed = p.currentPosition / 1000
            scope.launch(Dispatchers.IO) {
                History.recordPlayback(song.videoId, song.durationSec, elapsed, cookie, authUser)
            }
        }
    }

    private fun syncUpcoming() {
        val p = player ?: return
        val s = _session.value
        if (s.current == null) {
            p.stop()
            p.clearMediaItems()
            return
        }
        if (p.mediaItemCount == 0) {
            p.setMediaItems(playlistItems(s), 0, 0L)
            p.prepare()
            return
        }
        val idx = p.currentMediaItemIndex
        if (idx > 0) {
            p.removeMediaItems(0, idx)
        }
        val count = p.mediaItemCount
        if (count > 1) {
            p.removeMediaItems(1, count)
        }
        val upcomingItems = s.upcoming.map { it.song.toMediaItem() }
        if (upcomingItems.isNotEmpty()) {
            p.addMediaItems(upcomingItems)
        }
    }

    private suspend fun radioFor(seed: Song): List<Song> {
        val s = _session.value
        val heard = buildList {
            addAll(s.history)
            s.current?.let { add(it) }
            s.upcoming.forEach { add(it.song) }
        }
        val (cookie, authUser) = auth?.invoke() ?: (null to null)
        val raw = Radio.related(seed, heard, cookie, authUser, 10)
            .filterNot { BlockedArtists.isBlocked(it) }
        val ringSet = recommendedRing.toHashSet()
        val filtered = raw.filter { it.videoId !in ringSet }
        for (song in filtered) {
            if (recommendedRing.size >= MAX_RECOMMENDED_RING) {
                recommendedRing.removeFirst()
            }
            recommendedRing.addLast(song.videoId)
        }
        return filtered
    }

    private fun fetchRadioAndPlay() {
        if (roomMode) return
        val s = _session.value
        val seed = s.current ?: s.history.lastOrNull() ?: return
        val expectedCurrentId = s.current?.videoId
        radioPlayJob?.cancel()
        radioPlayJob = scope.launch {
            val songs = radioFor(seed)
            val latest = _session.value
            if (latest.current?.videoId != expectedCurrentId) return@launch
            if (songs.isEmpty()) {
                player?.stop()
                emitMessage("No more songs to play")
            } else {
                val nextSession = QueueManager.playTrack(
                    session = latest,
                    song = songs[0],
                    context = songs,
                    isAutoplay = true,
                )
                updateSession(nextSession)
                startCurrent()
            }
        }
    }

    private fun startPrefetchObserver() {
        prefetchObserverJob?.cancel()
        prefetchObserverJob = scope.launch {
            _session
                .map { it.current }
                .distinctUntilChangedBy { it?.videoId }
                .collect { current ->
                    if (roomMode) return@collect
                    if (current == null) return@collect
                    if (!_autoplay.value) return@collect
                    if (_session.value.upcoming.isNotEmpty()) return@collect
                    if (prefetchedForVideoId == current.videoId) return@collect

                    prefetchedForVideoId = current.videoId
                    prefetchJob?.cancel()
                    prefetchJob = scope.launch {
                        val songs = radioFor(current)
                        if (songs.isEmpty()) return@launch
                        val latest = _session.value
                        if (latest.current?.videoId == current.videoId && latest.upcoming.isEmpty()) {
                            updateSession(
                                latest.copy(
                                    upcoming = songs.map { QueuedSong(it, suggested = true) },
                                ),
                            )
                            syncUpcoming()
                        }
                    }
                }
        }
    }

    private fun updateSession(next: QueueSession) {
        if (next.current?.videoId != _session.value.current?.videoId) {
            noFadeFor = null
        }
        _session.value = next
        saveSession(next)
    }

    private fun emitMessage(message: String) {
        _messages.tryEmit(message)
    }

    private fun playlistItems(s: QueueSession): List<MediaItem> {
        val cur = s.current ?: return emptyList()
        return buildList(1 + s.upcoming.size) {
            add(cur.toMediaItem())
            s.upcoming.forEach { add(it.song.toMediaItem()) }
        }
    }

    internal fun Song.toMediaItem(): MediaItem {
        return MediaItem.Builder()
            .setUri(Uri.parse("dotmusic://watch?v=$videoId"))
            .setMediaId(videoId)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setArtworkUri(thumbnail?.let(Uri::parse))
                    .build(),
            )
            .build()
    }

    private fun Song.toJson(): JsonObject = buildJsonObject {
        put("videoId", videoId)
        put("url", url)
        put("title", title)
        put("artist", artist)
        put("durationSec", durationSec)
        thumbnail?.let { put("thumbnail", it) }
    }

    private fun saveSession(s: QueueSession) {
        val p = prefs ?: return
        val json = buildJsonObject {
            putJsonArray("history") {
                s.history.forEach { add(it.toJson()) }
            }
            s.current?.let { put("current", it.toJson()) }
            putJsonArray("upcoming") {
                s.upcoming.take(MAX_PERSISTED_UPCOMING).forEach { q ->
                    addJsonObject {
                        put("song", q.song.toJson())
                        put("userQueued", q.userQueued)
                        put("suggested", q.suggested)
                    }
                }
            }
            put("isAutoplay", s.isAutoplay)
        }.toString()
        p.edit().putString(KEY_SESSION, json).apply()
    }

    private fun JsonObject.toSong(): Song? {
        val videoId = (this["videoId"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val url = (this["url"] as? JsonPrimitive)?.contentOrNull ?: ""
        val title = (this["title"] as? JsonPrimitive)?.contentOrNull ?: ""
        val artist = (this["artist"] as? JsonPrimitive)?.contentOrNull ?: ""
        val durationSec = (this["durationSec"] as? JsonPrimitive)?.longOrNull ?: 0L
        val thumbnail = (this["thumbnail"] as? JsonPrimitive)?.contentOrNull
        return Song(
            videoId = videoId,
            url = url,
            title = title,
            artist = artist,
            durationSec = durationSec,
            thumbnail = thumbnail,
        )
    }

    /**
     * The queue now, or as it was left when the player isn't running. For what starts before the
     * player does, or without it: the widgets and the phone's media card. Main thread only, like
     * the player it asks for the place.
     */
    fun saved(context: Context): SavedQueue {
        val p = prefs ?: context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val live = _session.value
        val s = if (live.current != null) live else loadSession(p)
        return SavedQueue(s, player?.let { positionMs() } ?: savedPosition(p, s))
    }

    private fun savePosition() {
        if (roomMode) return
        val id = _session.value.current?.videoId ?: return
        val ms = player?.takeIf { it.currentMediaItem?.mediaId == id }?.currentPosition ?: return
        prefs?.edit()?.putString(KEY_POSITION_OF, id)?.putLong(KEY_POSITION, ms)?.apply()
    }

    private fun savedPosition(p: SharedPreferences, s: QueueSession): Long {
        val song = s.current ?: return 0L
        if (p.getString(KEY_POSITION_OF, null) != song.videoId) return 0L
        return resumeAt(p.getLong(KEY_POSITION, 0L), song.durationSec * 1000L)
    }

    private fun loadSession(p: SharedPreferences): QueueSession {
        val raw = p.getString(KEY_SESSION, null) ?: return QueueSession()
        return try {
            val root = Json.parseToJsonElement(raw).jsonObject
            val history = (root["history"] as? JsonArray)
                ?.mapNotNull { (it as? JsonObject)?.toSong() }
                .orEmpty()
            val current = (root["current"] as? JsonObject)?.toSong()
            val upcoming = (root["upcoming"] as? JsonArray)
                ?.mapNotNull { elem ->
                    val obj = elem as? JsonObject ?: return@mapNotNull null
                    val song = (obj["song"] as? JsonObject)?.toSong() ?: return@mapNotNull null
                    val userQueued = (obj["userQueued"] as? JsonPrimitive)?.booleanOrNull ?: false
                    val suggested = (obj["suggested"] as? JsonPrimitive)?.booleanOrNull ?: false
                    QueuedSong(song = song, userQueued = userQueued, suggested = suggested)
                }
                .orEmpty()
            val isAutoplay = (root["isAutoplay"] as? JsonPrimitive)?.booleanOrNull ?: false
            QueueManager.sanitize(
                QueueSession(
                    history = history,
                    current = current,
                    upcoming = upcoming,
                    isAutoplay = isAutoplay,
                ),
            )
        } catch (_: Exception) {
            QueueSession()
        }
    }
}
