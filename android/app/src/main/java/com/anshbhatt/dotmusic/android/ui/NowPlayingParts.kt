package com.anshbhatt.dotmusic.android.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import coil.compose.AsyncImage
import com.anshbhatt.dotmusic.android.ui.player.FinerCover
import com.anshbhatt.dotmusic.android.ui.player.rememberRested
import com.anshbhatt.dotmusic.android.data.lyrics.Lyrics
import com.anshbhatt.dotmusic.android.playback.RepeatMode
import kotlin.math.abs
import kotlinx.coroutines.launch

@Composable
fun NowPlayingSleeve(
    imageUrl: String?,
    isPlaying: Boolean,
    onSwipeNext: () -> Unit,
    onSwipePrevious: () -> Unit,
    modifier: Modifier = Modifier,
    sizeCap: Dp = Dp.Unspecified,
) {
    val dimAlpha by animateFloatAsState(
        targetValue = if (isPlaying) 0f else 0.18f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 300f),
        label = "sleeveDim",
    )
    val offsetX = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val thresholdPx = with(LocalDensity.current) { 72.dp.toPx() }
    val dragState = rememberDraggableState { delta ->
        scope.launch {
            offsetX.snapTo(offsetX.value + delta)
        }
    }
    val shape = RoundedCornerShape(16.dp)
    val maxCap = if (sizeCap.isSpecified) sizeCap else 560.dp
    val rested = rememberRested()

    Box(
        modifier = modifier
            .widthIn(max = maxCap)
            .fillMaxWidth()
            .aspectRatio(1f)
            .reportTo(Flight.playerCover)
            .graphicsLayer {
                translationX = offsetX.value
                rotationZ = offsetX.value / 60f
                // Hidden while the Signature expand flies a copy of the cover into this spot.
                alpha = if (Flight.hidePlayerCover) 0f else (1f - abs(offsetX.value) / 1200f).coerceIn(0f, 1f)
            }
            .draggable(
                state = dragState,
                orientation = Orientation.Horizontal,
                onDragStopped = {
                    when {
                        offsetX.value < -thresholdPx -> onSwipeNext()
                        offsetX.value > thresholdPx -> onSwipePrevious()
                    }
                    offsetX.animateTo(0f, spring())
                },
            )
            .shadow(28.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(shape)
            .background(Color(0xFF08080A))
            .border(0.75.dp, Dot.Text.copy(alpha = 0.08f), shape),
    ) {
        Crossfade(
            targetState = imageUrl,
            animationSpec = tween(350),
            modifier = Modifier.drawWithContent {
                drawContent()
                val a = dimAlpha
                if (a > 0f) {
                    drawRect(Color.Black, alpha = a)
                }
            },
            label = "sleeveArt",
        ) { url ->
            AsyncImage(
                model = thumb(url, 800),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (rested && url == imageUrl) FinerCover(url, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
fun Scrubber(
    positionMs: Long,
    durationMs: Long,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    var widthPx by remember { mutableStateOf(1f) }
    val dur = durationMs.coerceAtLeast(1L)
    val currentOnSeek by rememberUpdatedState(onSeekTo)
    val currentDur by rememberUpdatedState(dur)
    val fraction = (dragFraction ?: (positionMs.toFloat() / dur)).coerceIn(0f, 1f)
    val trackHeight by animateDpAsState(
        targetValue = if (dragFraction != null) 12.dp else 7.dp,
        label = "scrubberHeight",
    )
    val trackShape = RoundedCornerShape(50)

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val f = (offset.x / widthPx).coerceIn(0f, 1f)
                        currentOnSeek((f * currentDur).toLong())
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            dragFraction = (offset.x / widthPx).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            dragFraction?.let { f ->
                                currentOnSeek((f * currentDur).toLong())
                            }
                            dragFraction = null
                        },
                        onDragCancel = {
                            dragFraction = null
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            dragFraction = (change.position.x / widthPx).coerceIn(0f, 1f)
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(trackHeight)
                    .clip(trackShape)
                    .background(Dot.Text.copy(alpha = 0.26f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .background(Dot.Text.copy(alpha = 0.92f)),
                )
            }
        }

        val shownMs = dragFraction?.let { (it * dur).toLong() } ?: positionMs.coerceAtLeast(0L)
        val remainingMs = (durationMs - shownMs).coerceAtLeast(0L)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatTime(shownMs),
                fontFamily = Doto,
                fontWeight = FontWeight.Bold,
                fontSize = DotType.Md,
                color = Dot.Text.copy(alpha = 0.78f),
            )
            Text(
                text = "-${formatTime(remainingMs)}",
                fontFamily = Doto,
                fontWeight = FontWeight.Bold,
                fontSize = DotType.Md,
                color = Dot.Text.copy(alpha = 0.78f),
            )
        }
    }
}

@Composable
fun Transport(
    isPlaying: Boolean,
    isBuffering: Boolean,
    shuffle: Boolean,
    repeat: RepeatMode,
    canSkipNext: Boolean,
    onToggleShuffle: () -> Unit,
    onPrevious: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onCycleRepeat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val shuffleInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .size(40.dp)
                .pressScale(shuffleInteraction)
                .clickable(
                    interactionSource = shuffleInteraction,
                    indication = null,
                    onClick = onToggleShuffle,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Shuffle,
                contentDescription = "Shuffle",
                tint = if (shuffle) DotColors.Dot else Dot.Text.copy(alpha = 0.6f),
                modifier = Modifier.size(22.dp),
            )
        }

        val prevInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .size(53.dp)
                .pressScale(prevInteraction)
                .clickable(
                    interactionSource = prevInteraction,
                    indication = null,
                    onClick = onPrevious,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.SkipPrevious,
                contentDescription = "Previous",
                tint = Dot.Text,
                modifier = Modifier.size(34.dp),
            )
        }

        val playInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .size(74.dp)
                .pressScale(playInteraction)
                .clip(CircleShape)
                .background(Dot.Text)
                .clickable(
                    interactionSource = playInteraction,
                    indication = null,
                    onClick = onTogglePlay,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (isBuffering) {
                DotLoader(
                    size = 30.dp,
                    color = DotColors.OnInverse,
                )
            } else {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = "Play or pause",
                    tint = DotColors.OnInverse,
                    modifier = Modifier.size(36.dp),
                )
            }
        }

        val nextInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .size(53.dp)
                .pressScale(nextInteraction)
                .clickable(
                    interactionSource = nextInteraction,
                    indication = null,
                    enabled = canSkipNext,
                    onClick = onNext,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.SkipNext,
                contentDescription = "Next",
                tint = Dot.Text.copy(alpha = if (canSkipNext) 1f else 0.35f),
                modifier = Modifier.size(34.dp),
            )
        }

        val repeatInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .size(40.dp)
                .pressScale(repeatInteraction)
                .clickable(
                    interactionSource = repeatInteraction,
                    indication = null,
                    onClick = onCycleRepeat,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (repeat == RepeatMode.ONE) {
                    Icons.Rounded.RepeatOne
                } else {
                    Icons.Rounded.Repeat
                },
                contentDescription = "Repeat",
                tint = if (repeat != RepeatMode.OFF) {
                    DotColors.Dot
                } else {
                    Dot.Text.copy(alpha = 0.6f)
                },
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
fun PlayerActionRow(
    deviceLabel: String,
    remote: Boolean,
    queueCount: Int,
    onLyrics: () -> Unit,
    onDevices: () -> Unit,
    onQueue: () -> Unit,
    modifier: Modifier = Modifier,
    lyricsOn: Boolean = false,
) {
    val hazeState = LocalHazeState.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val lyricsInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .semantics(mergeDescendants = true) {
                    contentDescription = if (lyricsOn) "Close lyrics" else "Lyrics"
                    role = Role.Button
                }
                .size(44.dp)
                .pressScale(lyricsInteraction)
                .clickable(
                    interactionSource = lyricsInteraction,
                    indication = null,
                    onClick = onLyrics,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Lyrics,
                contentDescription = null,
                tint = if (lyricsOn) Dot.Red else Dot.Text.copy(alpha = 0.85f),
                modifier = Modifier.size(22.dp),
            )
        }

        val deviceInteraction = remember { MutableInteractionSource() }
        val pillShape = RoundedCornerShape(50)
        Row(
            modifier = Modifier
                .height(36.dp)
                .pressScale(deviceInteraction)
                .glass(pillShape)
                .clickable(
                    interactionSource = deviceInteraction,
                    indication = null,
                    onClick = onDevices,
                )
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val tint = if (remote) DotColors.Dot else Dot.Text.copy(alpha = 0.85f)
            Icon(
                imageVector = Icons.Rounded.Devices,
                contentDescription = "Devices",
                tint = tint,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = deviceLabel,
                fontFamily = Geist,
                fontSize = DotType.Md,
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        val queueInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .semantics(mergeDescendants = true) {
                    contentDescription = if (queueCount > 0) "Up next, $queueCount songs" else "Up next"
                    role = Role.Button
                }
                .size(44.dp)
                .pressScale(queueInteraction)
                .clickable(
                    interactionSource = queueInteraction,
                    indication = null,
                    onClick = onQueue,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.QueueMusic,
                contentDescription = null,
                tint = Dot.Text.copy(alpha = 0.85f),
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
