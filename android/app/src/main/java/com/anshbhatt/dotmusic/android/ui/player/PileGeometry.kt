package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/*
 * The maths of the Stack player: where each card of the pile lies, and the notch for the buttons.
 */

/**
 * How a card lies in the pile for its place: 0 is the front one, 1 to 3 lie behind it, fanned to
 * the right, and below 0 it is on its way off to the left. Between two places it is on its way
 * from one to the other. Cards turn about the middle of their bottom edge; one that leaves turns
 * about a point below it. The fan can be partly shut: `fan` is 1 when it is open.
 */
class Pile private constructor(
    private val shifts: FloatArray,
    private val lifts: FloatArray,
    private val angles: FloatArray,
    private val sizes: FloatArray,
    private val shades: FloatArray,
) {
    /** To the right, in card widths. */
    fun shift(place: Float, fan: Float = 1f): Float = if (place < 0f) place * LEAVING_SHIFT else among(shifts, place) * fan

    /** Upwards, in card widths: just enough that the cards behind end where the front one does. */
    fun lift(place: Float, fan: Float = 1f): Float = if (place < 0f) 0f else among(lifts, place) * fan

    /** In degrees. */
    fun angle(place: Float, fan: Float = 1f): Float = if (place < 0f) -place * LEAVING_ANGLE else among(angles, place) * fan

    fun size(place: Float): Float = if (place < 0f) 1f else among(sizes, place)

    /** How much a card is darkened by the ones on it. */
    fun shade(place: Float): Float = if (place < 0f) 0f else among(shades, place)

    /** How far the open fan of [width] x [height] dp cards reaches past the front one, to the right. */
    fun reach(width: Float, height: Float): Float = (1..BEHIND).maxOf { place ->
        val turn = Math.toRadians(angles[place].toDouble())
        // The outermost point is on the round top right corner.
        val across = (width / 2f - CORNER) * cos(turn) + (height - CORNER) * sin(turn) + CORNER
        shifts[place] * width + sizes[place] * across.toFloat() - width / 2f
    }

    private fun among(steps: FloatArray, place: Float): Float {
        val p = place.coerceIn(0f, BEHIND.toFloat())
        val i = floor(p).toInt().coerceAtMost(BEHIND - 1)
        return steps[i] + (steps[i + 1] - steps[i]) * (p - i)
    }

    companion object {
        /** How many cards show behind the front one. */
        const val BEHIND = 3

        /** The cards' rounding, in dp. */
        const val CORNER = 28f

        /** How far a card that flies off turns, and the point it turns about, in card heights from its top. */
        private const val LEAVING_ANGLE = -11f
        const val LEAVING_PIVOT = 1.4f

        /** How far a card has to go to be gone, in card widths. */
        private const val LEAVING_SHIFT = 1.05f

        /** The pile that fills the top of the screen: big cards, all of one size, that lean out over the screen's right edge. */
        val Big = Pile(
            shifts = floatArrayOf(0f, 0.039f, 0.070f, 0.096f),
            lifts = floatArrayOf(0f, 0.029f, 0.056f, 0.081f),
            angles = floatArrayOf(0f, 3.8f, 7.4f, 10.8f),
            sizes = floatArrayOf(1f, 1f, 1f, 1f),
            shades = floatArrayOf(0f, 0.20f, 0.38f, 0.52f),
        )

        /** The pile for a low space: it lies on the page with all of its fan showing, and no card higher than the front one. */
        val Small = Pile(
            shifts = floatArrayOf(0f, 0.052f, 0.1f, 0.144f),
            lifts = floatArrayOf(0f, 0.029f, 0.047f, 0.057f),
            angles = floatArrayOf(0f, 4.5f, 8.8f, 12.8f),
            sizes = floatArrayOf(1f, 0.93f, 0.87f, 0.82f),
            shades = floatArrayOf(0f, 0.22f, 0.4f, 0.55f),
        )

        /** The card after the last one shows up only as it moves in; one that has left is not drawn. */
        fun alpha(place: Float): Float = when {
            place <= -1f -> 0f
            place > BEHIND -> (BEHIND + 1 - place).coerceIn(0f, 1f)
            else -> 1f
        }

        /** How far the middle of a [width] x [height] card travels until it is gone: a finger moves it that far, too. */
        fun travel(width: Float, height: Float): Float =
            width * LEAVING_SHIFT + height * (LEAVING_PIVOT - 0.5f) * sin(Math.toRadians(-LEAVING_ANGLE.toDouble())).toFloat()
    }
}

/**
 * The notch at the bottom of a card [width] wide, and the three buttons in it. Its [middle] is that
 * far from the card's left side, and the card keeps a foot of at least [foot] beside it. In dp.
 */
@Immutable
class PileNotch(
    width: Float,
    private val middle: Float = width / 2f,
    foot: Float = (width * 0.16f).coerceIn(34f, 48f),
) {
    val play: Float
    val step: Float

    /** Half its width. */
    val half: Float

    init {
        val room = minOf(middle, width - middle) - foot
        play = if (room >= 84f) 60f else 56f
        step = if (room >= 84f) 48f else 44f
        half = minOf(room, play / 2f + step + 12f)
    }

    val height = play + GAP * 2

    /** From its middle to that of a side button: halfway between the play button and the edge. */
    val stepX = (play / 2f + half) / 2f

    /** The notch's edge, from the card's bottom edge round the buttons and back, for a card [height] dp high at [scale] pixels to a dp. */
    fun edge(height: Float, scale: Float): Path = Path().apply {
        val left = middle - half
        val right = middle + half
        val top = height - this@PileNotch.height
        fun corner(x: Float, y: Float, radius: Float, from: Float, sweep: Float) =
            arcTo(Rect(Offset(x * scale, y * scale), radius * scale), from, sweep, false)
        corner(left - FOOT, height - FOOT, FOOT, 90f, -90f)
        corner(left + SHOULDER, top + SHOULDER, SHOULDER, 180f, 90f)
        corner(right - SHOULDER, top + SHOULDER, SHOULDER, 270f, 90f)
        corner(right + FOOT, height - FOOT, FOOT, 180f, -90f)
    }

    /**
     * What is cut out of the pile: the notch and the space under it, which widens, so that a card
     * that tilts as it leaves is not cut off with a step.
     */
    fun hole(height: Float, scale: Float): Path = edge(height, scale).apply {
        val reach = half + FOOT + BELOW * 3f
        lineTo((middle + reach) * scale, (height + BELOW) * scale)
        lineTo((middle - reach) * scale, (height + BELOW) * scale)
        close()
    }

    companion object {
        /** Between the play button and the notch's edge. */
        const val GAP = 8f

        /** How round the notch is at its top, and where it meets the card's bottom edge. */
        private const val SHOULDER = 32f
        const val FOOT = 12f
        private const val BELOW = 24f
    }
}

/**
 * Where the front card of the pile shows, and how far the [fan] reaches past it, to the right. A
 * big pile runs [over] the left and the top of that, so its cards have no edge there. In dp.
 */
@Immutable
data class PilePlace(val left: Float, val top: Float, val width: Float, val height: Float, val fan: Float, val over: Float = 0f) {
    val bottom: Float get() = top + height
    val big: Boolean get() = over > 0f
    val cards: Pile get() = if (big) Pile.Big else Pile.Small

    /** The middle of the buttons, from [left]: that of the front card, or of the whole screen under a big pile. */
    val middle: Float get() = if (big) (width + fan) / 2f else width / 2f

    fun notch(): PileNotch = if (big) PileNotch(width, middle, foot = 24f) else PileNotch(width)
}

/**
 * How Stack shares out the upper part of an upright screen, [width] x [height] dp: the front card
 * is flush with its top and its left side, the fan runs off its right one. Under them come the
 * title ([words] high), the progress line and the small buttons, with even air between. In dp.
 */
@Immutable
class StackPlan(width: Float, height: Float, words: Float) {
    val pile: PilePlace

    /** Air above the title, above the line and above the row of buttons. */
    val overWords: Float
    val overLine: Float
    val overRow: Float

    init {
        // Not much higher than wide, or too little of a square cover is left.
        val card = (width - FAN).coerceAtLeast(minOf(LEAST_CARD, width - LEAST_FAN))
        val high = minOf(roomFor(height, words), height * 0.71f, card * 1.7f)
        pile = PilePlace(0f, 0f, card, high, fan = width - card, over = Pile.CORNER)
        val gap = (height - high - (words + LINE + ROW) + OWN) / 4f
        overWords = gap - 7f
        overLine = gap - 20f
        overRow = gap - 12f
    }

    companion object {
        /** From the sides to the pile, the line and the round buttons in a low space. */
        const val SIDE = 14f

        /** The progress line with its times under it, or beside it, and the row of small buttons. */
        const val LINE = 50f
        const val LINE_BESIDE = 32f
        const val ROW = 44f

        /**
         * What a big pile's fan shows of itself: the front card ends right between the two round
         * buttons on the right. On a narrow screen the card needs more, for the buttons in its notch.
         */
        private const val FAN = 70f
        private const val LEAST_FAN = 46f
        private const val LEAST_CARD = 274f

        /** The air to be seen between the parts, at least, and how much of it they bring with them. */
        private const val LEAST_GAP = 24f
        private const val OWN = 57f

        /** Down to the front card in a low space: clear of the round buttons. */
        private const val TOP = 70f
        private const val MIN_GAP = 8f

        /** A card narrower than this has no room for the three buttons. */
        private const val LEAST = 200f

        /** Whether a space is too low for a big pile, as when another app shares the screen. Its top [roof] dp are under the status bar. */
        fun tooLow(height: Float, words: Float, roof: Float): Boolean = roomFor(height, words) < maxOf(240f, roof + 200f)

        /** In a low space the pile has all there is between the round buttons and the progress line. */
        fun low(width: Float, height: Float): PilePlace {
            val room = height - TOP - LINE_BESIDE - MIN_GAP * 2
            fun heightOf(w: Float) = minOf(room, w * 1.2f)
            var w = minOf(width - SIDE * 2, (room * 1.15f).coerceAtLeast(LEAST))
            while (w > 120f && w + Pile.Small.reach(w, heightOf(w)) > width - SIDE * 2) w -= 0.5f
            val h = heightOf(w)
            val fan = Pile.Small.reach(w, h)
            return PilePlace((width - w - fan) / 2f, TOP + (room - h) / 2f, w, h, fan)
        }

        /** What the title, the line and the row leave for a big pile. */
        private fun roomFor(height: Float, words: Float) = height - (words + LINE + ROW) + OWN - LEAST_GAP * 4f
    }
}
