package com.anshbhatt.dotmusic.android.ui.pod

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import com.anshbhatt.dotmusic.android.ui.LoadState
import com.anshbhatt.dotmusic.android.ui.kinetic.LyricScript
import com.anshbhatt.dotmusic.android.ui.kinetic.Script
import com.anshbhatt.dotmusic.android.ui.kinetic.lyricFont

@Composable
fun PodNowPlaying(
    theme: PodLcdTheme,
    mode: NowPlayingMode,
    song: Song?,
    indexText: String,              // e.g. "2 of 24" ("" to hide)
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    scrubMs: Long?,                 // non-null while scrubbing: show this position instead
    volume: Float?,                 // 0..1 when the volume bar should show (NORMAL mode wheel), else null
    lyricsState: LoadState<Lyrics>?,
    lyricsOffset: Double,
    upNext: List<Song>,
    upNextFrame: PodFrame,
    onUpNextVisibleRows: (Int) -> Unit,
    onTapUpNext: (Int) -> Unit,
    onScrollUpNext: (Int) -> Unit,
    onTapScreen: () -> Unit = {},
) {
    val effectivePosMs = scrubMs ?: positionMs
    val currentOnTapScreen by rememberUpdatedState(onTapScreen)
    val activeDotIndex = when (mode) {
        NowPlayingMode.NORMAL -> 0
        NowPlayingMode.SCRUB -> 1
        NowPlayingMode.LYRICS -> 2
        NowPlayingMode.UP_NEXT -> 3
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (mode != NowPlayingMode.UP_NEXT) {
                    Modifier.pointerInput(Unit) {
                        detectTapGestures { currentOnTapScreen() }
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        when (mode) {
            NowPlayingMode.UP_NEXT -> {
                val rows = remember(upNext) {
                    upNext.map { PodRow(title = it.title, subtitle = it.artist, thumbnail = it.thumbnail) }
                }
                PodList(
                    theme = theme,
                    rows = rows,
                    frame = upNextFrame,
                    loading = false,
                    emptyText = "Nothing up next",
                    letter = null,
                    onVisibleRows = onUpNextVisibleRows,
                    onTap = onTapUpNext,
                    onLongPress = {},
                    onScrollRows = onScrollUpNext,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = 14.dp),
                )
            }

            NowPlayingMode.LYRICS -> {
                PodLyricsView(
                    theme = theme,
                    lyricsState = lyricsState,
                    positionMs = effectivePosMs,
                    durationMs = durationMs,
                    lyricsOffset = lyricsOffset,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = 14.dp),
                )
            }

            NowPlayingMode.NORMAL, NowPlayingMode.SCRUB -> {
                if (song == null) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "Nothing playing",
                            fontFamily = theme.font,
                            fontSize = theme.subSize,
                            color = theme.subText,
                        )
                    }
                } else if (theme.mono) {
                    MonoNowPlaying(
                        theme = theme,
                        song = song,
                        indexText = indexText,
                        positionMs = effectivePosMs,
                        durationMs = durationMs,
                        scrub = mode == NowPlayingMode.SCRUB,
                        volume = if (mode == NowPlayingMode.NORMAL) volume else null,
                    )
                } else {
                    ColourNowPlaying(
                        theme = theme,
                        song = song,
                        indexText = indexText,
                        positionMs = effectivePosMs,
                        durationMs = durationMs,
                        scrub = mode == NowPlayingMode.SCRUB,
                        volume = if (mode == NowPlayingMode.NORMAL) volume else null,
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (i in 0 until 4) {
                val active = i == activeDotIndex
                Canvas(modifier = Modifier.size(6.dp)) {
                    val strokePx = 1.dp.toPx()
                    if (theme.mono) {
                        if (active) {
                            drawRect(color = theme.text)
                        } else {
                            drawRect(
                                color = theme.subText,
                                topLeft = Offset(strokePx / 2f, strokePx / 2f),
                                size = Size(size.width - strokePx, size.height - strokePx),
                                style = Stroke(width = strokePx),
                            )
                        }
                    } else {
                        if (active) {
                            drawCircle(color = theme.text)
                        } else {
                            drawCircle(
                                color = theme.subText,
                                radius = (size.minDimension - strokePx) / 2f,
                                style = Stroke(width = strokePx),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColourNowPlaying(
    theme: PodLcdTheme,
    song: Song,
    indexText: String,
    positionMs: Long,
    durationMs: Long,
    scrub: Boolean,
    volume: Float?,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 6.dp, bottom = 16.dp),
    ) {
        if (indexText.isNotEmpty()) {
            Text(
                text = indexText,
                fontFamily = theme.font,
                fontSize = 10.sp,
                color = theme.subText,
                maxLines = 1,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            val coverSize = min(maxWidth * 0.40f, maxHeight * 0.72f).coerceAtLeast(36.dp)
            val reflectionH = (coverSize * 0.30f).coerceAtMost((maxHeight - coverSize).coerceAtLeast(0.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.width(coverSize),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(coverSize)
                            .drawBehind {
                                val r = 3.dp.toPx()
                                val offsetY = 3.dp.toPx()
                                for (i in 1..3) {
                                    val expand = i.dp.toPx()
                                    drawRoundRect(
                                        color = Color.Black.copy(alpha = 0.14f / i),
                                        topLeft = Offset(-expand, offsetY - expand * 0.5f),
                                        size = Size(size.width + expand * 2f, size.height + expand * 2f),
                                        cornerRadius = CornerRadius(r + expand, r + expand),
                                    )
                                }
                            }
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color(0xFFD8DCE2)),
                    ) {
                        AsyncImage(
                            model = song.thumbnail,
                            contentDescription = song.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    if (reflectionH > 2.dp) {
                        Box(
                            modifier = Modifier
                                .width(coverSize)
                                .height(reflectionH)
                                .clipToBounds()
                                .graphicsLayer {
                                    compositingStrategy = CompositingStrategy.Offscreen
                                }
                                .drawWithContent {
                                    drawContent()
                                    drawRect(
                                        brush = Brush.verticalGradient(
                                            colors = listOf(
                                                Color.Black.copy(alpha = 0.35f),
                                                Color.Transparent,
                                            ),
                                        ),
                                        blendMode = BlendMode.DstIn,
                                    )
                                },
                        ) {
                            AsyncImage(
                                model = song.thumbnail,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(coverSize)
                                    .graphicsLayer { scaleY = -1f },
                            )
                        }
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = song.title,
                        fontFamily = theme.font,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        lineHeight = 18.sp,
                        color = theme.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = song.artist,
                        fontFamily = theme.font,
                        fontSize = 12.sp,
                        color = theme.subText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (volume != null) {
            ColourVolumeBar(
                volume = volume,
                iconColor = theme.subText,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
            )
        } else {
            ColourProgressBar(
                theme = theme,
                positionMs = positionMs,
                durationMs = durationMs,
                scrub = scrub,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
            )
        }
    }
}

@Composable
private fun MonoNowPlaying(
    theme: PodLcdTheme,
    song: Song,
    indexText: String,
    positionMs: Long,
    durationMs: Long,
    scrub: Boolean,
    volume: Float?,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 6.dp, bottom = 16.dp),
    ) {
        if (indexText.isNotEmpty()) {
            Text(
                text = indexText,
                fontFamily = theme.font,
                fontSize = 16.sp,
                color = theme.subText,
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.End)
                    .padding(horizontal = 12.dp),
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = song.title,
                fontFamily = theme.font,
                fontSize = 22.sp,
                lineHeight = 24.sp,
                color = theme.text,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = song.artist,
                fontFamily = theme.font,
                fontSize = 19.sp,
                color = theme.subText,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (volume != null) {
            MonoVolumeBar(
                theme = theme,
                volume = volume,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
            )
        } else {
            MonoProgressBar(
                theme = theme,
                positionMs = positionMs,
                durationMs = durationMs,
                scrub = scrub,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
            )
        }
    }
}

@Composable
private fun ColourProgressBar(
    theme: PodLcdTheme,
    positionMs: Long,
    durationMs: Long,
    scrub: Boolean,
    modifier: Modifier = Modifier,
) {
    val safeDur = durationMs.coerceAtLeast(0L)
    val safePos = positionMs.coerceIn(0L, safeDur.coerceAtLeast(1L))
    val fraction = if (safeDur > 0L) (safePos.toFloat() / safeDur.toFloat()).coerceIn(0f, 1f) else 0f
    val diamondPath = remember { Path() }

    Column(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp),
        ) {
            val trackH = 8.dp.toPx()
            val trackY = (size.height - trackH) / 2f
            val radius = CornerRadius(trackH / 2f, trackH / 2f)

            drawRoundRect(
                brush = Brush.verticalGradient(listOf(Color(0xFFE3E5E8), Color(0xFFC4C8CE))),
                topLeft = Offset(0f, trackY),
                size = Size(size.width, trackH),
                cornerRadius = radius,
            )
            drawRoundRect(
                color = Color.Black.copy(alpha = 0.14f),
                topLeft = Offset(0f, trackY),
                size = Size(size.width, trackH),
                cornerRadius = radius,
                style = Stroke(width = 1.dp.toPx()),
            )

            val fillW = (size.width * fraction).coerceIn(0f, size.width)
            if (fillW > 0f) {
                drawRoundRect(
                    brush = Brush.verticalGradient(listOf(Color(0xFF7FB6F6), Color(0xFF2B78D6))),
                    topLeft = Offset(0f, trackY),
                    size = Size(fillW, trackH),
                    cornerRadius = radius,
                )
            }

            if (scrub) {
                val half = 6.dp.toPx()
                val cx = fillW.coerceIn(half, (size.width - half).coerceAtLeast(half))
                val cy = size.height / 2f
                diamondPath.reset()
                diamondPath.moveTo(cx, cy - half)
                diamondPath.lineTo(cx + half, cy)
                diamondPath.lineTo(cx, cy + half)
                diamondPath.lineTo(cx - half, cy)
                diamondPath.close()
                drawPath(diamondPath, Color.White)
                drawPath(diamondPath, Color(0xFF1F6FD0), style = Stroke(width = 2.dp.toPx()))
            }
        }
        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatPodTime(safePos),
                fontFamily = theme.font,
                fontSize = 10.sp,
                color = theme.text,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
            Text(
                text = "-${formatPodTime((safeDur - safePos).coerceAtLeast(0L))}",
                fontFamily = theme.font,
                fontSize = 10.sp,
                color = theme.text,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }
    }
}

@Composable
private fun MonoProgressBar(
    theme: PodLcdTheme,
    positionMs: Long,
    durationMs: Long,
    scrub: Boolean,
    modifier: Modifier = Modifier,
) {
    val safeDur = durationMs.coerceAtLeast(0L)
    val safePos = positionMs.coerceIn(0L, safeDur.coerceAtLeast(1L))
    val fraction = if (safeDur > 0L) (safePos.toFloat() / safeDur.toFloat()).coerceIn(0f, 1f) else 0f
    val diamondPath = remember { Path() }

    Column(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp),
        ) {
            val trackH = 8.dp.toPx()
            val trackY = (size.height - trackH) / 2f
            val strokePx = 2.dp.toPx()

            drawRect(
                color = theme.text,
                topLeft = Offset(0f, trackY),
                size = Size(size.width, trackH),
                style = Stroke(width = strokePx),
            )
            val fillW = (size.width * fraction).coerceIn(0f, size.width)
            if (fillW > 0f) {
                drawRect(
                    color = theme.text,
                    topLeft = Offset(0f, trackY),
                    size = Size(fillW, trackH),
                )
            }

            if (scrub) {
                val half = 6.dp.toPx()
                val cx = fillW.coerceIn(half, (size.width - half).coerceAtLeast(half))
                val cy = size.height / 2f
                diamondPath.reset()
                diamondPath.moveTo(cx, cy - half)
                diamondPath.lineTo(cx + half, cy)
                diamondPath.lineTo(cx, cy + half)
                diamondPath.lineTo(cx - half, cy)
                diamondPath.close()
                drawPath(diamondPath, theme.background)
                drawPath(diamondPath, theme.text, style = Stroke(width = 2.dp.toPx()))
            }
        }
        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatPodTime(safePos),
                fontFamily = theme.font,
                fontSize = 16.sp,
                color = theme.text,
            )
            Text(
                text = "-${formatPodTime((safeDur - safePos).coerceAtLeast(0L))}",
                fontFamily = theme.font,
                fontSize = 16.sp,
                color = theme.text,
            )
        }
    }
}

@Composable
private fun ColourVolumeBar(
    volume: Float,
    iconColor: Color,
    modifier: Modifier = Modifier,
) {
    val fraction = volume.coerceIn(0f, 1f)
    Row(
        modifier = modifier.height(24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SpeakerGlyph(loud = false, color = iconColor, modifier = Modifier.size(14.dp))
        Canvas(
            modifier = Modifier
                .weight(1f)
                .height(8.dp),
        ) {
            val radius = CornerRadius(size.height / 2f, size.height / 2f)
            drawRoundRect(
                brush = Brush.verticalGradient(listOf(Color(0xFFE3E5E8), Color(0xFFC4C8CE))),
                cornerRadius = radius,
            )
            drawRoundRect(
                color = Color.Black.copy(alpha = 0.14f),
                cornerRadius = radius,
                style = Stroke(width = 1.dp.toPx()),
            )
            val fillW = (size.width * fraction).coerceIn(0f, size.width)
            if (fillW > 0f) {
                drawRoundRect(
                    brush = Brush.verticalGradient(listOf(Color(0xFF7FB6F6), Color(0xFF2B78D6))),
                    size = Size(fillW, size.height),
                    cornerRadius = radius,
                )
            }
        }
        SpeakerGlyph(loud = true, color = iconColor, modifier = Modifier.size(14.dp))
    }
}

@Composable
private fun MonoVolumeBar(
    theme: PodLcdTheme,
    volume: Float,
    modifier: Modifier = Modifier,
) {
    val fraction = volume.coerceIn(0f, 1f)
    Row(
        modifier = modifier.height(24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SpeakerGlyph(loud = false, color = theme.text, modifier = Modifier.size(14.dp))
        Canvas(
            modifier = Modifier
                .weight(1f)
                .height(8.dp),
        ) {
            drawRect(
                color = theme.text,
                style = Stroke(width = 2.dp.toPx()),
            )
            val fillW = (size.width * fraction).coerceIn(0f, size.width)
            if (fillW > 0f) {
                drawRect(
                    color = theme.text,
                    size = Size(fillW, size.height),
                )
            }
        }
        SpeakerGlyph(loud = true, color = theme.text, modifier = Modifier.size(14.dp))
    }
}

@Composable
private fun SpeakerGlyph(
    loud: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val path = remember { Path() }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        path.reset()
        path.moveTo(w * 0.08f, h * 0.35f)
        path.lineTo(w * 0.32f, h * 0.35f)
        path.lineTo(w * 0.56f, h * 0.14f)
        path.lineTo(w * 0.56f, h * 0.86f)
        path.lineTo(w * 0.32f, h * 0.65f)
        path.lineTo(w * 0.08f, h * 0.65f)
        path.close()
        drawPath(path, color)

        if (loud) {
            val stroke = 1.4.dp.toPx()
            drawArc(
                color = color,
                startAngle = -45f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(w * 0.50f, h * 0.28f),
                size = Size(w * 0.28f, h * 0.44f),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            drawArc(
                color = color,
                startAngle = -50f,
                sweepAngle = 100f,
                useCenter = false,
                topLeft = Offset(w * 0.54f, h * 0.12f),
                size = Size(w * 0.42f, h * 0.76f),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
private fun PodLyricsView(
    theme: PodLcdTheme,
    lyricsState: LoadState<Lyrics>?,
    positionMs: Long,
    durationMs: Long,
    lyricsOffset: Double,
    modifier: Modifier = Modifier,
) {
    val lyrics = (lyricsState as? LoadState.Ready<Lyrics>)?.value
    val fraction = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds(),
        ) {
            when {
                lyricsState == null || lyricsState is LoadState.Loading -> {
                    Text(
                        text = "Searching lyrics…",
                        fontFamily = theme.font,
                        fontSize = theme.subSize,
                        color = theme.subText,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }

                lyricsState is LoadState.Failed || lyrics == null || lyrics.lines.isEmpty() -> {
                    Text(
                        text = "No lyrics for this song",
                        fontFamily = theme.font,
                        fontSize = theme.subSize,
                        color = theme.subText,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }

                lyrics.syncType == SyncType.NONE -> {
                    val plainText = remember(lyrics) {
                        lyrics.lines.joinToString("\n") { it.text }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .verticalScroll(rememberScrollState()),
                        contentAlignment = Alignment.TopStart,
                    ) {
                        Text(
                            text = plainText,
                            fontFamily = podLyricFont(plainText, theme.font),
                            fontSize = if (theme.mono) 19.sp else 14.sp,
                            lineHeight = 1.4.em,
                            color = theme.text,
                        )
                    }
                }

                else -> {
                    val rows = remember(lyrics) { LyricsParse.buildRows(lyrics) }
                    if (rows.isEmpty()) {
                        Text(
                            text = "No lyrics for this song",
                            fontFamily = theme.font,
                            fontSize = theme.subSize,
                            color = theme.subText,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    } else {
                        val active = LyricsParse.activeRowIndex(rows, positionMs / 1000.0 + lyricsOffset)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            AnimatedContent(
                                targetState = active,
                                transitionSpec = {
                                    (slideInVertically(tween(180)) { it / 3 } + fadeIn(tween(180))) togetherWith
                                        (slideOutVertically(tween(180)) { -it / 3 } + fadeOut(tween(180)))
                                },
                                label = "podLyricsLine",
                            ) { idx ->
                                val prevRow = rows.getOrNull(idx - 1)
                                val curRow = rows.getOrNull(idx)
                                val next1 = rows.getOrNull(idx + 1)
                                val next2 = rows.getOrNull(idx + 2)
                                val subSize = if (theme.mono) 17.sp else 12.sp

                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                                ) {
                                    if (prevRow != null) {
                                        val prevText = prevRow.line?.text ?: "♪"
                                        Text(
                                            text = prevText,
                                            fontFamily = podLyricFont(prevText, theme.font),
                                            fontSize = subSize,
                                            color = theme.subText.copy(alpha = 0.6f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    val curText = if (curRow?.kind == RowKind.INTERLUDE || curRow?.line == null) {
                                        "♪"
                                    } else {
                                        curRow.line.text
                                    }
                                    Text(
                                        text = curText,
                                        fontFamily = podLyricFont(curText, theme.font),
                                        fontWeight = if (theme.mono) FontWeight.Normal else FontWeight.Bold,
                                        fontSize = if (theme.mono) 24.sp else 18.sp,
                                        lineHeight = if (theme.mono) 26.sp else 22.sp,
                                        color = theme.text,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )

                                    if (next1 != null) {
                                        val n1 = next1.line?.text ?: "♪"
                                        Text(
                                            text = n1,
                                            fontFamily = podLyricFont(n1, theme.font),
                                            fontSize = subSize,
                                            color = theme.subText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (next2 != null) {
                                        val n2 = next2.line?.text ?: "♪"
                                        Text(
                                            text = n2,
                                            fontFamily = podLyricFont(n2, theme.font),
                                            fontSize = subSize,
                                            color = theme.subText,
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

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp),
        ) {
            drawRect(color = theme.subText.copy(alpha = 0.22f))
            val fillW = (size.width * fraction).coerceIn(0f, size.width)
            if (fillW > 0f) {
                drawRect(
                    color = if (theme.mono) theme.text else Color(0xFF2B78D6),
                    size = Size(fillW, size.height),
                )
            }
        }
    }
}

private fun podLyricFont(text: String, fallback: FontFamily): FontFamily {
    val script = LyricScript.detect(text)
    return if (script != Script.LATIN) lyricFont(script) else fallback
}

private fun formatPodTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "$mins:${secs.toString().padStart(2, '0')}"
}
