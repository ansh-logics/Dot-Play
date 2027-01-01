package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.anshbhatt.dotmusic.android.ui.CardCorners
import com.anshbhatt.dotmusic.android.ui.DotType
import com.anshbhatt.dotmusic.android.ui.Flight
import com.anshbhatt.dotmusic.android.ui.Hole
import com.anshbhatt.dotmusic.android.ui.LandsPoster
import com.anshbhatt.dotmusic.android.ui.PosterCut
import com.anshbhatt.dotmusic.android.ui.SquircleShape
import com.anshbhatt.dotmusic.android.ui.formatTime
import com.anshbhatt.dotmusic.android.ui.rememberHole
import com.anshbhatt.dotmusic.android.ui.rememberPicture
import com.anshbhatt.dotmusic.android.ui.reportTo

/**
 * Stack: the cover is the front card of a pile that fills the top of the screen, with the next
 * songs fanned out behind it over the right edge. Flick it to the left to play the next one, to the
 * right to bring the one before back. The buttons sit in a notch the cards slide behind.
 */
@Composable
fun StackPlayer(ui: PlayerUi, actions: PlayerActions, landscape: Boolean, modifier: Modifier = Modifier) {
    val seek = rememberSeek(ui, actions)
    val deck = rememberSongDeck(ui, actions)
    PlayerFrame(
        ui = ui,
        actions = actions,
        seek = seek,
        landscape = landscape,
        hero = { m ->
            // Nothing of it is on a card, neither upright nor sideways.
            CompositionLocalProvider(LocalPlayerLook provides pageLook()) {
                LeftToRight { if (landscape) StackSideways(ui, actions, seek, deck, m) else StackUpright(ui, actions, seek, deck, m) }
            }
        },
        side = { m -> SideControls(ui, actions, seek = null, modifier = m) },
        modifier = modifier,
        bleed = true,
    )
}

@Composable
private fun StackUpright(ui: PlayerUi, actions: PlayerActions, seek: SeekState, deck: SongDeck, modifier: Modifier) {
    val bars = barsOnCover
    val roof = with(LocalDensity.current) { bars.getTop(this).toDp() }
    val quiet = LocalPlayerLook.current.quietOnPage
    BoxWithConstraints(modifier.fillMaxSize()) {
        val words = wordsHeight()
        if (StackPlan.tooLow(maxHeight.value, words.value, roof.value)) {
            // A small pile, where the other designs have their card.
            BoxWithConstraints(Modifier.windowInsetsPadding(bars).padding(start = Side, top = Edge, end = Side).fillMaxSize()) {
                PileOverLine(ui, actions, seek, deck)
                // The title is up between the round buttons.
                Box(Modifier.height(72.dp).padding(start = 70.dp, end = 122.dp), contentAlignment = Alignment.CenterStart) {
                    PlayerTitle(ui.song, size = DotType.Xl, artistSize = DotType.Base, ink2 = quiet)
                }
            }
            return@BoxWithConstraints
        }
        ClockOnCover(ui.song.thumbnail)
        val plan = remember(maxWidth, maxHeight, words) { StackPlan(maxWidth.value, maxHeight.value, words.value) }
        CardPile(ui, actions, deck, plan.pile)
        Column(Modifier.padding(start = PageSide, top = (plan.pile.bottom + plan.overWords).dp, end = PageSide)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DeckTitle(deck, centered = false, modifier = Modifier.weight(1f).offset(x = -LetterRoom), ink2 = quiet)
                Spacer(Modifier.width(8.dp))
                LikeButton(ui, actions, Modifier.offset(x = 12.dp))
            }
            Spacer(Modifier.height(plan.overLine.dp))
            SongLine(ui, seek, Modifier)
            Spacer(Modifier.height(plan.overRow.dp))
            PlayerUtilityRow(ui, actions, Modifier.widen(13.dp, 0.dp), like = false)
        }
        PageTopButtons(ui, actions)
    }
}

/** On its side there is only the pile and the line; the title and the small buttons are in the card beside it. */
@Composable
private fun StackSideways(ui: PlayerUi, actions: PlayerActions, seek: SeekState, deck: SongDeck, modifier: Modifier) {
    BoxWithConstraints(modifier.fillMaxSize()) { PileOverLine(ui, actions, seek, deck) }
}

/** The pile over the progress line, where the screen is low. */
@Composable
private fun BoxWithConstraintsScope.PileOverLine(ui: PlayerUi, actions: PlayerActions, seek: SeekState, deck: SongDeck) {
    val place = remember(maxWidth, maxHeight) { StackPlan.low(maxWidth.value, maxHeight.value) }
    CardPile(ui, actions, deck, place)
    SongLine(
        ui = ui,
        seek = seek,
        beside = true,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(horizontal = StackPlan.SIDE.dp, vertical = 8.dp),
    )
    PlayerTopButtons(ui, actions, Modifier.padding(StackPlan.SIDE.dp))
}

/** The straight progress line with its times in dots: under it, or [beside] it where the screen is low. */
@Composable
private fun SongLine(ui: PlayerUi, seek: SeekState, modifier: Modifier, beside: Boolean = false) {
    val known = ui.durationMs > 0
    val shown = remember(seek, known, ui.position) { { if (known) seek.shownMs else ui.position.value } }
    val gone: @Composable () -> Unit = { DotTime(shown) }
    val length: @Composable () -> Unit = { if (known) DotTime(formatTime(ui.durationMs)) }
    if (beside) {
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            gone()
            Line(seek, known, Modifier.weight(1f).padding(horizontal = 14.dp))
            length()
        }
    } else {
        Column(modifier) {
            Line(seek, known, Modifier)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                gone()
                length()
            }
        }
    }
}

/** While a song's length isn't known the line is only there: it has no place to show or to seek to. */
@Composable
private fun Line(seek: SeekState, known: Boolean, modifier: Modifier) {
    if (known) {
        SeekLine(seek, modifier)
        return
    }
    val look = LocalPlayerLook.current
    Canvas(modifier.fillMaxWidth().height(32.dp)) {
        val h = 5.dp.toPx()
        drawRoundRect(look.track, Offset(0f, (size.height - h) / 2f), Size(size.width, h), CornerRadius(h / 2f))
    }
}

/**
 * The pile and, in its notch, the buttons. The cards are drawn as one layer and the notch and the
 * gaps between them are cut out of it, so every cut goes clean through to the background.
 */
@Composable
private fun CardPile(ui: PlayerUi, actions: PlayerActions, deck: SongDeck, place: PilePlace) {
    val preview = LocalPlayerPreview.current
    val glass = LocalPlayerLook.current.glass
    val density = LocalDensity.current.density
    val notch = remember(place) { place.notch() }
    // A big pile ends at the screen's edges, so only under it do its cards need more room.
    val spill = if (place.big) 0f else BLEED
    val spillPx = with(LocalDensity.current) { spill.dp.roundToPx().toFloat() }
    val hole = remember(place, density) { notch.hole(place.height, density) }
    val edge = remember(place, density) { notch.edge(place.height, density) }
    // Ready-made, so the fan can open and the cards can be flicked without cutting them anew in every frame.
    val box = Size((place.width + place.fan) * density, (place.height + BLEED) * density)
    val cut = if (preview) null else rememberHole(hole, box, painted = !glass)
    val rim = if (preview || !glass) null else rememberPicture(edge, edge.getBounds().inflate(2f * density), BlendMode.SrcAtop) {
        drawPath(edge, Color.White, EDGE_LIGHT, Stroke(2.dp.toPx()))
    }
    if (cut != null) LandsPoster { cardCut(place, cut, rim) }
    val room = if (preview) null else rememberRoom(place)
    val queue by rememberUpdatedState(actions.queue)
    var pressed by remember { mutableStateOf(false) }
    val press by animateFloatAsState(if (pressed) 0.98f else 1f, spring(dampingRatio = 0.65f, stiffness = 800f), label = "cardPress")
    val rested = rememberRested()
    val more = deck.front < deck.cards.lastIndex
    // With nothing behind it the front card stands in the middle; a big one goes on to the screen's right edge.
    val alone by animateFloatAsState(if (more) 0f else 1f, spring(dampingRatio = 0.9f, stiffness = 260f), label = "pileAlone")
    // The fan closes a little while the music rests.
    val open by animateFloatAsState(
        targetValue = if (!more) 0f else if (preview || ui.isPlaying || ui.isBuffering) 1f else 0.72f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 260f),
        label = "pileFan",
    )
    // It spreads as the cover lands on it.
    val fan = { if (preview || !Flight.enabled) open else open * ((Flight.player.value - 0.7f) / 0.3f).coerceIn(0f, 1f) }
    val card = Modifier.cardOf(place) { alone }
    Box(
        Modifier
            .offset { IntOffset((place.left + if (place.big) 0f else alone * place.fan / 2f).dp.roundToPx(), place.top.dp.roundToPx()) }
            .size((place.width + place.fan).dp, place.height.dp)
            .deckDrag(deck, Pile.travel(place.width + place.over, place.height + place.over).dp),
    ) {
        Box(
            Modifier
                .matchParentSize()
                .widen(spill.dp, BLEED.dp, above = spill.dp)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    translate(spillPx, spillPx) {
                        if (cut != null) with(cut) { cut() } else drawPath(hole, Color.Black, blendMode = BlendMode.Clear)
                        // On glass the cards have a light edge; along the notch it is drawn only where there is a card.
                        if (rim != null) drawLayer(rim) else if (glass) drawPath(edge, Color.White, EDGE_LIGHT, Stroke(2.dp.toPx()), blendMode = BlendMode.SrcAtop)
                    }
                }
                .padding(start = spill.dp, top = spill.dp, end = spill.dp, bottom = BLEED.dp),
        ) {
            // The last card is drawn first, so the front one lies on top.
            for (i in deck.cards.indices.reversed()) {
                val song = deck.cards[i]
                key(song) {
                    PileCard(
                        deck = deck,
                        card = song,
                        lies = place.cards,
                        sharp = i <= deck.front + 1,
                        finer = rested && i == deck.front,
                        fan = fan,
                        press = { if (i == deck.front) press else 1f },
                        away = { !preview && i == deck.front && Flight.hidePlayerCover },
                        room = room,
                        modifier = card,
                    )
                }
            }
        }
        // The fan is the queue: a tap on it opens the list.
        if (more && !preview) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { queue() } })
        Box(
            card
                .then(if (preview) Modifier else Modifier.reportTo(Flight.playerCover))
                .coverPress(onPress = { pressed = it }, onTap = actions.togglePlay, onHold = actions.pickStyle),
        )
        NotchButtons(
            ui = ui,
            actions = actions,
            notch = notch,
            modifier = Modifier
                .offset((place.middle - notch.half).dp, (place.height - notch.height).dp)
                .size((notch.half * 2).dp, notch.height.dp),
        )
    }
}

/** The poster becomes the front card: on its way it gets that card's corners, and the notch opens in it from below. */
@Composable
private fun cardCut(place: PilePlace, notch: Hole, rim: GraphicsLayer?): PosterCut {
    // Where the notch is measured from in the card, whose upper left corner may be off the screen.
    val over = with(LocalDensity.current) { place.over.dp.roundToPx().toFloat() }
    return remember(over, notch, rim) {
        val corners = CardCorners(Pile.CORNER.dp)
        PosterCut(Pile.CORNER.dp) { share, ground ->
            with(corners) { cutCorners(share, ground) }
            if (share > 0f) scale(1f, share, Offset(0f, size.height)) {
                translate(over, over) {
                    with(notch) { cut(ground) }
                    if (rim != null) drawLayer(rim)
                }
            }
        }
    }
}

/** A [card]'s place and the gap around it, as a [picture] to be taken out of what lies behind. The cards turn, and a line that turns would have to be drawn anew in every frame. */
private class CardRoom(val card: Size, val picture: GraphicsLayer)

@Composable
private fun rememberRoom(place: PilePlace): CardRoom {
    val card = with(LocalDensity.current) {
        val over = place.over.dp.roundToPx()
        Size((place.width.dp.roundToPx() + over).toFloat(), (place.height.dp.roundToPx() + over).toFloat())
    }
    val gap = with(LocalDensity.current) { GAP.toPx() }
    val picture = rememberPicture(card, Rect(Offset.Zero, card).inflate(gap + 1f), BlendMode.DstOut) {
        val outline = SquircleShape(Pile.CORNER.dp).createOutline(card, layoutDirection, this)
        drawOutline(outline, Color.Black)
        drawOutline(outline, Color.Black, style = Stroke(2 * gap))
    }
    return remember(card, picture) { CardRoom(card, picture) }
}

/** Between a card and those behind it. */
private val GAP = 3.dp

/** The light edge along the notch on glass. */
private const val EDGE_LIGHT = 0.14f

/** Previous, play and next. A tap that just misses them does nothing. */
@Composable
private fun NotchButtons(ui: PlayerUi, actions: PlayerActions, notch: PileNotch, modifier: Modifier) {
    val preview = LocalPlayerPreview.current
    Box(
        modifier = modifier.then(if (preview) Modifier else Modifier.pointerInput(Unit) { detectTapGestures { } }),
        contentAlignment = Alignment.Center,
    ) {
        val icon = if (notch.step >= 48f) 32.dp else 28.dp
        RoundButton(
            icon = Icons.Rounded.SkipPrevious,
            label = "Previous",
            onClick = actions.previous,
            modifier = Modifier.offset(x = -notch.stepX.dp),
            size = notch.step.dp,
            fill = Color.Transparent,
            iconSize = icon,
        )
        RoundButton(
            icon = Icons.Rounded.SkipNext,
            label = "Next",
            onClick = actions.next,
            modifier = Modifier.offset(x = notch.stepX.dp),
            size = notch.step.dp,
            enabled = ui.canSkipNext,
            fill = Color.Transparent,
            iconSize = icon,
        )
        PlayButton(ui, actions, height = notch.play.dp)
    }
}

/** How far the cards may be drawn past the pile's own space, in dp: they turn, and leave over the screen's edge. */
private const val BLEED = 56f

/** Lays a part out wider and higher than the space it has, by this much on each side; [above] can be less than what it gets below. */
internal fun Modifier.widen(x: Dp, y: Dp, above: Dp = y) = layout { measurable, c ->
    val dx = x.roundToPx()
    val up = above.roundToPx()
    val dy = up + y.roundToPx()
    val p = measurable.measure(
        if (dy == 0) c.copy(minWidth = c.maxWidth + dx * 2, maxWidth = c.maxWidth + dx * 2)
        else Constraints.fixed(c.maxWidth + dx * 2, c.maxHeight + dy),
    )
    layout(c.maxWidth, p.height - dy) { p.place(-dx, -up) }
}

/**
 * The size of the cards at this [place], and the front one's position in it. A big one begins off
 * the screen, and the more it is [alone] the further it reaches over the right edge as well.
 */
private fun Modifier.cardOf(place: PilePlace, alone: () -> Float) = layout { measurable, _ ->
    val over = place.over.dp.roundToPx()
    val more = if (place.big) (alone() * (place.fan + place.over)).dp.roundToPx() else 0
    val p = measurable.measure(Constraints.fixed(place.width.dp.roundToPx() + over + more, place.height.dp.roundToPx() + over))
    layout(0, 0) { p.place(-over, -over) }
}

/**
 * One cover of the pile. A small picture is there first; the front one and the next get a [sharp] one over it. While the
 * poster is on its way to it the front one is [away]: there is only its place, free of the cards behind.
 */
@Composable
private fun PileCard(
    deck: SongDeck,
    card: DeckCard,
    lies: Pile,
    sharp: Boolean,
    finer: Boolean,
    fan: () -> Float,
    press: () -> Float,
    away: () -> Boolean,
    room: CardRoom?,
    modifier: Modifier,
) {
    val look = LocalPlayerLook.current
    val shape = remember { SquircleShape(Pile.CORNER.dp) }
    Box(
        modifier
            .graphicsLayer {
                val place = deck.placeOf(card)
                translationX = lies.shift(place, fan()) * size.width
                translationY = -lies.lift(place, fan()) * size.width
                rotationZ = lies.angle(place, fan())
                scaleX = lies.size(place) * press()
                scaleY = scaleX
                transformOrigin = TransformOrigin(0.5f, if (place < 0f) Pile.LEAVING_PIVOT else 1f)
                alpha = Pile.alpha(place)
            }
            // A gap between the card and those behind it.
            .drawWithCache {
                // With nothing behind it the card is wider than the ready-made picture.
                val ready = room?.takeIf { it.card == size }?.picture
                val outline = shape.createOutline(size, layoutDirection, this)
                val gap = Stroke(2 * GAP.toPx())
                onDrawWithContent {
                    if (ready != null) drawLayer(ready) else drawOutline(outline, Color.Black, style = gap, blendMode = BlendMode.Clear)
                    // It is drawn even when it is away, so it is there at once when the poster has landed.
                    drawContent()
                    if (away()) {
                        if (ready != null) drawLayer(ready) else drawOutline(outline, Color.Black, blendMode = BlendMode.Clear)
                    }
                }
            }
            .coverEdge(shape)
            // Cut once; then it is only turned and moved.
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .clip(shape)
            // Solid, so the cards behind don't shine through before the cover is there.
            .background(look.ink.copy(alpha = 0.12f).compositeOver(if (look.glass) Color.Black else look.fill)),
    ) {
        DeckCover(card.song, 480, Modifier.fillMaxSize())
        if (sharp) DeckCover(card.song, 800, Modifier.fillMaxSize())
        if (finer) FinerCover(card.song.thumbnail, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = lies.shade(deck.placeOf(card)) }.background(Color.Black))
    }
}
