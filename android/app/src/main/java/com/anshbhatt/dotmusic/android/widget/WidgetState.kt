package com.anshbhatt.dotmusic.android.widget

import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.data.lyrics.LyricRow
import com.anshbhatt.dotmusic.android.data.lyrics.LyricsParse
import com.anshbhatt.dotmusic.android.data.lyrics.RowKind

/** Our home screen widgets; [usual] is the size they have on most phones, for when the launcher doesn't say. */
enum class WidgetKind(val usual: Place) {
    DOT(Place(82f, 100f)),
    PILL(Place(372f, 100f)),
    MATRIX(Place(177f, 212f)),
    ORBIT(Place(177f, 212f)),
    CURVE(Place(372f, 212f)),
    LYRICS(Place(372f, 212f)),
}

/** The words on the Lyrics widget. [sung] is false while [line] is still to come. */
data class Singing(val line: String, val next: String?, val sung: Boolean)

/** What the widgets show. Plain data: no player and no pictures in here. */
data class WidgetState(
    /** Null when nothing was ever played. */
    val song: Song? = null,
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    /** 0 when it isn't known. */
    val durationMs: Long = 0L,
    val singing: Singing? = null,
) {
    val contents: Contents get() = Contents(song = song != null, words = singing != null)
}

/**
 * What can be seen of a [WidgetState]. As long as it stays the same there is nothing to draw:
 * the song moves on all the time, but a widget only changes when its next dot lights up.
 */
data class Frame(val song: Song?, val playing: Boolean, val lit: Int, val singing: Singing?)

fun WidgetState.frame(kind: WidgetKind, dots: Int) = Frame(
    song = song,
    playing = playing,
    lit = if (song == null) 0 else litDots(positionMs, durationMs, dots),
    singing = singing.takeIf { kind == WidgetKind.LYRICS },
)

/**
 * How many of [count] dots are lit. Every dot stands for an equal part of the song and lights up
 * when that part begins, so a song starts with one dot and ends with all of them.
 */
fun litDots(positionMs: Long, durationMs: Long, count: Int): Int {
    if (count <= 0) return 0
    if (durationMs <= 0L || positionMs <= 0L) return 1
    return (positionMs * count / durationMs + 1).coerceAtMost(count.toLong()).toInt()
}

/** How long until the next of [count] dots lights up; null when there is none to wait for. */
fun untilNextDot(positionMs: Long, durationMs: Long, count: Int): Long? {
    if (durationMs <= 0L) return null
    val lit = litDots(positionMs, durationMs, count)
    if (lit >= count) return null
    // Rounded up: at that moment litDots has to say one more.
    val at = (lit * durationMs + count - 1) / count
    return (at - positionMs).coerceAtLeast(1L)
}

/**
 * The words at [seconds]: the line being sung, or before it starts and in a long break the one
 * that comes next. Null for lyrics without times.
 */
fun singingAt(rows: List<LyricRow>, seconds: Double): Singing? {
    if (rows.none { it.kind == RowKind.LINE && it.start > 0.0 }) return null
    val active = LyricsParse.activeRowIndex(rows, seconds)
    val sung = rows.getOrNull(active)?.kind == RowKind.LINE
    val from = if (sung) active else active + 1
    val lines = rows.subList(from.coerceIn(0, rows.size), rows.size).mapNotNull { words(it) }
    val line = lines.firstOrNull()
        // After the last line it stays until the song ends.
        ?: return rows.mapNotNull { words(it) }.lastOrNull()?.let { Singing(it, null, sung = false) }
    return Singing(line, lines.getOrNull(1), sung)
}

/** How long until the words change; null after the last line. */
fun untilNextWords(rows: List<LyricRow>, seconds: Double): Long? =
    rows.firstOrNull { it.start > seconds }?.let { ((it.start - seconds) * 1000).toLong() + 1 }

private fun words(row: LyricRow): String? =
    row.line?.text?.trim()?.takeIf { row.kind == RowKind.LINE && it.isNotEmpty() }

/** The whole widget in words, for screen readers. */
fun WidgetState.spoken(): String {
    val song = song ?: return "dot(.)music, nothing played yet"
    val by = if (song.artist.isBlank()) song.title else "${song.title} by ${song.artist}"
    return "$by, ${if (playing) "playing" else "paused"}"
}

/** What a screen reader says for a place to tap; [alone] when it is the only one, so has to say it all. */
fun WidgetState.spoken(tap: Tap, kind: WidgetKind, alone: Boolean): String {
    val does = if (playing) "Pause" else "Play"
    return when (tap) {
        Tap.OPEN -> {
            val line = singing?.takeIf { kind == WidgetKind.LYRICS && it.sung }?.line
            if (line == null) spoken() else "${spoken()}. $line"
        }
        Tap.TOGGLE -> if (alone) "${spoken()}. $does" else does
        Tap.PREVIOUS -> "Previous song"
        Tap.NEXT -> "Next song"
    }
}

/**
 * Keeps drawings about [every] milliseconds apart. After a calm moment one may come early, down to
 * [least]: the lines of a song don't come at even times.
 */
class Pace(private val every: Long = 2_000L, private val least: Long = 900L) {
    private var last = Long.MIN_VALUE / 2
    private var due = Long.MIN_VALUE / 2

    fun drew(now: Long) {
        due = maxOf(due, now) + every
        last = now
    }

    /** How long to wait at [now] before the next one. */
    fun wait(now: Long): Long = maxOf(due - every, last + least, now) - now
}
