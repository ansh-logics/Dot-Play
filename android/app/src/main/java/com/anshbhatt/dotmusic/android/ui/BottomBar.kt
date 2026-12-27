package com.anshbhatt.dotmusic.android.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

enum class Tab { HOME, EXPLORE, TOGETHER, LIBRARY, SEARCH }

private fun Tab.icon(): ImageVector = when (this) {
    Tab.HOME -> Icons.Rounded.Home
    Tab.EXPLORE -> Icons.Rounded.GridView
    Tab.TOGETHER -> Icons.Rounded.Groups
    Tab.LIBRARY -> Icons.Rounded.LibraryMusic
    Tab.SEARCH -> Icons.Rounded.Search
}

private fun Tab.label(): String = when (this) {
    Tab.HOME -> "Home"
    Tab.EXPLORE -> "Explore"
    Tab.TOGETHER -> "Together"
    Tab.LIBRARY -> "Library"
    Tab.SEARCH -> "Search"
}

/** Text and icons in the bar: light on Signature's dark base, whatever the theme. */
internal val barInk: Color @Composable get() = if (LocalOnBase.current) BaseColors.Text else Dot.Text

/** Text and icons on something filled with [barInk]. */
internal val onBarInk: Color @Composable get() = if (LocalOnBase.current) BaseColors.Base else Dot.Black

/** What is on, in the bar: the lighter red, the only one that reads on something this dark. */
internal val barMark: Color
    @Composable get() = when (LocalSkin.current) {
        Skin.SIGNATURE -> if (Dot.isLight) Palettes.counterpart(ThemeState.palette).accent else Dot.Red
        Skin.CASSETTE -> Dot.Red
        else -> Palettes.Glass.accent
    }

/** What the bar's parts are made of: raised from Signature's dark base, or a pane over the page. */
@Composable
internal fun Modifier.barPane(shape: Shape): Modifier =
    if (LocalOnBase.current) clip(shape).background(BaseColors.Raised) else frosted(LocalHazeState.current, shape)

/** The names under the tabs grow with the phone's text size, as far as their circles can follow. */
private val labelScale: Float @Composable get() = LocalDensity.current.fontScale.coerceIn(1f, 1.35f)

private val labelSize: Dp @Composable get() = 11.dp * labelScale

private const val LABEL_LINE = 1.2f

/** The button at the left of the bar: it shows the tab you are on and opens the fan. */
@Composable
fun TabsButton(
    tab: Tab,
    size: Dp,
    onClick: () -> Unit,
    joystick: Modifier,
    modifier: Modifier = Modifier,
) {
    BarCircle(tab.icon(), size, onClick, joystick, modifier.semantics {
        contentDescription = "Tabs"
        stateDescription = tab.label()
    })
}

/** The button at the right of the bar: it opens Search and, lit while that is [on], closes it again. */
@Composable
fun SearchButton(on: Boolean, size: Dp, onClick: () -> Unit, modifier: Modifier = Modifier) {
    BarCircle(Icons.Rounded.Search, size, onClick, Modifier, on = on, modifier = modifier.semantics {
        contentDescription = "Search"
        stateDescription = if (on) "Open" else "Closed"
    })
}

@Composable
private fun BarCircle(
    icon: ImageVector,
    size: Dp,
    onClick: () -> Unit,
    joystick: Modifier,
    modifier: Modifier = Modifier,
    on: Boolean = false,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val ink = barInk
    val lit = animateFloatAsState(if (on) 0.16f else 0f, tween(200), label = "barCircleOn")
    Box(
        modifier = modifier
            .size(size)
            .pressScale(interactionSource)
            .barPane(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            // Inside the click: a slide or a hold it has taken no longer counts as a tap.
            .then(joystick),
        contentAlignment = Alignment.Center,
    ) {
        Spacer(Modifier.fillMaxSize().graphicsLayer { alpha = lit.value }.background(ink))
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(24.dp))
    }
}

/** The tabs side by side with their names, in the place of the mini player while nothing has been played. */
@Composable
fun TabStrip(tab: Tab, onSelect: (Tab) -> Unit, height: Dp, modifier: Modifier = Modifier) {
    // The names get the height that the icon and the edges leave.
    val label = minOf(labelSize, (height - 33.dp) / LABEL_LINE)
    Row(modifier.barPane(CircleShape).padding(4.dp)) {
        FanTabs.forEach { item ->
            val on = item == tab
            val interactionSource = remember { MutableInteractionSource() }
            val ink = barInk
            val lit = animateFloatAsState(if (on) 0.14f else 0f, tween(200), label = "stripTabOn")
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pressScale(interactionSource)
                    .clip(CircleShape)
                    .clickable(interactionSource, LocalIndication.current, role = Role.Tab) { onSelect(item) }
                    .semantics { selected = on },
                contentAlignment = Alignment.Center,
            ) {
                Spacer(Modifier.fillMaxSize().graphicsLayer { alpha = lit.value }.background(ink))
                TabFace(item, if (on) ink else ink.copy(alpha = 0.72f), icon = 22.dp, label)
            }
        }
    }
}

/** A tab's icon with its name below, in letters of the size [label]. */
@Composable
private fun TabFace(tab: Tab, color: Color, icon: Dp, label: Dp) {
    val size = with(LocalDensity.current) { label.toSp() }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Icon(tab.icon(), contentDescription = null, tint = color, modifier = Modifier.size(icon))
        Text(
            text = tab.label(),
            fontFamily = Geist,
            fontWeight = FontWeight.Medium,
            fontSize = size,
            lineHeight = size * LABEL_LINE,
            color = color,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** Tabs shown in the fan (Search has its own circle). */
val FanTabs = listOf(Tab.HOME, Tab.EXPLORE, Tab.TOGETHER, Tab.LIBRARY)

/** Which fan circle a finger offset points at. dx/dy are screen pixels from the circle centre (dy grows downward). */
object FanMath {
    /** Returns 0..3 (0 = straight up, 3 = straight right), or null when too close to the centre or pointing away. */
    fun pick(dx: Float, dy: Float, minDistance: Float): Int? {
        if (kotlin.math.hypot(dx, dy) < minDistance) return null
        val angle = Math.toDegrees(kotlin.math.atan2(-dy.toDouble(), dx.toDouble()))
        if (angle < -25.0 || angle > 115.0) return null
        return kotlin.math.round((90.0 - angle) / 30.0).toInt().coerceIn(0, 3)
    }

    /** How far out circles of size [item], one every 30 degrees, have to sit to keep [gap] between them. */
    fun radius(item: Float, gap: Float): Float = (item + gap) / (2f * kotlin.math.sin(Math.toRadians(15.0)).toFloat())
}

/**
 * Slide out from the tab button, or hold it: [onHoldStart] when that takes hold, [onHover] with the
 * fan index the finger points at (null = none) every time it changes, [onRelease] with the last
 * index when lifted. [onRelease]'s second value is false when the finger never pointed at anything.
 * A plain tap is left to the button's own clickable.
 */
fun Modifier.fanJoystick(
    minDistancePx: Float,
    onHoldStart: () -> Unit,
    onHover: (Int?) -> Unit,
    onRelease: (pick: Int?, pointed: Boolean) -> Unit,
): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var lifted = false
        withTimeoutOrNull(HOLD_MS) {
            val moved = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
            lifted = moved == null
        }
        if (lifted) return@awaitEachGesture
        onHoldStart()
        val centre = Offset(size.width / 2f, size.height / 2f)
        var last: Int? = null
        var pointed = false
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
            if (change == null) {
                onRelease(null, true)
                break
            }
            val at = change.position - centre
            val pick = FanMath.pick(at.x, at.y, minDistancePx)
            if (pick != last) {
                last = pick
                if (pick != null) pointed = true
                onHover(pick)
            }
            val up = change.changedToUpIgnoreConsumed()
            change.consume()
            if (up) {
                onRelease(last, pointed)
                break
            }
        }
    }
}

/** A hold that opens the fan: shorter than a long press, longer than a tap. */
private const val HOLD_MS = 260L

/**
 * The arc of tabs that opens from the button at the left of the bar ([origin]), each with its name.
 * The filled one is where you are, or the one the finger points at.
 */
@Composable
fun TabFan(
    open: Boolean,
    current: Tab,
    hovered: Tab?,
    origin: Spot,
    onSelect: (Tab) -> Unit,
    onClose: () -> Unit,
) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(open) {
        progress.animateTo(
            targetValue = if (open) 1f else 0f,
            animationSpec = if (open) spring(dampingRatio = 0.66f, stiffness = 520f) else tween(150),
        )
    }
    val visible by remember { derivedStateOf { open || progress.value > 0.001f } }
    if (!visible) return
    val button = remember { origin.rect() } ?: return
    val size = with(LocalDensity.current) { button.width.toDp() }
    val item = (size + 12.dp) * labelScale
    val radius = FanMath.radius(item.value, gap = 9f).dp

    Box(Modifier.fillMaxSize()) {
        // Scrim: dims the page and closes the fan on tap.
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }
                .background(Color.Black.copy(alpha = 0.5f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClose,
                ),
        )
        FanTabs.forEachIndexed { i, tab ->
            // 90° (straight up) down to 0° (to the right), one circle every 30°.
            val angle = Math.toRadians(90.0 - i * 30.0)
            val dx = radius * kotlin.math.cos(angle).toFloat()
            val dy = radius * kotlin.math.sin(angle).toFloat()
            FanItem(
                tab = tab,
                marked = tab == (hovered ?: current),
                raised = tab == hovered,
                size = item,
                onClick = { onSelect(tab) },
                modifier = Modifier
                    .layout { measurable, constraints ->
                        // The arc starts at the button, or as near to it as the whole of it fits on the screen.
                        val circle = measurable.measure(Constraints())
                        val half = circle.width / 2f
                        val margin = half + 4.dp.toPx()
                        val x = button.center.x.coerceAtLeast(margin)
                        val y = button.center.y.coerceAtMost(constraints.maxHeight - margin)
                        layout(circle.width, circle.height) { circle.place((x - half).roundToInt(), (y - half).roundToInt()) }
                    }
                    .graphicsLayer {
                        val p = ((progress.value - i * 0.06f) / 0.82f).coerceAtLeast(0f)
                        translationX = dx.toPx() * p
                        translationY = -dy.toPx() * p
                        val s = 0.4f + 0.6f * p.coerceAtMost(1.1f)
                        scaleX = s
                        scaleY = s
                        alpha = (p * 1.6f).coerceIn(0f, 1f)
                    },
            )
        }
        // The close button lies exactly over the button the fan came from.
        val closeSource = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .offset { IntOffset(button.left.roundToInt(), button.top.roundToInt()) }
                .size(size)
                .pressScale(closeSource)
                .graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }
                .fanPane(CircleShape)
                .clickable(closeSource, indication = null, role = Role.Button, onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Close",
                tint = barInk,
                modifier = Modifier
                    .size(24.dp)
                    .graphicsLayer { rotationZ = (1f - progress.value.coerceIn(0f, 1f)) * -90f },
            )
        }
    }
}

/**
 * The fan flies over page and bar alike. A blur that follows it would cost too much and without
 * one text shows through, so its glass is dark, with a little of the cover's light in it.
 */
@Composable
private fun Modifier.fanPane(shape: Shape): Modifier = when {
    LocalOnBase.current -> clip(shape).background(BaseColors.Raised)
    LocalSkin.current.solid -> frosted(null, shape)
    else -> {
        val light = LocalGlassLight.current
        clip(shape).drawBehind { drawRect(lerp(Color(0xFF141417), light.value, 0.12f)) }.glassPane(shape, 0.8f)
    }
}

@Composable
private fun FanItem(tab: Tab, marked: Boolean, raised: Boolean, size: Dp, onClick: () -> Unit, modifier: Modifier) {
    val interactionSource = remember { MutableInteractionSource() }
    val ink = barInk
    val fill = animateFloatAsState(if (marked) 1f else 0f, tween(150), label = "fanFill")
    val face by animateColorAsState(if (marked) onBarInk else ink, tween(150), label = "fanFace")
    val lift = animateFloatAsState(if (raised) 1.14f else 1f, spring(dampingRatio = 0.6f, stiffness = 800f), label = "fanLift")
    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = lift.value
                scaleY = lift.value
            }
            .pressScale(interactionSource)
            .fanPane(CircleShape)
            .clickable(interactionSource, LocalIndication.current, role = Role.Tab, onClick = onClick)
            .semantics { selected = marked },
        contentAlignment = Alignment.Center,
    ) {
        Spacer(Modifier.fillMaxSize().graphicsLayer { alpha = fill.value }.background(ink))
        TabFace(tab, face, icon = 24.dp, labelSize)
    }
}
