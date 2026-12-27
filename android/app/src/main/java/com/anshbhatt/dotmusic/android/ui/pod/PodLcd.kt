package com.anshbhatt.dotmusic.android.ui.pod

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min
import kotlinx.coroutines.launch

data class PodRow(
    val title: String,
    val subtitle: String? = null,
    val thumbnail: String? = null,
    val chevron: Boolean = false,
    val trailing: String? = null,     // short text at the right, e.g. "On", "White", "3:37"
)

/** Whole LCD: title bar on top, [content] below. */
@Composable
fun PodLcd(
    theme: PodLcdTheme,
    title: String,
    isPlaying: Boolean?,
    batteryPercent: Int,
    onBack: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val currentOnBack by rememberUpdatedState(onBack)
    val swipeOffset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    Column(
        modifier = Modifier
            .fillMaxSize()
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
            ),
    ) {
        PodTitleBar(
            theme = theme,
            title = title,
            isPlaying = isPlaying,
            batteryPercent = batteryPercent,
            onClick = onBack,
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
                .pointerInput(density) {
                    val triggerPx = with(density) { 56.dp.toPx() }
                    val maxFeedbackPx = with(density) { 48.dp.toPx() }
                    val touchSlop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (currentOnBack == null) return@awaitEachGesture
                        if (down.position.x > size.width * 0.40f) return@awaitEachGesture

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
                                        currentOnBack?.invoke()
                                    }
                                }
                            }
                        } finally {
                            if (decidedHorizontal || swipeOffset.value != 0f) {
                                scope.launch {
                                    swipeOffset.animateTo(0f, spring())
                                }
                            }
                        }
                    }
                },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationX = swipeOffset.value },
                content = content,
            )
        }
    }
}

@Composable
private fun PodTitleBar(
    theme: PodLcdTheme,
    title: String,
    isPlaying: Boolean?,
    batteryPercent: Int,
    onClick: (() -> Unit)? = null,
) {
    val barHeight = if (theme.mono) 28.dp else 26.dp
    val lineThickness = if (theme.mono) 2.dp else 1.dp
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(barHeight)
                .background(theme.barBrush)
                .drawBehind {
                    if (pressed && onClick != null) {
                        drawRect(Color.Black.copy(alpha = 0.06f))
                    }
                }
                .then(
                    if (onClick != null) {
                        Modifier.clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = onClick,
                        )
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 10.dp),
        ) {
            if (isPlaying != null) {
                PlayStateGlyph(
                    isPlaying = isPlaying,
                    color = theme.barText,
                    modifier = Modifier
                        .size(9.dp)
                        .align(Alignment.CenterStart),
                )
            }

            Text(
                text = title,
                fontFamily = theme.font,
                fontSize = theme.barSize,
                fontWeight = if (theme.mono) FontWeight.Normal else FontWeight.Bold,
                color = theme.barText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 32.dp),
            )

            BatteryGlyph(
                mono = theme.mono,
                percent = batteryPercent,
                strokeColor = theme.barText,
                modifier = Modifier
                    .width(24.dp)
                    .height(11.dp)
                    .align(Alignment.CenterEnd),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(lineThickness)
                .background(theme.barLine),
        )
    }
}

@Composable
private fun PlayStateGlyph(
    isPlaying: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val path = remember { Path() }
    Canvas(modifier = modifier) {
        if (isPlaying) {
            path.reset()
            path.moveTo(0f, 0f)
            path.lineTo(size.width, size.height / 2f)
            path.lineTo(0f, size.height)
            path.close()
            drawPath(path, color)
        } else {
            val barW = size.width * 0.34f
            drawRect(color = color, topLeft = Offset.Zero, size = Size(barW, size.height))
            drawRect(
                color = color,
                topLeft = Offset(size.width - barW, 0f),
                size = Size(barW, size.height),
            )
        }
    }
}

@Composable
private fun BatteryGlyph(
    mono: Boolean,
    percent: Int,
    strokeColor: Color,
    modifier: Modifier = Modifier,
) {
    val pct = percent.coerceIn(0, 100)
    Canvas(modifier = modifier) {
        val strokePx = 1.5.dp.toPx()
        val nubW = 2.dp.toPx()
        val bodyW = (size.width - nubW).coerceAtLeast(1f)
        val bodyH = size.height

        drawRect(
            color = strokeColor,
            topLeft = Offset(strokePx / 2f, strokePx / 2f),
            size = Size((bodyW - strokePx).coerceAtLeast(0f), (bodyH - strokePx).coerceAtLeast(0f)),
            style = Stroke(width = strokePx),
        )

        val nubH = bodyH * 0.48f
        drawRect(
            color = strokeColor,
            topLeft = Offset(bodyW, (bodyH - nubH) / 2f),
            size = Size(nubW, nubH),
        )

        val pad = strokePx + 1.dp.toPx()
        val innerW = (bodyW - pad * 2f).coerceAtLeast(0f)
        val innerH = (bodyH - pad * 2f).coerceAtLeast(0f)
        if (innerW <= 0f || innerH <= 0f || pct == 0) return@Canvas

        if (mono) {
            val totalBlocks = 4
            val filledBlocks = ((pct + 12) / 25).coerceIn(1, totalBlocks)
            val gap = 1.dp.toPx()
            val blockW = ((innerW - gap * (totalBlocks - 1)) / totalBlocks).coerceAtLeast(1f)
            for (i in 0 until filledBlocks) {
                drawRect(
                    color = strokeColor,
                    topLeft = Offset(pad + i * (blockW + gap), pad),
                    size = Size(blockW, innerH),
                )
            }
        } else {
            val fillW = innerW * (pct / 100f)
            val fillBrush = if (pct < 20) {
                Brush.verticalGradient(listOf(Color(0xFFF06A60), Color(0xFFE5443A)))
            } else {
                Brush.verticalGradient(listOf(Color(0xFF7FD46B), Color(0xFF3C9A2A)))
            }
            drawRect(
                brush = fillBrush,
                topLeft = Offset(pad, pad),
                size = Size(fillW, innerH),
            )
        }
    }
}

/** A Pod list. Reports how many rows fit via [onVisibleRows] whenever its height changes. */
@Composable
fun PodList(
    theme: PodLcdTheme,
    rows: List<PodRow>,
    frame: PodFrame,
    loading: Boolean,
    emptyText: String,
    letter: Char?,                       // big fast-scroll letter overlay, null = hidden
    onVisibleRows: (Int) -> Unit,
    onTap: (index: Int) -> Unit,
    onLongPress: (index: Int) -> Unit,
    onScrollRows: (delta: Int) -> Unit,  // vertical finger drag on the list: one row per row-height dragged (down drag = -)
    modifier: Modifier = Modifier,
    dimSelection: Boolean = false,
    bounceKey: Int = 0,
    bounceDir: Int = 0,
) {
    val useRich = !theme.mono && rows.any { it.thumbnail != null }
    val rowHeight = if (useRich) theme.richRowHeight else theme.rowHeight
    val density = LocalDensity.current
    val rowHeightPx = with(density) { rowHeight.toPx() }

    var heightPx by remember { mutableIntStateOf(0) }
    val visibleRows = remember(heightPx, rowHeightPx) {
        if (heightPx > 0 && rowHeightPx > 0f) {
            floor(heightPx / rowHeightPx).toInt().coerceAtLeast(1)
        } else {
            1
        }
    }
    val currentOnVisibleRows by rememberUpdatedState(onVisibleRows)
    LaunchedEffect(visibleRows) {
        currentOnVisibleRows(visibleRows)
    }

    val currentTop by rememberUpdatedState(frame.top)
    val currentCount by rememberUpdatedState(rows.size)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    val currentOnScrollRows by rememberUpdatedState(onScrollRows)

    var lastLetter by remember { mutableStateOf<Char?>(null) }
    if (letter != null) lastLetter = letter

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { heightPx = it.height }
            .pointerInput(rowHeightPx) {
                detectTapGestures(
                    onTap = { offset ->
                        if (rowHeightPx <= 0f) return@detectTapGestures
                        val idx = currentTop + (offset.y / rowHeightPx).toInt()
                        if (idx in 0 until currentCount) currentOnTap(idx)
                    },
                    onLongPress = { offset ->
                        if (rowHeightPx <= 0f) return@detectTapGestures
                        val idx = currentTop + (offset.y / rowHeightPx).toInt()
                        if (idx in 0 until currentCount) currentOnLongPress(idx)
                    },
                )
            }
            .pointerInput(rowHeightPx) {
                var acc = 0f
                detectVerticalDragGestures(
                    onDragStart = { acc = 0f },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        if (rowHeightPx <= 0f) return@detectVerticalDragGestures
                        acc += dragAmount
                        while (abs(acc) >= rowHeightPx) {
                            val sign = if (acc > 0f) 1 else -1
                            currentOnScrollRows(-sign)
                            acc -= sign * rowHeightPx
                        }
                    },
                )
            },
    ) {
        when {
            loading -> {
                LoadingIndicator(
                    theme = theme,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            rows.isEmpty() -> {
                Text(
                    text = emptyText,
                    fontFamily = theme.font,
                    fontSize = theme.subSize,
                    color = theme.subText,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 16.dp),
                )
            }
            else -> {
                val showScrollbar = rows.size > visibleRows
                val start = frame.top.coerceIn(0, (rows.size - 1).coerceAtLeast(0))
                val end = (start + visibleRows).coerceAtMost(rows.size)

                var prevTop by remember { mutableIntStateOf(frame.top) }
                val topChanged = frame.top != prevTop
                SideEffect { prevTop = frame.top }

                val targetHighlightY = (frame.selected - start) * rowHeightPx
                val highlightY by animateFloatAsState(
                    targetValue = targetHighlightY,
                    animationSpec = if (topChanged) snap() else tween(80, easing = FastOutSlowInEasing),
                    label = "podHighlightY",
                )

                val bounceOffset = remember { Animatable(0f) }
                val bouncePx = with(density) { 6.dp.toPx() }
                LaunchedEffect(bounceKey) {
                    if (bounceKey > 0 && bounceDir != 0) {
                        val target = -bounceDir.coerceIn(-1, 1) * bouncePx
                        bounceOffset.snapTo(target)
                        bounceOffset.animateTo(
                            0f,
                            spring(dampingRatio = 0.45f, stiffness = 900f),
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(end = if (showScrollbar) 9.dp else 0.dp)
                        .graphicsLayer { translationY = bounceOffset.value },
                ) {
                    if (frame.selected in start until end) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(rowHeight)
                                .graphicsLayer { translationY = highlightY }
                                .then(
                                    if (dimSelection) {
                                        Modifier.drawBehind {
                                            drawRect(brush = theme.selectionBrush, alpha = 0.35f)
                                        }
                                    } else {
                                        Modifier.background(theme.selectionBrush)
                                    },
                                ),
                        )
                    }

                    Column(modifier = Modifier.fillMaxSize()) {
                        for (index in start until end) {
                            val row = rows[index]
                            val selected = index == frame.selected
                            PodListRow(
                                theme = theme,
                                row = row,
                                rich = useRich,
                                selected = selected,
                                dimSelection = dimSelection,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(rowHeight),
                            )
                        }
                    }
                }

                if (showScrollbar) {
                    PodScrollbar(
                        theme = theme,
                        total = rows.size,
                        visible = visibleRows,
                        top = frame.top,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight()
                            .padding(vertical = 3.dp, horizontal = 2.dp)
                            .width(5.dp),
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = letter != null,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(120)),
            modifier = Modifier.align(Alignment.Center),
        ) {
            val ch = lastLetter
            if (ch != null) {
                FastScrollLetterOverlay(theme = theme, letter = ch)
            }
        }
    }
}

@Composable
private fun PodListRow(
    theme: PodLcdTheme,
    row: PodRow,
    rich: Boolean,
    selected: Boolean,
    dimSelection: Boolean,
    modifier: Modifier = Modifier,
) {
    val titleColor = if (selected && !dimSelection) theme.selectionText else theme.text
    val subColor = if (selected && !dimSelection) theme.selectionText.copy(alpha = 0.85f) else theme.subText

    Row(
        modifier = modifier
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (rich) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(theme.subText.copy(alpha = 0.14f)),
            ) {
                if (row.thumbnail != null) {
                    AsyncImage(
                        model = row.thumbnail,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = row.title,
                    fontFamily = theme.font,
                    fontSize = theme.titleSize,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = titleColor,
                    maxLines = 1,
                    overflow = if (selected) TextOverflow.Clip else TextOverflow.Ellipsis,
                    modifier = if (selected) Modifier.basicMarquee() else Modifier,
                )
                if (!row.subtitle.isNullOrBlank()) {
                    Text(
                        text = row.subtitle,
                        fontFamily = theme.font,
                        fontSize = theme.subSize,
                        color = subColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            val lineText = remember(row.title, row.subtitle, titleColor, subColor, theme.subSize) {
                buildAnnotatedString {
                    append(row.title)
                    if (!row.subtitle.isNullOrBlank()) {
                        withStyle(SpanStyle(color = subColor, fontSize = theme.subSize)) {
                            append(" — ${row.subtitle}")
                        }
                    }
                }
            }
            Text(
                text = lineText,
                fontFamily = theme.font,
                fontSize = theme.titleSize,
                fontWeight = if (!theme.mono && selected) FontWeight.SemiBold else FontWeight.Normal,
                color = titleColor,
                maxLines = 1,
                overflow = if (selected) TextOverflow.Clip else TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .then(if (selected) Modifier.basicMarquee() else Modifier),
            )
        }

        if (!row.trailing.isNullOrEmpty()) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = row.trailing,
                fontFamily = theme.font,
                fontSize = theme.subSize,
                color = subColor,
                maxLines = 1,
            )
        }
        if (row.chevron) {
            Spacer(Modifier.width(4.dp))
            Text(
                text = if (theme.mono) ">" else "›",
                fontFamily = theme.font,
                fontSize = theme.titleSize,
                color = if (selected && !dimSelection) titleColor else subColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PodScrollbar(
    theme: PodLcdTheme,
    total: Int,
    visible: Int,
    top: Int,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val maxTop = (total - visible).coerceAtLeast(1)
        val thumbFraction = (visible.toFloat() / total.toFloat()).coerceIn(0.08f, 1f)
        val posFraction = (top.toFloat() / maxTop.toFloat()).coerceIn(0f, 1f)
        val thumbH = size.height * thumbFraction
        val thumbY = (size.height - thumbH) * posFraction

        if (theme.mono) {
            drawRect(
                color = theme.text,
                style = Stroke(width = 1.5.dp.toPx()),
            )
            drawRect(
                color = theme.text,
                topLeft = Offset(0f, thumbY),
                size = Size(size.width, thumbH),
            )
        } else {
            val corner = CornerRadius(size.width / 2f, size.width / 2f)
            drawRoundRect(
                color = Color(0xFFDFE2E6),
                cornerRadius = corner,
            )
            drawRoundRect(
                color = Color(0xFF8A96A6),
                topLeft = Offset(0f, thumbY),
                size = Size(size.width, thumbH),
                cornerRadius = corner,
            )
        }
    }
}

@Composable
private fun LoadingIndicator(
    theme: PodLcdTheme,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "podLoading")
    val dot1 by transition.animateFloat(
        initialValue = 0.2f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse),
        label = "dot1",
    )
    val dot2 by transition.animateFloat(
        initialValue = 0.2f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(600, delayMillis = 180), RepeatMode.Reverse),
        label = "dot2",
    )
    val dot3 by transition.animateFloat(
        initialValue = 0.2f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(600, delayMillis = 360), RepeatMode.Reverse),
        label = "dot3",
    )

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Loading",
            fontFamily = theme.font,
            fontSize = theme.subSize,
            color = theme.subText,
        )
        Text(
            text = ".",
            fontFamily = theme.font,
            fontSize = theme.subSize,
            color = theme.subText,
            modifier = Modifier.graphicsLayer { alpha = dot1 },
        )
        Text(
            text = ".",
            fontFamily = theme.font,
            fontSize = theme.subSize,
            color = theme.subText,
            modifier = Modifier.graphicsLayer { alpha = dot2 },
        )
        Text(
            text = ".",
            fontFamily = theme.font,
            fontSize = theme.subSize,
            color = theme.subText,
            modifier = Modifier.graphicsLayer { alpha = dot3 },
        )
    }
}

@Composable
private fun FastScrollLetterOverlay(
    theme: PodLcdTheme,
    letter: Char,
) {
    val corner = if (theme.mono) 4.dp else 14.dp
    val bgColor = if (theme.mono) theme.text else Color(0xFF282830).copy(alpha = 0.78f)
    val fgColor = if (theme.mono) theme.background else Color.White
    val fontSize = if (theme.mono) 64.sp else 52.sp

    Box(
        modifier = Modifier
            .size(84.dp)
            .clip(RoundedCornerShape(corner))
            .background(bgColor),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = letter.toString(),
            fontFamily = theme.font,
            fontSize = fontSize,
            fontWeight = if (theme.mono) FontWeight.Normal else FontWeight.Bold,
            color = fgColor,
        )
    }
}

/** Main menu: in COLOUR the list takes the left 55% and the right side shows [coverUrl] (slow pan), like the mockup; in MONO a plain list. */
@Composable
fun PodMainMenu(
    theme: PodLcdTheme,
    rows: List<PodRow>,
    frame: PodFrame,
    coverUrl: String?,
    coverCaption: String?,
    onVisibleRows: (Int) -> Unit,
    onTap: (Int) -> Unit,
    onScrollRows: (Int) -> Unit,
) {
    if (theme.mono) {
        PodList(
            theme = theme,
            rows = rows,
            frame = frame,
            loading = false,
            emptyText = "",
            letter = null,
            onVisibleRows = onVisibleRows,
            onTap = onTap,
            onLongPress = {},
            onScrollRows = onScrollRows,
            modifier = Modifier.fillMaxSize(),
        )
    } else {
        Row(modifier = Modifier.fillMaxSize()) {
            PodList(
                theme = theme,
                rows = rows,
                frame = frame,
                loading = false,
                emptyText = "",
                letter = null,
                onVisibleRows = onVisibleRows,
                onTap = onTap,
                onLongPress = {},
                onScrollRows = onScrollRows,
                modifier = Modifier
                    .weight(0.55f)
                    .fillMaxHeight(),
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(Color(0xFFD0D4DA)),
            )
            Box(
                modifier = Modifier
                    .weight(0.45f)
                    .fillMaxHeight()
                    .clipToBounds()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFFE6E9EE), Color(0xFFD4D8E0)),
                        ),
                    ),
            ) {
                if (coverUrl != null) {
                    val pan = rememberInfiniteTransition(label = "mainCoverPan")
                    val panX by pan.animateFloat(
                        initialValue = -0.06f,
                        targetValue = 0.06f,
                        animationSpec = infiniteRepeatable(tween(11_000), RepeatMode.Reverse),
                        label = "panX",
                    )
                    val panY by pan.animateFloat(
                        initialValue = -0.04f,
                        targetValue = 0.04f,
                        animationSpec = infiniteRepeatable(tween(14_000), RepeatMode.Reverse),
                        label = "panY",
                    )
                    AsyncImage(
                        model = coverUrl,
                        contentDescription = coverCaption,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = 1.15f
                                scaleY = 1.15f
                                translationX = size.width * panX
                                translationY = size.height * panY
                            },
                    )
                    if (!coverCaption.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.60f)),
                                    ),
                                )
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = coverCaption,
                                fontFamily = theme.font,
                                fontSize = 10.sp,
                                color = Color.White,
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
