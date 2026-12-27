package com.anshbhatt.dotmusic.android.ui.skins

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.anshbhatt.dotmusic.android.ui.BarlowCondensed
import com.anshbhatt.dotmusic.android.ui.CassetteColors
import com.anshbhatt.dotmusic.android.ui.Geist
import com.anshbhatt.dotmusic.android.ui.LocalReduceEffects
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.coroutines.launch

private const val HUB_PCT = 4.6f
private const val FULL_PCT = 17f
private const val TAPE_SPEED = 1.9f
private const val MOTOR_EASE_MS = 450f

private fun packRadiusPct(share: Float): Float {
    val s = share.coerceIn(0f, 1f)
    return sqrt(HUB_PCT * HUB_PCT + (FULL_PCT * FULL_PCT - HUB_PCT * HUB_PCT) * s)
}

private fun formatCassetteArtists(artist: String): String {
    val parts = artist.split(',', '&')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    return if (parts.isNotEmpty()) parts.joinToString(" • ") else artist
}

private data class GrainSpeck(val nx: Float, val ny: Float, val alpha: Float)

private val PaperCream = Color(0xFFF1E7D2)
private val LabelOrange = Color(0xFFE8692C)
private val LabelInk = Color(0xFF1C1A17)
private val WindowDark = Color(0xFF1A1A1C)
private val HubGrey = Color(0xFFD0D0D4)

@Composable
fun CassetteTape(
    title: String,
    artist: String,
    imageUrl: String?,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    modifier: Modifier = Modifier,
    onSwipeNext: () -> Unit = {},
    onSwipePrevious: () -> Unit = {},
) {
    val reduceEffects = LocalReduceEffects.current
    val playingState by rememberUpdatedState(isPlaying)
    val posState by rememberUpdatedState(positionMs)
    val durState by rememberUpdatedState(durationMs)
    val nextState by rememberUpdatedState(onSwipeNext)
    val prevState by rememberUpdatedState(onSwipePrevious)

    var leftAngle by remember { mutableFloatStateOf(0f) }
    var rightAngle by remember { mutableFloatStateOf(0f) }
    var motorSpeed by remember { mutableFloatStateOf(if (isPlaying && !reduceEffects) 1f else 0f) }

    LaunchedEffect(reduceEffects) {
        if (reduceEffects) {
            motorSpeed = 0f
            return@LaunchedEffect
        }
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) {
                    val dt = ((now - last) / 1_000_000f).coerceIn(0f, 100f)
                    val target = if (playingState) 1f else 0f
                    motorSpeed += (target - motorSpeed) * min(1f, dt / MOTOR_EASE_MS)
                    if (!playingState && motorSpeed < 0.002f) motorSpeed = 0f
                    if (motorSpeed > 0f) {
                        val p = if (durState > 0L) (posState.toFloat() / durState.toFloat()).coerceIn(0f, 1f) else 0f
                        val leftR = packRadiusPct(1f - p)
                        val rightR = packRadiusPct(p)
                        leftAngle = (leftAngle + motorSpeed * dt * (TAPE_SPEED / leftR)) % 360f
                        rightAngle = (rightAngle + motorSpeed * dt * (TAPE_SPEED / rightR)) % 360f
                    }
                }
                last = now
            }
        }
    }

    val dragX = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val thresholdPx = with(density) { 72.dp.toPx() }
    val textMeasurer = rememberTextMeasurer()

    val paperGrain = remember {
        var seed = 1337
        List(140) {
            seed = (seed * 1664525 + 1013904223)
            val nx = ((seed ushr 16) and 0xFFFF) / 65535f
            seed = (seed * 1664525 + 1013904223)
            val ny = ((seed ushr 16) and 0xFFFF) / 65535f
            seed = (seed * 1664525 + 1013904223)
            val a = 0.025f + (((seed ushr 16) and 0xFF) / 255f) * 0.035f
            GrainSpeck(nx, ny, a)
        }
    }
    val labelPath = remember { Path() }
    val winPath = remember { Path() }
    val mouthPath = remember { Path() }

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .aspectRatio(1.58f)
                .graphicsLayer { translationX = dragX.value }
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { delta ->
                        scope.launch { dragX.snapTo(dragX.value + delta) }
                    },
                    onDragStopped = {
                        val x = dragX.value
                        if (x < -thresholdPx) {
                            nextState()
                        } else if (x > thresholdPx) {
                            prevState()
                        }
                        scope.launch { dragX.animateTo(0f, spring()) }
                    },
                ),
        ) {
            val wDp = maxWidth
            val formattedArtists = remember(artist) { formatCassetteArtists(artist) }

            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                if (w <= 0f || h <= 0f) return@Canvas

                val progress = if (durState > 0L) (posState.toFloat() / durState.toFloat()).coerceIn(0f, 1f) else 0f
                val shellRadius = 0.045f * w

                // Moulded dark charcoal shell
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        listOf(
                            Color(0xFF2A2A2C),
                            Color(0xFF222224),
                            Color(0xFF1C1C1E),
                        ),
                    ),
                    cornerRadius = CornerRadius(shellRadius, shellRadius),
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.12f),
                    cornerRadius = CornerRadius(shellRadius, shellRadius),
                    style = Stroke(width = 1.dp.toPx()),
                )

                // Raised inner lip
                val lipInset = 0.016f * w
                val lipRadius = (shellRadius - lipInset).coerceAtLeast(4.dp.toPx())
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.35f),
                    topLeft = Offset(lipInset, lipInset),
                    size = Size(w - lipInset * 2f, h - lipInset * 2f),
                    cornerRadius = CornerRadius(lipRadius, lipRadius),
                    style = Stroke(width = 1.2.dp.toPx()),
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.06f),
                    topLeft = Offset(lipInset + 1.dp.toPx(), lipInset + 1.dp.toPx()),
                    size = Size(w - (lipInset + 1.dp.toPx()) * 2f, h - (lipInset + 1.dp.toPx()) * 2f),
                    cornerRadius = CornerRadius(lipRadius, lipRadius),
                    style = Stroke(width = 0.8.dp.toPx()),
                )

                // Label bounds
                val labelLeft = 0.055f * w
                val labelTop = 0.065f * w
                val labelWidth = 0.89f * w
                val labelHeight = 0.430f * w
                val labelCorner = 6.dp.toPx()

                labelPath.reset()
                labelPath.addRoundRect(
                    RoundRect(
                        left = labelLeft,
                        top = labelTop,
                        right = labelLeft + labelWidth,
                        bottom = labelTop + labelHeight,
                        cornerRadius = CornerRadius(labelCorner, labelCorner),
                    ),
                )

                clipPath(labelPath) {
                    drawRect(
                        color = PaperCream,
                        topLeft = Offset(labelLeft, labelTop),
                        size = Size(labelWidth, labelHeight),
                    )
                    // Slightly darker aged edges
                    drawRect(
                        brush = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Transparent,
                                0.68f to Color.Transparent,
                                1.0f to Color(0xFF7D6649).copy(alpha = 0.16f),
                            ),
                            center = Offset(labelLeft + labelWidth * 0.5f, labelTop + labelHeight * 0.5f),
                            radius = labelWidth * 0.65f,
                        ),
                        topLeft = Offset(labelLeft, labelTop),
                        size = Size(labelWidth, labelHeight),
                    )
                    // Very faint paper-grain noise
                    val dotR = 0.8.dp.toPx()
                    for (speck in paperGrain) {
                        drawCircle(
                            color = Color(0xFF4A3C28).copy(alpha = speck.alpha),
                            radius = dotR,
                            center = Offset(
                                labelLeft + speck.nx * labelWidth,
                                labelTop + speck.ny * labelHeight,
                            ),
                        )
                    }
                    // Thin ruled lines under title and artist (stopping before album art)
                    val ruleStart = labelLeft + 0.025f * w
                    val ruleEnd = labelLeft + labelWidth - 0.21f * w
                    val line1Y = labelTop + 0.072f * w
                    val line2Y = labelTop + 0.130f * w
                    val ruleColor = LabelInk.copy(alpha = 0.22f)
                    drawLine(
                        color = ruleColor,
                        start = Offset(ruleStart, line1Y),
                        end = Offset(ruleEnd, line1Y),
                        strokeWidth = 0.8.dp.toPx(),
                    )
                    drawLine(
                        color = ruleColor,
                        start = Offset(ruleStart, line2Y),
                        end = Offset(ruleEnd, line2Y),
                        strokeWidth = 0.8.dp.toPx(),
                    )
                    // Orange band across the label
                    drawRect(
                        color = LabelOrange,
                        topLeft = Offset(labelLeft, labelTop + 0.145f * w),
                        size = Size(labelWidth, 0.056f * w),
                    )
                }
                drawPath(
                    path = labelPath,
                    color = LabelInk.copy(alpha = 0.20f),
                    style = Stroke(width = 0.8.dp.toPx()),
                )

                // Smoked-glass window in lower part of label
                val winWidth = 0.46f * w
                val winHeight = 0.145f * w
                val winLeft = (w - winWidth) * 0.5f
                val winTop = labelTop + 0.242f * w
                val winCorner = 6.dp.toPx()

                winPath.reset()
                winPath.addRoundRect(
                    RoundRect(
                        left = winLeft,
                        top = winTop,
                        right = winLeft + winWidth,
                        bottom = winTop + winHeight,
                        cornerRadius = CornerRadius(winCorner, winCorner),
                    ),
                )

                clipPath(winPath) {
                    drawRect(
                        color = WindowDark,
                        topLeft = Offset(winLeft, winTop),
                        size = Size(winWidth, winHeight),
                    )

                    val reelY = winTop + winHeight * 0.5f
                    val leftCenter = Offset(0.355f * w, reelY)
                    val rightCenter = Offset(0.645f * w, reelY)
                    val hubR = 0.046f * w
                    val leftPackR = packRadiusPct(1f - progress) * (w / 100f)
                    val rightPackR = packRadiusPct(progress) * (w / 100f)

                    // Deep brown tape packs with concentric groove rings
                    drawTapePack(leftCenter, leftPackR, hubR)
                    drawTapePack(rightCenter, rightPackR, hubR)

                    // Light-grey spoked hubs rotating with reel angles
                    drawSpokedHub(center = leftCenter, hubR = hubR, angleDeg = leftAngle)
                    drawSpokedHub(center = rightCenter, hubR = hubR, angleDeg = rightAngle)

                    // Tape-counter scale between the reels (ticks + "0", "50", "100")
                    val scaleLeft = w * 0.44f
                    val scaleRight = w * 0.56f
                    val scaleSpan = scaleRight - scaleLeft
                    val tickBaseY = reelY - 0.012f * w
                    val tickCount = 9
                    for (idx in 0 until tickCount) {
                        val tx = scaleLeft + (idx / (tickCount - 1).toFloat()) * scaleSpan
                        val tickH = when {
                            idx % 4 == 0 -> 0.032f * w
                            idx % 2 == 0 -> 0.022f * w
                            else -> 0.015f * w
                        }
                        drawLine(
                            color = HubGrey.copy(alpha = 0.72f),
                            start = Offset(tx, tickBaseY - tickH * 0.5f),
                            end = Offset(tx, tickBaseY + tickH * 0.5f),
                            strokeWidth = 0.9.dp.toPx(),
                        )
                    }
                    val scaleTextStyle = TextStyle(
                        fontFamily = Geist,
                        fontSize = (wDp * 0.021f).toSp(),
                        color = HubGrey.copy(alpha = 0.85f),
                    )
                    val labels = listOf("0" to 0f, "50" to 0.5f, "100" to 1f)
                    for ((label, frac) in labels) {
                        val measured = textMeasurer.measure(label, scaleTextStyle)
                        val lx = scaleLeft + frac * scaleSpan - measured.size.width * 0.5f
                        val ly = tickBaseY + 0.020f * w
                        drawText(
                            textLayoutResult = measured,
                            topLeft = Offset(lx, ly),
                        )
                    }

                    // Glossy top highlight
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.14f),
                                Color.White.copy(alpha = 0.03f),
                                Color.Transparent,
                            ),
                            startY = winTop,
                            endY = winTop + winHeight * 0.45f,
                        ),
                        topLeft = Offset(winLeft, winTop),
                        size = Size(winWidth, winHeight * 0.45f),
                    )
                }
                drawRoundRect(
                    color = Color(0xFF2B2B2E),
                    topLeft = Offset(winLeft, winTop),
                    size = Size(winWidth, winHeight),
                    cornerRadius = CornerRadius(winCorner, winCorner),
                    style = Stroke(width = 1.5.dp.toPx()),
                )

                // Mouth trapezoid at bottom edge
                val mouthLeft = 0.15f * w
                val mouthRight = 0.85f * w
                val mouthTop = 0.542f * w
                val mouthInset = (mouthRight - mouthLeft) * 0.06f
                mouthPath.reset()
                mouthPath.moveTo(mouthLeft + mouthInset, mouthTop)
                mouthPath.lineTo(mouthRight - mouthInset, mouthTop)
                mouthPath.lineTo(mouthRight, h)
                mouthPath.lineTo(mouthLeft, h)
                mouthPath.close()

                drawPath(
                    path = mouthPath,
                    brush = Brush.verticalGradient(
                        listOf(Color(0xFF28282C), Color(0xFF18181A)),
                        startY = mouthTop,
                        endY = h,
                    ),
                )
                drawPath(
                    path = mouthPath,
                    color = Color.Black.copy(alpha = 0.55f),
                    style = Stroke(width = 1.dp.toPx()),
                )

                // Outer round holes + inner square-ish holes in the mouth
                val holeY = (mouthTop + h) * 0.50f
                val roundR = 0.015f * w
                for (cx in floatArrayOf(0.24f * w, 0.76f * w)) {
                    drawCircle(color = Color(0xFF09090A), radius = roundR, center = Offset(cx, holeY))
                    drawCircle(
                        color = Color.White.copy(alpha = 0.09f),
                        radius = roundR,
                        center = Offset(cx, holeY),
                        style = Stroke(width = 0.75.dp.toPx()),
                    )
                }
                val sqW = 0.024f * w
                val sqH = 0.022f * w
                val sqCr = CornerRadius(0.005f * w, 0.005f * w)
                for (cx in floatArrayOf(0.335f * w, 0.665f * w)) {
                    val topLeft = Offset(cx - sqW * 0.5f, holeY - sqH * 0.5f)
                    drawRoundRect(
                        color = Color(0xFF09090A),
                        topLeft = topLeft,
                        size = Size(sqW, sqH),
                        cornerRadius = sqCr,
                    )
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.09f),
                        topLeft = topLeft,
                        size = Size(sqW, sqH),
                        cornerRadius = sqCr,
                        style = Stroke(width = 0.75.dp.toPx()),
                    )
                }

                // Head slot in the middle
                val headW = 0.15f * w
                val headH = 0.048f * w
                val headLeft = (w - headW) * 0.5f
                val headTop = h - headH
                drawRoundRect(
                    color = Color(0xFF0B0A0C),
                    topLeft = Offset(headLeft, headTop),
                    size = Size(headW, headH + 2.dp.toPx()),
                    cornerRadius = CornerRadius(0.008f * w, 0.008f * w),
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.10f),
                    topLeft = Offset(headLeft, headTop),
                    size = Size(headW, headH + 2.dp.toPx()),
                    cornerRadius = CornerRadius(0.008f * w, 0.008f * w),
                    style = Stroke(width = 0.8.dp.toPx()),
                )
                // Brown tape strip across the head slot
                drawRect(
                    color = Color(0xFF5A3A24),
                    topLeft = Offset(headLeft + 2.dp.toPx(), headTop + headH * 0.52f),
                    size = Size(headW - 4.dp.toPx(), headH * 0.18f),
                )

                // FIVE Phillips screws: 4 corners + 1 centered above mouth
                val screwR = 0.018f * w
                val screwInset = 0.038f * w
                drawCassettePhillipsScrew(Offset(screwInset, screwInset), screwR)
                drawCassettePhillipsScrew(Offset(w - screwInset, screwInset), screwR)
                drawCassettePhillipsScrew(Offset(screwInset, h - screwInset), screwR)
                drawCassettePhillipsScrew(Offset(w - screwInset, h - screwInset), screwR)
                drawCassettePhillipsScrew(Offset(w * 0.5f, 0.518f * w), screwR * 0.88f)
            }

            // Label top text + album cover spanning text lines and orange band
            Box(
                modifier = Modifier
                    .offset(x = wDp * 0.055f, y = wDp * 0.065f)
                    .size(width = wDp * 0.89f, height = wDp * 0.430f),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = wDp * 0.025f, end = wDp * 0.21f, top = wDp * 0.016f),
                ) {
                    Text(
                        text = "SIDE A • $title",
                        fontFamily = BarlowCondensed,
                        fontSize = with(density) { (wDp * 0.046f).toSp() },
                        fontWeight = FontWeight.SemiBold,
                        color = LabelInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = formattedArtists,
                        fontFamily = Geist,
                        fontSize = with(density) { (wDp * 0.030f).toSp() },
                        fontWeight = FontWeight.Normal,
                        color = LabelInk.copy(alpha = 0.86f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = wDp * 0.016f),
                    )
                }

                // Orange band text
                Box(
                    modifier = Modifier
                        .offset(y = wDp * 0.145f)
                        .fillMaxWidth()
                        .height(wDp * 0.056f)
                        .padding(start = wDp * 0.025f, end = wDp * 0.21f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        text = "TYPE I • NORMAL POSITION",
                        fontFamily = Geist,
                        fontSize = with(density) { (wDp * 0.024f).toSp() },
                        fontWeight = FontWeight.SemiBold,
                        color = LabelInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Album cover square on right side spanning both text lines and the orange band
                AsyncImage(
                    model = imageUrl,
                    contentDescription = "$title artwork",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = wDp * 0.018f, end = wDp * 0.025f)
                        .size(wDp * 0.168f)
                        .drawBehind {
                            drawRoundRect(
                                color = Color.Black.copy(alpha = 0.28f),
                                topLeft = Offset(1.dp.toPx(), 2.dp.toPx()),
                                size = size,
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                            )
                        }
                        .clip(RoundedCornerShape(4.dp)),
                )

                // Lower label left: boxed DOLBY NR
                Box(
                    modifier = Modifier
                        .offset(x = wDp * 0.032f, y = wDp * 0.242f)
                        .height(wDp * 0.145f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Box(
                        modifier = Modifier
                            .border(1.dp, LabelInk)
                            .padding(horizontal = wDp * 0.014f, vertical = wDp * 0.005f),
                    ) {
                        Text(
                            text = "DOLBY NR",
                            fontFamily = Geist,
                            fontSize = with(density) { (wDp * 0.022f).toSp() },
                            fontWeight = FontWeight.Bold,
                            color = LabelInk,
                            maxLines = 1,
                        )
                    }
                }

                // Lower label right: big C-90
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(y = wDp * 0.242f)
                        .padding(end = wDp * 0.032f)
                        .height(wDp * 0.145f),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Text(
                        text = "C-90",
                        fontFamily = BarlowCondensed,
                        fontSize = with(density) { (wDp * 0.068f).toSp() },
                        fontWeight = FontWeight.Bold,
                        color = LabelInk,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawCassettePhillipsScrew(center: Offset, radius: Float) {
    drawCircle(
        color = Color(0xFF0A0A0C),
        radius = radius + 0.8f,
        center = center,
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFF4A4A50), Color(0xFF1E1E22)),
            center = Offset(center.x - radius * 0.3f, center.y - radius * 0.3f),
            radius = radius * 1.4f,
        ),
        radius = radius,
        center = center,
    )
    val slot = radius * 0.54f
    val slotColor = Color(0xFF0E0E10)
    val strokeW = (radius * 0.22f).coerceAtLeast(1f)
    drawLine(
        color = slotColor,
        start = Offset(center.x - slot, center.y - slot),
        end = Offset(center.x + slot, center.y + slot),
        strokeWidth = strokeW,
        cap = StrokeCap.Round,
    )
    drawLine(
        color = slotColor,
        start = Offset(center.x + slot, center.y - slot),
        end = Offset(center.x - slot, center.y + slot),
        strokeWidth = strokeW,
        cap = StrokeCap.Round,
    )
}

private fun DrawScope.drawTapePack(center: Offset, packR: Float, hubR: Float) {
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFF3A2418), Color(0xFF5A3A26), Color(0xFF3A2418)),
            center = center,
            radius = packR.coerceAtLeast(1f),
        ),
        radius = packR,
        center = center,
    )
    val grooveStep = 2.dp.toPx()
    val grooveColor = Color.White.copy(alpha = 0.08f)
    var r = hubR + grooveStep
    while (r < packR - 1f) {
        drawCircle(
            color = grooveColor,
            radius = r,
            center = center,
            style = Stroke(width = 1f),
        )
        r += grooveStep
    }
}

private fun DrawScope.drawSpokedHub(center: Offset, hubR: Float, angleDeg: Float) {
    val outerRingStroke = hubR * 0.20f
    val innerRingR = hubR * 0.52f
    val holeR = hubR * 0.40f

    // Outer light-grey ring
    drawCircle(
        color = HubGrey,
        radius = hubR - outerRingStroke * 0.5f,
        center = center,
        style = Stroke(width = outerRingStroke),
    )

    // Rotating 6 spokes + inner ring + 6 teeth
    withTransform({ rotate(degrees = angleDeg, pivot = center) }) {
        val spokeW = hubR * 0.14f
        for (i in 0 until 6) {
            withTransform({ rotate(degrees = i * 60f, pivot = center) }) {
                drawLine(
                    color = HubGrey,
                    start = Offset(center.x, center.y - innerRingR),
                    end = Offset(center.x, center.y - hubR + outerRingStroke * 0.5f),
                    strokeWidth = spokeW,
                )
            }
        }
        // Darker centre
        drawCircle(color = Color(0xFF1E1E22), radius = holeR, center = center)
        // Inner ring border
        drawCircle(
            color = HubGrey.copy(alpha = 0.90f),
            radius = innerRingR,
            center = center,
            style = Stroke(width = hubR * 0.14f),
        )
        // 6 small teeth inside the darker centre
        val toothW = hubR * 0.15f
        val toothH = hubR * 0.20f
        for (i in 0 until 6) {
            withTransform({ rotate(degrees = i * 60f, pivot = center) }) {
                drawRect(
                    color = HubGrey,
                    topLeft = Offset(center.x - toothW * 0.5f, center.y - holeR),
                    size = Size(toothW, toothH),
                )
            }
        }
    }
}
