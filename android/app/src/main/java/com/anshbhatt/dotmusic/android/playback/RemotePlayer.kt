package com.anshbhatt.dotmusic.android.playback

import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.anshbhatt.dotmusic.android.data.link.RemoteClient
import com.anshbhatt.dotmusic.android.data.link.RemoteProtocol
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
class RemotePlayer : SimpleBasePlayer(Looper.getMainLooper()) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val commands = Player.Commands.Builder()
        .addAll(
            COMMAND_PLAY_PAUSE,
            COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            COMMAND_SEEK_TO_NEXT,
            COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            COMMAND_SEEK_TO_PREVIOUS,
            COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            COMMAND_GET_CURRENT_MEDIA_ITEM,
            COMMAND_GET_METADATA,
            COMMAND_GET_TIMELINE,
            COMMAND_SET_SHUFFLE_MODE,
            COMMAND_SET_REPEAT_MODE,
        )
        .build()

    init {
        scope.launch {
            RemoteClient.nowPlaying.collect { invalidateState() }
        }
        scope.launch {
            RemoteClient.state.collect { invalidateState() }
        }
    }

    fun dispose() {
        scope.cancel()
    }

    override fun getState(): State {
        val np = RemoteClient.nowPlaying.value
        if (np == null) {
            return State.Builder()
                .setAvailableCommands(commands)
                .setPlaybackState(STATE_IDLE)
                .setPlaylist(emptyList())
                .setPlayWhenReady(false, PLAY_WHEN_READY_CHANGE_REASON_REMOTE)
                .build()
        }

        val data = np.first
        val remoteState = RemoteClient.state.value
        val id = data.videoId ?: "computer"
        val metadata = MediaMetadata.Builder()
            .setTitle(data.title)
            .setArtist(data.artist)
            .setAlbumTitle(data.album)
            .setArtworkUri(data.artworkUrl?.let(Uri::parse))
            .build()
        val mediaItem = MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(metadata)
            .build()
        val durationUs = if (data.duration > 0) (data.duration * 1_000_000).toLong() else C.TIME_UNSET
        val item = MediaItemData.Builder(id)
            .setMediaItem(mediaItem)
            .setDurationUs(durationUs)
            .setIsSeekable(true)
            .build()

        val repeatMode = when (remoteState?.repeat) {
            "all" -> REPEAT_MODE_ALL
            "one" -> REPEAT_MODE_ONE
            else -> REPEAT_MODE_OFF
        }

        return State.Builder()
            .setAvailableCommands(commands)
            .setPlaylist(listOf(item))
            .setCurrentMediaItemIndex(0)
            .setPlaybackState(STATE_READY)
            .setPlayWhenReady(data.isPlaying, PLAY_WHEN_READY_CHANGE_REASON_REMOTE)
            .setContentPositionMs(
                PositionSupplier {
                    (RemoteProtocol.livePosition(np.first, np.second, System.currentTimeMillis()) * 1000).toLong()
                },
            )
            .setShuffleModeEnabled(remoteState?.shuffle == true)
            .setRepeatMode(repeatMode)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady) {
            RemoteClient.play()
        } else {
            RemoteClient.pause()
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(
        mediaItemIndex: Int,
        positionMs: Long,
        @Player.Command seekCommand: Int,
    ): ListenableFuture<*> {
        when (seekCommand) {
            COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> RemoteClient.next()
            COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> RemoteClient.previous()
            else -> RemoteClient.seek(positionMs.coerceAtLeast(0L) / 1000.0)
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean): ListenableFuture<*> {
        val current = RemoteClient.state.value?.shuffle == true
        if (shuffleModeEnabled != current) {
            RemoteClient.toggleShuffle()
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleSetRepeatMode(@Player.RepeatMode repeatMode: Int): ListenableFuture<*> {
        RemoteClient.cycleRepeat()
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleRelease(): ListenableFuture<*> = Futures.immediateVoidFuture()
}
