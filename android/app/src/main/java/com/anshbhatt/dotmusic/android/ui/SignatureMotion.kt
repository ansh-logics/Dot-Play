package com.anshbhatt.dotmusic.android.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * A place on screen that a part reports, read fresh (root px) at the moment it is needed. With
 * [whole] it counts what is off the screen, too.
 */
class Spot(private val whole: Boolean = false) {
    internal var coords: LayoutCoordinates? = null
    private val here get() = coords?.takeIf { it.isAttached }

    /** Its own size, whatever it is scaled to. */
    internal val size: Size? get() = here?.size?.toSize()

    fun rect(): Rect? = here?.let { it.findRootCoordinates().localBoundingBoxOf(it, clipBounds = !whole) }

    /** The same, seen from inside [other]. */
    internal fun rect(other: Spot): Rect? {
        val from = other.here ?: return rect()
        return here?.let { from.localBoundingBoxOf(it, clipBounds = !whole) }
    }
}

/**
 * Shared state of the Signature transitions. Screen parts report where they are, and one
 * value, [player], drives the whole mini-player -> player transition: 0 = mini, 1 = full.
 * Everything that moves reads the same value in its draw phase, so nothing can drift apart.
 */
object Flight {
    val miniPill = Spot()
    val miniCover = Spot()
    val playerCover = Spot(whole = true)
    val searchButton = Spot()

    /** The player's design. The place of its cover is measured in it, so it doesn't matter where the design itself is just now. */
    internal val design = Spot(whole = true)

    val player = Animatable(0f).apply { updateBounds(0f, 1f) }

    /** True while the Signature player transition is in use (other skins never set it). */
    var enabled by mutableStateOf(false)
        internal set

    /**
     * True from shortly before the player moves until it has come to rest. The poster flies then, in
     * place of the player's own cover, and what doesn't change on the way is kept as pictures.
     */
    var airborne by mutableStateOf(false)
        internal set

    /** The poster has been drawn for a frame, still under the player's own cover: now it can take its place without a gap. */
    internal var ahead by mutableStateOf(false)

    /** True while a finger rests on the mini player: the player is made ready then, before it is asked for. */
    internal var held by mutableStateOf(false)

    /** True as soon as a finger comes down there: the page is made a picture at once, so that is done when the player is put together. */
    internal var touched by mutableStateOf(false)

    /** The player rises out of the bar, as a surface as wide as the screen. Else it grows out of the mini player itself. */
    internal var rises by mutableStateOf(false)

    /** True while a finger is dragging the transition (swipe up on the mini player, or down in the player). */
    var scrub by mutableStateOf(false)
        private set

    /** Bumped when a drag ends, so the transition settles from wherever the finger left it. */
    var settle by mutableStateOf(0)
        private set

    /** How fast it moves, in whole ways a second. The next move goes on at that speed, whether a finger lets go or the player turns round on its way. */
    internal var speed = 0f

    /** How the design on screen cuts its cover. */
    internal var cut by mutableStateOf<PosterCut?>(null)

    /** Where the pill and the cover start, and where the cover lands: taken anew whenever a move begins. */
    internal var pill by mutableStateOf<Rect?>(null)
        private set
    internal var coverFrom by mutableStateOf<Rect?>(null)
        private set
    internal var coverTo by mutableStateOf<Rect?>(null)
        private set

    /** The size of the player's cover in its own pixels: [coverTo], unless the design draws it smaller or larger just now. */
    internal var coverSize by mutableStateOf<Size?>(null)
        private set

    internal fun measure() {
        pill = miniPill.rect() ?: pill
        coverFrom = miniCover.rect() ?: coverFrom
        coverTo = playerCover.rect(design) ?: coverTo
        coverSize = playerCover.size ?: coverSize
    }

    /** Back in the bar: the next move starts from places of its own. */
    internal fun forget() {
        coverFrom = null
        coverTo = null
        coverSize = null
    }

    /** Where the poster is now; null until the places are known. */
    internal val poster: Rect?
        get() {
            val a = coverFrom ?: return null
            val b = coverTo?.takeIf { it.width > 1f && it.height > 1f } ?: return null
            return lerpRect(a, b, player.value)
        }

    /** How far the design's cut has come into the poster. It is under way almost at once, and through before the rest is in sight. */
    internal val cutShare: Float get() = smooth((player.value - 0.08f) / 0.7f)

    /** Opacity of everything in the player but the poster. */
    internal val partsAlpha: Float get() = smooth((player.value - 0.45f) / 0.5f)

    /** How solid the player's surface is. It comes into sight over the first part of the way, over the real bar. */
    internal val surfaceAlpha: Float get() = (player.value / 0.1f).coerceIn(0f, 1f)

    /** The upper edge of the surface that [rises], in a screen so high. It starts at the top of the bar, a little above the pill. */
    internal fun Density.surfaceTop(height: Float): Float = ((pill?.top ?: (height - 84.dp.toPx())) - 10.dp.toPx()) * (1f - player.value)

    /** The rounding of its upper corners: the sheet's own curve at first, and flat as it arrives. */
    internal fun Density.surfaceCorner(): Float = 34.dp.toPx() * (1f - smooth((player.value - 0.6f) / 0.4f))

    /** The way of the player's upper edge, in px. A finger takes it along, so it stays under it. */
    private val way: Float get() = (miniPill.rect() ?: pill)?.top?.takeIf { it > 1f } ?: 2000f

    /** A finger or the back gesture takes hold of the open player. */
    internal fun grab() {
        if (scrub) return
        if (!airborne) measure()
        airborne = true
        scrub = true
    }

    /** A finger begins to pull the mini player up. */
    internal fun lift() {
        scrub = true
    }

    /** Follows the finger by [delta] px, down is positive. */
    internal suspend fun pull(delta: Float) = player.snapTo((player.value - delta / way).coerceIn(0f, 1f))

    /** The finger lets go at [velocity] px a second, down is positive. */
    internal fun release(velocity: Float = 0f) {
        speed = -velocity / way
        scrub = false
        settle++
    }

    /** The screen itself went, perhaps in the middle of a pull (the phone was turned): nobody lets go then. */
    internal fun reset() {
        enabled = false
        scrub = false
        held = false
        touched = false
        airborne = false
        ahead = false
        speed = 0f
        forget()
    }

    /** The real mini cover hides as soon as the poster leaves it. */
    val hideMiniCover: Boolean get() = enabled && airborne && player.value > 0.001f && poster != null

    /**
     * On the way there is the poster, in place of the player's own cover and background. On the way up it is so from the
     * start; on the way down the player stays as it is until the poster lies ready under it. Derived, so what reads it
     * is drawn again when it turns, not in every frame.
     */
    val hidePlayerCover: Boolean by derivedStateOf { enabled && player.value < 1f && (ahead || player.value < 0.9f) }

    /** The player is on its way or lies over the page. */
    internal val covers: Boolean by derivedStateOf { enabled && (airborne || player.value >= 1f) }
}

/**
 * Asks whether this part of the screen has to stand still just now. On the way between the mini player and the player
 * the page and the player are pictures that are only laid on the screen. Were the smallest dot in one of them to move,
 * all of that picture would have to be painted again, in every frame. The page stands still under the open player, too.
 */
internal val LocalHeldStill = staticCompositionLocalOf<() -> Boolean> { { Flight.airborne } }

private val PageHeldStill = { Flight.covers }

/** The page with the bar: what the player opens over. */
@Composable
internal fun BehindPlayer(content: @Composable BoxScope.() -> Unit) {
    CompositionLocalProvider(LocalHeldStill provides PageHeldStill) {
        Box(Modifier.fillMaxSize().behindPlayer(), content = content)
    }
}

/** An endless movement that waits at its last value while this part of the screen has to stand still. Read it while drawing. */
@Composable
internal fun State<Float>.standsStill(): State<Float> {
    val held = LocalHeldStill.current
    return remember(this, held) { StandsStill(this, held) }
}

internal class StandsStill(private val moving: State<Float>, private val held: () -> Boolean) : State<Float> {
    private var last = Float.NaN
    // While it is held the movement itself isn't read, so it asks for no new picture.
    override val value: Float
        get() {
            if (last.isNaN() || !held()) last = moving.value
            return last
        }
}

/** Collects this flow, except while the player is on its way: then the value stays as it was at the start. */
@Composable
internal fun <T> StateFlow<T>.collectAtRest(): State<T> {
    val now = collectAsStateWithLifecycle()
    val shown = remember(this) { mutableStateOf(value) }
    LaunchedEffect(now, shown) {
        snapshotFlow { Flight.airborne to now.value }.collect { (moves, value) -> if (!moves) shown.value = value }
    }
    return shown
}

/** Remembers where this element is, for [Flight]. */
fun Modifier.reportTo(spot: Spot): Modifier = onGloballyPositioned { spot.coords = it }

/** A rect with rounded top corners (or all corners), in the layer's own coordinates. */
internal class MorphShape(
    private val rect: Rect,
    private val radius: Float,
    private val topOnly: Boolean = false,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = CornerRadius(radius.coerceAtLeast(0f))
        return Outline.Rounded(
            if (topOnly) RoundRect(rect, topLeft = r, topRight = r, bottomRight = CornerRadius.Zero, bottomLeft = CornerRadius.Zero)
            else RoundRect(rect, r),
        )
    }
}

/** All of the width, down to [bottom]. */
private class DownTo(private val bottom: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rectangle(Rect(0f, 0f, size.width, bottom.coerceIn(0f, size.height)))
}

/** A circle at [center] with [radius], in the layer's own coordinates. */
private class CircleRevealShape(private val center: Offset, private val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(Path().apply { addOval(Rect(center, radius.coerceAtLeast(0f))) })
}

internal fun lerpRect(a: Rect, b: Rect, t: Float) = Rect(
    a.left + (b.left - a.left) * t,
    a.top + (b.top - a.top) * t,
    a.right + (b.right - a.right) * t,
    a.bottom + (b.bottom - a.bottom) * t,
)

private fun smooth(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

/**
 * How the player opens and shuts. A spring takes over at the speed the finger let go with, so nothing halts in
 * between; it would run a hair past its goal and so ends there at once instead of creeping up to it.
 */
private val Unfold = spring(dampingRatio = 0.9f, stiffness = 230f, visibilityThreshold = 0.0004f)
private val Fold = spring(dampingRatio = 0.9f, stiffness = 300f, visibilityThreshold = 0.0004f)

/**
 * The Signature player transition:
 *  - the dark bar under the sheet rises as one full-width surface until it fills the screen;
 *    its top corners start as the sheet's curve and flatten as it arrives, and its colour
 *    turns from the base to the page colour ([fromColor] -> [toColor]) on the way;
 *  - the page behind dims a little, so the rising surface reads as a layer above it;
 *  - the mini player's cover is the poster ([Poster]): it grows out of its place there and is cut to
 *    the design's shape on the way, until it lies where the player's own cover is, cut the same;
 *  - the player is laid out before anything moves. The rest of it comes into sight round the poster and
 *    grows with it, as one picture ([growsWithPoster]);
 *  - one value ([Flight.player]) drives every part and can be reversed mid-way.
 * Start and end places are measured when the move starts. Per frame only the poster is drawn; for all
 * the rest only layer properties change: no relayout, no recomposition, and no picture is made anew.
 * And what can't be seen isn't laid on the screen either. A phone that has been at rest is slow for the
 * first moments, just when all this starts, and then every layer as large as the screen counts.
 *
 * With [fromPill] (Glass, Plain) there is no bar to rise from: the floating mini player itself
 * grows into the player, and [background] shows through it from the first moment.
 */
@Composable
fun PlayerExpand(
    visible: Boolean,
    fromColor: Color,
    toColor: Color,
    cover: String?,
    fromPill: Boolean = false,
    background: (@Composable () -> Unit)? = null,
    onBack: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val progress = Flight.player
    // The back gesture lets the player down a little under the finger, then closes it.
    PredictiveBackHandler(enabled = visible) { swipe ->
        try {
            swipe.collect {
                Flight.grab()
                progress.snapTo(1f - 0.14f * it.progress)
            }
            Flight.release()
            onBack()
        } catch (e: CancellationException) {
            Flight.release()
            throw e
        }
    }
    DisposableEffect(Unit) {
        Flight.enabled = true
        onDispose { Flight.reset() }
    }
    DisposableEffect(fromPill) {
        Flight.rises = !fromPill
        onDispose { Flight.rises = false }
    }
    // Kept as long as there is a song, so its cover is at hand the moment the player opens.
    val art = rememberPosterArt(cover)
    var open by remember { mutableStateOf(visible) }
    var first by remember { mutableStateOf(true) }
    val there = open || Flight.held
    var laidOut by remember { mutableStateOf(false) }
    LaunchedEffect(there) {
        laidOut = false
        if (!there) return@LaunchedEffect
        // This runs once the player is put together; a frame later it is laid out and drawn, so the move starts clean.
        withFrameNanos { }
        laidOut = true
    }
    suspend fun ready() {
        open = true
        Flight.airborne = true
        snapshotFlow { laidOut }.first { it }
        Flight.measure()
    }
    LaunchedEffect(Flight.airborne) {
        if (Flight.airborne) withFrameNanos { }
        Flight.ahead = Flight.airborne
    }
    // Under a finger that only rests on the mini player everything is made ready, unseen.
    LaunchedEffect(Flight.held) { if (!open) Flight.airborne = Flight.held }
    // A finger pulls the mini player up: show the player and measure the places, then just follow [progress].
    LaunchedEffect(Flight.scrub) {
        if (Flight.scrub && (!open || Flight.poster == null)) ready()
    }
    LaunchedEffect(visible, Flight.settle) {
        if (first) {
            first = false
            progress.snapTo(if (visible) 1f else 0f)
            return@LaunchedEffect
        }
        if (Flight.scrub) return@LaunchedEffect
        if (visible) {
            if (!open || Flight.poster == null) ready()
            progress.animateTo(1f, Unfold, Flight.speed) { Flight.speed = velocity }
            Flight.speed = 0f
            Flight.airborne = false
        } else {
            if (!Flight.airborne) {
                Flight.measure()
                Flight.airborne = true
                // One frame at rest, for the poster to be drawn under the cover and the page behind to become a picture.
                withFrameNanos { }
            }
            progress.animateTo(0f, Fold, Flight.speed) { Flight.speed = velocity }
            Flight.speed = 0f
            open = false
            Flight.airborne = Flight.held
            Flight.forget()
        }
    }
    if (!there) return

    // The colour of the surface just now; none if it shows the [background].
    val ground: (() -> Color)? = remember(fromColor, toColor, background == null) {
        if (background != null) null
        else if (toColor == fromColor) ({ fromColor })
        else ({ toColor.copy(alpha = smooth(progress.value)).compositeOver(fromColor) })
    }

    // The rising surface.
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                if (!Flight.hidePlayerCover) return@graphicsLayer
                shape = if (fromPill) {
                    val p = progress.value
                    // The pill's own outline, growing to the screen's.
                    val full = Rect(0f, 0f, size.width, size.height)
                    val start = Flight.pill ?: Rect(12.dp.toPx(), size.height - 84.dp.toPx(), size.width - 12.dp.toPx(), size.height - 32.dp.toPx())
                    MorphShape(
                        lerpRect(start, full, p),
                        radius = start.height / 2f + (40.dp.toPx() - start.height / 2f) * smooth(p / 0.5f) - 40.dp.toPx() * smooth((p - 0.7f) / 0.3f),
                    )
                } else {
                    with(Flight) { MorphShape(Rect(0f, surfaceTop(size.height), size.width, size.height), surfaceCorner(), topOnly = true) }
                }
                clip = true
            },
    ) {
        // What there is on the way. Once it has arrived the player draws its own background and its own cover. The two change
        // places while drawing, never by putting one of them in or taking it out: that would come a frame early or late.
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    // One colour needs no picture of its own; the soft cover is a lot to draw and is kept as one.
                    compositingStrategy = if (ground == null && Flight.airborne) CompositingStrategy.Offscreen else CompositingStrategy.ModulateAlpha
                    alpha = if (Flight.airborne) Flight.surfaceAlpha else 0f
                }
                .drawBehind { if (ground != null) drawRect(ground()) },
        ) {
            if (background != null) background()
        }
        Poster(art, ground)
        content()
    }
}

/**
 * The player's design grows with the poster as if the two were one picture, and comes into sight on the way. While it
 * does it is kept as a picture; before that it is far away, so that nothing unseen takes a tap.
 */
internal fun Modifier.growsWithPoster(): Modifier = graphicsLayer {
    if (!Flight.hidePlayerCover) return@graphicsLayer
    compositingStrategy = CompositingStrategy.Offscreen
    alpha = Flight.partsAlpha
    val r = Flight.poster
    val b = Flight.coverTo
    if (alpha == 0f) {
        translationX = 100_000f
    } else if (r != null && b != null) {
        transformOrigin = TransformOrigin(0f, 0f)
        scaleX = r.width / b.width
        scaleY = r.height / b.height
        translationX = r.left - b.left * scaleX
        translationY = r.top - b.top * scaleY
    }
}.reportTo(Flight.design)

/**
 * What the player opens over. While it moves this is one picture that is only laid on the screen again, as far down as it
 * is seen; under the open player it isn't drawn at all.
 */
private fun Modifier.behindPlayer(): Modifier = graphicsLayer {
    if (!Flight.enabled) return@graphicsLayer
    if (Flight.airborne) {
        compositingStrategy = CompositingStrategy.Offscreen
        // It dims a little as the player rises, over the black behind it.
        alpha = 1f - 0.32f * Flight.player.value
        if (Flight.rises && Flight.surfaceAlpha >= 1f) with(Flight) {
            shape = DownTo(surfaceTop(size.height) + surfaceCorner() + 1f)
            clip = true
        }
    } else if (Flight.player.value >= 1f) {
        alpha = 0f
    } else if (Flight.touched) {
        compositingStrategy = CompositingStrategy.Offscreen
    }
}

/**
 * Circular reveal: shows this content through a circle growing from [center] (root px; null =
 * bottom right) until it covers everything. [fraction] 0 -> 1; at 1 the clip is removed.
 */
fun Modifier.circleReveal(fraction: () -> Float, center: () -> Offset?): Modifier = graphicsLayer {
    val f = fraction()
    if (f < 1f) {
        val c = center() ?: Offset(size.width, size.height)
        val reach = hypot(max(c.x, size.width - c.x), max(c.y, size.height - c.y))
        shape = CircleRevealShape(c, reach * f)
        clip = true
    }
}

/**
 * Swipe up on the mini player: the player opens under the finger. [onSettle] gets true to stay
 * open, false to fall back, decided by where and how fast the finger let go.
 */
@Composable
fun Modifier.expandPlayerOnDrag(onSettle: (Boolean) -> Unit): Modifier {
    val scope = rememberCoroutineScope()
    return draggable(
        state = rememberDraggableState { delta -> scope.launch { Flight.pull(delta) } },
        orientation = Orientation.Vertical,
        onDragStarted = { Flight.lift() },
        onDragStopped = { velocity ->
            onSettle(velocity < -900f || (velocity < 900f && Flight.player.value > 0.28f))
            Flight.release(velocity)
        },
    )
}

/** So long a finger lies still on the mini player before the player is made ready under it. */
private const val REST_MS = 40L

/**
 * On the mini player: a finger that lies on it, not on one of its buttons, or that starts to go up will most likely
 * open the player. It is put together at that moment, so the tap or the swipe finds it ready. The page is made a picture
 * before that, as soon as the finger comes down: the two in one frame would be a lot.
 */
internal fun Modifier.readiesPlayer(): Modifier = pointerInput(Unit) {
    try {
        coroutineScope {
            var over: Job? = null
            awaitEachGesture {
                val down = awaitFirstDown()
                if (!Flight.enabled) return@awaitEachGesture
                over?.cancel()
                Flight.touched = true
                // A little longer than the finger, for what the tap or the swipe has just begun.
                fun letGo() = launch {
                    delay(300)
                    Flight.held = false
                    Flight.touched = false
                }
                val near = viewConfiguration.touchSlop / 3f
                var tapped = false
                val likely = withTimeoutOrNull(REST_MS) {
                    var yes: Boolean? = null
                    while (yes == null) {
                        val finger = awaitPointerEvent(PointerEventPass.Final).changes.firstOrNull { it.id == down.id }
                        val way = finger?.let { it.position - down.position } ?: Offset.Zero
                        tapped = finger?.pressed == false
                        yes = when {
                            finger == null || tapped -> false
                            // Sideways it is after the next song.
                            abs(way.x) > near && abs(way.x) > abs(way.y) -> false
                            way.y < -near -> true
                            way.y > near -> false
                            else -> null
                        }
                    }
                    yes
                } ?: true
                if (!likely) {
                    Flight.held = false
                    if (tapped) over = letGo() else Flight.touched = false
                    return@awaitEachGesture
                }
                Flight.held = true
                do {
                    val now = awaitPointerEvent(PointerEventPass.Final)
                } while (now.changes.any { it.pressed })
                over = letGo()
            }
        }
    } finally {
        Flight.held = false
        Flight.touched = false
    }
}
