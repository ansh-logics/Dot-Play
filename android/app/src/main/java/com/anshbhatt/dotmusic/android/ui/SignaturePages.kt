package com.anshbhatt.dotmusic.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/*
 * What pages made of cards look like in Signature (the desktop's signature-settings.css and
 * signature-together.css, phone size): plain surface cards with no border, and on Listen Together
 * a poster word and big faded step numbers. The other looks have panes instead.
 */

/** The card behind a group: a plain surface in Signature, a pane in Glass, a panel in the other looks. */
@Composable
fun Modifier.pageCard(classic: Shape): Modifier =
    if (LocalSkin.current == Skin.SIGNATURE) cornersOn(24.dp) { Dot.Black }.background(Dot.Surface) else glass(classic, 1.1f)

/** A word written huge and faint across the screen width, like the desktop posters. */
@Composable
fun PosterWord(text: String, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val measurer = rememberTextMeasurer()
        val probe = TextStyle(fontFamily = Geist, fontSize = 100.sp, fontWeight = FontWeight.Black, letterSpacing = (-0.05).em)
        val maxWidth = constraints.maxWidth
        val sizeSp = remember(text, maxWidth) {
            val w = measurer.measure(text, probe, softWrap = false, maxLines = 1).size.width.coerceAtLeast(1)
            (100f * maxWidth / w).coerceIn(40f, 120f)
        }
        Text(
            text = text,
            color = Dot.Text.copy(alpha = 0.09f),
            style = probe.copy(fontSize = sizeSp.sp, lineHeight = (sizeSp * 0.9f).sp),
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun TogetherSteps(modifier: Modifier = Modifier) = NumberedSteps(
    title = "How it works",
    steps = listOf(
        "Start a room and share the invite.",
        "Friends open it in dot(.)music, on a phone or a computer.",
        "Everyone hears the same song at the same time.",
    ),
    modifier = modifier,
)

/** What to do, step by step: big faded numbers on the page in Signature, a pane of them elsewhere. */
@Composable
internal fun NumberedSteps(title: String, steps: List<String>, modifier: Modifier = Modifier) {
    val poster = LocalSkin.current == Skin.SIGNATURE
    Column(if (poster) modifier.fillMaxWidth() else modifier.fillMaxWidth().pageCard(cardShape(24.dp)).padding(horizontal = CardEdge, vertical = 18.dp)) {
        Text(title, style = DotText.CardTitle, modifier = Modifier.padding(bottom = if (poster) 6.dp else 10.dp).semantics { heading() })
        steps.forEachIndexed { i, step ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = if (poster) 2.dp else 7.dp)) {
                if (poster) FadedNumber(i + 1) else Disc(Modifier.size(34.dp)) { Text("${i + 1}", style = DotText.BodyStrong) }
                Spacer(Modifier.width(if (poster) 12.dp else 14.dp))
                Text(step, style = DotText.Body.copy(fontSize = DotType.Lg, lineHeight = 21.sp, color = Dot.Text2), modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun FadedNumber(number: Int) {
    Text(
        text = "$number",
        style = TextStyle(
            fontFamily = Geist,
            fontSize = 44.sp,
            lineHeight = 46.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = (-0.05).em,
            color = Dot.Text.copy(alpha = 0.16f),
        ),
        modifier = Modifier.widthIn(min = 36.dp),
    )
}
