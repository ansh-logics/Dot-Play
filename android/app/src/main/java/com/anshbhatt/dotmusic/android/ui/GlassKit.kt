package com.anshbhatt.dotmusic.android.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.anshbhatt.dotmusic.android.ui.player.rememberArtAccent

/*
 * What the app's glass is made of. The cover lies blurred behind everything (CoverWash), so a
 * pane is only a film of light, stronger at the top, with an edge lit from above. Nothing here
 * blurs, which is why it may be used on things that scroll; see frosted() for bars and menus
 * that lie over scrolling content.
 */

/**
 * The light in the glass: white with a little of the current cover's colour, so panes never look
 * grey. It is a State read only while drawing: a new song recolours every pane without
 * recomposing any of them.
 */
val LocalGlassLight = staticCompositionLocalOf<State<Color>> { mutableStateOf(Color.White) }

/** The light for a cover; it glides from song to song. */
@Composable
fun rememberGlassLight(imageUrl: String?): State<Color> {
    val art = rememberArtAccent(imageUrl)
    return animateColorAsState(
        targetValue = art?.let { lerp(Color.White, Color(it.onGlass.toArgb()), 0.55f) } ?: Color.White,
        animationSpec = tween(700),
        label = "glassLight",
    )
}

/** A pane's film of light. [strength] 1 is the player's cards; lists and rows use less. */
fun glassFilm(height: Float, light: Color = Color.White, strength: Float = 1f): Brush = Brush.verticalGradient(
    0f to light.copy(alpha = (0.20f * strength).coerceAtMost(1f)),
    0.4f to light.copy(alpha = (0.12f * strength).coerceAtMost(1f)),
    1f to light.copy(alpha = (0.09f * strength).coerceAtMost(1f)),
    endY = height,
)

/** A pane's edge, lit from above. */
fun glassRim(height: Float, light: Color = Color.White, strength: Float = 1f): Brush = Brush.verticalGradient(
    0f to lerp(Color.White, light, 0.4f).copy(alpha = (0.55f * strength).coerceAtMost(1f)),
    0.22f to light.copy(alpha = (0.20f * strength).coerceAtMost(1f)),
    0.8f to light.copy(alpha = (0.09f * strength).coerceAtMost(1f)),
    1f to light.copy(alpha = (0.24f * strength).coerceAtMost(1f)),
    endY = height,
)

/** Draws the lit edge. [width] is twice the visible line: the outer half is clipped away. */
fun DrawScope.glassEdge(outline: Outline, rim: Brush, width: Float) =
    drawOutline(outline, rim, style = Stroke(width))

/** A pane of glass over the blurred cover. [light] is read while drawing, so it can change for free. */
fun Modifier.glassCard(shape: Shape, strength: Float = 1f, light: () -> Color): Modifier =
    clip(shape).drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val film = glassFilm(size.height, light(), strength)
        val rim = glassRim(size.height, light(), strength)
        val edge = 2.dp.toPx()
        onDrawWithContent {
            drawRect(film)
            drawContent()
            glassEdge(outline, rim, edge)
        }
    }

/** A pane of glass in the current cover's light. */
@Composable
fun Modifier.glassPane(shape: Shape, strength: Float = 1f): Modifier {
    val light = LocalGlassLight.current
    return glassCard(shape, strength) { light.value }
}
