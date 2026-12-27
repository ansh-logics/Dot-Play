package com.anshbhatt.dotmusic.android.ui.player

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.anshbhatt.dotmusic.android.ui.SquircleShape
import kotlin.coroutines.cancellation.CancellationException

/** Space between the player's cards, and between them and the screen's edges. */
private val Gap = 8.dp
internal val Side = 8.dp
internal val Edge = 6.dp

/** The left and right edge of everything on the page, in the designs whose cover fills the screen. */
internal val PageSide = 22.dp

/** From the status bar down to the round buttons on such a cover: where they are in every other design too. */
internal val PageTop = 20.dp

/**
 * The frame every player design sits in.
 *
 * Upright: the design ([hero]) with the lyrics card resting under it. Pulling the lyrics up
 * pushes the player up and off the screen. A [dock] (the Cards controls) goes up with it and
 * stops at the top; designs without one leave a slim header there instead.
 *
 * Sideways: [hero] on the left, [side] above the open lyrics on the right.
 *
 * Everything is measured once. While the card is dragged only positions, clips and opacity
 * change, so it stays smooth on slow phones.
 *
 * With [bleed] the hero runs to the screen's top and side edges, under the status bar; it must
 * then keep its own buttons clear of the bar.
 */
@Composable
fun PlayerFrame(
    ui: PlayerUi,
    actions: PlayerActions,
    seek: SeekState,
    landscape: Boolean,
    hero: @Composable (Modifier) -> Unit,
    side: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    dock: (@Composable (Modifier) -> Unit)? = null,
    bleed: Boolean = false,
) {
    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    if (landscape) {
        Row(
            modifier = modifier
                .fillMaxSize()
                .windowInsetsPadding(insets)
                .padding(horizontal = Side, vertical = Edge),
            horizontalArrangement = Arrangement.spacedBy(Gap),
        ) {
            hero(
                Modifier
                    .weight(0.46f)
                    .fillMaxHeight()
                    .playerDrag(null, actions.close),
            )
            Column(Modifier.weight(0.54f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Gap)) {
                side(Modifier.fillMaxWidth())
                Box(Modifier.weight(1f).fillMaxWidth().playerCard(SquircleShape(32.dp))) {
                    LyricsSheet(ui, actions, pull = null, modifier = Modifier.fillMaxSize())
                }
            }
        }
        return
    }

    val pull = rememberLyricsPull()
    PredictiveBackHandler(enabled = pull.up && !LocalPlayerPreview.current) { swipe ->
        try {
            swipe.collect { pull.peekDown(it.progress) }
            pull.settle(up = false)
        } catch (e: CancellationException) {
            pull.settle(up = true)
            throw e
        }
    }
    val headerOn by remember(pull) { derivedStateOf { pull.value > 0.35f } }
    Layout(
        modifier = modifier.fillMaxSize(),
        content = {
            Box(Modifier.layoutId("hero").playerDrag(pull, actions.close), propagateMinConstraints = true) {
                CompositionLocalProvider(LocalLyricsPull provides pull) { hero(Modifier) }
            }
            if (dock != null) {
                Box(Modifier.layoutId("dock").playerDrag(pull, actions.close), propagateMinConstraints = true) { dock(Modifier) }
            } else {
                // Always there, so a drag that starts on it goes on after the header itself has gone.
                Box(Modifier.layoutId("header").playerDrag(pull, actions.close)) {
                    // It lies on the page, not on a card.
                    if (headerOn) CompositionLocalProvider(LocalPlayerLook provides pageLook()) { CompactHeader(ui, actions, seek) }
                }
            }
            LyricsSheet(
                ui = ui,
                actions = actions,
                pull = pull,
                modifier = Modifier.layoutId("lyrics").sheetSurface(pull).lyricsDrag(pull),
            )
        },
    ) { measurables, c ->
        val w = c.maxWidth
        val h = c.maxHeight
        val gap = Gap.roundToPx()
        val left = Side.roundToPx() + insets.getLeft(this, layoutDirection)
        val inner = w - left - Side.roundToPx() - insets.getRight(this, layoutDirection)
        val top = insets.getTop(this) + Edge.roundToPx()
        val bottom = h - insets.getBottom(this) - Edge.roundToPx()
        val rest = restingLyrics().roundToPx()
        fun find(id: String) = measurables.firstOrNull { it.layoutId == id }

        val dockP = find("dock")?.measure(Constraints(minWidth = inner, maxWidth = inner, maxHeight = h))
        val headerP = find("header")?.measure(Constraints(minWidth = inner, maxWidth = inner, maxHeight = h))
        val dockH = dockP?.height ?: 0
        val heroBottom = bottom - rest - gap - (if (dockP != null) dockH + gap else 0)
        val heroTop = if (bleed) 0 else top
        val heroP = find("hero")!!.measure(
            Constraints.fixed(if (bleed) w else inner, (heroBottom - heroTop).coerceAtLeast(0)),
        )
        // Where the card's top stops when it is all the way up.
        val openTop = top + (if (dockP != null) dockH else HeaderHeight.roundToPx()) + gap
        val restTop = bottom - rest
        val range = (restTop - openTop).coerceAtLeast(1)
        pull.range = range.toFloat()
        val lyricsP = find("lyrics")!!.measure(Constraints.fixed(inner, (bottom - openTop).coerceAtLeast(rest)))

        val fadeFrom = if (dockP != null) 0.6f else 0.35f
        layout(w, h) {
            heroP.placeWithLayer(if (bleed) 0 else left, heroTop) {
                val e = pull.value
                translationY = -range * e
                // Going up it steps back a little; it fades only where it meets what stays on top.
                val s = 1f - 0.07f * e
                scaleX = s
                scaleY = s
                transformOrigin = TransformOrigin(0.5f, 1f)
                alpha = 1f - ((e - fadeFrom) / 0.35f).coerceIn(0f, 1f)
            }
            dockP?.placeWithLayer(left, heroBottom + gap) {
                translationY = -range * pull.value
            }
            headerP?.placeWithLayer(left, top) {
                val t = ((pull.value - 0.45f) / 0.45f).coerceIn(0f, 1f)
                alpha = t
                translationY = (1f - t) * 20.dp.toPx()
            }
            lyricsP.placeWithLayer(left, openTop) {
                translationY = range * (1f - pull.value)
            }
        }
    }
}

/** The status bar and any cutout, which a cover that fills the screen runs under. */
internal val barsOnCover: WindowInsets
    @Composable get() = WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)

/** The round buttons on such a cover. */
@Composable
internal fun PageTopButtons(ui: PlayerUi, actions: PlayerActions, modifier: Modifier = Modifier) =
    PlayerTopButtons(ui, actions, modifier.windowInsetsPadding(barsOnCover).padding(start = PageSide, top = PageTop, end = PageSide))

/** Height of [CompactHeader]. */
val HeaderHeight = 70.dp
