package com.anshbhatt.dotmusic.android.widget

import android.graphics.Bitmap
import com.anshbhatt.dotmusic.android.data.CoverPaletteMath
import com.anshbhatt.dotmusic.android.data.Hsl
import com.anshbhatt.dotmusic.android.ui.CoverWashMath
import com.anshbhatt.dotmusic.android.ui.player.ArtAccent
import com.anshbhatt.dotmusic.android.ui.player.artAccent
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A cover and what the widgets take from it, each worked out once per song. Only used on the
 * one thread that draws.
 */
class WidgetArt(val cover: Bitmap) {
    /** The colour of the play button and of the dots; null for a grey cover. */
    val accent: ArtAccent? by lazy { CoverPaletteMath.fromPixels(square(32))?.let(::artAccent) }

    /** The blurred cover behind the Glass widgets. */
    val wash: Bitmap by lazy {
        val n = CoverWashMath.SIZE
        Bitmap.createBitmap(CoverWashMath.wash(square(n), n, n), n, n, Bitmap.Config.ARGB_8888)
    }

    /** The middle of the cover as [n] x [n] colours. */
    fun square(n: Int): IntArray {
        val side = min(cover.width, cover.height)
        val middle = if (cover.width == cover.height) cover else {
            Bitmap.createBitmap(cover, (cover.width - side) / 2, (cover.height - side) / 2, side, side)
        }
        val px = IntArray(n * n)
        middle.shrunk(n).let { Bitmap.createScaledBitmap(it, n, n, true) }.getPixels(px, 0, n, 0, 0, n, n)
        return px
    }

    private var small: Bitmap? = null
    private var smallFor = 0

    /** The cover for a space of [px] pixels: much larger ones would turn grainy when drawn that small. */
    fun sized(px: Int): Bitmap {
        if (smallFor != px) {
            small = cover.shrunk(px)
            smallFor = px
        }
        return small ?: cover
    }
}

/** Halved until it is less than twice [px] wide, which keeps every pixel's share in the picture. */
private fun Bitmap.shrunk(px: Int): Bitmap {
    var b = this
    while (min(b.width, b.height) >= px * 2 && min(b.width, b.height) > 2) {
        b = Bitmap.createScaledBitmap(b, max(1, b.width / 2), max(1, b.height / 2), true)
    }
    return b
}

/**
 * The play sign in dots, [half] dots up and down from its middle row and [columns] wide, in a
 * [clearing] of that many dots around the centre.
 */
data class PlaySign(val half: Int, val columns: Int, val clearing: Float) {
    private val left = -(columns / 4f + 0.35f).roundToInt()

    /** Whether the dot [x] to the right of the centre and [y] below it belongs to the sign. */
    fun has(x: Int, y: Int): Boolean {
        val c = x - left
        return c in 0 until columns && abs(y) <= (half * (1f - c / (columns - 0.5f))).roundToInt()
    }
}

/** The maths that turns a cover into a dot matrix. */
object MatrixMath {
    /** The play sign for a grid that reaches [reach] dots from its middle to its nearest side. */
    fun playSign(reach: Int): PlaySign {
        val half = (reach * 0.36f).roundToInt().coerceAtLeast(2)
        return PlaySign(half, columns = ((2 * half + 1) * 0.87f).roundToInt(), clearing = half * 1.5f + 0.7f)
    }

    /**
     * One colour per dot: the average of the part of the picture under it. The picture
     * ([side] x [side]) is cropped to the shape of the grid, never squeezed.
     */
    fun cells(px: IntArray, side: Int, columns: Int, rows: Int): IntArray {
        val per = side.toFloat() / max(columns, rows)
        val x0 = (side - columns * per) / 2f
        val y0 = (side - rows * per) / 2f
        return IntArray(columns * rows) { i ->
            val left = (x0 + (i % columns) * per).toInt()
            val top = (y0 + (i / columns) * per).toInt()
            val right = max(left + 1, (x0 + (i % columns + 1) * per).toInt()).coerceAtMost(side)
            val bottom = max(top + 1, (y0 + (i / columns + 1) * per).toInt()).coerceAtMost(side)
            var r = 0
            var g = 0
            var b = 0
            var n = 0
            for (y in top until bottom) for (x in left until right) {
                val p = px[y * side + x]
                r += (p ushr 16) and 0xFF
                g += (p ushr 8) and 0xFF
                b += p and 0xFF
                n++
            }
            if (n == 0) 0xFF000000.toInt() else (0xFF shl 24) or (r / n shl 16) or (g / n shl 8) or (b / n)
        }
    }

    private fun brightness(p: Int): Float =
        (0.299f * ((p ushr 16) and 0xFF) + 0.587f * ((p ushr 8) and 0xFF) + 0.114f * (p and 0xFF)) / 255f

    /**
     * How bright each dot is next to the others, from 0 to 1. Spread over the whole range, so a
     * dark cover shows its picture as well as a bright one; a cover of one colour stays even.
     */
    fun levels(cells: IntArray): FloatArray {
        if (cells.isEmpty()) return FloatArray(0)
        val y = FloatArray(cells.size) { brightness(cells[it]) }
        val sorted = y.sortedArray()
        val low = sorted[(sorted.size * 0.03f).toInt()]
        val high = sorted[((sorted.size - 1) * 0.97f).toInt()]
        val range = max(high - low, 0.22f)
        val middle = (high + low) / 2f
        return FloatArray(y.size) { ((y[it] - middle) / range + 0.5f).coerceIn(0f, 1f) }
    }

    /** A dot as a light: the cover's colour, bright enough to glow on a dark ground. */
    fun glowing(p: Int, level: Float): Int = lifted(p, 0.42f + 0.58f * level)

    /**
     * A dot as ink: the cover's colour, deep enough to show on a light ground. Only darkening it
     * would turn orange into mud, so it also gets fuller.
     */
    fun printed(p: Int, level: Float): Int {
        val c = CoverPaletteMath.rgbToHsl((p ushr 16) and 0xFF, (p ushr 8) and 0xFF, p and 0xFF)
        val most = 0.40f + 0.18f * level
        if (c.l <= most) return p
        val s = if (c.s < 0.12f) c.s else (c.s * 1.1f).coerceIn(0.55f, 0.95f)
        return Hsl(c.h, s, most).toArgb()
    }

    private fun strongest(p: Int) = max(max((p ushr 16) and 0xFF, (p ushr 8) and 0xFF), p and 0xFF) / 255f

    private fun lifted(p: Int, least: Float): Int {
        val top = strongest(p)
        if (top >= least) return p
        // Nearly black has no colour worth keeping: turned up it would only be noise.
        val grey = ((0.10f - top) / 0.10f).coerceIn(0f, 1f)
        val up = if (top <= 0f) 0xFF000000.toInt() else scaled(p, least / top)
        val even = (least * 235f).toInt().coerceIn(0, 255)
        return up.mix((0xFF shl 24) or (even shl 16) or (even shl 8) or even, grey)
    }

    private fun scaled(p: Int, by: Float): Int {
        fun part(shift: Int) = ((((p ushr shift) and 0xFF) * by) + 0.5f).toInt().coerceIn(0, 255) shl shift
        return (0xFF shl 24) or part(16) or part(8) or part(0)
    }
}
