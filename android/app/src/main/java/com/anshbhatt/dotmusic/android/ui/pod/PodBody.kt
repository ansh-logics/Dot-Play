package com.anshbhatt.dotmusic.android.ui.pod

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.anshbhatt.dotmusic.android.ui.SpaceGrotesk

private val WellShape = RoundedCornerShape(16.dp)
private val LcdShape = RoundedCornerShape(8.dp)

@Composable
fun PodShell(
    body: PodBody,
    modifier: Modifier = Modifier,
    screen: @Composable BoxScope.() -> Unit,
    wheel: @Composable (diameter: Dp) -> Unit,
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .drawBehind { drawPodBody(body) },
    ) {
        val portrait = maxHeight >= maxWidth
        if (portrait) {
            val wellHeight = maxHeight * 0.5f
            val remainingHeight = (maxHeight * 0.5f - 56.dp).coerceAtLeast(0.dp)
            val wheelDiameter = min(maxWidth * 0.74f, remainingHeight * 0.86f)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                PodScreenWell(
                    body = body,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(top = 10.dp)
                        .height(wellHeight),
                    screen = screen,
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    wheel(wheelDiameter)
                }
                Text(
                    text = "dot(.)",
                    fontFamily = SpaceGrotesk,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = wordmarkColor(body),
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(bottom = 14.dp),
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PodScreenWell(
                    body = body,
                    modifier = Modifier
                        .weight(1.3f)
                        .fillMaxHeight(),
                    screen = screen,
                )
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.Center,
                ) {
                    val wheelDiameter = min(maxWidth * 0.9f, maxHeight * 0.82f)
                    wheel(wheelDiameter)
                }
            }
        }
    }
}

@Composable
private fun PodScreenWell(
    body: PodBody,
    modifier: Modifier = Modifier,
    screen: @Composable BoxScope.() -> Unit,
) {
    val isBlack = body == PodBody.BLACK
    val topLipColor = Color.Black.copy(alpha = if (isBlack) 0.6f else 0.25f)
    val bottomLipColor = Color.White.copy(alpha = if (isBlack) 0.12f else 0.9f)

    Box(
        modifier = modifier.drawBehind {
            val corner = CornerRadius(16.dp.toPx())
            val topLipPx = 1.5.dp.toPx()
            val bottomLipPx = 1.dp.toPx()

            drawRoundRect(
                color = topLipColor,
                topLeft = Offset(0f, -topLipPx),
                size = size,
                cornerRadius = corner,
            )
            drawRoundRect(
                color = bottomLipColor,
                topLeft = Offset(0f, bottomLipPx),
                size = size,
                cornerRadius = corner,
            )
            drawRoundRect(
                color = Color(0xFF0D0D0F),
                cornerRadius = corner,
            )
        },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(WellShape)
                .drawWithContent {
                    drawContent()
                    val shadowH = 10.dp.toPx()
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent),
                            startY = 0f,
                            endY = shadowH,
                        ),
                        size = Size(size.width, shadowH),
                    )
                }
                .padding(7.dp),
        ) {
            // The LCD content gets its own layer so per-frame screen animations (lyrics, scrolling)
            // redraw only the screen, not the body, wheel and gloss around it.
            Box(modifier = Modifier.fillMaxSize().clip(LcdShape)) {
                Box(modifier = Modifier.fillMaxSize().graphicsLayer(), content = screen)
                Box(modifier = Modifier.matchParentSize().graphicsLayer().drawBehind { drawLcdOverlay() })
            }
        }
    }
}

private fun DrawScope.drawPodBody(body: PodBody) {
    val baseBrush = when (body) {
        PodBody.WHITE -> Brush.verticalGradient(
            0f to Color(0xFFFBFBFA),
            0.55f to Color(0xFFECEBE8),
            1f to Color(0xFFDCDBD7),
        )
        PodBody.BLACK -> Brush.verticalGradient(
            0f to Color(0xFF2A2A2D),
            0.60f to Color(0xFF151517),
            1f to Color(0xFF0B0B0C),
        )
        PodBody.SILVER -> Brush.verticalGradient(
            0f to Color(0xFFD9DADE),
            0.55f to Color(0xFFB9BBC0),
            1f to Color(0xFF9FA1A7),
        )
    }
    drawRect(baseBrush)

    val highlightAlpha = when (body) {
        PodBody.WHITE -> 0.85f
        PodBody.BLACK -> 0.16f
        PodBody.SILVER -> 0.65f
    }
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(Color.White.copy(alpha = highlightAlpha), Color.Transparent),
            center = Offset(size.width * 0.30f, 0f),
            radius = (size.width * 1.2f).coerceAtLeast(1f),
        ),
    )

    if (body == PodBody.SILVER) {
        val stepPx = 3.dp.toPx()
        val brushColor = Color.White.copy(alpha = 0.05f)
        var x = 0f
        while (x < size.width) {
            drawLine(
                color = brushColor,
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = 1f,
            )
            x += stepPx
        }
    }

    // Glossy diagonal sweep along 118 deg (top-left to bottom-right: sin(118) ~ 0.8829, -cos(118) ~ 0.4695)
    val sweepAlpha = if (body == PodBody.BLACK) 0.07f else 0.22f
    val ux = 0.8829f
    val uy = 0.4695f
    val proj = size.width * ux + size.height * uy
    drawRect(
        brush = Brush.linearGradient(
            0.30f to Color.Transparent,
            0.38f to Color.White.copy(alpha = sweepAlpha),
            0.46f to Color.Transparent,
            start = Offset.Zero,
            end = Offset(ux * proj, uy * proj),
        ),
    )

    // No edge rim: the phone itself is the device, so the body runs edge to edge.
}

private fun DrawScope.drawLcdOverlay() {
    drawRect(
        brush = Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.16f),
            0.38f to Color.Transparent,
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        ),
    )

    val edge = 14.dp.toPx()
    val shadowColor = Color.Black.copy(alpha = 0.25f)
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(shadowColor, Color.Transparent),
            startY = 0f,
            endY = edge,
        ),
        size = Size(size.width, edge),
    )
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color.Transparent, shadowColor),
            startY = (size.height - edge).coerceAtLeast(0f),
            endY = size.height,
        ),
        topLeft = Offset(0f, (size.height - edge).coerceAtLeast(0f)),
        size = Size(size.width, edge),
    )
    drawRect(
        brush = Brush.horizontalGradient(
            colors = listOf(shadowColor, Color.Transparent),
            startX = 0f,
            endX = edge,
        ),
        size = Size(edge, size.height),
    )
    drawRect(
        brush = Brush.horizontalGradient(
            colors = listOf(Color.Transparent, shadowColor),
            startX = (size.width - edge).coerceAtLeast(0f),
            endX = size.width,
        ),
        topLeft = Offset((size.width - edge).coerceAtLeast(0f), 0f),
        size = Size(edge, size.height),
    )
}

private fun wordmarkColor(body: PodBody): Color = when (body) {
    PodBody.WHITE -> Color(0xFFB9B9B5)
    PodBody.SILVER -> Color(0xFFF2F2F2).copy(alpha = 0.7f)
    PodBody.BLACK -> Color(0xFF4A4A4F)
}
