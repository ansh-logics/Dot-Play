package com.anshbhatt.dotmusic.android.widget

import com.anshbhatt.dotmusic.android.ui.player.Bite
import com.anshbhatt.dotmusic.android.ui.player.Cubic
import com.anshbhatt.dotmusic.android.ui.player.Curve
import com.anshbhatt.dotmusic.android.ui.player.sampleCurve
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Where everything on a widget goes, worked out in dp from the size the launcher gives it. No
 * Android in here, so the tests can try every size. What is drawn and what can be tapped both
 * come from the same layout and can't drift apart.
 */

/** A size the launcher shows a widget in, in dp. */
data class Place(val width: Float, val height: Float)

/** A rectangle in dp, measured from the widget's top left corner. */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2f
    val centerY get() = (top + bottom) / 2f

    companion object {
        fun around(x: Float, y: Float, width: Float, height: Float = width) =
            Box(x - width / 2f, y - height / 2f, x + width / 2f, y + height / 2f)
    }
}

/** What a tap does. */
enum class Tap { OPEN, TOGGLE, PREVIOUS, NEXT }

data class Area(val tap: Tap, val box: Box)

/** The widget's own shape. A [corner] of half its height makes a circle or a capsule. */
data class Ground(val box: Box, val corner: Float)

/**
 * A round button. The [main] one plays and pauses and carries the colour; a [bare] one is only
 * its sign, without a disc behind it.
 */
data class Knob(val tap: Tap, val x: Float, val y: Float, val radius: Float, val main: Boolean = false, val bare: Boolean = false)

/** The progress: dots in the order they light up, with the radius of a lit and of an unlit one. */
class Dots(val xs: FloatArray, val ys: FloatArray, val lit: Float, val unlit: Float) {
    val size get() = xs.size
}

sealed interface CoverShape {
    /** Round, and cut out round buttons. */
    data class Disc(val x: Float, val y: Float, val radius: Float, val bites: List<Bite> = emptyList()) : CoverShape

    /** Fills the widget's left side up to a curve. */
    class Cut(val edge: Curve) : CoverShape

    data class Tile(val box: Box, val corner: Float) : CoverShape
}

enum class Words { TITLE, ARTIST, SONG, LINE, NEXT, LENGTH }

enum class Align { START, CENTRE, END }

/** One text: the sizes it may have, from large to small, and how many lines it may take. */
data class TextSpec(
    val words: Words,
    val sizes: List<Float>,
    val lines: Int,
    val quiet: Boolean = false,
    /** Lines it may have at its smallest size, before anything is cut. */
    val most: Int = lines,
    /** Whether it may end in "…" when it is too long; if not it is left out. */
    val cut: Boolean = true,
)

/** Texts under each other. What doesn't fit is left out from the end, so the first is the one that matters. */
data class TextStack(
    val box: Box,
    val specs: List<TextSpec>,
    val gap: Float,
    /** 0 puts them at the top of the box, .5 in its middle. */
    val anchor: Float = 0f,
    val align: Align = Align.START,
)

class WidgetLayout(
    val ground: Ground,
    val cover: CoverShape? = null,
    val dots: Dots? = null,
    val buttons: List<Knob> = emptyList(),
    val texts: List<TextStack> = emptyList(),
    /** Where a song without lyrics gets its dot-matrix sound wave. */
    val wave: Box? = null,
    val areas: List<Area>,
) {
    /** In how many steps the picture changes over a song. */
    val steps: Int get() = dots?.size ?: STEPS

    companion object {
        /** For what has no row of dots of its own: the cover in dots. */
        const val STEPS = 100
    }
}

/** The smallest area to tap. */
const val TOUCH = 44f

/** What a widget has to show, as far as it changes where things go. */
data class Contents(val song: Boolean = true, val words: Boolean = true)

/** The layout for a widget of [width] x [height] dp; [corner] is the phone's own widget corner. */
fun widgetLayout(kind: WidgetKind, width: Float, height: Float, contents: Contents = Contents(), corner: Float = 28f): WidgetLayout {
    val layout = when (kind) {
        WidgetKind.DOT -> dot(width, height)
        WidgetKind.PILL -> pill(width, height, contents.song)
        WidgetKind.MATRIX -> matrix(width, height, corner)
        WidgetKind.ORBIT -> orbit(width, height, contents.song)
        WidgetKind.CURVE -> curve(width, height, contents.song, corner)
        WidgetKind.LYRICS -> lyrics(width, height, contents, corner)
    }
    if (contents.song) return layout
    // Nothing to play yet: a tap anywhere opens the app.
    return WidgetLayout(
        layout.ground, layout.cover, layout.dots, layout.buttons, layout.texts, layout.wave,
        listOf(Area(Tap.OPEN, layout.ground.box)),
    )
}

/**
 * Launcher cells are a little taller than wide. A widget that is at heart a square or a circle
 * stays one in them, as the phone's own widgets do; only a clearly longer space is filled.
 */
private fun squareIn(w: Float, h: Float): Box? {
    val side = min(w, h)
    return if (maxOf(w, h) <= side * 1.32f) Box.around(w / 2f, h / 2f, side) else null
}

// ---- Dot: one dot in a ring of dots ----

private fun dot(w: Float, h: Float): WidgetLayout {
    val d = min(w, h)
    val k = sqrt(d / 82f)
    val x = w / 2f
    val y = h / 2f
    val box = Box.around(x, y, d)
    return WidgetLayout(
        ground = Ground(box, d / 2f),
        dots = ring(x, y, d / 2f - 7.6f * k, pitch = 5.9f * k, lit = 1.75f * k),
        buttons = listOf(Knob(Tap.TOGGLE, x, y, d * 0.255f, main = true)),
        areas = listOf(Area(Tap.TOGGLE, box)),
    )
}

// ---- Pill: everything in one slim bar ----

private const val PILL_HEIGHT = 84f

private fun pill(w: Float, h: Float, song: Boolean): WidgetLayout {
    val high = min(h, PILL_HEIGHT)
    val y = h / 2f
    val r = high / 2f
    val k = high / PILL_HEIGHT
    val main = min(24f, r - 6f)
    // Without room for a button next to it the cover is the button.
    val alone = w < high + main * 2f + 8f
    val cover = CoverShape.Disc(if (alone) w / 2f else r, y, r - 14.5f * k)
    val dots = ring(cover.x, y, r - 7.4f * k, pitch = 5.8f * k, lit = 1.7f * k)
    if (alone) {
        val d = min(w, high)
        val box = Box.around(w / 2f, y, d)
        val small = d / high
        return WidgetLayout(
            ground = Ground(box, d / 2f),
            cover = cover.copy(radius = cover.radius * small),
            dots = ring(w / 2f, y, (r - 7.4f * k) * small, pitch = 5.8f * k * small, lit = 1.7f * k * small),
            buttons = listOf(Knob(Tap.TOGGLE, w / 2f, y, d * 0.2f, main = true)),
            areas = listOf(Area(Tap.TOGGLE, box)),
        )
    }
    val bar = Box(0f, y - r, w, y + r)
    val wordsLeft = high + 3f
    val rightPad = r * 0.24f
    val order = listOf(Tap.PREVIOUS, Tap.TOGGLE, Tap.NEXT)
    fun widthOf(tap: Tap) = if (tap == Tap.TOGGLE) maxOf(main * 2f, TOUCH) + 4f else TOUCH
    fun wordsRoom(taps: List<Tap>) = w - rightPad - taps.sumOf { widthOf(it).toDouble() }.toFloat() - 6f - wordsLeft
    // Previous goes first, then next; the words stay as long as a short title can be read.
    val taps = when {
        !song -> listOf(Tap.TOGGLE)
        wordsRoom(order) >= 78f -> order
        wordsRoom(order.drop(1)) >= 72f -> order.drop(1)
        wordsRoom(listOf(Tap.TOGGLE)) >= 60f -> listOf(Tap.TOGGLE)
        // No words any more, and with them gone next may fit again.
        w - rightPad - high >= widthOf(Tap.TOGGLE) + widthOf(Tap.NEXT) -> order.drop(1)
        else -> listOf(Tap.TOGGLE)
    }
    val words = wordsRoom(taps) >= 60f
    val knobs = ArrayList<Knob>()
    var x = if (words) w - rightPad else (high + w + taps.sumOf { widthOf(it).toDouble() }.toFloat()) / 2f
    for (tap in taps.reversed()) {
        val step = widthOf(tap)
        knobs += if (tap == Tap.TOGGLE) Knob(tap, x - step / 2f, y, main, main = true) else Knob(tap, x - step / 2f, y, TOUCH / 2f, bare = true)
        x -= step
    }
    val texts = if (!words) emptyList() else listOf(
        TextStack(
            Box(wordsLeft, y - r + 9f * k, x - 6f, y + r - 9f * k),
            listOf(TextSpec(Words.TITLE, listOf(17f, 16f, 15f, 14f, 13f), 2), TextSpec(Words.ARTIST, listOf(13.5f, 12.5f), 1, quiet = true)),
            gap = 2f, anchor = 0.5f,
        ),
    )
    return WidgetLayout(Ground(bar, r), cover, dots, knobs, texts, areas = areas(bar, knobs))
}

// ---- Matrix: the cover in dots ----

private fun matrix(w: Float, h: Float, corner: Float): WidgetLayout {
    val box = squareIn(w, h) ?: Box(0f, 0f, w, h)
    return WidgetLayout(ground = Ground(box, corner), areas = listOf(Area(Tap.TOGGLE, box)))
}

/** The grid the cover is drawn on, in whole pixels so that every dot looks the same. */
data class Grid(val columns: Int, val rows: Int, val pitch: Int, val left: Int, val top: Int)

/**
 * The dots for a ground of [width] x [height] pixels. Usually 25 across, as on the Nothing
 * Phone's own little matrix; both numbers are odd so that there is a dot in the very middle.
 */
fun matrixGrid(width: Int, height: Int, density: Float): Grid {
    val pad = 6.5f * density
    val side = min(width, height)
    val ideal = ((side - 2 * pad) / 25f).coerceIn(4.2f * density, 7.6f * density)
    val pitch = ideal.toInt().coerceAtLeast(1)
    fun odd(length: Int): Int {
        val n = ((length - 2 * pad) / pitch).toInt().coerceAtLeast(1)
        return if (n % 2 == 0) n - 1 else n
    }
    val columns = odd(width)
    val rows = odd(height)
    return Grid(columns, rows, pitch, (width - columns * pitch) / 2, (height - rows * pitch) / 2)
}

// ---- Orbit: a round cover, the song going round it, the buttons in its opening ----

private fun orbit(w: Float, h: Float, song: Boolean): WidgetLayout {
    val square = squareIn(w, h)
    val d = min(w, h)
    val r = d / 2f
    // In a longer space the circle becomes a capsule and the words get the rest of it.
    val wide = square == null && w > h
    if (wide && h < 128f) return pill(w, h, song)
    val x = if (wide) r else w / 2f
    val y = if (wide || square != null) h / 2f else r
    val ground = Ground(square ?: Box(0f, 0f, w, h), r)
    val k = (d / 177f).coerceIn(0.5f, 1.6f)
    val ringRadius = r - 9.5f * k
    val coverRadius = ringRadius - 9f * k
    val margin = 9f * k
    val main = (26.5f * k).coerceIn(17f, 38f)
    val step = (18.5f * k).coerceIn(16f, 30f)
    val gap = 5.5f * k.coerceAtMost(1.2f)

    val knobs = ArrayList<Knob>()
    val mainAt = r - margin - main
    knobs += Knob(Tap.TOGGLE, x, y + mainAt, main, main = true)
    val stepAt = r - margin - step
    // As far from each other as from the cover, and never so close that one is hit for the other.
    val apart = maxOf(main + step + gap * 0.85f, maxOf(main, TOUCH / 2f) + maxOf(step, TOUCH / 2f))
    val turn = if (apart < stepAt * 0.92f) asin(apart / stepAt) else 0f
    val steps = song && turn > 0f && d >= 146f
    if (steps) {
        knobs.add(0, Knob(Tap.PREVIOUS, x - stepAt * sin(turn), y + stepAt * cos(turn), step))
        knobs += Knob(Tap.NEXT, x + stepAt * sin(turn), y + stepAt * cos(turn), step)
    }
    // Too small for a button of its own: it sits on the cover and the whole widget is the button.
    val onCover = d < 100f
    if (onCover) knobs[0] = Knob(Tap.TOGGLE, x, y, d * 0.2f, main = true)

    val bites = if (onCover) emptyList() else knobs.map { Bite(it.x - x, it.y - y, it.radius + gap) }
    val lit = 1.9f * sqrt(k)
    val opening = if (onCover) 0f else {
        val outer = if (steps) step else main
        val at = if (steps) stepAt else mainAt
        val clear = outer + gap + lit
        val c = ((ringRadius * ringRadius + at * at - clear * clear) / (2f * ringRadius * at)).coerceIn(-1f, 1f)
        (if (steps) turn else 0f) + acos(c)
    }
    val dots = ring(x, y, ringRadius, pitch = 6.4f * sqrt(k), lit = lit, opening = opening)
    val texts = when {
        square != null -> emptyList()
        wide -> listOf(
            TextStack(
                Box(d + 6f * k, y - r * 0.62f, w - r * 0.42f, y + r * 0.62f),
                titleAndArtist(d), gap = 4f, anchor = 0.5f,
            ),
        )
        else -> listOf(
            TextStack(
                Box(w * 0.14f, d + 2f, w * 0.86f, h - (h - d) * 0.24f),
                titleAndArtist(d), gap = 4f, anchor = 0.5f, align = Align.CENTRE,
            ),
        )
    }.filter { it.box.width >= 56f && it.box.height >= 30f }
    val areas = if (onCover) listOf(Area(Tap.TOGGLE, ground.box)) else areas(ground.box, knobs)
    return WidgetLayout(ground, CoverShape.Disc(x, y, coverRadius, bites), dots, knobs, texts, areas = areas)
}

private fun titleAndArtist(side: Float): List<TextSpec> {
    val top = (side * 0.125f).coerceIn(17f, 34f)
    return listOf(
        TextSpec(Words.TITLE, sizes(top, 14f), 3),
        TextSpec(Words.ARTIST, sizes((top * 0.62f).coerceIn(13f, 18f), 12.5f), 2, quiet = true),
    )
}

/** From [from] down to [to] in small steps. */
private fun sizes(from: Float, to: Float): List<Float> {
    val list = ArrayList<Float>()
    var s = from
    while (s > to) {
        list += s
        s *= 0.92f
    }
    return list + to
}

// ---- Curve: the cover cut along an S, the button in its bend ----

/** The cover's edge in a box one wide and one high. The bend for the button is at six tenths. */
private val S = listOf(
    Cubic(0.90f, 0f, 1.075f, 0.26f, 0.70f, 0.45f, 0.835f, 0.72f),
    Cubic(0.835f, 0.72f, 0.90f, 0.85f, 0.985f, 0.93f, 0.93f, 1f),
)

/** The same for a flat widget: the bend is in the middle, in line with the other buttons. */
private val FLAT_S = listOf(
    Cubic(0.90f, 0f, 1.075f, 0.21f, 0.70f, 0.37f, 0.835f, 0.60f),
    Cubic(0.835f, 0.60f, 0.90f, 0.711f, 0.985f, 0.90f, 0.93f, 1f),
)

private fun curve(w: Float, h: Float, song: Boolean, corner: Float): WidgetLayout {
    val worded = w >= maxOf(h * 1.12f, 210f)
    // Too small for a curve anyone could see: a round cover with the button on it.
    if (!worded && min(w, h) < 92f) return orbit(w, h, song)
    val ground = Ground(Box(0f, 0f, w, h), min(corner, min(w, h) / 2f))
    val k = (h / 212f).coerceIn(0.5f, 1.7f)
    val flat = worded && h < 142f
    val main = (28f * k).coerceIn(20f, 42f).coerceAtMost(min(w, h) * 0.24f)
    val lineGap = (9f * k).coerceIn(7f, 13f)
    val lit = (1.9f * sqrt(k)).coerceAtLeast(1.5f)
    // On its own the cover takes what the button leaves at the right edge.
    val coverWidth = if (worded) min(h * 1.02f, w * 0.53f) else min(w * 0.9f, (w - 8f - main - lineGap) / 0.81f)

    val edge = sampleCurve(if (flat) FLAT_S else S, coverWidth, h, steps = 240)
    val spine = edge.parallel(lineGap)
    val knob = if (flat) {
        val middle = (0 until spine.size).minBy { abs(spine.ys[it] - h / 2f) }
        Knob(Tap.TOGGLE, spine.xs[middle], h / 2f, main, main = true)
    } else {
        val dip = spine.leftmost(minY = h * 0.35f)
        Knob(Tap.TOGGLE, dip.x, dip.y, main, main = true)
    }
    val gap = (7f * k).coerceIn(5f, 9f)
    val cover = CoverShape.Cut(edge.bentAround(listOf(Bite(knob.x, knob.y, main + gap)), fillet = main * 0.62f))
    val inset = (8f * k).coerceAtLeast(6.5f)
    val dots = along(spine, pitch = 6.6f * sqrt(k), lit = lit, from = inset, to = h - inset, around = knob, clear = main + gap * 0.75f + lit, ground = ground)

    val knobs = arrayListOf(knob)
    val texts = ArrayList<TextStack>()
    var length: TextStack? = null
    if (worded) {
        val left = maxOf((0 until spine.size).maxOf { spine.xs[it] } + 14f * k.coerceIn(0.8f, 1.2f), knob.x + main + 10f)
        val pad = (20f * k).coerceIn(12f, 26f)
        val room = w - pad - left
        if (!flat) {
            // Both buttons, as large as there is room for; or else only next.
            val both = room >= 4 * 20f + 6f
            val largest = (20f * k).coerceIn(20f, 27f)
            val step = if (both) min(largest, (room - 6f) / 4f) else largest
            val y = h - pad - step
            if (song && both) {
                val x = left + step
                knobs += Knob(Tap.PREVIOUS, x, y, step)
                knobs += Knob(Tap.NEXT, x + step * 2f + min(6f * k.coerceAtLeast(1f), room - step * 4f), y, step)
            } else if (song && room >= step * 2f) {
                knobs += Knob(Tap.NEXT, left + step, y, step)
            }
            // How long the song is, in the brand's dotted figures, at the end of the row of buttons.
            val used = knobs.drop(1).maxOfOrNull { it.x + it.radius }
            if (used != null) {
                length = TextStack(
                    Box(used + 12f, y - 16f, w - pad, y + 16f),
                    listOf(TextSpec(Words.LENGTH, sizes(19f * k.coerceIn(1f, 1.4f), 16f), 1, quiet = true, cut = false)),
                    gap = 0f, anchor = 0.5f, align = Align.END,
                ).takeIf { it.box.width >= 30f }
            }
            val bottom = if (song) y - step - 8f else h - pad
            texts += TextStack(Box(left, pad - 2f, w - pad, bottom), titleAndArtist(h), gap = 4f * k.coerceAtLeast(0.8f))
        } else {
            // One row high: the buttons go to the right end, as many as leave the title enough room.
            val taps = when {
                !song -> emptyList()
                room - 2 * TOUCH - 10f >= 90f -> listOf(Tap.PREVIOUS, Tap.NEXT)
                room - TOUCH - 8f >= 70f -> listOf(Tap.NEXT)
                else -> emptyList()
            }
            var x = w - pad * 0.7f
            for (tap in taps.reversed()) {
                knobs += Knob(tap, x - TOUCH / 2f, h / 2f, TOUCH / 2f, bare = true)
                x -= TOUCH + 2f
            }
            texts += TextStack(
                Box(left, 8f, if (taps.isEmpty()) w - pad else x - 6f, h - 8f),
                listOf(TextSpec(Words.TITLE, listOf(18f, 17f, 16f, 15f, 14f), 2), TextSpec(Words.ARTIST, listOf(13.5f, 12.5f), 1, quiet = true)),
                gap = 2f, anchor = 0.5f,
            )
        }
    }
    val readable = texts.filter { it.box.width >= 50f && it.box.height >= 24f }
    return WidgetLayout(ground, cover, dots, knobs, readable + listOfNotNull(length), areas = areas(ground.box, knobs))
}

// ---- Lyrics: the line being sung ----

private fun lyrics(w: Float, h: Float, contents: Contents, corner: Float): WidgetLayout {
    // No room for a line of words: a round cover with the button on it.
    if (w < 100f || h < 50f) return orbit(w, h, contents.song)
    val side = min(w, h)
    val ground = Ground(Box(0f, 0f, w, h), min(corner, side / 2f))
    val k = (h / 212f).coerceIn(0.6f, 1.6f)
    val tall = h >= 128f
    // Clear of the round corners, which reach further in the lower the widget is.
    val pad = if (tall) (side * 0.095f).coerceIn(15f, 26f) else min(18f, w * 0.14f)
    val lit = 1.8f * sqrt(k)
    val radius = (22f * k).coerceIn(20f, 28f)
    // The button stands in the top right corner over a tall widget's words, else at the end of the row.
    val besideButton = w - (if (tall) pad else 12f) - radius * 2f - 8f
    val hasButton = tall || besideButton - pad >= 84f
    val knobs = if (!hasButton) emptyList() else {
        listOf(Knob(Tap.TOGGLE, besideButton + 8f + radius + (if (tall) 2f else 0f), if (tall) pad + radius - 2f else h / 2f, radius, main = true))
    }
    val rowOfDots = h >= 76f
    val dotsY = h - if (tall) pad * 0.92f else 13f
    val dots = if (rowOfDots) row(pad, w - pad, dotsY, 7f * sqrt(k), lit) else null
    val texts = ArrayList<TextStack>()

    if (!contents.words || !contents.song) {
        // No words to show: the song's name, over its sound wave in dots.
        val wave = if (tall && contents.song) Box(pad, h * 0.55f, w - pad, h - pad * 0.8f) else null
        val bottom = when {
            wave != null -> wave.top - 8f
            rowOfDots -> dotsY - 9f
            else -> h - 8f
        }
        texts += TextStack(
            Box(pad, if (tall) pad - 1f else 8f, if (hasButton) besideButton - 2f else w - pad, bottom),
            titleAndArtist(h * 1.12f), gap = 3f * k, anchor = if (tall) 0f else 0.5f,
        )
        return WidgetLayout(ground, null, dots, knobs, texts, wave, areas(ground.box, knobs))
    }

    var cover: CoverShape? = null
    var top = 8f
    if (tall) {
        val tile = 30f * k.coerceIn(0.9f, 1.3f)
        val middle = pad + radius - 2f
        cover = CoverShape.Tile(Box(pad, middle - tile / 2f, pad + tile, middle + tile / 2f), tile * 0.28f)
        val name = Box(pad + tile + 10f, middle - tile / 2f - 3f, besideButton, middle + tile / 2f + 3f)
        if (name.width >= 72f) {
            texts += TextStack(name, listOf(TextSpec(Words.SONG, sizes(14f * k.coerceIn(1f, 1.2f), 13f), 1, quiet = true)), gap = 0f, anchor = 0.5f)
        }
        top = middle + maxOf(tile / 2f, radius) + 6f * k
    }
    val big = min(h * 0.137f, (w - 2 * pad) * 0.135f).coerceIn(16f, 54f)
    texts += TextStack(
        Box(pad, top, if (hasButton && !tall) besideButton else w - pad, if (rowOfDots) dotsY - 13f else h - 8f),
        listOf(
            TextSpec(Words.LINE, sizes(big, 14f), 3, most = 6),
            TextSpec(Words.NEXT, sizes((big * 0.56f).coerceIn(14f, 24f), 13f), 2, quiet = true, cut = false),
        ),
        gap = 8f * k, anchor = if (tall) 0f else 0.5f,
    )
    return WidgetLayout(ground, cover, dots, knobs, texts, areas = areas(ground.box, knobs))
}

// ---- Shared ----

/** The buttons' areas, each at least [TOUCH] wide, over one for the rest of the widget; from left to right, as they are read out. */
private fun areas(ground: Box, knobs: List<Knob>): List<Area> =
    listOf(Area(Tap.OPEN, ground)) + knobs.sortedBy { it.x }.map { Area(it.tap, touchBox(ground, it)) }

/** A button's area, moved inside the widget where the button sits close to its edge. */
private fun touchBox(ground: Box, knob: Knob): Box {
    val size = maxOf(TOUCH, knob.radius * 2f)
    val x = if (ground.width < size) ground.centerX else knob.x.coerceIn(ground.left + size / 2f, ground.right - size / 2f)
    val y = if (ground.height < size) ground.centerY else knob.y.coerceIn(ground.top + size / 2f, ground.bottom - size / 2f)
    return Box.around(x, y, min(size, ground.width), min(size, ground.height))
}

private fun unlit(lit: Float) = lit * 0.62f

/**
 * Dots round a circle, clockwise. Without an [opening] the first is at the top; with one they
 * start and end at its two sides, [opening] radians from the bottom.
 */
private fun ring(x: Float, y: Float, radius: Float, pitch: Float, lit: Float, opening: Float = 0f): Dots {
    val turn = (2 * PI).toFloat()
    if (opening <= 0f) {
        // A multiple of four, so there is a dot at the top, the bottom and both sides.
        val n = ((turn * radius / pitch / 4f).roundToInt() * 4).coerceAtLeast(12)
        return Dots(FloatArray(n) { x + radius * sin(turn * it / n) }, FloatArray(n) { y - radius * cos(turn * it / n) }, lit, unlit(lit))
    }
    val sweep = turn - 2 * opening
    val n = (sweep * radius / pitch).roundToInt().coerceAtLeast(6)
    val from = -turn / 2f + opening
    return Dots(
        FloatArray(n + 1) { x + radius * sin(from + sweep * it / n) },
        FloatArray(n + 1) { y - radius * cos(from + sweep * it / n) },
        lit, unlit(lit),
    )
}

private fun row(from: Float, to: Float, y: Float, pitch: Float, lit: Float): Dots {
    val first = from + lit
    val last = to - lit
    val n = ((last - first) / pitch).roundToInt().coerceAtLeast(2)
    return Dots(FloatArray(n + 1) { first + (last - first) * it / n }, FloatArray(n + 1) { y }, lit, unlit(lit))
}

/** How far inside the outline a point is, round corners included. */
private fun Ground.depth(x: Float, y: Float): Float {
    val r = min(corner, min(box.width, box.height) / 2f)
    val dx = maxOf(box.left + r - x, x - (box.right - r))
    val dy = maxOf(box.top + r - y, y - (box.bottom - r))
    if (dx > 0f && dy > 0f) return r - hypot(dx, dy)
    return minOf(x - box.left, box.right - x, minOf(y - box.top, box.bottom - y))
}

/**
 * Dots along a curve that goes down, [from] one height [to] another, evenly spaced on either side
 * of the button that sits on it. Near a round corner of the [ground] the line is shorter.
 */
private fun along(curve: Curve, pitch: Float, lit: Float, from: Float, to: Float, around: Knob, clear: Float, ground: Ground): Dots {
    val xs = ArrayList<Float>()
    val ys = ArrayList<Float>()
    val near = (0 until curve.size).minBy { hypot(curve.xs[it] - around.x, curve.ys[it] - around.y) }
    // Where the line leaves the space round the button, above it and below it.
    val above = (near downTo 0).firstOrNull { hypot(curve.xs[it] - around.x, curve.ys[it] - around.y) >= clear }
    val below = (near until curve.size).firstOrNull { hypot(curve.xs[it] - around.x, curve.ys[it] - around.y) >= clear }
    fun fits(i: Int) = curve.ys[i] in from..to && ground.depth(curve.xs[i], curve.ys[i]) >= lit + 2.2f
    // A home screen may ask for any size, also one with no room for a single dot.
    val top = (0 until curve.size).firstOrNull { fits(it) } ?: return Dots(FloatArray(0), FloatArray(0), lit, unlit(lit))
    val start = curve.at[top]
    val end = curve.at[(0 until curve.size).last { fits(it) }]
    fun piece(first: Float, last: Float) {
        if (last <= first) return
        val length = (last - first) * curve.length
        // On a short piece fewer dots, so they never touch; one alone goes in its middle.
        val n = minOf((length / pitch).roundToInt(), (length / (lit * 2f + 1f)).toInt())
        for (i in 0..n) {
            val p = curve.pointAt(if (n == 0) (first + last) / 2f else first + (last - first) * i / n)
            xs += p.x
            ys += p.y
        }
    }
    if (above != null) piece(start, curve.at[above])
    if (below != null) piece(curve.at[below], end)
    return Dots(xs.toFloatArray(), ys.toFloatArray(), lit, unlit(lit))
}
