package com.anshbhatt.dotmusic.android.ui.player

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Where everything goes in the designs whose lyrics are part of the shape (Loop, Horizon and Dots here,
 * the S-Curve in FlowPlan), in dp. Text stands on baselines. A page has two states: shut, and open with the lyrics pulled up
 * into it. From one to the other everything only moves, so all of it is worked out once.
 *
 * The buttons and the words stand on the bottom of the screen and the cover gets the rest, so play
 * and the progress line stay under the thumb on every phone, also while the lyrics are open.
 */

/** A measure on the shut page and on the open one. */
data class Glide(val shut: Float, val open: Float) {
    fun at(v: Float): Float = shut + (open - shut) * v

    /** How far it moves. */
    val by: Float get() = open - shut
}

/** What a page has to fit into: its size, what the phone keeps at the top ([roof]) and at the bottom ([floor]), and how large text is set. */
data class PageRoom(val w: Float, val h: Float, val roof: Float, val floor: Float, val text: Float = 1f) {
    /** 1 on a tall phone and less on a low one: there the gaps and the round parts give way first. */
    val ease: Float = ((h - roof - floor) / 847f).coerceIn(0.72f, 1f)
    val bottom: Float get() = h - floor

    /** Under the round buttons at the top. */
    val underButtons: Float get() = roof + PAGE_TOP + 44f

    internal companion object {
        const val PAGE_TOP = 20f
        const val SIDE = 22f

        /** Half the progress line's thickness: its round ends stop at the page's edge. */
        const val CAP = CurveRoom.LINE / 2f
    }
}

/**
 * The big place on the page. The title has it until the singing starts; then the line being sung
 * takes it, with [first] as the baseline of its first row.
 */
data class WordsPlace(val first: Float, val text: Float) {
    val title: Float get() = first + 2f
    val artist: Float get() = title + 29f * text

    /** The title and the artist in one row, out of the way of the words. */
    val small: Float get() = first - 16f - 21f * text

    /** The line after the one being sung, when each of them is one row. */
    val next: Float get() = first + LINE_STEP * text

    companion object {
        const val SIZE = 28f
        const val ROW = 35f

        /** Between two lines, on top of the height of a row. */
        const val GAP = 19f
        const val LINE_STEP = ROW + GAP
        const val TITLE = 38f
        const val SMALL = 16f
    }
}

/** Where all the lyrics are on the open page; the line being sung stands on [first], [share] of the way down. */
data class ListPlace(val top: Float, val bottom: Float, val share: Float = 0.37f) {
    /** A little above the middle: more of what comes than of what was. */
    val first: Float = top + (bottom - top) * share
    val height: Float get() = bottom - top
}

/** What the page's frame and its words need to know of a plan. */
interface ShapePlan {
    val w: Float
    val words: WordsPlace
    val list: ListPlace

    /** Where the big place starts and how wide it is: from one side of the page to the other, unless the shape needs a part of that. */
    val left: Float get() = PageRoom.SIDE
    val width: Float get() = w - 2f * PageRoom.SIDE

    /** The widest a row of the lyrics may be. */
    val rowWidth: Float get() = width

    /** The size of the title there. */
    val titleSize: Float get() = WordsPlace.TITLE

    /** The screen is too low for it, as in half a split screen. */
    val tooLow: Boolean

    /** How far a finger pulls the words up, from their place on the page to the one in the picture. */
    val carry: Float get() = words.first - list.first
}

/** A straight piece, a full turn round the play button, and a straight piece again. */
class LoopPlan(room: PageRoom) : ShapePlan {
    private val k = room.ease
    private val t = room.text
    override val w: Float = room.w
    val middle: Float = w / 2f

    /** Radii: the turn in the line, the play button in it, and the hole both need in the cover. */
    val loop: Float = LOOP * k
    val play: Float = (42f * k).coerceAtLeast(32f)
    val hole: Float = loop + GAP
    val bend: Float = 18f * k

    /** The row of buttons, and the size of the two that skip. */
    val row: Float = room.bottom - 81f * k
    val step: Float = (56f * k).coerceAtLeast(48f)
    val nextX: Float = w - PageRoom.SIDE - step / 2f
    val previousX: Float = nextX - step - 12f

    /** From one quiet button to the next: they share what the two big ones leave. */
    val quiet: Float = ((previousX - step / 2f - 22f - FIRST_ICON) / 4f).coerceAtMost(47.5f)
    fun quietX(i: Int): Float = FIRST_ICON + quiet * i

    override val words = WordsPlace(first = row - 48f * k - WordsPlace.LINE_STEP * t, text = t)

    /** The straight part of the line. */
    val line = Glide(shut = words.small - 59f * k - 12f * t, open = row - 54f - 40f * k)

    /** The cover's lower edge. */
    val edge: Float get() = line.shut - GAP
    override val list = ListPlace(top = room.underButtons + 20f, bottom = line.open - loop - hole - 10f)
    override val tooLow: Boolean = line.shut - loop - hole < room.underButtons + 8f || list.height < 150f

    companion object {
        const val LOOP = 60f

        /** From the cover's edge to the middle of the line. */
        const val GAP = 14f

        /** The middle of an icon whose left side is on the page's edge. */
        const val FIRST_ICON = 33.5f
    }
}

/** The song's way through Loop, in pixels: [line] is the height of its straight parts, [dp] pixels to a dp. */
fun loopLine(w: Float, line: Float, loop: Float, side: Float, dp: Float): Curve {
    val middle = w / 2f
    val from = side + PageRoom.CAP
    val straight = 24
    val round = 120
    val xs = FloatArray(straight * 2 + round + 1)
    val ys = FloatArray(xs.size)
    var k = 0
    fun add(x: Float, y: Float) {
        xs[k] = x * dp
        ys[k++] = y * dp
    }
    for (i in 0 until straight) add(from + (middle - from) * i / straight, line)
    // From its lowest point up the right side, over the top and down on the left.
    for (i in 0..round) {
        val a = PI.toFloat() * (0.5f - 2f * i / round)
        add(middle + loop * cos(a), line - loop + loop * sin(a))
    }
    for (i in 1..straight) add(middle + (w - from - middle) * i / straight, line)
    return Curve(xs, ys)
}

/** The three arcs round the loop's hole: where the bends in the cover's edge have their middles, and where they meet the hole. */
class LoopHole(loop: Float, hole: Float, bend: Float) {
    private val gap = hole - loop

    /** The bends' middles, seen from the middle of the hole: this far to each side, and this far down. */
    val dx: Float
    val dy: Float = loop - gap - bend

    /** In degrees, clockwise from the right: where the right bend meets the hole. */
    val meets: Float

    init {
        val reach = hole + bend
        dx = sqrt(reach * reach - dy * dy)
        meets = atan2(dy, dx) * 180f / PI.toFloat()
    }
}

/** The song along the edge of a planet that the words stand on. */
class HorizonPlan(room: PageRoom) : ShapePlan {
    private val k = room.ease
    private val t = room.text
    override val w: Float = room.w
    val middle: Float = w / 2f

    /** The row of buttons. */
    val row = Glide(shut = room.bottom - 79f * k, open = room.bottom - 51f * k)
    override val words = WordsPlace(first = row.shut - 44f * k - WordsPlace.LINE_STEP * t, text = t)
    val planet = Planet(w, play = (39f * k).coerceAtLeast(31f), step = (56f * k).coerceAtLeast(48f), sky = 31f * k)

    /** The planet's highest point. Everything on it goes with it. */
    val top: Glide = (words.small - 12f * t - 34f * k - planet.depth).let { Glide(it, it + 100f * k) }
    override val list = ListPlace(top = room.underButtons + 20f, bottom = top.open - 30f * k)
    override val tooLow: Boolean = top.shut < room.underButtons + 50f || list.height < 150f
}

/** The planet's edge and what stands along it; heights are from its highest point down. */
class Planet(
    val w: Float,
    val play: Float,
    val step: Float,
    sky: Float,
    side: Float = PageRoom.SIDE,
    most: Float = 84f,
    /** From the planet's edge to the middle of the line. */
    gap: Float = 16f,
) {
    val radius: Float
    val line: Float

    /** Where the cover ends at the sides of the screen. */
    val sides: Float
    val playY: Float = gap + sky + play
    val stepX: Float = play + step / 2f + 27f
    val stepY: Float

    /** Where the line starts and ends. */
    val ends: Float
    val from: Float = side + PageRoom.CAP

    init {
        val half = w / 2f
        // The same bow on every width, but on a wide screen it must not take the whole cover.
        val drop = (w * 0.1837f).coerceAtMost(most)
        radius = (half * half + drop * drop) / (2f * drop)
        line = radius - gap
        sides = radius - sqrt(radius * radius - (half + 3f) * (half + 3f))
        ends = radius - sqrt(line * line - (half - from) * (half - from))
        val through = radius - playY
        stepY = radius - through * cos(asin(stepX / through))
    }

    /** The lowest of the buttons that skip. */
    val depth: Float get() = stepY + step / 2f

    /** The song's way along the planet's edge, in pixels; [top] is its highest point. */
    fun line(top: Float, dp: Float, points: Int = 120): Curve {
        val reach = asin((w / 2f - from) / line)
        val xs = FloatArray(points + 1)
        val ys = FloatArray(points + 1)
        for (i in 0..points) {
            val a = -reach + 2f * reach * i / points
            xs[i] = (w / 2f + line * sin(a)) * dp
            ys[i] = (top + radius - line * cos(a)) * dp
        }
        return Curve(xs, ys)
    }
}

/** The cover printed in dots that come loose at the bottom; the last row of them is the song. */
class DotsPlan(room: PageRoom) : ShapePlan {
    private val k = room.ease
    private val t = room.text
    override val w: Float = room.w
    val row: Float = room.bottom - 79f * k
    val play: Float = (36f * k).coerceAtLeast(30f)
    val step: Float = (56f * k).coerceAtLeast(48f)
    val buttons: Float = row - 12f - 18f * k - play
    override val words = WordsPlace(first = buttons - play - 18f - WordsPlace.LINE_STEP * t, text = t)

    /** The song's dots. */
    val line = Glide(shut = words.small - 43f - 22f * k, open = buttons - play - 31f - 37f * k)
    val print = DotPrint(
        w = w,
        solid = Glide(shut = room.roof + (line.shut - room.roof) * 0.4187f, open = room.roof + 64f),
        ahead = Glide(shut = room.roof + (line.shut - room.roof) * 0.744f, open = room.roof + 64f + 78f * k),
        played = Glide(shut = line.shut - 16f, open = room.roof + 64f + 128f * k),
    )
    override val list = ListPlace(top = print.played.open + 10f, bottom = line.open - 39f)
    override val tooLow: Boolean = print.solid.shut < room.underButtons || list.height < 150f
}

/**
 * The dots the cover ends in. It is whole down to [solid]; from there each row's dots are smaller,
 * until they are gone at [played] where the song has been and at [ahead] where it hasn't.
 */
class DotPrint(val w: Float, val solid: Glide, val ahead: Glide, val played: Glide, side: Float = PageRoom.SIDE) {
    /** The middle of the first dot, and how many there are to the other side. */
    val from: Float = side + 5f
    val count: Int = ((w - from * 2f) / PITCH).roundToInt() + 1
    val pitch: Float = (w - from * 2f) / (count - 1)
    val rowStep: Float = pitch * 0.866f
    private val largest = pitch * 0.6f

    /** A dot's place in a row; every other row is moved by half a dot. */
    fun x(i: Int, row: Int): Float = from + i * pitch + if (row % 2 == 1) pitch / 2f else 0f
    fun y(row: Int, v: Float): Float = solid.at(v) + row * rowStep

    /** How large the dot at [x], [y] is while the song is at [knob]; 0 where there is none. */
    fun radius(x: Float, y: Float, knob: Float, v: Float): Float {
        val share = smooth((knob + 40f - x) / 80f)
        val end = ahead.at(v) + (played.at(v) - ahead.at(v)) * share
        val top = solid.at(v)
        val left = 1f - ((y - top - 6f) / (end - top - 6f)).coerceIn(0f, 1f)
        val r = largest * left.pow(0.6f)
        return if (r > 1.6f) r else 0f
    }

    companion object {
        const val PITCH = 23.87f
    }
}

/** 0 to 1 with a soft start and a soft end. */
internal fun smooth(x: Float): Float {
    val c = x.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

/** The same, but calmer at both ends and quicker in between. */
internal fun glide(x: Float): Float {
    val c = x.coerceIn(0f, 1f)
    if (c < 0.5f) return 4f * c * c * c
    val back = 2f - 2f * c
    return 1f - back * back * back / 2f
}

/** Where [x] is between [from] and [to], 0 to 1. */
internal fun part(x: Float, from: Float, to: Float): Float = ((x - from) / (to - from)).coerceIn(0f, 1f)
