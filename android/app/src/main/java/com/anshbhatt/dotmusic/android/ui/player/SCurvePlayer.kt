package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.anshbhatt.dotmusic.android.ui.SquircleShape
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * S-Curve: one long line runs down the screen between the cover and the page, and the song along it. Upright it is
 * the whole screen ([FlowPage]); sideways the cover is a card beside the lyrics, with the same bend round its buttons.
 */
@Composable
fun SCurvePlayer(ui: PlayerUi, actions: PlayerActions, landscape: Boolean, modifier: Modifier = Modifier) {
    if (!landscape) {
        ShapePage(ui, actions, plan = ::FlowPlan, modifier = modifier) { plan, pull -> FlowPage(ui, actions, plan, pull) }
        return
    }
    if (noRoomForCurve(landscape = true)) {
        CardsPlayer(ui, actions, landscape = true, modifier)
        return
    }
    val seek = rememberSeek(ui, actions)
    val progress = rememberLineProgress(ui, seek)
    PlayerFrame(
        ui = ui,
        actions = actions,
        seek = seek,
        landscape = true,
        hero = { m -> Box(m.fillMaxSize().playerCard(SquircleShape(CoverCorner))) { SideCurve(ui, actions, progress) } },
        side = { m -> SideControls(ui, actions, seek = null, modifier = m) },
        modifier = modifier,
        bleed = true,
    )
}

/** Sideways: the cover fills the card, all three buttons sit in the bend, the times at the ends of the line. */
@Composable
private fun SideCurve(ui: PlayerUi, actions: PlayerActions, progress: LineProgress) {
    CurvedCoverArea(ui, actions, progress, plan = ::sideCurveCover, onCard = true) { cover ->
        CoverTop(ui, actions, cover)
        DotTime(progress.elapsed, Modifier.align(Alignment.TopEnd).padding(top = 18.dp, end = 20.dp))
        DotTime(progress.total, Modifier.align(Alignment.BottomEnd).padding(bottom = 18.dp, end = 20.dp))
    }
}

/** The three round buttons on top of the cover in its card. */
@Composable
private fun CoverTop(ui: PlayerUi, actions: PlayerActions, cover: CurvedCover) {
    val density = LocalDensity.current
    val (width, inset) = remember(cover, density) { cover.topRow(density.density) }
    with(density) { PlayerTopButtons(ui, actions, Modifier.width(width.toDp()).padding(inset.toDp())) }
}

/** Half a round button on top of the cover, and the least distance from the last one to the cut, in dp. */
private const val TOP_BUTTON = 22f
private const val TOP_FROM_CUT = 14f

/** How far right the middle of a circle [y] down may be that keeps [reach] pixels clear of the cut. */
private fun CurvedCover.clearOfCut(y: Float, reach: Float): Float {
    var middle = Float.MAX_VALUE
    for (i in cut.xs.indices) {
        val off = abs(cut.ys[i] - y)
        if (off < reach) middle = min(middle, cut.xs[i] - sqrt(reach * reach - off * off))
    }
    return middle
}

/**
 * The width of the row of three round buttons on top of a cover in its card, and how far they stay
 * from its edges. The last one keeps that distance to the cut as well, measured all round it.
 */
fun CurvedCover.topRow(dp: Float): Pair<Float, Float> {
    fun width(inset: Float): Float {
        val reach = inset + TOP_BUTTON * dp
        return clearOfCut(reach, reach) + reach
    }
    val usual = width(TOP_FROM_CUT * dp)
    // Short of room, they move closer to the card's corner.
    return if (usual >= 176f * dp) usual to TOP_FROM_CUT * dp else width(10f * dp) to 10f * dp
}

/** How far the cover keeps from a button, in dp: room for the line between them. */
private const val COVER_FROM_BUTTON = CurveRoom.BUTTON + CurveRoom.COVER

/** The S-Curve on its side, in a card: a wide bend that is one arc round previous, play and next. */
fun sideCurveCover(w: Float, h: Float, dp: Float): CurvedCover {
    val small = 24f * dp
    val back = 14f * dp
    val play = disc(w - 98f * dp, h / 2f, 68f * dp)
    val spacing = play.radius + small + 10f * dp
    val behind = cradle(play.radius, small, spacing, back)
    val bite = Bite(play.x + behind, play.y, behind + play.radius + COVER_FROM_BUTTON * dp)
    val tall = tallness(h / dp)
    // Out to the swell near the top of the card, then in round the bend.
    val swell = w - 86f * dp
    val top = swell - lerp(14f, 20f, tall) * dp
    val high = h * 0.13f
    val fall = bite.y - high
    val dip = bite.dip(dp)
    val head = listOf(
        Cubic(top, 0f, top + (swell - top) * 0.62f, high * 0.3f, swell, high * 0.55f, swell, high),
        Cubic(swell, high, swell, high + fall * lerp(0.20f, 0.36f, tall), dip, bite.y - fall * lerp(0.62f, 0.44f, tall), dip, bite.y),
    )
    val foot = sFoot(h, dp, tall, bite, lobe = swell - 3f * dp, low = h - min(38f * dp, h * 0.17f))
    val cut = sampleCurve(head + foot, w = 1f, h = 1f).bentAround(listOf(bite), fillet = 30f * dp)
    return CurvedCover(
        picture = Size(cut.xs.max(), h),
        cut = cut,
        far = Offset(0f, h),
        // From near the card's top to near the cover's foot.
        line = cut.parallel(CurveRoom.COVER * dp).only { _, y -> y in (22f * dp)..(h - 14f * dp) },
        down = true,
        play = play,
        previous = disc(play.x + back, play.y - spacing, small * 2f),
        next = disc(play.x + back, play.y + spacing, small * 2f),
    )
}

/**
 * 0 for a short S, 1 for a tall one. A short S comes in sooner and is straighter beside play, so
 * the times still fit there.
 */
private fun tallness(heightDp: Float) = ((heightDp - 380f) / 180f).coerceIn(0f, 1f)

/** How deep the S goes before it is bent round the button. */
private fun Bite.dip(dp: Float) = x - radius + 6f * dp

/** The lower half of the S: out of its bend to the [lobe] at the height [low], then round into the foot. */
private fun sFoot(h: Float, dp: Float, tall: Float, bite: Bite, lobe: Float, low: Float): List<Cubic> {
    val dip = bite.dip(dp)
    val foot = lerp(36f, 42f, tall) * dp
    val rise = low - bite.y
    return listOf(
        Cubic(dip, bite.y, dip, bite.y + rise * lerp(0.66f, 0.56f, tall), lobe, low - rise * lerp(0.22f, 0.36f, tall), lobe, low),
        Cubic(lobe, low, lobe, low + (h - low) * 0.62f, lobe - foot * 0.38f, h, lobe - foot, h),
    )
}
