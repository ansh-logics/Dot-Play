package com.anshbhatt.dotmusic.android.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Indication
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.anshbhatt.dotmusic.android.data.lyrics.LyricLine
import com.anshbhatt.dotmusic.android.data.lyrics.LyricWord
import kotlin.math.roundToInt

/*
 * Lyrics that follow a shape beside them. A line is broken into its rows once, and each of them is a picture of
 * its own that starts where the shape is at its height. So while the shape or the lines move, the rows
 * only move to the side: nothing is set or drawn anew.
 */

/** From the words to the edge of what a finger can touch of them, in dp. */
private const val TOUCH = 10f

/** One row of a line: its words, set by themselves, and how far down in the line it stands. */
private class LyricRow(val layout: TextLayoutResult, val top: Float, val words: List<Pair<LyricWord, Path>>) {
    val baseline: Float get() = top + layout.firstBaseline
}

private class BrokenLine(val text: AnnotatedString, val height: Int, val rows: List<LyricRow>)

private fun TextMeasurer.breakUp(line: LyricLine, style: TextStyle, width: Int): BrokenLine {
    val text = lyricWords(line, style.fontSize)
    val whole = measure(text, style, constraints = Constraints(maxWidth = width))
    // The first letter of each word in the line; a word that is broken is in both of its rows.
    var at = 0
    val starts = line.words.map { word -> at.also { at += word.text.length } }
    return BrokenLine(
        text,
        whole.size.height,
        List(whole.lineCount) { r ->
            val from = whole.getLineStart(r)
            val to = whole.getLineEnd(r, visibleEnd = true).coerceAtLeast(from)
            val row = measure(text.subSequence(from, to), style, softWrap = false, maxLines = 1)
            LyricRow(
                layout = row,
                top = whole.getLineBaseline(r) - row.firstBaseline,
                words = line.words.mapIndexedNotNull { i, word ->
                    val a = maxOf(starts[i], from) - from
                    val b = minOf(starts[i] + word.text.length, to) - from
                    if (b > a) word to row.getPathForRange(a, b) else null
                },
            )
        },
    )
}

@Composable
internal fun LyricRows(
    line: LyricLine,
    isActive: Boolean,
    synced: Boolean,
    timeSec: () -> Double,
    offset: Double,
    setting: LyricSetting,
    along: (baseline: Float, width: Float) -> Float,
    /** Where this line is seen in the view, in pixels. */
    top: () -> Float,
    measurer: TextMeasurer,
    onClick: (() -> Unit)?,
    onClickLabel: String? = null,
    indication: Indication? = LocalIndication.current,
) {
    val ink = LocalLyricInk.current ?: Dot.Text
    val emphasis by animateFloatAsState(if (isActive) 1f else 0f, spring(dampingRatio = 0.9f, stiffness = 220f), label = "lineEmphasis")
    // Without times no line is the one being sung.
    val strength: () -> Float = { if (synced) setting.waiting + (1f - setting.waiting) * emphasis else 0.9f }
    val density = LocalDensity.current
    val broken = remember(line, setting, density, measurer) {
        measurer.breakUp(line, setting.styleOf(line), with(density) { setting.wide.roundToPx() })
    }
    val seenAt by rememberUpdatedState(top)
    val x: Density.(LyricRow) -> Float = { along(seenAt() + setting.gap.toPx() + it.baseline, it.layout.size.width.toFloat()) }
    val first = broken.rows.first()
    val press = remember { MutableInteractionSource() }
    Layout(
        content = {
            // What a finger can touch lies under the rows, so they may stick out of it.
            Spacer(
                Modifier
                    .then(if (onClick != null) Modifier.clip(TouchShape).clickable(press, indication, onClickLabel = onClickLabel, onClick = onClick) else Modifier)
                    .semantics { text = broken.text },
            )
            for (row in broken.rows) Spacer(
                Modifier
                    .graphicsLayer {
                        translationX = x(row) - x(first)
                        alpha = strength()
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }
                    .drawBehind {
                        if (!isActive || row.words.isEmpty()) {
                            drawText(row.layout, color = ink)
                            return@drawBehind
                        }
                        // Words not sung yet stay as strong as the whole line was while it waited.
                        drawText(row.layout, color = ink, alpha = setting.waiting / strength())
                        val t = timeSec() + offset
                        for ((word, path) in row.words) {
                            val p = ((t - word.start) / (word.end - word.start).coerceAtLeast(0.12)).toFloat().coerceIn(0f, 1f)
                            val sung = 1f - (1f - p) * (1f - p)
                            if (sung > 0f) clipPath(path) { drawText(row.layout, color = ink, alpha = if (word.background) sung * 0.5f else sung) }
                        }
                    },
            )
        },
        // The line goes with its first row.
        modifier = Modifier.graphicsLayer { translationX = x(first) - TOUCH.dp.toPx() },
    ) { parts, _ ->
        val side = TOUCH.dp.roundToPx()
        val gap = setting.gap.toPx()
        val width = setting.wide.roundToPx() + 2 * side
        val height = (broken.height + 2f * gap).roundToInt()
        val touch = parts[0].measure(Constraints.fixed(width, height))
        val rows = broken.rows.mapIndexed { i, row -> parts[i + 1].measure(Constraints.fixed(row.layout.size.width, row.layout.size.height)) }
        layout(width, height, mapOf(FirstBaseline to (gap + first.baseline).roundToInt())) {
            touch.place(0, 0)
            rows.forEachIndexed { i, row -> row.place(side, (gap + broken.rows[i].top).roundToInt()) }
        }
    }
}

private val TouchShape = RoundedCornerShape(12.dp)

/** One row of anything else between those lines: it starts beside the shape as well. */
internal fun Modifier.beside(along: (baseline: Float, width: Float) -> Float, setting: LyricSetting, top: () -> Float): Modifier =
    graphicsLayer { translationX = along(top() + setting.gap.toPx() + size.height * 0.77f, 0f) }
