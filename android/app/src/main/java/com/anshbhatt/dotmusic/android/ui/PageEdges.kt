package com.anshbhatt.dotmusic.android.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/*
 * Where pages meet the header at the top and the bar at the bottom: what scrolls under those
 * melts into the page's own background, so no title or cover shows through a logo or a button.
 */

/** The header's height below the phone's status bar. Home scrolls under it. */
internal val headerHeight: Dp
    @Composable get() = with(headerDensity) { 10.dp + max(48.dp, (DotType.Xs.toDp() + DotType.Xl2.toDp()) * HEADER_LINE) }

/** The header's two lines, one under the other, as a part of their size. */
internal const val HEADER_LINE = 1.2f

/** The header's text grows with the phone's, as far as the pages leave room for it. */
internal val headerDensity: Density
    @Composable get() = LocalDensity.current.let { if (it.fontScale <= 1.5f) it else Density(it.density, 1.5f) }

/** Where the other tabs begin below the status bar: they stay clear of the header. */
internal val TabTop = 70.dp

/** Home's header goes away on the way down and comes back on the way up. */
@Stable
internal class HeaderSlide(private val scope: CoroutineScope, private val distance: Float) {
    /** 0 shown, 1 gone. Read it while drawing. */
    var away by mutableFloatStateOf(0f)
        private set
    private var settling: Job? = null
    private var goal = 0f

    fun hold() {
        settling?.cancel()
    }

    fun move(by: Float) {
        away = (away - by / distance).coerceIn(0f, 1f)
    }

    fun settle(target: Float = if (away > 0.5f) 1f else 0f) {
        if (settling?.isActive == true && goal == target) return
        settling?.cancel()
        if (away == target) return
        goal = target
        settling = scope.launch {
            animate(away, target, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) { value, _ -> away = value }
        }
    }
}

@Composable
internal fun rememberHeaderSlide(): HeaderSlide {
    val scope = rememberCoroutineScope()
    val distance = with(LocalDensity.current) { 120.dp.toPx() }
    return remember(distance) { HeaderSlide(scope, distance) }
}

/**
 * How far a page has scrolled. It is kept with the page, so one you come back to half-way down
 * has its soft edges at once.
 */
@Stable
internal class PageScroll(private var down: Float = 0f) : NestedScrollConnection {
    /** The header that goes away as this page scrolls; null where it stays. */
    var header: HeaderSlide? = null

    var scrolled by mutableStateOf(down > START)
        private set

    /** Nothing more comes from under the bar. */
    var atEnd by mutableStateOf(true)
        private set

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        // At the top the header is on its way back, whatever the finger does.
        if (source == NestedScrollSource.UserInput && down > 0f) header?.hold()
        return Offset.Zero
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        down = (down - consumed.y).coerceAtLeast(0f)
        // Pulled down and the list can't follow: this is its top, whatever was counted before.
        if (available.y > 0.5f) down = 0f
        scrolled = down > START
        if (consumed.y != 0f) {
            atEnd = false
            header?.move(consumed.y)
        }
        if (available.y < -0.5f) {
            // Pushed past the end of the list: show the header again.
            atEnd = true
            header?.settle(0f)
        }
        if (down == 0f) header?.settle(0f)
        return Offset.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        if (down == 0f) header?.settle(0f) else header?.settle()
        return Velocity.Zero
    }

    /** The page was sent back to its top. That isn't the finger's scrolling, so nothing else tells. */
    fun toTop() {
        down = 0f
        scrolled = false
        header?.settle(0f)
    }

    companion object {
        private const val START = 8f
        val Saver: Saver<PageScroll, Float> = Saver(save = { it.down }, restore = { PageScroll(it) })
    }
}

/** This page's scrolling. Call it where [LocalTopTaps] are the page's own. */
@Composable
internal fun rememberPageScroll(header: HeaderSlide? = null): PageScroll {
    val scroll = rememberSaveable(saver = PageScroll.Saver) { PageScroll() }
    scroll.header = header
    val taps = LocalTopTaps.current
    LaunchedEffect(taps, scroll) { taps?.onEach { scroll.toTop() } }
    return scroll
}

/**
 * The page melts away behind the bar. [backdrop] is the cover behind the whole app (Glass); a page
 * that lies on a cover of its own gives it as [own].
 */
@Composable
internal fun BoxScope.BarFade(backdrop: String?, own: String?, scroll: PageScroll) {
    when (LocalSkin.current) {
        // Signature's page ends above the bar.
        Skin.SIGNATURE, Skin.POD -> return
        Skin.CASSETTE -> {
            val strength by animateFloatAsState(if (scroll.atEnd) 0f else 1f, tween(220), label = "barFade")
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(150.dp)
                    .progressiveBlur(null, from = 0f, to = 1f, alpha = strength),
            )
            return
        }
        else -> Unit
    }
    val below = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val edge = Modifier.align(Alignment.BottomCenter)
    Melt(backdrop, solid = below + 66.dp, melt = 62.dp, atTop = false, modifier = edge)
    if (own == null || LocalSkin.current != Skin.GLASS) return
    // Comes in together with the page's own background (PageStage).
    val context = LocalContext.current
    val shown = remember { Animatable(0f) }
    LaunchedEffect(own) {
        prepareCoverWash(context, own)
        shown.animateTo(1f, tween(Motion.SLOW, easing = Motion.StandardEase))
    }
    Melt(own, solid = below + 66.dp, melt = 62.dp, atTop = false, modifier = edge, strength = { shown.value })
}

/**
 * The page melts away under the header once something has [scrolled] there. [solid] is how far down
 * from the status bar nothing shows at all. [away]: how far the header itself has gone (0 to 1);
 * the fade goes with it and stays behind the status bar.
 */
@Composable
internal fun BoxScope.HeaderFade(
    backdrop: String?,
    scrolled: Boolean,
    solid: Dp = headerHeight,
    melt: Dp = 34.dp,
    away: () -> Float = { 0f },
) {
    val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    if (LocalSkin.current == Skin.CASSETTE) {
        val strength by animateFloatAsState(if (scrolled) 1f else 0f, tween(220), label = "headerFade")
        Box(Modifier.fillMaxWidth().height(status + 76.dp).progressiveBlur(null, from = 1f, to = 0f, alpha = strength))
        return
    }
    val shown = animateFloatAsState(if (scrolled) 1f else 0f, tween(200), label = "headerFade")
    Melt(
        art = backdrop,
        solid = status + solid,
        melt = melt,
        atTop = true,
        modifier = Modifier.align(Alignment.TopCenter),
        strength = { shown.value },
        rise = headerHeight,
        lift = away,
    )
}

/**
 * A strip of the page's own background over the page: all of it for [solid] from the edge, then
 * less and less over [melt], without a line anywhere. On Glass that background is a picture; it is
 * laid out over the whole page like the one behind it, so the two are one. [lift] (0 to 1) takes
 * the strip up by [rise].
 */
@Composable
private fun Melt(
    art: String?,
    solid: Dp,
    melt: Dp,
    atTop: Boolean,
    modifier: Modifier = Modifier,
    strength: () -> Float = { 1f },
    rise: Dp = 0.dp,
    lift: () -> Float = { 0f },
) {
    if (LocalSkin.current == Skin.GLASS) {
        Box(
            modifier
                .graphicsLayer {
                    alpha = strength()
                    clip = true
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawWithCache {
                    val mask = melting(Color.Black, solid.toPx(), size.height, atTop)
                    onDrawWithContent {
                        drawContent()
                        val up = lift() * rise.toPx()
                        translate(top = -up) { drawRect(mask, blendMode = BlendMode.DstIn) }
                        if (up > 0f) drawRect(Color.Black, Offset(0f, size.height - up), Size(size.width, up), blendMode = BlendMode.Clear)
                    }
                }
                .layout { measurable, constraints ->
                    val whole = measurable.measure(Constraints.fixed(constraints.maxWidth, constraints.maxHeight))
                    val strip = (solid + melt).roundToPx()
                    layout(constraints.maxWidth, strip) { whole.place(0, if (atTop) 0 else strip - constraints.maxHeight) }
                },
        ) { ArtworkBackdrop(art) }
        return
    }
    val page = if (LocalSkin.current == Skin.PLAIN) PlainColors.Page else Dot.Black
    Spacer(
        modifier
            .fillMaxWidth()
            .height(solid + melt)
            .graphicsLayer {
                alpha = strength()
                translationY = -lift() * rise.toPx()
            }
            .drawWithCache {
                val fill = melting(page, solid.toPx(), size.height, atTop)
                onDrawBehind { drawRect(fill) }
            },
    )
}

/** [color] for [solid] px from the edge, gone at [end] px. Eased, so there is no telling where it starts. */
private fun melting(color: Color, solid: Float, end: Float, atTop: Boolean): Brush {
    val s = solid / end
    fun stop(at: Float, share: Float) = (s + (1f - s) * at) to color.copy(alpha = color.alpha * share)
    val stops = listOf(0f to color, stop(0f, 1f), stop(0.25f, 0.84f), stop(0.5f, 0.5f), stop(0.75f, 0.16f), stop(1f, 0f))
    val placed = if (atTop) stops else stops.map { (at, c) -> 1f - at to c }.reversed()
    return Brush.verticalGradient(*placed.toTypedArray(), startY = 0f, endY = end)
}
