package com.anshbhatt.dotmusic.android.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/*
 * Signature page headers for the phone: a compact poster. The title once, big and bold at the
 * top; the artwork beside the details (an album's record sliding out of its sleeve); the
 * buttons under them. About a third of the screen. No colour wash from the artwork.
 */

/** [words] on [count] lines, cut where the longest line comes out shortest. */
internal fun cutLines(words: List<String>, count: Int): List<String> {
    var best: List<String> = listOf(words.joinToString(" "))
    var bestLongest = Int.MAX_VALUE
    // Every way to cut the words into so many lines; few words, so trying them all is cheap.
    fun cut(from: Int, left: Int, acc: List<String>) {
        if (left == 1) {
            val lines = acc + words.subList(from, words.size).joinToString(" ")
            val longest = lines.maxOf { it.length }
            if (longest < bestLongest) {
                bestLongest = longest
                best = lines
            }
            return
        }
        for (end in from + 1..words.size - left + 1) {
            cut(end, left - 1, acc + words.subList(from, end).joinToString(" "))
        }
    }
    cut(0, count.coerceIn(1, words.size), emptyList())
    return best
}

/** Parts of the details line that the label already says ("2026" twice) are dropped. */
internal fun detailsWithout(label: String?, meta: String): String {
    if (label.isNullOrBlank()) return meta
    val said = label.lowercase()
    return meta.split(Regex("\\s+[•·]\\s+")).map { it.trim() }
        .filter { it.isNotEmpty() && !said.contains(it.lowercase()) }
        .joinToString("  ·  ")
}

/** Artist page: the name big at the top, the round photo beside the subscriber count. */
@Composable
fun ArtistPoster(
    name: String,
    subscribers: String,
    image: String?,
    modifier: Modifier = Modifier,
    /** What the page was opened with, shown until [image] is there. */
    firstImage: String? = null,
    /** While the page is still loading: placeholders where words are missing. */
    pulse: State<Float>? = null,
    titleModifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 4.dp)) {
        PosterTitle(name, pulse, titleModifier)
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            ArtOr(
                cropped(image, 320, 320), sign = Icons.Rounded.Person, signSize = 40.dp, under = thumb(firstImage, 320),
                modifier = Modifier.size(96.dp).clip(CircleShape),
            )
            Spacer(Modifier.width(16.dp))
            if (subscribers.isNotBlank()) {
                Text(subscribers, style = DotText.Label.copy(color = Dot.Text2, lineHeight = 18.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            } else if (pulse != null) {
                Spacer(Modifier.width(110.dp).height(13.dp).skeleton(pulse, cardShape(5.dp)))
            }
        }
    }
}

/** The page's title as a poster, or two bars in its place while nobody knows it yet. */
@Composable
private fun PosterTitle(text: String, pulse: State<Float>?, modifier: Modifier) {
    if (text.isNotBlank() || pulse == null) {
        BigTitle(text, PosterLook, modifier)
        return
    }
    Column(modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Spacer(Modifier.fillMaxWidth(0.72f).height(42.dp).skeleton(pulse, cardShape(12.dp)))
        Spacer(Modifier.fillMaxWidth(0.46f).height(42.dp).skeleton(pulse, cardShape(12.dp)))
    }
}

/**
 * Album and playlist page: the title big at the top, then the cover as a sleeve with a black
 * record sliding half out of it, beside the details; the buttons under them. Same parameters
 * as the old [PlaylistHero].
 */
@Composable
fun SleevePoster(
    label: String?,
    title: String,
    meta: String,
    image: String?,
    enabled: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    modifier: Modifier = Modifier,
    kind: String = "Playlist",
    /** What the page was opened with, shown until [image] is there. */
    firstImage: String? = null,
    /** While the page is still loading: placeholders where words are missing. */
    pulse: State<Float>? = null,
    titleModifier: Modifier = Modifier,
    extras: @Composable RowScope.() -> Unit = {},
) {
    val cover = 124.dp
    // Said once: no "PLAYLIST" over a label that already says Playlist, no repeated year.
    val showKind = label?.contains(kind, ignoreCase = true) != true
    val details = detailsWithout(label, meta)
    Column(modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 8.dp)) {
        PosterTitle(title, pulse, titleModifier)
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Sleeve(image = image, firstImage = firstImage, size = cover, enabled = enabled, onPlay = onPlay)
            // Room for the record that slides out to the right.
            Spacer(Modifier.width(cover * 0.34f + 14.dp))
            Column(Modifier.weight(1f)) {
                if (showKind) {
                    Text(
                        text = kind.uppercase(),
                        fontFamily = Geist,
                        fontSize = DotType.Xs,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.1.em,
                        color = Dot.Text2,
                    )
                    Spacer(Modifier.height(5.dp))
                }
                if (!label.isNullOrBlank()) {
                    Text(
                        text = if (isAlbum(kind)) artistLinks(label) else AnnotatedString(label),
                        fontFamily = Geist,
                        fontSize = DotType.Base,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Dot.Text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                } else if (pulse != null) {
                    Spacer(Modifier.width(96.dp).height(13.dp).skeleton(pulse, cardShape(5.dp)))
                    Spacer(Modifier.height(8.dp))
                }
                if (details.isNotBlank()) {
                    Text(
                        text = wrapAfterDots(details),
                        fontFamily = Geist,
                        fontSize = DotType.Sm,
                        lineHeight = 17.sp,
                        color = Dot.Text2,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else if (pulse != null) {
                    Spacer(Modifier.width(72.dp).height(11.dp).skeleton(pulse, cardShape(5.dp)))
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            // The main action: the page's ink, solid.
            RoundPlay(Icons.Rounded.PlayArrow, "Play", onPlay, size = 56.dp, enabled = enabled)
            Spacer(Modifier.width(12.dp))
            RoundAction(
                icon = Icons.Rounded.Shuffle,
                contentDescription = "Shuffle",
                filled = false,
                enabled = enabled,
                onClick = onShuffle,
            )
            Spacer(Modifier.width(8.dp))
            extras()
        }
    }
}

/** The cover with its record: the record slides out to the right and turns as it comes. */
@Composable
private fun Sleeve(image: String?, firstImage: String?, size: Dp, enabled: Boolean, onPlay: () -> Unit) {
    val out = remember { Animatable(0f) }
    LaunchedEffect(Unit) { out.animateTo(1f, tween(900, delayMillis = 150, easing = Motion.EnterEase)) }
    val sizePx = with(LocalDensity.current) { size.toPx() }
    val accent = Dot.Red
    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(
            modifier = Modifier
                .size(size * 0.92f)
                .graphicsLayer {
                    translationX = sizePx * 0.30f * out.value
                    rotationZ = -40f * (1f - out.value)
                },
        ) {
            val c = center
            val r = this.size.minDimension / 2f
            drawCircle(Color(0xFF111113), radius = r, center = c)
            // Grooves.
            var gr = r * 0.97f
            while (gr > r * 0.34f) {
                drawCircle(Color(0xFF1C1C1F), radius = gr, center = c, style = Stroke(width = 1.2f))
                gr -= r * 0.045f
            }
            // The sheen that catches the light.
            drawArc(
                color = Color.White.copy(alpha = 0.07f),
                startAngle = -70f,
                sweepAngle = 26f,
                useCenter = true,
                topLeft = Offset(c.x - r, c.y - r),
                size = this.size,
            )
            drawArc(
                color = Color.White.copy(alpha = 0.05f),
                startAngle = 110f,
                sweepAngle = 22f,
                useCenter = true,
                topLeft = Offset(c.x - r, c.y - r),
                size = this.size,
            )
            // On a dark page the record would melt into it.
            drawCircle(Color.White.copy(alpha = 0.10f), radius = r - 0.5.dp.toPx(), center = c, style = Stroke(width = 1.dp.toPx()))
            // The label in the accent, and the hole.
            drawCircle(accent, radius = r * 0.3f, center = c)
            drawCircle(Color(0xFF0D0D0E), radius = r * 0.035f, center = c)
        }
        // A tap on the cover plays too; the button beside it is the one that says so.
        ArtOr(
            thumb(image, 500), sign = Icons.Rounded.MusicNote, signSize = 44.dp, under = thumb(firstImage, 500),
            modifier = Modifier
                .size(size)
                .cutOnce(SquircleShape(22.dp))
                .background(Dot.Elevated)
                .clickable(enabled = enabled, onClick = onPlay)
                .clearAndSetSemantics { },
        )
    }
}
