package com.anshbhatt.dotmusic.android.ui

import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Build
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * How a page's title is set. Sizes are in sp. [enough] is a size that is good enough to stop at:
 * the title takes the fewest of [lines] that reach it.
 */
internal data class TitleLook(
    val weight: FontWeight,
    val smallest: Float,
    val largest: Float,
    val enough: Float,
    /** How many lines to try for so many words, the best first. */
    val lines: (words: Int) -> List<Int>,
    val align: TextAlign = TextAlign.Start,
)

/** Signature's poster: short titles on two lines, longer ones on three, as large as they fit. */
internal val PosterLook = TitleLook(FontWeight.Black, smallest = 32f, largest = 60f, enough = 60f, lines = { listOf(posterLines(it)) })

/** Glass, under a cover: one line where it can be. */
internal val CoverTitleLook = TitleLook(FontWeight.SemiBold, smallest = 24f, largest = 34f, enough = 29f, lines = { listOf(1, 2, 3) }, align = TextAlign.Center)

/** Glass, an artist's name over their photo. */
internal val ArtistNameLook = TitleLook(FontWeight.SemiBold, smallest = 36f, largest = 72f, enough = 54f, lines = { listOf(1, 2, 3) })

/** Pages without a picture, like Library and Settings. */
internal val PlainTitleLook = TitleLook(FontWeight.SemiBold, smallest = 26f, largest = 34f, enough = 30f, lines = { listOf(1, 2, 3) })

/**
 * A page's title, as large as its lines allow and never cut: a short one fills the width, a long
 * one is read to its end. One that starts at the left has each line moved by the white space
 * inside its first letter: an "A" and an "H" under it stand in line, with each other and with
 * what is under them.
 */
@Composable
internal fun BigTitle(text: String, look: TitleLook, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        // The app's font may still be on its way: when it arrives, the title is measured again.
        val font by LocalFontFamilyResolver.current.resolve(Geist, look.weight)
        val width = constraints.maxWidth.toFloat()
        val spacing = if (titleTightens(text)) -0.04f else 0f
        val style = TextStyle(
            fontFamily = Geist,
            fontWeight = look.weight,
            letterSpacing = spacing.em,
            textAlign = look.align,
            color = Dot.Text,
        )
        val plan = remember(text, look, width, density, font) {
            with(density) {
                val probe = style.copy(fontSize = 100f.toSp())
                titlePlan(text, width, look.smallest.sp.toPx(), look.largest.sp.toPx(), look.enough.sp.toPx(), look.lines) {
                    measurer.measure(it, probe, softWrap = false, maxLines = 1).size.width.toFloat()
                }
            }
        }
        val lines = plan.text.split('\n')
        val indents = remember(plan, font) {
            lines.map { if (look.align == TextAlign.Start) (inkStart(it, font as? Typeface, spacing) * plan.size).roundToInt() else 0 }
        }
        val leading = titleLeading(plan.text)
        val set = with(density) {
            style.copy(
                fontSize = plan.size.toSp(),
                lineHeight = leading.em,
                lineBreak = LineBreak.Heading,
                hyphens = if (plan.wraps) Hyphens.Auto else Hyphens.None,
            )
        }
        Layout(
            content = { for (line in lines) Text(line, style = set, softWrap = plan.wraps) },
            modifier = Modifier.fillMaxWidth().clearAndSetSemantics {
                heading()
                this.text = AnnotatedString(text)
            },
        ) { measurables, limits ->
            val step = ceil(plan.size * leading).toInt()
            val placed = measurables.map { it.measure(limits.copy(minHeight = 0)) }
            layout(limits.maxWidth, placed.first().height + step * (placed.size - 1)) {
                placed.forEachIndexed { i, line -> line.placeRelative(-indents[i], step * i) }
            }
        }
    }
}

/** The white space before a line's first ink, in ems. */
private fun inkStart(line: String, font: Typeface?, spacing: Float): Float {
    if (line.isBlank()) return 0f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = font
        textSize = 1000f
    }
    val ink = Rect().also { paint.getTextBounds(line, 0, line.length, it) }
    // Until Android 15 half of the space between letters also stood before the first one.
    val before = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) spacing / 2f else 0f
    return (ink.left / 1000f + before).coerceIn(-0.04f, 0.12f)
}
