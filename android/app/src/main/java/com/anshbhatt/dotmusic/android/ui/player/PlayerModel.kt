package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.data.lyrics.Lyrics
import com.anshbhatt.dotmusic.android.playback.RepeatMode
import com.anshbhatt.dotmusic.android.ui.Haptics
import com.anshbhatt.dotmusic.android.ui.LoadState
import com.anshbhatt.dotmusic.android.ui.formatTime
import com.anshbhatt.dotmusic.android.ui.rememberHaptics
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/**
 * What a player design shows. [position] is a State on purpose: it changes four times a second,
 * so read it only while drawing (or in derivedStateOf), never in a composable's body.
 */
@Immutable
data class PlayerUi(
    val song: Song,
    /** What plays after this song, soonest first. */
    val next: List<Song>,
    val isPlaying: Boolean,
    val isBuffering: Boolean,
    val position: State<Long>,
    val durationMs: Long,
    val shuffle: Boolean,
    val repeat: RepeatMode,
    /** null while it isn't known (signed out, or still asking). */
    val liked: Boolean?,
    /** Playing on another device. */
    val remote: Boolean,
    val lyrics: LoadState<Lyrics>?,
    val lyricsOffset: Double,
) {
    val canSkipNext: Boolean get() = next.isNotEmpty()
}

/** What a player design can do. */
@Stable
class PlayerActions(
    val togglePlay: () -> Unit = {},
    val previous: () -> Unit = {},
    val next: () -> Unit = {},
    val toggleShuffle: () -> Unit = {},
    val cycleRepeat: () -> Unit = {},
    val seekTo: (Long) -> Unit = {},
    val toggleLike: () -> Unit = {},
    val close: () -> Unit = {},
    val more: () -> Unit = {},
    val devices: () -> Unit = {},
    val queue: () -> Unit = {},
    /** Opens the player design picker (holding the cover). */
    val pickStyle: () -> Unit = {},
    val changeLyricsOffset: (Double) -> Unit = {},
)

/**
 * Where the song is, and where a finger is moving it to. Every shape of progress line (bar,
 * curve, ring, wave) shares it. After letting go it stays put until the song has caught up, so
 * the knob never jumps back. Read [fraction] and [shownMs] only while drawing.
 */
@Stable
class SeekState internal constructor(
    private val position: State<Long>,
    private val haptics: Haptics?,
) {
    internal var durationMs by mutableStateOf(1L)
    internal var onSeek: (Long) -> Unit = {}
    private var held by mutableFloatStateOf(-1f)
    internal var releases by mutableIntStateOf(0)
    private var step = 0

    /** The song changed under the finger: what is left of that drag means nothing for the new one. */
    private var stale = false

    var dragging by mutableStateOf(false)
        private set

    /** False until the song's length is known: there is no place to show and none to seek to. */
    val known: Boolean get() = durationMs > 1L

    /** 0..1 along the song. */
    val fraction: Float
        get() = if (!known) 0f else if (held >= 0f) held else (position.value.toFloat() / durationMs).coerceIn(0f, 1f)

    val shownMs: Long
        get() = if (!known) position.value.coerceAtLeast(0L) else if (held >= 0f) (held * durationMs).toLong() else position.value.coerceIn(0L, durationMs)

    fun start(f: Float) {
        stale = false
        dragging = true
        held = f.coerceIn(0f, 1f)
        step = stepOf(held)
    }

    fun move(f: Float) {
        if (stale) return
        if (!dragging) return start(f)
        held = f.coerceIn(0f, 1f)
        val s = stepOf(held)
        if (s != step) {
            step = s
            haptics?.tick()
        }
    }

    fun end() {
        stale = false
        if (!dragging) return
        dragging = false
        if (!known) {
            held = -1f
            return
        }
        onSeek((held * durationMs).toLong())
        releases++
    }

    fun cancel() {
        stale = false
        dragging = false
        held = -1f
    }

    /** Another song: it starts from its own beginning, whatever the finger is doing. */
    internal fun newSong() {
        val finger = dragging
        cancel()
        stale = finger
    }

    /** A tap somewhere on the line. */
    fun jump(f: Float) {
        start(f)
        end()
    }

    internal suspend fun waitForSong() {
        val target = (held * durationMs).toLong()
        withTimeoutOrNull(1200) { snapshotFlow { position.value }.first { abs(it - target) < 1200 } }
        if (!dragging) held = -1f
    }

    /** A tick every 5% while dragging. */
    private fun stepOf(f: Float) = (f * 20f).toInt()
}

@Composable
fun rememberSeek(ui: PlayerUi, actions: PlayerActions): SeekState {
    val haptics = rememberHaptics()
    val seek = remember(ui.position) { SeekState(ui.position, haptics) }
    val onSeek by rememberUpdatedState(actions.seekTo)
    seek.durationMs = ui.durationMs.coerceAtLeast(1L)
    seek.onSeek = { onSeek(it) }
    LaunchedEffect(seek, seek.releases) { if (seek.releases > 0) seek.waitForSong() }
    LaunchedEffect(ui.song.videoId) { seek.newSong() }
    return seek
}

/** What a screen reader says about, and can do with, a progress line of any shape. */
fun Modifier.seekSemantics(seek: SeekState): Modifier = semantics {
    contentDescription = "Song position"
    stateDescription = if (seek.known) "${formatTime(seek.shownMs)} of ${formatTime(seek.durationMs)}" else formatTime(seek.shownMs)
    progressBarRangeInfo = ProgressBarRangeInfo(seek.fraction, 0f..1f)
    setProgress { f ->
        seek.jump(f)
        true
    }
}
