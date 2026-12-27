package com.anshbhatt.dotmusic.android.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.playback.QueueSession
import com.anshbhatt.dotmusic.android.ui.player.PlayPauseGlyph
import com.anshbhatt.dotmusic.android.ui.player.PlayerStyle
import com.anshbhatt.dotmusic.android.ui.player.rememberPlayerLook
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch

/*
 * The bar at the bottom: the tabs' button, the song that is playing, and search.
 */

/** How the bar's width is shared out, in dp. [previous]: there is room for its button. */
@Immutable
internal data class DockFit(val circle: Float, val ring: Float, val text: Float, val previous: Boolean)

/** From the screen's sides to the bar, and between its parts. */
private const val EDGE = 10f
private const val GAP = 6f

/** Wider screens keep the bar together instead of pulling it apart. */
private const val WIDEST = 560f

/** From the pill's edge to the ring round the cover, so both curves run side by side. */
private const val RIM = 3f
private const val TEXT_GAP = 8f
private const val SKIP = 38f
private const val PLAY = 40f
private const val END = 2f

/** Between the title and the play button when "previous" isn't there to keep them apart. */
private const val AIR = 4f

/**
 * The bar on a screen [width] dp wide. A title needs room for a word or two; when it wouldn't get
 * that, "previous" is the first to go: a swipe and the hold menu still do it.
 */
internal fun dockFit(width: Float, fontScale: Float): DockFit {
    val bar = width.coerceAtMost(WIDEST)
    val circle = if (bar < 400f) 48f else 52f
    val ring = circle - 2 * RIM
    val pill = bar - 2 * (EDGE + circle + GAP)
    val rest = pill - RIM - ring - TEXT_GAP - PLAY - SKIP - END
    val previous = rest - SKIP >= 74f * fontScale
    return DockFit(circle, ring, rest - (if (previous) SKIP else AIR), previous)
}

@Composable
internal fun rememberDockFit(): DockFit {
    val width = LocalConfiguration.current.screenWidthDp.toFloat()
    val fontScale = LocalDensity.current.fontScale
    return remember(width, fontScale) { dockFit(width, fontScale) }
}

/** How high a line of Geist is, as a part of its size. */
private const val GEIST_LINE = 1.3f

/** A song's two lines grow with the phone's text, as far as both still fit into a pill [height] dp high. */
@Composable
private fun pillDensity(height: Float): Density {
    val density = LocalDensity.current
    val most = height / ((DotType.Base.value + DotType.Sm.value) * GEIST_LINE)
    return if (density.fontScale <= most) density else Density(density.density, most)
}

/** The song in the bar and its neighbours. A side can be open without its song being known. */
@Immutable
internal data class DockQueue(
    val song: Song,
    val before: Song? = null,
    val after: Song? = null,
    val canGoBack: Boolean = before != null,
    val canGoOn: Boolean = after != null,
)

/**
 * [own] is this phone's own queue. A computer or a room doesn't tell what came before, but can go
 * there. [more]: when the queue runs out, something like it follows.
 */
internal fun dockQueue(session: QueueSession, own: Boolean, more: Boolean): DockQueue? {
    val song = session.current ?: return null
    val before = session.history.lastOrNull()
    val after = session.upcoming.firstOrNull()?.song
    return DockQueue(song, before, after, canGoBack = before != null || !own, canGoOn = after != null || !own || more)
}

/** What the bar can do without opening the player. */
@Stable
internal class DockActions(
    val togglePlay: () -> Unit,
    /** The button: back to the start of the song first. */
    val previous: () -> Unit,
    val next: () -> Unit,
    /** The swipe: always to the song before this one. */
    val stepBack: () -> Unit,
    val open: () -> Unit,
    val more: () -> Unit,
)

/**
 * Where letting go of a sideways pull lands: 1 the next song, -1 the one before, 0 back on this
 * one. [travel] and [velocity] are negative to the left. Far enough lands, unless the finger is
 * being flicked back; a flick onwards needs less way.
 */
internal fun swipeLanding(
    travel: Float,
    velocity: Float,
    reach: Float,
    flick: Float,
    canGoBack: Boolean,
    canGoOn: Boolean,
): Int {
    val side = if (travel < 0f) 1 else -1
    val onwards = -side * velocity
    return when {
        travel == 0f || !(if (side == 1) canGoOn else canGoBack) -> 0
        onwards < -flick -> 0
        abs(travel) >= reach -> side
        onwards > flick && abs(travel) >= reach * 0.2f -> side
        else -> 0
    }
}

/** One song of the strip. [side]: 0 in the middle, 1 after it, -1 before it. */
@Immutable
internal data class StripItem(val key: String, val title: String, val artist: String, val art: String?, val side: Int)

/**
 * The songs side by side in the pill: this one in the middle, its neighbours out of sight left
 * and right. [pull] slides them: at -1 the next song has reached the middle, at 1 the one before.
 * A song that takes the middle keeps its place on screen, so the strip never jumps.
 */
@Stable
internal class SongStrip(first: DockQueue) {
    private var queue by mutableStateOf(first)
    private var middle by mutableStateOf(first.song)

    /** The song on its way out, kept at its side until it is out of sight. */
    private var leaving by mutableStateOf<Pair<Song, Int>?>(null)

    /** How far that song had played, for the ring to run back from; and the ring as it was last drawn. */
    private var leftAt = 0f
    private var drawn = 0f

    /** A swipe the player hasn't followed yet: the song it went from and to, by id, and on which side that was. */
    @Immutable
    data class Ahead(val from: String, val to: String, val side: Int)

    var ahead by mutableStateOf<Ahead?>(null)
        private set

    var pull by mutableFloatStateOf(0f)
        private set

    val items: List<StripItem> by derivedStateOf {
        val sides = listOf(-1, 1).mapNotNull { side ->
            val song = songAt(side)
            when {
                song != null -> song.item(side)
                // Something plays there, but the queue doesn't say what.
                side == -1 && queue.canGoBack -> StripItem("before", "Previous song", "", null, side)
                side == 1 && queue.canGoOn -> StripItem("after", "Next song", "", null, side)
                else -> null
            }
        }
        // A song can be its own neighbour; as a key each may be there only once.
        val seen = HashSet<String>()
        (listOf(middle.item(0)) + sides).map { if (seen.add(it.key)) it else it.copy(key = "${it.key}#${it.side}") }
    }

    private fun songAt(side: Int): Song? = when (side) {
        leaving?.second -> leaving?.first
        // What lies beyond the song just swiped to isn't known before the player has moved on.
        ahead?.side -> null
        1 -> queue.after
        else -> queue.before
    }

    /** What the player says now. True when another song has come to the middle and the strip has to settle. */
    fun follow(now: DockQueue): Boolean {
        val song = now.song
        if (song.videoId == ahead?.from) return false
        ahead = null
        val side = if (song.videoId == queue.before?.videoId && song.videoId != queue.after?.videoId) -1 else 1
        val other = song.videoId != middle.videoId
        if (other) bringIn(song, side) else middle = song
        queue = now
        return other
    }

    /** The finger moves the strip by [by] of its way. Towards a side with nothing on it, it hardly gives. */
    fun drag(by: Float) {
        val to = pull + by
        val open = if (to < 0f) queue.canGoOn else queue.canGoBack
        pull = if (open) to.coerceIn(-1f, 1f) else (pull + by * 0.25f).coerceIn(-0.2f, 0.2f)
    }

    fun landing(travel: Float, velocity: Float, reach: Float, flick: Float): Int =
        swipeLanding(pull * travel, velocity, reach, flick, queue.canGoBack, queue.canGoOn)

    /** The finger let go: the song at [side] takes the middle, before the player plays it. */
    fun land(side: Int) {
        val song = songAt(side) ?: return
        ahead = Ahead(middle.videoId, song.videoId, side)
        bringIn(song, side)
    }

    /** The player didn't come along: back to the song it plays. */
    fun giveUp(now: DockQueue) {
        val went = ahead ?: return
        ahead = null
        if (now.song.videoId != middle.videoId) bringIn(now.song, -went.side)
        queue = now
    }

    private fun bringIn(song: Song, side: Int) {
        leaving = middle to -side
        middle = song
        pull = (pull + side).coerceIn(-1.5f, 1.5f)
        leftAt = if (pull == 0f) 0f else (drawn / abs(pull)).coerceAtMost(1f)
    }

    /** Slides on until the middle song is in the middle. */
    suspend fun settle(velocity: Float) {
        animate(pull, 0f, velocity, spring(dampingRatio = 0.82f, stiffness = 380f, visibilityThreshold = 0.002f)) { value, _ -> pull = value }
        leaving = null
    }

    /** The ring at this moment: while songs change it runs back as one leaves, and on to where the new one is. */
    fun ring(played: Float): Float {
        val away = abs(pull).coerceAtMost(1f)
        val now = if (ahead != null) 0f else played
        drawn = now * (1f - away) + (if (leaving != null) leftAt * away else 0f)
        return drawn
    }

    /** How much of the cover at [side] shows: it fades in over this one's as it is pulled closer. */
    fun coverAlpha(side: Int): Float = if (side == 0) 1f else (side * -pull).coerceIn(0f, 1f)

    private fun Song.item(side: Int) = StripItem(videoId, title, artist, thumbnail, side)
}

/** A song swiped to that isn't playing by then won't come. */
private const val AHEAD_MS = 6_000L

/** The row itself. Without a song the tabs lie where it would be ([strip]). */
@Composable
internal fun DockRow(
    fit: DockFit,
    hasSong: Boolean,
    strip: @Composable (Modifier) -> Unit,
    tabs: @Composable () -> Unit,
    player: @Composable (Modifier) -> Unit,
    search: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val songIn = remember { Animatable(if (hasSong) 1f else 0f) }
    LaunchedEffect(hasSong) { songIn.animateTo(if (hasSong) 1f else 0f, tween(Motion.SLOW, easing = Motion.EnterEase)) }
    val showStrip by remember { derivedStateOf { songIn.value < 1f } }
    val showSong by remember { derivedStateOf { songIn.value > 0f } }
    Row(
        modifier = modifier
            .width(WIDEST.dp.coerceAtMost(LocalConfiguration.current.screenWidthDp.dp))
            .height(fit.circle.dp)
            .padding(horizontal = EDGE.dp),
        horizontalArrangement = Arrangement.spacedBy(GAP.dp),
    ) {
        Box(Modifier.weight(1f)) {
            if (showStrip) strip(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - songIn.value })
            if (showSong) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(GAP.dp),
                    modifier = Modifier.graphicsLayer {
                        alpha = songIn.value
                        translationY = (1f - songIn.value) * 28.dp.toPx()
                    },
                ) {
                    tabs()
                    player(Modifier.weight(1f))
                }
            }
        }
        search()
    }
}

/**
 * The song that is playing, in the bar. Tap it, or swipe it up, for the player; swipe it sideways
 * for the next song or the one before; hold it for what can be done with it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MiniPlayer(
    queue: DockQueue,
    isPlaying: Boolean,
    isBuffering: Boolean,
    position: StateFlow<Long>,
    duration: StateFlow<Long>,
    /** The computer it plays on; null on this phone. */
    playingOn: String?,
    /** The player's design, for the ring: both show the song's progress in one colour. */
    style: PlayerStyle,
    fit: DockFit,
    actions: DockActions,
    modifier: Modifier = Modifier,
) {
    val at = position.collectAtRest()
    val length = duration.collectAsStateWithLifecycle()
    val played = { if (length.value > 0L) (at.value.toFloat() / length.value).coerceIn(0f, 1f) else 0f }
    val strip = remember { SongStrip(queue) }
    val latest by rememberUpdatedState(queue)
    val scope = rememberCoroutineScope()
    var settling by remember { mutableStateOf<Job?>(null) }
    fun settle(velocity: Float = 0f) {
        settling?.cancel()
        settling = scope.launch { strip.settle(velocity) }
    }
    LaunchedEffect(queue) { if (strip.follow(queue)) settle() }
    LaunchedEffect(strip.ahead) {
        if (strip.ahead == null) return@LaunchedEffect
        delay(AHEAD_MS)
        strip.giveUp(latest)
        settle()
    }

    val density = LocalDensity.current
    val gap = with(density) { 24.dp.toPx() }
    val flick = with(density) { 420.dp.toPx() }
    // The way from one song to the next: the width of the text, known once it is laid out.
    var travel by remember { mutableFloatStateOf(gap) }
    val reach = { (travel * 0.42f).coerceIn(gap * 2f, gap * 4f) }
    val haptics = rememberHaptics()
    val armed = remember { booleanArrayOf(false) }
    val ink = barInk
    val press = remember { MutableInteractionSource() }
    // A song that is still loading counts as playing, so the button doesn't flip on every new song.
    val on = isPlaying || isBuffering

    Box(
        modifier = modifier
            .fillMaxHeight()
            .reportTo(Flight.miniPill)
            .barPane(CircleShape)
            .combinedClickable(
                interactionSource = press,
                indication = PressLight(ink),
                role = Role.Button,
                onClickLabel = "Open the player",
                onLongClickLabel = "More",
                onLongClick = {
                    haptics.hold()
                    actions.more()
                },
                onClick = actions.open,
            )
            .semantics {
                if (!fit.previous) customActions = listOf(CustomAccessibilityAction("Previous song") { actions.previous(); true })
            }
            .draggable(
                orientation = Orientation.Horizontal,
                state = rememberDraggableState { delta ->
                    strip.drag(delta / travel)
                    val far = strip.landing(travel, 0f, reach(), flick) != 0
                    if (far && !armed[0]) haptics.threshold()
                    armed[0] = far
                },
                onDragStarted = {
                    settling?.cancel()
                    armed[0] = false
                },
                onDragStopped = { velocity ->
                    val side = strip.landing(travel, velocity, reach(), flick)
                    if (side != 0) {
                        if (!armed[0]) haptics.threshold()
                        strip.land(side)
                    }
                    settle(velocity / travel)
                    if (side == 1) actions.next() else if (side == -1) actions.stepBack()
                },
            )
            // Last, so the finger is seen here before the tap takes it, but not when it is on one of the buttons.
            .readiesPlayer(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxSize()) {
            Spacer(Modifier.width(RIM.dp))
            Box(Modifier.size(fit.ring.dp), contentAlignment = Alignment.Center) {
                Ring(played = { strip.ring(played()) }, loading = isBuffering, art = queue.song.thumbnail, style = style)
                StripCover(strip, Modifier.fillMaxSize().padding(RING_LINE * 2))
            }
            Spacer(Modifier.width(TEXT_GAP.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .onSizeChanged { travel = it.width + gap }
                    // While the songs slide they come out of nothing and go into nothing.
                    .fadeEnds(14.dp, start = { abs(strip.pull) * travel }, end = { abs(strip.pull) * travel }),
            ) {
                CompositionLocalProvider(LocalDensity provides pillDensity(fit.circle)) {
                    strip.items.forEach { item ->
                        key(item.key) {
                            SongLines(
                                item = item,
                                playingOn = playingOn.takeIf { item.side == 0 },
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .graphicsLayer { translationX = (strip.pull + item.side) * travel }
                                    .then(if (item.side == 0) Modifier else Modifier.clearAndSetSemantics { }),
                            )
                        }
                    }
                }
            }
            if (fit.previous) DockButton("Previous song", SKIP.dp, actions.previous) { SkipIcon(Icons.Rounded.SkipPrevious) } else Spacer(Modifier.width(AIR.dp))
            DockButton(if (on) "Pause" else "Play", PLAY.dp, actions.togglePlay) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(ink), contentAlignment = Alignment.Center) {
                    PlayPauseGlyph(on, onBarInk, Modifier.size(18.dp))
                }
            }
            DockButton("Next song", SKIP.dp, actions.next) { SkipIcon(Icons.Rounded.SkipNext) }
            Spacer(Modifier.width(END.dp))
        }
    }
}

/**
 * Lights up what a finger lies on. Not a ripple: that goes on by itself for most of a second, long into the player's
 * opening, and the whole page would have to be painted again for it in every frame. This one stands still then.
 */
private data class PressLight(private val ink: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = Light(interactionSource, ink)

    private class Light(private val source: InteractionSource, private val ink: Color) : Modifier.Node(), DrawModifierNode {
        private val light = Animatable(0f)
        private val shown = StandsStill(light.asState()) { Flight.airborne }

        override fun onAttach() {
            coroutineScope.launch {
                source.interactions.filterIsInstance<PressInteraction>().collectLatest {
                    if (it is PressInteraction.Press) light.animateTo(1f, tween(50)) else light.animateTo(0f, tween(180))
                }
            }
        }

        override fun ContentDrawScope.draw() {
            drawContent()
            val bright = shown.value
            if (bright > 0f) drawRect(ink, alpha = 0.1f * bright)
        }
    }
}

@Composable
private fun SkipIcon(icon: ImageVector) {
    Icon(icon, contentDescription = null, tint = barInk, modifier = Modifier.size(26.dp))
}

/** A button as high as the pill, whatever it shows. */
@Composable
private fun DockButton(label: String, width: Dp, onClick: () -> Unit, face: @Composable () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .width(width)
            .fillMaxHeight()
            .clickable(press, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.pressScale(press)) { face() }
    }
}

/**
 * The thin ring round the cover that fills as the song plays. Its colour glides from song to song,
 * so it is read while drawing.
 */
@Composable
private fun Ring(played: () -> Float, loading: Boolean, art: String?, style: PlayerStyle) {
    val look = if (LocalSkin.current == Skin.CASSETTE) null else rememberPlayerLook(art, style)
    val mark = barMark
    val color = { look?.accent ?: mark }
    val track = barInk.copy(alpha = 0.18f)
    // A song that is ready at once shows no loading at all.
    val busy = animateFloatAsState(if (loading) 1f else 0f, tween(200, delayMillis = if (loading) 250 else 0), label = "ringBusy")
    val showBusy by remember { derivedStateOf { busy.value > 0.01f } }
    Spacer(
        Modifier.fillMaxSize().ring { stroke, corner, area ->
            drawArc(track, 0f, 360f, useCenter = false, corner, area, style = stroke)
            val sweep = 360f * played()
            if (sweep > 0.5f) drawArc(color(), -90f, sweep, useCenter = false, corner, area, alpha = 1f - busy.value, style = stroke)
        },
    )
    if (showBusy) LoadingArc(color) { busy.value }
}

/** A quarter of the ring going round while the song loads. */
@Composable
private fun LoadingArc(color: () -> Color, strength: () -> Float) {
    val turn = rememberInfiniteTransition(label = "loading").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1000, easing = LinearEasing)),
        label = "turn",
    ).standsStill()
    Spacer(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                rotationZ = turn.value
                alpha = strength()
            }
            .ring { stroke, corner, area -> drawArc(color(), -90f, 96f, useCenter = false, corner, area, style = stroke) },
    )
}

private val RING_LINE = 2.dp

/** Draws arcs along the edge: [draw] gets the line, and the corner and size of the circle it runs on. */
private fun Modifier.ring(draw: DrawScope.(Stroke, Offset, Size) -> Unit): Modifier = drawWithCache {
    val stroke = Stroke(RING_LINE.toPx(), cap = StrokeCap.Round)
    val corner = Offset(stroke.width / 2f, stroke.width / 2f)
    val area = Size(size.width - stroke.width, size.height - stroke.width)
    onDrawBehind { draw(stroke, corner, area) }
}

/** The covers of the strip in one circle: the next one comes in over this one as it is pulled closer. */
@Composable
private fun StripCover(strip: SongStrip, modifier: Modifier) {
    Box(
        modifier
            .reportTo(Flight.miniCover)
            .graphicsLayer { alpha = if (Flight.hideMiniCover) 0f else 1f }
            .clip(CircleShape)
            .background(barInk.copy(alpha = 0.18f)),
    ) {
        strip.items.forEach { item ->
            key(item.key) {
                if (item.art != null) {
                    AsyncImage(
                        model = thumb(item.art, 160),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = strip.coverAlpha(item.side) },
                    )
                }
            }
        }
    }
}

/** Title over artist, or over the computer it plays on. */
@Composable
private fun SongLines(item: StripItem, playingOn: String?, modifier: Modifier) {
    val ink = barInk
    val title = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Medium, fontSize = DotType.Base, color = ink)
    val under = TextStyle(fontFamily = Geist, fontSize = DotType.Sm, color = if (LocalOnBase.current) BaseColors.Text2 else Dot.Text2)
    Column(modifier.fillMaxWidth()) {
        SongLine(item.title, title, glide = item.side == 0)
        if (playingOn != null) {
            val mark = barMark
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Devices, contentDescription = "Playing on", tint = mark, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(4.dp))
                SongLine(playingOn, under.copy(color = mark), glide = false)
            }
        } else if (item.artist.isNotBlank()) {
            SongLine(item.artist, under, glide = false)
        }
    }
}

/** A line that is too long by less than this is drawn that much smaller and fits. */
private const val SMALLEST = 0.92f

/**
 * One line that never cuts a letter: what doesn't fit fades out at the end. With [glide] a long one
 * runs to its end and back, once, soon after it appears.
 */
@Composable
private fun SongLine(text: String, style: TextStyle, glide: Boolean) {
    var over by remember(text) { mutableIntStateOf(0) }
    val shift = remember(text) { Animatable(0f) }
    val perSecond = with(LocalDensity.current) { 34.dp.toPx() }
    val still = LocalReduceEffects.current
    val held = LocalHeldStill.current
    LaunchedEffect(text, over, glide, held) {
        shift.snapTo(0f)
        if (over == 0 || !glide || still) return@LaunchedEffect
        val way = tween<Float>((over / perSecond * 1000f).roundToInt().coerceIn(600, 9_000), easing = LinearEasing)
        var done = false
        // Held still, it stops where it is and goes on from there.
        snapshotFlow(held).collectLatest {
            if (it || done) return@collectLatest
            delay(1800)
            shift.animateTo(over.toFloat(), way)
            delay(1400)
            shift.animateTo(0f, way)
            done = true
        }
    }
    Text(
        text = text,
        style = style,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .fadeEnds(18.dp, start = { shift.value }, end = { over - shift.value })
            .layout { measurable, constraints ->
                val whole = measurable.measure(constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity))
                val room = constraints.maxWidth
                val size = if (room < whole.width && room >= whole.width * SMALLEST) room / whole.width.toFloat() else 1f
                over = if (size < 1f) 0 else (whole.width - room).coerceAtLeast(0)
                layout(room, whole.height) {
                    whole.placeWithLayer(0, 0) {
                        translationX = -shift.value
                        scaleX = size
                        scaleY = size
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    }
                }
            },
    )
}

/**
 * Lets both ends melt away over [length] where something runs on past them. [start] and [end] say
 * how much does, in px: for little the fade is shorter, never weaker, or a letter would look cut.
 * Read while drawing.
 */
private fun Modifier.fadeEnds(length: Dp, start: () -> Float, end: () -> Float): Modifier = this
    .graphicsLayer {
        clip = true
        // Only a line with something to hide needs a layer of its own.
        compositingStrategy = if (start() > 0f || end() > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }
    .drawWithCache {
        val wide = length.toPx()
        val fromStart = Brush.horizontalGradient(0f to Color.Black, 0.35f to Color.Black.copy(alpha = 0.7f), 1f to Color.Transparent, endX = wide)
        val toEnd = Brush.horizontalGradient(0f to Color.Transparent, 0.65f to Color.Black.copy(alpha = 0.7f), 1f to Color.Black, endX = wide)
        onDrawWithContent {
            drawContent()
            val a = (3f * start() / wide).coerceIn(0f, 1f)
            val b = (3f * end() / wide).coerceIn(0f, 1f)
            val part = Size(wide, size.height)
            if (a > 0f) scale(a, 1f, pivot = Offset.Zero) { drawRect(fromStart, size = part, blendMode = BlendMode.DstOut) }
            if (b > 0f) {
                translate(left = size.width - wide) {
                    scale(b, 1f, pivot = Offset(wide, 0f)) { drawRect(toEnd, size = part, blendMode = BlendMode.DstOut) }
                }
            }
        }
    }
