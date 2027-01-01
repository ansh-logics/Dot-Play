package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.anshbhatt.dotmusic.android.data.CoverPaletteMath
import com.anshbhatt.dotmusic.android.data.Hsl
import com.anshbhatt.dotmusic.android.ui.FINEST_COVER
import com.anshbhatt.dotmusic.android.ui.LandsPoster
import com.anshbhatt.dotmusic.android.ui.LocalReduceEffects
import com.anshbhatt.dotmusic.android.ui.PosterCut
import com.anshbhatt.dotmusic.android.ui.ownCover
import com.anshbhatt.dotmusic.android.ui.posterPlace
import com.anshbhatt.dotmusic.android.ui.rememberLyricClock
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/*
 * Drift: the cover is as high as the screen, so more than half of it lies beside it. It glides past while the song
 * plays: its left side at the start, its right side at the end. The buttons and the words stand on its lower part,
 * which sinks into the cover's own dark; the lyrics come up into the picture.
 */

@Composable
fun DriftPlayer(ui: PlayerUi, actions: PlayerActions, landscape: Boolean, modifier: Modifier = Modifier) {
    // Sideways the screen is wider than the cover would be high, so there is nothing to glide past.
    if (landscape) {
        CardsPlayer(ui, actions, landscape, modifier)
        return
    }
    ShapePage(ui, actions, plan = ::DriftPlan, modifier = modifier, look = { pictureLook() }) { plan, pull -> DriftPage(ui, actions, plan, pull) }
}

/** Where everything goes, in dp. The cover is all of the page; the rest stands on the bottom of the screen. */
class DriftPlan(room: PageRoom) : ShapePlan {
    private val k = room.ease
    private val t = room.text
    override val w: Float = room.w
    val h: Float = room.h

    /** The cover is a square, and this is how much of it is beside the screen. */
    val side: Float = max(w, h)
    val travel: Float = side - w

    /** The quiet row, and the three buttons over it. */
    val row: Float = room.bottom - 40f * k
    val play: Float = (36f * k).coerceAtLeast(30f)
    val step: Float = (56f * k).coerceAtLeast(48f)
    val buttons: Float = row - 22f - 10f * k - play

    /** From play to the button on each side of it. */
    val apart: Float = play + step / 2f + 24f

    /** What the two times stand on, and the middle of the line over them. */
    val times: Float = buttons - play - 14f * k
    val line: Float = times - 19f - 12f * t
    override val words = WordsPlace(first = line - WAVE - 15f - (7f + WordsPlace.LINE_STEP) * t, text = t)

    /** Down to here the cover is as it is; from here on it gets dark. */
    val shade: Float = words.first - 40f - 165f * k

    /** Down to here a finger has hold of the cover. */
    val clear: Float = words.small - 24f * t
    override val list = ListPlace(top = room.underButtons + 20f, bottom = line - WAVE - 18f)
    override val tooLow: Boolean = words.small < room.underButtons + 90f || list.height < 150f

    /** How far the middle of the cover is from the middle of the screen when [song] of the song has played, 0 to 1. */
    fun aside(song: Float): Float = travel * (0.5f - song)

    /** The song's way across the page, in pixels: nearly straight, like water. */
    fun way(dp: Float, points: Int = 120): Curve {
        val from = PageRoom.SIDE + PageRoom.CAP
        val xs = FloatArray(points + 1) { from + (w - 2f * from) * it / points }
        return Curve(FloatArray(xs.size) { xs[it] * dp }, FloatArray(xs.size) { (line + WAVE * sin(xs[it] / 50f + 0.6f)) * dp })
    }

    /** The three buttons, in pixels: a finger on one of them doesn't mean the line. */
    fun discs(dp: Float): List<Disc> = listOf(
        Disc(w / 2f * dp, buttons * dp, (play + 2f) * dp),
        Disc((w / 2f - apart) * dp, buttons * dp, step / 2f * dp),
        Disc((w / 2f + apart) * dp, buttons * dp, step / 2f * dp),
    )

    companion object {
        /** How far the line goes up and down. */
        const val WAVE = 5f
    }
}

@Composable
private fun BoxScope.DriftPage(ui: PlayerUi, actions: PlayerActions, plan: DriftPlan, pull: LyricsPull) {
    val density = LocalDensity.current.density
    val seek = rememberSeek(ui, actions)
    val progress = rememberLineProgress(ui, seek)
    val deck = rememberSongDeck(ui, actions)
    val way = remember(plan, density) { plan.way(density) }
    val discs = remember(plan, density) { plan.discs(density) }
    ClockOnCover(ui.song.thumbnail, opened = ClockGround.DARK)
    Box(Modifier.fillMaxSize().seekOn(way, seek, discs)) {
        DriftCover(ui, actions, deck, plan, pull, seek)
        PulledLyrics(ui, actions, plan, pull, ink = Color.White)
        WordsOnPage(ui, deck, plan, pull)
        CurveLine(way, progress)
        DotTimeRow(progress, Modifier.standOn(plan.times, PageRoom.SIDE, plan.w - 2f * PageRoom.SIDE))
        // Between the two times there is room for it.
        OpenedTitle(ui, plan.times, plan.w, pull)
        PreviousButton(actions, Modifier.middleAt(plan.w / 2f - plan.apart, plan.buttons), size = plan.step.dp, fill = Color.Transparent)
        PlayButton(ui, actions, Modifier.middleAt(plan.w / 2f, plan.buttons), height = (plan.play * 2f).dp)
        NextButton(ui, actions, Modifier.middleAt(plan.w / 2f + plan.apart, plan.buttons), size = plan.step.dp, fill = Color.Transparent)
        PageRow(ui, actions, pull, plan.w, plan.row)
        SeekBubble(way, down = false, width = plan.w * density, progress = progress)
        PageTopButtons(ui, actions)
        LyricsTiming(ui, actions, plan.w, pull)
    }
}

/** The cover, as high as the screen, and the dark its lower part sinks into. */
@Composable
private fun DriftCover(ui: PlayerUi, actions: PlayerActions, deck: SongDeck, plan: DriftPlan, pull: LyricsPull, seek: SeekState) {
    val look = LocalPlayerLook.current
    val dp = LocalDensity.current.density
    val now = rememberDrift(ui, seek, plan, pull)
    // It glides from song to song with the accent.
    val deep = remember(look) { derivedStateOf { deepOf(look.accent) } }
    LandsPoster {
        remember(plan, dp, now, deep) {
            PosterCut(fromTop = true, aside = { plan.aside(now()) * dp }) { share, _ -> shade(plan, deep.value, share) }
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
                shade(plan, deep.value, 1f)
            },
    ) {
        Covers(deck, plan.w, FINEST_COVER) { card ->
            val front = deck.cards.getOrNull(deck.front) === card && card.song.videoId == ui.song.videoId
            val place = rememberPlace(deck, card, front, now)
            Modifier.requiredSize(plan.side.dp).graphicsLayer {
                val aside = plan.aside(place.floatValue)
                translationX = aside.dp.toPx()
                scaleX = press.value
                scaleY = press.value
                // Pressed, it gives way in the middle of what is seen of it.
                transformOrigin = TransformOrigin(0.5f - aside / plan.side, 0.3f)
            }
        }
        if (!LocalPlayerPreview.current) Dusk(ui.song.thumbnail, pull)
    }
    CoverTouch(actions, deck, plan.w, plan.clear, pull) { pressed = it }
}

/** [share] of the dark over the lower part; less than all of it only while the poster is still on its way here. */
private fun DrawScope.shade(plan: DriftPlan, deep: Color, share: Float) {
    if (share <= 0f) return
    val top = plan.shade.dp.toPx()
    drawRect(
        brush = Brush.verticalGradient(
            0f to deep.copy(alpha = 0f),
            0.20f to deep.copy(alpha = 0.42f),
            0.42f to deep.copy(alpha = 0.78f),
            0.70f to deep.copy(alpha = 0.92f),
            1f to deep.copy(alpha = 0.97f),
            startY = top,
            endY = size.height,
        ),
        topLeft = Offset(0f, top),
        size = Size(size.width, size.height - top),
        alpha = share.coerceAtMost(1f),
    )
}

/** Nearly black, with a little of the cover's own colour. */
private fun deepOf(accent: Color): Color {
    val hsl = CoverPaletteMath.rgbToHsl((accent.red * 255f).roundToInt(), (accent.green * 255f).roundToInt(), (accent.blue * 255f).roundToInt())
    return Color(Hsl(hsl.h, (hsl.s * 0.8f).coerceAtMost(0.6f), 0.06f).toArgb())
}

/**
 * How much of the song has played, 0 to 1, for the cover. The song's own position comes a few times a second, which would
 * be seen as small steps. This goes on in between, about a third of a pixel at a time, and rests while the lyrics cover it.
 */
@Composable
private fun rememberDrift(ui: PlayerUi, seek: SeekState, plan: DriftPlan, pull: LyricsPull): () -> Float {
    val still = LocalReduceEffects.current || LocalPlayerPreview.current
    val covered by remember(pull) { derivedStateOf { pull.value > 0.99f } }
    val position = remember(ui.position) { { ui.position.value } }
    val pixels = (plan.travel * LocalDensity.current.density).coerceAtLeast(1f)
    val clock = rememberLyricClock(position, ui.isPlaying && !covered && !still, restMs = (ui.durationMs / (pixels * 3f)).toLong().coerceIn(16L, 250L))
    return remember(seek, clock) {
        {
            val own = seek.fraction
            val between = clock.longValue.toFloat() / seek.durationMs
            // Under a finger, and right after it, the song's own place is another one.
            if (!seek.known || seek.dragging || abs(between - own) * seek.durationMs > 700f) own else between.coerceIn(0f, 1f)
        }
    }
}

/**
 * Where the cover of [card] is in its song. The one in [front] goes on with it, and glides over when the song jumps.
 * One that has been played stays as it is while it leaves, and is back at its start once nobody sees it.
 */
@Composable
private fun rememberPlace(deck: SongDeck, card: DeckCard, front: Boolean, now: () -> Float): FloatState {
    val still = LocalReduceEffects.current
    val place = remember { mutableFloatStateOf(if (front) now() else 0f) }
    LaunchedEffect(deck, card, front, now, still) {
        if (!front) {
            snapshotFlow { abs(deck.placeOf(card)) >= 1f }.first { it }
            place.floatValue = 0f
            return@LaunchedEffect
        }
        // The song before may still have told the time a moment ago.
        if (place.floatValue == 0f) withTimeoutOrNull(600) { snapshotFlow { now() }.first { it < JUMP } }
        snapshotFlow { now() }.collect {
            if (!still && abs(now() - place.floatValue) > JUMP) {
                var last = withFrameNanos { it }
                while (abs(now() - place.floatValue) > ARRIVED) {
                    withFrameNanos { frame ->
                        place.floatValue += (now() - place.floatValue) * (1f - exp((last - frame) / GLIDE_NS))
                        last = frame
                    }
                }
            }
            place.floatValue = now()
        }
    }
    return place
}

/** More of the song than this at once is a jump. */
private const val JUMP = 0.02f

/** Less than a pixel of the cover. */
private const val ARRIVED = 0.0004f

/** After a jump the cover has come two thirds of the way in this time. */
private const val GLIDE_NS = 150_000_000f
