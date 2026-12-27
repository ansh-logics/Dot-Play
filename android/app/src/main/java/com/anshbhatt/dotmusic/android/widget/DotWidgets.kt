package com.anshbhatt.dotmusic.android.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.data.lyrics.LyricsStore
import com.anshbhatt.dotmusic.android.playback.NowPlaying
import com.anshbhatt.dotmusic.android.playback.QueueStore
import com.anshbhatt.dotmusic.android.ui.SkinPref
import com.anshbhatt.dotmusic.android.ui.ThemePrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Decides when our home screen widgets are drawn. While the player runs they follow it
 * ([attach]); the rest of the time they show the last song, paused, and are only drawn when the
 * phone asks or the look may have changed ([refresh]). Main thread only.
 */
object DotWidgets {
    /** What an alarm sends to find out whether the app is still there, see [Live.guard]. */
    internal const val CHECK = "com.anshbhatt.dotmusic.android.widget.CHECK"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stage: Stage? = null
    private var live: Live? = null
    private var still: Job? = null

    /** The player runs from now on: follow it. */
    fun attach(context: Context) {
        if (live != null) return
        val stage = stage(context)
        still?.cancel()
        live = Live(context.applicationContext, stage).also { it.start() }
    }

    /** The player is about to end: leave the widgets with its song, paused. */
    fun detach(context: Context) {
        val last = live?.stop() ?: return
        live = null
        draw(context) { last }
    }

    /**
     * Draws again what isn't up to date. [ids] are drawn in any case: the phone has nothing (or
     * the wrong size) for them. Call it when the app leaves the screen, so that a look chosen in
     * the settings shows at once.
     */
    fun refresh(context: Context, ids: IntArray = IntArray(0), done: () -> Unit = {}) {
        stage(context).board.forget(ids)
        val live = live
        if (live != null) {
            live.again()
            done()
        } else {
            draw(context, done) { saved(context) }
        }
    }

    private fun draw(context: Context, done: () -> Unit = {}, state: () -> WidgetState) {
        val stage = stage(context)
        still?.cancel()
        still = scope.launch {
            try {
                // A provider gets about ten seconds from the phone.
                withTimeoutOrNull(8_000L) {
                    val placed = stage.placed()
                    if (placed.isNotEmpty()) {
                        val now = state()
                        stage.show(placed) { now }
                    }
                }
            } finally {
                done()
            }
        }
    }

    private fun stage(context: Context): Stage = stage ?: run {
        val app = context.applicationContext
        SkinPref.init(app)
        ThemePrefs.init(app)
        LyricsStore.init(app)
        Stage(app, scope).also { stage = it }
    }

    /** The song that was left on. */
    private fun saved(context: Context): WidgetState {
        val saved = QueueStore.saved(context)
        val song = saved.session.current
        return WidgetState(song, playing = false, positionMs = saved.positionMs, durationMs = (song?.durationSec ?: 0L) * 1000L)
    }

    /** What is needed to draw the widgets, once for the whole app. */
    private class Stage(private val context: Context, scope: CoroutineScope) {
        val board = WidgetBoard(context)

        // One at a time, so that they can share their tools.
        @OptIn(ExperimentalCoroutinesApi::class)
        private val drawing = Dispatchers.Default.limitedParallelism(1)
        private val cover = ForSong(scope) { loadCover(context, it) }
        private val words = ForSong(scope, ::loadWords)
        private var last: Song? = null

        suspend fun placed(): List<Placed> = withContext(drawing) { board.placed() }

        /** Draws [placed], and while the song plays goes on until it is cancelled. */
        suspend fun show(placed: List<Placed>, read: () -> WidgetState) {
            val pace = Pace()
            while (true) {
                val song = read().song
                cover.want(song)
                words.want(song.takeIf { placed.any { it.kind == WidgetKind.LYRICS } })
                if (song != last) {
                    // A new song: better a moment later than first without its cover.
                    val from = SystemClock.elapsedRealtime()
                    cover.await(PATIENCE_MS)
                    words.await(PATIENCE_MS - (SystemClock.elapsedRealtime() - from))
                    last = song
                }
                val phone = Phone.of(context)
                val looks = WidgetLooks.of(SkinPref.skin.value, ThemePrefs.family.value, ThemePrefs.mode.value)
                val rows = words.value
                val art = cover.value
                val at = SystemClock.elapsedRealtime()
                val state = read().singing(rows)
                val drew = withContext(drawing) { board.show(placed, state, art, looks, phone) }
                val now = SystemClock.elapsedRealtime()
                if (drew) pace.drew(now)
                val late = cover.loading || words.loading
                if (!state.playing) {
                    if (!late) return
                    joinLoads(Long.MAX_VALUE)
                    continue
                }
                val next = listOfNotNull(
                    withContext(drawing) { board.untilNext(placed, state, phone) },
                    rows?.let { untilNextWords(it, state.wordSeconds) },
                ).minOrNull() ?: UNKNOWN_MS
                // A blink later than that, or it might be a blink too early.
                val due = at + (next / QueueStore.rate.value.coerceAtLeast(0.1f)).toLong() + 30L
                val wait = maxOf(due - now, pace.wait(now), if (drew) 0L else STUCK_MS)
                if (late) joinLoads(wait) else delay(wait)
            }
        }

        /** The pictures in the phone's list of widgets, in the look the app has now. */
        suspend fun offerPreviews() {
            val looks = WidgetLooks.of(SkinPref.skin.value, ThemePrefs.family.value, ThemePrefs.mode.value)
            withContext(drawing) { board.offerPreviews(looks, Phone.of(context)) }
        }

        /** Waits until what is still loading has come, but no longer than [ms]. */
        private suspend fun joinLoads(ms: Long) {
            withTimeoutOrNull(ms) {
                cover.await(Long.MAX_VALUE)
                words.await(Long.MAX_VALUE)
            }
        }
    }

    /** Follows the player while it runs. */
    private class Live(private val context: Context, private val stage: Stage) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val awake = MutableStateFlow(context.getSystemService(PowerManager::class.java).isInteractive)
        private val changes = MutableStateFlow(0)
        private val alarms = context.getSystemService(AlarmManager::class.java)

        /** What was on when we last looked, for when the player is gone. */
        private var held: WidgetState? = null
        private var heldAt = 0L

        private val screen = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                awake.value = intent.action == Intent.ACTION_SCREEN_ON
            }
        }

        private val phone = object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) = again()

            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = Unit
        }

        fun start() {
            val filter = IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }
            ContextCompat.registerReceiver(context, screen, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            context.registerComponentCallbacks(phone)
            scope.launch {
                // Not while the app is busy starting.
                delay(PREVIEWS_AFTER_MS)
                stage.offerPreviews()
            }
            val player = combine(NowPlaying.song, NowPlaying.playing, NowPlaying.jumps, QueueStore.rate) { song, _, _, _ -> song }
            val look = combine(SkinPref.skin, ThemePrefs.family, ThemePrefs.mode) { _, _, _ -> }
            val rest = combine(awake, changes, LyricsStore.offsets) { _, _, _ -> }
            scope.launch {
                combine(player, look, rest) { song, _, _ -> song }.collectLatest { song ->
                    // Another song changes all of these at once.
                    delay(SETTLE_MS)
                    val now = read(song)
                    held = now
                    heldAt = SystemClock.elapsedRealtime()
                    val placed = stage.placed()
                    guard(now.takeIf { placed.isNotEmpty() })
                    if (placed.isNotEmpty() && awake.value) stage.show(placed) { read(song) }
                }
            }
        }

        fun again() = changes.update { it + 1 }

        /** Lets go of the player and tells where its song was left. */
        fun stop(): WidgetState {
            scope.cancel()
            context.unregisterReceiver(screen)
            context.unregisterComponentCallbacks(phone)
            alarms.cancel(check())
            val own = saved(context)
            // A computer's song is not what the buttons play from now on.
            val last = held?.takeIf { it.song?.videoId == own.song?.videoId } ?: return own
            val since = if (last.playing) ((SystemClock.elapsedRealtime() - heldAt) * QueueStore.rate.value).toLong() else 0L
            val position = last.positionMs + since
            return last.copy(playing = false, positionMs = if (last.durationMs > 0L) position.coerceAtMost(last.durationMs) else position)
        }

        private fun read(song: Song?) = WidgetState(
            song = song,
            playing = NowPlaying.playing.value,
            positionMs = NowPlaying.positionMs(),
            durationMs = NowPlaying.durationMs().takeIf { it > 0L } ?: ((song?.durationSec ?: 0L) * 1000L),
        )

        /**
         * The phone can end the app without a word, and a widget would show a playing song for
         * ever. So an alarm asks once this song must be over. Every new song puts it off; if the
         * app is gone it draws the widgets paused. It doesn't wake the phone.
         */
        private fun guard(state: WidgetState?) {
            if (state == null || !state.playing) {
                alarms.cancel(check())
                return
            }
            val left = (state.durationMs - state.positionMs).coerceIn(0L, LONGEST_MS)
            alarms.set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + left + 30_000L, check())
        }

        private fun check() = PendingIntent.getBroadcast(
            context, 0, Intent(context, DotWidget::class.java).setAction(CHECK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** How long a new song's cover and words may take before the widgets are drawn without them. */
    private const val PATIENCE_MS = 600L
    private const val SETTLE_MS = 80L

    /** How long to wait after nothing had changed: the song may be stuck on a bad connection. */
    private const val STUCK_MS = 500L

    /** How long to wait when nothing tells when the picture will change. */
    private const val UNKNOWN_MS = 5_000L
    private const val LONGEST_MS = 5 * 60_000L
    private const val PREVIEWS_AFTER_MS = 6_000L
}
