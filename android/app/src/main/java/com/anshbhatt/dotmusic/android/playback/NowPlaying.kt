package com.anshbhatt.dotmusic.android.playback

import androidx.media3.common.C
import androidx.media3.common.Player
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.data.link.RemoteClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update

/**
 * What is playing, for the parts of the app that aren't a screen (the widgets): on this phone, or
 * on the computer this phone controls. [PlaybackService] keeps it up to date while it runs; when
 * it doesn't, nothing plays and [QueueStore.saved] tells what was last on.
 */
object NowPlaying {
    private var player: Player? = null

    /** The song that is on, whichever device plays it. */
    val song: Flow<Song?> = combine(Devices.active, QueueStore.session, RemoteClient.nowPlaying) { device, session, remote ->
        if (device is Device.Computer) remote?.first?.let(Handoff::nowPlayingToSong) else session.current
    }.distinctUntilChanged()

    private val _playing = MutableStateFlow(false)

    /** True while a song plays or is about to (buffering). */
    val playing: StateFlow<Boolean> = _playing.asStateFlow()

    private val _jumps = MutableStateFlow(0)

    /** Goes up each time the position jumps: a seek, or another song. */
    val jumps: StateFlow<Int> = _jumps.asStateFlow()

    /** Where in the song it is now. Main thread only, like the player itself. */
    fun positionMs(): Long = (player?.currentPosition ?: 0L).coerceAtLeast(0L)

    /** How long the song is, 0 when that isn't known. Main thread only. */
    fun durationMs(): Long = player?.duration?.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L

    /** The player the phone's media controls talk to right now; null when the service ends. */
    internal fun follow(next: Player?) {
        if (next === player) return
        player?.removeListener(listener)
        player = next
        next?.addListener(listener)
        refresh()
        _jumps.update { it + 1 }
    }

    private fun refresh() {
        val p = player
        _playing.value = p != null && p.playWhenReady &&
            (p.playbackState == Player.STATE_READY || p.playbackState == Player.STATE_BUFFERING)
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED)) refresh()
            if (events.contains(Player.EVENT_POSITION_DISCONTINUITY)) _jumps.update { it + 1 }
        }
    }
}
