package com.anshbhatt.dotmusic.android.ui.pod

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.data.lyrics.LyricRow
import com.anshbhatt.dotmusic.android.data.lyrics.LyricWord
import com.anshbhatt.dotmusic.android.data.lyrics.Lyrics
import com.anshbhatt.dotmusic.android.data.lyrics.LyricsParse
import com.anshbhatt.dotmusic.android.data.lyrics.RowKind
import com.anshbhatt.dotmusic.android.data.lyrics.SyncType
import com.anshbhatt.dotmusic.android.ui.LoadState
import com.anshbhatt.dotmusic.android.ui.kinetic.LyricScript
import com.anshbhatt.dotmusic.android.ui.kinetic.Script
import com.anshbhatt.dotmusic.android.ui.kinetic.lyricFont
import kotlin.math.abs
import kotlin.math.min
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Composable
fun PodLyricsScreen(
    theme: PodLcdTheme,
    song: Song?,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    lyricsState: LoadState<Lyrics>?,
    lyricsOffset: Double,
    embedded: Boolean = false,
    onClose: () -> Unit,
    onSeek: (Long) -> Unit,
    onPrevious: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
) {
    if (!embedded) {
        BackHandler { onClose() }
    }

    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val currentOnClose by rememberUpdatedState(onClose)

    // Smooth per-frame playback clock extrapolated from ~500 ms player updates.
    val clockMs = remember { mutableLongStateOf(positionMs) }
    var basePos by remember { mutableLongStateOf(positionMs) }
    var baseNanos by remember { mutableLongStateOf(System.nanoTime()) }

    LaunchedEffect(song?.videoId) {
        basePos = positionMs
        baseNanos = System.nanoTime()
        clockMs.longValue = positionMs
    }

    LaunchedEffect(positionMs, isPlaying) {
        val diff = clockMs.longValue - positionMs
        if (isPlaying && diff in 1L until 300L) {
            // Keep monotonic for small backward jitter while anchoring clamp to true positionMs.
            basePos = positionMs
            baseNanos = System.nanoTime() - diff * 1_000_000L
        } else {
            basePos = positionMs
            baseNanos = System.nanoTime()
            clockMs.longValue = positionMs
        }
    }

    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            while (isActive) {
                withFrameNanos { now ->
                    val elapsed = ((now - baseNanos) / 1_000_000L).coerceAtLeast(0L)
                    val next = (basePos + elapsed).coerceAtMost(basePos + 1500L)
                    if (next >= clockMs.longValue || clockMs.longValue - next >= 300L) {
                        clockMs.longValue = next
                    }
                }
            }
        } else {
            clockMs.longValue = positionMs
        }
    }

    // Bottom controls auto-hide (visible 3 s on open and after taps).
    var controlsVisible by remember { mutableStateOf(true) }
    var controlsToken by remember { mutableIntStateOf(0) }
    LaunchedEffect(controlsToken) {
        controlsVisible = true
        delay(3000L)
        controlsVisible = false
    }
    val controlsAlpha by animateFloatAsState(
        targetValue = if (controlsVisible) 1f else 0f,
        animationSpec = tween(300),
        label = "podLyricsControlsAlpha",
    )

    val swipeOffset = remember { Animatable(0f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (embedded) {
                    Modifier
                } else {
                    Modifier
                        .background(theme.background)
                        .then(
                            if (theme.mono) {
                                Modifier.drawBehind {
                                    val step = 2.dp.toPx()
                                    if (step > 0f) {
                                        val hColor = Color.Black.copy(alpha = 0.05f)
                                        var y = 0f
                                        while (y < size.height) {
                                            drawLine(hColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                                            y += step
                                        }
                                        val vColor = Color.Black.copy(alpha = 0.04f)
                                        var x = 0f
                                        while (x < size.width) {
                                            drawLine(vColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                                            x += step
                                        }
                                    }
                                }
                            } else {
                                Modifier
                            },
                        )
                        .pointerInput(density) {
                            val triggerPx = with(density) { 64.dp.toPx() }
                            val maxFeedbackPx = with(density) { 48.dp.toPx() }
                            val touchSlop = viewConfiguration.touchSlop
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                var decidedHorizontal = false
                                var triggered = false
                                val startPos = down.position

                                try {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id }
                                            ?: event.changes.firstOrNull()
                                        if (change == null || !change.pressed) {
                                            if (decidedHorizontal) change?.consume()
                                            break
                                        }
                                        val dx = change.position.x - startPos.x
                                        val dy = change.position.y - startPos.y

                                        if (!decidedHorizontal) {
                                            if (dx < -touchSlop || (abs(dy) > touchSlop && abs(dy) * 1.5f >= abs(dx))) {
                                                return@awaitEachGesture
                                            }
                                            if (dx > touchSlop && abs(dx) > 1.5f * abs(dy)) {
                                                decidedHorizontal = true
                                            }
                                        }

                                        if (decidedHorizontal) {
                                            change.consume()
                                            val clampedDx = dx.coerceAtLeast(0f)
                                            val feedback = min(clampedDx, maxFeedbackPx) * 0.5f
                                            scope.launch { swipeOffset.snapTo(feedback) }
                                            if (!triggered && clampedDx > triggerPx) {
                                                triggered = true
                                                currentOnClose()
                                            }
                                        }
                                    }
                                } finally {
                                    if (decidedHorizontal || swipeOffset.value != 0f) {
                                        scope.launch { swipeOffset.animateTo(0f, spring()) }
                                    }
                                }
                            }
                        }
                },
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (embedded) {
                        Modifier
                    } else {
                        Modifier
                            .systemBarsPadding()
                            .graphicsLayer { translationX = swipeOffset.value }
                    },
                ),
        ) {
            if (!embedded) {
                LyricsHeader(
                    theme = theme,
                    song = song,
                    onClick = {
                        controlsToken++
                        onClose()
                    },
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
                    .then(
                        if (embedded) {
                            Modifier
                        } else {
                            Modifier.pointerInput(Unit) {
                                detectTapGestures { controlsToken++ }
                            }
                        },
                    ),
            ) {
                val lyrics = (lyricsState as? LoadState.Ready<Lyrics>)?.value
                val statusFontSize = if (embedded) {
                    theme.subSize
                } else if (theme.mono) {
                    20.sp
                } else {
                    15.sp
                }
                when {
                    lyricsState == null || lyricsState is LoadState.Loading -> {
                        Text(
                            text = "Searching lyrics…",
                            fontFamily = theme.font,
                            fontSize = statusFontSize,
                            color = theme.subText,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }

                    lyricsState is LoadState.Failed || lyrics == null || lyrics.lines.isEmpty() -> {
                        Text(
                            text = "No lyrics for this song",
                            fontFamily = theme.font,
                            fontSize = statusFontSize,
                            color = theme.subText,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }

                    lyrics.syncType == SyncType.NONE -> {
                        PlainLyricsList(
                            theme = theme,
                            lyrics = lyrics,
                            embedded = embedded,
                            onTapAny = { if (!embedded) controlsToken++ },
                        )
                    }

                    else -> {
                        val rows = remember(lyrics) { LyricsParse.buildRows(lyrics) }
                        if (rows.isEmpty()) {
                            Text(
                                text = "No lyrics for this song",
                                fontFamily = theme.font,
                                fontSize = statusFontSize,
                                color = theme.subText,
                                modifier = Modifier.align(Alignment.Center),
                            )
                        } else {
                            SyncedLyricsColumn(
                                theme = theme,
                                rows = rows,
                                syncType = lyrics.syncType,
                                clockMs = clockMs,
                                lyricsOffset = lyricsOffset,
                                embedded = embedded,
                                onSeek = { seekMs ->
                                    if (!embedded) controlsToken++
                                    onSeek(seekMs)
                                },
                                onTapEmpty = { if (!embedded) controlsToken++ },
                            )
                        }
                    }
                }

                if (embedded) {
                    val fillColor = if (theme.mono) theme.text else Color(0xFF1F6FD0)
                    val trackColor = theme.subText.copy(alpha = 0.22f)
                    Canvas(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(3.dp),
                    ) {
                        drawRect(color = trackColor)
                        val safeDur = durationMs.coerceAtLeast(0L)
                        if (safeDur > 0L) {
                            val frac = (clockMs.longValue.toFloat() / safeDur.toFloat()).coerceIn(0f, 1f)
                            val fillW = size.width * frac
                            if (fillW > 0f) {
                                drawRect(
                                    color = fillColor,
                                    size = Size(fillW, size.height),
                                )
                            }
                        }
                    }
                } else {
                    LyricsBottomBar(
                        theme = theme,
                        isPlaying = isPlaying,
                        clockMs = clockMs,
                        durationMs = durationMs,
                        controlsVisible = controlsVisible,
                        controlsAlpha = controlsAlpha,
                        onPrevious = {
                            PodClicker.press(view)
                            controlsToken++
                            onPrevious()
                        },
                        onTogglePlay = {
                            PodClicker.press(view)
                            controlsToken++
                            onTogglePlay()
                        },
                        onNext = {
                            PodClicker.press(view)
                            controlsToken++
                            onNext()
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(64.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun LyricsHeader(
    theme: PodLcdTheme,
    song: Song?,
    onClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick,
                )
                .padding(start = 22.dp, end = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "‹",
                fontFamily = theme.font,
                fontSize = if (theme.mono) 26.sp else 22.sp,
                color = theme.subText,
            )
            Spacer(Modifier.width(10.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = song?.title ?: "Lyrics",
                    fontFamily = theme.font,
                    fontWeight = if (theme.mono) FontWeight.Normal else FontWeight.Bold,
                    fontSize = if (theme.mono) 20.sp else 15.sp,
                    color = theme.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!song?.artist.isNullOrBlank()) {
                    Text(
                        text = song!!.artist,
                        fontFamily = theme.font,
                        fontSize = if (theme.mono) 16.sp else 12.sp,
                        color = theme.subText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(theme.barLine.copy(alpha = 0.30f)),
        )
    }
}

@Composable
private fun PlainLyricsList(
    theme: PodLcdTheme,
    lyrics: Lyrics,
    embedded: Boolean,
    onTapAny: () -> Unit,
) {
    val fontSize = if (embedded) {
        if (theme.mono) 19.sp else 15.sp
    } else {
        if (theme.mono) 26.sp else 22.sp
    }
    val lineHeight = if (embedded) {
        if (theme.mono) 23.sp else 20.sp
    } else {
        if (theme.mono) 31.sp else 28.sp
    }
    val hPad = if (embedded) 14.dp else 24.dp
    val vPad = if (embedded) 12.dp else 20.dp
    val bottomPad = if (embedded) 10.dp else 64.dp
    val gap = if (embedded) 10.dp else 18.dp
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .pointerInput(Unit) {
                detectTapGestures { onTapAny() }
            }
            .padding(horizontal = hPad, vertical = vPad)
            .padding(bottom = bottomPad),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        lyrics.lines.forEach { line ->
            Text(
                text = line.text,
                fontFamily = podLyricFont(line.text, theme.font),
                fontSize = fontSize,
                lineHeight = lineHeight,
                color = theme.text.copy(alpha = 0.85f),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun SyncedLyricsColumn(
    theme: PodLcdTheme,
    rows: List<LyricRow>,
    syncType: SyncType,
    clockMs: LongState,
    lyricsOffset: Double,
    embedded: Boolean,
    onSeek: (Long) -> Unit,
    onTapEmpty: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val anchorFraction = if (embedded) 0.40f else 0.36f
    val hPad = if (embedded) 14.dp else 24.dp
    val lineGap = if (embedded) 10.dp else 18.dp

    val activeRow by remember(rows, lyricsOffset) {
        derivedStateOf {
            val t = clockMs.longValue / 1000.0 + lyricsOffset
            LyricsParse.activeRowIndex(rows, t)
        }
    }

    var areaHeightPx by remember { mutableIntStateOf(0) }
    var colHeightPx by remember { mutableIntStateOf(0) }
    val rowTops = remember(rows) { mutableStateMapOf<Int, Float>() }
    val rowHeights = remember(rows) { mutableStateMapOf<Int, Int>() }

    val scrollOffset = remember { Animatable(0f) }
    val userDragOffset = remember { Animatable(0f) }
    var isUserScrolling by remember { mutableStateOf(false) }
    var userScrollToken by remember { mutableIntStateOf(0) }

    fun targetYFor(rowIdx: Int): Float {
        if (areaHeightPx <= 0) return 0f
        val anchor = areaHeightPx * anchorFraction
        if (rowIdx < 0) return anchor
        val top = rowTops[rowIdx] ?: return scrollOffset.value
        val h = rowHeights[rowIdx] ?: 0
        return anchor - (top + h / 2f)
    }

    LaunchedEffect(activeRow, areaHeightPx, isUserScrolling) {
        if (!isUserScrolling && areaHeightPx > 0) {
            val target = targetYFor(activeRow)
            scrollOffset.animateTo(target, spring(dampingRatio = 1f, stiffness = 140f))
        }
    }

    LaunchedEffect(userScrollToken) {
        if (userScrollToken > 0) {
            delay(3000L)
            isUserScrolling = false
            val target = targetYFor(activeRow)
            launch { userDragOffset.animateTo(0f, spring(dampingRatio = 1f, stiffness = 140f)) }
            launch { scrollOffset.animateTo(target, spring(dampingRatio = 1f, stiffness = 140f)) }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { areaHeightPx = it.height }
            .pointerInput(rows) {
                detectVerticalDragGestures(
                    onDragStart = {
                        isUserScrolling = true
                    },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        val minTotal = (areaHeightPx * anchorFraction - colHeightPx).coerceAtMost(0f)
                        val maxTotal = areaHeightPx * 0.5f
                        val nextDrag = (userDragOffset.value + dragAmount).coerceIn(
                            minTotal - scrollOffset.value,
                            maxTotal - scrollOffset.value,
                        )
                        scope.launch { userDragOffset.snapTo(nextDrag) }
                    },
                    onDragEnd = { userScrollToken++ },
                    onDragCancel = { userScrollToken++ },
                )
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { colHeightPx = it.height }
                .graphicsLayer {
                    translationY = scrollOffset.value + userDragOffset.value
                }
                .padding(horizontal = hPad),
            verticalArrangement = Arrangement.spacedBy(lineGap),
        ) {
            rows.forEachIndexed { index, row ->
                val isActive = index == activeRow
                val dist = if (activeRow < 0) index + 1 else abs(index - activeRow)
                val targetAlpha = when {
                    dist == 0 -> 1f
                    dist == 1 -> 0.55f
                    dist == 2 -> 0.35f
                    else -> 0.22f
                }
                val targetScale = if (isActive) 1f else 0.94f
                val animAlpha by animateFloatAsState(targetAlpha, tween(260), label = "rowAlpha")
                val animScale by animateFloatAsState(targetScale, tween(260), label = "rowScale")

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { coords ->
                            rowTops[index] = coords.positionInParent().y
                            rowHeights[index] = coords.size.height
                        }
                        .graphicsLayer {
                            alpha = animAlpha
                            scaleX = animScale
                            scaleY = animScale
                            transformOrigin = TransformOrigin(0f, 0.5f)
                        }
                        .pointerInput(row.start, lyricsOffset) {
                            detectTapGestures {
                                if (row.kind == RowKind.LINE) {
                                    isUserScrolling = false
                                    scope.launch { userDragOffset.snapTo(0f) }
                                    val seekMs = ((row.start - lyricsOffset) * 1000.0).toLong().coerceAtLeast(0L)
                                    onSeek(seekMs)
                                } else {
                                    onTapEmpty()
                                }
                            }
                        },
                ) {
                    if (row.kind == RowKind.INTERLUDE) {
                        InterludeDots(
                            theme = theme,
                            active = isActive,
                            embedded = embedded,
                        )
                    } else {
                        val line = row.line!!
                        val activeSize = if (embedded) {
                            if (theme.mono) 25.sp else 21.sp
                        } else {
                            if (theme.mono) 34.sp else 30.sp
                        }
                        val otherSize = if (embedded) {
                            if (theme.mono) 19.sp else 15.sp
                        } else {
                            if (theme.mono) 26.sp else 22.sp
                        }
                        val fontSize = if (isActive) activeSize else otherSize
                        val lineHeight = if (embedded) {
                            if (isActive) {
                                if (theme.mono) 29.sp else 26.sp
                            } else {
                                if (theme.mono) 23.sp else 20.sp
                            }
                        } else if (isActive) {
                            if (theme.mono) 40.sp else 37.sp
                        } else {
                            if (theme.mono) 31.sp else 28.sp
                        }

                        if (isActive && syncType == SyncType.WORD && line.words.isNotEmpty()) {
                            WordByWordLine(
                                theme = theme,
                                words = line.words,
                                fontSize = activeSize,
                                lineHeight = lineHeight,
                                clockMs = clockMs,
                                lyricsOffset = lyricsOffset,
                            )
                        } else {
                            val dimColor = theme.text.copy(alpha = 0.35f)
                            val targetColor = if (isActive) theme.text else theme.text
                            val lineColor by animateColorAsState(
                                targetValue = if (isActive) theme.text else dimColor,
                                animationSpec = tween(300),
                                label = "lineColor",
                            )
                            val displayColor = if (isActive) {
                                lineColor
                            } else {
                                theme.text
                            }
                            Text(
                                text = line.text,
                                fontFamily = podLyricFont(line.text, theme.font),
                                fontWeight = if (isActive && !theme.mono) FontWeight.Bold else FontWeight.Normal,
                                fontSize = fontSize,
                                lineHeight = lineHeight,
                                color = displayColor,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WordByWordLine(
    theme: PodLcdTheme,
    words: List<LyricWord>,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    clockMs: LongState,
    lyricsOffset: Double,
) {
    val density = LocalDensity.current
    val sungColor = if (theme.mono) theme.text else Color(0xFF1F6FD0)
    val dimColor = theme.text.copy(alpha = 0.35f)

    val activeWordIdx by remember(words, lyricsOffset) {
        derivedStateOf {
            val t = clockMs.longValue / 1000.0 + lyricsOffset
            words.indexOfFirst { t >= it.start && t < it.end }
        }
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start,
    ) {
        words.forEachIndexed { idx, word ->
            val wordFont = podLyricFont(word.text, theme.font)
            val wordSize = if (word.background) fontSize * 0.8f else fontSize
            val wordStyle = if (word.background) FontStyle.Italic else FontStyle.Normal
            val wordWeight = if (theme.mono) FontWeight.Normal else FontWeight.Bold
            val isActiveWord = idx == activeWordIdx

            val targetLift = if (isActiveWord) with(density) { -2.dp.toPx() } else 0f
            val liftPx by animateFloatAsState(targetLift, tween(150), label = "wordLift")

            Box(
                modifier = Modifier.graphicsLayer { translationY = liftPx },
            ) {
                Text(
                    text = word.text,
                    fontFamily = wordFont,
                    fontWeight = wordWeight,
                    fontStyle = wordStyle,
                    fontSize = wordSize,
                    lineHeight = lineHeight,
                    color = dimColor,
                )
                Text(
                    text = word.text,
                    fontFamily = wordFont,
                    fontWeight = wordWeight,
                    fontStyle = wordStyle,
                    fontSize = wordSize,
                    lineHeight = lineHeight,
                    color = sungColor,
                    modifier = Modifier.drawWithContent {
                        val t = clockMs.longValue / 1000.0 + lyricsOffset
                        val progress = when {
                            t >= word.end -> 1f
                            t <= word.start -> 0f
                            else -> {
                                val dur = (word.end - word.start).coerceAtLeast(0.001)
                                ((t - word.start) / dur).toFloat().coerceIn(0f, 1f)
                            }
                        }
                        if (progress > 0f) {
                            clipRect(right = size.width * progress) {
                                this@drawWithContent.drawContent()
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun InterludeDots(
    theme: PodLcdTheme,
    active: Boolean,
    embedded: Boolean,
) {
    val dotSize = if (embedded) {
        if (active) {
            if (theme.mono) 8.dp else 7.dp
        } else {
            if (theme.mono) 6.dp else 5.dp
        }
    } else if (active) {
        if (theme.mono) 11.dp else 10.dp
    } else {
        if (theme.mono) 8.dp else 7.dp
    }
    val dotGap = if (embedded) 6.dp else 8.dp
    val activeVPad = if (embedded) 5.dp else 8.dp
    val inactiveVPad = if (embedded) 4.dp else 6.dp

    if (active) {
        val transition = rememberInfiniteTransition(label = "interludeDots")
        val a1 by transition.animateFloat(
            initialValue = 0.3f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse),
            label = "dot1",
        )
        val a2 by transition.animateFloat(
            initialValue = 0.3f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(600, delayMillis = 150), RepeatMode.Reverse),
            label = "dot2",
        )
        val a3 by transition.animateFloat(
            initialValue = 0.3f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(600, delayMillis = 300), RepeatMode.Reverse),
            label = "dot3",
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(dotGap),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = activeVPad),
        ) {
            listOf(a1, a2, a3).forEach { alphaVal ->
                Canvas(
                    modifier = Modifier
                        .size(dotSize)
                        .graphicsLayer { alpha = alphaVal },
                ) {
                    drawCircle(color = theme.text)
                }
            }
        }
    } else {
        Row(
            horizontalArrangement = Arrangement.spacedBy(dotGap),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = inactiveVPad),
        ) {
            repeat(3) {
                Canvas(modifier = Modifier.size(dotSize)) {
                    drawCircle(color = theme.text)
                }
            }
        }
    }
}

@Composable
private fun LyricsBottomBar(
    theme: PodLcdTheme,
    isPlaying: Boolean,
    clockMs: LongState,
    durationMs: Long,
    controlsVisible: Boolean,
    controlsAlpha: Float,
    onPrevious: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fillColor = if (theme.mono) theme.text else Color(0xFF1F6FD0)
    val trackColor = theme.subText.copy(alpha = 0.22f)

    Box(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = controlsAlpha }
                .background(theme.barBrush),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(theme.barLine),
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .then(
                            if (controlsVisible) {
                                Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = onPrevious,
                                )
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    PreviousGlyph(color = theme.barText, modifier = Modifier.size(20.dp))
                }

                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .then(
                            if (controlsVisible) {
                                Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = onTogglePlay,
                                )
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    PlayPauseGlyph(
                        isPlaying = isPlaying,
                        color = theme.barText,
                        modifier = Modifier.size(22.dp),
                    )
                }

                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .then(
                            if (controlsVisible) {
                                Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = onNext,
                                )
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    NextGlyph(color = theme.barText, modifier = Modifier.size(20.dp))
                }
            }
        }

        // Thin progress line at the top of the bottom bar; stays visible even when controls fade out.
        Canvas(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(2.dp),
        ) {
            drawRect(color = trackColor)
            val safeDur = durationMs.coerceAtLeast(0L)
            if (safeDur > 0L) {
                val frac = (clockMs.longValue.toFloat() / safeDur.toFloat()).coerceIn(0f, 1f)
                val fillW = size.width * frac
                if (fillW > 0f) {
                    drawRect(
                        color = fillColor,
                        size = Size(fillW, size.height),
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviousGlyph(
    color: Color,
    modifier: Modifier = Modifier,
) {
    val path = remember { Path() }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val barW = w * 0.14f
        drawRect(color = color, topLeft = Offset(0f, h * 0.15f), size = Size(barW, h * 0.70f))

        path.reset()
        path.moveTo(w * 0.56f, h * 0.15f)
        path.lineTo(barW, h * 0.50f)
        path.lineTo(w * 0.56f, h * 0.85f)
        path.close()
        drawPath(path, color)

        path.reset()
        path.moveTo(w, h * 0.15f)
        path.lineTo(w * 0.56f, h * 0.50f)
        path.lineTo(w, h * 0.85f)
        path.close()
        drawPath(path, color)
    }
}

@Composable
private fun NextGlyph(
    color: Color,
    modifier: Modifier = Modifier,
) {
    val path = remember { Path() }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val barW = w * 0.14f

        path.reset()
        path.moveTo(0f, h * 0.15f)
        path.lineTo(w * 0.44f, h * 0.50f)
        path.lineTo(0f, h * 0.85f)
        path.close()
        drawPath(path, color)

        path.reset()
        path.moveTo(w * 0.44f, h * 0.15f)
        path.lineTo(w - barW, h * 0.50f)
        path.lineTo(w * 0.44f, h * 0.85f)
        path.close()
        drawPath(path, color)

        drawRect(color = color, topLeft = Offset(w - barW, h * 0.15f), size = Size(barW, h * 0.70f))
    }
}

@Composable
private fun PlayPauseGlyph(
    isPlaying: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val path = remember { Path() }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (isPlaying) {
            // Show pause bars when currently playing
            val barW = w * 0.28f
            drawRect(color = color, topLeft = Offset(w * 0.16f, h * 0.12f), size = Size(barW, h * 0.76f))
            drawRect(color = color, topLeft = Offset(w * 0.56f, h * 0.12f), size = Size(barW, h * 0.76f))
        } else {
            // Show play triangle when paused
            path.reset()
            path.moveTo(w * 0.20f, h * 0.10f)
            path.lineTo(w * 0.88f, h * 0.50f)
            path.lineTo(w * 0.20f, h * 0.90f)
            path.close()
            drawPath(path, color)
        }
    }
}

private fun podLyricFont(text: String, fallback: FontFamily): FontFamily {
    val script = LyricScript.detect(text)
    return if (script != Script.LATIN) lyricFont(script) else fallback
}
