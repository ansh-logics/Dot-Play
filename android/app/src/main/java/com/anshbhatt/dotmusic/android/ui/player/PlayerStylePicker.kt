package com.anshbhatt.dotmusic.android.ui.player

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.anshbhatt.dotmusic.android.ui.Dot
import com.anshbhatt.dotmusic.android.ui.DotSwitch
import com.anshbhatt.dotmusic.android.ui.DotText
import com.anshbhatt.dotmusic.android.ui.DotType
import com.anshbhatt.dotmusic.android.ui.Geist
import com.anshbhatt.dotmusic.android.ui.RowWords
import com.anshbhatt.dotmusic.android.ui.SquircleShape
import com.anshbhatt.dotmusic.android.ui.pressScale
import com.anshbhatt.dotmusic.android.ui.rememberHaptics
import kotlin.math.absoluteValue
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Title and the designs, for the More sheet: in rows of four from edge to edge, or all in one row where it is wide. */
@Composable
fun PlayerStyleRow(selected: PlayerStyle, onPick: (PlayerStyle) -> Unit, modifier: Modifier = Modifier, title: Boolean = true) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (title) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Player design", style = DotText.BodyStrong.copy(fontSize = DotType.Lg), modifier = Modifier.weight(1f))
                Text(selected.label, style = DotText.Caption)
            }
        }
        BoxWithConstraints {
            val each = if (maxWidth < 560.dp) (PlayerStyle.entries.size + 1) / 2 else PlayerStyle.entries.size
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                PlayerStyle.entries.chunked(each).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { style -> PlayerStyleThumb(style, selected == style, { onPick(style) }, Modifier.weight(1f)) }
                        repeat(each - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/** For the designs that can show the line being sung in the title's place: whether they do. */
@Composable
fun PlayerWordsSwitch(modifier: Modifier = Modifier) {
    val on by PlayerStylePref.words.collectAsState()
    val haptics = rememberHaptics()
    val change: (Boolean) -> Unit = {
        haptics.tick()
        PlayerStylePref.setWords(it)
    }
    Row(
        modifier = modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowWords(WordsSwitch.TITLE, WordsSwitch.ABOUT, Modifier.weight(1f))
        Spacer(Modifier.width(14.dp))
        DotSwitch(on, change, Modifier.clearAndSetSemantics { })
    }
}

/** What that switch is called, here and in Settings. */
object WordsSwitch {
    const val TITLE = "Lyrics on the player"
    const val ABOUT = "The line being sung takes the title's place."
}

/** One design as a small drawing. */
@Composable
fun PlayerStyleThumb(style: PlayerStyle, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberHaptics()
    val interaction = remember { MutableInteractionSource() }
    val ring by animateColorAsState(if (selected) Dot.Text else Dot.Text.copy(alpha = 0.10f), tween(180), label = "styleRing")
    val ink = Dot.Text
    val accent = Dot.Red
    val shape = SquircleShape(16.dp)
    Column(
        modifier = modifier
            .semantics(mergeDescendants = true) {
                contentDescription = "${style.label} player"
                role = Role.RadioButton
                this.selected = selected
            }
            .pressScale(interaction)
            .clickable(interactionSource = interaction, indication = null) {
                if (!selected) haptics.confirm()
                onClick()
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.62f)
                .clip(shape)
                .background(ink.copy(alpha = 0.06f))
                .border(if (selected) 2.dp else 1.dp, ring, shape),
        ) { sketch(style, ink, accent) }
        Text(
            text = style.label,
            fontFamily = Geist,
            fontSize = DotType.Xs,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) Dot.Text else Dot.Text.copy(alpha = 0.75f),
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** The designs, drawn with the same curves the real ones use. */
private fun DrawScope.sketch(style: PlayerStyle, ink: Color, accent: Color) {
    val w = size.width
    val h = size.height
    val art = ink.copy(alpha = 0.42f)
    val soft = ink.copy(alpha = 0.18f)
    val pad = w * 0.09f
    val line = Stroke(w * 0.045f, cap = StrokeCap.Round)
    fun bar(y: Float, from: Float, to: Float, color: Color = soft, thick: Float = w * 0.05f) =
        drawRoundRect(color, Offset(w * from, y - thick / 2f), Size(w * (to - from), thick), CornerRadius(thick / 2f))
    when (style) {
        PlayerStyle.CARDS -> {
            val r = CornerRadius(w * 0.12f)
            drawRoundRect(art, Offset(pad, pad), Size(w - 2 * pad, h * 0.52f), r)
            drawRoundRect(soft, Offset(pad, pad + h * 0.55f), Size(w - 2 * pad, h * 0.21f), r)
            drawRoundRect(soft, Offset(pad, pad + h * 0.79f), Size(w - 2 * pad, h * 0.09f), CornerRadius(w * 0.08f))
            bar(pad + h * 0.625f, 0.2f, 0.8f)
            bar(pad + h * 0.625f, 0.2f, 0.46f, accent)
            drawCircle(ink, w * 0.065f, Offset(w / 2f, pad + h * 0.70f))
        }
        PlayerStyle.SCURVE -> {
            // One long line down the whole screen: the cover on one side, and play, the song and its words on the other.
            val u = w / 162f
            val c = FlowCurve(
                Turns.of(
                    ys = floatArrayOf(0.17f * h / u, 0.42f * h / u, 0.65f * h / u, 1.02f * h / u),
                    xs = floatArrayOf(163f, 84f, 138f, 0f),
                    first = 36f,
                ),
                start = 146f,
                foot = h / u - 9f,
            )
            fun Path.round(i: Int, from: Float, to: Float) =
                arcTo(Rect(Offset(c.x[i], c.y[i]) * u, c.r[i] * u), Math.toDegrees(from.toDouble()).toFloat(), Math.toDegrees((to - from).toDouble()).toFloat(), false)
            clipRect {
                drawPath(Path().apply { moveTo(0f, 0f); lineTo(w, 0f); for (i in 0..3) round(i, c.edgeFrom(i), c.edgeTo(i)); lineTo(0f, h); close() }, art)
            }
            fun rail(from: Float, to: Float, color: Color) = drawPath(
                Path().apply {
                    val n = 40
                    for (k in 0..n) (c.pointAt(from + (to - from) * k / n) * u).let { if (k == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) }
                },
                color,
                style = line,
            )
            rail(0f, 1f, soft)
            rail(0f, 0.42f, accent)
            drawCircle(ink, w * 0.105f, Offset(w * 0.81f, h * 0.42f))
            bar(h * 0.80f, 0.50f, 0.92f, art, w * 0.08f)
            bar(h * 0.89f, 0.44f, 0.76f)
        }
        PlayerStyle.ORBIT -> {
            // The cover bends round the buttons in the ring's opening.
            val c = Offset(w / 2f, h * 0.36f)
            val ring = w * 0.38f
            val play = Offset(0f, ring * 0.90f)
            val next = RingGauge.pointAt(0.415f, ring * 0.90f)
            val cover = bentCircle(
                radius = w * 0.305f,
                buttons = listOf(Bite(next.x, next.y, w * 0.08f), Bite(play.x, play.y, w * 0.118f), Bite(-next.x, next.y, w * 0.08f)),
                shoulder = w * 0.04f,
                between = w * 0.015f,
            )
            drawPath(cover.toPath(1f, c.x, c.y), art)
            val box = c - Offset(ring, ring)
            drawArc(soft, 142f, 256f, false, box, Size(ring * 2, ring * 2), style = line)
            drawArc(accent, 142f, 110f, false, box, Size(ring * 2, ring * 2), style = line)
            drawCircle(ink, w * 0.088f, c + play)
            for (side in listOf(-1f, 1f)) drawCircle(art, w * 0.052f, Offset(c.x + side * next.x, c.y + next.y))
            bar(h * 0.76f, 0.24f, 0.76f, art, w * 0.08f)
            bar(h * 0.86f, 0.34f, 0.66f)
        }
        PlayerStyle.WAVE -> {
            // The crest is one arc over previous, play and next.
            val cut = sampleCurve(
                listOf(Cubic(0f, 0.55f, 0.08f, 0.60f, 0.14f, 0.62f, 0.22f, 0.62f), Cubic(0.22f, 0.62f, 0.5f, 0.62f, 0.7f, 0.56f, 1f, 0.56f)),
                w, h, steps = 24,
            ).bentAround(listOf(Bite(w * 0.64f, h * 0.68f, w * 0.38f)), fillet = w * 0.2f)
            drawPath(Path().apply { moveTo(w, 0f); lineTo(0f, 0f); cut.addTo(this, connect = true); close() }, art)
            val rail = cut.parallel(-w * 0.08f).only { x, _ -> x in w * 0.10f..w * 0.90f }
            drawPath(Path().also { rail.addTo(it) }, soft, style = line)
            drawPath(Path().also { rail.addTo(it, 0.40f) }, accent, style = line)
            val play = Offset(w * 0.64f, h * 0.615f)
            drawCircle(ink, w * 0.105f, play)
            for (side in listOf(-1f, 1f)) drawCircle(art, w * 0.06f, Offset(play.x + side * w * 0.22f, play.y + w * 0.075f))
            bar(h * 0.79f, 0.12f, 0.62f, art, w * 0.08f)
            bar(h * 0.89f, 0.12f, 0.42f)
        }
        PlayerStyle.STACK -> {
            // The pile of the real one, off the top and both sides, and the notch that holds the buttons.
            val card = Rect(-w * 0.09f, -w * 0.09f, w * 0.79f, h * 0.60f)
            val foot = card.bottomCenter
            fun lying(place: Float, grow: Float = 0f) = Path().apply {
                addRoundRect(RoundRect(card.inflate(grow), CornerRadius(w * 0.09f + grow)))
                transform(
                    Matrix().apply {
                        translate(foot.x + Pile.Big.shift(place) * card.width, foot.y - Pile.Big.lift(place) * card.width)
                        rotateZ(Pile.Big.angle(place))
                        translate(-foot.x, -foot.y)
                    },
                )
            }
            clipPath(lying(0f, w * 0.02f), ClipOp.Difference) {
                clipPath(lying(1.5f, w * 0.02f), ClipOp.Difference) { drawPath(lying(3f), ink.copy(alpha = 0.16f)) }
                drawPath(lying(1.5f), ink.copy(alpha = 0.27f))
            }
            val top = CornerRadius(w * 0.07f)
            val notch = Path().apply { addRoundRect(RoundRect(w * 0.31f, foot.y - w * 0.18f, w * 0.65f, foot.y + w * 0.1f, top, top)) }
            drawPath(Path.combine(PathOperation.Difference, lying(0f), notch), art)
            drawCircle(ink, w * 0.066f, Offset(w * 0.48f, foot.y - w * 0.085f))
            bar(h * 0.70f, 0.12f, 0.62f, art, w * 0.08f)
            bar(h * 0.79f, 0.12f, 0.42f)
            bar(h * 0.89f, 0.12f, 0.88f)
            bar(h * 0.89f, 0.12f, 0.48f, accent)
        }
        PlayerStyle.LOOP -> {
            // The line's one turn round play, and the cover cut to it.
            val loop = w * 0.17f
            val shape = LoopShape(w, h * 0.68f, loop, hole = loop + w * 0.085f, bend = w * 0.06f, play = w * 0.1f, dp = 1f, side = w * 0.11f)
            drawPath(shape.above(), art)
            drawPath(Path().also { shape.line.addTo(it) }, soft, style = line)
            drawPath(Path().also { shape.line.addTo(it, 0.48f) }, accent, style = line)
            drawCircle(ink, w * 0.1f, Offset(w / 2f, shape.y - loop))
            bar(h * 0.79f, 0.12f, 0.62f, art, w * 0.08f)
            bar(h * 0.89f, 0.12f, 0.42f)
        }
        PlayerStyle.HORIZON -> {
            val planet = Planet(w, play = w * 0.1f, step = w * 0.11f, sky = w * 0.06f, side = w * 0.1f, gap = w * 0.085f)
            val shape = HorizonShape(planet, h * 0.44f, dp = 1f)
            clipPath(shape.below(h), ClipOp.Difference) { drawRect(art, size = Size(w, shape.top + planet.sides)) }
            drawPath(Path().also { shape.line.addTo(it) }, soft, style = line)
            drawPath(Path().also { shape.line.addTo(it, 0.40f) }, accent, style = line)
            drawCircle(ink, planet.play, Offset(w / 2f, shape.top + planet.playY))
            for (side in listOf(-1f, 1f)) drawCircle(art, planet.step / 2f, Offset(w / 2f + side * w * 0.22f, shape.top + planet.playY + w * 0.02f))
            bar(h * 0.80f, 0.20f, 0.80f, art, w * 0.08f)
            bar(h * 0.89f, 0.32f, 0.68f)
        }
        PlayerStyle.DOTS -> {
            // The cover whole at the top, then in smaller and smaller dots; the last row is the song.
            val step = w / 7f
            val top = h * 0.27f
            val print = Path().apply { addRect(Rect(0f, 0f, w, top)) }
            for ((row, share) in listOf(0.60f, 0.52f, 0.40f, 0.27f, 0.14f).withIndex()) {
                for (i in -1..7) {
                    val x = (i + 0.5f + (if (row % 2 == 1) 0.5f else 0f)) * step
                    print.addOval(Rect(Offset(x, top + row * step * 0.866f), step * share))
                }
            }
            drawPath(print, art)
            val y = h * 0.665f
            for (i in 0..6) if (i != 3) drawCircle(if (i < 3) accent else soft, w * (if (i < 3) 0.032f else 0.028f), Offset(w * (0.12f + 0.76f * i / 6f), y))
            drawCircle(accent, w * 0.055f, Offset(w * 0.5f, y))
            bar(h * 0.78f, 0.12f, 0.62f, art, w * 0.08f)
            bar(h * 0.88f, 0.12f, 0.42f)
        }
        PlayerStyle.DRIFT -> {
            // The cover is all of the screen and goes on beside it; the rest stands on it.
            drawRect(art)
            drawCircle(soft, w * 0.42f, Offset(w * 0.98f, h * 0.27f))
            drawCircle(soft, w * 0.17f, Offset(w * 0.12f, h * 0.40f))
            fun rail(to: Float, color: Color) = drawPath(
                Path().apply {
                    for (i in 0..24) {
                        val x = 0.12f + (to - 0.12f) * i / 24f
                        val y = h * 0.735f + w * 0.018f * sin(x * 8.2f + 0.6f)
                        if (i == 0) moveTo(w * x, y) else lineTo(w * x, y)
                    }
                },
                color,
                style = line,
            )
            bar(h * 0.60f, 0.12f, 0.66f, ink, w * 0.08f)
            bar(h * 0.665f, 0.12f, 0.42f, ink.copy(alpha = 0.6f))
            rail(0.88f, ink.copy(alpha = 0.35f))
            rail(0.50f, accent)
            drawCircle(ink, w * 0.1f, Offset(w / 2f, h * 0.87f))
            for (side in listOf(-1f, 1f)) drawCircle(ink.copy(alpha = 0.6f), w * 0.045f, Offset(w / 2f + side * w * 0.24f, h * 0.87f))
        }
    }
}

/**
 * The player steps back into a row of its own designs, all of them playing. Swipe through and
 * tap one to use it. Opened by holding the cover. [onPick] comes as the chosen design starts to
 * grow back over the screen, so the player behind it can change unseen; [onDismiss] once it is there.
 */
@Composable
fun PlayerStylePicker(ui: PlayerUi, selected: PlayerStyle, onPick: (PlayerStyle) -> Unit, onDismiss: () -> Unit) {
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val pager = rememberPagerState(initialPage = selected.ordinal) { PlayerStyle.entries.size }
    // 0 = the design fills the screen, 1 = the row of cards.
    val open = remember { Animatable(0f) }
    LaunchedEffect(Unit) { open.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 320f)) }
    var leaving by remember { mutableStateOf(false) }
    fun leave(pick: PlayerStyle?) {
        if (leaving) return
        leaving = true
        if (pick != null) {
            haptics.confirm()
            onPick(pick)
        }
        scope.launch {
            // Closed without a choice: the design in use comes back first, then it grows.
            if (pick == null && pager.currentPage != selected.ordinal) pager.animateScrollToPage(selected.ordinal)
            val changed = launch { delay(STYLE_FADE_MS + 40L) }
            open.animateTo(0f, spring(dampingRatio = 1f, stiffness = 420f))
            changed.join()
            onDismiss()
        }
    }
    val pageColor = Dot.Black
    BackHandler { leave(null) }
    LaunchedEffect(pager) {
        var first = true
        snapshotFlow { pager.currentPage }.collect {
            if (!first) haptics.tick()
            first = false
        }
    }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            // Lies over the player, so nothing below gets a touch while the row is open.
            .pointerInput(Unit) { }
            .drawBehind { drawRect(pageColor, alpha = open.value.coerceIn(0f, 1f)) },
    ) {
        // The row lies between the title above it and the name and button below it.
        val bars = WindowInsets.safeDrawing.asPaddingValues()
        val words = with(LocalDensity.current) { (NameSize * 1.2f).toDp() + (LineSize * 1.35f).toDp() }
        val head = bars.calculateTopPadding() + 58.dp
        val foot = bars.calculateBottomPadding() + words + 98.dp
        val room = maxHeight - head - foot
        val scale = if (landscape) 0.60f else (room / maxHeight).coerceIn(0.36f, 0.66f)
        val cardW = maxWidth * scale
        val cardH = maxHeight * scale
        val side = (maxWidth - cardW) / 2
        val cardTop = if (landscape) (maxHeight - cardH) * 0.42f else head + ((room - cardH) * 0.45f).coerceAtLeast(0.dp)
        // Follows the corners of the cards inside it.
        val corner = 27.dp
        HorizontalPager(
            state = pager,
            pageSize = PageSize.Fixed(cardW),
            contentPadding = PaddingValues(horizontal = side),
            pageSpacing = 18.dp,
            beyondViewportPageCount = 1,
            modifier = Modifier
                .padding(top = cardTop)
                .height(cardH)
                .fillMaxWidth()
                .graphicsLayer {
                    // At 0 the middle card covers the screen exactly, so it takes over from the real player unseen.
                    val s = 1f / scale + (1f - 1f / scale) * open.value
                    scaleX = s
                    scaleY = s
                    transformOrigin = TransformOrigin.Center
                    val shift = (maxHeight - cardH).toPx() / 2f - cardTop.toPx()
                    translationY = shift * (1f - open.value)
                    clip = false
                },
        ) { page ->
            val style = PlayerStyle.entries[page]
            Box(
                Modifier
                    .size(cardW, cardH)
                    .graphicsLayer {
                        val away = ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)
                        val s = 1f - 0.06f * away
                        scaleX = s
                        scaleY = s
                        alpha = if (away < 0.5f) 1f else (open.value * 1.2f).coerceIn(0f, 1f)
                    }
                    .semantics(mergeDescendants = true) {
                        contentDescription = "${style.label}. ${style.line}"
                        role = Role.Button
                    }
                    .clip(SquircleShape(corner))
                    .border(1.dp, Dot.Text.copy(alpha = 0.14f), SquircleShape(corner)),
            ) {
                MiniaturePlayer(ui, style, landscape, live = page == pager.currentPage)
                // The miniature is a picture: a tap anywhere on it picks it.
                Box(
                    Modifier
                        .fillMaxSize()
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            if (page == pager.currentPage) {
                                leave(style)
                            } else {
                                scope.launch { pager.animateScrollToPage(page) }
                            }
                        },
                )
            }
        }

        val chrome = Modifier.graphicsLayer { alpha = ((open.value - 0.4f) / 0.6f).coerceIn(0f, 1f) }
        Box(chrome.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Player design", style = DotText.BodyStrong.copy(fontSize = DotType.Xl), modifier = Modifier.weight(1f))
                RoundIcon("Close") { leave(null) }
            }
            if (!landscape) {
                val style = PlayerStyle.entries[pager.currentPage]
                Column(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(style.label, fontFamily = Geist, fontSize = NameSize, lineHeight = NameSize * 1.2f, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.03).em, color = Dot.Text)
                    Text(style.line, fontFamily = Geist, fontSize = LineSize, lineHeight = LineSize * 1.35f, color = Dot.Text.copy(alpha = 0.75f), textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                    UseButton(inUse = style == selected) { leave(style) }
                }
            }
        }
    }
}

@Composable
private fun RoundIcon(label: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .semantics { contentDescription = label; role = Role.Button }
            .size(44.dp)
            .pressScale(interaction)
            .clip(CircleShape)
            .background(Dot.Text.copy(alpha = 0.10f))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.Close, contentDescription = null, tint = Dot.Text, modifier = Modifier.size(22.dp)) }
}

@Composable
private fun UseButton(inUse: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .semantics(mergeDescendants = true) { role = Role.Button }
            .pressScale(interaction)
            .height(52.dp)
            .clip(CircleShape)
            .background(if (inUse) Dot.Text.copy(alpha = 0.10f) else Dot.Text)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 30.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ink = if (inUse) Dot.Text else Dot.Black
        if (inUse) {
            Icon(Icons.Rounded.Check, contentDescription = null, tint = ink, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(if (inUse) "In use" else "Use this design", fontFamily = Geist, fontSize = DotType.Xl, fontWeight = FontWeight.SemiBold, color = ink)
    }
}

private val NameSize = 28.sp
private val LineSize = DotType.Lg

/** The whole player in small: laid out at full size and drawn scaled down. */
@Composable
private fun MiniaturePlayer(ui: PlayerUi, style: PlayerStyle, landscape: Boolean, live: Boolean) {
    val screen = LocalConfiguration.current
    val density = LocalDensity.current
    val still = remember { mutableStateOf(ui.position.value) }
    val shown = if (live) ui else ui.copy(position = still, isPlaying = false)
    BoxWithConstraints(Modifier.fillMaxSize().clearAndSetSemantics { }) {
        val fullW: Dp = screen.screenWidthDp.dp
        val w = with(density) { maxWidth.toPx() }
        val s = w / with(density) { fullW.toPx() }
        Layout(content = {
            Box {
                PlayerBackground(shown.song.thumbnail)
                CompositionLocalProvider(LocalPlayerPreview provides true) {
                    DotPlayer(shown, NoActions, style, landscape, Modifier.fillMaxSize())
                }
            }
        }) { measurables, c ->
            val p = measurables.first().measure(Constraints.fixed((c.maxWidth / s).toInt(), (c.maxHeight / s).toInt()))
            layout(c.maxWidth, c.maxHeight) {
                p.placeWithLayer(0, 0) {
                    scaleX = s
                    scaleY = s
                    transformOrigin = TransformOrigin(0f, 0f)
                }
            }
        }
    }
}

private val NoActions = PlayerActions()
