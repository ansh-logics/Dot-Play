package com.anshbhatt.dotmusic.android.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.data.lyrics.Lyrics
import com.anshbhatt.dotmusic.android.data.lyrics.SyncType
import com.anshbhatt.dotmusic.android.playback.RepeatMode
import com.anshbhatt.dotmusic.android.playback.SleepTimer
import com.anshbhatt.dotmusic.android.ui.kinetic.KineticLyricsView
import com.anshbhatt.dotmusic.android.ui.kinetic.LyricsStylePref
import com.anshbhatt.dotmusic.android.ui.skins.CassetteDeck
import com.anshbhatt.dotmusic.android.ui.skins.PodPlayer
import kotlinx.coroutines.launch

/** Kinetic lyrics are parked until the basic player UI is finished; Classic lyrics only. Flip to bring them back. */
private const val KINETIC_ENABLED = false

/**
 * The tape deck and the pod: players that look like a machine, so they keep their own layout.
 * The deck's lyrics button swaps it for a full lyrics page.
 */
@Composable
internal fun DeckNowPlaying(
    song: Song,
    isPlaying: Boolean,
    isBuffering: Boolean,
    position: State<Long>,
    durationMs: Long,
    upNext: List<Song>,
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
    liked: Boolean?,
    onToggleLike: () -> Unit,
    lyricsState: LoadState<Lyrics>?,
    lyricsOffset: Double,
    onLyricsOffsetChange: (Double) -> Unit,
    rate: Float,
    sleep: SleepTimer?,
    deviceLabel: String,
    remote: Boolean,
    onDevices: () -> Unit,
    onMore: () -> Unit,
    onQueue: () -> Unit,
) {
    val positionMs by position
    val lyricAccent = androidx.compose.ui.graphics.lerp(rememberCoverColor(song.thumbnail, Dot.Red), Dot.Text, 0.45f)
    val landscape = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val kinetic by LyricsStylePref.kinetic.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { LyricsStylePref.init(ctx) }
    var showLyrics by rememberSaveable { mutableStateOf(false) }

    val offsetY = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val closePx = with(density) { 160.dp.toPx() }
    // Swiping up opens the lyrics (the same view as the lyrics button); with the lyrics open,
    // swiping down goes back to the cover instead of closing the player.
    val openLyricsPx = with(density) { 96.dp.toPx() }
    val upDrag = remember { floatArrayOf(0f) }
    val draggableState = rememberDraggableState { delta ->
        if (delta < 0f && offsetY.value <= 0f) upDrag[0] -= delta
        scope.launch {
            offsetY.snapTo((offsetY.value + delta).coerceAtLeast(0f))
        }
    }
    val dragModifier = Modifier.draggable(
        state = draggableState,
        orientation = Orientation.Vertical,
        onDragStarted = { upDrag[0] = 0f },
        onDragStopped = { velocity ->
            val up = upDrag[0]
            upDrag[0] = 0f
            val down = offsetY.value > closePx || velocity > 2500f
            when {
                !showLyrics && (up > openLyricsPx || velocity < -2500f) -> {
                    showLyrics = true
                    offsetY.animateTo(0f, spring())
                }
                showLyrics && down -> {
                    showLyrics = false
                    offsetY.animateTo(0f, spring())
                }
                down -> onDismiss()
                else -> offsetY.animateTo(0f, spring())
            }
        },
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationY = offsetY.value
                alpha = 1f - (offsetY.value / (closePx * 3)).coerceIn(0f, 0.5f)
            },
    ) {
        ArtworkBackdrop(
            imageUrl = song.thumbnail,
            modifier = Modifier.fillMaxSize(),
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.06f),
                        1f to Color.Black.copy(alpha = 0.30f),
                    ),
                ),
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                // The cassette deck and pod player run under the system bars and inset their own controls.
                .then(if (!showLyrics && (LocalSkin.current == Skin.CASSETTE || LocalSkin.current == Skin.POD)) Modifier else Modifier.systemBarsPadding()),
        ) {
            AnimatedContent(
                targetState = showLyrics,
                transitionSpec = { Motion.swapUp().using(SizeTransform(clip = false)) },
                label = "lyricsSwap",
                modifier = Modifier.fillMaxSize(),
            ) { lyricsOn ->
            if (!lyricsOn) {
                when (LocalSkin.current) {
                    Skin.CASSETTE -> {
                        CassetteDeck(
                            title = song.title,
                            artist = song.artist,
                            imageUrl = song.thumbnail,
                            songId = song.videoId,
                            isPlaying = isPlaying,
                            positionMs = positionMs,
                            durationMs = durationMs,
                            onTogglePlay = onTogglePlay,
                            onPrevious = onPrevious,
                            onNext = onNext,
                            onSeek = onSeekTo,
                            onDismiss = onDismiss,
                            onMore = onMore,
                            onLyrics = { showLyrics = true },
                            lyricsState = lyricsState,
                            lyricsOffset = lyricsOffset,
                            onDevices = onDevices,
                            onQueue = onQueue,
                            deviceLabel = deviceLabel,
                            queueCount = upNext.size,
                            liked = liked,
                            onToggleLike = onToggleLike,
                            modifier = Modifier.fillMaxSize(),
                            dragModifier = dragModifier,
                        )
                    }
                    else -> {
                        PodPlayer(
                            title = song.title,
                            artist = song.artist,
                            imageUrl = song.thumbnail,
                            isPlaying = isPlaying,
                            positionMs = positionMs,
                            durationMs = durationMs,
                            upNext = upNext,
                            lyricsState = lyricsState,
                            lyricsOffset = lyricsOffset,
                            deviceLabel = deviceLabel,
                            liked = liked,
                            onTogglePlay = onTogglePlay,
                            onPrevious = onPrevious,
                            onNext = onNext,
                            onSeek = onSeekTo,
                            onPlay = onPlay,
                            onDismiss = onDismiss,
                            onMore = onMore,
                            onDevices = onDevices,
                            onToggleLike = onToggleLike,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            } else {
                val lyricsArea: @Composable (Modifier) -> Unit = { areaModifier ->
                    Column(modifier = areaModifier) {
                        val ready = (lyricsState as? LoadState.Ready<Lyrics>)?.value
                        val canKinetic = KINETIC_ENABLED && ready != null && ready.syncType != SyncType.NONE && ready.lines.isNotEmpty()
                        if (canKinetic) {
                            DotSegmented(
                                options = listOf("Kinetic", "Classic"),
                                selected = if (kinetic) 0 else 1,
                                onSelect = { LyricsStylePref.setKinetic(it == 0) },
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                            )
                        }
                        if (canKinetic && kinetic) {
                            KineticLyricsView(
                                lines = ready!!.lines,
                                positionMs = positionMs,
                                isPlaying = isPlaying,
                                offsetSec = lyricsOffset,
                                accent = lyricAccent,
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            LyricsPanel(
                                state = lyricsState,
                                positionMs = positionMs,
                                isPlaying = isPlaying,
                                offset = lyricsOffset,
                                onSeek = onSeekTo,
                                onOffsetChange = onLyricsOffsetChange,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                val controlsBlock: @Composable (Dp) -> Unit = { horizontalPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = horizontalPadding),
                    ) {
                        Text(
                            text = song.title,
                            style = DotText.CardTitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = artistLine(song),
                            inlineContent = phoneSign(song, Dot.Text.copy(alpha = 0.55f)),
                            fontFamily = Geist,
                            fontSize = DotType.Base,
                            color = Dot.Text.copy(alpha = 0.55f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Scrubber(
                        positionMs = positionMs,
                        durationMs = durationMs,
                        onSeekTo = onSeekTo,
                        modifier = Modifier.padding(horizontal = horizontalPadding),
                    )

                    Transport(
                        isPlaying = isPlaying,
                        isBuffering = isBuffering,
                        shuffle = shuffle,
                        repeat = repeat,
                        canSkipNext = upNext.isNotEmpty(),
                        onToggleShuffle = onToggleShuffle,
                        onPrevious = onPrevious,
                        onTogglePlay = onTogglePlay,
                        onNext = onNext,
                        onCycleRepeat = onCycleRepeat,
                        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                    )

                    // Same spot as on the player: the lit lyrics button closes the lyrics.
                    PlayerActionRow(
                        deviceLabel = deviceLabel,
                        remote = remote,
                        queueCount = upNext.size,
                        onLyrics = { showLyrics = false },
                        onDevices = onDevices,
                        onQueue = onQueue,
                        lyricsOn = true,
                        modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 6.dp),
                    )
                }

                if (landscape) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Big cover: the full height of the screen.
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxHeight()
                                .aspectRatio(1f, matchHeightConstraintsFirst = true),
                            contentAlignment = Alignment.Center,
                        ) {
                            NowPlayingSleeve(
                                imageUrl = song.thumbnail,
                                isPlaying = isPlaying,
                                onSwipeNext = onNext,
                                onSwipePrevious = onPrevious,
                                sizeCap = minOf(maxWidth, maxHeight),
                            )
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        ) {
                            PlayerTopBar(
                                liked = liked,
                                showLyrics = lyricsOn,
                                rate = rate,
                                sleep = sleep,
                                deviceLabel = deviceLabel,
                                remote = remote,
                                onDevices = onDevices,
                                onDismiss = onDismiss,
                                onOpenExtras = onMore,
                                onToggleLike = onToggleLike,
                                onToggleLyrics = { showLyrics = !showLyrics },
                                modifier = dragModifier,
                            )
                            lyricsArea(
                                Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            )
                            Scrubber(
                                positionMs = positionMs,
                                durationMs = durationMs,
                                onSeekTo = onSeekTo,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                DotIconButton(
                                    icon = Icons.Rounded.Lyrics,
                                    contentDescription = "Close lyrics",
                                    onClick = { showLyrics = false },
                                    kind = DotIconKind.Plain,
                                    size = 44.dp,
                                    tint = Dot.Red,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = song.title,
                                        style = DotText.CardTitle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = artistLine(song),
                                        inlineContent = phoneSign(song, Dot.Text.copy(alpha = 0.55f)),
                                        fontFamily = Geist,
                                        fontSize = DotType.Base,
                                        color = Dot.Text.copy(alpha = 0.55f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                DotIconButton(
                                    icon = Icons.Rounded.SkipPrevious,
                                    contentDescription = "Previous",
                                    onClick = onPrevious,
                                    kind = DotIconKind.Plain,
                                    size = 44.dp,
                                )
                                DotIconButton(
                                    icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play",
                                    onClick = onTogglePlay,
                                    kind = DotIconKind.Solid,
                                    size = 52.dp,
                                )
                                DotIconButton(
                                    icon = Icons.Rounded.SkipNext,
                                    contentDescription = "Next",
                                    onClick = onNext,
                                    kind = DotIconKind.Plain,
                                    size = 44.dp,
                                )
                            }
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        PlayerTopBar(
                            liked = liked,
                            showLyrics = lyricsOn,
                            rate = rate,
                            sleep = sleep,
                            deviceLabel = deviceLabel,
                            remote = remote,
                            onDevices = onDevices,
                            onDismiss = onDismiss,
                            onOpenExtras = onMore,
                            onToggleLike = onToggleLike,
                            onToggleLyrics = { showLyrics = !showLyrics },
                            modifier = dragModifier,
                        )
                        lyricsArea(Modifier.weight(1f))
                        controlsBlock(24.dp)
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun PlayerTopBar(
    liked: Boolean?,
    showLyrics: Boolean,
    rate: Float,
    sleep: SleepTimer?,
    deviceLabel: String,
    remote: Boolean,
    onDevices: () -> Unit,
    onDismiss: () -> Unit,
    onOpenExtras: () -> Unit,
    onToggleLike: () -> Unit,
    onToggleLyrics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DotIconButton(
            icon = Icons.Rounded.KeyboardArrowDown,
            contentDescription = "Close",
            onClick = onDismiss,
            kind = DotIconKind.Plain,
            size = 44.dp,
        )
        Text(
            text = if (remote) "Playing on $deviceLabel" else "Now playing",
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.Center,
            fontSize = DotType.Base,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (remote) Color(0xFFD71921) else colors.onSurfaceVariant,
        )
        var menuOpen by remember { mutableStateOf(false) }
        Box {
            DotIconButton(
                icon = Icons.Rounded.MoreHoriz,
                contentDescription = "More",
                onClick = { menuOpen = true },
                kind = DotIconKind.Plain,
                size = 44.dp,
                tint = if (sleep != null || rate != 1f || remote) Dot.Red else null,
            )
            GlassDropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
            ) {
                if (liked != null) {
                DropdownMenuItem(
                    text = { Text(if (liked) "Remove from Liked" else "Like", fontFamily = Geist, fontSize = DotType.Base, color = DotColors.OnSurface) },
                    onClick = { menuOpen = false; onToggleLike() },
                )
                }
                DropdownMenuItem(
                    text = { Text(if (remote) "Playing on $deviceLabel" else "Playing on", fontFamily = Geist, fontSize = DotType.Base, color = DotColors.OnSurface) },
                    onClick = { menuOpen = false; onDevices() },
                )
                if (!remote) {
                DropdownMenuItem(
                    text = { Text("Speed and sleep", fontFamily = Geist, fontSize = DotType.Base, color = DotColors.OnSurface) },
                    onClick = { menuOpen = false; onOpenExtras() },
                )
                }
                DropdownMenuItem(
                    text = { Text(if (showLyrics) "Hide lyrics" else "Show lyrics", fontFamily = Geist, fontSize = DotType.Base, color = DotColors.OnSurface) },
                    onClick = { menuOpen = false; onToggleLyrics() },
                )
            }
        }
    }
}
