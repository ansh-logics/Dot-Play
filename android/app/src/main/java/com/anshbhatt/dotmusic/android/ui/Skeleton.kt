package com.anshbhatt.dotmusic.android.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * Quiet placeholders in the shape of what is loading, so a page doesn't jump when it arrives.
 * They breathe slowly, all together, and only their opacity changes. With reduced effects they
 * stand still.
 */

/** One clock for all the placeholders of a page. */
@Composable
fun rememberSkeletonPulse(): State<Float> {
    if (LocalReduceEffects.current) return remember { mutableFloatStateOf(0.5f) }
    return rememberInfiniteTransition(label = "skeleton").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
        label = "skeletonPulse",
    ).standsStill()
}

/** Something still to come, in the shape it will have. */
fun Modifier.skeleton(pulse: State<Float>, shape: Shape): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    onDrawBehind { drawOutline(outline, Dot.Text, alpha = 0.06f + 0.06f * pulse.value) }
}

/** Song rows still to come. */
@Composable
fun SkeletonRows(count: Int, modifier: Modifier = Modifier, pulse: State<Float> = rememberSkeletonPulse()) {
    Column(modifier.clearAndSetSemantics { contentDescription = "Loading" }) {
        repeat(count) { i ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
                Spacer(Modifier.size(56.dp).skeleton(pulse, cardShape(10.dp)))
                Column(Modifier.padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Uneven lengths, like real titles.
                    Spacer(Modifier.width((120 + (i * 47) % 90).dp).height(13.dp).skeleton(pulse, cardShape(5.dp)))
                    Spacer(Modifier.width((70 + (i * 31) % 60).dp).height(11.dp).skeleton(pulse, cardShape(5.dp)))
                }
            }
        }
    }
}

/** A row of cards still to come. */
@Composable
fun SkeletonCards(size: Dp, count: Int, modifier: Modifier = Modifier, pulse: State<Float> = rememberSkeletonPulse()) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier.padding(horizontal = 16.dp).clearAndSetSemantics { contentDescription = "Loading" },
    ) {
        repeat(count) { i ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Spacer(Modifier.size(size).skeleton(pulse, cardShape(20.dp)))
                Spacer(Modifier.width(size * (0.55f + (i * 0.17f) % 0.35f)).height(12.dp).skeleton(pulse, cardShape(5.dp)))
                Spacer(Modifier.width(size * 0.4f).height(10.dp).skeleton(pulse, cardShape(5.dp)))
            }
        }
    }
}
