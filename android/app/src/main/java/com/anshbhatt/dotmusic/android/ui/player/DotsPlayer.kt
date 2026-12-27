package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.anshbhatt.dotmusic.android.ui.CardCorners
import com.anshbhatt.dotmusic.android.ui.LandsPoster
import com.anshbhatt.dotmusic.android.ui.PosterCut
import com.anshbhatt.dotmusic.android.ui.layCard
import com.anshbhatt.dotmusic.android.ui.ownCover
import com.anshbhatt.dotmusic.android.ui.posterPlace
import kotlin.math.abs
import kotlin.math.floor

/*
 * Dots: the cover is printed in dots that come loose at the bottom, and further down where the song
 * has been. The last row of dots is the song itself. For the lyrics the print goes up, the song goes
 * down, and the words are between them.
 */

@Composable
fun DotsPlayer(ui: PlayerUi, actions: PlayerActions, landscape: Boolean, modifier: Modifier = Modifier) {
    if (noRoomForCurve(landscape)) {
        CardsPlayer(ui, actions, landscape, modifier)
        return
    }
    if (landscape) {
        val seek = rememberSeek(ui, actions)
        ShapeCard(ui, actions, seek, modifier) { w, h -> SideDots(ui, actions, seek, w, h) }
    } else {
        ShapePage(ui, actions, plan = ::DotsPlan, modifier = modifier) { plan, pull -> DotsPage(ui, actions, plan, pull) }
    }
}

@Composable
private fun BoxScope.DotsPage(ui: PlayerUi, actions: PlayerActions, plan: DotsPlan, pull: LyricsPull) {
    val density = LocalDensity.current.density
    val look = LocalPlayerLook.current
    val seek = rememberSeek(ui, actions)
    val progress = rememberLineProgress(ui, seek)
    val deck = rememberSongDeck(ui, actions)
    val print = plan.print
    val knob = rememberKnob(print, progress)
    val y = plan.line.shut
    val sink = plan.line.by
    val line = remember(plan, density) { print.line(y, density) }
    ClockOnCover(ui.song.thumbnail, opened = ClockGround.COVER)
    Box(Modifier.fillMaxSize().seekOn(line, seek, emptyList(), lower = { sink * density * pull.value })) {
        PrintedCover(actions, deck, print, height = y, knob, pull)
        PulledLyrics(
            ui = ui,
            actions = actions,
            plan = plan,
            pull = pull,
            ink = look.ink,
            // They come out between the print and the song as those part.
            from = { v -> print.played.at(v) + 10f },
            to = { v -> plan.line.at(v) - 39f + 24f * (1f - v) },
        )
        Box(Modifier.fillMaxSize().sinks(sink, pull)) {
            DotLine(print, y, progress, knob)
            DotTimeRow(progress, Modifier.standOn(y + UNDER_LINE, PageRoom.SIDE, plan.w - 2f * PageRoom.SIDE))
            OpenedTitle(ui, y + UNDER_LINE, plan.w, pull)
            SeekBubble(line, down = false, width = plan.w * density, progress = progress)
        }
        Box(Modifier.fillMaxSize()) {
            WordsOnPage(ui, deck, plan, pull)
            ThreeButtons(ui, actions, plan.w / 2f, plan.buttons, plan.play, plan.step)
            PageRow(ui, actions, pull, plan.w, plan.row)
        }
        PageTopButtons(ui, actions)
        LyricsTiming(ui, actions, plan.w, pull)
    }
}

/** Sideways the print fills the card beside the lyrics, down to the song and its three buttons. */
@Composable
private fun BoxScope.SideDots(ui: PlayerUi, actions: PlayerActions, seek: SeekState, w: Float, h: Float) {
    val density = LocalDensity.current.density
    val progress = rememberLineProgress(ui, seek)
    val deck = rememberSongDeck(ui, actions)
    val play = 30f
    val row = h - 18f - play
    val y = row - play - 28f
    val print = remember(w, y) {
        fun still(at: Float) = Glide(at, at)
        DotPrint(w, solid = still(y * 0.45f), ahead = still(y * 0.76f), played = still(y - 16f))
    }
    val knob = rememberKnob(print, progress)
    val line = remember(print, y, density) { print.line(y, density) }
    Box(Modifier.fillMaxSize().seekOn(line, seek, emptyList())) {
        PrintedCover(actions, deck, print, height = y, knob, pull = null)
        DotLine(print, y, progress, knob)
        DotTimeRow(progress, Modifier.standOn(row + 6f, PageRoom.SIDE, w - 2f * PageRoom.SIDE))
        ThreeButtons(ui, actions, w / 2f, row, play, step = 48f)
        SeekBubble(line, down = false, width = w * density, progress = progress)
        PlayerTopButtons(ui, actions, Modifier.padding(14.dp))
    }
}

@Composable
private fun ThreeButtons(ui: PlayerUi, actions: PlayerActions, x: Float, y: Float, play: Float, step: Float) {
    val aside = play + step / 2f + 24f
    PreviousButton(actions, Modifier.middleAt(x - aside, y), size = step.dp)
    PlayButton(ui, actions, Modifier.middleAt(x, y), height = (play * 2f).dp)
    NextButton(ui, actions, Modifier.middleAt(x + aside, y), size = step.dp)
}

/** Where the song is among the dots, in dp. It slides over when the song jumps. */
@Composable
private fun rememberKnob(print: DotPrint, progress: LineProgress): () -> Float {
    val slide = rememberSlide(progress)
    return remember(print, progress, slide) {
        { print.from + (print.w - 2f * print.from) * (progress.fraction() + slide.value).coerceIn(0f, 1f) }
    }
}

private fun DotPrint.line(y: Float, dp: Float) = Curve(floatArrayOf(from * dp, (w - from) * dp), floatArrayOf(y * dp, y * dp))

/** The cover in dots, over the whole width and [height] dp high. As the lyrics come up it goes up with its dots. */
@Composable
private fun PrintedCover(actions: PlayerActions, deck: SongDeck, print: DotPrint, height: Float, knob: () -> Float, pull: LyricsPull?) {
    val look = LocalPlayerLook.current
    var pressed by remember { mutableStateOf(false) }
    val press by animateFloatAsState(if (pressed) 1.025f else 1f, spring(dampingRatio = 0.65f, stiffness = 800f), label = "coverPress")
    val mask = remember { Paint().apply { blendMode = BlendMode.DstIn } }
    val ink = remember { Paint() }
    val opened: () -> Float = { pull?.value ?: 0f }
    LandsPoster {
        // On its side the design is in a card, and the cover has that card's upper corners.
        remember(print, height, knob, look, pull == null) {
            val corners = if (pull == null) CardCorners(CoverCorner, bottom = false) else null
            // What is between so many dots can only be taken out, not painted over.
            PosterCut(paints = false) { share, _ ->
                if (share > 0f) keepDots(print, knob(), 0f, mask, ink, print.on(share, height))
                if (corners != null) {
                    layCard(look.cardColor)
                    with(corners) { cutCorners(share) }
                }
            }
        }
    }
    Box(Modifier.size(print.w.dp, height.dp).posterPlace())
    Box(
        Modifier
            .size(print.w.dp, height.dp)
            .ownCover()
            .drawWithContent {
                drawContent()
                keepDots(print, knob(), opened(), mask, ink)
            },
    ) {
        Covers(deck, print.w) {
            Modifier.fillMaxSize().graphicsLayer {
                translationY = print.solid.by.dp.toPx() * opened()
                scaleX = press
                scaleY = press
            }
        }
    }
    CoverTouch(actions, deck, print.w, print.ahead.shut, pull) { pressed = it }
}

/**
 * On the poster's way here the dots come loose at its lower edge first, [height] dp down, and that goes up the cover.
 * This is how large they are when it has come so far.
 */
private fun DotPrint.on(share: Float, height: Float): DotPrint {
    fun Glide.on() = (height + (shut - height) * share).let { Glide(it, it) }
    return DotPrint(w, solid.on(), ahead.on(), played.on())
}

/**
 * Takes away what is between the dots, from the first row of them down. The rows are those of [print];
 * [now] says how large the dots in them are.
 */
private fun DrawScope.keepDots(print: DotPrint, knob: Float, v: Float, mask: Paint, ink: Paint, now: DotPrint = print) {
    val top = now.solid.at(v)
    val area = Rect(0f, top.dp.toPx(), size.width, size.height)
    val end = now.played.at(v)
    drawIntoCanvas { canvas ->
        canvas.save()
        // The mask may only touch the dotted part, not the whole cover above it.
        canvas.clipRect(area)
        canvas.saveLayer(area, mask)
        var row = floor((top - print.solid.at(v)) / print.rowStep).toInt()
        var y = print.y(row, v)
        while (y < end) {
            for (i in -2..print.count + 1) {
                val x = print.x(i, row)
                val r = now.radius(x, y, knob, v)
                if (r > 0f) canvas.drawCircle(Offset(x.dp.toPx(), y.dp.toPx()), r.dp.toPx(), ink)
            }
            y = print.y(++row, v)
        }
        canvas.restore()
        canvas.restore()
    }
}

/** The song as a row of dots with the knob among them; the ones it comes close to make room. */
@Composable
private fun DotLine(print: DotPrint, y: Float, progress: LineProgress, knob: () -> Float) {
    val look = LocalPlayerLook.current
    val held by animateFloatAsState(
        targetValue = if (progress.seek.dragging) 13f else 9.5f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 800f),
        label = "dotKnob",
    )
    Spacer(
        Modifier
            .middleAt(print.w / 2f, y)
            .size(print.w.dp, 44.dp)
            .then(if (progress.known) Modifier.seekSemantics(progress.seek) else Modifier.clearAndSetSemantics { })
            .drawBehind {
                val at = knob()
                for (i in 0 until print.count) {
                    val x = print.x(i, 0)
                    val gone = x < at
                    val near = part(abs(x - at), held + 3f, held + 10f)
                    if (near <= 0f) continue
                    // It pales as it shrinks: a tiny dot beside the knob would only look like dirt.
                    val r = (if (gone) 5f else 3.4f) * (0.5f + 0.5f * near)
                    drawCircle(if (gone) look.accent else look.track, r.dp.toPx(), Offset(x.dp.toPx(), center.y), alpha = near)
                }
                drawCircle(look.accent, held.dp.toPx(), Offset(at.dp.toPx(), center.y))
            },
    )
}
