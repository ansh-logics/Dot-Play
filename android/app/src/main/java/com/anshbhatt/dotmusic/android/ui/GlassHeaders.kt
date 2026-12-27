package com.anshbhatt.dotmusic.android.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * Page headers in Glass (Plain and Cassette share them): the cover large in the middle over its
 * own light, and an artist's photo that melts into the page. Only drawing follows the scroll.
 */

/**
 * The top of a playlist or album. The cover starts beside the back button; while the page
 * scrolls it steps back and fades, and the slim bar takes over. [pulse] is there while the page
 * is loading: everything keeps its place, and what isn't known yet is a quiet bar.
 */
@Composable
internal fun CoverHeader(
    head: PageHead,
    firstArt: String?,
    scroll: HeaderScroll,
    pulse: State<Float>?,
    actions: @Composable RowScope.() -> Unit,
) {
    val screen = LocalConfiguration.current
    val side = minOf(screen.screenWidthDp * 0.6f, screen.screenHeightDp * 0.3f).coerceIn(150f, 340f).dp
    val shape = cardShape(24.dp)
    val still = LocalReduceEffects.current
    // Without a picture on it the pane is see-through, and a shadow would show inside it.
    var solid by remember { mutableStateOf(false) }
    val depth = animateFloatAsState(if (solid) 1f else 0f, tween(250), label = "coverDepth")
    Column(scroll.header().fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        ArtOr(
            thumb(head.art, 800),
            sign = if (isAlbum(head.kind)) Icons.Rounded.Album else Icons.Rounded.MusicNote,
            signSize = 64.dp,
            under = thumb(firstArt, 800),
            onShown = { solid = true },
            modifier = scroll.picture()
                .graphicsLayer {
                    val gone = scroll.leaving()
                    val size = if (still) 1f else 1f - 0.24f * gone
                    scaleX = size
                    scaleY = size
                    transformOrigin = TransformOrigin(0.5f, 1f)
                    alpha = 1f - ((gone - 0.3f) / 0.52f).coerceIn(0f, 1f)
                    shadowElevation = 24.dp.toPx() * depth.value
                    this.shape = shape
                }
                .size(side)
                .clip(shape)
                .litEdge(shape),
        )
        Spacer(Modifier.height(18.dp))
        val title = scroll.title().padding(horizontal = PageEdge)
        if (head.title.isEmpty() && pulse != null) {
            LineToCome(DotText.Title.copy(fontSize = 34.sp), 210.dp, pulse, title)
        } else {
            BigTitle(head.title, CoverTitleLook, title)
        }
        Spacer(Modifier.height(5.dp))
        val by = DotText.CardTitle.copy(textAlign = TextAlign.Center, lineHeight = 24.sp)
        val unnamed = head.author.isEmpty() && pulse != null
        if (unnamed && pulse != null) {
            LineToCome(by, 120.dp, pulse)
        } else {
            Text(
                if (isAlbum(head.kind)) artistLinks(head.by) else AnnotatedString(head.by),
                style = by,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = PageEdge),
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(
            wrapAfterDots(if (unnamed) listOf(head.kind, head.facts).filter { it.isNotEmpty() }.joinToString(" · ") else head.about),
            style = DotText.Label.copy(color = Dot.Text2, textAlign = TextAlign.Center, lineHeight = 18.sp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = PageEdge),
        )
        Spacer(Modifier.height(18.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.widthIn(max = 460.dp).padding(horizontal = PageEdge),
            content = actions,
        )
        Spacer(Modifier.height(14.dp))
    }
}

/**
 * The top of an artist's page: the photo fills it up to the phone's edge, moves a little slower
 * than the page and melts into it, with the name over it as large as it fits.
 */
@Composable
internal fun PhotoHeader(
    name: String,
    listeners: String,
    photo: String?,
    firstPhoto: String?,
    scroll: HeaderScroll,
    pulse: State<Float>?,
    follow: (@Composable () -> Unit)?,
    actions: @Composable RowScope.() -> Unit,
) {
    val screen = LocalConfiguration.current
    val height = minOf(screen.screenWidthDp * 1.12f, screen.screenHeightDp * 0.52f).coerceAtLeast(260f).dp
    val still = LocalReduceEffects.current
    // Where the name begins, as a part of the photo's height: a long one starts higher up.
    val nameTop = remember { mutableFloatStateOf(0.8f) }
    val photoHeight = with(LocalDensity.current) { height.toPx() }
    Box(scroll.header().fillMaxWidth()) {
        ArtOr(
            cropped(photo, 1080, (1080 * (height / screen.screenWidthDp.dp)).toInt().coerceIn(540, 1210)),
            sign = Icons.Rounded.Person,
            signSize = 96.dp,
            under = thumb(firstPhoto, 800),
            modifier = scroll.picture()
                .fillMaxWidth()
                .height(height)
                .graphicsLayer {
                    if (!still) translationY = scroll.offset() * 0.35f
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .meltIntoPage { nameTop.floatValue },
        )
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().heightIn(min = height - 6.dp), contentAlignment = Alignment.BottomStart) {
                val title = scroll.title()
                    .padding(start = PageEdge, end = PageEdge, top = 72.dp)
                    .onPlaced { nameTop.floatValue = it.positionInParent().y / photoHeight }
                if (name.isEmpty() && pulse != null) {
                    LineToCome(DotText.Title.copy(fontSize = 60.sp), 230.dp, pulse, title)
                } else {
                    BigTitle(name, ArtistNameLook, title)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = PageEdge).heightIn(min = 48.dp)) {
                Text(
                    listeners,
                    style = DotText.Body.copy(color = Dot.Text2, lineHeight = 19.sp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                )
                follow?.invoke()
            }
            Spacer(Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.widthIn(max = 500.dp).padding(horizontal = PageEdge),
                content = actions,
            )
            Spacer(Modifier.height(6.dp))
        }
    }
}

/** Darkens a photo where words lie on it, and fades it away from above the name ([nameTop]) down. */
private fun Modifier.meltIntoPage(nameTop: () -> Float): Modifier = drawWithCache {
    val name = nameTop().coerceIn(0.5f, 0.8f)
    val shade = Brush.verticalGradient(
        0f to Color.Black.copy(alpha = 0.34f),
        (name - 0.54f).coerceAtLeast(0.1f) to Color.Black.copy(alpha = 0.04f),
        name - 0.32f to Color.Black.copy(alpha = 0.10f),
        name to Color.Black.copy(alpha = 0.46f),
        1f to Color.Black.copy(alpha = 0.5f),
    )
    val fade = Brush.verticalGradient(
        name - 0.3f to Color.Black,
        name - 0.14f to Color.Black.copy(alpha = 0.82f),
        name to Color.Black.copy(alpha = 0.48f),
        name + (1f - name) * 0.6f to Color.Black.copy(alpha = 0.14f),
        1f to Color.Transparent,
    )
    onDrawWithContent {
        drawContent()
        drawRect(shade)
        drawRect(fade, blendMode = BlendMode.DstIn)
    }
}

/**
 * A round button that a page may turn out not to have: a quiet disc while the page is loading,
 * and if there is no such button the others move together.
 */
@Composable
internal fun RowScope.LateAction(pulse: State<Float>?, size: Dp = 56.dp, gap: Dp = 10.dp, button: (@Composable () -> Unit)?) {
    AnimatedVisibility(
        visible = pulse != null || button != null,
        enter = fadeIn(tween(200)),
        exit = fadeOut(tween(120)) + shrinkHorizontally(spring(dampingRatio = 0.9f, stiffness = 380f)),
    ) {
        Box(Modifier.padding(start = gap)) {
            if (button != null) button() else Spacer(Modifier.size(size).then(if (pulse != null) Modifier.skeleton(pulse, CircleShape) else Modifier))
        }
    }
}
