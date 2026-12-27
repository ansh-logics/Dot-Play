package com.anshbhatt.dotmusic.android.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * Apple-style continuous corners ("squircle"): the curve eases into the straight edge instead
 * of meeting it with a circle arc. Same curve as iOS's rounded rects: each corner reaches
 * 1.528 x radius along its edges. Radii shrink to fit small shapes.
 */
class SquircleShape(
    private val topStart: Dp,
    private val topEnd: Dp = topStart,
    private val bottomEnd: Dp = topStart,
    private val bottomStart: Dp = topStart,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = size.width
        val h = size.height
        val maxR = minOf(w, h) / 2f / EXTENT
        fun r(d: Dp) = with(density) { d.toPx() }.coerceIn(0f, maxR)
        val ltr = layoutDirection == LayoutDirection.Ltr
        val tl = r(if (ltr) topStart else topEnd)
        val tr = r(if (ltr) topEnd else topStart)
        val br = r(if (ltr) bottomEnd else bottomStart)
        val bl = r(if (ltr) bottomStart else bottomEnd)

        val path = Path()
        // Start where the top-left corner meets the top edge, then go clockwise.
        path.moveTo(tl * EXTENT, 0f)
        corner(path, Offset(w, 0f), Offset(-1f, 0f), Offset(0f, 1f), tr)
        corner(path, Offset(w, h), Offset(0f, -1f), Offset(-1f, 0f), br)
        corner(path, Offset(0f, h), Offset(1f, 0f), Offset(0f, -1f), bl)
        corner(path, Offset(0f, 0f), Offset(0f, 1f), Offset(1f, 0f), tl)
        path.close()
        return Outline.Generic(path)
    }

    /** One corner at [c]: [u] points back along the incoming edge, [v] along the outgoing edge. */
    private fun corner(path: Path, c: Offset, u: Offset, v: Offset, r: Float) {
        if (r <= 0f) {
            path.lineTo(c.x, c.y)
            return
        }
        fun p(a: Float, b: Float) = Offset(c.x + (u.x * a + v.x * b) * r, c.y + (u.y * a + v.y * b) * r)
        val l0 = p(1.52866483f, 0f)
        path.lineTo(l0.x, l0.y)
        val c1 = p(1.08849323f, 0f); val c2 = p(0.86840689f, 0f); val e1 = p(0.66993427f, 0.06549600f)
        path.cubicTo(c1.x, c1.y, c2.x, c2.y, e1.x, e1.y)
        val l1 = p(0.63149399f, 0.07491100f)
        path.lineTo(l1.x, l1.y)
        val c3 = p(0.37282392f, 0.16905899f); val c4 = p(0.16906013f, 0.37282401f); val e2 = p(0.07491176f, 0.63149399f)
        path.cubicTo(c3.x, c3.y, c4.x, c4.y, e2.x, e2.y)
        val c5 = p(0f, 0.86840701f); val c6 = p(0f, 1.08849299f); val e3 = p(0f, 1.52866483f)
        path.cubicTo(c5.x, c5.y, c6.x, c6.y, e3.x, e3.y)
    }

    private companion object {
        const val EXTENT = 1.52866483f
    }
}

/** Corner sizes for the Signature look. */
object Squircle {
    val Card = SquircleShape(24.dp)
    val Tile = SquircleShape(16.dp)
    val Art = SquircleShape(12.dp)
    val Small = SquircleShape(8.dp)
}

/*
 * Cutting along such a curve is dear: the phone makes a mask as large as what is cut, and makes it anew in every frame in
 * which that is drawn. What is large gets its corners laid over it instead, and what is small is cut once.
 */

/** Curved corners for a surface that lies on one plain colour, the [ground]: small pieces of it over the corners look the same as a cut. */
internal fun Modifier.cornersOn(corner: Dp, top: Boolean = true, ground: () -> Color): Modifier =
    clipToBounds().drawWithCache {
        val corners = CardCorners(corner, top = top)
        onDrawWithContent {
            drawContent()
            with(corners) { layCorners(ground()) }
        }
    }

/** The sheet the pages live on: its lower corners curve over the dark base. */
internal fun Modifier.sheet(): Modifier = cornersOn(34.dp, top = false) { BaseColors.Base }

/** Cuts something small to its [shape] and keeps it as a picture, which can then be moved as it is. */
internal fun Modifier.cutOnce(shape: Shape): Modifier =
    (if (shape is SquircleShape) graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen } else this).clip(shape)

/**
 * Colours for things drawn on the dark base under the sheet (mini-player, bottom buttons).
 * The base stays dark in every Signature theme, so these are light-on-dark in light mode too.
 */
object BaseColors {
    private val p get() = ThemeState.palette
    val Base: Color get() = p.base
    val Raised: Color get() = p.baseRaised
    val Text: Color get() = p.onBase
    val Text2: Color get() = p.onBase.copy(alpha = 0.6f)
}

/** True inside the bar on the dark base, so shared parts pick [BaseColors]. */
val LocalOnBase = staticCompositionLocalOf { false }


/** Bottom room for a scrolling page: Signature's sheet already ends above the bar. */
@androidx.compose.runtime.Composable
fun barRoom(legacy: Dp): Dp = if (LocalSkin.current == Skin.SIGNATURE) 24.dp else legacy

/** Card corners: continuous (squircle) on Signature, plain rounded on the other skins. */
@androidx.compose.runtime.Composable
fun cardShape(radius: Dp): Shape =
    if (LocalSkin.current == Skin.SIGNATURE) SquircleShape(radius) else androidx.compose.foundation.shape.RoundedCornerShape(radius)
