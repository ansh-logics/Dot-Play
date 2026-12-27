package com.anshbhatt.dotmusic.android.ui.pod

import com.anshbhatt.dotmusic.android.data.Song
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot

/** Every place you can be on the Pod. */
sealed interface PodPage {
    data object Main : PodPage
    data object Music : PodPage
    data object Playlists : PodPage
    data object LikedSongs : PodPage
    data object Artists : PodPage
    data object Albums : PodPage
    data object History : PodPage
    data object ForYou : PodPage
    data class Shelf(val index: Int, val title: String) : PodPage
    data object Moods : PodPage
    data class Mood(val id: String, val label: String) : PodPage
    data class Playlist(val id: String, val title: String) : PodPage
    data class Artist(val id: String, val name: String) : PodPage
    data object Search : PodPage
    data object Settings : PodPage
    data object NowPlaying : PodPage
    data class SongActions(val song: Song) : PodPage
}

/** One level of the menu stack: which page, which row is highlighted, which row is at the top of the window. */
data class PodFrame(val page: PodPage, val selected: Int = 0, val top: Int = 0)

object PodNav {
    /** Move the highlight by [delta] rows in a list of [count] rows showing [visibleRows] at once.
     *  Clamps to 0..count-1 (no wrap). Keeps the highlight inside the window: if selected < top -> top = selected;
     *  if selected >= top + visibleRows -> top = selected - visibleRows + 1. top is clamped to 0..max(0, count-visibleRows).
     *  count == 0 -> returns frame with selected = 0, top = 0. */
    fun move(frame: PodFrame, delta: Int, count: Int, visibleRows: Int): PodFrame =
        select(frame, frame.selected + delta, count, visibleRows)

    /** Jump the highlight to [index] (e.g. a direct tap), with the same clamping/window rules as move. */
    fun select(frame: PodFrame, index: Int, count: Int, visibleRows: Int): PodFrame {
        if (count <= 0) return frame.copy(selected = 0, top = 0)
        val safeVisible = visibleRows.coerceAtLeast(1)
        val newSelected = index.coerceIn(0, count - 1)
        var newTop = frame.top
        if (newSelected < newTop) newTop = newSelected
        if (newSelected >= newTop + safeVisible) newTop = newSelected - safeVisible + 1
        val maxTop = maxOf(0, count - safeVisible)
        newTop = newTop.coerceIn(0, maxTop)
        return frame.copy(selected = newSelected, top = newTop)
    }

    /** The big letter shown while spinning fast through a list: first char of [title] uppercased if it is a letter A-Z,
     *  '#' for digits/other, null for blank. Leading "The " is ignored ("The Local Train" -> 'L'). */
    fun indexLetter(title: String): Char? {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return null
        val effective = if (trimmed.startsWith("the ", ignoreCase = true)) {
            trimmed.substring(4).trimStart()
        } else {
            trimmed
        }
        val first = effective.firstOrNull() ?: return null
        val upper = first.uppercaseChar()
        return if (upper in 'A'..'Z') upper else '#'
    }
}

/** Menu stack with the usual Pod behaviour. Immutable; every op returns a new stack. */
data class PodStack(val frames: List<PodFrame> = listOf(PodFrame(PodPage.Main))) {
    val current: PodFrame get() = frames.last()

    fun push(page: PodPage): PodStack = copy(frames = frames + PodFrame(page))

    fun pop(): PodStack = if (frames.size > 1) copy(frames = frames.dropLast(1)) else this

    fun home(): PodStack = copy(frames = listOf(frames.first()))

    fun replaceCurrent(frame: PodFrame): PodStack = copy(frames = frames.dropLast(1) + frame)

    val canGoBack: Boolean get() = frames.size > 1
}

/** Spin acceleration: rows to move for one wheel detent, from how fast the wheel turns (degrees per second, absolute). */
object WheelAccel {
    const val DETENT_DEG = 18f

    fun rowsPerDetent(degPerSec: Float): Int {
        val speed = abs(degPerSec)
        return when {
            speed < 400f -> 1
            speed < 900f -> 2
            else -> 4
        }
    }
}

/** Gesture classification, linear drag stepping, and fling decay for the click wheel. */
object WheelGesture {
    enum class Mode { UNDECIDED, ROTARY, LINEAR }

    /** Decide how a drag on the wheel should scroll, from the finger's total movement (vx, vy) since touch-down and the
     *  touch-down point relative to the wheel centre (px, py). If the movement is shorter than minMovePx -> UNDECIDED.
     *  Otherwise split it into a radial part (along the line from the centre to the touch point) and a tangential part
     *  (perpendicular to it). tangential >= 0.8 * radial -> ROTARY, else LINEAR. If the touch point is within
     *  0.15 * radius of the centre (no meaningful radial direction) -> LINEAR. */
    fun decide(vx: Float, vy: Float, px: Float, py: Float, radius: Float, minMovePx: Float): Mode {
        if (hypot(vx, vy) < minMovePx) return Mode.UNDECIDED
        val pLen = hypot(px, py)
        if (pLen <= 0.15f * radius || pLen == 0f) return Mode.LINEAR
        val rx = px / pLen
        val ry = py / pLen
        val radial = abs(vx * rx + vy * ry)
        val tangential = abs(vx * ry - vy * rx)
        return if (tangential >= 0.8f * radial) Mode.ROTARY else Mode.LINEAR
    }

    /** Rows for a straight drag: one row per [rowPx] of vertical movement; finger moving DOWN = +rows. Returns (rows, leftover px). */
    fun linearRows(accumulatedPx: Float, dy: Float, rowPx: Float): Pair<Int, Float> {
        if (rowPx <= 0f) return 0 to accumulatedPx
        val total = accumulatedPx + dy
        val rows = (total / rowPx).toInt()
        return rows to (total - rows * rowPx)
    }

    /** Fling decay: new speed after dt seconds with friction k (speed * exp(-k * dt)). */
    fun decay(speed: Float, dtSec: Float, k: Float = 3.5f): Float = speed * exp(-k * dtSec)
}

/** What the centre button cycles through on Now Playing. The wheel controls volume in NORMAL, seeks in SCRUB,
 *  scrolls lyrics/queue in LYRICS/UP_NEXT. */
enum class NowPlayingMode {
    NORMAL, SCRUB, LYRICS, UP_NEXT;

    fun next(): NowPlayingMode = when (this) {
        NORMAL -> SCRUB
        SCRUB -> LYRICS
        LYRICS -> UP_NEXT
        UP_NEXT -> NORMAL
    }
}

/** The wheel letter picker used by Search. */
object PodLetters {
    const val SPACE = "␣"
    const val DELETE = "⌫"
    const val KEYBOARD = "⌨"
    private const val MAX_LENGTH = 40

    /** "A".."Z", then "0".."9", then SPACE, DELETE, KEYBOARD (39 keys). */
    val KEYS: List<String> =
        ('A'..'Z').map { it.toString() } +
            ('0'..'9').map { it.toString() } +
            listOf(SPACE, DELETE, KEYBOARD)

    /** Applies a key to the query: a letter/digit is appended (letters uppercase as given), SPACE appends " "
     *  (but never two spaces in a row and never a leading space), DELETE removes the last char (no-op on ""),
     *  KEYBOARD returns the query unchanged (the UI opens the phone keyboard). Max length 40 (extra chars ignored). */
    fun apply(query: String, key: String): String = when (key) {
        DELETE -> if (query.isEmpty()) query else query.dropLast(1)
        KEYBOARD -> query
        SPACE -> if (query.isEmpty() || query.endsWith(' ') || query.length >= MAX_LENGTH) query else "$query "
        else -> if (query.length >= MAX_LENGTH) query else query + key
    }
}

/** Seek/volume helpers for the wheel. */
object PodScrub {
    /** One detent of seeking: 2% of duration, at least 1000 ms, at most 10_000 ms. duration <= 0 -> 0. */
    fun seekStepMs(durationMs: Long): Long {
        if (durationMs <= 0L) return 0L
        return (durationMs / 50L).coerceIn(1_000L, 10_000L)
    }

    /** Clamp a target position to 0..duration (duration <= 0 -> 0). */
    fun clampPosition(target: Long, durationMs: Long): Long {
        if (durationMs <= 0L) return 0L
        return target.coerceIn(0L, durationMs)
    }

    /** Volume steps: new index after moving [delta] detents on a stream with [max] steps; clamps 0..max. */
    fun volumeIndex(current: Int, delta: Int, max: Int): Int {
        if (max <= 0) return 0
        return (current + delta).coerceIn(0, max)
    }
}

/** Circular 26-letter dial around the click wheel for retro typing. */
object PodDial {
    val LETTERS: List<String> = ('A'..'Z').map { it.toString() }
    private const val STEP_DEG = 360f / 26f

    /** Letter under a ring angle in degrees (0 = right, 90 = down, screen coordinates, any value, normalised to 0..360).
     *  'A' is centred at the top (270°), letters go CLOCKWISE, each spans 360/26 degrees. */
    fun letterAt(angleDeg: Float): String {
        val shifted = (((angleDeg - 270f + STEP_DEG / 2f) % 360f) + 360f) % 360f
        val idx = (shifted / STEP_DEG).toInt().coerceIn(0, LETTERS.lastIndex)
        return LETTERS[idx]
    }

    /** Centre angle (degrees, 0..360) of a letter, for drawing. */
    fun angleOf(letter: String): Float {
        val idx = LETTERS.indexOf(letter.uppercase()).coerceAtLeast(0)
        val raw = 270f + idx * STEP_DEG
        return ((raw % 360f) + 360f) % 360f
    }
}
