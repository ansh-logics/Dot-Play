package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.anshbhatt.dotmusic.android.ui.CardCorners
import com.anshbhatt.dotmusic.android.ui.DotType
import com.anshbhatt.dotmusic.android.ui.LandsPoster
import com.anshbhatt.dotmusic.android.ui.PosterCut
import com.anshbhatt.dotmusic.android.ui.SquircleShape
import com.anshbhatt.dotmusic.android.ui.ownCover
import com.anshbhatt.dotmusic.android.ui.posterPlace
import com.anshbhatt.dotmusic.android.ui.rememberHaptics
import kotlin.math.abs
import kotlinx.coroutines.launch

/**
 * Cards: a tall cover, a card with the controls, and the lyrics card. The controls stay on
 * screen when the lyrics are pulled up. Signature has solid cards with the title in the middle;
 * Glass and Plain have the title on the left and a round play button.
 */
@Composable
fun CardsPlayer(ui: PlayerUi, actions: PlayerActions, landscape: Boolean, modifier: Modifier = Modifier) {
    val seek = rememberSeek(ui, actions)
    val controls: @Composable (Modifier) -> Unit = { m ->
        if (LocalPlayerLook.current.kind == CardKind.SOLID) SolidControls(ui, actions, seek, m) else GlassControls(ui, actions, seek, m)
    }
    PlayerFrame(
        ui = ui,
        actions = actions,
        seek = seek,
        landscape = landscape,
        hero = { m -> CoverCard(ui, actions, m) },
        side = { m -> SideControls(ui, actions, seek, m) },
        dock = controls,
        modifier = modifier,
    )
}

/** The cover as a card. Swipe it sideways to skip; hold it to change the player's design. */
@Composable
private fun CoverCard(ui: PlayerUi, actions: PlayerActions, modifier: Modifier) {
    // Like Apple Music: the art sits a little smaller while paused.
    val playScale by animateFloatAsState(
        targetValue = if (ui.isPlaying) 1f else 0.955f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 260f),
        label = "coverPlayScale",
    )
    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = playScale
                scaleY = playScale
            }
            .swipeToSkip(actions)
            .coverTouch(onHold = actions.pickStyle),
    ) {
        val card = remember { SquircleShape(CoverCorner) }
        LandsPoster {
            remember {
                val corners = CardCorners(CoverCorner)
                PosterCut(CoverCorner) { share, ground -> with(corners) { cutCorners(share, ground) } }
            }
        }
        PlayerCover(ui.song.thumbnail, Modifier.fillMaxSize().posterPlace().coverEdge(card).ownCover(), card)
        PlayerTopButtons(ui, actions, Modifier.padding(14.dp))
    }
}

/** A tap (when the design has a use for it) and a hold on the cover. */
@Composable
fun Modifier.coverTouch(onTap: (() -> Unit)? = null, onHold: () -> Unit): Modifier {
    val haptics = rememberHaptics()
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onHold)
    return pointerInput(Unit) {
        detectTapGestures(
            onLongPress = {
                haptics.hold()
                hold()
            },
            onTap = { tap?.invoke() },
        )
    }
}

/** Swiping sideways skips: left for next, right for previous. The cover follows the finger and springs back. */
@Composable
fun Modifier.swipeToSkip(actions: PlayerActions, enabled: Boolean = true): Modifier {
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val offset = remember { Animatable(0f) }
    val threshold = with(LocalDensity.current) { 80.dp.toPx() }
    val state = rememberDraggableState { delta ->
        val before = abs(offset.value) > threshold
        scope.launch {
            offset.snapTo(offset.value + delta)
            if (before != abs(offset.value) > threshold) haptics.threshold()
        }
    }
    return graphicsLayer {
        translationX = offset.value
        alpha = (1f - abs(offset.value) / 1400f).coerceIn(0f, 1f)
    }.draggable(
        state = state,
        orientation = Orientation.Horizontal,
        enabled = enabled,
        onDragStopped = {
            when {
                offset.value < -threshold -> actions.next()
                offset.value > threshold -> actions.previous()
            }
            offset.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 320f))
        },
    )
}

/** Signature's controls: like and queue beside a centred title, then the line, then the buttons. */
@Composable
private fun SolidControls(ui: PlayerUi, actions: PlayerActions, seek: SeekState, modifier: Modifier) {
    val look = LocalPlayerLook.current
    Column(
        modifier = modifier
            .playerCard(remember { SquircleShape(32.dp) }, roomy = true)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LikeButton(ui, actions)
            PlayerTitle(
                song = ui.song,
                size = DotType.Xl,
                artistSize = DotType.Base,
                centered = true,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
            )
            QueueButton(actions)
        }
        Spacer(Modifier.height(10.dp))
        TimeRow(seek)
        SeekLine(seek)
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            ShuffleButton(ui, actions)
            TimeFlow {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PreviousButton(actions)
                    PlayButton(ui, actions, width = 104.dp, height = 56.dp, fill = look.ink.copy(alpha = 0.14f), tint = look.ink, glyph = 26.dp)
                    NextButton(ui, actions)
                }
            }
            RepeatButton(ui, actions)
        }
    }
}

/** Glass and Plain: a big title on the left, the line, then a round white play button. */
@Composable
private fun GlassControls(ui: PlayerUi, actions: PlayerActions, seek: SeekState, modifier: Modifier) {
    Column(
        modifier = modifier
            .playerCard(remember { SquircleShape(32.dp) }, roomy = true)
            .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlayerTitle(song = ui.song, size = DotType.Xl2, artistSize = DotType.Lg, modifier = Modifier.weight(1f))
            Spacer(Modifier.padding(start = 6.dp))
            LikeButton(ui, actions)
            QueueButton(actions, Modifier.graphicsLayer { translationX = 6.dp.toPx() })
        }
        Spacer(Modifier.height(8.dp))
        SeekLine(seek, thickness = 6.dp)
        TimeRow(seek)
        Spacer(Modifier.height(2.dp))
        TimeFlow {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                ShuffleButton(ui, actions, Modifier.graphicsLayer { translationX = -8.dp.toPx() })
                PreviousButton(actions, fill = Color.Transparent, size = 60.dp)
                PlayButton(ui, actions, height = 72.dp)
                NextButton(ui, actions, fill = Color.Transparent, size = 60.dp)
                RepeatButton(ui, actions, Modifier.graphicsLayer { translationX = 8.dp.toPx() })
            }
        }
    }
}
