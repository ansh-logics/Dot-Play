package com.anshbhatt.dotmusic.android.ui

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.anshbhatt.dotmusic.android.data.ItemKind
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.playback.NowPlaying
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/* The pieces song rows, cards and tiles are put together from. */

/** What holding a song does, wherever it is shown: a bump under the finger, then its sheet. Null when there is nothing to open. */
@Composable
internal fun holdForMenu(song: Song?, extra: List<SongMenuEntry> = emptyList()): (() -> Unit)? {
    val menu = LocalSongMenu.current
    val haptics = rememberHaptics()
    if (song == null || menu == null) return null
    return {
        haptics.hold()
        menu.show(song, extra)
    }
}

/** Lets a card of someone else's, which only knows taps, be held as well. */
internal fun Modifier.alsoHold(onHold: (() -> Unit)?): Modifier = if (onHold == null) this else this
    .semantics { onLongClick("More options") { onHold(); true } }
    .pointerInput(onHold) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (awaitLongPressOrCancellation(down.id) == null) return@awaitEachGesture
            onHold()
            // Lifting the finger after that is no tap.
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    }

/** The red dot of the song that is on. While it plays a ring runs out from it, again and again; otherwise it stands still. */
@Composable
internal fun LiveDot(modifier: Modifier = Modifier) {
    val playing by NowPlaying.playing.collectAsStateWithLifecycle()
    val beat = rememberBeat(playing && !LocalReduceEffects.current)
    Spacer(
        modifier
            .size(6.dp)
            .drawWithCache {
                val dot = size.minDimension / 2f
                val glow = Brush.radialGradient(listOf(Dot.RedGlow, Color.Transparent), center = Offset(dot, dot), radius = dot * 2f)
                val ring = Stroke(1.2.dp.toPx())
                onDrawBehind {
                    val t = beat.floatValue
                    drawCircle(glow, radius = dot * 2f)
                    if (t > 0f) drawCircle(Dot.Red, radius = dot * (1f + 2f * t), alpha = 0.7f * (1f - t), style = ring)
                    drawCircle(Dot.Red, radius = dot * (1f + 0.14f * sin(t * PI.toFloat())))
                }
            },
    )
}

/** Goes from 0 to 1 again and again while it [beats]. */
@Composable
private fun rememberBeat(beats: Boolean): FloatState {
    val beat = remember { mutableFloatStateOf(0f) }
    val held = LocalHeldStill.current
    LaunchedEffect(beats, held) {
        snapshotFlow(held).collectLatest { still ->
            beat.floatValue = 0f
            // With the phone's animations turned off it stands still as well.
            if (!beats || still || currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f) return@collectLatest
            while (true) {
                for (step in 1..BEAT_STEPS) {
                    delay(BEAT_STEP_MS)
                    // Waits for the screen, so it rests while the app isn't on it.
                    withFrameNanos { beat.floatValue = LinearOutSlowInEasing.transform(step / BEAT_STEPS.toFloat()) }
                }
            }
        }
    }
    return beat
}

/** Thirty steps a second: on a dot this small nobody sees more, and the phone doesn't draw the page 120 times a second for it. */
private const val BEAT_STEP_MS = 33L
private const val BEAT_STEPS = 45

/** Stands in for a cover that isn't there. */
internal val ItemKind.sign: ImageVector
    get() = when (this) {
        ItemKind.SONG -> Icons.Rounded.MusicNote
        ItemKind.ALBUM -> Icons.Rounded.Album
        ItemKind.PLAYLIST -> Icons.AutoMirrored.Rounded.QueueMusic
        ItemKind.ARTIST -> Icons.Rounded.Person
    }

/** A small cover, round for artists. */
@Composable
internal fun SmallCover(url: String?, kind: ItemKind, modifier: Modifier = Modifier, size: Dp = 56.dp, radius: Dp = 10.dp) {
    val shape = if (kind == ItemKind.ARTIST) CircleShape else RoundedCornerShape(radius)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(Dot.Text.copy(alpha = 0.06f))
            .border(0.75.dp, Dot.Text.copy(alpha = 0.08f), shape),
    ) {
        if (url.isNullOrBlank()) {
            Icon(kind.sign, contentDescription = null, tint = Dot.Text3, modifier = Modifier.size(size * 0.42f))
        } else {
            AsyncImage(
                model = thumb(url, if (size > 64.dp) 400 else 200),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * The three dots at the end of a row [edge] from the screen's side. The touch area is wider than
 * what is drawn and reaches the screen's side; the dots themselves end where the page's text does.
 */
@Composable
internal fun MoreButton(title: String, edge: Dp, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val press = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.CenterEnd,
        modifier = modifier
            .size(width = 44.dp, height = 56.dp)
            .clickable(press, indication = null, role = Role.Button, onClick = onClick),
    ) {
        Icon(
            imageVector = Icons.Rounded.MoreVert,
            contentDescription = "More options for $title",
            tint = Dot.Text2,
            modifier = Modifier
                // The drawn dots end 8.3 dp inside the icon.
                .padding(end = (edge - 8.3.dp).coerceAtLeast(0.dp))
                .indication(press, ripple(bounded = false, radius = 20.dp))
                .size(20.dp),
        )
    }
}

/** The soft pane behind the row of the song that is on: glass on Glass, a flat tint elsewhere. */
@Composable
internal fun Modifier.currentPane(edge: Dp): Modifier {
    val glass = LocalSkin.current == Skin.GLASS
    val light = LocalGlassLight.current
    return drawWithCache {
        val side = (edge - 8.dp).toPx().coerceAtLeast(0f)
        val top = 2.dp.toPx()
        val pane = Size(size.width - 2 * side, size.height - 2 * top)
        val outline = RoundedCornerShape(18.dp).createOutline(pane, layoutDirection, this)
        val film = glassFilm(pane.height, light.value, 0.75f)
        val rim = glassRim(pane.height, light.value, 0.6f)
        val line = Stroke(1.dp.toPx())
        onDrawBehind {
            translate(side, top) {
                if (glass) {
                    drawOutline(outline, film)
                    drawOutline(outline, rim, style = line)
                } else {
                    drawOutline(outline, Dot.Text, alpha = 0.07f)
                }
            }
        }
    }
}
