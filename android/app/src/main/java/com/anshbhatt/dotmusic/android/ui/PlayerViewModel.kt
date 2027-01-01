package com.anshbhatt.dotmusic.android.ui

import android.app.Application
import android.content.ComponentName
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.anshbhatt.dotmusic.android.DotApp
import com.anshbhatt.dotmusic.android.auth.AccountProfile
import com.anshbhatt.dotmusic.android.auth.CapturedSession
import com.anshbhatt.dotmusic.android.data.MusicRepository
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.data.innertube.StreamResolver
import com.anshbhatt.dotmusic.android.data.innertube.YouTubeSession
import com.anshbhatt.dotmusic.android.data.innertube.potoken.PoTokenGenerator
import com.anshbhatt.dotmusic.android.data.link.RemoteClient
import com.anshbhatt.dotmusic.android.data.link.RemoteProtocol
import com.anshbhatt.dotmusic.android.data.party.PartyClient
import com.anshbhatt.dotmusic.android.data.party.PartyStatus
import com.anshbhatt.dotmusic.android.data.party.Track
import com.anshbhatt.dotmusic.android.local.PhoneId
import com.anshbhatt.dotmusic.android.playback.Device
import com.anshbhatt.dotmusic.android.playback.Devices
import com.anshbhatt.dotmusic.android.playback.Handoff
import com.anshbhatt.dotmusic.android.playback.PlaybackService
import com.anshbhatt.dotmusic.android.playback.QueueSession
import com.anshbhatt.dotmusic.android.playback.QueueManager
import com.anshbhatt.dotmusic.android.playback.QueueStore
import com.anshbhatt.dotmusic.android.playback.QueuedSong
import com.anshbhatt.dotmusic.android.playback.RepeatMode
import com.anshbhatt.dotmusic.android.playback.RoomFollower
import com.anshbhatt.dotmusic.android.playback.SleepTimer
import com.google.common.util.concurrent.ListenableFuture
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class PlayerViewModel(app: Application) : AndroidViewModel(app) {

    private val authStore = (app as DotApp).authStore

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _results = MutableStateFlow<List<Song>>(emptyList())
    val results: StateFlow<List<Song>> = _results.asStateFlow()

    private val _searching = MutableStateFlow(false)
    val searching: StateFlow<Boolean> = _searching.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _current = MutableStateFlow<Song?>(null)
    val current: StateFlow<Song?> = _current.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isBuffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    /** Where a jump on another device went. Until its reports come from there, they are from before the jump. */
    private var jumpedTo = -1L
    private var jumpedAt = 0L

    private fun report(ms: Long) {
        if (jumpedTo >= 0L) {
            val waiting = SystemClock.elapsedRealtime() - jumpedAt < 1_500L
            if (waiting && abs(ms - jumpedTo) > 2_000L) return
            jumpedTo = -1L
        }
        _positionMs.value = ms
    }

    private fun jump(ms: Long) {
        jumpedTo = ms
        jumpedAt = SystemClock.elapsedRealtime()
        _positionMs.value = ms
    }

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _account = MutableStateFlow(authStore.profile)
    val account: StateFlow<AccountProfile?> = _account.asStateFlow()

    private val _premiumAudio = MutableStateFlow(authStore.premiumAudio)
    val premiumAudio: StateFlow<Boolean> = _premiumAudio.asStateFlow()

    private val _verifyingSession = MutableStateFlow(false)
    val verifyingSession: StateFlow<Boolean> = _verifyingSession.asStateFlow()

    val activeCookie: String? get() = authStore.cookie

    val activeDevice: StateFlow<Device> = Devices.active
    val switching: StateFlow<Boolean> = Devices.switching
    val deviceMessages: SharedFlow<String> = Devices.messages

    private val _roomMessages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val roomMessages: SharedFlow<String> = _roomMessages.asSharedFlow()

    fun availableDevices(): List<Device> = Devices.available()
    fun selectDevice(d: Device) = Devices.select(d)

    val session: StateFlow<QueueSession> = combine(
        combine(
            Devices.active,
            QueueStore.session,
            RemoteClient.nowPlaying,
            RemoteClient.state,
        ) { active, local, np, state ->
            if (active is Device.Computer) {
                QueueSession(
                    current = np?.first?.let(Handoff::nowPlayingToSong),
                    upcoming = Handoff.upcomingToSongs(state?.upcoming.orEmpty()).map { QueuedSong(it, true) },
                )
            } else {
                local
            }
        },
        PartyClient.status,
        PartyClient.state,
    ) { baseSession, partyStatus, partyState ->
        val inParty = PartyClient.roomId.value != null &&
            (partyStatus is PartyStatus.Connecting ||
                partyStatus is PartyStatus.Live ||
                partyStatus is PartyStatus.Reconnecting)
        if (inParty) {
            val curSong = partyState?.currentEntry?.track?.toSong()
            val upcoming = if (partyState != null && partyState.current >= 0 && partyState.current + 1 < partyState.queue.size) {
                partyState.queue.subList(partyState.current + 1, partyState.queue.size)
                    .map { QueuedSong(it.track.toSong(), true) }
            } else {
                emptyList()
            }
            QueueSession(current = curSong, upcoming = upcoming)
        } else {
            baseSession
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, QueueStore.session.value)

    val repeat: StateFlow<RepeatMode> = combine(
        Devices.active,
        QueueStore.repeat,
        RemoteClient.state,
    ) { active, local, state ->
        if (active is Device.Computer) {
            when (state?.repeat) {
                "all" -> RepeatMode.ALL
                "one" -> RepeatMode.ONE
                else -> RepeatMode.OFF
            }
        } else {
            local
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, QueueStore.repeat.value)

    val shuffle: StateFlow<Boolean> = combine(
        Devices.active,
        QueueStore.shuffle,
        RemoteClient.state,
    ) { active, local, state ->
        if (active is Device.Computer) {
            state?.shuffle == true
        } else {
            local
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, QueueStore.shuffle.value)
    val queueMessages: SharedFlow<String> = QueueStore.messages
    val crossfade: StateFlow<Int> = QueueStore.crossfade
    val rate: StateFlow<Float> = QueueStore.rate
    val sleep: StateFlow<SleepTimer?> = QueueStore.sleep

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null

    /** Loading a song that is to play at once. One that is only got ready while paused doesn't count. */
    private fun waiting(player: Player) = player.playbackState == Player.STATE_BUFFERING && player.playWhenReady

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!Devices.isRemote()) {
                _isPlaying.value = isPlaying
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (!Devices.isRemote()) {
                _isBuffering.value = controller?.let(::waiting) == true
                val dur = controller?.duration ?: 0L
                if (dur > 0L) _durationMs.value = dur
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!Devices.isRemote()) _isBuffering.value = controller?.let(::waiting) == true
        }

        override fun onPlayerError(error: PlaybackException) {
            if (!Devices.isRemote()) {
                _isBuffering.value = false
                _error.value = permanentErrorMessage(error)
                    ?: if (PoTokenGenerator.webViewTooOld) "Couldn't play this song. Update Android System WebView in the Play Store and try again." else "Couldn't play this song"
            }
        }
    }

    init {
        RemoteClient.init(app)
        PartyClient.init(app)
        viewModelScope.launch {
            PartyClient.messages.collect { _roomMessages.tryEmit(it) }
        }
        val future = MediaController.Builder(
            app,
            SessionToken(app, ComponentName(app, PlaybackService::class.java)),
        ).buildAsync()
        controllerFuture = future

        viewModelScope.launch {
            var lastVideoId: String? = null
            QueueStore.session.collect { s ->
                if (!Devices.isRemote()) {
                    val cur = s.current
                    _current.value = cur
                    if (cur?.videoId != lastVideoId) {
                        lastVideoId = cur?.videoId
                        jumpedTo = -1L
                        _positionMs.value = 0L
                    }
                    cur?.let {
                        if (it.durationSec > 0) _durationMs.value = it.durationSec * 1000L
                    }
                }
            }
        }

        viewModelScope.launch {
            Devices.active.collectLatest { active ->
                if (active is Device.Computer) {
                    while (isActive) {
                        val np = RemoteClient.nowPlaying.value
                        val song = np?.first?.let(Handoff::nowPlayingToSong)
                        if (song?.videoId != _current.value?.videoId) jumpedTo = -1L
                        _current.value = song
                        _isPlaying.value = np?.first?.isPlaying == true
                        _isBuffering.value = false
                        _durationMs.value = ((np?.first?.duration ?: 0.0) * 1000).toLong()
                        report(
                            np?.let {
                                (RemoteProtocol.livePosition(it.first, it.second, System.currentTimeMillis()) * 1000).toLong()
                            } ?: 0L,
                        )
                        delay(250L)
                    }
                } else {
                    _current.value = QueueStore.session.value.current
                }
            }
        }

        viewModelScope.launch {
            try {
                val mc = future.await()
                controller = mc
                mc.addListener(playerListener)
                if (!Devices.isRemote()) {
                    _isPlaying.value = mc.isPlaying
                    _isBuffering.value = waiting(mc)
                    if (mc.duration > 0L) _durationMs.value = mc.duration
                }
                while (true) {
                    try {
                        if (!Devices.isRemote()) {
                            report(mc.currentPosition.coerceAtLeast(0L))
                            if (mc.duration > 0L) _durationMs.value = mc.duration
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        android.util.Log.w("DotPos", "position poll failed", t)
                    }
                    delay(500L)
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                android.util.Log.w("DotPos", "controller setup failed", e)
            }
        }
    }

    fun onQueryChange(q: String) {
        _query.value = q
    }

    fun search() {
        val q = _query.value.trim()
        if (q.isBlank()) return
        viewModelScope.launch {
            _searching.value = true
            _error.value = null
            try {
                _results.value = MusicRepository.search(q)
            } catch (_: Exception) {
                _error.value = "Search failed. Check your connection."
            } finally {
                _searching.value = false
            }
        }
    }

    fun play(song: Song) {
        playFrom(listOf(song), 0)
    }

    /** A file on this phone can't be heard in a room or on a computer: says so instead of sending it there. */
    private fun staysHere(song: Song?): Boolean {
        if (!PhoneId.isSong(song?.videoId) || !(PartyClient.inRoom() || Devices.isRemote())) return false
        _roomMessages.tryEmit("Songs on this phone only play on this phone.")
        return true
    }

    fun playFrom(songs: List<Song>, index: Int) {
        _error.value = null
        if (staysHere(songs.getOrNull(index))) return
        if (PartyClient.inRoom()) {
            if (!requireRoomControl()) return
            Handoff.queuePlan(songs, index)?.let { (first, rest) ->
                PartyClient.setTrack(track(first))
                if (rest.isNotEmpty()) {
                    PartyClient.queueAdd(rest.map(::track), next = false)
                }
            }
            return
        }
        if (Devices.isRemote()) {
            Handoff.queuePlan(songs, index)?.let { (first, rest) ->
                RemoteClient.playTrack(Handoff.toRemoteTrack(first))
                viewModelScope.launch {
                    rest.forEach {
                        delay(80L)
                        RemoteClient.queueTrack(Handoff.toRemoteTrack(it))
                    }
                }
            }
            return
        }
        if (PhoneId.isSong(songs.getOrNull(index)?.videoId)) {
            // A phone can hold thousands of songs. The queue gets the next ones; more follow by themselves when it runs out.
            QueueStore.playFrom(songs.drop(index).take(PHONE_QUEUE), 0)
        } else {
            QueueStore.playFrom(songs, index)
        }
    }

    /** A tap on a song: it plays, and the queue stays as it is. */
    fun playSong(songs: List<Song>, index: Int) = playTapped(songs, index, wholeList = false)

    /** The same in a playlist or an album: with nothing but suggestions waiting, it goes on from that song. */
    fun playSongInList(songs: List<Song>, index: Int) = playTapped(songs, index, wholeList = true)

    private fun playTapped(songs: List<Song>, index: Int, wholeList: Boolean) {
        val song = songs.getOrNull(index) ?: return
        if (!QueueManager.tapKeepsQueue(session.value, wholeList)) return playFrom(songs, index)
        _error.value = null
        if (staysHere(song)) return
        when {
            PartyClient.inRoom() -> if (requireRoomControl()) PartyClient.setTrack(track(song))
            Devices.isRemote() -> RemoteClient.playTrack(Handoff.toRemoteTrack(song))
            else -> QueueStore.playAlone(song)
        }
    }

    /** A tap on a song in the queue: it plays, the others stay in their order. */
    fun playQueued(index: Int) {
        _error.value = null
        if (PartyClient.inRoom()) {
            if (!requireRoomControl()) return
            val s = PartyClient.state.value ?: return
            val entry = s.queue.getOrNull(s.current + 1 + index) ?: return
            // A room goes on after the song that plays, so it comes to the front first: those before it aren't skipped.
            if (index > 0) PartyClient.queueMove(entry.entryId, s.current + 1)
            PartyClient.playEntry(entry.entryId)
            return
        }
        if (Devices.isRemote()) {
            RemoteClient.state.value?.upcoming?.getOrNull(index)?.let { RemoteClient.playQueueItem(it.videoId) }
            return
        }
        QueueStore.playQueued(index)
    }

    fun playNext(song: Song) {
        if (staysHere(song)) return
        if (PartyClient.inRoom()) {
            if (!requireRoomControl()) return
            PartyClient.queueAdd(listOf(track(song)), next = true)
            return
        }
        if (Devices.isRemote()) {
            RemoteClient.playNextTrack(Handoff.toRemoteTrack(song))
        } else {
            QueueStore.playNext(song)
        }
    }

    fun addToQueue(song: Song) {
        if (staysHere(song)) return
        if (PartyClient.inRoom()) {
            if (!requireRoomControl()) return
            PartyClient.queueAdd(listOf(track(song)), next = false)
            return
        }
        if (Devices.isRemote()) {
            RemoteClient.queueTrack(Handoff.toRemoteTrack(song))
        } else {
            QueueStore.addToQueue(song)
        }
    }

    fun removeFromQueue(index: Int) {
        if (PartyClient.inRoom()) {
            if (!requireRoomControl()) return
            val s = PartyClient.state.value ?: return
            val entry = s.queue.getOrNull(s.current + 1 + index) ?: return
            PartyClient.queueRemove(entry.entryId)
            return
        }
        if (Devices.isRemote()) {
            RemoteClient.state.value?.upcoming?.getOrNull(index)?.let { item ->
                RemoteClient.removeQueueItem(index, item.videoId)
            }
        } else {
            QueueStore.remove(index)
        }
    }

    /** Not for a computer's queue: it can only be read and shortened from here. */
    fun moveInQueue(from: Int, to: Int) {
        if (PartyClient.inRoom()) {
            if (!requireRoomControl()) return
            val s = PartyClient.state.value ?: return
            val entry = s.queue.getOrNull(s.current + 1 + from) ?: return
            PartyClient.queueMove(entry.entryId, s.current + 1 + to)
            return
        }
        if (!Devices.isRemote()) QueueStore.move(from, to)
    }

    fun undoRemoveFromQueue() = QueueStore.undoRemove()

    fun clearQueue() = QueueStore.clear()

    fun next() {
        if (PartyClient.inRoom()) {
            if (!requireRoomControl()) return
            PartyClient.next()
            return
        }
        if (Devices.isRemote()) RemoteClient.next() else QueueStore.next()
    }

    fun previous() {
        if (PartyClient.inRoom()) {
            if (!requireRoomControl()) return
            PartyClient.previous()
            return
        }
        if (Devices.isRemote()) RemoteClient.previous() else QueueStore.previous()
    }

    fun toggleShuffle() {
        if (PartyClient.inRoom()) {
            if (!requireRoomControl()) return
            _roomMessages.tryEmit("Not available in a room.")
            return
        }
        if (Devices.isRemote()) RemoteClient.toggleShuffle() else QueueStore.toggleShuffle()
    }

    fun cycleRepeat() {
        if (PartyClient.inRoom()) {
            if (!requireRoomControl()) return
            _roomMessages.tryEmit("Not available in a room.")
            return
        }
        if (Devices.isRemote()) RemoteClient.cycleRepeat() else QueueStore.cycleRepeat()
    }

    fun setCrossfade(s: Int) = QueueStore.setCrossfade(s)
    fun setRate(r: Float) {
        if (PartyClient.inRoom()) _roomMessages.tryEmit("Not available in a room.") else QueueStore.setRate(r)
    }
    fun setSleepMinutes(m: Int) = QueueStore.setSleepMinutes(m)
    fun setSleepEndOfTrack() = QueueStore.setSleepEndOfTrack()
    fun cancelSleep() = QueueStore.cancelSleep()

    fun togglePlay() {
        if (PartyClient.inRoom()) {
            when (RoomFollower.toggle()) {
                RoomFollower.Press.DONE -> Unit
                RoomFollower.Press.ONLY_HERE -> _roomMessages.tryEmit("Paused on this phone. The room plays on.")
                RoomFollower.Press.NOT_ALLOWED -> requireRoomControl()
            }
            return
        }
        if (Devices.isRemote()) {
            RemoteClient.toggle()
            return
        }
        val mc = controller ?: return
        if (androidx.media3.common.util.Util.shouldShowPlayButton(mc)) mc.play() else mc.pause()
    }

    fun seekTo(ms: Long) {
        if (PartyClient.inRoom()) {
            if (!requireRoomControl()) return
            val serverNow = PartyClient.serverNow() ?: return
            PartyClient.seek(ms / 1000.0, serverNow)
            jump(ms)
            return
        }
        if (Devices.isRemote()) {
            RemoteClient.seek(ms / 1000.0)
            jump(ms)
            return
        }
        controller?.seekTo(ms)
        _positionMs.value = ms
    }

    private fun requireRoomControl(): Boolean {
        if (PartyClient.canControl()) return true
        _roomMessages.tryEmit("Only the host or a controller can control the room.")
        return false
    }

    private fun track(song: Song): Track =
        Track(song.videoId, song.title, song.artist, song.thumbnail ?: "", 0.0)

    private fun Track.toSong(): Song = Song(
        videoId = videoId,
        url = "https://music.youtube.com/watch?v=$videoId",
        title = title,
        artist = artist,
        durationSec = duration.toLong().coerceAtLeast(0L),
        thumbnail = thumb.ifBlank { null },
    )

    fun onWebSession(session: CapturedSession, onComplete: (Boolean) -> Unit) {
        if (!session.loggedIn) {
            onComplete(false)
            return
        }
        viewModelScope.launch {
            _verifyingSession.value = true
            try {
                YouTubeSession.adoptSession(
                    cookie = session.cookie,
                    pageId = session.pageId,
                    dataSyncId = session.dataSyncId,
                    authUser = session.authUser,
                    visitorData = session.visitorData,
                    clientVersion = session.clientVersion,
                )
                val verified = withTimeoutOrNull(20_000L) {
                    YouTubeSession.fetchAccount() ?: run {
                        delay(750L)
                        YouTubeSession.fetchAccount()
                    }
                }
                if (verified == null) {
                    restoreStoredSession()
                    onComplete(false)
                    return@launch
                }
                authStore.saveSession(session, verified)
                _account.value = verified
                StreamResolver.onSessionChanged()
                onComplete(true)
            } finally {
                _verifyingSession.value = false
            }
        }
    }

    fun setPremiumAudio(enabled: Boolean) {
        authStore.premiumAudio = enabled
        _premiumAudio.value = enabled
        StreamResolver.forgetResolved()
    }

    fun signOut() {
        authStore.signOut()
        YouTubeSession.clearSession()
        _account.value = null
        StreamResolver.onSessionChanged()
    }

    private fun restoreStoredSession() {
        if (authStore.isSignedIn) {
            YouTubeSession.adoptSession(
                cookie = authStore.cookie,
                pageId = authStore.pageId,
                dataSyncId = authStore.dataSyncId,
                authUser = authStore.authUser,
                clientVersion = authStore.clientVersion,
            )
        } else {
            YouTubeSession.clearSession()
        }
    }

    override fun onCleared() {
        controller?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controller = null
        super.onCleared()
    }

    private fun permanentErrorMessage(error: Throwable): String? {
        var cause: Throwable? = error
        var depth = 0
        while (cause != null && depth++ < 8) {
            if (cause is StreamResolver.PermanentlyUnplayableException) return cause.message
            cause = cause.cause?.takeIf { it !== cause }
        }
        return null
    }
}

/** How many songs from this phone go into the queue at once. */
private const val PHONE_QUEUE = 300
