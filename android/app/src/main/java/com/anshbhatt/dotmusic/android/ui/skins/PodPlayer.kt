package com.anshbhatt.dotmusic.android.ui.skins

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.data.lyrics.Lyrics
import com.anshbhatt.dotmusic.android.data.lyrics.LyricsParse
import com.anshbhatt.dotmusic.android.data.lyrics.RowKind
import com.anshbhatt.dotmusic.android.data.lyrics.SyncType
import com.anshbhatt.dotmusic.android.ui.BarlowCondensed
import com.anshbhatt.dotmusic.android.ui.Geist
import com.anshbhatt.dotmusic.android.ui.LoadState
import com.anshbhatt.dotmusic.android.ui.LocalReduceEffects
import com.anshbhatt.dotmusic.android.ui.SpaceGrotesk
import com.anshbhatt.dotmusic.android.ui.kinetic.LyricScript
import com.anshbhatt.dotmusic.android.ui.kinetic.Script
import com.anshbhatt.dotmusic.android.ui.kinetic.lyricFont
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sign
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class PodPage(val title: String) {
    NOW_PLAYING("Now Playing"),
    LYRICS("Lyrics"),
    UP_NEXT("Up Next"),
}

private val BodyGradient = Brush.verticalGradient(
    colors = listOf(Color(0xFFF7F7F5), Color(0xFFE6E6E2)),
)
private val BezelColor = Color(0xFF1C1C1E)
private val LcdBgGradient = Brush.verticalGradient(
    colors = listOf(Color(0xFFDDE7EE), Color(0xFFC4D2DC)),
)
private val LcdInk = Color(0xFF15202B)
private val ProgressFillGradient = Brush.verticalGradient(
    colors = listOf(Color(0xFF6FA8DC), Color(0xFF2F6EA8)),
)
private val WordmarkGrey = Color(0xFFB9B9B6)
private val WheelGlyphGrey = Color(0xFFA9A9A6)
private val BezelShape = RoundedCornerShape(14.dp)
private val LcdInnerShape = RoundedCornerShape(8.dp)

@Composable
fun PodPlayer(
    title: String,
    artist: String,
    imageUrl: String?,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    upNext: List<Song>,
    lyricsState: LoadState<Lyrics>?,
    lyricsOffset: Double,
    deviceLabel: String,
    liked: Boolean?,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onPlay: (Song) -> Unit,
    onDismiss: () -> Unit,
    onMore: () -> Unit,
    onDevices: () -> Unit,
    onToggleLike: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var page by rememberSaveable { mutableStateOf(PodPage.NOW_PLAYING) }
    var selectedIndex by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(upNext.size) {
        selectedIndex = selectedIndex.coerceIn(0, upNext.lastIndex.coerceAtLeast(0))
    }

    val reduceEffects = LocalReduceEffects.current

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(BodyGradient)
            .drawBehind {
                // Glossy diagonal highlight across top-left of polycarbonate body
                drawRect(
                    brush = Brush.linearGradient(
                        colorStops = arrayOf(
                            0.0f to Color.White.copy(alpha = 0.35f),
                            0.42f to Color.Transparent,
                            1.0f to Color.Transparent,
                        ),
                        start = Offset.Zero,
                        end = Offset(size.width * 0.85f, size.height * 0.65f),
                    ),
                )
                // Subtle 1px inner edge at screen boundary
                drawRect(
                    color = Color.White.copy(alpha = 0.55f),
                    style = Stroke(width = 1f),
                )
            },
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding(),
        ) {
            val landscape = maxWidth > maxHeight
            if (landscape) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PodLcdScreen(
                        page = page,
                        title = title,
                        artist = artist,
                        imageUrl = imageUrl,
                        isPlaying = isPlaying,
                        positionMs = positionMs,
                        durationMs = durationMs,
                        upNext = upNext,
                        selectedIndex = selectedIndex,
                        lyricsState = lyricsState,
                        lyricsOffset = lyricsOffset,
                        deviceLabel = deviceLabel,
                        liked = liked,
                        reduceEffects = reduceEffects,
                        onDevices = onDevices,
                        onToggleLike = onToggleLike,
                        onSelectUpNext = { idx ->
                            selectedIndex = idx
                            upNext.getOrNull(idx)?.let {
                                onPlay(it)
                                page = PodPage.NOW_PLAYING
                            }
                        },
                        modifier = Modifier
                            .weight(1.2f)
                            .fillMaxHeight()
                            .padding(end = 16.dp),
                    )
                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.Center,
                    ) {
                        val wheelDiameter = min(maxWidth - 24.dp, maxHeight - 40.dp).coerceAtLeast(120.dp)
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                        ) {
                            PodWordmark()
                            ClickWheel(
                                diameter = wheelDiameter,
                                page = page,
                                positionMs = positionMs,
                                durationMs = durationMs,
                                upNext = upNext,
                                selectedIndex = selectedIndex,
                                onPageChange = { page = it },
                                onSelectedIndexChange = { selectedIndex = it },
                                onTogglePlay = onTogglePlay,
                                onPrevious = onPrevious,
                                onNext = onNext,
                                onSeek = onSeek,
                                onPlay = onPlay,
                                onDismiss = onDismiss,
                                onMore = onMore,
                            )
                        }
                    }
                }
            } else {
                val lcdHeight = (maxHeight * 0.46f).coerceAtLeast(180.dp)
                val wordmarkSpace = 28.dp
                val topMargin = 12.dp
                val bottomMargin = 12.dp
                val remainingHeight = (maxHeight - lcdHeight - topMargin - bottomMargin - wordmarkSpace).coerceAtLeast(120.dp)
                val wheelDiameter = min(maxWidth - 64.dp, remainingHeight - 24.dp).coerceAtLeast(120.dp)

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = topMargin, bottom = bottomMargin),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PodLcdScreen(
                        page = page,
                        title = title,
                        artist = artist,
                        imageUrl = imageUrl,
                        isPlaying = isPlaying,
                        positionMs = positionMs,
                        durationMs = durationMs,
                        upNext = upNext,
                        selectedIndex = selectedIndex,
                        lyricsState = lyricsState,
                        lyricsOffset = lyricsOffset,
                        deviceLabel = deviceLabel,
                        liked = liked,
                        reduceEffects = reduceEffects,
                        onDevices = onDevices,
                        onToggleLike = onToggleLike,
                        onSelectUpNext = { idx ->
                            selectedIndex = idx
                            upNext.getOrNull(idx)?.let {
                                onPlay(it)
                                page = PodPage.NOW_PLAYING
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .height(lcdHeight),
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                        ) {
                            PodWordmark()
                            ClickWheel(
                                diameter = wheelDiameter,
                                page = page,
                                positionMs = positionMs,
                                durationMs = durationMs,
                                upNext = upNext,
                                selectedIndex = selectedIndex,
                                onPageChange = { page = it },
                                onSelectedIndexChange = { selectedIndex = it },
                                onTogglePlay = onTogglePlay,
                                onPrevious = onPrevious,
                                onNext = onNext,
                                onSeek = onSeek,
                                onPlay = onPlay,
                                onDismiss = onDismiss,
                                onMore = onMore,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PodWordmark() {
    Text(
        text = "dot(.)",
        fontFamily = SpaceGrotesk,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        color = WordmarkGrey,
    )
}

@Composable
private fun PodLcdScreen(
    page: PodPage,
    title: String,
    artist: String,
    imageUrl: String?,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    upNext: List<Song>,
    selectedIndex: Int,
    lyricsState: LoadState<Lyrics>?,
    lyricsOffset: Double,
    deviceLabel: String,
    liked: Boolean?,
    reduceEffects: Boolean,
    onDevices: () -> Unit,
    onToggleLike: () -> Unit,
    onSelectUpNext: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(BezelShape)
            .background(BezelColor)
            .padding(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(LcdInnerShape)
                .background(LcdBgGradient),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                PodStatusBar(
                    isPlaying = isPlaying,
                    title = page.title,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(LcdInk.copy(alpha = 0.22f)),
                )
                AnimatedContent(
                    targetState = page,
                    transitionSpec = {
                        if (reduceEffects) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            (slideInHorizontally(tween(220)) { it } + fadeIn(tween(220))) togetherWith
                                (slideOutHorizontally(tween(220)) { -it } + fadeOut(tween(180)))
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    label = "podLcdPage",
                ) { activePage ->
                    when (activePage) {
                        PodPage.NOW_PLAYING -> PodNowPlayingPage(
                            title = title,
                            artist = artist,
                            imageUrl = imageUrl,
                            positionMs = positionMs,
                            durationMs = durationMs,
                            deviceLabel = deviceLabel,
                            liked = liked,
                            reduceEffects = reduceEffects,
                            onDevices = onDevices,
                            onToggleLike = onToggleLike,
                            modifier = Modifier.fillMaxSize(),
                        )
                        PodPage.LYRICS -> PodLyricsPage(
                            lyricsState = lyricsState,
                            positionMs = positionMs,
                            lyricsOffset = lyricsOffset,
                            reduceEffects = reduceEffects,
                            modifier = Modifier.fillMaxSize(),
                        )
                        PodPage.UP_NEXT -> PodUpNextPage(
                            upNext = upNext,
                            selectedIndex = selectedIndex,
                            onSelect = onSelectUpNext,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            // Pixel grid + glass glare overlay
            Canvas(modifier = Modifier.matchParentSize()) {
                val step = 2.dp.toPx()
                val gridColor = Color.Black.copy(alpha = 0.04f)
                var x = step
                while (x < size.width) {
                    drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    x += step
                }
                var y = step
                while (y < size.height) {
                    drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    y += step
                }
                drawRect(
                    brush = Brush.linearGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Transparent,
                            0.10f to Color.White.copy(alpha = 0.18f),
                            0.32f to Color.Transparent,
                            1.0f to Color.Transparent,
                        ),
                        start = Offset.Zero,
                        end = Offset(size.width * 0.7f, size.height * 0.7f),
                    ),
                )
            }
        }
    }
}

@Composable
private fun PodStatusBar(
    isPlaying: Boolean,
    title: String,
) {
    val playPath = remember { Path() }
    val batteryOutlinePath = remember { Path() }
    val batteryFillPath = remember { Path() }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(modifier = Modifier.size(11.dp)) {
            if (isPlaying) {
                playPath.reset()
                playPath.moveTo(1f, 0f)
                playPath.lineTo(size.width - 1f, size.height / 2f)
                playPath.lineTo(1f, size.height)
                playPath.close()
                drawPath(playPath, LcdInk)
            } else {
                val barW = size.width * 0.28f
                drawRect(LcdInk, topLeft = Offset(size.width * 0.15f, 1f), size = Size(barW, size.height - 2f))
                drawRect(LcdInk, topLeft = Offset(size.width * 0.57f, 1f), size = Size(barW, size.height - 2f))
            }
        }

        Text(
            text = title,
            fontFamily = Geist,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            color = LcdInk,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        Canvas(modifier = Modifier.size(width = 20.dp, height = 10.dp)) {
            val bodyW = size.width - 3.dp.toPx()
            val strokePx = 1.dp.toPx()
            batteryOutlinePath.reset()
            batteryOutlinePath.addRect(
                androidx.compose.ui.geometry.Rect(0f, 0f, bodyW, size.height),
            )
            drawPath(batteryOutlinePath, LcdInk, style = Stroke(width = strokePx))
            val innerPad = strokePx * 1.5f
            val fillW = ((bodyW - innerPad * 2f) * 0.80f).coerceAtLeast(0f)
            batteryFillPath.reset()
            batteryFillPath.addRect(
                androidx.compose.ui.geometry.Rect(
                    innerPad,
                    innerPad,
                    innerPad + fillW,
                    size.height - innerPad,
                ),
            )
            drawPath(batteryFillPath, LcdInk)
            drawRect(
                color = LcdInk,
                topLeft = Offset(bodyW + 1f, size.height * 0.25f),
                size = Size(2.dp.toPx(), size.height * 0.5f),
            )
        }
    }
}

@Composable
private fun PodNowPlayingPage(
    title: String,
    artist: String,
    imageUrl: String?,
    positionMs: Long,
    durationMs: Long,
    deviceLabel: String,
    liked: Boolean?,
    reduceEffects: Boolean,
    onDevices: () -> Unit,
    onToggleLike: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val artSize = (maxWidth * 0.38f).coerceAtMost(maxHeight * 0.78f)
            val reflectionHeight = (artSize * 0.26f).coerceAtMost((maxHeight - artSize).coerceAtLeast(0.dp))

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.width(artSize),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AsyncImage(
                        model = imageUrl,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(artSize)
                            .border(1.dp, LcdInk.copy(alpha = 0.35f)),
                    )
                    if (!reduceEffects && reflectionHeight > 4.dp) {
                        Box(
                            modifier = Modifier
                                .width(artSize)
                                .height(reflectionHeight)
                                .clipToBounds()
                                .graphicsLayer {
                                    compositingStrategy = CompositingStrategy.Offscreen
                                }
                                .drawWithContent {
                                    drawContent()
                                    drawRect(
                                        brush = Brush.verticalGradient(
                                            colors = listOf(
                                                Color.Black.copy(alpha = 0.25f),
                                                Color.Transparent,
                                            ),
                                        ),
                                        blendMode = BlendMode.DstIn,
                                    )
                                },
                        ) {
                            AsyncImage(
                                model = imageUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(artSize)
                                    .graphicsLayer { scaleY = -1f },
                            )
                        }
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = title,
                        fontFamily = Geist,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 17.sp,
                        lineHeight = 20.sp,
                        color = LcdInk,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = artist,
                        fontFamily = Geist,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                        color = LcdInk.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "♪ $deviceLabel",
                            fontFamily = Geist,
                            fontWeight = FontWeight.Medium,
                            fontSize = 12.sp,
                            color = LcdInk.copy(alpha = 0.74f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = onDevices,
                                ),
                        )
                        Icon(
                            imageVector = if (liked == true) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = if (liked == true) "Unlike" else "Like",
                            tint = LcdInk,
                            modifier = Modifier
                                .size(16.dp)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = onToggleLike,
                                ),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        PodProgressBar(
            positionMs = positionMs,
            durationMs = durationMs,
        )
    }
}

@Composable
private fun PodProgressBar(
    positionMs: Long,
    durationMs: Long,
) {
    val safeDuration = durationMs.coerceAtLeast(0L)
    val safePosition = positionMs.coerceIn(0L, safeDuration.coerceAtLeast(1L))
    val fraction = if (safeDuration > 0L) (safePosition.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f) else 0f
    val diamondPath = remember { Path() }

    Column(modifier = Modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(12.dp),
        ) {
            val trackH = 5.dp.toPx()
            val trackY = (size.height - trackH) / 2f
            val radius = CornerRadius(trackH / 2f, trackH / 2f)
            drawRoundRect(
                color = LcdInk.copy(alpha = 0.20f),
                topLeft = Offset(0f, trackY),
                size = Size(size.width, trackH),
                cornerRadius = radius,
            )
            val fillW = (size.width * fraction).coerceIn(0f, size.width)
            if (fillW > 0f) {
                drawRoundRect(
                    brush = ProgressFillGradient,
                    topLeft = Offset(0f, trackY),
                    size = Size(fillW, trackH),
                    cornerRadius = radius,
                )
            }
            val cx = fillW.coerceIn(4.dp.toPx(), (size.width - 4.dp.toPx()).coerceAtLeast(4.dp.toPx()))
            val cy = size.height / 2f
            val d = 4.5.dp.toPx()
            diamondPath.reset()
            diamondPath.moveTo(cx, cy - d)
            diamondPath.lineTo(cx + d, cy)
            diamondPath.lineTo(cx, cy + d)
            diamondPath.lineTo(cx - d, cy)
            diamondPath.close()
            drawPath(diamondPath, LcdInk)
        }

        Spacer(Modifier.height(2.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatPodTime(safePosition),
                fontFamily = Geist,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                color = LcdInk,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
            Text(
                text = "-${formatPodTime((safeDuration - safePosition).coerceAtLeast(0L))}",
                fontFamily = Geist,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                color = LcdInk,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }
    }
}

@Composable
private fun PodLyricsPage(
    lyricsState: LoadState<Lyrics>?,
    positionMs: Long,
    lyricsOffset: Double,
    reduceEffects: Boolean,
    modifier: Modifier = Modifier,
) {
    val lyrics = (lyricsState as? LoadState.Ready<Lyrics>)?.value
    when {
        lyricsState == null || lyricsState is LoadState.Loading -> {
            Box(modifier = modifier, contentAlignment = Alignment.Center) {
                Text(
                    text = "Loading lyrics…",
                    fontFamily = Geist,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    color = LcdInk.copy(alpha = 0.7f),
                )
            }
        }
        lyricsState is LoadState.Failed || lyrics == null || lyrics.lines.isEmpty() -> {
            Box(modifier = modifier, contentAlignment = Alignment.Center) {
                Text(
                    text = "No lyrics",
                    fontFamily = Geist,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    color = LcdInk.copy(alpha = 0.7f),
                )
            }
        }
        lyrics.syncType == SyncType.NONE -> {
            val plainText = remember(lyrics) {
                lyrics.lines.joinToString("\n") { it.text }
            }
            Box(
                modifier = modifier
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .clipToBounds()
                    .verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.TopStart,
            ) {
                Text(
                    text = plainText,
                    fontFamily = podLyricFont(plainText),
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    lineHeight = 1.45.em,
                    color = LcdInk,
                )
            }
        }
        else -> {
            val rows = remember(lyrics) { LyricsParse.buildRows(lyrics) }
            if (rows.isEmpty()) {
                Box(modifier = modifier, contentAlignment = Alignment.Center) {
                    Text(
                        text = "No lyrics",
                        fontFamily = Geist,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp,
                        color = LcdInk.copy(alpha = 0.7f),
                    )
                }
            } else {
                val active = LyricsParse.activeRowIndex(rows, positionMs / 1000.0 + lyricsOffset)
                Box(
                    modifier = modifier
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .clipToBounds(),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    AnimatedContent(
                        targetState = active,
                        transitionSpec = {
                            if (reduceEffects) {
                                EnterTransition.None togetherWith ExitTransition.None
                            } else {
                                (slideInVertically { it / 3 } + fadeIn(tween(200))) togetherWith
                                    (slideOutVertically { -it / 3 } + fadeOut(tween(160)))
                            }
                        },
                        label = "podLyricsActive",
                    ) { idx ->
                        val prevText = rows.getOrNull(idx - 1)?.line?.text.orEmpty()
                        val curRow = rows.getOrNull(idx)
                        val nextText = rows.getOrNull(idx + 1)?.line?.text.orEmpty()

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                        ) {
                            if (prevText.isNotEmpty()) {
                                Text(
                                    text = prevText,
                                    fontFamily = podLyricFont(prevText),
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 13.sp,
                                    color = LcdInk.copy(alpha = 0.40f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (curRow?.kind == RowKind.INTERLUDE || curRow?.line == null) {
                                Text(
                                    text = "♪ ♪ ♪",
                                    fontFamily = Geist,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 18.sp,
                                    color = LcdInk,
                                    maxLines = 1,
                                )
                            } else {
                                val curText = curRow.line.text
                                Text(
                                    text = curText,
                                    fontFamily = podLyricFont(curText),
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 18.sp,
                                    color = LcdInk,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (nextText.isNotEmpty()) {
                                Text(
                                    text = nextText,
                                    fontFamily = podLyricFont(nextText),
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 13.sp,
                                    color = LcdInk.copy(alpha = 0.40f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun podLyricFont(text: String): FontFamily {
    val script = LyricScript.detect(text)
    return if (script != Script.LATIN) lyricFont(script) else Geist
}

@Composable
private fun PodUpNextPage(
    upNext: List<Song>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (upNext.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                text = "Nothing queued",
                fontFamily = Geist,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                color = LcdInk.copy(alpha = 0.7f),
            )
        }
        return
    }

    val listState = rememberLazyListState()
    LaunchedEffect(selectedIndex, upNext.size) {
        if (upNext.isNotEmpty()) {
            listState.animateScrollToItem(selectedIndex.coerceIn(0, upNext.lastIndex))
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.padding(vertical = 4.dp),
    ) {
        itemsIndexed(upNext) { index, song ->
            val selected = index == selectedIndex
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (selected) {
                            Modifier.background(ProgressFillGradient)
                        } else {
                            Modifier
                        },
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { onSelect(index) }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text(
                    text = song.title,
                    fontFamily = Geist,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = if (selected) Color.White else LcdInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = song.artist,
                    fontFamily = Geist,
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.sp,
                    color = if (selected) Color.White.copy(alpha = 0.85f) else LcdInk.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ClickWheel(
    diameter: Dp,
    page: PodPage,
    positionMs: Long,
    durationMs: Long,
    upNext: List<Song>,
    selectedIndex: Int,
    onPageChange: (PodPage) -> Unit,
    onSelectedIndexChange: (Int) -> Unit,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onPlay: (Song) -> Unit,
    onDismiss: () -> Unit,
    onMore: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scrollThresholdPx = with(density) { 10.dp.toPx() }
    val coroutineScope = rememberCoroutineScope()

    var pressedZone by remember { mutableStateOf<WheelZone?>(null) }

    val currentPage by rememberUpdatedState(page)
    val currentPos by rememberUpdatedState(positionMs)
    val currentDur by rememberUpdatedState(durationMs)
    val currentUpNext by rememberUpdatedState(upNext)
    val currentSelected by rememberUpdatedState(selectedIndex)
    val currentOnPageChange by rememberUpdatedState(onPageChange)
    val currentOnSelectedChange by rememberUpdatedState(onSelectedIndexChange)
    val currentOnTogglePlay by rememberUpdatedState(onTogglePlay)
    val currentOnPrevious by rememberUpdatedState(onPrevious)
    val currentOnNext by rememberUpdatedState(onNext)
    val currentOnSeek by rememberUpdatedState(onSeek)
    val currentOnPlay by rememberUpdatedState(onPlay)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val currentOnMore by rememberUpdatedState(onMore)

    val prevPath = remember { Path() }
    val nextPath = remember { Path() }
    val playPausePath = remember { Path() }

    Box(
        modifier = Modifier
            .size(diameter)
            .clip(CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val radius = minOf(cx, cy)
                    val startDx = down.position.x - cx
                    val startDy = down.position.y - cy
                    val startZone = WheelMath.zone(startDx, startDy, radius)
                    if (startZone == WheelZone.OUTSIDE) return@awaitEachGesture

                    pressedZone = startZone
                    var lastAngle = WheelMath.angle(startDx, startDy)
                    var acc = 0f
                    var isScroll = false
                    var longPressFired = false
                    var trackedSeekMs = currentPos

                    val longPressJob: Job? = if (startZone == WheelZone.TOP) {
                        coroutineScope.launch {
                            delay(500L)
                            if (!isScroll) {
                                longPressFired = true
                                pressedZone = null
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                currentOnMore()
                            }
                        }
                    } else {
                        null
                    }

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                longPressJob?.cancel()
                                pressedZone = null
                                if (!isScroll && !longPressFired) {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    when (startZone) {
                                        WheelZone.TOP -> {
                                            if (currentPage != PodPage.NOW_PLAYING) {
                                                currentOnPageChange(PodPage.NOW_PLAYING)
                                            } else {
                                                currentOnDismiss()
                                            }
                                        }
                                        WheelZone.LEFT -> currentOnPrevious()
                                        WheelZone.RIGHT -> currentOnNext()
                                        WheelZone.BOTTOM -> currentOnTogglePlay()
                                        WheelZone.CENTER -> {
                                            if (currentPage == PodPage.UP_NEXT && currentUpNext.isNotEmpty()) {
                                                val song = currentUpNext[currentSelected.coerceIn(0, currentUpNext.lastIndex)]
                                                currentOnPlay(song)
                                                currentOnPageChange(PodPage.NOW_PLAYING)
                                            } else {
                                                val nextPage = when (currentPage) {
                                                    PodPage.NOW_PLAYING -> PodPage.LYRICS
                                                    PodPage.LYRICS -> PodPage.UP_NEXT
                                                    PodPage.UP_NEXT -> PodPage.NOW_PLAYING
                                                }
                                                currentOnPageChange(nextPage)
                                            }
                                        }
                                        WheelZone.OUTSIDE -> Unit
                                    }
                                }
                                break
                            }

                            val curDx = change.position.x - cx
                            val curDy = change.position.y - cy

                            if (!isScroll && startZone != WheelZone.CENTER) {
                                val dist = hypot(change.position.x - down.position.x, change.position.y - down.position.y)
                                if (dist > scrollThresholdPx) {
                                    isScroll = true
                                    longPressJob?.cancel()
                                    pressedZone = null
                                    lastAngle = WheelMath.angle(curDx, curDy)
                                    trackedSeekMs = currentPos
                                }
                            }

                            if (isScroll) {
                                change.consume()
                                val curAngle = WheelMath.angle(curDx, curDy)
                                val delta = WheelMath.delta(lastAngle, curAngle)
                                lastAngle = curAngle
                                val (clicks, rem) = WheelMath.detents(acc, delta, 15f)
                                acc = rem
                                if (clicks != 0) {
                                    val dir = clicks.sign
                                    repeat(abs(clicks)) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        when (currentPage) {
                                            PodPage.NOW_PLAYING -> {
                                                val maxDur = currentDur.coerceAtLeast(0L)
                                                trackedSeekMs = (trackedSeekMs + dir * 5_000L).coerceIn(0L, maxDur)
                                                currentOnSeek(trackedSeekMs)
                                            }
                                            PodPage.UP_NEXT -> {
                                                if (currentUpNext.isNotEmpty()) {
                                                    val nextIdx = (currentSelected + dir).coerceIn(0, currentUpNext.lastIndex)
                                                    currentOnSelectedChange(nextIdx)
                                                }
                                            }
                                            PodPage.LYRICS -> Unit
                                        }
                                    }
                                }
                            }
                        }
                    } finally {
                        longPressJob?.cancel()
                        pressedZone = null
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            val innerR = r * 0.40f

            // Soft outer shadow
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.85f to Color.Black.copy(alpha = 0.08f),
                        1.0f to Color.Transparent,
                    ),
                    center = center,
                    radius = r,
                ),
                radius = r,
                center = center,
            )

            // Outer ring radial gradient
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.38f to Color(0xFFF2F2F0),
                        1.0f to Color(0xFFD9D9D6),
                    ),
                    center = center,
                    radius = r,
                ),
                radius = r,
                center = center,
            )

            // Subtle outer rim
            drawCircle(
                color = Color.Black.copy(alpha = 0.10f),
                radius = r - 0.5f,
                center = center,
                style = Stroke(width = 1f),
            )

            // Pressed ring sector overlay (6% darker)
            val ringMidR = (r + innerR) / 2f
            val ringStroke = r - innerR
            val arcTopLeft = Offset(center.x - ringMidR, center.y - ringMidR)
            val arcSize = Size(ringMidR * 2f, ringMidR * 2f)
            when (pressedZone) {
                WheelZone.TOP -> drawArc(
                    color = Color.Black.copy(alpha = 0.06f),
                    startAngle = 225f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = ringStroke),
                )
                WheelZone.RIGHT -> drawArc(
                    color = Color.Black.copy(alpha = 0.06f),
                    startAngle = 315f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = ringStroke),
                )
                WheelZone.BOTTOM -> drawArc(
                    color = Color.Black.copy(alpha = 0.06f),
                    startAngle = 45f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = ringStroke),
                )
                WheelZone.LEFT -> drawArc(
                    color = Color.Black.copy(alpha = 0.06f),
                    startAngle = 135f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = ringStroke),
                )
                else -> Unit
            }

            // Subtle inner shadow at the top inner edge
            drawArc(
                color = Color.Black.copy(alpha = 0.12f),
                startAngle = 200f,
                sweepAngle = 140f,
                useCenter = false,
                topLeft = Offset(center.x - innerR - 1.5.dp.toPx(), center.y - innerR - 1.5.dp.toPx()),
                size = Size((innerR + 1.5.dp.toPx()) * 2f, (innerR + 1.5.dp.toPx()) * 2f),
                style = Stroke(width = 3.dp.toPx()),
            )

            // Centre button
            drawCircle(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFFEDEDEA), Color(0xFFDCDCD8)),
                    startY = center.y - innerR,
                    endY = center.y + innerR,
                ),
                radius = innerR,
                center = center,
            )
            if (pressedZone == WheelZone.CENTER) {
                drawCircle(
                    color = Color.Black.copy(alpha = 0.06f),
                    radius = innerR,
                    center = center,
                )
            }
            drawCircle(
                color = Color.Black.copy(alpha = 0.12f),
                radius = innerR,
                center = center,
                style = Stroke(width = 1f),
            )

            // Glyphs on ring
            val glyphMid = (r + innerR) / 2f
            val glyphHalf = (r * 0.065f).coerceIn(5.dp.toPx(), 10.dp.toPx())

            // Left: Previous (|<|<)
            val lx = center.x - glyphMid
            val ly = center.y
            prevPath.reset()
            val barW = glyphHalf * 0.28f
            prevPath.addRect(androidx.compose.ui.geometry.Rect(lx - glyphHalf, ly - glyphHalf * 0.7f, lx - glyphHalf + barW, ly + glyphHalf * 0.7f))
            val tri1Start = lx - glyphHalf + barW
            val triW = (glyphHalf * 2f - barW) / 2f
            prevPath.moveTo(tri1Start, ly)
            prevPath.lineTo(tri1Start + triW, ly - glyphHalf * 0.7f)
            prevPath.lineTo(tri1Start + triW, ly + glyphHalf * 0.7f)
            prevPath.close()
            prevPath.moveTo(tri1Start + triW, ly)
            prevPath.lineTo(tri1Start + triW * 2f, ly - glyphHalf * 0.7f)
            prevPath.lineTo(tri1Start + triW * 2f, ly + glyphHalf * 0.7f)
            prevPath.close()
            drawPath(prevPath, WheelGlyphGrey)

            // Right: Next (>|>|)
            val rx = center.x + glyphMid
            val ry = center.y
            nextPath.reset()
            val rLeft = rx - glyphHalf
            nextPath.moveTo(rLeft, ry - glyphHalf * 0.7f)
            nextPath.lineTo(rLeft + triW, ry)
            nextPath.lineTo(rLeft, ry + glyphHalf * 0.7f)
            nextPath.close()
            nextPath.moveTo(rLeft + triW, ry - glyphHalf * 0.7f)
            nextPath.lineTo(rLeft + triW * 2f, ry)
            nextPath.lineTo(rLeft + triW, ry + glyphHalf * 0.7f)
            nextPath.close()
            nextPath.addRect(androidx.compose.ui.geometry.Rect(rx + glyphHalf - barW, ry - glyphHalf * 0.7f, rx + glyphHalf, ry + glyphHalf * 0.7f))
            drawPath(nextPath, WheelGlyphGrey)

            // Bottom: Play/Pause (> ||)
            val bx = center.x
            val by = center.y + glyphMid
            playPausePath.reset()
            val pLeft = bx - glyphHalf
            val pTriW = glyphHalf * 0.85f
            playPausePath.moveTo(pLeft, by - glyphHalf * 0.65f)
            playPausePath.lineTo(pLeft + pTriW, by)
            playPausePath.lineTo(pLeft, by + glyphHalf * 0.65f)
            playPausePath.close()
            val barStart = pLeft + pTriW + glyphHalf * 0.25f
            val pBarW = glyphHalf * 0.26f
            playPausePath.addRect(androidx.compose.ui.geometry.Rect(barStart, by - glyphHalf * 0.62f, barStart + pBarW, by + glyphHalf * 0.62f))
            val bar2Start = barStart + pBarW + glyphHalf * 0.22f
            playPausePath.addRect(androidx.compose.ui.geometry.Rect(bar2Start, by - glyphHalf * 0.62f, bar2Start + pBarW, by + glyphHalf * 0.62f))
            drawPath(playPausePath, WheelGlyphGrey)
        }

        // Top: "MENU" label
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = diameter * 0.11f),
            contentAlignment = Alignment.TopCenter,
        ) {
            Text(
                text = "MENU",
                fontFamily = BarlowCondensed,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                letterSpacing = 1.4.sp,
                color = WheelGlyphGrey,
            )
        }
    }
}

private fun formatPodTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "$mins:${secs.toString().padStart(2, '0')}"
}
