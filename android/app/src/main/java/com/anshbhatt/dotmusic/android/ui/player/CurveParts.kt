package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isUnspecified
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anshbhatt.dotmusic.android.ui.CardCorners
import com.anshbhatt.dotmusic.android.ui.LandsPoster
import com.anshbhatt.dotmusic.android.ui.LocalReduceEffects
import com.anshbhatt.dotmusic.android.ui.PosterCut
import com.anshbhatt.dotmusic.android.ui.cardOn
import com.anshbhatt.dotmusic.android.ui.formatTime
import com.anshbhatt.dotmusic.android.ui.layCard
import com.anshbhatt.dotmusic.android.ui.ownCover
import com.anshbhatt.dotmusic.android.ui.posterPlace
import com.anshbhatt.dotmusic.android.ui.rememberHole
import com.anshbhatt.dotmusic.android.ui.rememberPicture
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/*
 * What the two players with a curved cover (S-Curve, Wave) share. One side of the cover is cut
 * to a curve that bends round the buttons, and the song runs along that cut. The cover, the
 * line, its knob and the finger all follow the same points.
 */

/** Distances along a curved cover, in dp. */
object CurveRoom {
    /** From the cover's cut to the middle of the line. */
    const val COVER = 12f

    /** How close the middle of the line may come to a button's edge. */
    const val BUTTON = 11f

    const val LINE = 5f
    const val KNOB = 7.5f

    /** The knob under a finger. */
    const val KNOB_HELD = 11f

    /** The clear ring that sets the knob apart from the line. */
    const val RING = 3f
}

/** Letters have a little room of their own on the left; moved by this they start where lines and times do. */
val LetterRoom = 1.5.dp

/**
 * Half of a split screen held sideways: beside the lyrics a curve and its buttons have no room
 * there, so these designs show the cards instead.
 */
@Composable
fun noRoomForCurve(landscape: Boolean): Boolean = landscape && LocalConfiguration.current.screenWidthDp < 600

/** A round button's place, in pixels. */
data class Disc(val x: Float, val y: Float, val radius: Float) {
    fun holds(px: Float, py: Float) = hypot(px - x, py - y) <= radius
}

/** A button of [diameter] around a point, moved to whole pixels so it is drawn exactly there. */
fun disc(x: Float, y: Float, diameter: Float): Disc {
    val r = diameter.roundToInt() / 2f
    return Disc((x - r).roundToInt() + r, (y - r).roundToInt() + r, r)
}

/** Where everything on a curved cover goes, in pixels of its area. */
@Stable
class CurvedCover(
    /** The cover's box; the picture fills it and is cut on one side. */
    val picture: Size,
    /** The cut, from the start of the song to its end. */
    val cut: Curve,
    /** The corner of the box where the outline meets the end of the cut; the top left one is always whole. */
    val far: Offset,
    val line: Curve,
    /** True when the song runs down the screen, false when it runs across. */
    val down: Boolean,
    val play: Disc,
    val previous: Disc? = null,
    val next: Disc? = null,
    /** The corner of the box where the outline meets the start of the cut. */
    val near: Offset = Offset.Zero,
) {
    /** How far along the line a finger is: the knob keeps level with it, so it never skips round a bend. */
    fun fractionAt(point: Offset): Float =
        if (down) line.fractionWhere(line.ys, point.y) else line.fractionWhere(line.xs, point.x)
}

/** The share of the curve's length where [along] reaches [value]; [along] (its xs or ys) only ever grows. */
private fun Curve.fractionWhere(along: FloatArray, value: Float): Float {
    if (value <= along.first()) return 0f
    if (value >= along.last()) return 1f
    var lo = 0
    var hi = along.lastIndex
    while (lo < hi) {
        val mid = (lo + hi) / 2
        if (along[mid] >= value) hi = mid else lo = mid + 1
    }
    val span = along[lo] - along[lo - 1]
    val t = if (span <= 0f) 0f else (value - along[lo - 1]) / span
    return at[lo - 1] + (at[lo] - at[lo - 1]) * t
}

/** The points of the curve that [keep] says yes to. */
fun Curve.only(keep: (x: Float, y: Float) -> Boolean): Curve {
    val kept = xs.indices.filter { keep(xs[it], ys[it]) }
    return Curve(FloatArray(kept.size) { xs[kept[it]] }, FloatArray(kept.size) { ys[kept[it]] })
}

/**
 * The one arc that passes three buttons in a row at the same distance: a [big] one with a
 * [small] one on each side, [spacing] away and set back by [back] (radii and distances in
 * pixels). Returns how far behind the big button the middle of that arc lies.
 */
fun cradle(big: Float, small: Float, spacing: Float, back: Float): Float {
    val more = big - small
    return (spacing * spacing + back * back - more * more) / (2f * (back + more))
}

/** The cover's outline, built once. */
private class CurvedShape(cover: CurvedCover) : Shape {
    val path = Path().apply {
        moveTo(cover.far.x, cover.far.y)
        lineTo(0f, 0f)
        lineTo(cover.near.x, cover.near.y)
        cover.cut.addTo(this, connect = true)
        close()
    }
    private val outline = Outline.Generic(path)
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = outline
}

/**
 * The song's progress for a curved line. While the song's length isn't known the line stays
 * empty and can't be dragged; the time still counts.
 */
@Stable
class LineProgress(private val ui: PlayerUi, val seek: SeekState) {
    val known = ui.durationMs > 0
    val fraction: () -> Float = { if (known) seek.fraction else 0f }
    val elapsed: () -> Long = { if (known) seek.shownMs else ui.position.value }
    val total: String = if (known) formatTime(ui.durationMs) else "-:--"
}

@Composable
fun rememberLineProgress(ui: PlayerUi, seek: SeekState): LineProgress =
    remember(ui.position, ui.durationMs, seek) { LineProgress(ui, seek) }

/**
 * A cover with the part under it: that part takes the height it needs and the cover gets the
 * rest, up to [most] of the whole, so it never grows out of proportion on a tall phone.
 */
@Composable
fun CoverAbove(most: Float, cover: @Composable () -> Unit, under: @Composable () -> Unit, modifier: Modifier = Modifier) {
    Layout(contents = listOf(cover, under), modifier = modifier) { (covers, unders), c ->
        val w = c.maxWidth
        val h = c.maxHeight
        val low = unders.first().measure(Constraints(w, w, (h * (1f - most)).roundToInt(), h))
        val top = covers.first().measure(Constraints.fixed(w, h - low.height))
        layout(w, h) {
            top.place(0, 0)
            low.place(0, h - low.height)
        }
    }
}

/**
 * The curved cover with everything on it: the picture cut to its shape, the song's line along
 * the cut, the buttons in its bend and the time under a finger. [plan] says where it all goes
 * in an area of this size and is only asked once per size; keep it the same from one call to the
 * next. [onCard]: it fills a card instead of the top of the screen. [more] goes on top.
 */
@Composable
fun CurvedCoverArea(
    ui: PlayerUi,
    actions: PlayerActions,
    progress: LineProgress,
    plan: (w: Float, h: Float, dp: Float) -> CurvedCover,
    modifier: Modifier = Modifier,
    onCard: Boolean = false,
    more: @Composable BoxScope.(CurvedCover) -> Unit,
) {
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val cover = remember(plan, constraints.maxWidth, constraints.maxHeight, density.density) {
            plan(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat(), density.density)
        }
        fun Disc.size() = with(density) { (radius * 2f).toDp() }
        Box(Modifier.fillMaxSize().then(if (progress.known) Modifier.seekAlong(cover, progress.seek) else Modifier)) {
            CutPicture(ui, actions, cover, onCard)
            CurveLine(cover.line, progress)
            cover.previous?.let { PreviousButton(actions, Modifier.centredOn(it), it.size()) }
            cover.next?.let { NextButton(ui, actions, Modifier.centredOn(it), it.size()) }
            PlayButton(ui, actions, Modifier.centredOn(cover.play), cover.play.size())
            more(cover)
            SeekBubble(cover.line, cover.down, cover.picture.width, progress)
        }
    }
}

/** The cover, cut. Swiping it slides the picture behind its own outline. */
@Composable
private fun CutPicture(ui: PlayerUi, actions: PlayerActions, cover: CurvedCover, onCard: Boolean) {
    val shape = remember(cover) { CurvedShape(cover) }
    val glass = LocalPlayerLook.current.glass
    val picture = IntRect(0, 0, cover.picture.width.roundToInt(), cover.picture.height.roundToInt())
    val line = with(LocalDensity.current) { EDGE.roundToPx() }
    LandsPoster { curveCut(cover, onCard) }
    Box(Modifier.box(picture).posterPlace())
    Box(
        Modifier
            // As wide as the picture and its light edge, half of which is outside it.
            .box(IntRect(0, 0, picture.right + line, picture.bottom + line))
            .ownCover()
            // On glass the cut gets a fine light edge, so a dark cover doesn't melt into the background.
            .drawWithCache {
                val edge = if (glass) cover.edge() else null
                val stroke = Stroke(EDGE.toPx())
                onDrawWithContent {
                    drawContent()
                    if (edge != null) drawPath(edge, Color.White, alpha = EDGE_LIGHT, style = stroke)
                }
            },
    ) {
        Box(
            Modifier.box(picture).graphicsLayer {
                clip = true
                this.shape = shape
            },
        ) {
            PlayerCover(
                ui.song.thumbnail,
                Modifier
                    .fillMaxSize()
                    .swipeToSkip(actions)
                    .coverTouch(onHold = actions.pickStyle),
            )
        }
    }
}

/** The light edge along the cut on glass. */
private val EDGE = 1.dp
private const val EDGE_LIGHT = 0.18f

private fun CurvedCover.edge() = Path().also { cut.addTo(it) }

/** What the cut takes away of the picture's box, and a little beyond the sides it leaves it at. */
private fun CurvedCover.away() = Path().apply {
    val out = 8f
    if (down) {
        val right = maxOf(picture.width, cut.xs.max()) + out
        moveTo(cut.xs.first(), cut.ys.first() - out)
        cut.addTo(this, connect = true)
        lineTo(cut.xs.last(), cut.ys.last() + out)
        lineTo(right, cut.ys.last() + out)
        lineTo(right, cut.ys.first() - out)
    } else {
        moveTo(cut.xs.first() - out, cut.ys.first())
        cut.addTo(this, connect = true)
        lineTo(cut.xs.last() + out, cut.ys.last())
        lineTo(cut.xs.last() + out, picture.height + out)
        lineTo(cut.xs.first() - out, picture.height + out)
    }
    close()
}

/** How the poster is cut on its way here: a wave rises from its lower edge, an S comes in from its right one. */
@Composable
private fun curveCut(cover: CurvedCover, onCard: Boolean): PosterCut {
    val look = LocalPlayerLook.current
    val away = rememberHole(remember(cover) { cover.away() }, cover.picture, painted = !look.glass)
    val edge = if (!look.glass) null else {
        val width = with(LocalDensity.current) { EDGE.toPx() }
        rememberPicture(cover, Rect(0f, 0f, cover.picture.width, cover.picture.height)) {
            drawPath(cover.edge(), Color.White, alpha = EDGE_LIGHT, style = Stroke(width))
        }
    }
    return remember(cover, away, edge, look, onCard) {
        val corners = CardCorners(CoverCorner, bottom = cover.down, right = !cover.down)
        PosterCut { share, ground ->
            if (share > 0f) scale(if (cover.down) share else 1f, if (cover.down) 1f else share, Offset(size.width, size.height)) {
                with(away) { cut(if (onCard) cardOn(ground, look.cardColor) else ground) }
                if (edge != null) drawLayer(edge)
            }
            if (onCard) {
                if (ground.isUnspecified) layCard(look.cardColor)
                with(corners) { cutCorners(share, ground) }
            }
        }
    }
}

/**
 * How far the knob still is from where the song is. That is 0 unless the song has just jumped (a
 * tap on the line, the next song): then the knob slides over instead of blinking to its new place.
 */
@Composable
internal fun rememberSlide(progress: LineProgress): Animatable<Float, AnimationVector1D> {
    val slide = remember { Animatable(0f) }
    val now by rememberUpdatedState(progress)
    val still = LocalReduceEffects.current
    LaunchedEffect(slide, still) {
        var last = now.fraction()
        snapshotFlow { now.fraction() }.collect { f ->
            val jump = last - f
            last = f
            if (now.seek.dragging) {
                slide.snapTo(0f)
            } else if (!still && abs(jump) > 0.02f) {
                launch {
                    slide.snapTo((slide.value + jump).coerceIn(-1f, 1f))
                    slide.animateTo(0f, spring(dampingRatio = 0.9f, stiffness = 300f, visibilityThreshold = 0.0005f))
                }
            }
        }
    }
    return slide
}

/** The song along [curve]: the played part in the accent, with the knob on its end. */
@Composable
internal fun CurveLine(curve: Curve, progress: LineProgress) {
    val look = LocalPlayerLook.current
    val slide = rememberSlide(progress)
    val knob = animateFloatAsState(
        targetValue = if (progress.seek.dragging) CurveRoom.KNOB_HELD else CurveRoom.KNOB,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 800f),
        label = "curveKnob",
    )
    val room = with(LocalDensity.current) { (CurveRoom.KNOB_HELD + 5f).dp.toPx() }
    val bounds = remember(curve, room) {
        IntRect(
            floor(curve.xs.min() - room).toInt(),
            floor(curve.ys.min() - room).toInt(),
            floor(curve.xs.max() + room).toInt() + 1,
            floor(curve.ys.max() + room).toInt() + 1,
        )
    }
    Spacer(
        Modifier
            .box(bounds)
            .then(if (progress.known) Modifier.seekSemantics(progress.seek) else Modifier.clearAndSetSemantics { })
            // Its own layer, so the knob can clear a ring round itself on any background.
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val own = curve.moved(-bounds.left.toFloat(), -bounds.top.toFloat())
                val whole = Path().also { own.addTo(it) }
                val played = Path()
                val stroke = Stroke(CurveRoom.LINE.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val ring = CurveRoom.RING.dp.toPx()
                onDrawBehind {
                    val f = (progress.fraction() + slide.value).coerceIn(0f, 1f)
                    val at = own.pointAt(f)
                    val r = knob.value.dp.toPx()
                    drawPath(whole, look.track, style = stroke)
                    played.rewind()
                    own.addTo(played, f)
                    drawPath(played, look.accent, style = stroke)
                    drawCircle(Color.Black, r + ring, at, blendMode = BlendMode.Clear)
                    drawCircle(look.accent, r, at)
                }
            },
    )
}

/**
 * The time under the finger, in a pill beside the knob: to its left on a line going down, above it
 * on one going across. It has the text's colour, not the cover's, so it stands out on any cover.
 * With [stays] it keeps to the place at that share of the line, where it covers no button.
 */
@Composable
internal fun SeekBubble(line: Curve, down: Boolean, width: Float, progress: LineProgress, stays: Float? = null) {
    val look = LocalPlayerLook.current
    AnimatedVisibility(
        visible = progress.seek.dragging,
        enter = fadeIn(tween(120)) + scaleIn(spring(dampingRatio = 0.65f, stiffness = 800f), initialScale = 0.7f),
        exit = fadeOut(tween(180)) + scaleOut(tween(180), targetScale = 0.8f),
        modifier = Modifier.layout { measurable, _ ->
            val pill = measurable.measure(Constraints())
            val far = 34.dp.toPx()
            val edge = 8.dp.toPx()
            layout(0, 0) {
                val at = line.pointAt(stays ?: progress.fraction())
                val x = if (down) at.x - far - pill.width else at.x - pill.width / 2f
                val y = if (down) at.y - pill.height / 2f else at.y - far - pill.height
                pill.place(
                    x.coerceIn(edge, (width - edge - pill.width).coerceAtLeast(edge)).roundToInt(),
                    y.coerceAtLeast(edge).roundToInt(),
                )
            }
        },
    ) {
        DotTime(
            progress.elapsed,
            color = if (look.glass) look.onAccent else look.fill,
            size = 22.sp,
            modifier = Modifier
                .background(look.ink, CircleShape)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

/** Time gone on the left, the song's length on the right, under the ends of a line. */
@Composable
fun DotTimeRow(progress: LineProgress, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        DotTime(progress.elapsed)
        DotTime(progress.total)
    }
}

/** Puts the middle of this on a button's place in its parent. */
internal fun Modifier.centredOn(disc: Disc): Modifier = layout { measurable, _ ->
    val p = measurable.measure(Constraints())
    layout(0, 0) { p.place((disc.x - p.width / 2f).roundToInt(), (disc.y - p.height / 2f).roundToInt()) }
}

/** Gives this exactly these pixels of its parent. */
internal fun Modifier.box(bounds: IntRect): Modifier = layout { measurable, _ ->
    val p = measurable.measure(Constraints.fixed(bounds.width, bounds.height))
    layout(0, 0) { p.place(bounds.left, bounds.top) }
}

/**
 * Drag along the line to move the song, tap it to jump. Only a finger that comes down close to
 * the line and not on a button counts, and it is seen here before the cover and the screen see
 * it. A swipe across the line is left to them: up for the lyrics, sideways to skip.
 */
private fun Modifier.seekAlong(cover: CurvedCover, seek: SeekState): Modifier = pointerInput(cover, seek) {
    val reach = 24.dp.toPx()
    val grip = 28.dp.toPx()
    val slop = viewConfiguration.touchSlop
    val buttons = listOfNotNull(cover.play, cover.previous, cover.next)
    fun along(by: Offset) = if (cover.down) by.y else by.x
    fun across(by: Offset) = if (cover.down) by.x else by.y
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val from = down.position
        if (cover.line.distanceTo(from.x, from.y) > reach || buttons.any { it.holds(from.x, from.y) }) return@awaitEachGesture
        // The cover's own hold must not start while a finger rests on the line.
        down.consume()
        // Grabbed by the knob, it moves with the finger instead of jumping to it first.
        val off = cover.line.pointAt(seek.fraction) - from
        val held = if (abs(along(off)) < grip) off else Offset.Zero
        var moving = false
        while (true) {
            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
            if (change == null || change.isConsumed) {
                if (moving) seek.cancel()
                break
            }
            if (change.changedToUpIgnoreConsumed()) {
                change.consume()
                if (moving) seek.end() else seek.jump(cover.fractionAt(from))
                break
            }
            if (!moving) {
                val by = change.position - from
                if (abs(across(by)) > slop && abs(across(by)) > abs(along(by))) break
                moving = abs(along(by)) > slop
            }
            if (moving) {
                change.consume()
                seek.move(cover.fractionAt(change.position + held))
            }
        }
    }
}
