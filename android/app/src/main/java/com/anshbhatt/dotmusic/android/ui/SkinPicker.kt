package com.anshbhatt.dotmusic.android.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anshbhatt.dotmusic.android.ui.player.PlayerStyle
import com.anshbhatt.dotmusic.android.ui.player.PlayerStyleThumb
import com.anshbhatt.dotmusic.android.ui.pod.PodBody
import com.anshbhatt.dotmusic.android.ui.pod.PodPrefs

/** A skin in a few words. */
internal val Skin.about: String
    get() = when (this) {
        Skin.SIGNATURE -> "Calm, solid colours and big covers."
        Skin.GLASS -> "The song's cover, blurred, behind everything."
        Skin.PLAIN -> "Black, flat and simple."
        Skin.CASSETTE -> "Your music on a tape."
        Skin.POD -> "A click wheel and a small screen."
    }

/** How many of [count] stand in a row of [room]: all of them, or half when the [widest] name needs more space than that leaves. */
internal fun inARow(count: Int, widest: Float, room: Float, gap: Float): Int =
    if (widest <= (room - gap * (count - 1)) / count) count else (count + 1) / 2

/** The skins, each as a small drawing in its own colours. */
@Composable
internal fun SkinRow(selected: Skin, onPick: (Skin) -> Unit, modifier: Modifier = Modifier) =
    ThumbGrid(AvailableSkins.map { it.label }, modifier) { i, size ->
        SkinThumb(AvailableSkins[i], AvailableSkins[i] == selected, { onPick(AvailableSkins[i]) }, size)
    }

/** The player designs, like the skins above them. */
@Composable
internal fun PlayerDesignRow(selected: PlayerStyle, onPick: (PlayerStyle) -> Unit, modifier: Modifier = Modifier) =
    ThumbGrid(PlayerStyle.entries.map { it.label }, modifier) { i, size ->
        PlayerStyleThumb(PlayerStyle.entries[i], PlayerStyle.entries[i] == selected, { onPick(PlayerStyle.entries[i]) }, size)
    }

/**
 * Small drawings side by side, all of exactly the same size. Where large text needs more room for
 * the [names] they stand in two rows, so no name is cut.
 */
@Composable
private fun ThumbGrid(names: List<String>, modifier: Modifier, thumb: @Composable (index: Int, size: Modifier) -> Unit) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.widthIn(max = 420.dp).fillMaxWidth().selectableGroup()) {
        val widest = remember(density) { names.maxOf { measurer.measure(it, NameStyle, softWrap = false, maxLines = 1).size.width } }
        val room = constraints.maxWidth
        val gap = with(density) { 8.dp.roundToPx() }
        val inRow = inARow(names.size, widest.toFloat(), room.toFloat(), gap.toFloat())
        // Whole pixels: a drawing one pixel wider would also be higher, and its name lower than the others.
        val each = with(density) { minOf((room - gap * (inRow - 1)) / inRow, 84.dp.roundToPx()).toDp() }
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            for (row in names.indices.chunked(inRow)) {
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    for (i in row) thumb(i, Modifier.width(each))
                    repeat(inRow - row.size) { Spacer(Modifier.width(each)) }
                }
            }
        }
    }
}

private val NameStyle = TextStyle(fontFamily = Geist, fontSize = DotType.Xs, fontWeight = FontWeight.SemiBold)

@Composable
private fun SkinThumb(skin: Skin, on: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val haptics = rememberHaptics()
    val interaction = remember { MutableInteractionSource() }
    val ring by animateColorAsState(if (on) Dot.Text else Dot.Text.copy(alpha = 0.16f), tween(180), label = "skinRing")
    val family by ThemePrefs.family.collectAsStateWithLifecycle()
    val mode by ThemePrefs.mode.collectAsStateWithLifecycle()
    val body by PodPrefs.body.collectAsStateWithLifecycle()
    val palette = Palettes.resolve(Skin.SIGNATURE, family, mode, isSystemInDarkTheme())
    val shape = remember { SquircleShape(16.dp) }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .semantics(mergeDescendants = true) {
                contentDescription = "${skin.label} skin"
                role = Role.RadioButton
                selected = on
            }
            .pressScale(interaction)
            .clickable(interaction, indication = null) {
                if (!on) haptics.confirm()
                onClick()
            },
    ) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(0.62f).clip(shape).border(if (on) 2.dp else 1.dp, ring, shape)) {
            when (skin) {
                Skin.SIGNATURE -> signature(palette)
                Skin.GLASS -> glass()
                Skin.PLAIN -> plain()
                Skin.CASSETTE -> cassette()
                Skin.POD -> pod(body)
            }
        }
        Text(
            skin.label,
            style = NameStyle.copy(color = if (on) Dot.Text else Dot.Text2, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium),
            maxLines = 1,
            softWrap = false,
        )
    }
}

/*
 * The drawings. Each is 60 wide and 97 high, whatever its size on the screen.
 */

private fun DrawScope.box(color: Color, x: Float, y: Float, w: Float, h: Float, corner: Float = h / 2f) {
    val u = size.width / 60f
    drawRoundRect(color, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(corner * u))
}

private fun DrawScope.edge(color: Color, x: Float, y: Float, w: Float, h: Float, corner: Float) {
    val u = size.width / 60f
    drawRoundRect(color, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(corner * u), style = Stroke(0.8f * u))
}

private fun DrawScope.disc(color: Color, x: Float, y: Float, r: Float) {
    val u = size.width / 60f
    drawCircle(color, r * u, Offset(x * u, y * u))
}

/** A page of covers over the dark base with the player. */
private fun DrawScope.signature(p: DotPalette) {
    val u = size.width / 60f
    drawRect(p.base)
    val page = Path().apply { addRoundRect(RoundRect(0f, -20f * u, size.width, 77f * u, CornerRadius(11f * u))) }
    clipPath(page) {
        drawRect(p.bg)
        box(p.text, 7f, 9f, 27f, 5f)
        for ((x, strong) in listOf(7f to 0.85f, 32f to 0.35f)) {
            box(p.text.copy(alpha = strong), x, 21f, 21f, 21f, corner = 5f)
            box(p.text2, x, 46f, 16f, 3.4f)
            box(p.text2.copy(alpha = 0.5f), x, 51.5f, 10f, 2.8f)
            box(p.text.copy(alpha = 1.1f - strong), x, 61f, 21f, 21f, corner = 5f)
        }
    }
    disc(p.baseRaised, 11f, 87f, 5f)
    box(p.baseRaised, 19f, 82f, 22f, 10f)
    disc(p.onBase, 36f, 87f, 3.2f)
    disc(p.baseRaised, 49f, 87f, 5f)
}

/** Colour from a cover, and light on the edges of panes. */
private fun DrawScope.glass() {
    drawRect(Brush.linearGradient(listOf(Color(0xFF6D55E0), Color(0xFFB64A8E), Color(0xFF3B1A4A)), Offset.Zero, Offset(size.width, size.height)))
    val light = Color.White
    box(light.copy(alpha = 0.20f), 7f, 11f, 46f, 46f, corner = 9f)
    edge(light.copy(alpha = 0.55f), 7f, 11f, 46f, 46f, corner = 9f)
    disc(light.copy(alpha = 0.60f), 30f, 34f, 10f)
    box(light.copy(alpha = 0.95f), 7f, 64f, 28f, 4.6f)
    box(light.copy(alpha = 0.60f), 7f, 71f, 18f, 3.2f)
    box(light.copy(alpha = 0.20f), 7f, 80f, 46f, 10f)
    edge(light.copy(alpha = 0.50f), 7f, 80f, 46f, 10f, corner = 5f)
    disc(light, 47f, 85f, 3.2f)
}

/** A list on black. */
private fun DrawScope.plain() {
    drawRect(PlainColors.Page)
    for ((i, width) in listOf(24f, 17f, 27f, 20f).withIndex()) {
        val y = 11f + i * 16.5f
        box(Color(0xFF3C3C40), 7f, y, 11f, 11f, corner = 2.5f)
        box(Color.White.copy(alpha = 0.90f), 22f, y + 1.6f, width, 3.6f)
        box(Color.White.copy(alpha = 0.45f), 22f, y + 7.2f, width * 0.6f, 2.8f)
    }
    box(PlainColors.Panel, 5f, 79f, 50f, 12f, corner = 4f)
    edge(Color.White.copy(alpha = 0.16f), 5f, 79f, 50f, 12f, corner = 4f)
    disc(Color.White, 48f, 85f, 3.2f)
}

/** A tape with its paper label, and the keys of the deck. */
private fun DrawScope.cassette() {
    drawRect(CassetteColors.Page)
    box(Color(0xFF3A2D22), 5f, 17f, 50f, 34f, corner = 4f)
    edge(CassetteColors.Paper.copy(alpha = 0.25f), 5f, 17f, 50f, 34f, corner = 4f)
    box(CassetteColors.Paper, 9f, 21f, 42f, 21f, corner = 2.5f)
    box(CassetteColors.Accent, 9f, 24f, 42f, 3.4f, corner = 0f)
    box(CassetteColors.Shell, 15f, 30f, 30f, 9f)
    for (x in listOf(20.5f, 39.5f)) {
        disc(CassetteColors.Paper, x, 34.5f, 3f)
        disc(CassetteColors.Shell, x, 34.5f, 1.2f)
    }
    box(CassetteColors.Paper, 9f, 60f, 27f, 4.6f)
    box(CassetteColors.Paper.copy(alpha = 0.5f), 9f, 67f, 17f, 3.2f)
    for (i in 0..3) box(if (i == 1) CassetteColors.Accent else CassetteColors.PanelRaised, 9f + i * 10.9f, 79f, 9.3f, 9.5f, corner = 2f)
}

/** The small player with the click wheel. */
private fun DrawScope.pod(body: PodBody) {
    val (shell, wheel) = when (body) {
        PodBody.WHITE -> Color(0xFFF2F2F0) to Color(0xFFD9DADB)
        PodBody.BLACK -> Color(0xFF1C1D20) to Color(0xFF34363B)
        PodBody.SILVER -> Color(0xFFBFC4CA) to Color(0xFFECEEF0)
    }
    drawRect(shell)
    box(Color(0xFF14202B), 8f, 9f, 44f, 34f, corner = 3f)
    box(Color(0xFF6FA8DC), 12f, 14f, 14f, 14f, corner = 1.5f)
    box(Color.White.copy(alpha = 0.95f), 29.5f, 16f, 18f, 3.2f)
    box(Color.White.copy(alpha = 0.55f), 29.5f, 22f, 12f, 2.6f)
    box(Color.White.copy(alpha = 0.25f), 12f, 35f, 36f, 2.4f)
    box(Color(0xFF6FA8DC), 12f, 35f, 15f, 2.4f)
    disc(wheel, 30f, 69.5f, 19f)
    disc(shell, 30f, 69.5f, 7f)
}
