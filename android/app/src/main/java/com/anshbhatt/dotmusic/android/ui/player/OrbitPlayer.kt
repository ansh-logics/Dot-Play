package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isUnspecified
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.ui.DotType
import com.anshbhatt.dotmusic.android.ui.Geist
import com.anshbhatt.dotmusic.android.ui.LandsPoster
import com.anshbhatt.dotmusic.android.ui.PosterCut
import com.anshbhatt.dotmusic.android.ui.SquircleShape
import com.anshbhatt.dotmusic.android.ui.cardOn
import com.anshbhatt.dotmusic.android.ui.formatTime
import com.anshbhatt.dotmusic.android.ui.layCard
import com.anshbhatt.dotmusic.android.ui.ownCover
import com.anshbhatt.dotmusic.android.ui.posterPlace
import com.anshbhatt.dotmusic.android.ui.pressScale
import com.anshbhatt.dotmusic.android.ui.rememberHaptics
import com.anshbhatt.dotmusic.android.ui.rememberHole
import com.anshbhatt.dotmusic.android.ui.thumb
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Orbit: the song circles the cover. The ring round it is the song, open at the bottom: it starts
 * at the left end, runs over the top and ends at the right one. The buttons sit in the opening and
 * the cover bends round them. Drag along the ring to seek, tap the cover to pause, swipe it to skip.
 */
@Composable
fun OrbitPlayer(ui: PlayerUi, actions: PlayerActions, landscape: Boolean, modifier: Modifier = Modifier) {
    val seek = rememberSeek(ui, actions)
    val deck = rememberSongDeck(ui, actions)
    PlayerFrame(
        ui = ui,
        actions = actions,
        seek = seek,
        landscape = landscape,
        hero = { m -> LeftToRight { if (landscape) OrbitSideways(ui, actions, seek, deck, m) else OrbitUpright(ui, actions, seek, deck, m) } },
        side = { m -> SideControls(ui, actions, seek = null, modifier = m) },
        modifier = modifier,
    )
}

/** Like a tape, a player runs from left to right in every language. */
@Composable
internal fun LeftToRight(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)

/** Solid looks put the design on a card; on glass and in Plain it floats on the background. */
@Composable
internal fun Modifier.heroCard(): Modifier =
    if (LocalPlayerLook.current.kind == CardKind.SOLID) playerCard(remember { SquircleShape(CoverCorner) }, roomy = true) else this

private val TitleSize = DotType.Title
private val ArtistSize = DotType.Xl

/** How high the title and the artist are together, at the reader's text size. */
@Composable
internal fun wordsHeight(): Dp = with(LocalDensity.current) { TitleSize.toDp() * 1.22f + ArtistSize.toDp() * 1.35f + 1.dp }

@Composable
private fun OrbitUpright(ui: PlayerUi, actions: PlayerActions, seek: SeekState, deck: SongDeck, modifier: Modifier) {
    BoxWithConstraints(modifier.fillMaxSize().heroCard()) {
        val words = wordsHeight()
        val plan = remember(maxWidth, maxHeight, words) { OrbitPlan(maxWidth.value, maxHeight.value, words.value) }
        val sizes = plan.sizes
        Orbit(ui, actions, seek, deck, sizes, Modifier.offset(x = maxWidth / 2 - sizes.reach.dp, y = (plan.middle - sizes.reach).dp))
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = 460.dp)
                .padding(top = (plan.middle + sizes.down + plan.overWords).dp),
        ) {
            DeckTitle(
                deck = deck,
                centered = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
            )
            if (plan.row) {
                Spacer(Modifier.height(plan.overRow.dp))
                PlayerUtilityRow(
                    ui = ui,
                    actions = actions,
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
            }
            if (plan.upNext) {
                Spacer(Modifier.height(plan.overNext.dp))
                UpNextLine(
                    song = ui.next.firstOrNull(),
                    onClick = actions.queue,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                )
            }
        }
        PlayerTopButtons(ui, actions, Modifier.padding(OrbitSizes.CORNER_INSET.dp))
    }
}

/** On its side there is only the ring; the title and the small buttons are in the card beside it. */
@Composable
private fun OrbitSideways(ui: PlayerUi, actions: PlayerActions, seek: SeekState, deck: SongDeck, modifier: Modifier) {
    BoxWithConstraints(modifier.fillMaxSize().heroCard()) {
        val sizes = remember(maxWidth, maxHeight) { OrbitSizes.fitting(maxWidth.value, maxHeight.value - 8f) }
        val top = sizes.lowestTop(maxWidth.value)
        val middle = top + (maxHeight.value - 8f - top - sizes.down) / 2f
        Orbit(ui, actions, seek, deck, sizes, Modifier.offset(x = maxWidth / 2 - sizes.reach.dp, y = (middle - sizes.reach).dp))
        PlayerTopButtons(ui, actions, Modifier.padding(OrbitSizes.CORNER_INSET.dp))
    }
}

/** The ring with the cover in it and the buttons in its opening. */
@Composable
private fun Orbit(ui: PlayerUi, actions: PlayerActions, seek: SeekState, deck: SongDeck, sizes: OrbitSizes, modifier: Modifier) {
    val known = ui.durationMs > 0
    val gone = remember(seek, known, ui.position) { { if (known) seek.shownMs else ui.position.value } }
    fun Modifier.around(at: Offset, size: Float) = offset((sizes.reach + at.x - size / 2f).dp, (sizes.reach + at.y - size / 2f).dp)
    Box(modifier.size((sizes.reach * 2).dp, (sizes.reach + sizes.down).dp)) {
        OrbitRing(seek, sizes, known, Modifier.fillMaxSize().widen(RingRoom.dp, RingRoom.dp))
        OrbitCover(ui, actions, seek, deck, sizes, Modifier.around(Offset.Zero, sizes.cover * 2))
        DotTime(gone, Modifier.underRingEnd(sizes, -1f))
        if (known) DotTime(formatTime(ui.durationMs), Modifier.underRingEnd(sizes, 1f))
        PreviousButton(actions, Modifier.around(sizes.previousAt, sizes.step), size = sizes.step.dp)
        PlayButton(ui, actions, Modifier.around(sizes.playAt, sizes.play), height = sizes.play.dp)
        NextButton(ui, actions, Modifier.around(sizes.nextAt, sizes.step), size = sizes.step.dp)
    }
}

/** Centres a time under one of the ring's ends ([side] -1 is the left one), or further out where the buttons need the room. */
private fun Modifier.underRingEnd(sizes: OrbitSizes, side: Float) = layout { measurable, _ ->
    val p = measurable.measure(Constraints())
    val x = sizes.reach + side * sizes.timeX(p.width / density)
    val y = sizes.reach + sizes.timeY
    layout(p.width, p.height) { p.place((x * density - p.width / 2f).roundToInt(), (y * density - p.height / 2f).roundToInt()) }
}

/** The ring can be taken hold of from a little outside, so it is laid out that much wider. */
private const val RingRoom = OrbitSizes.BAND - OrbitSizes.KNOB

/**
 * The song as a ring: a line on the solid cards, a row of fine dots on glass and in Plain. A
 * finger near it seeks by its angle; the knob is where the song is.
 */
@Composable
private fun OrbitRing(seek: SeekState, sizes: OrbitSizes, known: Boolean, modifier: Modifier) {
    val look = LocalPlayerLook.current
    val preview = LocalPlayerPreview.current
    val density = LocalDensity.current.density
    val grip by animateFloatAsState(if (seek.dragging) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 800f), label = "ringGrip")
    val dots = remember(sizes, density, look.kind) {
        if (look.kind == CardKind.SOLID) null else sizes.dots(apart = 7f).map { it * density }
    }
    val use = if (known && !preview) Modifier.seekSemantics(seek).orbitSeek(seek, sizes) else Modifier
    Canvas(modifier.then(use)) {
        val radius = sizes.ring.dp.toPx()
        val knob = if (known) 8f + 3f * grip else 0f
        val place = if (known) seek.fraction else 0f
        translate(size.width / 2f, (sizes.ring + OrbitSizes.BAND).dp.toPx()) {
            if (dots != null) {
                // The dots keep clear of the knob.
                val clear = (knob + 4f) / sizes.length
                val played = if (known) floor((place - clear) * dots.lastIndex).toInt() + 1 else 0
                val left = if (known) ceil((place + clear) * dots.lastIndex).toInt() else 0
                if (left < dots.size) drawPoints(dots.subList(left, dots.size), PointMode.Points, look.ink.copy(alpha = 0.42f), (3f + grip).dp.toPx(), StrokeCap.Round)
                if (played > 0) drawPoints(dots.subList(0, played), PointMode.Points, look.accent, (4.4f + 1.6f * grip).dp.toPx(), StrokeCap.Round)
            } else {
                fun arc(color: Color, until: Float) = drawArc(
                    color = color,
                    startAngle = sizes.gauge.start * 360f - 90f,
                    sweepAngle = sizes.gauge.span * until * 360f,
                    useCenter = false,
                    topLeft = Offset(-radius, -radius),
                    size = Size(radius * 2, radius * 2),
                    style = Stroke((6f + 4f * grip).dp.toPx(), cap = StrokeCap.Round),
                )
                arc(look.track, 1f)
                if (place > 0f) arc(look.accent, place)
            }
            if (known) drawCircle(look.accent, knob.dp.toPx(), RingGauge.pointAt(sizes.gauge.turnOf(place), radius))
        }
    }
}

/**
 * Seeking along the ring. It starts only near the line, and only when the finger moves along it
 * (or takes the knob), so swiping up or down across it still opens the lyrics or closes the player.
 */
private fun Modifier.orbitSeek(seek: SeekState, sizes: OrbitSizes) = pointerInput(seek, sizes) {
    // Everything here is in dp from the ring's middle.
    fun fromMiddle(p: Offset) = Offset(p.x - size.width / 2f, p.y) / density - Offset(0f, sizes.ring + OrbitSizes.BAND)
    fun turnOf(at: Offset) = RingGauge.turnAt(at.x, at.y)
    awaitEachGesture {
        val down = awaitFirstDown()
        val at = fromMiddle(down.position)
        if (!sizes.onRing(at)) return@awaitEachGesture
        val knob = RingGauge.pointAt(sizes.gauge.turnOf(seek.fraction), sizes.ring)
        val onKnob = (at - knob).getDistance() < OrbitSizes.BAND
        val moved = awaitTouchSlopOrCancellation(down.id) { change, _ ->
            val move = fromMiddle(change.position) - at
            val across = abs(move.x * at.x + move.y * at.y)
            val along = abs(move.x * at.y - move.y * at.x)
            if (onKnob || along > across) change.consume()
        }
        if (moved == null) {
            val up = currentEvent.changes.firstOrNull { it.id == down.id }
            if (up != null && up.changedToUp()) {
                up.consume()
                seek.jump(sizes.gauge.placeAt(turnOf(at)))
            }
            return@awaitEachGesture
        }
        val finger = RingDrag(sizes.gauge, turnOf(at))
        fun follow(p: Offset) {
            val now = fromMiddle(p)
            // Close to the middle a small move is a big turn: the finger is not on the ring any more.
            if (now.getDistance() > sizes.ring * 0.3f) seek.move(finger.move(turnOf(now)))
        }
        follow(moved.position)
        val lifted = drag(moved.id) {
            follow(it.position)
            it.consume()
        }
        if (lifted) seek.end() else seek.cancel()
    }
}

/** A ready-made outline, already in the pixels of the thing it cuts. */
private class OrbitShape(val path: Path) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = Outline.Generic(path)
}

/** The poster stays round all the way here, and the buttons come up into it from under it. */
@Composable
private fun orbitCut(sizes: OrbitSizes, outline: Path): PosterCut {
    val look = LocalPlayerLook.current
    val density = LocalDensity.current.density
    val across = sizes.cover * 2 * density
    // Everything beside the cover in its lower half, where the buttons are.
    val beside = remember(outline) {
        val half = Path().apply { addRect(Rect(-8f, across / 2f, across + 8f, across + 8f)) }
        Path().apply { op(half, outline, PathOperation.Difference) }
    }
    val hole = rememberHole(beside, Size(across, across), painted = !look.glass)
    return remember(hole, look, sizes) {
        val highest = minOf(sizes.playAt.y - sizes.play / 2f, sizes.previousAt.y - sizes.step / 2f) - OrbitSizes.CLEAR
        val way = (sizes.cover - highest) * density
        val onCard = look.kind == CardKind.SOLID
        PosterCut(corner = Dp.Unspecified, lap = if (onCard) 1f else 0f) { share, ground ->
            translate(top = (1f - share) * way) { with(hole) { cut(if (onCard) cardOn(ground, look.fill) else ground) } }
            if (onCard && ground.isUnspecified) layCard(look.fill)
        }
    }
}

/** The round window in the ring, cut out for the buttons. The covers slide through it from song to song. */
@Composable
private fun OrbitCover(ui: PlayerUi, actions: PlayerActions, seek: SeekState, deck: SongDeck, sizes: OrbitSizes, modifier: Modifier) {
    val look = LocalPlayerLook.current
    val density = LocalDensity.current.density
    val cut = remember(sizes, density) { OrbitShape(sizes.coverOutline().toPath(density, sizes.cover * density, sizes.cover * density)) }
    val distance = (sizes.cover * 2 + 14f).dp
    var pressed by remember { mutableStateOf(false) }
    val press by animateFloatAsState(if (pressed) 0.975f else 1f, spring(dampingRatio = 0.65f, stiffness = 800f), label = "coverPress")
    val dim by animateFloatAsState(if (seek.dragging) 1f else 0f, tween(180), label = "coverDim")
    val timeOn by remember { derivedStateOf { dim > 0f } }
    val rested = rememberRested()
    LandsPoster { orbitCut(sizes, cut.path) }
    Box(
        modifier = modifier
            .size((sizes.cover * 2).dp)
            .posterPlace(round = true)
            .graphicsLayer {
                scaleX = press
                scaleY = press
            }
            .coverEdge(cut)
            .ownCover()
            .clip(cut)
            .deckDrag(deck, distance)
            .coverPress(onPress = { pressed = it }, onTap = actions.togglePlay, onHold = actions.pickStyle),
        contentAlignment = Alignment.Center,
    ) {
        deck.cards.forEachIndexed { i, card ->
            if (i <= deck.front + 1) key(card) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { translationX = deck.placeOf(card) * distance.toPx() }
                        .background(look.soft),
                ) {
                    DeckCover(card.song, 800, Modifier.fillMaxSize())
                    if (rested && i == deck.front) FinerCover(card.song.thumbnail, modifier = Modifier.fillMaxSize())
                }
            }
        }
        if (timeOn) {
            val shown = remember(seek) { { seek.shownMs } }
            Box(
                Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = 0.55f * dim) },
                contentAlignment = Alignment.Center,
            ) {
                DotTime(shown, Modifier.graphicsLayer { alpha = dim }, Color.White, with(LocalDensity.current) { (sizes.cover * 0.46f).dp.toSp() })
            }
        }
    }
}

/** One of the deck's covers. */
@Composable
internal fun DeckCover(song: Song, px: Int, modifier: Modifier = Modifier) {
    AsyncImage(
        model = thumb(song.thumbnail, px),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier,
    )
}

/** A tap and a hold on the cover, which gives a little under the finger. */
@Composable
internal fun Modifier.coverPress(onPress: (Boolean) -> Unit, onTap: () -> Unit, onHold: () -> Unit): Modifier {
    if (LocalPlayerPreview.current) return this
    val haptics = rememberHaptics()
    val press by rememberUpdatedState(onPress)
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onHold)
    return pointerInput(Unit) {
        detectTapGestures(
            onPress = {
                press(true)
                tryAwaitRelease()
                press(false)
            },
            onLongPress = {
                haptics.hold()
                hold()
            },
            onTap = { tap() },
        )
    }
}

/** The title of the song in front; as the cards move it gives way to the next one's. */
@Composable
internal fun DeckTitle(deck: SongDeck, centered: Boolean, modifier: Modifier = Modifier, ink2: Color = LocalPlayerLook.current.ink2) =
    DeckWords(deck, modifier) { song, m ->
        PlayerTitle(song = song, size = TitleSize, artistSize = ArtistSize, centered = centered, ink2 = ink2, modifier = m)
    }

/** What [words] says about the song in front; as the cards move it gives way to what it says about the next one. */
@Composable
internal fun DeckWords(deck: SongDeck, modifier: Modifier = Modifier, words: @Composable (Song, Modifier) -> Unit) {
    val nearest by remember(deck) { derivedStateOf { deck.front + deck.turn.roundToInt() } }
    val moving by remember(deck) { derivedStateOf { deck.turn != 0f } }
    Box(modifier) {
        deck.cards.forEachIndexed { i, card ->
            if (abs(i - nearest) <= (if (moving) 1 else 0)) key(card) {
                words(
                    card.song,
                    Modifier.graphicsLayer {
                        val place = deck.placeOf(card)
                        // One is gone before the other comes, so they never lie on top of each other.
                        alpha = ((0.5f - abs(place)) * 5f).coerceIn(0f, 1f)
                        translationX = place * 32.dp.toPx()
                    },
                )
            }
        }
    }
}

/** One quiet line about the next song; it opens the queue. Its place stays empty while there is none. */
@Composable
private fun UpNextLine(song: Song?, onClick: () -> Unit, modifier: Modifier) {
    val look = LocalPlayerLook.current
    Crossfade(song, modifier.height(OrbitPlan.NEXT.dp), label = "upNext") { next ->
        if (next == null) return@Crossfade
        val interaction = remember { MutableInteractionSource() }
        Row(
            modifier = Modifier
                .fillMaxSize()
                .pressScale(interaction)
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    contentDescription = "Up next: ${next.title}"
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            DeckCover(next, 160, Modifier.size(28.dp).clip(CircleShape).background(look.soft))
            Spacer(Modifier.width(10.dp))
            Text("Up next", fontFamily = Geist, fontSize = DotType.Base, color = look.ink2)
            Spacer(Modifier.width(6.dp))
            Text(
                text = next.title,
                fontFamily = Geist,
                fontSize = DotType.Base,
                fontWeight = FontWeight.Medium,
                color = look.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}
