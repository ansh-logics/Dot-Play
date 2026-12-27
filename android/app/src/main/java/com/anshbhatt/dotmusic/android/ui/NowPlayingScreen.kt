package com.anshbhatt.dotmusic.android.ui

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.data.lyrics.Lyrics
import com.anshbhatt.dotmusic.android.playback.RepeatMode
import com.anshbhatt.dotmusic.android.playback.SleepTimer
import com.anshbhatt.dotmusic.android.ui.player.DotPlayer
import com.anshbhatt.dotmusic.android.ui.player.PlayerActions
import com.anshbhatt.dotmusic.android.ui.player.PlayerBackground
import com.anshbhatt.dotmusic.android.ui.player.PlayerStylePicker
import com.anshbhatt.dotmusic.android.ui.player.PlayerStylePref
import com.anshbhatt.dotmusic.android.ui.player.PlayerStyleRow
import com.anshbhatt.dotmusic.android.ui.player.PlayerUi
import com.anshbhatt.dotmusic.android.ui.player.PlayerWordsSwitch
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze

/**
 * The full-screen player with its sheets. Signature, Glass and Plain show the chosen player
 * design ([DotPlayer]); the tape deck and the pod have layouts of their own.
 */
@Composable
fun NowPlayingScreen(
    song: Song,
    isPlaying: Boolean,
    isBuffering: Boolean,
    position: State<Long>,
    durationMs: Long,
    upNext: List<Song>,
    hasPrevious: Boolean,
    onTogglePlay: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onPlay: (Song) -> Unit,
    onDismiss: () -> Unit,
    shuffle: Boolean,
    repeat: RepeatMode,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onRemoveUpNext: ((Int) -> Unit)?,
    /** null where the queue isn't this phone's own: its order can't be changed, or a removal undone. */
    onMoveUpNext: ((from: Int, to: Int) -> Unit)? = null,
    onUndoUpNext: (() -> Unit)? = null,
    onClearUpNext: (() -> Unit)? = null,
    liked: Boolean?,
    onToggleLike: () -> Unit,
    lyricsState: LoadState<Lyrics>?,
    lyricsOffset: Double,
    onLyricsOffsetChange: (Double) -> Unit,
    rate: Float,
    sleep: SleepTimer?,
    crossfade: Int,
    onRate: (Float) -> Unit,
    onSleepMinutes: (Int) -> Unit,
    onSleepEndOfTrack: () -> Unit,
    onCancelSleep: () -> Unit,
    onCrossfade: (Int) -> Unit,
    deviceLabel: String,
    remote: Boolean,
    onDevices: () -> Unit,
) {
    val npHaze = remember { HazeState() }
    val overlayHaze = LocalOverlayHaze.current
    DisposableEffect(npHaze, overlayHaze) {
        overlayHaze?.state = npHaze
        onDispose { if (overlayHaze?.state === npHaze) overlayHaze.state = null }
    }
    var showExtras by rememberSaveable { mutableStateOf(false) }
    var showQueue by rememberSaveable { mutableStateOf(false) }
    var showStyles by rememberSaveable { mutableStateOf(false) }
    val skin = LocalSkin.current
    val machine = skin == Skin.CASSETTE || skin == Skin.POD
    val style by PlayerStylePref.style.collectAsStateWithLifecycle()

    val ui = PlayerUi(
        song = song,
        next = upNext,
        isPlaying = isPlaying,
        isBuffering = isBuffering,
        position = position,
        durationMs = durationMs,
        shuffle = shuffle,
        repeat = repeat,
        liked = liked,
        remote = remote,
        lyrics = lyricsState,
        lyricsOffset = lyricsOffset,
    )
    val actions = remember(onTogglePlay, onPrevious, onNext, onToggleShuffle, onCycleRepeat, onSeekTo, onToggleLike, onDismiss, onDevices, onLyricsOffsetChange) {
        PlayerActions(
            togglePlay = onTogglePlay,
            previous = onPrevious,
            next = onNext,
            toggleShuffle = onToggleShuffle,
            cycleRepeat = onCycleRepeat,
            seekTo = onSeekTo,
            toggleLike = onToggleLike,
            close = onDismiss,
            more = { showExtras = true },
            devices = onDevices,
            queue = { showQueue = true },
            pickStyle = { showStyles = true },
            changeLyricsOffset = onLyricsOffsetChange,
        )
    }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().haze(npHaze)) {
            if (machine) {
                DeckNowPlaying(
                    song = song,
                    isPlaying = isPlaying,
                    isBuffering = isBuffering,
                    position = position,
                    durationMs = durationMs,
                    upNext = upNext,
                    onTogglePlay = onTogglePlay,
                    onSeekTo = onSeekTo,
                    onPrevious = onPrevious,
                    onNext = onNext,
                    onPlay = onPlay,
                    onDismiss = onDismiss,
                    shuffle = shuffle,
                    repeat = repeat,
                    onToggleShuffle = onToggleShuffle,
                    onCycleRepeat = onCycleRepeat,
                    liked = liked,
                    onToggleLike = onToggleLike,
                    lyricsState = lyricsState,
                    lyricsOffset = lyricsOffset,
                    onLyricsOffsetChange = onLyricsOffsetChange,
                    rate = rate,
                    sleep = sleep,
                    deviceLabel = deviceLabel,
                    remote = remote,
                    onDevices = onDevices,
                    onMore = { showExtras = true },
                    onQueue = { showQueue = true },
                )
            } else {
                // While the poster flies this is under it: see PlayerExpand.
                Box(Modifier.drawWithContent { if (!Flight.hidePlayerCover) drawContent() }) { PlayerBackground(song.thumbnail) }
                DotPlayer(
                    ui = ui,
                    actions = actions,
                    style = style,
                    landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE,
                    modifier = Modifier.fillMaxSize().growsWithPoster(),
                )
            }
        }

        if (showStyles && !machine) {
            PlayerStylePicker(
                ui = ui,
                selected = style,
                onPick = PlayerStylePref::set,
                onDismiss = { showStyles = false },
            )
        }

        CompositionLocalProvider(LocalHazeState provides npHaze) {
            if (showQueue) {
                QueueSheet(
                    upNext = upNext,
                    onPlay = onPlay,
                    onRemove = onRemoveUpNext,
                    onDismiss = { showQueue = false },
                    onMove = onMoveUpNext,
                    onUndo = onUndoUpNext,
                    onClear = onClearUpNext,
                )
            }

            if (showExtras) {
                ExtrasSheet(
                    rate = rate,
                    sleep = sleep,
                    crossfade = crossfade,
                    onRate = onRate,
                    onSleepMinutes = onSleepMinutes,
                    onSleepEndOfTrack = onSleepEndOfTrack,
                    onCancelSleep = onCancelSleep,
                    onCrossfade = onCrossfade,
                    onDismiss = { showExtras = false },
                    header = if (machine) null else {
                        {
                            Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                                PlayerStyleRow(selected = style, onPick = PlayerStylePref::set)
                                if (style.hasWords) PlayerWordsSwitch()
                            }
                        }
                    },
                )
            }
        }
    }
}
