package com.anshbhatt.dotmusic.android.playback

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.anshbhatt.dotmusic.android.DotApp
import com.anshbhatt.dotmusic.android.R
import com.anshbhatt.dotmusic.android.data.HistoryStore
import com.anshbhatt.dotmusic.android.data.Http
import com.anshbhatt.dotmusic.android.data.BlockedArtists
import com.anshbhatt.dotmusic.android.data.innertube.StreamResolver
import com.anshbhatt.dotmusic.android.data.party.PartyClient
import com.anshbhatt.dotmusic.android.data.scrobble.Scrobbler
import com.anshbhatt.dotmusic.android.local.PhoneAudio
import com.anshbhatt.dotmusic.android.ui.AppLinks
import com.anshbhatt.dotmusic.android.widget.DotWidgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.IOException

class PlaybackService : MediaLibraryService() {

    private var session: MediaLibrarySession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @OptIn(UnstableApi::class)
    private var mediaSourceFactory: DefaultMediaSourceFactory? = null

    @OptIn(UnstableApi::class)
    private fun buildPlayer(): ExoPlayer {
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(checkNotNull(mediaSourceFactory))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        // Our queue does the shuffling. The player only says that it is on, to a car or a watch.
        player.setShuffleOrder(ShuffleOrder.UnshuffledShuffleOrder(0))
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                val uri = player.currentMediaItem?.localConfiguration?.uri ?: return
                // Music files on the phone are never in the streaming cache.
                if (uri.scheme == "file" || uri.scheme == "content") return
                AudioCache.discard(uri)
            }
        })
        return player
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        AudioCache.init(this)

        val streamResolver = ResolvingDataSource.Resolver { dataSpec ->
            val videoId = dataSpec.uri.getQueryParameter("v") ?: return@Resolver dataSpec
            val streamUrl = try {
                runBlocking {
                    withTimeout(RESOLVE_TIMEOUT_MS) { StreamResolver.resolve(videoId) }
                }
            } catch (e: TimeoutCancellationException) {
                throw IOException("Stream resolution timed out for $videoId", e)
            }
            val headers = StreamResolver.mediaHeadersFor(streamUrl)
            dataSpec.buildUpon()
                .setUri(Uri.parse(streamUrl))
                .setHttpRequestHeaders(headers)
                .build()
        }

        // Leave User-Agent unset on OkHttpDataSource.Factory so per-request headers from
        // ResolvingDataSource are not duplicated with a mismatched factory User-Agent.
        val resolvingFactory = ResolvingDataSource.Factory(
            ChunkedDataSource.Factory(OkHttpDataSource.Factory(Http.client), STREAM_CHUNK_BYTES),
            streamResolver,
        )
        val dataSourceFactory = DefaultDataSource.Factory(this, resolvingFactory)
        mediaSourceFactory = DefaultMediaSourceFactory(
            PhoneAudio.Factory(this, AudioCache.playbackFactory(dataSourceFactory)),
            // Some music files don't say where each second is; without this nobody could skip ahead in them.
            DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true),
        )
            .setLoadErrorHandlingPolicy(PermanentAwareLoadErrorPolicy())

        val player = buildPlayer()

        val covers = CoverLoader(this)
        session = MediaLibrarySession.Builder(this, player, SessionCallback(this, covers, scope))
            .setSessionActivity(openPlayer())
            .setBitmapLoader(CacheBitmapLoader(covers))
            .build()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_notification) },
        )
        HistoryStore.init(this)
        BlockedArtists.init(this)
        Scrobbler.init(this)
        val authStore = (application as DotApp).authStore
        QueueStore.attach(
            player = player,
            prefs = getSharedPreferences(QueueStore.PREFS, MODE_PRIVATE),
            newPlayer = { buildPlayer() },
            setSessionPlayer = { p ->
                session?.player = p
                NowPlaying.follow(p)
            },
        ) {
            (if (authStore.isSignedIn) authStore.cookie else null) to authStore.authUser
        }
        NowPlaying.follow(player)
        // The service ended while the phone was controlling a computer, and still is.
        if (Devices.isRemote()) QueueStore.useRemotePlayer()
        DotWidgets.attach(this)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    /** Where a tap on the notification, the lock screen or a media widget leads. */
    private fun openPlayer(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        AppLinks.playerIntent(this),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val result = super.onStartCommand(intent, flags, startId)
        PlayerCommands.from(intent)?.let(::perform)
        return result
    }

    /** A button on one of our widgets. The service may have been started just for it. */
    @OptIn(UnstableApi::class)
    private fun perform(command: PlayerCommands.Command) {
        val s = session ?: return
        if (!goInFront() && !s.player.playWhenReady) {
            stopSelf()
            return
        }
        if (s.player.mediaItemCount == 0) {
            Util.stopForeground(this, true)
            stopSelf()
            return
        }
        addSession(s)
        when (command) {
            PlayerCommands.Command.TOGGLE -> Util.handlePlayPauseButtonAction(s.player)
            PlayerCommands.Command.PREVIOUS, PlayerCommands.Command.NEXT -> {
                SessionCallback.skip(back = command == PlayerCommands.Command.PREVIOUS)
                // Going back to the start of a paused song leaves it paused, but a button asks for
                // music. A room decides that for itself.
                if (!PartyClient.inRoom()) Util.handlePlayButtonAction(s.player)
            }
        }
        // A computer or a room answers a moment later, or not at all when it is out of reach. Then
        // nothing here changes, and the player's own notification has to be asked for.
        scope.launch {
            delay(ANSWER_WAIT_MS)
            if (session === s && !s.player.playWhenReady) triggerNotificationUpdate()
        }
    }

    /**
     * Android ends an app that is started by a button like ours and doesn't show a notification
     * within seconds. The player's own does if it is up; otherwise an empty one stands in until
     * the player puts its own in the same place.
     */
    @OptIn(UnstableApi::class)
    private fun goInFront(): Boolean {
        val id = DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID
        val manager = getSystemService(NotificationManager::class.java)
        val notification = manager.activeNotifications.firstOrNull { it.id == id }?.notification ?: standIn(manager)
        return try {
            Util.setForegroundServiceNotification(
                this,
                id,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                "mediaPlayback",
            )
            true
        } catch (_: IllegalStateException) {
            false
        }
    }

    @OptIn(UnstableApi::class)
    private fun standIn(manager: NotificationManager): Notification {
        val channel = DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID
        Util.ensureNotificationChannel(
            manager,
            channel,
            getString(DefaultMediaNotificationProvider.DEFAULT_CHANNEL_NAME_RESOURCE_ID),
        )
        return NotificationCompat.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
            .build()
    }

    /**
     * With a song paused the player stays for a while after the app is swiped away, like the music
     * itself does: widgets and the lock screen can only show a player that is there.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if ((session?.player?.mediaItemCount ?: 0) == 0) stopSelf()
    }

    override fun onDestroy() {
        // First, while it is still known what was on.
        DotWidgets.detach(this)
        NowPlaying.follow(null)
        QueueStore.detach()
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    @OptIn(UnstableApi::class)
    private class PermanentAwareLoadErrorPolicy : DefaultLoadErrorHandlingPolicy() {
        override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            if (isPermanent(loadErrorInfo.exception)) return C.TIME_UNSET
            return super.getRetryDelayMsFor(loadErrorInfo)
        }

        private fun isPermanent(error: Throwable?): Boolean {
            var cause = error
            var depth = 0
            while (cause != null && depth++ < 8) {
                if (cause is StreamResolver.PermanentlyUnplayableException) return true
                cause = cause.cause?.takeIf { it !== cause }
            }
            return false
        }
    }

    private companion object {
        const val RESOLVE_TIMEOUT_MS = 30_000L
        const val STREAM_CHUNK_BYTES = 1024L * 1024
        const val ANSWER_WAIT_MS = 2_000L
    }
}
