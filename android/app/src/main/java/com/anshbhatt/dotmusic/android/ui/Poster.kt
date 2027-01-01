package com.anshbhatt.dotmusic.android.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.isUnspecified
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import com.anshbhatt.dotmusic.android.ui.player.LocalPlayerPreview
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import androidx.compose.ui.graphics.layer.CompositingStrategy as LayerStrategy

/*
 * The poster: the cover on its way from the mini player into the player and back. There is only one, the whole
 * way. It is cut to the design's shape while it moves, so when it arrives the player's own cover, cut the same,
 * takes its place without anything to see.
 */

/**
 * How a player design cuts its cover, so that the poster can be cut the same way while it flies there. [corner] is the
 * rounding the design gives it; Dp.Unspecified is a circle.
 *
 * [draw] takes away what isn't the cover's, in the pixels of the cover's own box. It is told how far the cut has come:
 * 0 leaves the poster whole, 1 is the design's own cover. And it is told the colour the poster lies on, if that is one
 * even colour: laid over a part of the poster it looks the same as taking that part away, and the poster needn't be a
 * picture of its own for it, as large as the screen and made anew in every frame. Where [paints] is false that can't be.
 *
 * [aside] is how far the design moves the picture sideways in that box, in the same pixels; it is asked while drawing.
 */
@Stable
internal class PosterCut(
    val corner: Dp = 0.dp,
    /** The picture hangs from its upper edge and is a square; else its middle stays in the middle. */
    val fromTop: Boolean = false,
    /** So many pixels it reaches under the card around it, so that no seam shows there. */
    val lap: Float = 0f,
    val aside: () -> Float = { 0f },
    val paints: Boolean = true,
    val draw: (DrawScope.(share: Float, ground: Color) -> Unit)? = null,
)

/** Tells the flight how the design it is in cuts its cover. */
@Composable
internal fun LandsPoster(cut: @Composable () -> PosterCut) {
    if (LocalPlayerPreview.current) return
    val here = cut()
    DisposableEffect(here) {
        Flight.cut = here
        onDispose { if (Flight.cut === here) Flight.cut = null }
    }
}

/**
 * The place of the design's cover: the poster lands here. While it flies there is a hole, clean through the card this
 * may lie on.
 */
@Composable
internal fun Modifier.posterPlace(round: Boolean = false): Modifier {
    if (LocalPlayerPreview.current) return this
    return reportTo(Flight.playerCover).drawBehind {
        if (!Flight.hidePlayerCover) return@drawBehind
        if (round) drawCircle(Color.Black, blendMode = BlendMode.Clear) else drawRect(Color.Black, blendMode = BlendMode.Clear)
    }
}

/** The design's own cover: a picture that is cut once and then only laid on the screen. It isn't seen while the poster flies in its place. */
@Composable
internal fun Modifier.ownCover(): Modifier {
    val preview = LocalPlayerPreview.current
    return graphicsLayer {
        compositingStrategy = CompositingStrategy.Offscreen
        alpha = if (!preview && Flight.hidePlayerCover) 0f else 1f
    }
}

/**
 * What [draw] draws within [area], as a picture that is made once. It can be laid down at any size and place in every
 * frame without its outlines being worked out again; [blend] is how it meets what is there.
 */
@Composable
internal fun rememberPicture(key: Any, area: Rect, blend: BlendMode = BlendMode.SrcOver, draw: DrawScope.() -> Unit): GraphicsLayer {
    val density = LocalDensity.current
    val layer = rememberGraphicsLayer()
    remember(layer, key, area, blend, density.density) {
        val at = IntOffset(floor(area.left).toInt(), floor(area.top).toInt())
        layer.compositingStrategy = LayerStrategy.Offscreen
        layer.blendMode = blend
        layer.topLeft = at
        layer.record(
            density,
            LayoutDirection.Ltr,
            IntSize((ceil(area.right).toInt() - at.x).coerceAtLeast(1), (ceil(area.bottom).toInt() - at.y).coerceAtLeast(1)),
        ) { translate(-at.x.toFloat(), -at.y.toFloat()) { draw() } }
    }
    return layer
}

/** A shape as such a picture, to be taken out of what is drawn. */
@Stable
internal class Hole(private val through: GraphicsLayer, private val over: GraphicsLayer?) {
    private var ground = Color.Unspecified

    /** Takes it out, or lays the one colour over it that is to be seen there. */
    fun DrawScope.cut(ground: Color = Color.Unspecified) {
        if (over == null || ground.isUnspecified) return drawLayer(through)
        if (ground != this@Hole.ground) {
            this@Hole.ground = ground
            over.colorFilter = ColorFilter.tint(ground)
        }
        drawLayer(over)
    }
}

/** [path] as such a hole. Only what is in the [box], or just beside it, is kept. Only a [painted] one can be laid over with a colour. */
@Composable
internal fun rememberHole(path: Path, box: Size, painted: Boolean = false): Hole {
    val area = remember(path, box) { path.getBounds().intersect(Rect(-BESIDE, -BESIDE, box.width + BESIDE, box.height + BESIDE)) }
    val through = rememberPicture(path, area, BlendMode.DstOut) { drawPath(path, Color.Black) }
    val over = if (painted) rememberPicture(path, area) { drawPath(path, Color.Black) } else null
    return remember(through, over) { Hole(through, over) }
}

/** A few pixels beside the box, so a hole that reaches its edge leaves no line there. */
private const val BESIDE = 6f

/**
 * What a card with this rounding takes away of a cover that fills it: a small piece at each corner, so they cost next to
 * nothing to draw. The rest says which sides of the card the cover reaches.
 */
@Stable
internal class CardCorners(
    private val corner: Dp,
    private val top: Boolean = true,
    private val bottom: Boolean = true,
    private val left: Boolean = true,
    private val right: Boolean = true,
) {
    private class Piece(val at: Offset, val path: Path)

    private var cover = Size.Unspecified
    private var pieces = emptyList<Piece>()

    /** Takes the corners away as far as they have come, 0 to 1, or lays the [ground] over them. */
    fun DrawScope.cutCorners(share: Float, ground: Color = Color.Unspecified) {
        if (share <= 0f) return
        fit()
        for (p in pieces) scale(share, share, p.at) { away(p.path, ground) }
    }

    /** Lays them over the card in the one [color] it lies on, which looks the same as cutting it. */
    fun DrawScope.layCorners(color: Color) {
        fit()
        for (p in pieces) drawPath(p.path, color)
    }

    private fun DrawScope.fit() {
        if (size == cover) return
        cover = size
        pieces = pieces(size, this)
    }

    private fun pieces(size: Size, density: Density): List<Piece> {
        val card = (SquircleShape(corner).createOutline(size, LayoutDirection.Ltr, density) as Outline.Generic).path
        // The curve is longer than its radius, and a piece reaches a little over the edge.
        val reach = with(density) { corner.toPx() } * 1.6f
        fun piece(x: Float, y: Float): Piece {
            val whole = Path().apply {
                addRect(
                    Rect(
                        if (x == 0f) -BESIDE else x - reach,
                        if (y == 0f) -BESIDE else y - reach,
                        if (x == 0f) reach else x + BESIDE,
                        if (y == 0f) reach else y + BESIDE,
                    ),
                )
            }
            return Piece(Offset(x, y), Path().apply { op(whole, card, PathOperation.Difference) })
        }
        return buildList {
            if (top && left) add(piece(0f, 0f))
            if (top && right) add(piece(size.width, 0f))
            if (bottom && right) add(piece(size.width, size.height))
            if (bottom && left) add(piece(0f, size.height))
        }
    }
}

/** Takes [path] out of what is drawn, or lays the [ground] over it. */
internal fun DrawScope.away(path: Path, ground: Color) =
    if (ground.isSpecified) drawPath(path, ground) else drawPath(path, Color.Black, blendMode = BlendMode.Clear)

/** The card the cover lies on, seen where the cover has been cut away. */
internal fun DrawScope.layCard(color: Color) =
    drawRect(color, Offset(-BESIDE, -BESIDE), Size(size.width + 2 * BESIDE, size.height + 2 * BESIDE), alpha = Flight.partsAlpha, blendMode = BlendMode.DstOver)

/** The same for a cut that is painted: what is seen where the cover is gone, on a card of this [color] that lies on the [ground]. */
internal fun cardOn(ground: Color, color: Color): Color =
    if (ground.isSpecified) color.copy(alpha = color.alpha * Flight.partsAlpha).compositeOver(ground) else ground

/** The cover of the song in the two sizes the mini player and the player show. */
@Stable
internal class PosterArt(private val small: Painter?, private val large: Painter?) {
    /** The picture filling [r]. The mini player's own is the one it starts with, [start] wide; the larger one takes over as it grows. */
    fun DrawScope.picture(r: Rect, start: Float, fromTop: Boolean, aside: Float) {
        val first = place(small, r, fromTop, aside)
        val then = place(large, r, fromTop, aside)
        val grown = ((r.width / start - 1.2f) / 1.2f).coerceIn(0f, 1f)
        // What the one hides of the other isn't drawn: three times as much as the poster is large would be.
        if (grown < 1f || !then.hides(r)) {
            if (!first.hides(r)) drawRect(Dot.Elevated, r.topLeft, r.size)
            fill(small, first, 1f)
        }
        fill(large, then, grown)
    }

    /** Where this picture lies so that it fills [r]; null as long as it isn't there. */
    private fun place(painter: Painter?, r: Rect, fromTop: Boolean, aside: Float): Rect? {
        val own = painter?.intrinsicSize ?: return null
        if (!own.isSpecified || own.minDimension <= 0f) return null
        val side = max(r.width, r.height)
        val k = if (fromTop) side / own.minDimension else max(r.width / own.width, r.height / own.height)
        val size = Size(own.width * k, own.height * k)
        return Rect(
            Offset(
                r.left + (r.width - size.width) / 2f + aside,
                r.top + ((if (fromTop) side else r.height) - size.height) / 2f,
            ),
            size,
        )
    }

    private fun Rect?.hides(r: Rect) = this != null && left <= r.left + HAIR && top <= r.top + HAIR && right >= r.right - HAIR && bottom >= r.bottom - HAIR

    private fun DrawScope.fill(painter: Painter?, at: Rect?, alpha: Float) {
        if (painter == null || at == null || alpha <= 0f) return
        translate(at.left, at.top) { with(painter) { draw(at.size, alpha) } }
    }

    private companion object {
        /** Less of a pixel than can be seen. */
        const val HAIR = 0.1f
    }
}

@Composable
internal fun rememberPosterArt(cover: String?): PosterArt {
    val small = posterPainter(thumb(cover, 160))
    val large = posterPainter(thumb(cover, 800))
    return remember(small, large) { PosterArt(small, large) }
}

@Composable
private fun posterPainter(url: String?): Painter? {
    if (url == null) return null
    val context = LocalContext.current
    // Not faded in: it is moving. Its size is known, so it is loaded whether or not it is on the screen yet.
    val request = remember(url) { ImageRequest.Builder(context).data(url).size(coil.size.Size.ORIGINAL).crossfade(false).build() }
    return rememberAsyncImagePainter(request)
}

/**
 * The poster where it is now, cut as far as the design's shape has come. It is the only thing that is drawn anew in every
 * frame. [ground] is the one colour it lies on, null if that isn't one colour.
 */
@Composable
internal fun Poster(art: PosterArt, ground: (() -> Color)?) {
    Spacer(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                if (!Flight.airborne) return@graphicsLayer
                val r = Flight.poster ?: return@graphicsLayer
                shape = MorphShape(r.inflate(Flight.cut?.lap ?: 0f), posterCorner(r))
                clip = true
                // A cut that isn't painted goes through the picture, and may go through nothing else.
                if (ground == null || Flight.cut?.paints == false) compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawBehind {
                val cut = Flight.cut
                val under = if (ground == null || cut?.paints == false) Color.Unspecified else ground()
                // Until it leaves its place it is the mini player's own cover.
                if (!Flight.hideMiniCover) {
                    // Nothing of this is seen: it has the pictures made that the cut needs, before anything moves.
                    val own = Flight.playerCover.size ?: return@drawBehind
                    if (Flight.airborne) clipRect(0f, 0f, 0f, 0f) {
                        inset(0f, 0f, size.width - own.width, size.height - own.height) { cut?.draw?.invoke(this, 1f, under) }
                    }
                    return@drawBehind
                }
                val start = Flight.coverFrom ?: return@drawBehind
                val own = Flight.coverSize ?: return@drawBehind
                val r = Flight.poster ?: return@drawBehind
                with(art) {
                    picture(
                        r.inflate(cut?.lap ?: 0f),
                        start.width,
                        fromTop = cut?.fromTop == true,
                        aside = if (cut == null) 0f else cut.aside() * r.width / own.width * Flight.cutShare,
                    )
                }
                val draw = cut?.draw ?: return@drawBehind
                withTransform({
                    translate(r.left, r.top)
                    scale(r.width / own.width, r.height / own.height, Offset.Zero)
                }) {
                    inset(0f, 0f, size.width - own.width, size.height - own.height) { draw(Flight.cutShare, under) }
                }
            },
    )
}

/** A circle at the mini player. As the cut comes it turns into the design's own rounding, as large as the design is just then. */
private fun Density.posterCorner(r: Rect): Float {
    val half = r.minDimension / 2f
    val corner = Flight.cut?.corner ?: 0.dp
    if (corner == Dp.Unspecified) return half
    val own = Flight.coverSize?.width ?: r.width
    val t = Flight.cutShare
    return half * (1f - t) + corner.toPx() * r.width / own * t
}
