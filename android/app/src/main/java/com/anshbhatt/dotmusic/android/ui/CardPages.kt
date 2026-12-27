package com.anshbhatt.dotmusic.android.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * Pages made of cards: Settings, Listen Together and the remote for the computer. Back and the
 * title stay at the top; under them lie groups of rows and choices.
 */

/** The title beside Back: on one line where it can be. */
private val BarTitleLook = TitleLook(FontWeight.SemiBold, smallest = 20f, largest = 30f, enough = 22f, lines = { listOf(1, 2) })

/** How far a card's words keep from its sides. */
internal val CardEdge = 18.dp

@Composable
internal fun CardPageBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = TabEdge, vertical = 8.dp),
    ) {
        SideAction(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack, size = 48.dp)
        Spacer(Modifier.width(14.dp))
        BigTitle(title, BarTitleLook, Modifier.weight(1f))
        actions()
    }
}

/** What a group is about. It starts where the words inside the cards do. */
@Composable
internal fun GroupLabel(text: String, above: Dp = 28.dp) {
    Text(
        text,
        style = DotText.Label.copy(color = Dot.Text2, fontWeight = FontWeight.SemiBold),
        modifier = Modifier.padding(start = TabEdge + CardEdge, end = TabEdge + CardEdge, top = above, bottom = 10.dp).semantics { heading() },
    )
}

@Composable
internal fun CardGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.padding(horizontal = TabEdge).fillMaxWidth().pageCard(cardShape(24.dp)), content = content)
}

/** The line between two rows of a card. */
@Composable
internal fun RowLine() = DotHairline(Modifier.padding(horizontal = CardEdge))

/** What something is called, and a line about it. */
@Composable
internal fun RowWords(title: String, about: String?, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(title, style = DotText.BodyStrong.copy(fontSize = DotType.Lg, lineHeight = 20.sp))
        if (about != null) {
            Spacer(Modifier.height(3.dp))
            Text(about, style = DotText.Caption.copy(fontSize = DotType.Md, lineHeight = 18.sp))
        }
    }
}

/** A line in a card. With [onClick] the whole of it is one button. */
@Composable
internal fun CardRow(
    title: String,
    modifier: Modifier = Modifier,
    about: String? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 60.dp)
            .padding(horizontal = CardEdge, vertical = 12.dp),
    ) {
        RowWords(title, about, Modifier.weight(1f))
        if (trailing != null) {
            Spacer(Modifier.width(14.dp))
            trailing()
        }
    }
}

/** Something that is on or off. The whole line is the switch. */
@Composable
internal fun SwitchRow(title: String, about: String?, on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberHaptics()
    val change: (Boolean) -> Unit = {
        haptics.tick()
        onChange(it)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .toggleable(on, role = Role.Switch, onValueChange = change)
            .heightIn(min = 60.dp)
            .padding(horizontal = CardEdge, vertical = 12.dp),
    ) {
        RowWords(title, about, Modifier.weight(1f))
        Spacer(Modifier.width(14.dp))
        DotSwitch(on, change, Modifier.clearAndSetSemantics { })
    }
}

/** A question with a few answers under it. */
@Composable
internal fun ChoiceRow(
    title: String,
    about: String?,
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    colours: List<Pair<Color, Color>>? = null,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = CardEdge, vertical = 16.dp)) {
        RowWords(title, about)
        Spacer(Modifier.height(12.dp))
        Choices(options, selected, onSelect, colours = colours)
    }
}

/** Whether [count] answers fit beside each other in [room], each as wide as the [widest] of them. */
internal fun besideEachOther(count: Int, widest: Float, room: Float): Boolean = widest * count <= room

/**
 * A few answers beside each other; a filled pill slides to the one that is picked. Where large
 * text leaves no room for that, each gets a pill of its own on as many lines as it takes, so none
 * is ever cut. [colours] puts a small two-coloured dot before each.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Choices(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    colours: List<Pair<Color, Color>>? = null,
) {
    val haptics = rememberHaptics()
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = TextStyle(fontFamily = Geist, fontSize = DotType.Base, fontWeight = FontWeight.SemiBold)
    val pick: (Int) -> Unit = {
        if (it != selected) haptics.tick()
        onSelect(it)
    }
    BoxWithConstraints(modifier.fillMaxWidth().selectableGroup()) {
        val widest = remember(options, density) { options.maxOf { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width } }
        val needed = with(density) { widest + (if (colours == null) 16.dp else 38.dp).toPx() }
        val room = with(density) { maxWidth.toPx() - 8.dp.toPx() }
        if (besideEachOther(options.size, needed, room)) {
            val at = animateFloatAsState(selected.toFloat(), spring(dampingRatio = 0.8f, stiffness = 500f), label = "choice")
            val fill = Dot.Text
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(CircleShape)
                    .background(Dot.Text.copy(alpha = 0.08f))
                    .drawBehind {
                        val edge = 4.dp.toPx()
                        val each = (size.width - 2 * edge) / options.size
                        val pill = Size(each, size.height - 2 * edge)
                        drawRoundRect(fill, Offset(edge + each * at.value, edge), pill, CornerRadius(pill.height / 2f))
                    }
                    .padding(4.dp),
            ) {
                options.forEachIndexed { i, option ->
                    Choice(option, i == selected, { pick(i) }, style, colours?.get(i), Modifier.weight(1f).fillMaxHeight())
                }
            }
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEachIndexed { i, option ->
                    val fill by animateColorAsState(if (i == selected) Dot.Text else Dot.Text.copy(alpha = 0.08f), tween(200), label = "choiceFill")
                    Choice(
                        option, i == selected, { pick(i) }, style, colours?.get(i),
                        Modifier.clip(CircleShape).background(fill).heightIn(min = 48.dp).padding(horizontal = 18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun Choice(text: String, on: Boolean, onClick: () -> Unit, style: TextStyle, colours: Pair<Color, Color>?, modifier: Modifier) {
    val ink by animateColorAsState(if (on) Dot.Black else Dot.Text2, tween(200), label = "choiceInk")
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.selectable(on, remember { MutableInteractionSource() }, indication = null, role = Role.RadioButton, onClick = onClick).then(modifier),
    ) {
        if (colours != null) {
            TwoColours(colours, ink)
            Spacer(Modifier.width(7.dp))
        }
        Text(text, style = style.copy(color = ink), maxLines = 1, softWrap = false)
    }
}

/** A dot, half in one colour and half in the other, with a thin edge so it shows on both. */
@Composable
private fun TwoColours(colours: Pair<Color, Color>, edge: Color) {
    Spacer(
        Modifier.size(15.dp).drawBehind {
            drawCircle(edge)
            val inset = 1.dp.toPx()
            val disc = Size(size.width - 2 * inset, size.height - 2 * inset)
            drawArc(colours.first, 135f, 180f, useCenter = true, Offset(inset, inset), disc)
            drawArc(colours.second, 315f, 180f, useCenter = true, Offset(inset, inset), disc)
        },
    )
}

/** The main button and a smaller one beside it, or below it where large text leaves no room. */
@Composable
internal fun ActionPair(main: @Composable () -> Unit, side: @Composable () -> Unit, modifier: Modifier = Modifier) {
    Layout(contents = listOf(main, side), modifier = modifier.fillMaxWidth()) { (mains, sides), constraints ->
        val gap = 10.dp.roundToPx()
        val full = constraints.maxWidth
        val sideWidth = sides.first().maxIntrinsicWidth(Constraints.Infinity)
        val beside = mains.first().maxIntrinsicWidth(Constraints.Infinity) + gap + sideWidth <= full
        val a = mains.first().measure(Constraints(minWidth = if (beside) full - gap - sideWidth else full, maxWidth = if (beside) full - gap - sideWidth else full))
        val b = sides.first().measure(Constraints(minWidth = if (beside) sideWidth else full, maxWidth = if (beside) sideWidth else full))
        layout(full, if (beside) maxOf(a.height, b.height) else a.height + gap + b.height) {
            a.place(0, 0)
            if (beside) b.place(full - b.width, 0) else b.place(0, a.height + gap)
        }
    }
}

/** What went wrong, above what to try next. */
@Composable
internal fun ErrorNote(text: String, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().pageCard(cardShape(20.dp)).padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = Dot.Red, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Text(text, style = DotText.Body.copy(lineHeight = 20.sp))
    }
}

/** Waiting for the other side to answer. */
@Composable
internal fun Waiting(message: String) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxSize().padding(start = 32.dp, end = 32.dp, bottom = barRoom(150.dp)),
    ) {
        DotLoader(size = 36.dp)
        Spacer(Modifier.height(22.dp))
        Text(
            message,
            style = DotText.CardTitle.copy(textAlign = TextAlign.Center),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/** "or do it this way", between two ways of doing something. */
@Composable
internal fun OrLine(text: String, modifier: Modifier = Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.fillMaxWidth()) {
        DotHairline(Modifier.weight(1f))
        Text(text, style = DotText.Label.copy(color = Dot.Text2), modifier = Modifier.padding(horizontal = 14.dp))
        DotHairline(Modifier.weight(1f))
    }
}

/** An icon in a round pane, the size of a person's or a song's picture. */
@Composable
internal fun Disc(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.clip(CircleShape).background(Dot.Text.copy(alpha = 0.10f)), contentAlignment = Alignment.Center) { content() }
}
