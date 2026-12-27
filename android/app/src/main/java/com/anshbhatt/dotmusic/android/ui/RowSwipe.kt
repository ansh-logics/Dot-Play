package com.anshbhatt.dotmusic.android.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sign
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/*
 * Swiping a song row: to the right it plays next, to the left it goes to the end of the queue.
 * The rules stand on their own, so they can be tested without a screen.
 */

/** Which way a row is swiped and what that does. */
internal enum class SwipeSide(val label: String, val icon: ImageVector) {
    PLAY_NEXT("Play next", Icons.AutoMirrored.Rounded.PlaylistPlay),
    QUEUE("Queue", Icons.AutoMirrored.Rounded.QueueMusic),
}

internal enum class SwipeStart { WAIT, SWIPE, LEAVE }

/** Touches that start this close to the screen's side belong to the system's back gesture. */
private val SwipeEdge = 24.dp

/** From here on letting go does something. */
private val SwipeCatch = 72.dp

/** A row never moves further than this. */
private val SwipeMost = 112.dp

/** Whether a touch at [x] on a row [width] wide may turn into a swipe. */
internal fun maySwipe(x: Float, width: Float, edge: Float): Boolean = x >= edge && x <= width - edge

/** What a finger that has moved by [dx], [dy] is up to. Only a clearly sideways move swipes; in doubt the list scrolls. */
internal fun swipeStart(dx: Float, dy: Float, slop: Float): SwipeStart = when {
    maxOf(abs(dx), abs(dy)) <= slop -> SwipeStart.WAIT
    abs(dx) > 1.5f * abs(dy) -> SwipeStart.SWIPE
    else -> SwipeStart.LEAVE
}

/** Where the row is when the finger has moved by [drag]: right along with it up to [catch], then ever more slowly, never past [most]. */
internal fun swipeOffset(drag: Float, catch: Float, most: Float): Float {
    val pulled = abs(drag) * 0.9f
    val moved = if (pulled <= catch) pulled else catch + (most - catch) * (1f - exp(-(pulled - catch) / (most - catch)))
    return moved * sign(drag)
}

/** Whether letting go at [offset] does something. A caught row lets go a little later than it caught, so it never flickers. */
internal fun swipeCaught(before: Boolean, offset: Float, catch: Float): Boolean =
    abs(offset) >= if (before) catch * 0.85f else catch

/** One row's swipe. What it needs on screen exists only while the row is out of its place. */
@Stable
internal class RowSwipe {
    /** What the row is being pulled towards; null while it rests. */
    var side by mutableStateOf<SwipeSide?>(null)
        private set

    /** Letting go now does it. */
    var caught by mutableStateOf(false)
        private set

    private var offset by mutableFloatStateOf(0f)

    /** How far the row is out of its place. Changes every frame: read it only while drawing. */
    val x: Float get() = offset

    /** Moves the row and says whether it caught just now. */
    fun moveTo(to: Float, catch: Float): Boolean {
        offset = to
        if (to != 0f) side = if (to > 0f) SwipeSide.PLAY_NEXT else SwipeSide.QUEUE
        val before = caught
        caught = swipeCaught(before, to, catch)
        return caught && !before
    }

    /** 0 until the row is [from] out of its place, 1 from [to] on. */
    fun share(from: Float, to: Float): Float = ((abs(x) - from) / (to - from)).coerceIn(0f, 1f)

    /** Back to its place; at once when things shouldn't move. */
    suspend fun settle(still: Boolean) {
        if (!still) animate(offset, 0f, animationSpec = spring(0.8f, 380f)) { value, _ -> offset = value }
        offset = 0f
        side = null
        caught = false
    }
}

/** Lets a row be swiped sideways. [onSwipe] runs when it is let go far enough out. */
@Composable
internal fun Modifier.swipeRow(swipe: RowSwipe, onSwipe: (SwipeSide) -> Unit): Modifier {
    val act by rememberUpdatedState(onSwipe)
    val still by rememberUpdatedState(LocalReduceEffects.current)
    val haptics = rememberHaptics()
    return pointerInput(swipe) {
        val catch = SwipeCatch.toPx()
        val most = SwipeMost.toPx()
        coroutineScope {
            var settling: Job? = null
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (!awaitSideways(down)) return@awaitEachGesture
                // From the very side the row stays where it is. Going sideways there is no tap either.
                if (!maySwipe(down.position.x, size.width.toFloat(), SwipeEdge.toPx())) return@awaitEachGesture
                settling?.cancel()
                val from = swipe.x
                var drag = 0f
                val letGo = horizontalDrag(down.id) { change ->
                    drag += change.positionChange().x
                    change.consume()
                    val to = (from + swipeOffset(drag, catch, most)).coerceIn(-most, most)
                    if (swipe.moveTo(to, catch)) haptics.threshold()
                }
                val side = swipe.side
                if (letGo && swipe.caught && side != null) act(side)
                settling = launch { swipe.settle(still) }
            }
        }
    }
}

/** Waits until the finger clearly goes sideways. False when it lifts, scrolls, or something else takes the touch. */
private suspend fun AwaitPointerEventScope.awaitSideways(down: PointerInputChange): Boolean {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return false
        if (!change.pressed || change.isConsumed) return false
        val moved = change.position - down.position
        when (swipeStart(moved.x, moved.y, viewConfiguration.touchSlop)) {
            SwipeStart.SWIPE -> {
                change.consume()
                return true
            }
            SwipeStart.LEAVE -> return false
            SwipeStart.WAIT -> Unit
        }
    }
}

/** What letting go will do, in the middle of the room the row leaves free. */
@Composable
internal fun BoxScope.SwipeHint(swipe: RowSwipe) {
    val side = swipe.side ?: return
    val fromLeft = side == SwipeSide.PLAY_NEXT
    val fill by animateColorAsState(if (swipe.caught) Dot.Text else Dot.Text.copy(alpha = 0.10f), tween(150), label = "swipeFill")
    val ink by animateColorAsState(if (swipe.caught) Dot.Black else Dot.Text, tween(150), label = "swipeInk")
    val pop = animateFloatAsState(if (swipe.caught) 1f else 0.86f, spring(0.6f, 800f), label = "swipePop")
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier
            .align(if (fromLeft) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight)
            .width(84.dp)
            .graphicsLayer {
                val home = if (fromLeft) -size.width / 2f else size.width / 2f
                translationX = home + swipe.x / 2f
            }
            .clearAndSetSemantics { },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(34.dp)
                .graphicsLayer {
                    scaleX = pop.value
                    scaleY = pop.value
                    alpha = swipe.share(26.dp.toPx(), 46.dp.toPx())
                }
                .clip(CircleShape)
                .background(fill),
        ) {
            Icon(side.icon, contentDescription = null, tint = ink, modifier = Modifier.size(20.dp))
        }
        // Comes in once there is room for all of it.
        Text(
            text = side.label,
            style = DotText.Micro.copy(color = Dot.Text),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.graphicsLayer { alpha = swipe.share(54.dp.toPx(), 68.dp.toPx()) },
        )
    }
}
