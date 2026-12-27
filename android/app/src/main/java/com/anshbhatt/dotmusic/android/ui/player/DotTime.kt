package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.anshbhatt.dotmusic.android.ui.DotText
import com.anshbhatt.dotmusic.android.ui.formatTime
import kotlin.math.roundToInt

/** A running time in dots. It is only laid out again when its text changes. */
@Composable
fun DotTime(ms: () -> Long, modifier: Modifier = Modifier, color: Color = LocalPlayerLook.current.ink, size: TextUnit = 16.sp) {
    val text by remember(ms) { derivedStateOf { formatTime(ms()) } }
    DotTime(text, modifier, color, size)
}

/**
 * A time in dots. The font's own colon is two small crosses, which look like some other sign; here
 * it is two dots on the font's grid: a column is a tenth of the text size wide, a figure takes five
 * and an empty one. The dots are thin, so the quieter one of two times is stronger than other quiet text.
 */
@Composable
fun DotTime(text: String, modifier: Modifier = Modifier, color: Color = LocalPlayerLook.current.ink.copy(alpha = 0.72f), size: TextUnit = 16.sp) {
    val figures = remember(text) {
        buildAnnotatedString { for (c in text) if (c == ':') withStyle(ColonRoom) { append(c) } else append(c) }
    }
    var baseline by remember { mutableFloatStateOf(0f) }
    Text(
        text = figures,
        style = DotText.Numeral.copy(fontSize = size, color = color),
        maxLines = 1,
        softWrap = false,
        onTextLayout = { baseline = it.firstBaseline },
        modifier = modifier
            .clearAndSetSemantics { contentDescription = text }
            // Without the empty column after the last figure the time lines up by its dots.
            .layout { measurable, constraints ->
                val p = measurable.measure(constraints)
                layout((p.width - size.toPx() / 10f).roundToInt().coerceAtLeast(0), p.height) { p.place(0, 0) }
            }
            .drawBehind {
                val cell = size.toPx() / 10f
                var x = 0f
                for (c in text) {
                    if (c != ':') {
                        x += 6 * cell
                        continue
                    }
                    for (row in 2..4 step 2) {
                        drawRect(color, Offset(x + cell / 8f, baseline - (row + 0.875f) * cell), Size(cell * 0.75f, cell * 0.75f))
                    }
                    x += 2 * cell
                }
            },
    )
}

/** Keeps two columns free for the colon: its dots and a gap. */
private val ColonRoom = SpanStyle(color = Color.Transparent, letterSpacing = (-0.4).em)
