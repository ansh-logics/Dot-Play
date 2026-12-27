package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/*
 * Loop: the song's line comes in from the left, turns once round the play button and goes out on
 * the right. The cover is the whole top of the screen, cut to the same loop.
 */

@Composable
fun LoopPlayer(ui: PlayerUi, actions: PlayerActions, landscape: Boolean, modifier: Modifier = Modifier) {
    if (noRoomForCurve(landscape)) {
        CardsPlayer(ui, actions, landscape, modifier)
        return
    }
    if (landscape) {
        val seek = rememberSeek(ui, actions)
        ShapeCard(ui, actions, seek, modifier) { w, h -> SideLoop(ui, actions, seek, w, h) }
    } else {
        ShapePage(ui, actions, plan = ::LoopPlan, modifier = modifier) { plan, pull -> LoopPage(ui, actions, plan, pull) }
    }
}

@Composable
private fun BoxScope.LoopPage(ui: PlayerUi, actions: PlayerActions, plan: LoopPlan, pull: LyricsPull) {
    val density = LocalDensity.current.density
    val seek = rememberSeek(ui, actions)
    val progress = rememberLineProgress(ui, seek)
    val deck = rememberSongDeck(ui, actions)
    val shape = remember(plan, density) { LoopShape(plan.w, plan.line.shut, plan.loop, plan.hole, plan.bend, plan.play, density) }
    val sink = plan.line.by
    ClockOnCover(ui.song.thumbnail, opened = ClockGround.DARK)
    Box(Modifier.fillMaxSize().seekOn(shape.line, seek, shape.buttons, lower = { sink * density * pull.value })) {
        ShapeCover(
            ui = ui,
            actions = actions,
            deck = deck,
            w = plan.w,
            height = Glide(plan.edge, plan.edge + sink),
            below = remember(shape) { shape.below(plan.edge + sink) },
            rim = shape.rim,
            sink = sink,
            pull = pull,
            come = shape::come,
        ) { PulledLyrics(ui, actions, plan, pull, ink = Color.White) }
        Box(Modifier.fillMaxSize().sinks(sink, pull)) {
            LoopLine(ui, actions, shape, progress, plan.loop, plan.play)
            DotTimeRow(progress, Modifier.standOn(plan.line.shut + UNDER_LINE, PageRoom.SIDE, plan.w - 2f * PageRoom.SIDE))
            OpenedTitle(ui, plan.line.shut + UNDER_LINE, plan.w, pull)
            SeekBubble(shape.line, down = false, width = plan.w * density, progress = progress, stays = LOOP_TOP)
        }
        Box(Modifier.fillMaxSize()) {
            WordsOnPage(ui, deck, plan, pull)
            LikeButton(ui, actions, Modifier.middleAt(plan.quietX(0), plan.row))
            ShuffleButton(ui, actions, Modifier.middleAt(plan.quietX(1), plan.row))
            RepeatButton(ui, actions, Modifier.middleAt(plan.quietX(2), plan.row))
            QueueButton(actions, Modifier.middleAt(plan.quietX(3), plan.row))
            LyricsArrow(pull, Modifier.middleAt(plan.quietX(4), plan.row))
            PreviousButton(actions, Modifier.middleAt(plan.previousX, plan.row), size = plan.step.dp)
            NextButton(ui, actions, Modifier.middleAt(plan.nextX, plan.row), size = plan.step.dp)
        }
        PageTopButtons(ui, actions)
        LyricsTiming(ui, actions, plan.w, pull)
    }
}

/** Sideways the loop is the lower edge of the card beside the lyrics, and the buttons that skip lie on the cover. */
@Composable
private fun BoxScope.SideLoop(ui: PlayerUi, actions: PlayerActions, seek: SeekState, w: Float, h: Float) {
    val density = LocalDensity.current.density
    val progress = rememberLineProgress(ui, seek)
    val deck = rememberSongDeck(ui, actions)
    val loop = 50f
    val play = 36f
    val y = h - 50f
    val shape = remember(w, h, density) { LoopShape(w, y, loop, loop + LoopPlan.GAP, bend = 16f, play, density) }
    val edge = y - LoopPlan.GAP
    val aside = loop + LoopPlan.GAP + 46f
    Box(Modifier.fillMaxSize().seekOn(shape.line, seek, shape.buttons)) {
        ShapeCover(ui, actions, deck, w, Glide(edge, edge), remember(shape) { shape.below(edge) }, shape.rim, sink = 0f, pull = null, come = shape::come)
        LoopLine(ui, actions, shape, progress, loop, play)
        DotTimeRow(progress, Modifier.standOn(y + UNDER_LINE - 1f, PageRoom.SIDE, w - 2f * PageRoom.SIDE))
        OnArtButton(Icons.Rounded.SkipPrevious, "Previous", actions.previous, Modifier.middleAt(w / 2f - aside, edge - 38f))
        OnArtButton(Icons.Rounded.SkipNext, "Next", actions.next, Modifier.middleAt(w / 2f + aside, edge - 38f))
        SeekBubble(shape.line, down = false, width = w * density, progress = progress, stays = LOOP_TOP)
        PlayerTopButtons(ui, actions, Modifier.padding(14.dp))
    }
}

/** The line and the play button it turns round. */
@Composable
private fun LoopLine(ui: PlayerUi, actions: PlayerActions, shape: LoopShape, progress: LineProgress, loop: Float, play: Float) {
    CurveLine(shape.line, progress)
    PlayButton(ui, actions, Modifier.middleAt(shape.w / 2f, shape.y - loop), height = (play * 2f).dp)
}

/** The top of the loop is half-way along the line. The time under the finger stays over it, clear of play. */
private const val LOOP_TOP = 0.5f

/** From the line down to the baseline of the times under its ends. */
internal const val UNDER_LINE = 31f

/** The loop's line and the cover's edge beside it, in pixels; [y] is the height of the line's straight parts, in dp. */
internal class LoopShape(
    val w: Float,
    val y: Float,
    loop: Float,
    private val hole: Float,
    private val bend: Float,
    play: Float,
    private val dp: Float,
    side: Float = PageRoom.SIDE,
) {
    private val middle = w / 2f
    private val centre = y - loop
    private val edge = y - (hole - loop)
    private val turn = LoopHole(loop, hole, bend)

    val line: Curve = loopLine(w, y, loop, side, dp)
    val buttons: List<Disc> = listOf(Disc(middle * dp, centre * dp, (play + 2f) * dp))

    val rim: Path = Path().apply { edge() }

    /** Everything the cover leaves free, down to [bottom]. */
    fun below(bottom: Float): Path = Path().apply {
        edge()
        lineTo((w + OUT) * dp, (bottom + OUT) * dp)
        lineTo(-OUT * dp, (bottom + OUT) * dp)
        close()
    }

    /** On the poster's way here the loop grows out of its lower edge like a bubble. */
    fun come(into: DrawTransform, share: Float) = into.scale(share, share, Offset(middle * dp, edge * dp))

    /** The cover itself, up to beyond the top. */
    fun above(): Path = Path().apply {
        edge()
        lineTo((w + OUT) * dp, -OUT * dp)
        lineTo(-OUT * dp, -OUT * dp)
        close()
    }

    /** The cover's lower edge: straight, up round the loop, and straight again. */
    private fun Path.edge() {
        moveTo(-OUT * dp, edge * dp)
        lineTo((middle - turn.dx) * dp, edge * dp)
        arcTo(circle(middle - turn.dx, edge - bend, bend), 90f, -(90f + turn.meets), false)
        arcTo(circle(middle, centre, hole), 180f - turn.meets, 180f + 2f * turn.meets, false)
        arcTo(circle(middle + turn.dx, edge - bend, bend), 180f + turn.meets, -(90f + turn.meets), false)
        lineTo((w + OUT) * dp, edge * dp)
    }

    private fun circle(x: Float, y: Float, r: Float) = Rect((x - r) * dp, (y - r) * dp, (x + r) * dp, (y + r) * dp)

    private companion object {
        /** So far outside that its ends are never seen. */
        const val OUT = 8f
    }
}
