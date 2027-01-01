package com.anshbhatt.dotmusic.android.ui.player

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawTransform
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isUnspecified
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.anshbhatt.dotmusic.android.data.lyrics.Lyrics
import com.anshbhatt.dotmusic.android.data.lyrics.LyricsStore
import com.anshbhatt.dotmusic.android.data.lyrics.SyncType
import com.anshbhatt.dotmusic.android.ui.CardCorners
import com.anshbhatt.dotmusic.android.ui.CoverWash
import com.anshbhatt.dotmusic.android.ui.DotType
import com.anshbhatt.dotmusic.android.ui.FINE_COVER
import com.anshbhatt.dotmusic.android.ui.Geist
import com.anshbhatt.dotmusic.android.ui.LandsPoster
import com.anshbhatt.dotmusic.android.ui.LoadState
import com.anshbhatt.dotmusic.android.ui.PosterCut
import com.anshbhatt.dotmusic.android.ui.SquircleShape
import com.anshbhatt.dotmusic.android.ui.cardOn
import com.anshbhatt.dotmusic.android.ui.layCard
import com.anshbhatt.dotmusic.android.ui.ownCover
import com.anshbhatt.dotmusic.android.ui.posterPlace
import com.anshbhatt.dotmusic.android.ui.pressScale
import com.anshbhatt.dotmusic.android.ui.rememberHole
import com.anshbhatt.dotmusic.android.ui.rememberPicture
import com.anshbhatt.dotmusic.android.ui.thumb
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/*
 * What the designs whose lyrics are part of the shape (S-Curve, Loop, Horizon, Dots) share: the page with
 * its one gesture, the cover cut to a shape, and the small parts that belong to the lyrics.
 */

/** Larger text than this has no room on a page that is one screen high. */
private const val MOST_TEXT = 1.3f

/** The furthest a slow thumb has to go for the words to go the rest by themselves, in dp. */
private const val THUMB = 80f

/** The gap between two covers while a finger moves them. */
private const val COVER_GAP = 12f

/** Fainter than this is nothing. */
private const val UNSEEN = 0.004f

/** The light edge along the cut on glass. */
private const val RIM_LIGHT = 0.30f

/** So many pixels to the side that nobody can see or touch it. */
private const val AWAY = 100_000f

/**
 * The page of such a design. There is no lyrics card: a finger pulls the words up from their place
 * on the page into the picture, the rest of the page makes room, and down closes the player as
 * everywhere. [plan] says where everything goes; where it has no room the cards are shown.
 */
@Composable
internal fun <P : ShapePlan> ShapePage(
    ui: PlayerUi,
    actions: PlayerActions,
    plan: (PageRoom) -> P,
    modifier: Modifier = Modifier,
    look: @Composable () -> PlayerLook = { pageLook() },
    page: @Composable BoxScope.(P, LyricsPull) -> Unit,
) {
    val screen = LocalDensity.current
    val density = remember(screen) { if (screen.fontScale > MOST_TEXT) Density(screen.density, MOST_TEXT) else screen }
    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    BoxWithConstraints(modifier.fillMaxSize()) {
        val room = with(density) {
            PageRoom(
                w = maxWidth.value,
                h = maxHeight.value,
                roof = bars.getTop(this).toDp().value,
                floor = bars.getBottom(this).toDp().value,
                text = WordsPlace.SIZE.sp.toDp().value / WordsPlace.SIZE,
            )
        }
        val place = remember(room) { plan(room) }
        if (place.tooLow) {
            CardsPlayer(ui, actions, landscape = false)
            return@BoxWithConstraints
        }
        val pull = rememberLyricsPull()
        val range = with(density) { place.carry.dp.toPx() }
        SideEffect {
            pull.range = range
            // Down from the lower part of the page a thumb has little room, so a fifth of the way will do. It is as short
            // where the words have further to go.
            pull.share = min(0.2f, THUMB / place.carry)
        }
        LaunchedEffect(pull, ui.song.videoId, ui.lyrics) { pull.rest() }
        PredictiveBackHandler(enabled = pull.up && !LocalPlayerPreview.current) { swipe ->
            try {
                swipe.collect { pull.peekDown(it.progress) }
                pull.settle(up = false)
            } catch (e: CancellationException) {
                pull.settle(up = true)
                throw e
            }
        }
        // Nothing here is on a card, so it has the page's own colours, or the ones for a cover that is the page.
        CompositionLocalProvider(LocalPlayerLook provides look(), LocalLyricsPull provides pull, LocalDensity provides density) {
            LeftToRight { Box(Modifier.fillMaxSize().playerDrag(pull, actions.close)) { page(place, pull) } }
        }
    }
}

/** Such a design in the card beside the lyrics, where the phone is held sideways. */
@Composable
internal fun ShapeCard(ui: PlayerUi, actions: PlayerActions, seek: SeekState, modifier: Modifier, card: @Composable BoxScope.(w: Float, h: Float) -> Unit) =
    PlayerFrame(
        ui = ui,
        actions = actions,
        seek = seek,
        landscape = true,
        hero = { m ->
            LeftToRight {
                BoxWithConstraints(m.fillMaxSize().playerCard(remember { SquircleShape(CoverCorner) })) {
                    card(maxWidth.value, maxHeight.value)
                }
            }
        },
        side = { m -> SideControls(ui, actions, seek = null, modifier = m) },
        modifier = modifier,
    )

/* Placing. All of it in dp of the page. */

/** The middle of this at [x], [y]. */
internal fun Modifier.middleAt(x: Float, y: Float): Modifier = layout { measurable, _ ->
    val p = measurable.measure(Constraints())
    layout(0, 0) { p.place((x.dp.toPx() - p.width / 2f).roundToInt(), (y.dp.toPx() - p.height / 2f).roundToInt()) }
}

/**
 * Text over exactly this [width] whose first row stands on [baseline]. It can be moved up by [lift]
 * dp, faded, and [scale]d about the point it stands on: its first letter, or its middle if it is
 * [centered].
 */
@Composable
internal fun Modifier.standOn(
    baseline: Float,
    left: Float,
    width: Float,
    centered: Boolean = false,
    scale: () -> Float = { 1f },
    lift: () -> Float = { 0f },
    alpha: () -> Float = { 1f },
): Modifier {
    val size by rememberUpdatedState(scale)
    val up by rememberUpdatedState(lift)
    val seen by rememberUpdatedState(alpha)
    return layout { measurable, _ ->
        val w = width.dp.roundToPx()
        val p = measurable.measure(Constraints(minWidth = w, maxWidth = w))
        val row = p[FirstBaseline].let { if (it == AlignmentLine.Unspecified) p.height else it }
        layout(0, 0) {
            p.placeWithLayer(left.dp.roundToPx(), baseline.dp.roundToPx() - row) {
                transformOrigin = TransformOrigin(if (centered) 0.5f else 0f, row.toFloat() / p.height.coerceAtLeast(1))
                scaleX = size()
                scaleY = size()
                translationY = -up().dp.toPx()
                fade(seen())
            }
        }
    }
}

/** Goes down by [by] as the lyrics are pulled up. */
internal fun Modifier.sinks(by: Float, pull: LyricsPull?): Modifier =
    if (pull == null) this else graphicsLayer { translationY = by.dp.toPx() * pull.value }

/** Fades this. */
@Composable
internal fun Modifier.shown(alpha: () -> Float): Modifier {
    val seen by rememberUpdatedState(alpha)
    return graphicsLayer { fade(seen()) }
}

/**
 * Fades a layer. At 0 it is far away, so nothing that can't be seen takes a tap. It is still there: what is taken
 * out of the layout and put back later isn't always drawn again.
 */
internal fun GraphicsLayerScope.fade(to: Float) {
    alpha = if (to > UNSEEN) to.coerceAtMost(1f) else 0f
    if (alpha == 0f) translationX = AWAY
}

/* The cover. */

/**
 * The cover behind a shape, with the lyrics in it once they are pulled up. It is one picture:
 * [below] is cut out of it clean through to the page, and that cut goes down by [sink] as the page
 * opens, while the picture grows with it so it always reaches the edge. [height] is where the cover ends at
 * its lowest. On glass the cut has a light edge along [rim]. Both paths are in pixels, for the shut page.
 * [come] moves the cut into the poster on its way here, 0 to 1.
 */
@Composable
internal fun ShapeCover(
    ui: PlayerUi,
    actions: PlayerActions,
    deck: SongDeck,
    w: Float,
    height: Glide,
    below: Path,
    rim: Path,
    sink: Float,
    pull: LyricsPull?,
    come: DrawTransform.(share: Float) -> Unit,
    lyrics: @Composable () -> Unit = {},
) {
    val preview = LocalPlayerPreview.current
    val look = LocalPlayerLook.current
    val box = with(LocalDensity.current) { Size(w.dp.toPx(), height.open.dp.toPx()) }
    val light = with(LocalDensity.current) { Stroke(2.dp.toPx()) }
    // Ready-made, so nothing has to be cut anew while a finger pulls the page open. A small picture of the player does without.
    val hole = if (preview) null else rememberHole(below, box, painted = !look.glass)
    val edge = if (preview || !look.glass) null else rememberPicture(rim, rim.getBounds().inflate(light.width), BlendMode.SrcAtop) {
        drawPath(rim, Color.White, RIM_LIGHT, light)
    }
    if (hole != null) LandsPoster {
        // On its side the design is in a card, and the cover has that card's upper corners.
        remember(hole, edge, look, pull == null, come) {
            val corners = if (pull == null) CardCorners(CoverCorner, bottom = false) else null
            PosterCut(fromTop = true) { share, ground ->
                if (share > 0f) withTransform({ come(share) }) {
                    with(hole) { cut(if (corners == null) ground else cardOn(ground, look.cardColor)) }
                    if (edge != null) drawLayer(edge)
                }
                if (corners != null) {
                    if (ground.isUnspecified) layCard(look.cardColor)
                    with(corners) { cutCorners(share, ground) }
                }
            }
        }
    }
    var pressed by remember { mutableStateOf(false) }
    val press by animateFloatAsState(if (pressed) 1.025f else 1f, spring(dampingRatio = 0.65f, stiffness = 800f), label = "coverPress")
    val opened: () -> Float = { pull?.value ?: 0f }
    Box(Modifier.size(w.dp, height.shut.dp).posterPlace())
    Box(
        Modifier
            .size(w.dp, height.open.dp)
            .ownCover()
            .drawWithContent {
                drawContent()
                translate(top = sink.dp.toPx() * opened()) {
                    if (hole != null) with(hole) { cut() } else drawPath(below, Color.Black, blendMode = BlendMode.Clear)
                    if (edge != null) drawLayer(edge) else if (look.glass) drawPath(rim, Color.White, RIM_LIGHT, light, blendMode = BlendMode.SrcAtop)
                }
            },
    ) {
        val side = max(height.open, w)
        Covers(deck, w) {
            // It grows from the middle of its upper edge.
            Modifier
                .align(Alignment.TopCenter)
                .requiredSize(side.dp)
                .graphicsLayer {
                    val s = max(height.at(opened()), w) / side * press
                    scaleX = s
                    scaleY = s
                    transformOrigin = TransformOrigin(0.5f, 0f)
                }
        }
        if (pull != null && !preview) Dusk(ui.song.thumbnail, pull)
        lyrics()
    }
    CoverTouch(actions, deck, w, height.shut, pull) { pressed = it }
}

/** The covers of the deck next to each other; a finger or the next song moves them on. [px] is how fine the one in front gets. */
@Composable
internal fun Covers(deck: SongDeck, w: Float, px: Int = FINE_COVER, picture: @Composable BoxScope.(DeckCard) -> Modifier) {
    val empty = LocalPlayerLook.current.soft
    val rested = rememberRested()
    deck.cards.forEachIndexed { i, card ->
        if (i <= deck.front + 1) key(card) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = deck.placeOf(card) * (w + COVER_GAP).dp.toPx()
                        clip = true
                    }
                    .background(empty),
            ) {
                val place = picture(card)
                DeckCover(card.song, 800, place)
                if (rested && i == deck.front) FinerCover(card.song.thumbnail, px, place)
            }
        }
    }
}

/**
 * The usual cover is a little soft on a large screen. This turns true once the page is at rest: then the one in front
 * gets a finer one over it.
 */
@Composable
internal fun rememberRested(): Boolean {
    var rested by remember { mutableStateOf(false) }
    val finer = !LocalPlayerPreview.current
    LaunchedEffect(finer) {
        delay(700)
        rested = finer
    }
    return rested
}

/** The same cover with more pixels, to lie over the usual one. Nothing where there is none. */
@Composable
internal fun FinerCover(url: String?, px: Int = FINE_COVER, modifier: Modifier = Modifier) {
    val fine = thumb(url, px)
    if (fine != thumb(url, 800)) AsyncImage(model = fine, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
}

/** The lights go down in the picture as the lyrics come up into it: its own colours, soft and dark. */
@Composable
internal fun Dusk(imageUrl: String?, pull: LyricsPull) {
    // On glass the page behind is the same soft picture, so inside the shape it is darker still.
    val dim = if (LocalPlayerLook.current.glass) 0.42f else 0.26f
    CoverWash(imageUrl, Modifier.fillMaxSize().shown { smooth(pull.value) }, dim)
}

/**
 * What a finger can do on the cover while the page is shut: a tap plays and pauses, a swipe skips,
 * and holding it offers the other designs. [shape] is the part of that size the cover really has.
 */
@Composable
internal fun CoverTouch(
    actions: PlayerActions,
    deck: SongDeck,
    w: Float,
    height: Float,
    pull: LyricsPull?,
    shape: Shape = RectangleShape,
    onPress: (Boolean) -> Unit,
) {
    if (LocalPlayerPreview.current) return
    val shut by remember(pull) { derivedStateOf { pull == null || pull.value < 0.02f } }
    // Nothing is drawn here, so a shape costs nothing either: a finger beside it just isn't on the cover.
    val area = Modifier.size(w.dp, height.dp).then(if (shape == RectangleShape) Modifier else Modifier.clip(shape))
    Box(
        Modifier
            .layout { measurable, c ->
                val p = measurable.measure(c)
                layout(p.width, p.height) { if (shut) p.place(0, 0) }
            }
            .then(area)
            .deckDrag(deck, (w + COVER_GAP).dp)
            .coverPress(onPress = onPress, onTap = actions.togglePlay, onHold = actions.pickStyle),
    )
}

/* The small parts that belong to the lyrics. */

/** Opens the lyrics and closes them again; it turns over on the way. */
@Composable
internal fun LyricsArrow(pull: LyricsPull, modifier: Modifier = Modifier) {
    val press = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .semantics(mergeDescendants = true) {
                contentDescription = if (pull.up) "Close lyrics" else "Open lyrics"
                role = Role.Button
            }
            .size(44.dp)
            .pressScale(press)
            .clip(CircleShape)
            .clickable(press, indication = null) { pull.toggle() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.KeyboardArrowUp,
            contentDescription = null,
            tint = LocalPlayerLook.current.ink,
            modifier = Modifier.size(28.dp).graphicsLayer { scaleY = 1f - 2f * smooth(pull.value) },
        )
    }
}

/**
 * Moves the lyrics a little earlier or later, for a song where they are out of step; a tap on the
 * figure sets it back. It is between the round buttons at the top, only while the lyrics are open.
 */
@Composable
internal fun LyricsTiming(ui: PlayerUi, actions: PlayerActions, w: Float, pull: LyricsPull) {
    val lyrics = (ui.lyrics as? LoadState.Ready<*>)?.value as? Lyrics
    if (lyrics == null || lyrics.syncType == SyncType.NONE || lyrics.lines.isEmpty()) return
    val roof = with(LocalDensity.current) { barsOnCover.getTop(this).toDp().value }
    // In the middle of what the buttons leave: one is on the left, two are on the right.
    val x = (PageRoom.SIDE + 44f + w - PageRoom.SIDE - 96f) / 2f
    Row(
        modifier = Modifier
            .middleAt(x, roof + PageRoom.PAGE_TOP + 22f)
            .shown { part(pull.value, 0.6f, 0.95f) }
            .clip(CircleShape)
            // A little darker than the round buttons beside it: this is text.
            .background(Color.Black.copy(alpha = 0.45f))
            .height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Nudge(Icons.Rounded.Remove, "Lyrics earlier") { actions.changeLyricsOffset(-0.1) }
        Text(
            text = LyricsStore.formatOffset(ui.lyricsOffset),
            fontFamily = Geist,
            fontSize = DotType.Md,
            fontWeight = FontWeight.Medium,
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.width(44.dp).clickable(remember { MutableInteractionSource() }, indication = null) { actions.changeLyricsOffset(0.0) },
        )
        Nudge(Icons.Rounded.Add, "Lyrics later") { actions.changeLyricsOffset(0.1) }
    }
}

@Composable
private fun Nudge(icon: ImageVector, label: String, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .semantics(mergeDescendants = true) {
                contentDescription = label
                role = Role.Button
            }
            .size(width = 42.dp, height = 44.dp)
            .pressScale(press)
            .clickable(press, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}
