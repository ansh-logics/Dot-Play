package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.anshbhatt.dotmusic.android.ui.Dot
import com.anshbhatt.dotmusic.android.ui.LandsPoster
import com.anshbhatt.dotmusic.android.ui.LyricSetting
import com.anshbhatt.dotmusic.android.ui.PosterCut
import com.anshbhatt.dotmusic.android.ui.away
import com.anshbhatt.dotmusic.android.ui.ownCover
import com.anshbhatt.dotmusic.android.ui.posterPlace
import com.anshbhatt.dotmusic.android.ui.thumb
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * S-Curve, upright. One long line runs down the whole screen: the cover is on one side of it, and the song, its buttons
 * and its lyrics are on the other. The page is like water along that line. The buttons lie in one drop that swells
 * under a finger, the time of a song that is being moved hangs on the edge as another, and the next song pours over
 * the cover out of the button that asked for it. [FlowPlan] says where everything goes, in dp.
 */

private const val HALF = PI.toFloat()
private fun degrees(a: Float) = a * 180f / HALF

/** Pixels of the finer cover: this one is as high as the screen. */
private const val FINEST = 2048

/** The light edge along the cut on glass. */
private const val RIM = 0.30f

/** Shapes end so far outside the screen, in dp, that nothing of their ends is seen. */
private const val OUT = 8f

@Composable
internal fun BoxScope.FlowPage(ui: PlayerUi, actions: PlayerActions, plan: FlowPlan, pull: LyricsPull) {
    val density = LocalDensity.current.density
    val look = LocalPlayerLook.current
    val seek = rememberSeek(ui, actions)
    val progress = rememberLineProgress(ui, seek)
    val slide = rememberSlide(progress)
    val deck = rememberSongDeck(ui, actions)
    val held = animateFloatAsState(if (seek.dragging) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 420f), label = "flowHeld")
    val knob = remember(plan, pull, progress, slide, held) { FlowKnob(plan, pull, progress, slide, held) }
    val press = rememberFlowPress()
    val setting = remember(plan, pull, density) { flowSetting(plan, pull, density) }
    val places = remember(plan, density) { listOf(plan.seekPlace(0f, density), plan.seekPlace(1f, density)) }
    ClockOnCover(ui.song.thumbnail, opened = ClockGround.COVER)
    Box(Modifier.fillMaxSize().then(if (progress.known) Modifier.seekOn(seek, places) { places[if (pull.value > 0.5f) 1 else 0] } else Modifier)) {
        // The page lies under the cover: words that have no room beside the line on their way are under it, too.
        PulledLyrics(
            ui = ui,
            actions = actions,
            plan = plan,
            pull = pull,
            ink = look.ink,
            from = { v -> lerp(plan.words.small - 18f, plan.list.top, v) },
            to = { v -> lerp(plan.row - 10f, plan.list.bottom, part(v, 0f, 0.55f)) },
            setting = setting,
            // They take over from the line on the page while it is still at its place, so it just goes on.
            seen = { v -> part(v, 0.02f, 0.11f) },
            under = { v -> buttonsPass(plan, v) },
        )
        FlowCover(ui, actions, deck, plan, pull, knob)
        FlowLine(plan, knob, progress)
        FlowPond(plan, pull, press)
        WordsOnPage(ui, deck, plan, pull, times = progress, along = setting.along)
        val aside = remember(plan) { plan.curve(1f).xAt(plan.title) + 16f }
        // The buttons come past its place, so it waits for them.
        OpenedTitle(ui, plan.title, plan.w + 2f * FlowPlan.BESIDE, pull, beside = aside - PageRoom.SIDE, seen = { v -> part(v, 0.95f, 1f) })
        LikeButton(ui, actions, Modifier.follows(plan.quietX(0), plan.row, plan, pull))
        ShuffleButton(ui, actions, Modifier.follows(plan.quietX(1), plan.row, plan, pull))
        RepeatButton(ui, actions, Modifier.follows(plan.quietX(2), plan.row, plan, pull))
        QueueButton(actions, Modifier.follows(plan.quietX(3), plan.row, plan, pull))
        LyricsArrow(pull, Modifier.follows(plan.quietX(4), plan.row, plan, pull))
        PreviousButton(actions, Modifier.flows(plan.previousX, plan.previousY, pull), plan.skip.dp, Color.Transparent, press.previous)
        NextButton(ui, actions, Modifier.flows(plan.nextX, plan.nextY, pull), plan.skip.dp, Color.Transparent, press.next)
        PlayButton(ui, actions, Modifier.flows(plan.playX, plan.playY, pull), height = (plan.play * 2f).dp, interaction = press.play)
        FlowTime(knob, progress)
        PageTopButtons(ui, actions)
        LyricsTiming(ui, actions, plan.w, pull)
    }
}

/** The middle of this at [x], [y], both on the shut page and on the open one. */
private fun Modifier.flows(x: Glide, y: Glide, pull: LyricsPull): Modifier = middleAt(x.shut, y.shut).graphicsLayer {
    translationX = x.by.dp.toPx() * pull.value
    translationY = y.by.dp.toPx() * pull.value
}

/** The same at the height [y], for what goes with the line. */
private fun Modifier.follows(x: Glide, y: Float, plan: FlowPlan, pull: LyricsPull): Modifier =
    middleAt(x.shut, y).graphicsLayer { translationX = x.by.dp.toPx() * plan.lead(pull.value) }

/** On their way down the buttons pass over the words, which are gone round them. */
private fun DrawScope.buttonsPass(plan: FlowPlan, v: Float) {
    if (v <= 0f || v >= 1f) return
    fun gone(x: Glide, y: Glide, r: Float) =
        drawCircle(Color.Black, (r + 9f).dp.toPx(), Offset(x.at(v).dp.toPx(), (y.at(v) - plan.list.top).dp.toPx()), blendMode = BlendMode.Clear)
    gone(plan.playX, plan.playY, plan.pool)
    gone(plan.previousX, plan.previousY, plan.pond)
    gone(plan.nextX, plan.nextY, plan.pond)
}

/** The line and the buttons beside it, for a finger that wants to move the song. */
private fun FlowPlan.seekPlace(v: Float, dp: Float): SeekPlace {
    fun disc(x: Glide, y: Glide, radius: Float) = Disc(x.at(v) * dp, y.at(v) * dp, radius * dp)
    return SeekPlace(
        line = curve(v).points(dp),
        buttons = listOf(disc(playX, playY, pool), disc(previousX, previousY, pond), disc(nextX, nextY, pond)) + (0..4).map { disc(quietX(it), Glide(row, row), 20f) },
        // Beside the open line there are words to tap on.
        reach = if (v == 0f) 24.dp else 16.dp,
    )
}

/** The lyrics of this page: every row starts beside the line. */
private fun flowSetting(plan: FlowPlan, pull: LyricsPull, dp: Float): LyricSetting = lyricSetting(plan, centered = false).copy(
    along = { baseline, width ->
        val v = pull.value
        // Shut, exactly where the line on the page stands. None ever goes past the screen's side.
        min(plan.rowX(plan.list.top + baseline / dp + (1f - v) * plan.carry, v) - 1f, plan.w - 8f - width / dp) * dp
    },
    wide = plan.rowWidth.dp,
)

/** Where the song is on the line just now, and how far the drop with its time has come out there. All of it is read while drawing. */
@Stable
private class FlowKnob(
    private val plan: FlowPlan,
    private val pull: LyricsPull,
    private val progress: LineProgress,
    private val slide: Animatable<Float, AnimationVector1D>,
    private val finger: State<Float>,
) {
    val curve: FlowCurve get() = plan.curve(plan.lead(pull.value))
    val at: Float get() = (progress.fraction() + slide.value).coerceIn(0f, 1f)

    /** 0 without a finger on the line, 1 with one. */
    val held: Float get() = finger.value.coerceAtLeast(0f)

    /** The middle of the drop with the time: beside the finger, over on the cover. */
    fun drop(): Offset {
        val c = curve
        val at = at
        val k = c.pointAt(at)
        val out = c.coverAt(at)
        // Where the cover is too narrow for it, it goes further up instead: there the finger doesn't hide it either.
        var dx = out.x
        var dy = lerp(out.y, min(out.y, 0f), pull.value.coerceIn(0f, 1f))
        val length = hypot(dx, dy).coerceAtLeast(1e-3f)
        dx /= length
        dy /= length
        val least = (DROP_LEAST - k.x) / DROP_FAR
        if (dx < least) {
            dx = least.coerceAtMost(1f)
            dy = -sqrt(1f - dx * dx)
        }
        var y = k.y + dy * DROP_FAR
        // At the foot of the line there is only room for the time a little further up.
        val beside = c.x[3] - DROP_LEAST - 30f
        val round = c.line(3)
        if (beside in 0f..round) y = min(y, c.y[3] - sqrt(round * round - beside * beside))
        val s = held
        return Offset(k.x + dx * DROP_FAR * s, k.y + (y - k.y) * s)
    }

    companion object {
        /** From the knob to the middle of the drop, the drop's size, and how round it goes over into the edge. */
        const val DROP_FAR = 58f
        const val DROP = 31f
        const val DROP_ROUND = 20f

        /** The least from the screen's side to its middle, so that the time in it is whole. */
        const val DROP_LEAST = 36f
    }
}

/* The cover. */

/**
 * What the page takes of the cover, in pixels. It is drawn in every frame while the line moves, so it is four pieces that
 * lie a little over each other: each has so few corners that it costs next to nothing.
 */
@Stable
private class FlowCut(private val plan: FlowPlan, private val dp: Float) {
    private val pieces = Array(4) { Path() }
    private var built: FlowCurve? = null
    private val drop = Path()
    private val pour = Matrix()

    /** Takes the page's part out of the cover, or lays the page's colour over it. */
    fun DrawScope.page(c: FlowCurve, ground: Color = Color.Unspecified) {
        if (built !== c) build(c)
        for (p in pieces) away(p, ground)
    }

    private fun build(c: FlowCurve) {
        built = c
        val out = plan.w + OUT
        val low = plan.h + OUT
        // They meet on heights, and each goes on along the edge for a little more than that.
        val second = asin((1f / c.r[1]).coerceAtMost(1f))
        val third = asin((1f / c.r[2]).coerceAtMost(1f))
        val half = sin(c.way[2] / 2f)
        val over = asin((half + 1f / c.r[2]).coerceIn(-1f, 1f))
        val under = asin((half - 1f / c.r[2]).coerceIn(-1f, 1f))
        pieces[0].anew {
            to(out, c.y[1] + 1f, first = true)
            to(out, c.y[0])
            edge(c, 0, 0f, c.way[0])
            edge(c, 1, c.way[0] + HALF, HALF - second)
        }
        pieces[1].anew {
            to(out, c.y[1] - 1f, first = true)
            edge(c, 1, HALF + second, c.way[1])
            edge(c, 2, c.way[1] - HALF, third)
            to(out, c.y[2] + 1f)
        }
        pieces[2].anew {
            to(out, c.y[2] - 1f, first = true)
            edge(c, 2, -third, over)
            to(out, c.y[2] + c.r[2] * sin(over))
        }
        pieces[3].anew {
            to(out, c.y[2] + c.r[2] * sin(under), first = true)
            edge(c, 2, under, c.way[2])
            edge(c, 3, c.way[2] - HALF, foot(c, low))
            to(out, low)
        }
    }

    /** The angle at which the last circle reaches the height [low], on its left. */
    private fun foot(c: FlowCurve, low: Float) = -HALF - asin(((low - c.y[3]) / c.r[3]).coerceIn(-1f, 1f))

    private inline fun Path.anew(draw: Path.() -> Unit) {
        rewind()
        draw()
        close()
    }

    private fun Path.to(x: Float, y: Float, first: Boolean = false) = if (first) moveTo(x * dp, y * dp) else lineTo(x * dp, y * dp)

    private fun Path.edge(c: FlowCurve, i: Int, from: Float, to: Float) = round(c.x[i], c.y[i], c.r[i], from, to - from)

    private fun Path.round(x: Float, y: Float, r: Float, from: Float, sweep: Float) =
        arcTo(Rect((x - r) * dp, (y - r) * dp, (x + r) * dp, (y + r) * dp), degrees(from), degrees(sweep), false)

    /** The cover itself on the shut page. */
    fun cover(): Path = Path().apply {
        val c = plan.curve(0f)
        to(-OUT, -OUT, first = true)
        to(plan.w + OUT, -OUT)
        to(plan.w + OUT, c.y[0])
        edge(c)
        to(-OUT, plan.h + OUT)
        close()
    }

    private fun Path.edge(c: FlowCurve) {
        edge(c, 0, 0f, c.way[0])
        edge(c, 1, c.way[0] + HALF, c.way[1])
        edge(c, 2, c.way[1] - HALF, c.way[2])
        edge(c, 3, c.way[2] - HALF, foot(c, plan.h + OUT))
    }

    /** The light along the edge. Its circles are drawn as such; only on the poster's way here, where they aren't round, it is a path. */
    fun DrawScope.rim(c: FlowCurve) {
        val light = Stroke(2.dp.toPx())
        for (i in 0..3) {
            val from = c.edgeFrom(i)
            val to = if (i < 3) c.edgeTo(i) else foot(c, plan.h + OUT)
            drawArc(Color.White, degrees(from), degrees(to - from), false, corner(c, i), size(c, i), RIM, light, blendMode = BlendMode.SrcAtop)
        }
    }

    private fun corner(c: FlowCurve, i: Int) = Offset((c.x[i] - c.r[i]) * dp, (c.y[i] - c.r[i]) * dp)
    private fun size(c: FlowCurve, i: Int) = Size(2f * c.r[i] * dp, 2f * c.r[i] * dp)

    /** On the poster's way here the page pours into it from its right side, at the top first. */
    fun DrawScope.come(share: Float, c: FlowCurve, glass: Boolean, ground: Color) {
        if (share <= 0f) return
        pour.reset()
        pour.values[Matrix.ScaleX] = share
        pour.values[Matrix.SkewX] = (1f - share) * LEAN * plan.w / plan.h
        pour.values[Matrix.TranslateX] = (1f - share) * plan.w * dp
        withTransform({ transform(pour) }) {
            page(c, ground)
            if (glass) drawPath(Path().apply { edge(c) }, Color.White, RIM, Stroke(2.dp.toPx()), blendMode = BlendMode.SrcAtop)
        }
    }

    /** The drop with the time, hanging on the edge. */
    fun DrawScope.drop(knob: FlowKnob) {
        val s = knob.held
        if (s < 0.02f) return
        val at = knob.drop()
        val radius = FlowKnob.DROP * s
        val round = FlowKnob.DROP_ROUND * s
        drawCircle(Color.Black, radius * dp, at * dp, blendMode = BlendMode.Clear)
        val neck = knob.curve.neck(at, radius, round) ?: return
        drop.anew {
            to(neck.before.edge.x, neck.before.edge.y, first = true)
            turn(neck.before.middle, round, neck.before.edge, neck.before.drop)
            to(neck.after.drop.x, neck.after.drop.y)
            turn(neck.after.middle, round, neck.after.drop, neck.after.edge)
            to(neck.back.x, neck.back.y)
        }
        drawPath(drop, Color.Black, blendMode = BlendMode.Clear)
    }

    /** Round [middle], the short way from one point to the other. */
    private fun Path.turn(middle: Offset, r: Float, from: Offset, to: Offset) {
        val a = atan2(from.y - middle.y, from.x - middle.x)
        var sweep = atan2(to.y - middle.y, to.x - middle.x) - a
        if (sweep > HALF) sweep -= 2f * HALF
        if (sweep < -HALF) sweep += 2f * HALF
        round(middle.x, middle.y, r, a, sweep)
    }

    private companion object {
        /** How much later the foot is cut than the top. */
        const val LEAN = 0.55f
    }
}

/** What a finger can touch of the cover. */
private class FlowShape(private val outline: Outline) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = outline
}

/** The cover fills the screen, and the page takes its part of it away. It is one picture, made anew only when something in it moves. */
@Composable
private fun FlowCover(ui: PlayerUi, actions: PlayerActions, deck: SongDeck, plan: FlowPlan, pull: LyricsPull, knob: FlowKnob) {
    val glass = LocalPlayerLook.current.glass
    val dp = LocalDensity.current.density
    val cut = remember(plan, dp) { FlowCut(plan, dp) }
    LandsPoster {
        remember(cut, glass, pull) {
            PosterCut(fromTop = true, aside = plan.aside * dp) { share, ground -> with(cut) { come(share, plan.curve(plan.lead(pull.value)), glass, ground) } }
        }
    }
    var pressed by remember { mutableStateOf(false) }
    val press = animateFloatAsState(if (pressed) 1.025f else 1f, spring(dampingRatio = 0.65f, stiffness = 800f), label = "coverPress")
    val page = Modifier.size(plan.w.dp, plan.h.dp)
    Box(page.posterPlace())
    Box(
        page
            .ownCover()
            .drawWithContent {
                drawContent()
                with(cut) {
                    page(knob.curve)
                    drop(knob)
                    if (glass) rim(knob.curve)
                }
            },
    ) { FlowCovers(deck, plan, pull) { press.value } }
    CoverTouch(actions, deck, plan.w, plan.h, pull, remember(cut) { FlowShape(Outline.Generic(cut.cover())) }) { pressed = it }
}

/**
 * The covers lie on each other. The next one pours over the one that plays, out of the button for it; a finger that
 * swipes brings it as far as it goes. Back, it runs into that button again.
 */
@Composable
private fun FlowCovers(deck: SongDeck, plan: FlowPlan, pull: LyricsPull, press: () -> Float) {
    val rested = rememberRested()
    val pool = remember { Path() }
    deck.cards.forEachIndexed { i, card ->
        if (i <= deck.front + 1) key(card) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { }
                    .drawWithContent {
                        val place = deck.placeOf(card)
                        when {
                            place >= 1f || place <= -1f -> Unit
                            // There has to be another one under it that can be seen.
                            place <= 0f || deck.cards.firstOrNull() === card -> drawContent()
                            else -> pours(1f - place, plan, pull.value, pool)
                        }
                    }
                    .background(Dot.Elevated),
            ) {
                val picture = Modifier.requiredSize(max(plan.h, plan.w).dp).graphicsLayer {
                    translationX = plan.aside.dp.toPx()
                    val s = press()
                    scaleX = s
                    scaleY = s
                    transformOrigin = TransformOrigin(0.5f, 0.3f)
                }
                DeckCover(card.song, 800, picture)
                val art = card.song.thumbnail
                if (rested && i == deck.front && thumb(art, FINEST) != thumb(art, 800)) DeckCover(card.song, FINEST, picture)
            }
        }
    }
}

/** This cover as far as it has poured out of the next button, [share] of the way, with a rim of the page round it. */
private fun ContentDrawScope.pours(share: Float, plan: FlowPlan, v: Float, pool: Path) {
    val x = plan.nextX.at(v)
    val y = plan.nextY.at(v)
    val far = hypot(max(x, plan.w - x), max(y, plan.h - y))
    val come = lerp(share, smooth(share), 0.35f)
    val r = far * 1.12f * come
    // Not quite round until it is large: it is something that runs.
    val sway = 0.05f * (1f - come)
    val rx = r * (1f + sway * sin(7f * share))
    val ry = r * (1f - sway * sin(7f * share + 1f))
    val rim = 11f * min(1f, r / 60f)
    fun oval(more: Float) = Rect((x - rx - more).dp.toPx(), (y - ry - more).dp.toPx(), (x + rx + more).dp.toPx(), (y + ry + more).dp.toPx())
    oval(rim).let { drawOval(Color.Black, it.topLeft, it.size, blendMode = BlendMode.Clear) }
    pool.rewind()
    pool.addOval(oval(0f))
    clipPath(pool) { this@pours.drawContent() }
}

/* The page. */

/** The song along the whole edge: played up to the knob in the accent, and the rest of it after a gap. */
@Composable
private fun FlowLine(plan: FlowPlan, knob: FlowKnob, progress: LineProgress) {
    val look = LocalPlayerLook.current
    val density = LocalDensity.current
    val bounds = remember(plan, density) {
        val c = plan.curve(0f)
        val dp = density.density
        IntRect((c.xAt(c.y[1]) * dp - 20 * dp).toInt(), (c.pointAt(0f).y * dp).toInt(), ((plan.w - PageRoom.SIDE) * dp).toInt(), ((c.y[2] + c.r[2]) * dp).toInt())
    }
    // For a screen reader it is a slider.
    Spacer(Modifier.box(bounds).then(if (progress.known) Modifier.seekSemantics(progress.seek) else Modifier.clearAndSetSemantics { }))
    Spacer(
        Modifier
            .fillMaxSize()
            .graphicsLayer { }
            .drawBehind {
                val c = knob.curve
                val s = knob.held
                val at = knob.at
                val here = c.length * at
                val gap = 14.5f + 4f * s
                rest(c, here + gap, look.track)
                played(c, here - gap, look.accent)
                drawCircle(look.accent, (8f + 4f * s).dp.toPx(), c.pointAt(at) * this.density)
            },
    )
}

private fun DrawScope.piece(c: FlowCurve, i: Int, angle: Float, sweep: Float, color: Color, cap: StrokeCap) {
    val r = c.line(i)
    drawArc(
        color = color,
        startAngle = degrees(angle),
        sweepAngle = degrees(sweep),
        useCenter = false,
        topLeft = Offset((c.x[i] - r).dp.toPx(), (c.y[i] - r).dp.toPx()),
        size = Size(2f * r.dp.toPx(), 2f * r.dp.toPx()),
        style = Stroke(CurveRoom.LINE.dp.toPx(), cap = cap),
    )
}

/** In a full colour the round ends of the pieces lie on each other without being seen. */
private fun DrawScope.played(c: FlowCurve, to: Float, color: Color) =
    c.pieces(0f, to) { i, angle, sweep -> piece(c, i, angle, sweep, color, StrokeCap.Round) }

/** This colour lets the page through, so its pieces only meet, and its two ends get their halves of a dot on their own. */
private fun DrawScope.rest(c: FlowCurve, from: Float, color: Color) {
    val cap = CurveRoom.LINE / 2f
    var first = true
    var x = 0f
    var y = 0f
    var way = 0f
    fun end(turn: Float) = drawArc(
        color, degrees(way + turn) - 90f, 180f, false,
        Offset((x - cap).dp.toPx(), (y - cap).dp.toPx()), Size(CurveRoom.LINE.dp.toPx(), CurveRoom.LINE.dp.toPx()),
    )
    fun stand(i: Int, angle: Float, sweep: Float) {
        x = c.x[i] + c.line(i) * cos(angle)
        y = c.y[i] + c.line(i) * sin(angle)
        way = angle + if (sweep > 0f) HALF / 2f else -HALF / 2f
    }
    c.pieces(from, c.length) { i, angle, sweep ->
        if (first) {
            stand(i, angle, sweep)
            end(HALF)
            first = false
        }
        piece(c, i, angle, sweep, color, StrokeCap.Butt)
        stand(i, angle + sweep, sweep)
    }
    if (!first) end(0f)
}

/** The time where a finger has moved the song to, in the drop beside it. */
@Composable
private fun FlowTime(knob: FlowKnob, progress: LineProgress) {
    DotTime(
        progress.elapsed,
        color = LocalPlayerLook.current.ink,
        size = 19.sp,
        modifier = Modifier.middleAt(0f, 0f).graphicsLayer {
            val s = knob.held
            fade(part(s, 0.5f, 1f))
            if (alpha > 0f) {
                val at = knob.drop()
                translationX = at.x.dp.toPx()
                translationY = at.y.dp.toPx()
            }
        },
    )
}

/** Which of the three buttons is under a finger, and how much, 0 to 1. */
@Stable
private class FlowPress(
    val previous: MutableInteractionSource,
    val play: MutableInteractionSource,
    val next: MutableInteractionSource,
    private val how: List<State<Float>>,
) {
    /** The one under the finger swells, the others give. */
    fun swell(i: Int): Float {
        var others = 0f
        for (k in how.indices) if (k != i) others += how[k].value
        return 8f * how[i].value - 2.5f * others
    }
}

@Composable
private fun rememberFlowPress(): FlowPress {
    val previous = remember { MutableInteractionSource() }
    val play = remember { MutableInteractionSource() }
    val next = remember { MutableInteractionSource() }
    val how = listOf(pressOf(previous), pressOf(play), pressOf(next))
    return remember { FlowPress(previous, play, next, how) }
}

@Composable
private fun pressOf(source: MutableInteractionSource): State<Float> {
    val pressed by source.collectIsPressedAsState()
    return animateFloatAsState(if (pressed) 1f else 0f, spring(dampingRatio = 0.5f, stiffness = 520f), label = "flowPress")
}

/** The one drop that holds the three buttons. It goes with them, and its shape with where they are. */
@Composable
private fun FlowPond(plan: FlowPlan, pull: LyricsPull, press: FlowPress) {
    val look = LocalPlayerLook.current
    val neck = remember { Path() }
    val half = plan.pondReach + 12f
    Spacer(
        Modifier
            .size((2f * half).dp)
            .graphicsLayer {
                val v = pull.value
                translationX = (plan.playX.at(v) - half).dp.toPx()
                translationY = (plan.playY.at(v) - half).dp.toPx()
                // Its parts lie on each other, so they are put together in full colour first.
                compositingStrategy = CompositingStrategy.Offscreen
                alpha = look.soft.alpha
            }
            .drawBehind {
                val v = pull.value
                val color = look.soft.copy(alpha = 1f)
                val middle = Offset(half, half)
                val big = plan.pool + press.swell(1)
                drawCircle(color, big.dp.toPx(), middle * density)
                for (i in listOf(0, 2)) {
                    val x = if (i == 0) plan.previousX else plan.nextX
                    val y = if (i == 0) plan.previousY else plan.nextY
                    val at = Offset(half + x.at(v) - plan.playX.at(v), half + y.at(v) - plan.playY.at(v))
                    val small = plan.pond + press.swell(i)
                    drawCircle(color, small.dp.toPx(), at * density)
                    if (neck.between(middle, big, at, small, plan.melt, density)) drawPath(neck, color)
                }
            },
    )
}

/** What joins two drops: on both sides a rounding that touches each of them. False where they are too far apart to run together. */
private fun Path.between(a: Offset, ra: Float, b: Offset, rb: Float, round: Float, dp: Float): Boolean {
    val d = (b - a).getDistance()
    val fromA = ra + round
    val fromB = rb + round
    if (d <= 1f || d >= fromA + fromB) return false
    val along = (d * d + fromA * fromA - fromB * fromB) / (2f * d)
    val aside = sqrt(max(0f, fromA * fromA - along * along))
    if (aside <= round) return false
    val way = atan2(b.y - a.y, b.x - a.x)
    rewind()
    val at = acos((along / fromA).coerceIn(-1f, 1f))
    val back = acos(((d - along) / fromB).coerceIn(-1f, 1f))
    fun side(sign: Float, forth: Boolean) {
        val m = Offset(a.x + fromA * cos(way + sign * at), a.y + fromA * sin(way + sign * at))
        // From the middle of the rounding back to the first drop, and on to the second.
        val first = way + sign * at + HALF
        val second = way + HALF - sign * back + HALF
        var sweep = second - first
        while (sweep > HALF) sweep -= 2f * HALF
        while (sweep < -HALF) sweep += 2f * HALF
        val box = Rect((m.x - round) * dp, (m.y - round) * dp, (m.x + round) * dp, (m.y + round) * dp)
        if (forth) arcTo(box, degrees(first), degrees(sweep), true) else arcTo(box, degrees(second), degrees(-sweep), false)
    }
    side(-1f, forth = true)
    side(1f, forth = false)
    close()
    return true
}
