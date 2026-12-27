package com.anshbhatt.dotmusic.android.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.withSaveLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.anshbhatt.dotmusic.android.data.ItemKind
import com.anshbhatt.dotmusic.android.data.MusicItem
import com.anshbhatt.dotmusic.android.ui.player.OnArtButton
import kotlin.math.roundToInt

/*
 * What the pages are put together from: their backdrop, the slim bar that takes over from a big
 * header, the round and wide buttons, cards, and the notes for "nothing here" and "didn't load".
 */

/** The space at the sides of a playlist's or artist's page, the same as the song rows keep. */
internal val PageEdge = 20.dp

/** The space at the sides of a tab and of pages made of cards, the same as Home and the app's header keep. */
internal val TabEdge = 16.dp

/** Song rows on a page that keeps [TabEdge]: without this they would stand 4 dp further in than everything else. */
internal fun Modifier.toTabEdge(): Modifier = layout { row, constraints ->
    val extra = (PageEdge - TabEdge).roundToPx()
    val width = constraints.maxWidth + 2 * extra
    val placed = row.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placed.height) { placed.place(-extra, 0) }
}

/** The bar at the top of a page, without the phone's status bar. */
internal val PageBarHeight = 56.dp

@Composable
internal fun statusBarHeight(): Dp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

/**
 * Glass: a page lies on its own cover instead of the playing song's, and its panes take that
 * cover's light. It comes in once the blurred picture is worked out, so no dark page flashes by.
 * The other looks keep the page the shell gives them.
 */
@Composable
internal fun PageStage(art: String?, content: @Composable BoxScope.() -> Unit) {
    val own = LocalSkin.current == Skin.GLASS && !art.isNullOrBlank()
    val context = LocalContext.current
    val shown = remember { Animatable(0f) }
    LaunchedEffect(own, art) {
        if (!own) return@LaunchedEffect
        prepareCoverWash(context, art)
        shown.animateTo(1f, tween(Motion.SLOW, easing = Motion.StandardEase))
    }
    val light = rememberGlassLight(if (own) art else null)
    CompositionLocalProvider(LocalGlassLight provides if (own) light else LocalGlassLight.current) {
        Box(Modifier.fillMaxSize()) {
            if (own) ArtworkBackdrop(art, Modifier.graphicsLayer { alpha = shown.value }.pageBackdrop())
            content()
        }
    }
}

/** Lays the backdrop out over the whole page and on behind the phone's navigation bar, where the shell ends the page. */
@Composable
private fun Modifier.pageBackdrop(): Modifier {
    val below = WindowInsets.navigationBars.getBottom(LocalDensity.current)
    return layout { measurable, constraints ->
        val whole = measurable.measure(Constraints.fixed(constraints.maxWidth, constraints.maxHeight + below))
        layout(constraints.maxWidth, constraints.maxHeight) { whole.place(0, 0) }
    }
}

/**
 * What scrolls out at the top fades away instead of being cut off or running through the words up
 * there: the first [solid] is cleared and the next [melt] fades, as much as [strength] says (0 to
 * 1). Only that strip gets a layer of its own, so it costs little on any backdrop.
 */
internal fun Modifier.meltAway(solid: Dp, melt: Dp, strength: () -> Float): Modifier = drawWithCache {
    val from = solid.toPx()
    val end = from + melt.toPx()
    val gone = Brush.verticalGradient(
        0f to Color.Black,
        0.3f to Color.Black.copy(alpha = 0.8f),
        0.6f to Color.Black.copy(alpha = 0.34f),
        0.85f to Color.Black.copy(alpha = 0.07f),
        1f to Color.Transparent,
        startY = from,
        endY = end,
    )
    val strip = Rect(0f, 0f, size.width, end)
    val paint = Paint()
    onDrawWithContent {
        val amount = strength()
        if (amount <= 0f) {
            drawContent()
            return@onDrawWithContent
        }
        clipRect(top = end) { this@onDrawWithContent.drawContent() }
        drawContext.canvas.withSaveLayer(strip, paint) {
            clipRect(bottom = end) { this@onDrawWithContent.drawContent() }
            drawRect(gone, size = strip.size, alpha = amount, blendMode = BlendMode.DstOut)
        }
    }
}

/** Rows and cards fade under what stays at the top of a page instead of ending at a hard line. */
internal fun Modifier.meltTop(scrolled: () -> Float): Modifier = meltAway(solid = 0.dp, melt = 22.dp, strength = scrolled)

internal fun Modifier.meltTop(list: LazyListState): Modifier = meltTop { scrolledPast(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset, 0f, 24f) }

internal fun Modifier.meltTop(page: ScrollState): Modifier = meltTop { scrolledPast(0, page.value, 0f, 24f) }

/**
 * Where a page's big header is while the list scrolls. Its numbers are read while drawing, so
 * scrolling never composes anything; only [titleGone] does, the moment it changes.
 */
@Stable
internal class HeaderScroll(
    private val list: LazyListState,
    /** How far below the bar's lower edge the header starts, in px; less than 0 when it starts beside the bar. */
    private val lead: Float,
    private val step: Float,
) {
    private var header: LayoutCoordinates? = null

    /** Where the picture and the title end, in px down the header. */
    private var artEnd by mutableIntStateOf(0)
    private var titleEnd by mutableIntStateOf(0)

    /** The whole header; the other two are inside it. */
    fun header(): Modifier = Modifier.onPlaced { header = it }
    fun picture(): Modifier = Modifier.onPlaced { artEnd = endOf(it) }
    fun title(): Modifier = Modifier.onPlaced { titleEnd = endOf(it) }

    private fun endOf(part: LayoutCoordinates): Int {
        val whole = header?.takeIf { it.isAttached } ?: return 0
        return whole.localPositionOf(part, Offset(0f, part.size.height.toFloat())).y.roundToInt()
    }

    private fun past(from: Float, to: Float): Float = scrolledPast(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset, from, to)

    /** The picture on its way out under the bar: 0 to 1. */
    fun leaving(): Float = past(0f, artEnd + lead)

    /** How far the header has scrolled, for a picture that lags behind it. */
    fun offset(): Float = if (list.firstVisibleItemIndex > 0) 0f else list.firstVisibleItemScrollOffset.toFloat()

    /** How far the page has faded behind the bar: all of it before any words get there. A picture may go under it first. */
    private fun faded(): Float = if (artEnd > 0) past((artEnd + lead) * 0.5f, (artEnd + lead) * 0.9f) else past(lead, lead + step)

    /** For the list: what gets under the bar fades. */
    @Composable
    fun underBar(): Modifier = Modifier.meltAway(statusBarHeight() + PageBarHeight, melt = 24.dp, strength = ::faded)

    val titleGone: Boolean by derivedStateOf { titleEnd > 0 && past(0f, titleEnd + lead) >= 1f }
}

/** [headerTop] is where the header starts on the page. */
@Composable
internal fun rememberHeaderScroll(list: LazyListState, headerTop: Dp): HeaderScroll {
    val bar = statusBarHeight() + PageBarHeight
    val density = LocalDensity.current
    return remember(list, headerTop, bar, density) {
        with(density) { HeaderScroll(list, lead = (headerTop - bar).toPx(), step = 14.dp.toPx()) }
    }
}

/**
 * The bar at the top of a page. Back is always there; when the big title has scrolled away, a
 * small one takes its place, with the page's main button. The list under it fades out behind it
 * ([HeaderScroll.underBar]).
 */
@Composable
internal fun PageBar(
    title: String,
    scroll: HeaderScroll,
    onBack: () -> Unit,
    edge: Dp = PageEdge,
    onPlay: (() -> Unit)? = null,
    playIcon: ImageVector = Icons.Rounded.PlayArrow,
    playLabel: String = "Play",
    actions: @Composable () -> Unit = {},
) {
    val shown = title.isNotBlank() && scroll.titleGone
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(top = statusBarHeight()).height(PageBarHeight).padding(horizontal = edge),
    ) {
        BackButton(onBack)
        Box(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            androidx.compose.animation.AnimatedVisibility(
                visible = shown,
                enter = fadeIn(tween(180)) + slideInVertically(spring(dampingRatio = 0.8f, stiffness = 380f)) { it / 2 },
                exit = fadeOut(tween(120)) + slideOutVertically(tween(120)) { it / 2 },
            ) {
                BounceMarquee(AnnotatedString(title), DotText.CardTitle, Modifier.semantics { heading() }, align = Alignment.Start)
            }
        }
        AnimatedVisibility(
            visible = shown && onPlay != null,
            enter = fadeIn(tween(150)) + scaleIn(spring(dampingRatio = 0.65f, stiffness = 800f), initialScale = 0.6f),
            exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.8f),
        ) {
            RoundPlay(playIcon, playLabel, { onPlay?.invoke() })
        }
        actions()
    }
}

/** Back, at the top left of a page. On Glass it may lie on a bright photo, so it brings its own veil. */
@Composable
internal fun BackButton(onBack: () -> Unit) {
    if (LocalSkin.current == Skin.GLASS) {
        OnArtButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
    } else {
        DotIconButton(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", onClick = onBack, kind = DotIconKind.Glass)
    }
}

/** The page's main button in small: a filled disc. */
@Composable
internal fun RoundPlay(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 44.dp, enabled: Boolean = true) {
    val interaction = remember { MutableInteractionSource() }
    val strength by animateFloatAsState(if (enabled) 1f else 0.45f, tween(200), label = "roundPlay")
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .graphicsLayer { alpha = strength }
            .pressScale(interaction)
            .size(size)
            .clip(CircleShape)
            .background(Dot.Text)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        Icon(icon, contentDescription = null, tint = Dot.Black, modifier = Modifier.size(size * 0.54f))
    }
}

/** The page's main button: a wide pill in the text colour, so white in Glass. */
@Composable
internal fun MainAction(text: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val interaction = remember { MutableInteractionSource() }
    val strength by animateFloatAsState(if (enabled) 1f else 0.45f, tween(200), label = "mainAction")
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .graphicsLayer { alpha = strength }
            .pressScale(interaction)
            .heightIn(min = 56.dp)
            .clip(CircleShape)
            .background(Dot.Text)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp),
    ) {
        Icon(icon, contentDescription = null, tint = Dot.Black, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, fontFamily = Geist, fontSize = DotType.Xl, fontWeight = FontWeight.SemiBold, color = Dot.Black, maxLines = 1, softWrap = false)
    }
}

/** What a quiet button is made of. On a dark Signature card the raised grey can't be told from the card. */
@Composable
private fun Modifier.quietFill(): Modifier =
    if (LocalSkin.current == Skin.SIGNATURE && !Dot.isLight) clip(CircleShape).background(Dot.Text.copy(alpha = 0.10f)) else glass(CircleShape, 1.15f)

/** A round button beside the main one: glass in Glass, flat elsewhere. [on] marks something that is switched on. */
@Composable
internal fun SideAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    on: Boolean = false,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val strength by animateFloatAsState(if (enabled) 1f else 0.45f, tween(200), label = "sideAction")
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .graphicsLayer { alpha = strength }
            .pressScale(interaction)
            .size(size)
            .quietFill()
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        Icon(icon, contentDescription = null, tint = if (on) Dot.Red else Dot.Text, modifier = Modifier.size(24.dp))
    }
}

/** A pill with words beside the main button, like Follow. */
@Composable
internal fun SidePill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true) {
    val interaction = remember { MutableInteractionSource() }
    val strength by animateFloatAsState(if (enabled) 1f else 0.45f, tween(200), label = "sidePill")
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .graphicsLayer { alpha = strength }
            .pressScale(interaction)
            .heightIn(min = 56.dp)
            .quietFill()
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = Dot.Text, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, fontFamily = Geist, fontSize = DotType.Lg, fontWeight = FontWeight.SemiBold, color = Dot.Text, maxLines = 1, softWrap = false)
    }
}

/** A cover's edge on glass, lit from above, so a dark one doesn't sink into the page. */
@Composable
internal fun Modifier.litEdge(shape: Shape): Modifier {
    if (LocalSkin.current == Skin.SIGNATURE) return this
    val strength = if (LocalSkin.current == Skin.GLASS) 0.7f else 0.3f
    return drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val rim = glassRim(size.height, Color.White, strength)
        val edge = 2.dp.toPx()
        onDrawWithContent {
            drawContent()
            glassEdge(outline, rim, edge)
        }
    }
}

/**
 * A picture filling its space, over a quiet sign for what it is while there is none. What a page
 * was opened with ([under]) stays until the page's own picture is over it. [onShown] tells when
 * there is one to see.
 */
@Composable
internal fun ArtOr(
    url: String?,
    sign: ImageVector,
    signSize: Dp,
    modifier: Modifier = Modifier,
    under: String? = null,
    onShown: () -> Unit = {},
) {
    Box(modifier.background(Dot.Text.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
        if (url == null && under == null) Icon(sign, contentDescription = null, tint = Dot.Text3, modifier = Modifier.size(signSize))
        for (picture in setOfNotNull(under, url)) {
            AsyncImage(
                picture,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onSuccess = { onShown() },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** A line of text still to come: a quiet bar in a space exactly as high as the line will be. */
@Composable
internal fun LineToCome(style: TextStyle, width: Dp, pulse: State<Float>, modifier: Modifier = Modifier) {
    Box(modifier.width(width).clearAndSetSemantics { }) {
        Text(" ", style = style, maxLines = 1)
        Spacer(Modifier.matchParentSize().padding(vertical = 4.dp).skeleton(pulse, cardShape(6.dp)))
    }
}

internal fun signOf(kind: ItemKind): ImageVector = when (kind) {
    ItemKind.ARTIST -> Icons.Rounded.Person
    ItemKind.ALBUM -> Icons.Rounded.Album
    ItemKind.PLAYLIST, ItemKind.SONG -> Icons.Rounded.MusicNote
}

/**
 * A playlist, album or artist as a card. In Glass the cover is set into a pane with its name
 * under it; artists are round and stand free. Signature has no pane: the cover is the card.
 * [lines] is the room for the name, the same for all cards beside each other. A long press on a
 * song's card opens the song sheet.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ItemCard(item: MusicItem, onClick: () -> Unit, modifier: Modifier = Modifier, lines: Int = 1) {
    val round = item.kind == ItemKind.ARTIST
    val facts = cardFacts(item.subtitle, item.kind)
    val songMenu = LocalSongMenu.current
    val haptics = rememberHaptics()
    val onHold: (() -> Unit)? = item.song?.takeIf { songMenu != null }?.let { song ->
        {
            haptics.hold()
            songMenu?.show(song)
        }
    }
    if (LocalSkin.current == Skin.SIGNATURE) {
        CollectionCard(item.title, facts, item.thumbnail, round, onClick, modifier, lines, onHold)
        return
    }
    val interaction = remember { MutableInteractionSource() }
    val tap = Modifier.combinedClickable(interaction, indication = null, role = Role.Button, onLongClickLabel = "More", onLongClick = onHold, onClick = onClick)
    val inset = if (round) 0.dp else 8.dp
    val artShape = if (round) CircleShape else RoundedCornerShape(16.dp)
    Column(
        horizontalAlignment = if (round) Alignment.CenterHorizontally else Alignment.Start,
        modifier = modifier
            .pressScale(interaction)
            .then(if (round) tap else Modifier.glass(RoundedCornerShape(24.dp), 0.9f).then(tap))
            .padding(inset),
    ) {
        ArtOr(
            thumb(item.thumbnail, 500), sign = signOf(item.kind), signSize = 40.dp,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(artShape).then(if (round) Modifier.litEdge(CircleShape) else Modifier),
        )
        CardWords(item.title, facts, if (round) TextAlign.Center else TextAlign.Start, lines, Modifier.padding(start = 6.dp, end = 6.dp, top = 10.dp, bottom = if (round) 0.dp else 6.dp))
    }
}

/** How high a line of [style] comes out. Large text grows letters by a curve, and the line keeps its share of them. */
@Composable
private fun lineHeight(style: TextStyle): Dp =
    with(LocalDensity.current) { style.fontSize.toDp() * (style.lineHeight.value / style.fontSize.value) }

/** A card's name and facts. The block is as high as the longest name beside it may need. */
@Composable
internal fun CardWords(title: String, facts: String, align: TextAlign, lines: Int, modifier: Modifier = Modifier) {
    val name = DotText.BodyStrong.copy(fontSize = DotType.Lg, lineHeight = 20.sp, textAlign = align)
    val quiet = DotText.Caption.copy(fontSize = DotType.Md, lineHeight = 17.sp, textAlign = align)
    val room = lineHeight(name) * lines + (if (facts.isEmpty()) 0.dp else lineHeight(quiet) + 2.dp)
    Column(modifier.fillMaxWidth().heightIn(min = room)) {
        Text(
            title,
            style = name,
            maxLines = lines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        if (facts.isNotEmpty()) {
            Text(
                facts,
                style = quiet,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            )
        }
    }
}

/** Something didn't load: why, and a button that tries again. */
@Composable
internal fun FailedNote(title: String, message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.fillMaxWidth().glass(cardShape(24.dp)).padding(horizontal = 24.dp, vertical = 26.dp),
    ) {
        Text(title, style = DotText.CardTitle, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(6.dp))
        Text(failureText(message), style = DotText.Body.copy(color = Dot.Text2, lineHeight = 20.sp), textAlign = TextAlign.Center)
        Spacer(Modifier.height(20.dp))
        MainAction("Try again", Icons.Rounded.Refresh, onRetry)
    }
}

/** Nothing here yet: what will be, and maybe a button. */
@Composable
internal fun EmptyNote(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier, button: (@Composable () -> Unit)? = null) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier.fillMaxWidth().padding(horizontal = 32.dp)) {
        Box(Modifier.size(76.dp).glass(CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = Dot.Text, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text(title, style = DotText.CardTitle, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(6.dp))
        Text(text, style = DotText.Body.copy(color = Dot.Text2, lineHeight = 20.sp), textAlign = TextAlign.Center)
        if (button != null) {
            Spacer(Modifier.height(20.dp))
            button()
        }
    }
}

/** A page's description: a few lines of it, and the rest on a tap. */
@Composable
internal fun AboutCard(text: String, modifier: Modifier = Modifier) {
    var open by rememberSaveable(text) { mutableStateOf(false) }
    var longer by remember(text) { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier
            .fillMaxWidth()
            .pressScale(interaction)
            .glass(cardShape(20.dp), 0.8f)
            .clickable(interaction, indication = null, enabled = longer || open, role = Role.Button, onClickLabel = if (open) "Show less" else "Show all") { open = !open }
            .animateContentSize(spring(dampingRatio = 0.9f, stiffness = 300f))
            .padding(18.dp),
    ) {
        Text("About", style = DotText.CardTitle, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(8.dp))
        Text(
            text.trim(),
            style = DotText.Body.copy(color = Dot.Text2, lineHeight = 21.sp),
            maxLines = if (open) Int.MAX_VALUE else 4,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!open) longer = it.hasVisualOverflow },
        )
        if (longer || open) {
            Spacer(Modifier.height(10.dp))
            Text(if (open) "Less" else "More", style = DotText.Label.copy(fontWeight = FontWeight.SemiBold))
        }
    }
}

/** A heading inside a page: as large as Home's in Glass, the quieter one Signature's pages have. */
@Composable
internal fun PageSection(
    title: String,
    modifier: Modifier = Modifier,
    edge: Dp = PageEdge,
    above: Dp = 22.dp,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().padding(start = edge, end = edge - 10.dp, top = above, bottom = 6.dp),
    ) {
        Text(
            title,
            style = if (LocalSkin.current == Skin.SIGNATURE) DotText.CardTitle else DotText.Heading,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(vertical = 8.dp).semantics { heading() },
        )
        if (action != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.heightIn(min = 44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onAction).padding(horizontal = 10.dp),
            ) {
                Text(action, style = DotText.Label.copy(color = Dot.Text2))
            }
        }
    }
}
