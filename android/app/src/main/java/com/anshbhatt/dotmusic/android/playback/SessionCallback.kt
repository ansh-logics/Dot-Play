package com.anshbhatt.dotmusic.android.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.SessionResult
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.data.link.RemoteClient
import com.anshbhatt.dotmusic.android.data.party.PartyClient
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.withTimeoutOrNull

/** What the phone asks of the player: which song was last on, and its own previous button. */
@OptIn(UnstableApi::class)
internal class SessionCallback(
    private val context: Context,
    private val covers: CoverLoader,
    private val scope: CoroutineScope,
) : MediaLibrarySession.Callback {

    override fun onPostConnect(session: MediaSession, controller: MediaSession.ControllerInfo) {
        // Our own screen is open, so have the song ready.
        if (controller.packageName == context.packageName && !session.isMediaNotificationController(controller)) {
            QueueStore.warmUp()
        }
    }

    /**
     * There is nothing to browse, but many widgets and watches ask before they talk to the player,
     * and are turned away without a yes.
     */
    override fun onGetLibraryRoot(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        params: MediaLibraryService.LibraryParams?,
    ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(LibraryResult.ofItem(root, params))

    override fun onGetChildren(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        parentId: String,
        page: Int,
        pageSize: Int,
        params: MediaLibraryService.LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
        Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.of(), params))

    private val root = MediaItem.Builder()
        .setMediaId("root")
        .setMediaMetadata(MediaMetadata.Builder().setIsBrowsable(true).setIsPlayable(false).build())
        .build()

    /**
     * What the queue has to know about. The player only holds the songs from the current one on, so
     * its own "previous" can do no more than start the song again; during a crossfade its "next"
     * would jump in the song that is fading out; and its own shuffle knows nothing of our order.
     */
    @Deprecated("Deprecated in Java")
    override fun onPlayerCommandRequest(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        playerCommand: Int,
    ): Int {
        when (playerCommand) {
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> skip(back = true)
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> skip(back = false)
            Player.COMMAND_SET_SHUFFLE_MODE, Player.COMMAND_SET_REPEAT_MODE -> when {
                // The computer's player passes these on itself.
                Devices.isRemote() -> return SessionResult.RESULT_SUCCESS
                PartyClient.inRoom() -> Unit
                playerCommand == Player.COMMAND_SET_SHUFFLE_MODE -> QueueStore.toggleShuffle()
                else -> QueueStore.cycleRepeat()
            }
            else -> return SessionResult.RESULT_SUCCESS
        }
        return SessionResult.RESULT_INFO_SKIPPED
    }

    /**
     * The songs to go on with: all of them to play, or just the last one, with its cover, for the
     * card the phone shows after a restart.
     */
    override fun onPlaybackResumption(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        isForPlayback: Boolean,
    ): ListenableFuture<MediaItemsWithStartPosition> = scope.future {
        val saved = QueueStore.saved(context)
        val current = saved.session.current ?: throw UnsupportedOperationException("Nothing was played yet")
        val items = if (isForPlayback) {
            (listOf(current) + saved.session.upcoming.map { it.song }).map { item(it) }
        } else {
            listOf(item(current, withTimeoutOrNull(COVER_WAIT_MS) { covers.file(current.thumbnail) }))
        }
        MediaItemsWithStartPosition(items, 0, saved.positionMs)
    }

    private fun item(song: Song, cover: ByteArray? = null): MediaItem {
        val item = with(QueueStore) { song.toMediaItem() }
        val metadata = item.mediaMetadata.buildUpon().setIsBrowsable(false).setIsPlayable(true)
        if (cover != null) metadata.setArtworkData(cover, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
        return item.buildUpon().setMediaMetadata(metadata.build()).build()
    }

    companion object {
        private const val COVER_WAIT_MS = 3_000L

        /** Next and previous from outside the app's screens: they go to where the music is. */
        fun skip(back: Boolean) {
            when {
                Devices.isRemote() -> if (back) RemoteClient.previous() else RemoteClient.next()
                PartyClient.inRoom() ->
                    if (PartyClient.canControl()) {
                        if (back) PartyClient.previous() else PartyClient.next()
                    }
                back -> QueueStore.previous()
                else -> QueueStore.next()
            }
        }
    }
}
