package com.anshbhatt.dotmusic.android.ui

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * The page on screen and, for a moment, the one that makes room for it. One value runs every
 * change: 0 is the old page, 1 the new one. The back gesture moves that same value with the
 * finger, so letting go only carries on from there, onwards or back.
 */
@Stable
class PageMotion(first: PageAt) {
    /**
     * One page giving way to another. [circle] is the one of the two that opens or closes as a
     * circle, if any. [side] is where the leaving card goes: 1 right, -1 left.
     */
    @Immutable
    private data class Change(val from: PageAt, val to: PageAt, val move: PageMove, val circle: PageAt?, val side: Float)

    private var rest by mutableStateOf(first)
    private var change by mutableStateOf<Change?>(null)
    private var progress by mutableFloatStateOf(0f)

    /** The finger still has the page: nothing is decided. */
    private var held by mutableStateOf(false)
    private val turns = MutatorMutex()

    /** What has to be composed now: one page, or two while one gives way to the other. */
    val shown: List<PageAt> get() = change?.let { listOf(it.from, it.to) } ?: listOf(rest)

    /** How much of what is on screen is a page like this, 0 to 1. Read it while drawing. */
    fun share(isLike: (PageAt) -> Boolean): Float {
        val c = change ?: return if (isLike(rest)) 1f else 0f
        val t = progress.coerceIn(0f, 1f)
        return (if (isLike(c.from)) 1f - t else 0f) + (if (isLike(c.to)) t else 0f)
    }

    fun isLeaving(page: PageAt): Boolean = !held && change?.from?.key == page.key

    /** The page that lies on top of the other one: the circle, or else the new one or the one Back takes away. */
    fun isOver(page: PageAt): Boolean {
        val c = change ?: return false
        return page.key == (c.circle ?: if (c.move == PageMove.POP) c.from else c.to).key
    }

    /** A page that moves over another has to be a card of its own. Tabs only fade into each other. */
    fun isCard(page: PageAt): Boolean = isOver(page) && change?.let { it.move != PageMove.TAB || it.circle != null } == true

    /** Moves to [page] from whatever is on screen now. Of the two, [circle] grows out of its button or goes back into it. */
    suspend fun goTo(page: PageAt, move: PageMove, circle: PageAt?) = turns.mutate {
        held = false
        val c = change
        if (c == null && page.key == rest.key) {
            rest = page
            return@mutate
        }
        if (c != null && page.key == c.from.key) {
            // Back to the page that was just leaving: the same way, the other way round.
            settle(0f)
        } else {
            if (c == null || page.key != c.to.key) {
                progress = 0f
                change = Change(c?.to ?: rest, page, move, circle, side = 1f)
                // One frame for the new page to be composed and laid out, so the move starts clean.
                withFrameNanos { }
            }
            settle(1f)
        }
        rest = page
        change = null
    }

    /** The back gesture: [behind] shows under the page, which follows the finger until it lets go. */
    suspend fun follow(behind: PageAt, events: Flow<BackEventCompat>) = turns.mutate {
        events.collect { event ->
            if (change?.to?.key != behind.key) {
                val side = if (event.swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                change = Change(change?.to ?: rest, behind, PageMove.POP, circle = null, side = side)
            }
            held = true
            progress = GESTURE_REACH * event.progress
        }
    }

    /** The gesture was given up: the page goes back to where it was, or a move it cut short goes on. */
    suspend fun letGo() = turns.mutate {
        val c = change ?: return@mutate
        val back = held
        held = false
        settle(if (back) 0f else 1f)
        rest = if (back) c.from else c.to
        change = null
    }

    private suspend fun settle(target: Float) {
        val c = change ?: return
        val spec: FiniteAnimationSpec<Float> = when {
            c.circle != null -> tween(REVEAL_MS, easing = Motion.StandardEase)
            c.move == PageMove.TAB -> tween(TAB_MS, easing = Motion.StandardEase)
            else -> spring(dampingRatio = 0.9f, stiffness = 380f, visibilityThreshold = 0.004f)
        }
        animate(progress, target, animationSpec = spec) { value, _ -> progress = value }
    }

    /** Where [page] is and how it looks at this moment. Only layer properties, read while drawing. */
    fun place(page: PageAt, scope: GraphicsLayerScope) = with(scope) {
        val c = change ?: return@with
        val t = progress.coerceIn(0f, 1f)
        val coming = page.key == c.to.key
        when (c.move) {
            PageMove.PUSH -> if (coming) {
                translationX = (1f - t) * 0.34f * size.width
                alpha = ease(t / 0.4f)
                roundCorners(1f - t)
            } else {
                translationX = -t * DRIFT * size.width
            }
            PageMove.POP -> if (coming) {
                translationX = -(1f - t) * DRIFT * size.width * c.side
            } else {
                translationX = t * 0.5f * size.width * c.side
                val s = 1f - 0.09f * ease(t / GESTURE_REACH)
                scaleX = s
                scaleY = s
                alpha = 1f - ease((t - GESTURE_REACH) / 0.45f)
                roundCorners(t / 0.12f)
                // Out of sight, it no longer catches the taps meant for the page below.
                if (alpha == 0f) shape = NoShape
            }
            // A circle is cut by circleReveal; both pages stay as they are.
            PageMove.TAB -> if (c.circle == null) {
                if (coming) {
                    alpha = ease((t - 0.1f) / 0.7f)
                    translationY = (1f - t) * 10.dp.toPx()
                } else {
                    alpha = 1f - ease(t / 0.6f)
                }
            }
        }
    }

    /** How far open the circle of this page is; 1 for one that isn't cut. */
    fun opened(page: PageAt): Float {
        val c = change
        return when {
            c?.circle?.key != page.key -> 1f
            c.to.key == page.key -> progress
            else -> 1f - progress
        }
    }

    /** How dark the page under a card is. */
    fun shade(page: PageAt): Float {
        val c = change ?: return 0f
        val t = progress.coerceIn(0f, 1f)
        return when {
            c.move == PageMove.PUSH && page.key == c.from.key -> t
            c.move == PageMove.POP && page.key == c.to.key -> 1f - t
            else -> 0f
        }
    }

    private fun GraphicsLayerScope.roundCorners(amount: Float) {
        shape = RoundedCornerShape(CARD_CORNER.toPx() * amount.coerceIn(0f, 1f))
        clip = true
    }

    private companion object {
        /** How far along the way the whole back gesture reaches; letting go does the rest. */
        const val GESTURE_REACH = 0.36f

        const val TAB_MS = 220
        const val REVEAL_MS = 420
        val CARD_CORNER = 30.dp

        fun ease(x: Float): Float {
            val v = x.coerceIn(0f, 1f)
            return v * v * (3f - 2f * v)
        }
    }
}

/** How far the page below moves aside, as a part of the width. */
private const val DRIFT = 0.06f

/** Nothing of the page is left, neither to see nor to touch. */
private object NoShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = Outline.Rectangle(Rect.Zero)
}

/**
 * Shows the page [nav] is at and moves from one to the next. Every page keeps its scroll
 * position and state while a tab or Back can still lead to it. A page that moves over another
 * is a card of its own: [paper] is the background it otherwise shares with the screen. One that
 * [reveals] comes out of the search button as a circle, and goes back into it.
 */
@Composable
fun PageHost(
    nav: NavStacks,
    motion: PageMotion,
    onBack: () -> Unit,
    paper: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    reveals: (PageAt) -> Boolean = { false },
    page: @Composable BoxScope.(PageAt) -> Unit,
) {
    val states = rememberSaveableStateHolder()
    val kept = remember { nav.pages.mapTo(mutableSetOf()) { it.key } }
    val scope = rememberCoroutineScope()
    val calm = LocalReduceEffects.current
    val latest by rememberUpdatedState(nav)
    val target = nav.page
    LaunchedEffect(target.key) {
        val from = motion.shown.last()
        val move = if (calm) PageMove.TAB else pageMove(from, target)
        motion.goTo(target, move, circle = if (calm || move != PageMove.TAB) null else listOf(target, from).firstOrNull(reveals))
        // Pages nothing leads to any more are forgotten; opened again, they start at the top.
        val alive = latest.pages.mapTo(mutableSetOf()) { it.key }
        (kept - alive).forEach(states::removeState)
        kept.clear()
        kept += alive
    }

    val behind by rememberUpdatedState(nav.back()?.page)
    PredictiveBackHandler(enabled = behind != null) { swipe ->
        try {
            motion.follow(behind ?: target, swipe)
            onBack()
        } catch (e: CancellationException) {
            scope.launch { motion.letGo() }
            throw e
        }
    }

    Box(modifier) {
        for (shown in motion.shown) key(shown.key) {
            val leaving = motion.isLeaving(shown)
            Box(
                Modifier
                    .fillMaxSize()
                    .zIndex(if (motion.isOver(shown)) 1f else 0f)
                    .circleReveal({ motion.opened(shown) }, { Flight.searchButton.rect()?.center })
                    .graphicsLayer { motion.place(shown, this) }
                    .then(if (leaving) Modifier.clearAndSetSemantics { } else Modifier),
            ) {
                if (motion.isCard(shown)) paper()
                states.SaveableStateProvider(shown.key) { page(shown) }
                val dim = if (Dot.isLight) 0.14f else 0.32f
                Spacer(
                    Modifier
                        .matchParentSize()
                        .drawBehind {
                            // Wider than the page, so it also covers the edge the page has moved away from.
                            val aside = DRIFT * size.width
                            val shade = motion.shade(shown) * dim
                            if (shade > 0f) drawRect(Color.Black, Offset(-aside, 0f), Size(size.width + 2 * aside, size.height), alpha = shade)
                        },
                )
                // A page on its way out takes no more taps.
                if (leaving) Box(Modifier.matchParentSize().pointerInput(Unit) { })
            }
        }
    }
}
