package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.asin

/*
 * Horizon: the cover is the sky, and the page rises into it as a planet. The song runs along the
 * planet's edge, the buttons stand on it. For the lyrics the planet sinks and the sky gets dark.
 */

@Composable
fun HorizonPlayer(ui: PlayerUi, actions: PlayerActions, landscape: Boolean, modifier: Modifier = Modifier) {
    if (noRoomForCurve(landscape)) {
        CardsPlayer(ui, actions, landscape, modifier)
        return
    }
    if (landscape) {
        val seek = rememberSeek(ui, actions)
        ShapeCard(ui, actions, seek, modifier) { w, h -> SideHorizon(ui, actions, seek, w, h) }
    } else {
        ShapePage(ui, actions, plan = ::HorizonPlan, modifier = modifier) { plan, pull -> HorizonPage(ui, actions, plan, pull) }
    }
}

@Composable
private fun BoxScope.HorizonPage(ui: PlayerUi, actions: PlayerActions, plan: HorizonPlan, pull: LyricsPull) {
    val density = LocalDensity.current.density
    val seek = rememberSeek(ui, actions)
    val progress = rememberLineProgress(ui, seek)
    val deck = rememberSongDeck(ui, actions)
    val planet = plan.planet
    val top = plan.top.shut
    val sink = plan.top.by
    val shape = remember(plan, density) { HorizonShape(planet, top, density) }
    ClockOnCover(ui.song.thumbnail, opened = ClockGround.DARK)
    Box(Modifier.fillMaxSize().seekOn(shape.line, seek, shape.buttons, lower = { sink * density * pull.value })) {
        ShapeCover(
            ui = ui,
            actions = actions,
            deck = deck,
            w = plan.w,
            height = Glide(top + planet.sides, plan.top.open + planet.sides),
            below = remember(shape) { shape.below(plan.top.open + planet.sides) },
            rim = shape.rim,
            sink = sink,
            pull = pull,
            come = shape::come,
        ) { PulledLyrics(ui, actions, plan, pull, ink = Color.White, centered = true) }
        Box(Modifier.fillMaxSize().sinks(sink, pull)) {
            OnThePlanet(ui, actions, shape, progress)
            // Between the times are the buttons, so it has a row of its own under them.
            OpenedTitle(ui, plan.words.small, plan.w, pull, beside = 0f)
            SeekBubble(shape.line, down = false, width = plan.w * density, progress = progress)
        }
        Box(Modifier.fillMaxSize()) {
            WordsOnPage(ui, deck, plan, pull, centered = true)
            Box(Modifier.fillMaxSize().sinks(plan.row.by, pull)) {
                PageRow(ui, actions, pull, plan.w, plan.row.shut)
            }
        }
        PageTopButtons(ui, actions)
        LyricsTiming(ui, actions, plan.w, pull)
    }
}

/** Like, shuffle, the arrow for the lyrics, repeat and the queue, from edge to edge. */
@Composable
internal fun PageRow(ui: PlayerUi, actions: PlayerActions, pull: LyricsPull, w: Float, y: Float) {
    fun at(i: Int) = LoopPlan.FIRST_ICON + (w - 2f * LoopPlan.FIRST_ICON) * i / 4f
    LikeButton(ui, actions, Modifier.middleAt(at(0), y))
    ShuffleButton(ui, actions, Modifier.middleAt(at(1), y))
    LyricsArrow(pull, Modifier.middleAt(at(2), y))
    RepeatButton(ui, actions, Modifier.middleAt(at(3), y))
    QueueButton(actions, Modifier.middleAt(at(4), y))
}

/** Sideways the planet rises in the card beside the lyrics. */
@Composable
private fun BoxScope.SideHorizon(ui: PlayerUi, actions: PlayerActions, seek: SeekState, w: Float, h: Float) {
    val density = LocalDensity.current.density
    val progress = rememberLineProgress(ui, seek)
    val deck = rememberSongDeck(ui, actions)
    val planet = remember(w) { Planet(w, play = 33f, step = 48f, sky = 16f, most = 62f) }
    val top = h - planet.ends - UNDER_LINE - 16f
    val shape = remember(planet, top, density) { HorizonShape(planet, top, density) }
    val edge = top + planet.sides
    Box(Modifier.fillMaxSize().seekOn(shape.line, seek, shape.buttons)) {
        ShapeCover(ui, actions, deck, w, Glide(edge, edge), remember(shape) { shape.below(edge) }, shape.rim, sink = 0f, pull = null, come = shape::come)
        OnThePlanet(ui, actions, shape, progress)
        SeekBubble(shape.line, down = false, width = w * density, progress = progress)
        PlayerTopButtons(ui, actions, Modifier.padding(14.dp))
    }
}

/** The song along the planet's edge, the times where it sets, and the three buttons on it. */
@Composable
private fun OnThePlanet(ui: PlayerUi, actions: PlayerActions, shape: HorizonShape, progress: LineProgress) {
    val planet = shape.planet
    val top = shape.top
    val middle = planet.w / 2f
    CurveLine(shape.line, progress)
    DotTimeRow(progress, Modifier.standOn(top + planet.ends + UNDER_LINE, PageRoom.SIDE, planet.w - 2f * PageRoom.SIDE))
    PreviousButton(actions, Modifier.middleAt(middle - planet.stepX, top + planet.stepY), size = planet.step.dp)
    PlayButton(ui, actions, Modifier.middleAt(middle, top + planet.playY), height = (planet.play * 2f).dp)
    NextButton(ui, actions, Modifier.middleAt(middle + planet.stepX, top + planet.stepY), size = planet.step.dp)
}

/** The planet's edge and its line in pixels, with its highest point at [top] dp. */
internal class HorizonShape(val planet: Planet, val top: Float, private val dp: Float) {
    val line: Curve = planet.line(top, dp)
    val buttons: List<Disc> = listOf(
        Disc(planet.w / 2f * dp, (top + planet.playY) * dp, (planet.play + 2f) * dp),
        Disc((planet.w / 2f - planet.stepX) * dp, (top + planet.stepY) * dp, planet.step / 2f * dp),
        Disc((planet.w / 2f + planet.stepX) * dp, (top + planet.stepY) * dp, planet.step / 2f * dp),
    )

    /** The planet's edge, from beyond one side of the screen to beyond the other. */
    val rim: Path = Path().apply { edge() }

    /** On the poster's way here the planet rises over its lower edge. */
    fun come(into: DrawTransform, share: Float) = into.translate(0f, (1f - share) * planet.sides * dp)

    /** The planet and everything under it, down to [bottom]. */
    fun below(bottom: Float): Path = Path().apply {
        edge()
        lineTo((planet.w + OUT) * dp, (bottom + OUT) * dp)
        lineTo(-OUT * dp, (bottom + OUT) * dp)
        close()
    }

    private fun Path.edge() {
        val r = planet.radius
        val x = planet.w / 2f
        val reach = asin((x + OUT) / r) * 180f / PI.toFloat()
        arcTo(Rect((x - r) * dp, top * dp, (x + r) * dp, (top + 2f * r) * dp), 270f - reach, 2f * reach, forceMoveTo = true)
    }

    private companion object {
        const val OUT = 3f
    }
}
