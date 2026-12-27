package com.anshbhatt.dotmusic.android.ui.kinetic

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.anshbhatt.dotmusic.android.data.lyrics.LyricLine
import com.anshbhatt.dotmusic.android.ui.LocalReduceEffects
import kotlin.math.roundToInt
import kotlin.math.sin

private const val WORD_LEAD_SEC = 0.03
private const val WORD_ENTER_SEC = 0.32
private const val FUTURE_ALPHA = 0.30f
private const val INTERLUDE_GAP_SEC = 3.0
private const val HERO_SCALE = 1.08f

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KineticLyricsView(
    lines: List<LyricLine>,
    positionMs: Long,
    isPlaying: Boolean,
    offsetSec: Double,
    accent: Color = Color.White,
    modifier: Modifier = Modifier,
) {
    val words = remember(lines) { if (lines.any { it.words.isNotEmpty() }) KineticWords.buildKineticWords(lines) else KineticWords.buildLineUnits(lines) }
    val track = remember(words) { KineticMotion.buildMotionTrack(words, MotionOptions()) }

    var anchorMs by remember { mutableLongStateOf(positionMs) }
    var anchorNanos by remember { mutableLongStateOf(System.nanoTime()) }
    val latestOffset by rememberUpdatedState(offsetSec)
    val t = remember { mutableDoubleStateOf(positionMs / 1000.0 + offsetSec) }

    LaunchedEffect(positionMs, isPlaying, offsetSec) {
        anchorMs = positionMs
        anchorNanos = System.nanoTime()
        if (!isPlaying) {
            t.doubleValue = positionMs / 1000.0 + offsetSec
        }
    }

    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        while (true) {
            withFrameNanos { now ->
                t.doubleValue = (anchorMs + (now - anchorNanos) / 1e6) / 1000.0 + latestOffset
            }
        }
    }

    val script = remember(lines) { LyricScript.detectAll(lines.map { it.text }) }
    val font = lyricFont(script)
    val groups = remember(words) { words.indices.groupBy { words[it].line }.toSortedMap().values.toList() }

    val active by remember(track) { derivedStateOf { KineticMotion.leadIndex(track, t.doubleValue) } }
    val activeGroup by remember(track, groups) {
        derivedStateOf {
            groups.indexOfFirst { active in it }.let { if (it >= 0) it else groups.indexOfLast { g -> g.first() <= active } }
        }
    }

    val isInterlude by remember(groups, words) {
        derivedStateOf {
            if (activeGroup < 0) {
                true
            } else {
                val curEnd = words[groups[activeGroup].last()].end
                val nextStart = groups.getOrNull(activeGroup + 1)?.let { words[it.first()].start }
                nextStart != null && t.doubleValue > curEnd + 0.3 && (nextStart - curEnd) > INTERLUDE_GAP_SEC
            }
        }
    }

    val reduceEffects = LocalReduceEffects.current
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds(),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (groups.isEmpty()) return@BoxWithConstraints

        val isLandscape = maxWidth > maxHeight
        val mainSize = if (isLandscape) 26.sp else 30.sp
        val nextSize = if (isLandscape) 17.sp else 19.sp
        val wordGap = with(density) { (mainSize * 0.28f).toDp() }
        val nextGroup = groups.getOrNull(activeGroup + 1)

        Column(
            modifier = Modifier.padding(horizontal = 28.dp),
        ) {
            AnimatedContent(
                targetState = if (isInterlude) -1 else activeGroup,
                transitionSpec = {
                    if (reduceEffects) {
                        fadeIn(tween(200)) togetherWith fadeOut(tween(160)) using SizeTransform(clip = false)
                    } else {
                        (slideInVertically(spring(dampingRatio = 0.86f, stiffness = 300f)) { it / 2 } + fadeIn(tween(260))) togetherWith
                            (slideOutVertically(spring(dampingRatio = 0.9f, stiffness = 320f)) { -it / 2 } + fadeOut(tween(200))) using
                            SizeTransform(clip = false)
                    }
                },
                label = "line",
            ) { g ->
                if (g < 0 || g !in groups.indices) {
                    InterludeDots(timeProvider = { t.doubleValue })
                } else {
                    val wordIndices = groups[g]
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(wordGap),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        for (i in wordIndices) {
                            val word = words[i]
                            val ci = if (i in 0 until track.n) track.cardOf[i] else -1
                            val isHero = ci in track.cards.indices && track.cards[ci].hero == i
                            val wordColor = if (isHero && i <= active) accent else Color.White

                            Text(
                                text = word.text,
                                fontFamily = font,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = mainSize,
                                lineHeight = 1.3.em,
                                color = wordColor,
                                softWrap = false,
                                maxLines = 1,
                                modifier = Modifier
                                    .then(
                                        if (isHero && !reduceEffects) {
                                            Modifier.layout { measurable, constraints ->
                                                val placeable = measurable.measure(constraints)
                                                val extra = (placeable.width * (HERO_SCALE - 1f)).roundToInt()
                                                layout(placeable.width + extra, placeable.height) { placeable.place(0, 0) }
                                            }
                                        } else Modifier,
                                    )
                                    .graphicsLayer {
                                    transformOrigin = TransformOrigin(0f, 1f)
                                    val time = t.doubleValue
                                    val start = word.start - WORD_LEAD_SEC
                                    if (time < start) {
                                        alpha = FUTURE_ALPHA
                                        translationY = 0f
                                        scaleX = 1f
                                        scaleY = 1f
                                    } else {
                                        val rawP = ((time - start) / WORD_ENTER_SEC).toFloat().coerceIn(0f, 1f)
                                        val p = FastOutSlowInEasing.transform(rawP)
                                        alpha = FUTURE_ALPHA + (1f - FUTURE_ALPHA) * p
                                        if (reduceEffects) {
                                            translationY = 0f
                                            scaleX = 1f
                                            scaleY = 1f
                                        } else {
                                            translationY = (1f - p) * 10.dp.toPx()
                                            val targetScale = if (isHero) HERO_SCALE else 1f
                                            val s = 0.96f + (targetScale - 0.96f) * p
                                            scaleX = s
                                            scaleY = s
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }

            if (nextGroup != null) {
                Spacer(Modifier.height(18.dp))
                Text(
                    text = nextGroup.joinToString(" ") { words[it].text },
                    fontFamily = font,
                    fontWeight = FontWeight.Medium,
                    fontSize = nextSize,
                    lineHeight = 1.3.em,
                    color = Color.White.copy(alpha = 0.32f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun InterludeDots(timeProvider: () -> Double) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(3) { i ->
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .drawBehind {
                        val time = timeProvider()
                        val a = (0.25 + 0.5 * maxOf(0.0, sin(time * 4.0 - i))).toFloat()
                        drawCircle(color = Color.White.copy(alpha = a))
                    },
            )
        }
    }
}
