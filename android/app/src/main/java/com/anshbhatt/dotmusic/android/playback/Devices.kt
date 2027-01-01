package com.anshbhatt.dotmusic.android.playback

import com.anshbhatt.dotmusic.android.data.link.RemoteClient
import com.anshbhatt.dotmusic.android.data.link.RemoteProtocol
import com.anshbhatt.dotmusic.android.data.link.RemoteStatus
import com.anshbhatt.dotmusic.android.local.PhoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

object Devices {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _active = MutableStateFlow<Device>(Device.Phone)
    val active: StateFlow<Device> = _active.asStateFlow()

    private val _switching = MutableStateFlow(false)
    val switching: StateFlow<Boolean> = _switching.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    init {
        scope.launch {
            RemoteClient.status.collect { status ->
                if (status is RemoteStatus.NotPaired && _active.value is Device.Computer) {
                    _active.value = Device.Phone
                    QueueStore.useLocalPlayer()
                    _messages.tryEmit("Your computer was disconnected.")
                }
            }
        }
    }

    fun available(): List<Device> = buildList {
        add(Device.Phone)
        if (RemoteClient.isPaired) {
            add(Device.Computer(RemoteClient.computerOs.value))
        }
    }

    fun isRemote(): Boolean = _active.value is Device.Computer

    fun select(target: Device) {
        if (target.id == _active.value.id || _switching.value) return
        when (target) {
            is Device.Computer -> switchToComputer()
            Device.Phone -> switchToPhone()
        }
    }

    private fun switchToComputer() {
        _switching.value = true
        scope.launch {
            RemoteClient.connect()
            val connected = withTimeoutOrNull(15_000L) {
                RemoteClient.status.first { it is RemoteStatus.Connected }
            }
            if (connected == null) {
                _messages.tryEmit("Couldn't reach your computer. Is dot(.)music open on it?")
                _switching.value = false
                return@launch
            }

            val s = QueueStore.session.value
            val cur = s.current
            val pos = QueueStore.positionMs()
            val rest = s.upcoming.map { it.song }

            QueueStore.pauseLocal()
            _active.value = Device.Computer(RemoteClient.computerOs.value)
            QueueStore.useRemotePlayer()

            if (cur != null && Handoff.isRemoteVideoId(cur.videoId)) {
                val sentAt = System.currentTimeMillis()
                RemoteClient.playTrack(Handoff.toRemoteTrack(cur))
                withTimeoutOrNull(10_000L) {
                    RemoteClient.nowPlaying.first {
                        it != null && it.second >= sentAt && it.first.videoId == cur.videoId
                    }
                }
                if (pos > 3000L) {
                    RemoteClient.seek(pos / 1000.0)
                }
                Handoff.queuePlan(listOf(cur) + rest, 0)?.second?.forEach {
                    delay(80L)
                    RemoteClient.queueTrack(Handoff.toRemoteTrack(it))
                }
            }

            val where = Handoff.deviceName(_active.value)
            _messages.tryEmit(if (PhoneId.isSong(cur?.videoId)) "Connected to $where. Songs on this phone stay here." else "Playing on $where")
            _switching.value = false
        }
    }

    private fun switchToPhone() {
        _switching.value = true
        scope.launch {
            val np = RemoteClient.nowPlaying.value
            val song = np?.first?.let(Handoff::nowPlayingToSong)
            val posMs = np?.let {
                (RemoteProtocol.livePosition(it.first, it.second, System.currentTimeMillis()) * 1000).toLong()
            } ?: 0L
            val upcoming = Handoff.upcomingToSongs(RemoteClient.state.value?.upcoming.orEmpty())

            RemoteClient.pause()
            _active.value = Device.Phone
            QueueStore.useLocalPlayer()

            if (song != null) {
                QueueStore.playFrom(listOf(song) + upcoming.filter { it.videoId != song.videoId }, 0)
                if (posMs > 3000L) {
                    QueueStore.seekWhenReady(posMs)
                }
            }

            withTimeoutOrNull(3_000L) {
                RemoteClient.nowPlaying.first { it?.first?.isPlaying != true }
            }
            RemoteClient.disconnect()
            _messages.tryEmit("Playing on this phone")
            _switching.value = false
        }
    }
}
