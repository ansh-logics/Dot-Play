package com.anshbhatt.dotmusic.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * Signature: the faded word sits behind the carousel, a little above it, and the covers start low
 * enough to just meet the word's bottom. Both follow the screen height, so it fits on any phone.
 */
@Composable
fun TopPicksStage(enabled: Boolean, carousel: @Composable () -> Unit) {
    if (!enabled) {
        carousel()
        return
    }
    val h = LocalConfiguration.current.screenHeightDp.dp
    Box(Modifier.fillMaxWidth()) {
        TopPicksWord(Modifier.offset(y = -(h * 0.006f)))
        Box(Modifier.padding(top = h * 0.02f + 46.dp)) { carousel() }
    }
}

/** The huge faded "Top Picks" word above the carousel, fitted to the screen width (desktop's word, phone size). */
@Composable
fun TopPicksWord(modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
        val measurer = rememberTextMeasurer()
        val probe = TextStyle(fontFamily = Geist, fontSize = 100.sp, fontWeight = FontWeight.Black, letterSpacing = (-0.05).em)
        val maxWidth = constraints.maxWidth
        val sizeSp = remember(maxWidth) {
            val w = measurer.measure("Top Picks", probe, softWrap = false, maxLines = 1).size.width.coerceAtLeast(1)
            (100f * maxWidth / w).coerceIn(44f, 112f)
        }
        Text(
            text = "Top Picks",
            color = Dot.Text.copy(alpha = 0.09f),
            style = probe.copy(fontSize = sizeSp.sp, lineHeight = (sizeSp * 0.9f).sp),
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
