package com.anshbhatt.dotmusic.android.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * Always one line. If the text fits it sits still at [align]; if it is longer, it slides to its
 * end, waits, slides back, waits, and repeats, so the layout below never moves. Where it runs
 * out of the line it fades away, so no letter is ever cut in half.
 */
@Composable
fun BounceMarquee(
    text: AnnotatedString,
    style: TextStyle,
    modifier: Modifier = Modifier,
    align: Alignment.Horizontal = Alignment.CenterHorizontally,
    /** False while it can't be seen: then it stands still at its start. */
    moves: Boolean = true,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val boxWidth = constraints.maxWidth
        var textWidth by remember(text) { mutableIntStateOf(0) }
        val overflow = (textWidth - boxWidth).coerceAtLeast(0)
        val shift = remember(text) { Animatable(0f) }
        val edges = when {
            // Not measured yet.
            textWidth == 0 -> Modifier.clipToBounds()
            overflow > 0 -> Modifier.fadeEdges(hiddenStart = { -shift.value }, hiddenEnd = { overflow + shift.value })
            else -> Modifier
        }
        val pxPerSecond = with(LocalDensity.current) { 36.dp.toPx() }
        val held = LocalHeldStill.current
        LaunchedEffect(text, overflow, moves, held) {
            shift.snapTo(0f)
            if (overflow <= 0 || !moves) return@LaunchedEffect
            val ms = (overflow / pxPerSecond * 1000f).toInt().coerceAtLeast(700)
            // Held still, it stops where it is and goes on from there.
            snapshotFlow(held).collectLatest { still ->
                while (!still) {
                    delay(1600)
                    shift.animateTo(-overflow.toFloat(), tween(ms, easing = LinearEasing))
                    delay(1600)
                    shift.animateTo(0f, tween(ms, easing = LinearEasing))
                }
            }
        }
        Text(
            text = text,
            style = style,
            maxLines = 1,
            softWrap = false,
            onTextLayout = { textWidth = it.size.width },
            // Fill the line first so a short text can be centred in it.
            modifier = edges
                .fillMaxWidth()
                .wrapContentWidth(
                    align = if (overflow > 0) Alignment.Start else align,
                    unbounded = true,
                )
                .graphicsLayer { translationX = shift.value },
        )
    }
}

/** Fades the ends of a line where text continues past them: the more is hidden, the wider, up to a point. */
private fun Modifier.fadeEdges(hiddenStart: () -> Float, hiddenEnd: () -> Float): Modifier = this
    .graphicsLayer {
        clip = true
        compositingStrategy = CompositingStrategy.Offscreen
    }
    .drawWithContent {
        drawContent()
        val most = 22.dp.toPx()
        val start = hiddenStart().coerceIn(0f, most)
        val end = hiddenEnd().coerceIn(0f, most)
        if (start > 0.5f) {
            drawRect(
                Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), endX = start),
                size = Size(start, size.height),
                blendMode = BlendMode.DstIn,
            )
        }
        if (end > 0.5f) {
            val from = size.width - end
            drawRect(
                Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = from, endX = size.width),
                topLeft = Offset(from, 0f),
                size = Size(end, size.height),
                blendMode = BlendMode.DstIn,
            )
        }
    }
