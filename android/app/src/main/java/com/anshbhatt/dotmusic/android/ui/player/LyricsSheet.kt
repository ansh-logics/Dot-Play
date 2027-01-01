package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.anshbhatt.dotmusic.android.data.lyrics.Lyrics
import com.anshbhatt.dotmusic.android.data.lyrics.LyricsParse
import com.anshbhatt.dotmusic.android.data.lyrics.RowKind
import com.anshbhatt.dotmusic.android.ui.DotType
import com.anshbhatt.dotmusic.android.ui.Flight
import com.anshbhatt.dotmusic.android.ui.Geist
import com.anshbhatt.dotmusic.android.ui.Haptics
import com.anshbhatt.dotmusic.android.ui.LoadState
import com.anshbhatt.dotmusic.android.ui.LocalLyricInk
import com.anshbhatt.dotmusic.android.ui.LyricSetting
import com.anshbhatt.dotmusic.android.ui.LyricsPanel
import com.anshbhatt.dotmusic.android.ui.PlainColors
import com.anshbhatt.dotmusic.android.ui.SquircleShape
import com.anshbhatt.dotmusic.android.ui.glassEdge
import com.anshbhatt.dotmusic.android.ui.glassFilm
import com.anshbhatt.dotmusic.android.ui.glassRim
import com.anshbhatt.dotmusic.android.ui.pressScale
import com.anshbhatt.dotmusic.android.ui.rememberHaptics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How tall the lyrics card is while it rests at the bottom of the player: large text gets more room. */
fun Density.restingLyrics(): Dp = 78.dp + 44.dp * (fontScale - 1f).coerceAtLeast(0f)

/**
 * The lyrics card's position: 0 = resting at the bottom, 1 = pulled all the way up. Read
 * [value] only while drawing or placing, so dragging never recomposes anything.
 */
@Stable
class LyricsPull(private val scope: CoroutineScope, private val haptics: Haptics?) {
    private var raw by mutableFloatStateOf(0f)
    private var moving: Job? = null

    val value: Float get() = raw.coerceIn(0f, 1f)

    /** Where it is, or is on its way to. */
    var up by mutableStateOf(false)
        private set

    /** Pixels between resting and pulled up; the player's frame sets it. */
    var range by mutableFloatStateOf(1f)

    /** How much of the way a slow finger has to go for the lyrics to go the rest by themselves. */
    var share = 0.5f

    /** How fast, in pixels a second, a finger has to leave lyrics that are being read to put them away. */
    var flick = Float.MAX_VALUE

    /** Which end they are nearer to, seen from where they were. */
    private val nearTop: Boolean get() = raw > if (up) 1f - share else share

    fun drag(delta: Float) {
        moving?.cancel()
        val before = nearTop
        raw = (raw - delta / range).coerceIn(0f, 1f)
        if (before != nearTop) haptics?.threshold()
    }

    /** Lets go: a quick flick decides, otherwise how far the finger went. */
    fun release(velocity: Float) = settle(
        up = when {
            velocity < -FLING -> true
            velocity > FLING -> false
            else -> nearTop
        },
        velocity = velocity,
    )

    /** A finger that was reading lets go: quickly down, and the cover comes back. Says whether it does. */
    fun flicked(velocity: Float): Boolean {
        if (velocity < flick) return false
        settle(up = false, velocity = velocity)
        return true
    }

    fun settle(up: Boolean, velocity: Float = 0f) {
        this.up = up
        moving?.cancel()
        moving = scope.launch {
            animate(raw, if (up) 1f else 0f, -velocity / range, spring(dampingRatio = 0.86f, stiffness = 300f)) { v, _ -> raw = v }
        }
    }

    fun toggle() = settle(!up)

    /** What the finger was dragging is gone (the next song's lyrics came): the card must not stay part-way. */
    fun rest() {
        if (raw > 0f && raw < 1f && moving?.isActive != true) settle(up)
    }

    /** A back swipe in progress ([amount] 0..1): the card gives way a little. */
    fun peekDown(amount: Float) {
        moving?.cancel()
        raw = 1f - 0.12f * amount
    }

    private companion object {
        const val FLING = 900f
    }
}

/** How far the lyrics are up, for the design they come up over. */
internal val LocalLyricsPull = staticCompositionLocalOf<LyricsPull?> { null }

@Composable
fun rememberLyricsPull(): LyricsPull {
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val flick = with(LocalDensity.current) { 800.dp.toPx() }
    return remember { LyricsPull(scope, haptics) }.also { it.flick = flick }
}

/** Drags the lyrics card itself. */
@Composable
fun Modifier.lyricsDrag(pull: LyricsPull): Modifier = draggable(
    state = rememberDraggableState { pull.drag(it) },
    orientation = Orientation.Vertical,
    onDragStopped = { pull.release(it) },
)

/**
 * One finger, two jobs on the player itself: down closes it under the finger, up pulls the
 * lyrics up. The first move decides which.
 */
@Composable
fun Modifier.playerDrag(pull: LyricsPull?, onDismiss: () -> Unit): Modifier {
    val scope = rememberCoroutineScope()
    val job = remember { intArrayOf(0) } // 0 = not decided, 1 = lyrics, 2 = closing
    return draggable(
        state = rememberDraggableState { delta ->
            if (job[0] == 0 && delta != 0f) {
                job[0] = if (pull != null && (delta < 0f || pull.value > 0.01f)) 1 else 2
                if (job[0] == 2) Flight.grab()
            }
            when (job[0]) {
                1 -> pull?.drag(delta)
                2 -> scope.launch { Flight.pull(delta) }
            }
        },
        orientation = Orientation.Vertical,
        // Also called when a pull is broken off, so every pull starts undecided.
        onDragStopped = { velocity ->
            when (job[0]) {
                1 -> pull?.release(velocity)
                2 -> {
                    if (velocity > 900f || (velocity > -900f && Flight.player.value < 0.72f)) onDismiss()
                    Flight.release(velocity)
                }
            }
            job[0] = 0
        },
    )
}

/**
 * The lyrics card. At rest: the line being sung and a button. Pulled up it holds the full
 * lyrics, the same view in every look. Without [pull] (sideways) the lyrics are always open.
 */
@Composable
fun LyricsSheet(ui: PlayerUi, actions: PlayerActions, pull: LyricsPull?, modifier: Modifier = Modifier) {
    val look = LocalPlayerLook.current
    val open by remember(pull) { derivedStateOf { pull == null || pull.value > 0.02f } }
    // The full lyrics are put together shortly after the player opens and wait unseen, so the
    // first pull starts without a hitch.
    var warm by remember { mutableStateOf(false) }
    val preview = LocalPlayerPreview.current
    LaunchedEffect(preview) {
        if (preview) return@LaunchedEffect
        delay(1000)
        warm = true
    }
    if (pull != null) LaunchedEffect(pull, ui.song.videoId, ui.lyrics) { pull.rest() }
    Column(modifier) {
        LyricsHeader(ui, pull)
        if (open || warm) {
            CompositionLocalProvider(LocalLyricInk provides look.ink) {
                SheetLyrics(
                    ui = ui,
                    actions = actions,
                    active = open,
                    modifier = Modifier
                        .weight(1f)
                        .then(if (pull != null) Modifier.pullDownAtTop(pull) else Modifier)
                        .graphicsLayer { alpha = if (pull == null) 1f else ((pull.value - 0.25f) / 0.5f).coerceIn(0f, 1f) },
                )
            }
        }
    }
}

/** The lyrics themselves. While hidden they stand still: no clock, no following the song. */
@Composable
internal fun SheetLyrics(ui: PlayerUi, actions: PlayerActions, active: Boolean, modifier: Modifier, setting: LyricSetting? = null, glides: () -> Boolean = { true }) {
    val still = remember(active, ui.song.videoId) { ui.position.value }
    val position = remember(active, still, ui.position) { if (active) ({ ui.position.value }) else ({ still }) }
    LyricsPanel(
        state = ui.lyrics,
        position = position,
        isPlaying = ui.isPlaying && active,
        offset = ui.lyricsOffset,
        // Unseen they still lie under the card's lower edge: a tap there is not meant for them.
        onSeek = { if (active) actions.seekTo(it) },
        onOffsetChange = actions.changeLyricsOffset,
        modifier = modifier,
        setting = setting,
        glides = glides,
        shown = active,
    )
}

@Composable
private fun LyricsHeader(ui: PlayerUi, pull: LyricsPull?) {
    val look = LocalPlayerLook.current
    val lyrics = (ui.lyrics as? LoadState.Ready<Lyrics>)?.value
    val rows = remember(lyrics) { lyrics?.let { LyricsParse.buildRows(it) } ?: emptyList() }
    val offset = ui.lyricsOffset
    val row by remember(rows, offset, ui.position) {
        derivedStateOf { if (rows.isEmpty()) -1 else LyricsParse.activeRowIndex(rows, ui.position.value / 1000.0 + offset) }
    }
    val line = when {
        ui.lyrics == null || ui.lyrics is LoadState.Loading -> "Looking for lyrics…"
        ui.lyrics is LoadState.Failed -> "Couldn't load lyrics"
        rows.isEmpty() -> "No lyrics for this song"
        // The line being sung; in a break the one before it, in the intro the first.
        else -> rows.take(row + 1).lastOrNull { it.kind == RowKind.LINE }?.line?.text
            ?: rows.firstOrNull { it.kind == RowKind.LINE }?.line?.text
            ?: "Tap to read"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(with(LocalDensity.current) { restingLyrics() })
            .then(
                if (pull != null) {
                    Modifier.clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "Lyrics") { pull.toggle() }
                } else Modifier,
            )
            .padding(start = 18.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Lyrics",
                fontFamily = Geist,
                fontSize = DotType.Lg,
                fontWeight = FontWeight.SemiBold,
                color = look.ink,
            )
            if (pull != null) {
                Spacer(Modifier.height(2.dp))
                // The line slides up as the song moves on; it fades as the card opens.
                AnimatedContent(
                    targetState = line,
                    transitionSpec = {
                        (fadeIn(tween(220)) + slideInVertically(tween(260)) { it / 2 }) togetherWith
                            (fadeOut(tween(140)) + slideOutVertically(tween(200)) { -it / 2 })
                    },
                    label = "lyricsCardLine",
                    modifier = Modifier.graphicsLayer { alpha = (1f - pull.value * 3f).coerceIn(0f, 1f) },
                ) { text ->
                    Text(
                        text = text,
                        fontFamily = Geist,
                        fontSize = DotType.Base,
                        color = look.ink2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (pull != null) {
            Spacer(Modifier.width(8.dp))
            val press = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .semantics(mergeDescendants = true) {
                        contentDescription = if (pull.up) "Close lyrics" else "Open lyrics"
                        role = Role.Button
                    }
                    .size(44.dp)
                    .pressScale(press)
                    .clip(CircleShape)
                    .background(look.soft)
                    .clickable(press, indication = null) { pull.toggle() },
                contentAlignment = Alignment.Center,
            ) {
                // The arrows point out while the card rests and in once it is up: the same button closes it.
                Icon(
                    Icons.Rounded.OpenInFull,
                    contentDescription = null,
                    tint = look.ink,
                    modifier = Modifier.size(18.dp).graphicsLayer {
                        rotationZ = 90f * pull.value
                        alpha = (1f - pull.value * 2f).coerceIn(0f, 1f)
                    },
                )
                Icon(
                    Icons.Rounded.CloseFullscreen,
                    contentDescription = null,
                    tint = look.ink,
                    modifier = Modifier.size(20.dp).graphicsLayer {
                        rotationZ = 90f * (pull.value - 1f)
                        alpha = (pull.value * 2f - 1f).coerceIn(0f, 1f)
                    },
                )
            }
        }
    }
}

/**
 * What a finger on the lyrics does to the card: slowly it reads, and only from their very top it brings the card down;
 * a quick flick down brings it down from anywhere in the song.
 */
internal fun Modifier.pullDownAtTop(pull: LyricsPull): Modifier = nestedScroll(
    object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            // Part-way down: the finger moves the card, not the lyrics.
            if (source != NestedScrollSource.UserInput || pull.value >= 1f || available.y >= 0f) return Offset.Zero
            pull.drag(available.y)
            return Offset(0f, available.y)
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
            pull.drag(available.y)
            return Offset(0f, available.y)
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (pull.value >= 1f) return if (pull.flicked(available.y)) available else Velocity.Zero
            pull.release(available.y)
            return available
        }
    },
)

/**
 * The lyrics card's surface. The card is laid out once at its full height and only slides; this
 * draws the part that is on screen, so its bottom corners stay on the screen all the way up.
 */
@Composable
fun Modifier.sheetSurface(pull: LyricsPull): Modifier {
    val look = LocalPlayerLook.current
    val shape = remember { SquircleShape(32.dp) }
    return drawWithContent {
        val h = (size.height - pull.range * (1f - pull.value)).coerceIn(0f, size.height)
        if (h < 1f) return@drawWithContent
        val outline = shape.createOutline(Size(size.width, h), layoutDirection, this) as Outline.Generic
        clipPath(outline.path) {
            when (look.kind) {
                CardKind.GLASS -> drawRect(glassFilm(h, look.film))
                else -> drawRect(look.fill)
            }
            this@drawWithContent.drawContent()
            when (look.kind) {
                CardKind.GLASS -> glassEdge(outline, glassRim(h, look.film), 2.dp.toPx())
                CardKind.FLAT -> glassEdge(outline, SolidColor(PlainColors.Hairline), 2.dp.toPx())
                CardKind.SOLID -> Unit
            }
        }
    }
}
