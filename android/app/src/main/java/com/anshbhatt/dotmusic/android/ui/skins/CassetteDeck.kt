package com.anshbhatt.dotmusic.android.ui.skins

import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.anshbhatt.dotmusic.android.data.lyrics.Lyrics
import com.anshbhatt.dotmusic.android.data.lyrics.LyricsParse
import com.anshbhatt.dotmusic.android.data.lyrics.RowKind
import com.anshbhatt.dotmusic.android.data.lyrics.SyncType
import com.anshbhatt.dotmusic.android.ui.BarlowCondensed
import com.anshbhatt.dotmusic.android.ui.LoadState
import com.anshbhatt.dotmusic.android.ui.ShareTechMono
import com.anshbhatt.dotmusic.android.ui.SpaceGrotesk
import com.anshbhatt.dotmusic.android.ui.kinetic.LyricScript
import com.anshbhatt.dotmusic.android.ui.kinetic.Script
import com.anshbhatt.dotmusic.android.ui.kinetic.lyricFont
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private val PhosphorAmber = Color(0xFFFFB648)
private val SilkScreenColor = Color(0xFFD9D4C7).copy(alpha = 0.78f)
private val RubberSymbolColor = Color(0xFFD0D0D4).copy(alpha = 0.90f)
private val AmberGlowShadow = Shadow(Color(0xFFFFB648).copy(alpha = 0.55f), Offset.Zero, 14f)
private val DeckShape = RoundedCornerShape(22.dp)
private val WellShape = RoundedCornerShape(16.dp)
private val ScreenShape = RoundedCornerShape(16.dp)

/** Makes a box read as cut into the metal: a dark lip above, a light lip below, and inner shadows inside (top strongest). */
private fun Modifier.recessed(shape: Shape, depth: Dp, radius: Dp): Modifier = this
    .drawBehind {
        // outer lips (drawn just outside the box edge)
        val r = radius.toPx()
        drawRoundRect(color = Color.Black.copy(alpha = 0.55f), topLeft = Offset(0f, -1.5.dp.toPx()), size = size, cornerRadius = CornerRadius(r, r), style = Stroke(1.5.dp.toPx()))
        drawRoundRect(color = Color.White.copy(alpha = 0.22f), topLeft = Offset(0f, 1.5.dp.toPx()), size = size, cornerRadius = CornerRadius(r, r), style = Stroke(1.dp.toPx()))
    }
    .clip(shape)
    .drawWithContent {
        drawContent()
        val d = depth.toPx()
        // top
        drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent), startY = 0f, endY = d), size = Size(size.width, d))
        // bottom (light bounce, weaker)
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.35f)), startY = size.height - d * 0.6f, endY = size.height), topLeft = Offset(0f, size.height - d * 0.6f), size = Size(size.width, d * 0.6f))
        // left / right
        drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent), startX = 0f, endX = d * 0.8f), size = Size(d * 0.8f, size.height))
        drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.5f)), startX = size.width - d * 0.8f, endX = size.width), topLeft = Offset(size.width - d * 0.8f, 0f), size = Size(d * 0.8f, size.height))
    }

@Composable
fun CassetteDeck(
    title: String,
    artist: String,
    imageUrl: String?,
    songId: String,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onDismiss: () -> Unit,
    onMore: () -> Unit,
    onLyrics: () -> Unit,
    lyricsState: LoadState<Lyrics>?,
    lyricsOffset: Double,
    onDevices: () -> Unit,
    onQueue: () -> Unit,
    deviceLabel: String,
    queueCount: Int,
    liked: Boolean?,
    onToggleLike: () -> Unit,
    modifier: Modifier = Modifier,
    dragModifier: Modifier = Modifier,
) {
    var showLyrics by rememberSaveable { mutableStateOf(false) }

    // Door + tape swap state when songId changes
    var lastSongId by remember { mutableStateOf(songId) }
    var shownTitle by remember { mutableStateOf(title) }
    var shownArtist by remember { mutableStateOf(artist) }
    var shownImageUrl by remember { mutableStateOf(imageUrl) }
    var doorOpen by remember { mutableStateOf(false) }

    val doorAngle = remember { Animatable(0f) }
    val tapeOffsetY = remember { Animatable(0f) }

    // Keep metadata fresh when songId has not changed
    LaunchedEffect(songId, title, artist, imageUrl) {
        if (songId == lastSongId && !doorOpen) {
            shownTitle = title
            shownArtist = artist
            shownImageUrl = imageUrl
        }
    }

    LaunchedEffect(songId) {
        if (songId == lastSongId) return@LaunchedEffect
        lastSongId = songId
        doorOpen = true
        val openDoorJob = launch {
            doorAngle.animateTo(
                targetValue = -32f,
                animationSpec = spring(stiffness = 420f, dampingRatio = 0.82f),
            )
        }
        tapeOffsetY.animateTo(
            targetValue = 1.05f,
            animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        )
        openDoorJob.join()

        shownTitle = title
        shownArtist = artist
        shownImageUrl = imageUrl

        tapeOffsetY.snapTo(-0.95f)
        tapeOffsetY.animateTo(
            targetValue = 0f,
            animationSpec = spring(stiffness = 320f, dampingRatio = 0.78f),
        )
        doorAngle.animateTo(
            targetValue = 0f,
            animationSpec = spring(stiffness = 420f, dampingRatio = 0.82f),
        )
        doorOpen = false
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize(),
    ) {
        val landscape = maxWidth > maxHeight

        // Brushed-metal charcoal deck body
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF323238),
                            Color(0xFF232328),
                            Color(0xFF17171B),
                        ),
                    ),
                )
                .drawBehind {
                    // Stronger brushed-metal texture: horizontal lines, 1px every 1.5dp, alternating white 3.5% / black 3%
                    val stepPx = 1.5.dp.toPx()
                    val strokePx = 1f
                    var y = 0f
                    var rowIdx = 0
                    val whiteLine = Color.White.copy(alpha = 0.035f)
                    val blackLine = Color.Black.copy(alpha = 0.03f)
                    while (y < size.height) {
                        drawLine(
                            color = if (rowIdx % 2 == 0) whiteLine else blackLine,
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = strokePx,
                        )
                        y += stepPx
                        rowIdx++
                    }
                    // 1dp light top rim
                    drawLine(
                        color = Color.White.copy(alpha = 0.16f),
                        start = Offset(0f, 0.5.dp.toPx()),
                        end = Offset(size.width, 0.5.dp.toPx()),
                        strokeWidth = 1.dp.toPx(),
                    )
                    // Inner shadow at the bottom
                    val shadowH = 18.dp.toPx().coerceAtMost(size.height * 0.25f)
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.42f)),
                            startY = size.height - shadowH,
                            endY = size.height,
                        ),
                        topLeft = Offset(0f, size.height - shadowH),
                        size = Size(size.width, shadowH),
                    )
                    // Soft edge vignette so the faceplate reads curved
                    val edgeW = 24.dp.toPx().coerceAtMost(size.width * 0.25f)
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Black.copy(alpha = 0.28f), Color.Transparent),
                            startX = 0f,
                            endX = edgeW,
                        ),
                        size = Size(edgeW, size.height),
                    )
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.28f)),
                            startX = size.width - edgeW,
                            endX = size.width,
                        ),
                        topLeft = Offset(size.width - edgeW, 0f),
                        size = Size(edgeW, size.height),
                    )
                    val topVigH = 16.dp.toPx().coerceAtMost(size.height * 0.25f)
                    val topRimOffset = 1.dp.toPx()
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Black.copy(alpha = 0.22f), Color.Transparent),
                            startY = topRimOffset,
                            endY = topRimOffset + topVigH,
                        ),
                        topLeft = Offset(0f, topRimOffset),
                        size = Size(size.width, topVigH),
                    )
                },
        ) {
            if (landscape) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .systemBarsPadding()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1.15f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        DeckTopStrip(
                            isPlaying = isPlaying,
                            onDismiss = onDismiss,
                            onMore = onMore,
                            modifier = dragModifier,
                        )

                        TapeWell(
                            title = shownTitle,
                            artist = shownArtist,
                            imageUrl = shownImageUrl,
                            isPlaying = isPlaying && !doorOpen,
                            positionMs = positionMs,
                            durationMs = durationMs,
                            doorAngle = doorAngle,
                            tapeOffsetY = tapeOffsetY,
                            onSwipeNext = onNext,
                            onSwipePrevious = onPrevious,
                            landscape = true,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PhosphorScreen(
                            title = title,
                            artist = artist,
                            isPlaying = isPlaying,
                            positionMs = positionMs,
                            durationMs = durationMs,
                            showLyrics = showLyrics,
                            lyricsState = lyricsState,
                            lyricsOffset = lyricsOffset,
                            onSeek = onSeek,
                            modifier = Modifier.weight(1f),
                        )

                        PanelSeam()

                        DeckFunctionRow(
                            deviceLabel = deviceLabel,
                            queueCount = queueCount,
                            liked = liked,
                            showLyrics = showLyrics,
                            onLyrics = { showLyrics = !showLyrics },
                            onDevices = onDevices,
                            onQueue = onQueue,
                            onToggleLike = onToggleLike,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TapeCounter(positionMs = positionMs)
                        }

                        DeckKeysRow(
                            isPlaying = isPlaying,
                            onTogglePlay = onTogglePlay,
                            onPrevious = onPrevious,
                            onNext = onNext,
                            onEject = onQueue,
                            keyHeight = 58.dp,
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .systemBarsPadding()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    DeckTopStrip(
                        isPlaying = isPlaying,
                        onDismiss = onDismiss,
                        onMore = onMore,
                        modifier = dragModifier,
                    )

                    TapeWell(
                        title = shownTitle,
                        artist = shownArtist,
                        imageUrl = shownImageUrl,
                        isPlaying = isPlaying && !doorOpen,
                        positionMs = positionMs,
                        durationMs = durationMs,
                        doorAngle = doorAngle,
                        tapeOffsetY = tapeOffsetY,
                        onSwipeNext = onNext,
                        onSwipePrevious = onPrevious,
                        landscape = false,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    PhosphorScreen(
                        title = title,
                        artist = artist,
                        isPlaying = isPlaying,
                        positionMs = positionMs,
                        durationMs = durationMs,
                        showLyrics = showLyrics,
                        lyricsState = lyricsState,
                        lyricsOffset = lyricsOffset,
                        onSeek = onSeek,
                        modifier = Modifier.weight(1f),
                    )

                    PanelSeam()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DeckFunctionRow(
                            deviceLabel = deviceLabel,
                            queueCount = queueCount,
                            liked = liked,
                            showLyrics = showLyrics,
                            onLyrics = { showLyrics = !showLyrics },
                            onDevices = onDevices,
                            onQueue = onQueue,
                            onToggleLike = onToggleLike,
                            modifier = Modifier.weight(1f),
                        )
                        TapeCounter(positionMs = positionMs)
                    }

                    DeckKeysRow(
                        isPlaying = isPlaying,
                        onTogglePlay = onTogglePlay,
                        onPrevious = onPrevious,
                        onNext = onNext,
                        onEject = onQueue,
                        keyHeight = 72.dp,
                    )
                }
            }
        }
    }
}

private enum class RubberSymbol {
    CHEVRON_DOWN,
    MORE_DOTS,
    LYRICS,
    OUTPUT,
    QUEUE,
    HEART,
}

@Composable
private fun SilkScreenLabel(
    text: String,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 10.sp,
) {
    Text(
        text = text.uppercase(),
        fontFamily = BarlowCondensed,
        fontSize = fontSize,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.14.em,
        color = SilkScreenColor,
        style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 1f), 0f)),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
private fun PanelSeam() {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(2.dp),
    ) {
        drawLine(
            color = Color.Black.copy(alpha = 0.50f),
            start = Offset(0f, 0.5f),
            end = Offset(size.width, 0.5f),
            strokeWidth = 1f,
        )
        drawLine(
            color = Color.White.copy(alpha = 0.06f),
            start = Offset(0f, 1.5f),
            end = Offset(size.width, 1.5f),
            strokeWidth = 1f,
        )
    }
}

private fun DrawScope.drawPhillipsScrew(center: Offset, radius: Float) {
    drawCircle(
        color = Color(0xFF070709),
        radius = radius + 0.8f,
        center = center,
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFF424248), Color(0xFF1A1A1E)),
            center = Offset(center.x - radius * 0.35f, center.y - radius * 0.35f),
            radius = radius * 1.4f,
        ),
        radius = radius,
        center = center,
    )
    val slot = radius * 0.56f
    val slotColor = Color(0xFF0A0A0C)
    drawLine(
        color = slotColor,
        start = Offset(center.x - slot, center.y - slot),
        end = Offset(center.x + slot, center.y + slot),
        strokeWidth = 1.2.dp.toPx(),
        cap = StrokeCap.Round,
    )
    drawLine(
        color = slotColor,
        start = Offset(center.x + slot, center.y - slot),
        end = Offset(center.x - slot, center.y + slot),
        strokeWidth = 1.2.dp.toPx(),
        cap = StrokeCap.Round,
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.28f),
        radius = radius * 0.22f,
        center = Offset(center.x - radius * 0.38f, center.y - radius * 0.38f),
    )
}

private fun DrawScope.drawStatusLed(
    center: Offset,
    ledRadius: Float,
    glow: Float,
    amber: Boolean = false,
) {
    if (glow > 0.01f) {
        val bloomR = ledRadius * 3f
        val bloomColor = if (amber) PhosphorAmber else Color(0xFFFF3B30)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    bloomColor.copy(alpha = 0.45f * glow),
                    Color.Transparent,
                ),
                center = center,
                radius = bloomR,
            ),
            radius = bloomR,
            center = center,
        )
    }
    // Dark socket ring
    drawCircle(
        color = Color(0xFF070709),
        radius = ledRadius + 1.dp.toPx(),
        center = center,
    )
    // Dome radial gradient (off = dark maroon/amber-brown, on = glowing red/amber)
    val offInner = if (amber) Color(0xFF4A2E08) else Color(0xFF5C1514)
    val offOuter = if (amber) Color(0xFF221504) else Color(0xFF280908)
    val onInner = if (amber) Color(0xFFFFD896) else Color(0xFFFF6860)
    val onMid = if (amber) PhosphorAmber else Color(0xFFE5251E)
    val onOuter = if (amber) Color(0xFF8C540A) else Color(0xFF7A0D0A)
    val c0 = lerp(offInner, onInner, glow)
    val c1 = lerp(offInner, onMid, glow)
    val c2 = lerp(offOuter, onOuter, glow)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(c0, c1, c2),
            center = Offset(center.x - ledRadius * 0.28f, center.y - ledRadius * 0.28f),
            radius = ledRadius * 1.35f,
        ),
        radius = ledRadius,
        center = center,
    )
    // White specular dot at top-left
    drawCircle(
        color = Color.White.copy(alpha = 0.72f),
        radius = ledRadius * 0.24f,
        center = Offset(center.x - ledRadius * 0.36f, center.y - ledRadius * 0.36f),
    )
}

private fun DrawScope.rubberSymbol(
    path: Path,
    stroke: Stroke? = null,
) {
    if (stroke != null) {
        translate(top = -1f) {
            drawPath(path = path, color = Color.Black.copy(alpha = 0.75f), style = stroke)
        }
        drawPath(path = path, color = RubberSymbolColor, style = stroke)
    } else {
        translate(top = -1f) {
            drawPath(path = path, color = Color.Black.copy(alpha = 0.75f))
        }
        drawPath(path = path, color = RubberSymbolColor)
    }
}

private fun buildRubberSymbolPath(
    path: Path,
    symbol: RubberSymbol,
    cx: Float,
    cy: Float,
    boxSize: Float,
) {
    path.reset()
    val half = boxSize / 2f
    when (symbol) {
        RubberSymbol.CHEVRON_DOWN -> {
            path.moveTo(cx - half * 0.62f, cy - half * 0.26f)
            path.lineTo(cx, cy + half * 0.34f)
            path.lineTo(cx + half * 0.62f, cy - half * 0.26f)
        }
        RubberSymbol.MORE_DOTS -> {
            val r = boxSize * 0.11f
            val dx = boxSize * 0.32f
            for (i in -1..1) {
                val x = cx + i * dx
                path.addOval(Rect(x - r, cy - r, x + r, cy + r))
            }
        }
        RubberSymbol.LYRICS -> {
            val barH = boxSize * 0.14f
            val cr = CornerRadius(barH / 2f, barH / 2f)
            val left = cx - half * 0.78f
            val fullW = boxSize * 0.78f
            val midW = boxSize * 0.52f
            path.addRoundRect(RoundRect(Rect(left, cy - half * 0.56f, left + fullW, cy - half * 0.56f + barH), cr))
            path.addRoundRect(RoundRect(Rect(left, cy - barH / 2f, left + midW, cy + barH / 2f), cr))
            path.addRoundRect(RoundRect(Rect(left, cy + half * 0.56f - barH, left + fullW, cy + half * 0.56f), cr))
        }
        RubberSymbol.OUTPUT -> {
            // Headphones outline: top headband arc + two ear-cups
            val bandR = half * 0.72f
            path.addArc(
                oval = Rect(cx - bandR, cy - bandR * 0.95f, cx + bandR, cy + bandR * 1.05f),
                startAngleDegrees = 180f,
                sweepAngleDegrees = 180f,
            )
            val cupW = boxSize * 0.24f
            val cupH = boxSize * 0.42f
            val cupTop = cy + half * 0.04f
            val cupCr = CornerRadius(cupW * 0.45f, cupW * 0.45f)
            path.addRoundRect(RoundRect(Rect(cx - bandR - cupW * 0.25f, cupTop, cx - bandR + cupW * 0.75f, cupTop + cupH), cupCr))
            path.addRoundRect(RoundRect(Rect(cx + bandR - cupW * 0.75f, cupTop, cx + bandR + cupW * 0.25f, cupTop + cupH), cupCr))
        }
        RubberSymbol.QUEUE -> {
            // Three lines with a music note on the right
            val barH = boxSize * 0.13f
            val cr = CornerRadius(barH / 2f, barH / 2f)
            val left = cx - half * 0.80f
            val longW = boxSize * 0.72f
            val shortW = boxSize * 0.44f
            path.addRoundRect(RoundRect(Rect(left, cy - half * 0.58f, left + longW, cy - half * 0.58f + barH), cr))
            path.addRoundRect(RoundRect(Rect(left, cy - barH / 2f, left + shortW, cy + barH / 2f), cr))
            path.addRoundRect(RoundRect(Rect(left, cy + half * 0.58f - barH, left + shortW, cy + half * 0.58f), cr))
            // Music note on bottom-right
            val noteX = cx + half * 0.42f
            val noteY = cy + half * 0.46f
            val noteRx = boxSize * 0.14f
            val noteRy = boxSize * 0.10f
            path.addOval(Rect(noteX - noteRx, noteY - noteRy, noteX + noteRx, noteY + noteRy))
            val stemX = noteX + noteRx * 0.65f
            val stemW = boxSize * 0.08f
            val stemTop = cy - half * 0.26f
            path.addRect(Rect(stemX - stemW, stemTop, stemX, noteY))
            // Flag
            path.moveTo(stemX, stemTop)
            path.lineTo(stemX + boxSize * 0.22f, stemTop + boxSize * 0.14f)
            path.lineTo(stemX + boxSize * 0.22f, stemTop + boxSize * 0.26f)
            path.lineTo(stemX, stemTop + boxSize * 0.12f)
            path.close()
        }
        RubberSymbol.HEART -> {
            val w = half * 0.84f
            val topY = cy - half * 0.24f
            val bottomY = cy + half * 0.74f
            path.moveTo(cx, bottomY)
            path.cubicTo(
                cx - w * 1.15f, cy + half * 0.16f,
                cx - w * 1.05f, cy - half * 0.78f,
                cx, topY,
            )
            path.cubicTo(
                cx + w * 1.05f, cy - half * 0.78f,
                cx + w * 1.15f, cy + half * 0.16f,
                cx, bottomY,
            )
            path.close()
        }
    }
}

@Composable
private fun DeckRoundButton(
    symbol: RubberSymbol,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val currentOnClick by rememberUpdatedState(onClick)
    var pressed by remember { mutableStateOf(false) }
    val pressFraction by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 1200f),
        label = "roundButtonPress",
    )
    var cachedSize by remember { mutableStateOf(Size.Zero) }
    val symbolPath = remember { Path() }

    // 2.dp dark socket ring of Color(0xFF060607)
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(Color(0xFF060607))
            .padding(2.dp)
            .semantics { this.contentDescription = contentDescription }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        pressed = true
                        tryAwaitRelease()
                        pressed = false
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    },
                    onTap = { currentOnClick() },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val s = 1f - 0.04f * pressFraction
                    scaleX = s
                    scaleY = s
                },
        ) {
            if (size != cachedSize) {
                cachedSize = size
                buildRubberSymbolPath(symbolPath, symbol, size.width / 2f, size.height / 2f, size.minDimension * 0.56f)
            }
            val r = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            val darken = 0.15f * pressFraction
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        lerp(Color(0xFF3A3A3E), Color.Black, darken),
                        lerp(Color(0xFF17171A), Color.Black, darken),
                    ),
                    center = Offset(size.width * 0.28f, size.height * 0.28f),
                    radius = size.maxDimension * 0.95f,
                ),
                radius = r,
                center = center,
            )
            // Light rim + top highlight
            drawCircle(
                color = Color.White.copy(alpha = 0.16f),
                radius = r - 0.5f,
                center = center,
                style = Stroke(width = 1.dp.toPx()),
            )
            drawArc(
                color = Color.White.copy(alpha = 0.24f),
                startAngle = 205f,
                sweepAngle = 130f,
                useCenter = false,
                topLeft = Offset(1f, 1f),
                size = Size(size.width - 2f, size.height - 2f),
                style = Stroke(width = 1f),
            )
            val stroke = if (symbol == RubberSymbol.CHEVRON_DOWN) {
                Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            } else {
                null
            }
            rubberSymbol(symbolPath, stroke)
        }
    }
}

@Composable
private fun DeckTopStrip(
    isPlaying: Boolean,
    onDismiss: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ledGlow by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = tween(durationMillis = 250),
        label = "powerLedGlow",
    )

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DeckRoundButton(
            symbol = RubberSymbol.CHEVRON_DOWN,
            contentDescription = "Close",
            onClick = onDismiss,
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFFE9E9EA),
                                Color(0xFFA9A9AD),
                                Color(0xFFD4D4D6),
                            ),
                        ),
                    )
                    .border(1.dp, Color(0xFF1B1B1D), RoundedCornerShape(4.dp))
                    .padding(horizontal = 7.dp, vertical = 1.5.dp),
            ) {
                Text(
                    text = "dot(.)",
                    fontFamily = SpaceGrotesk,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF1B1B1D),
                    style = TextStyle(shadow = Shadow(Color.White.copy(alpha = 0.5f), Offset(0f, 1f), 0f)),
                    maxLines = 1,
                )
            }
            SilkScreenLabel(
                text = "STEREO CASSETTE DECK",
                fontSize = 9.sp,
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Canvas(modifier = Modifier.size(12.dp)) {
                drawStatusLed(
                    center = Offset(size.width / 2f, size.height / 2f),
                    ledRadius = 3.2.dp.toPx(),
                    glow = ledGlow,
                )
            }
            SilkScreenLabel(
                text = "POWER",
                fontSize = 9.sp,
            )
        }

        DeckRoundButton(
            symbol = RubberSymbol.MORE_DOTS,
            contentDescription = "More",
            onClick = onMore,
        )
    }
}

@Composable
private fun TapeWell(
    title: String,
    artist: String,
    imageUrl: String?,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    doorAngle: Animatable<Float, *>,
    tapeOffsetY: Animatable<Float, *>,
    onSwipeNext: () -> Unit,
    onSwipePrevious: () -> Unit,
    landscape: Boolean,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density

    BoxWithConstraints(modifier = modifier) {
        val tapeWidth = if (landscape) {
            min(
                (maxWidth - 24.dp).coerceAtLeast(0.dp),
                (maxHeight - 24.dp).coerceAtLeast(0.dp) * 1.58f,
            )
        } else {
            (maxWidth - 24.dp).coerceAtLeast(0.dp)
        }
        val wellHeight = tapeWidth / 1.58f + 24.dp

        Box(
            modifier = (if (landscape) Modifier.fillMaxSize() else Modifier.fillMaxWidth().height(wellHeight))
                .recessed(WellShape, depth = 22.dp, radius = 16.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0xFF101013), Color(0xFF1B1B20)),
                    ),
                )
                .border(1.dp, Color.White.copy(alpha = 0.08f), WellShape),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp)
                    .clipToBounds(),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(tapeWidth)
                        .drawBehind {
                            val offsetY = 6.dp.toPx()
                            for (i in 1..4) {
                                val expand = (i * 3).dp.toPx()
                                val r = (10 + i * 3).dp.toPx()
                                val alpha = when (i) {
                                    1 -> 0.16f
                                    2 -> 0.11f
                                    3 -> 0.07f
                                    else -> 0.04f
                                }
                                drawRoundRect(
                                    color = Color.Black.copy(alpha = alpha),
                                    topLeft = Offset(-expand, offsetY - expand),
                                    size = Size(size.width + expand * 2f, size.height + expand * 2f),
                                    cornerRadius = CornerRadius(r, r),
                                )
                            }
                        }
                        .graphicsLayer {
                            val y = tapeOffsetY.value
                            translationY = y * size.height
                            alpha = (1f - abs(y) * 0.5f).coerceIn(0f, 1f)
                        },
                ) {
                    CassetteTape(
                        title = title,
                        artist = artist,
                        imageUrl = imageUrl,
                        isPlaying = isPlaying,
                        positionMs = positionMs,
                        durationMs = durationMs,
                        onSwipeNext = onSwipeNext,
                        onSwipePrevious = onSwipePrevious,
                    )
                }
            }

            // Smoked-glass door with diagonal glare (non-interactive overlay)
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        rotationX = doorAngle.value
                        transformOrigin = TransformOrigin(0.5f, 1f)
                        cameraDistance = 12f * density
                    }
                    .clip(WellShape)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0x38201E24),
                                Color(0x28141218),
                                Color(0x341C1A20),
                            ),
                        ),
                    )
                    .border(5.dp, Color(0xF01E1E22), WellShape)
                    .drawBehind {
                        // Diagonal glare stripes
                        drawRect(
                            brush = Brush.linearGradient(
                                colorStops = arrayOf(
                                    0.00f to Color.Transparent,
                                    0.18f to Color.Transparent,
                                    0.24f to Color.White.copy(alpha = 0.12f),
                                    0.31f to Color.Transparent,
                                    0.62f to Color.Transparent,
                                    0.66f to Color.White.copy(alpha = 0.05f),
                                    0.70f to Color.Transparent,
                                    1.00f to Color.Transparent,
                                ),
                                start = Offset.Zero,
                                end = Offset(size.width, size.height * 0.75f),
                            ),
                        )
                        // Highlight line along the inside of the top frame edge
                        drawLine(
                            color = Color.White.copy(alpha = 0.10f),
                            start = Offset(8.dp.toPx(), 5.5.dp.toPx()),
                            end = Offset(size.width - 8.dp.toPx(), 5.5.dp.toPx()),
                            strokeWidth = 1.dp.toPx(),
                        )
                        // Subtle top inner glass highlight
                        drawLine(
                            color = Color.White.copy(alpha = 0.12f),
                            start = Offset(2.dp.toPx(), 2.dp.toPx()),
                            end = Offset(size.width - 2.dp.toPx(), 2.dp.toPx()),
                            strokeWidth = 1.dp.toPx(),
                        )
                    },
            )
        }
    }
}

@Composable
private fun PhosphorScreen(
    title: String,
    artist: String,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    showLyrics: Boolean,
    lyricsState: LoadState<Lyrics>?,
    lyricsOffset: Double,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .recessed(ScreenShape, depth = 18.dp, radius = 16.dp)
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF1D140B),
                        Color(0xFF0B0806),
                        Color(0xFF050403),
                    ),
                ),
            )
            .border(2.dp, Color(0xFF0A0A0C), ScreenShape),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = if (isPlaying) "PLAYING" else "PAUSED",
                fontFamily = ShareTechMono,
                fontSize = 11.sp,
                letterSpacing = 1.8.sp,
                color = PhosphorAmber.copy(alpha = 0.80f),
                style = TextStyle(shadow = AmberGlowShadow),
            )
            Text(
                text = title,
                fontFamily = ShareTechMono,
                fontSize = 24.sp,
                color = PhosphorAmber,
                style = TextStyle(shadow = AmberGlowShadow),
                maxLines = 1,
                modifier = Modifier
                    .fillMaxWidth()
                    .basicMarquee(),
            )
            Text(
                text = artist,
                fontFamily = ShareTechMono,
                fontSize = 13.sp,
                color = PhosphorAmber.copy(alpha = 0.78f),
                style = TextStyle(shadow = AmberGlowShadow),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val middleModifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .heightIn(min = 40.dp)
                .padding(vertical = 4.dp)
            Crossfade(
                targetState = showLyrics,
                animationSpec = tween(220),
                modifier = middleModifier,
                label = "screenMode",
            ) { lyricsMode ->
                if (lyricsMode) {
                    DeckLyrics(
                        lyricsState = lyricsState,
                        positionMs = positionMs,
                        lyricsOffset = lyricsOffset,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    StereoVuMeter(
                        isPlaying = isPlaying,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            ScreenSeek(
                positionMs = positionMs,
                durationMs = durationMs,
                onSeek = onSeek,
            )
        }

        // Scanlines + curved-glass vignette + inner bezel shadow + top-left glass reflection
        Canvas(modifier = Modifier.matchParentSize()) {
            val stepPx = 3.dp.toPx()
            val scanColor = Color.Black.copy(alpha = 0.18f)
            var y = 0f
            while (y < size.height) {
                drawLine(
                    color = scanColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1f,
                )
                y += stepPx
            }
            // Inner shadow around the 2.dp dark bezel
            val edgeShadow = 6.dp.toPx()
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent),
                    startY = 0f,
                    endY = edgeShadow,
                ),
                size = Size(size.width, edgeShadow),
            )
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)),
                    startY = size.height - edgeShadow,
                    endY = size.height,
                ),
                topLeft = Offset(0f, size.height - edgeShadow),
                size = Size(size.width, edgeShadow),
            )
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent),
                    startX = 0f,
                    endX = edgeShadow,
                ),
                size = Size(edgeShadow, size.height),
            )
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f)),
                    startX = size.width - edgeShadow,
                    endX = size.width,
                ),
                topLeft = Offset(size.width - edgeShadow, 0f),
                size = Size(edgeShadow, size.height),
            )
            // Curved-glass vignette
            drawRect(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to Color.Transparent,
                        0.58f to Color.Transparent,
                        1.0f to Color.Black.copy(alpha = 0.52f),
                    ),
                    center = Offset(size.width / 2f, size.height / 2f),
                    radius = size.maxDimension * 0.72f,
                ),
            )
            // Diagonal white glass reflection band across the top-left
            drawRect(
                brush = Brush.linearGradient(
                    colorStops = arrayOf(
                        0.00f to Color.White.copy(alpha = 0.08f),
                        0.32f to Color.White.copy(alpha = 0.05f),
                        0.48f to Color.Transparent,
                        1.00f to Color.Transparent,
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width * 0.72f, size.height * 0.72f),
                ),
            )
        }
        Box(
            Modifier
                .matchParentSize()
                .border(6.dp, Color(0xFF1B1B1F), ScreenShape)
                .padding(6.dp)
                .border(1.dp, Color(0xFF4A4A50), RoundedCornerShape(11.dp)),
        )
    }
}

@Composable
private fun DeckLyrics(
    lyricsState: LoadState<Lyrics>?,
    positionMs: Long,
    lyricsOffset: Double,
    modifier: Modifier = Modifier,
) {
    val lyrics = (lyricsState as? LoadState.Ready<Lyrics>)?.value
    when {
        lyricsState == null || lyricsState is LoadState.Loading -> {
            var cursorVisible by remember { mutableStateOf(true) }
            LaunchedEffect(Unit) {
                while (true) {
                    delay(500)
                    cursorVisible = !cursorVisible
                }
            }
            Box(
                modifier = modifier,
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = buildAnnotatedString {
                        append("SEARCHING LYRICS…")
                        withStyle(SpanStyle(color = PhosphorAmber.copy(alpha = if (cursorVisible) 1f else 0f))) {
                            append("_")
                        }
                    },
                    fontFamily = ShareTechMono,
                    fontSize = 13.sp,
                    color = PhosphorAmber,
                    style = TextStyle(shadow = AmberGlowShadow),
                    textAlign = TextAlign.Center,
                )
            }
        }
        lyricsState is LoadState.Failed || lyrics == null || lyrics.lines.isEmpty() -> {
            Box(
                modifier = modifier,
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "NO LYRICS FOR THIS TAPE",
                    fontFamily = ShareTechMono,
                    fontSize = 13.sp,
                    color = PhosphorAmber.copy(alpha = 0.78f),
                    style = TextStyle(shadow = AmberGlowShadow),
                    textAlign = TextAlign.Center,
                )
            }
        }
        lyrics.syncType == SyncType.NONE -> {
            val plainText = remember(lyrics) {
                lyrics.lines.joinToString("\n") { it.text }
            }
            Box(
                modifier = modifier
                    .clipToBounds()
                    .verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.TopStart,
            ) {
                Text(
                    text = plainText,
                    fontFamily = deckLyricFont(plainText),
                    fontSize = 14.sp,
                    lineHeight = 1.45.em,
                    color = PhosphorAmber,
                    style = TextStyle(shadow = AmberGlowShadow),
                )
            }
        }
        else -> {
            val rows = remember(lyrics) { LyricsParse.buildRows(lyrics) }
            if (rows.isEmpty()) {
                Box(
                    modifier = modifier,
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "NO LYRICS FOR THIS TAPE",
                        fontFamily = ShareTechMono,
                        fontSize = 13.sp,
                        color = PhosphorAmber.copy(alpha = 0.78f),
                        style = TextStyle(shadow = AmberGlowShadow),
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                val active = LyricsParse.activeRowIndex(rows, positionMs / 1000.0 + lyricsOffset)
                val pulseTransition = rememberInfiniteTransition(label = "interludePulse")
                val interludeAlpha by pulseTransition.animateFloat(
                    initialValue = 0.5f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(900),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "interludeAlpha",
                )

                Box(
                    modifier = modifier.clipToBounds(),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    AnimatedContent(
                        targetState = active,
                        transitionSpec = {
                            (slideInVertically { it / 3 } + fadeIn(tween(200))) togetherWith
                                (slideOutVertically { -it / 3 } + fadeOut(tween(160)))
                        },
                        label = "deckLyricsActive",
                    ) { idx ->
                        val prevRow = rows.getOrNull(idx - 1)
                        val curRow = rows.getOrNull(idx)
                        val nextRow = rows.getOrNull(idx + 1)
                        val prevText = prevRow?.line?.text.orEmpty()
                        val nextText = nextRow?.line?.text.orEmpty()

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                        ) {
                            if (prevText.isNotEmpty()) {
                                Text(
                                    text = prevText,
                                    fontFamily = deckLyricFont(prevText),
                                    fontSize = 13.sp,
                                    color = PhosphorAmber.copy(alpha = 0.30f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (curRow?.kind == RowKind.INTERLUDE || curRow?.line == null) {
                                Text(
                                    text = "♪ ♪ ♪",
                                    fontFamily = ShareTechMono,
                                    fontSize = 19.sp,
                                    color = PhosphorAmber.copy(alpha = interludeAlpha),
                                    style = TextStyle(shadow = AmberGlowShadow),
                                    maxLines = 1,
                                )
                            } else {
                                val curText = curRow.line.text
                                Text(
                                    text = curText,
                                    fontFamily = deckLyricFont(curText),
                                    fontSize = 19.sp,
                                    color = PhosphorAmber,
                                    style = TextStyle(shadow = AmberGlowShadow),
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (nextText.isNotEmpty()) {
                                Text(
                                    text = nextText,
                                    fontFamily = deckLyricFont(nextText),
                                    fontSize = 13.sp,
                                    color = PhosphorAmber.copy(alpha = 0.30f),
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

private fun deckLyricFont(text: String): FontFamily {
    val script = LyricScript.detect(text)
    return if (script != Script.LATIN) lyricFont(script) else ShareTechMono
}

private data class VuScaleMark(
    val layout: TextLayoutResult,
    val segIndex: Float,
)

@Composable
private fun StereoVuMeter(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val playFactor by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = tween(durationMillis = 300),
        label = "vuPlayFactor",
    )
    var frameNanos by remember { mutableLongStateOf(0L) }
    val playingState by rememberUpdatedState(isPlaying)
    val playFactorState by rememberUpdatedState(playFactor)

    LaunchedEffect(Unit) {
        var startNanos = 0L
        while (isActive) {
            withFrameNanos { now ->
                if (startNanos == 0L) startNanos = now
                if (playingState || playFactorState > 0.001f) {
                    frameNanos = now - startNanos
                }
            }
        }
    }

    val textMeasurer = rememberTextMeasurer()
    val amberScaleColor = Color(0xFFFFB648).copy(alpha = 0.80f)
    val peakRedColor = Color(0xFFE5443A)
    val channelStyle = remember(amberScaleColor) {
        TextStyle(
            fontFamily = ShareTechMono,
            fontSize = 11.sp,
            color = amberScaleColor,
            shadow = AmberGlowShadow,
        )
    }
    val lLayout = remember(textMeasurer, channelStyle) { textMeasurer.measure("L", channelStyle) }
    val rLayout = remember(textMeasurer, channelStyle) { textMeasurer.measure("R", channelStyle) }

    val scaleMarks = remember(textMeasurer) {
        val amberStyle = TextStyle(
            fontFamily = ShareTechMono,
            fontSize = 11.sp,
            color = amberScaleColor,
        )
        val peakStyle = TextStyle(
            fontFamily = ShareTechMono,
            fontSize = 11.sp,
            color = peakRedColor,
        )
        listOf(
            "-20" to 0.0f,
            "-15" to 1.6f,
            "-10" to 3.2f,
            "-7" to 4.7f,
            "-5" to 6.1f,
            "-3" to 7.5f,
            "-1" to 8.9f,
            "0" to 10.2f,
            "+1" to 11.6f,
            "+3" to 13.0f,
            "+5" to 14.3f,
            "dB" to 15.6f,
            "PEAK" to 16.9f,
        ).map { (text, idx) ->
            VuScaleMark(
                layout = textMeasurer.measure(text, if (text == "PEAK") peakStyle else amberStyle),
                segIndex = idx,
            )
        }
    }

    val segmentColors = remember {
        Array(18) { i ->
            when {
                i < 3 -> Color(0xFFD7D86A)
                i <= 10 -> lerp(Color(0xFFF5C84A), Color(0xFFF2A23A), (i - 3) / 7f)
                i <= 13 -> Color(0xFFD9822B)
                else -> Color(0xFFE5443A)
            }
        }
    }

    Canvas(modifier = modifier) {
        val t = frameNanos / 1_000_000_000f
        val factor = playFactor
        val segments = 18
        val labelColW = maxOf(lLayout.size.width, rLayout.size.width) + 8.dp.toPx()
        val meterLeft = labelColW
        val meterW = (size.width - meterLeft).coerceAtLeast(18f)

        val scaleH = lLayout.size.height.toFloat()
        val scaleGap = 4.dp.toPx()
        val maxSegH = 42.dp.toPx()
        val segH = ((size.height - scaleH - scaleGap * 2f) / 2f).coerceIn(6.dp.toPx(), maxSegH)
        val totalH = segH * 2f + scaleH + scaleGap * 2f
        val topOffset = ((size.height - totalH) / 2f).coerceAtLeast(0f)

        val topRowY = topOffset
        val scaleY = topRowY + segH + scaleGap
        val botRowY = scaleY + scaleH + scaleGap

        val segGap = 2.5.dp.toPx()
        val segW = ((meterW - segGap * (segments - 1)) / segments).coerceAtLeast(2f)
        val corner = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
        val glowExpand = 2.dp.toPx()
        val glowCorner = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        val scanColor = Color.Black.copy(alpha = 0.28f)

        // Channel labels "L" and "R"
        drawText(
            textLayoutResult = lLayout,
            topLeft = Offset(0f, topRowY + (segH - lLayout.size.height) * 0.5f),
        )
        drawText(
            textLayoutResult = rLayout,
            topLeft = Offset(0f, botRowY + (segH - rLayout.size.height) * 0.5f),
        )

        // Scale labels between the two rows
        for (mark in scaleMarks) {
            val segCenterX = meterLeft + mark.segIndex * (segW + segGap) + segW * 0.5f
            val x = (segCenterX - mark.layout.size.width * 0.5f)
                .coerceIn(meterLeft, (size.width - mark.layout.size.width).coerceAtLeast(meterLeft))
            drawText(
                textLayoutResult = mark.layout,
                topLeft = Offset(x, scaleY),
            )
        }

        // L (c = 0) and R (c = 1) segment rows
        for (c in 0..1) {
            val level = (0.45f + 0.25f * sin(t * 7.3f + c) + 0.2f * sin(t * 13.1f + c * 2.1f) + 0.1f * sin(t * 29.7f))
                .coerceIn(0f, 1f) * factor
            val litCount = (level * segments).roundToInt()
            val y = if (c == 0) topRowY else botRowY

            for (i in 0 until segments) {
                val left = meterLeft + i * (segW + segGap)
                val baseColor = segmentColors[i]
                if (i < litCount) {
                    // Soft glow behind lit segment
                    drawRoundRect(
                        color = baseColor.copy(alpha = 0.26f),
                        topLeft = Offset(left - glowExpand, y - glowExpand),
                        size = Size(segW + glowExpand * 2f, segH + glowExpand * 2f),
                        cornerRadius = glowCorner,
                    )
                    // Lit segment body
                    drawRoundRect(
                        color = baseColor,
                        topLeft = Offset(left, y),
                        size = Size(segW, segH),
                        cornerRadius = corner,
                    )
                    // Fine horizontal scanline texture inside each lit segment (1px darker lines every 3px)
                    var sy = y + 2f
                    while (sy < y + segH - 1f) {
                        drawLine(
                            color = scanColor,
                            start = Offset(left, sy),
                            end = Offset(left + segW, sy),
                            strokeWidth = 1f,
                        )
                        sy += 3f
                    }
                } else {
                    // Unlit segment at 14% alpha
                    drawRoundRect(
                        color = baseColor.copy(alpha = 0.14f),
                        topLeft = Offset(left, y),
                        size = Size(segW, segH),
                        cornerRadius = corner,
                    )
                }
            }
        }
    }
}

@Composable
private fun DeckFunctionRow(
    deviceLabel: String,
    queueCount: Int,
    liked: Boolean?,
    showLyrics: Boolean,
    onLyrics: () -> Unit,
    onDevices: () -> Unit,
    onQueue: () -> Unit,
    onToggleLike: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val likedGlow by animateFloatAsState(
        targetValue = if (liked == true) 1f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "likedLedGlow",
    )
    val lyricsGlow by animateFloatAsState(
        targetValue = if (showLyrics) 1f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "lyricsLedGlow",
    )

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SilkScreenLabel(text = "LYRICS", fontSize = 9.sp)
                Canvas(modifier = Modifier.size(6.dp)) {
                    drawStatusLed(
                        center = Offset(size.width / 2f, size.height / 2f),
                        ledRadius = 2.5.dp.toPx(),
                        glow = lyricsGlow,
                        amber = true,
                    )
                }
            }
            DeckFunctionButton(
                symbol = RubberSymbol.LYRICS,
                contentDescription = "Lyrics",
                onClick = onLyrics,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        DeckFunctionSlot(
            label = "OUTPUT",
            symbol = RubberSymbol.OUTPUT,
            contentDescription = "Output: $deviceLabel",
            onClick = onDevices,
            modifier = Modifier.weight(1f),
        )
        DeckFunctionSlot(
            label = "QUEUE",
            symbol = RubberSymbol.QUEUE,
            contentDescription = "Queue ($queueCount)",
            onClick = onQueue,
            modifier = Modifier.weight(1f),
        )
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SilkScreenLabel(text = "LIKE", fontSize = 9.sp)
                Canvas(modifier = Modifier.size(6.dp)) {
                    drawStatusLed(
                        center = Offset(size.width / 2f, size.height / 2f),
                        ledRadius = 2.5.dp.toPx(),
                        glow = likedGlow,
                    )
                }
            }
            DeckFunctionButton(
                symbol = RubberSymbol.HEART,
                contentDescription = if (liked == true) "Unlike" else "Like",
                onClick = onToggleLike,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun DeckFunctionSlot(
    label: String,
    symbol: RubberSymbol,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        SilkScreenLabel(text = label, fontSize = 9.sp)
        DeckFunctionButton(
            symbol = symbol,
            contentDescription = contentDescription,
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun DeckFunctionButton(
    symbol: RubberSymbol,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val currentOnClick by rememberUpdatedState(onClick)
    var pressed by remember { mutableStateOf(false) }
    val pressFraction by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 1200f),
        label = "functionButtonPress",
    )
    var cachedSize by remember { mutableStateOf(Size.Zero) }
    val symbolPath = remember { Path() }
    val socketShape = RoundedCornerShape(12.dp)

    // 2.dp dark socket ring of Color(0xFF060607)
    Box(
        modifier = modifier
            .height(36.dp)
            .recessed(socketShape, depth = 7.dp, radius = 12.dp)
            .background(Color(0xFF060607))
            .padding(2.dp)
            .semantics { this.contentDescription = contentDescription }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        pressed = true
                        tryAwaitRelease()
                        pressed = false
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    },
                    onTap = { currentOnClick() },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val s = 1f - 0.04f * pressFraction
                    scaleX = s
                    scaleY = s
                },
        ) {
            if (size != cachedSize) {
                cachedSize = size
                buildRubberSymbolPath(
                    path = symbolPath,
                    symbol = symbol,
                    cx = size.width / 2f,
                    cy = size.height / 2f,
                    boxSize = size.minDimension * 0.52f,
                )
            }
            val cr = CornerRadius(10.dp.toPx(), 10.dp.toPx())
            val darken = 0.15f * pressFraction
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        lerp(Color(0xFF3A3A3E), Color.Black, darken),
                        lerp(Color(0xFF242428), Color.Black, darken),
                    ),
                ),
                cornerRadius = cr,
            )
            // Soft top highlight
            drawLine(
                color = Color.White.copy(alpha = 0.18f),
                start = Offset(6.dp.toPx(), 1f),
                end = Offset(size.width - 6.dp.toPx(), 1f),
                strokeWidth = 1f,
            )
            // 1px black outline
            drawRoundRect(
                color = Color.Black,
                topLeft = Offset(0.5f, 0.5f),
                size = Size(size.width - 1f, size.height - 1f),
                cornerRadius = cr,
                style = Stroke(width = 1f),
            )
            val stroke = if (symbol == RubberSymbol.OUTPUT) {
                Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            } else {
                null
            }
            rubberSymbol(symbolPath, stroke)
        }
    }
}

@Composable
private fun ScreenSeek(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val playbackFraction = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val shownFraction = if (isDragging) dragFraction else playbackFraction
    val shownMs = if (isDragging && durationMs > 0L) {
        (dragFraction * durationMs).roundToLong()
    } else {
        positionMs.coerceAtLeast(0L)
    }
    val remainingMs = (durationMs - shownMs).coerceAtLeast(0L)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = formatDeckTime(shownMs),
            fontFamily = ShareTechMono,
            fontSize = 12.sp,
            style = TextStyle(fontFeatureSettings = "tnum", shadow = AmberGlowShadow),
            color = PhosphorAmber.copy(alpha = 0.88f),
        )

        Canvas(
            modifier = Modifier
                .weight(1f)
                .height(22.dp)
                .pointerInput(durationMs) {
                    if (durationMs <= 0L) return@pointerInput
                    detectTapGestures { offset ->
                        val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        onSeek((frac * durationMs).roundToLong())
                    }
                }
                .pointerInput(durationMs) {
                    if (durationMs <= 0L) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            dragFraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            dragFraction = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            onSeek((dragFraction * durationMs).roundToLong())
                            isDragging = false
                        },
                        onDragCancel = {
                            isDragging = false
                        },
                    )
                },
        ) {
            val barH = 2.5.dp.toPx()
            val barY = (size.height - barH) / 2f
            val corner = CornerRadius(barH / 2f, barH / 2f)

            // Thin dark amber track
            drawRoundRect(
                color = PhosphorAmber.copy(alpha = 0.22f),
                topLeft = Offset(0f, barY),
                size = Size(size.width, barH),
                cornerRadius = corner,
            )

            val knobR = 4.dp.toPx() // 8.dp diameter
            val knobX = (size.width * shownFraction).coerceIn(knobR, (size.width - knobR).coerceAtLeast(knobR))
            val knobCenter = Offset(knobX, size.height / 2f)

            if (knobX > 0f) {
                drawRoundRect(
                    color = PhosphorAmber.copy(alpha = 0.72f),
                    topLeft = Offset(0f, barY),
                    size = Size(knobX, barH),
                    cornerRadius = corner,
                )
            }

            // Soft radial glow behind the round knob
            val glowR = 10.dp.toPx()
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        PhosphorAmber.copy(alpha = 0.50f),
                        Color.Transparent,
                    ),
                    center = knobCenter,
                    radius = glowR,
                ),
                radius = glowR,
                center = knobCenter,
            )
            // Round glowing amber knob (8.dp)
            drawCircle(
                color = PhosphorAmber,
                radius = knobR,
                center = knobCenter,
            )
        }

        Text(
            text = "-${formatDeckTime(remainingMs)}",
            fontFamily = ShareTechMono,
            fontSize = 12.sp,
            style = TextStyle(fontFeatureSettings = "tnum", shadow = AmberGlowShadow),
            color = PhosphorAmber.copy(alpha = 0.88f),
        )
    }
}

@Composable
private fun TapeCounter(positionMs: Long) {
    val totalSeconds = ((positionMs / 1000L).coerceAtLeast(0L) % 1000L).toInt()
    val hundreds = (totalSeconds / 100) % 10
    val tens = (totalSeconds / 10) % 10
    val ones = totalSeconds % 10

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SilkScreenLabel(
            text = "COUNTER",
            fontSize = 9.sp,
        )
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xFF0A0A0C))
                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(6.dp))
                .padding(horizontal = 5.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            CounterWheel(digit = hundreds)
            CounterWheel(digit = tens)
            CounterWheel(digit = ones)
        }
    }
}

@Composable
private fun CounterWheel(digit: Int) {
    val digitHeight = 20.dp
    val digitHeightPx = with(LocalDensity.current) { digitHeight.toPx() }
    val scrollPos = remember { Animatable(digit.toFloat()) }
    var prevDigit by remember { mutableIntStateOf(digit) }

    LaunchedEffect(digit) {
        if (digit == prevDigit) return@LaunchedEffect
        val from = prevDigit
        prevDigit = digit
        if (from == 9 && digit == 0) {
            scrollPos.animateTo(
                targetValue = 10f,
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
            )
            scrollPos.snapTo(0f)
        } else {
            scrollPos.animateTo(
                targetValue = digit.toFloat(),
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
            )
        }
    }

    Box(
        modifier = Modifier
            .width(16.dp)
            .height(digitHeight)
            .clip(RoundedCornerShape(2.dp))
            .background(Color(0xFFEDEBE4))
            .clipToBounds(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            // Unbounded: inside the 20dp window the strip would otherwise be squeezed to one digit.
            modifier = Modifier
                .wrapContentHeight(align = Alignment.Top, unbounded = true)
                .graphicsLayer {
                    translationY = -scrollPos.value * digitHeightPx
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            for (i in 0..10) {
                val label = if (i == 10) "0" else i.toString()
                Box(
                    modifier = Modifier
                        .width(16.dp)
                        .height(digitHeight),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        fontFamily = ShareTechMono,
                        fontSize = 13.sp,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        color = Color(0xFF141416),
                    )
                }
            }
        }
        // Cylinder shading + glass highlight across the top third
        Canvas(modifier = Modifier.matchParentSize()) {
            drawRect(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.Black.copy(alpha = 0.55f),
                        0.5f to Color.Transparent,
                        1.0f to Color.Black.copy(alpha = 0.55f),
                    ),
                ),
            )
            val highlightY = size.height * 0.28f
            drawLine(
                color = Color.White.copy(alpha = 0.35f),
                start = Offset(0f, highlightY),
                end = Offset(size.width, highlightY),
                strokeWidth = 1f,
            )
        }
    }
}

private enum class KeySymbol {
    REWIND,
    PLAY,
    PAUSE,
    FAST_FORWARD,
    EJECT,
}

private fun DrawScope.engraved(path: Path) {
    translate(top = -1f) {
        drawPath(path = path, color = Color.Black.copy(alpha = 0.65f))
    }
    drawPath(path = path, color = Color(0xFFBDBDC2))
}

private fun buildKeySymbolPath(
    path: Path,
    symbol: KeySymbol,
    boxSize: Float,
) {
    path.reset()
    val s = boxSize
    when (symbol) {
        KeySymbol.PLAY -> {
            path.moveTo(-s * 0.32f, -s * 0.44f)
            path.lineTo(s * 0.44f, 0f)
            path.lineTo(-s * 0.32f, s * 0.44f)
            path.close()
        }
        KeySymbol.REWIND -> {
            // Left triangle
            path.moveTo(-s * 0.48f, 0f)
            path.lineTo(-s * 0.02f, -s * 0.36f)
            path.lineTo(-s * 0.02f, s * 0.36f)
            path.close()
            // Right triangle
            path.moveTo(-s * 0.02f, 0f)
            path.lineTo(s * 0.46f, -s * 0.36f)
            path.lineTo(s * 0.46f, s * 0.36f)
            path.close()
        }
        KeySymbol.FAST_FORWARD -> {
            // Left triangle
            path.moveTo(-s * 0.46f, -s * 0.36f)
            path.lineTo(s * 0.02f, 0f)
            path.lineTo(-s * 0.46f, s * 0.36f)
            path.close()
            // Right triangle
            path.moveTo(s * 0.02f, -s * 0.36f)
            path.lineTo(s * 0.48f, 0f)
            path.lineTo(s * 0.02f, s * 0.36f)
            path.close()
        }
        KeySymbol.PAUSE -> {
            val barW = s * 0.24f
            val gap = s * 0.20f
            val halfH = s * 0.39f
            path.addRect(Rect(-gap / 2f - barW, -halfH, -gap / 2f, halfH))
            path.addRect(Rect(gap / 2f, -halfH, gap / 2f + barW, halfH))
        }
        KeySymbol.EJECT -> {
            // Triangle over a bar
            path.moveTo(0f, -s * 0.40f)
            path.lineTo(s * 0.42f, s * 0.08f)
            path.lineTo(-s * 0.42f, s * 0.08f)
            path.close()
            path.addRect(Rect(-s * 0.42f, s * 0.22f, s * 0.42f, s * 0.39f))
        }
    }
}

@Composable
private fun DeckKeysRow(
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onEject: () -> Unit,
    keyHeight: Dp,
) {
    val bedShape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // Silk-screen key labels printed on the faceplate above the keys
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("REW", "PLAY", "PAUSE", "F.FWD", "EJECT").forEach { name ->
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    SilkScreenLabel(text = name, fontSize = 9.sp)
                }
            }
        }

        // Recessed key bed trough
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .recessed(bedShape, depth = 12.dp, radius = 10.dp)
                .background(Color(0xFF0B0B0C))
                .drawBehind {
                    drawLine(
                        color = Color.White.copy(alpha = 0.14f),
                        start = Offset(0f, size.height - 0.5f),
                        end = Offset(size.width, size.height - 0.5f),
                        strokeWidth = 1f,
                    )
                }
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DeckKey(
                symbol = KeySymbol.REWIND,
                contentDescription = "Rewind",
                isLatching = false,
                latched = false,
                onPress = onPrevious,
                keyHeight = keyHeight,
                modifier = Modifier.weight(1f),
            )
            DeckKey(
                symbol = KeySymbol.PLAY,
                contentDescription = "Play",
                isLatching = true,
                latched = isPlaying,
                onPress = { if (!isPlaying) onTogglePlay() },
                keyHeight = keyHeight,
                modifier = Modifier.weight(1f),
            )
            DeckKey(
                symbol = KeySymbol.PAUSE,
                contentDescription = "Pause",
                isLatching = true,
                latched = !isPlaying,
                onPress = { if (isPlaying) onTogglePlay() },
                keyHeight = keyHeight,
                modifier = Modifier.weight(1f),
            )
            DeckKey(
                symbol = KeySymbol.FAST_FORWARD,
                contentDescription = "Fast Forward",
                isLatching = false,
                latched = false,
                onPress = onNext,
                keyHeight = keyHeight,
                modifier = Modifier.weight(1f),
            )
            DeckKey(
                symbol = KeySymbol.EJECT,
                contentDescription = "Eject",
                isLatching = false,
                latched = false,
                onPress = onEject,
                keyHeight = keyHeight,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun DeckKey(
    symbol: KeySymbol,
    contentDescription: String,
    isLatching: Boolean,
    latched: Boolean,
    onPress: () -> Unit,
    keyHeight: Dp,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val currentOnPress by rememberUpdatedState(onPress)
    var pressed by remember { mutableStateOf(false) }
    val t by animateFloatAsState(
        targetValue = if (pressed || latched) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 900f),
        label = "keyTravel",
    )

    var cachedSize by remember { mutableStateOf(Size.Zero) }
    val capPath = remember { Path() }
    val symbolPath = remember { Path() }

    Canvas(
        modifier = modifier
            .height(keyHeight)
            .semantics { this.contentDescription = contentDescription }
            .pointerInput(isLatching) {
                detectTapGestures(
                    onPress = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        pressed = true
                        tryAwaitRelease()
                        pressed = false
                        if (!isLatching) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    },
                    onTap = { currentOnPress() },
                )
            },
    ) {
        val maxWallH = 7.dp.toPx()
        val maxTravel = 6.dp.toPx()
        val capHeight = (size.height - maxWallH).coerceAtLeast(1f)
        val boxSize = size.width * 0.34f

        if (size != cachedSize) {
            cachedSize = size
            val topCr = CornerRadius(7.dp.toPx(), 7.dp.toPx())
            val botCr = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            capPath.reset()
            capPath.addRoundRect(
                RoundRect(
                    rect = Rect(0f, 0f, size.width, capHeight),
                    topLeft = topCr,
                    topRight = topCr,
                    bottomLeft = botCr,
                    bottomRight = botCr,
                ),
            )
            buildKeySymbolPath(symbolPath, symbol, boxSize)
        }

        val capTop = t * maxTravel
        val wallH = (1f - t) * maxWallH

        // Soft drop shadow onto the bed (faked with 3 stacked rounded rects of decreasing alpha)
        val shadowBaseAlpha = (1f - t) * 0.55f
        if (shadowBaseAlpha > 0.005f) {
            val alphas = floatArrayOf(0.45f, 0.25f, 0.12f)
            for (step in 0..2) {
                val spread = (step + 1) * 1.4.dp.toPx()
                val dropY = capTop + 2.dp.toPx() + step * 1.dp.toPx()
                drawRoundRect(
                    color = Color.Black.copy(alpha = shadowBaseAlpha * alphas[step]),
                    topLeft = Offset(-spread, dropY),
                    size = Size(size.width + spread * 2f, capHeight + wallH + spread),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                )
            }
        }

        // Visible front wall under the cap
        if (wallH > 0.5f) {
            val overlap = 4.dp.toPx()
            val wallTop = capTop + capHeight - overlap
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF202024), Color(0xFF121215)),
                    startY = capTop + capHeight,
                    endY = capTop + capHeight + wallH,
                ),
                topLeft = Offset(0f, wallTop),
                size = Size(size.width, wallH + overlap),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
            )
        }

        // Cap (top face) translated down by t * 6.dp
        translate(top = capTop) {
            val dark = t * 0.22f
            val c0 = lerp(Color(0xFF3C3C40), Color.Black, dark)
            val c1 = lerp(Color(0xFF323236), Color.Black, dark)
            val c2 = lerp(Color(0xFF2A2A2E), Color.Black, dark)
            drawPath(
                path = capPath,
                brush = Brush.verticalGradient(
                    colors = listOf(c0, c1, c2),
                    startY = 0f,
                    endY = capHeight,
                ),
            )

            clipPath(capPath) {
                // Fine horizontal brushing lines (1px every 2dp, white 4% / black 5% alternating)
                val stepPx = 2.dp.toPx()
                var y = 0f
                var row = 0
                val whiteBrush = Color.White.copy(alpha = 0.04f)
                val blackBrush = Color.Black.copy(alpha = 0.05f)
                while (y < capHeight) {
                    drawLine(
                        color = if (row % 2 == 0) whiteBrush else blackBrush,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1f,
                    )
                    y += stepPx
                    row++
                }
                // Concave finger dish (subtle radial darkening in the centre, 10% black)
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.Black.copy(alpha = 0.10f), Color.Transparent),
                        center = Offset(size.width / 2f, capHeight / 2f),
                        radius = size.width * 0.55f,
                    ),
                    size = Size(size.width, capHeight),
                )
                // Subtle lighter top edge
                drawLine(
                    color = Color.White.copy(alpha = 0.20f * (1f - 0.45f * t)),
                    start = Offset(0f, 0.5f),
                    end = Offset(size.width, 0.5f),
                    strokeWidth = 1f,
                )
            }

            // Engraved or lit orange symbol centered on the cap
            translate(left = size.width / 2f, top = capHeight / 2f) {
                val isLitOrange = latched && (symbol == KeySymbol.PLAY || symbol == KeySymbol.PAUSE)
                if (isLitOrange) {
                    val glowR = boxSize * 0.95f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color(0xFFF07A2A).copy(alpha = 0.45f),
                                Color.Transparent,
                            ),
                            center = Offset.Zero,
                            radius = glowR,
                        ),
                        radius = glowR,
                        center = Offset.Zero,
                    )
                    drawPath(path = symbolPath, color = Color(0xFFF07A2A))
                } else {
                    engraved(symbolPath)
                }
            }
        }
    }
}

private fun formatDeckTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "$min:${sec.toString().padStart(2, '0')}"
}
