package com.anshbhatt.dotmusic.android.ui

import com.anshbhatt.dotmusic.android.data.HistoryShelf
import com.anshbhatt.dotmusic.android.data.ItemKind
import com.anshbhatt.dotmusic.android.data.PlaylistPage
import com.anshbhatt.dotmusic.android.data.Song
import java.text.Normalizer
import java.util.Locale

/*
 * What the pages say, and how a big title is set. Plain rules with no screen in them, so they
 * can be tested on their own.
 */

/** The words YouTube Music starts a subtitle with to say what a thing is. */
private val KindWords = setOf("album", "single", "ep", "playlist", "mix", "artist", "radio", "audiobook", "podcast")
private val Year = Regex("(19|20)\\d\\d")
private val Counted = Regex("\\d.*\\b(songs?|tracks?|videos?|views|plays|subscribers|listeners|hours?|hr|minutes?|min|seconds?|sec)\\b", RegexOption.IGNORE_CASE)
private val SaysTime = Regex("\\d\\+? (hr|min|sec)\\b")

/** "Album • Ida Morrow • 2024" in its parts. */
internal fun factParts(text: String): List<String> = text.split('•', '·').map { it.trim() }.filter { it.isNotEmpty() }

/** "5 hours, 51 minutes" is "5 hr 51 min" on a phone. */
internal fun shortTime(text: String): String = text
    .replace(Regex("(?<=[a-z]),\\s*(?=\\d)", RegexOption.IGNORE_CASE), " ")
    .replace(Regex("(\\d\\+?)\\s*hours?\\b", RegexOption.IGNORE_CASE), "$1 hr")
    .replace(Regex("(\\d\\+?)\\s*minutes?\\b", RegexOption.IGNORE_CASE), "$1 min")
    .replace(Regex("(\\d\\+?)\\s*seconds?\\b", RegexOption.IGNORE_CASE), "$1 sec")

/** How long a list of songs is, in words. */
internal fun listTime(seconds: Long): String {
    val minutes = (seconds + 30) / 60
    return when {
        minutes < 1 -> "1 min"
        minutes < 60 -> "$minutes min"
        minutes % 60 == 0L -> "${minutes / 60} hr"
        else -> "${minutes / 60} hr ${minutes % 60} min"
    }
}

internal fun songCount(count: Int): String =
    if (count == 1) "1 song" else String.format(Locale.US, "%,d songs", count)

/** The length of all [songs] together, or null while one of them doesn't say its own. */
internal fun totalTime(songs: List<Song>): String? =
    if (songs.isEmpty() || songs.any { it.durationSec <= 0 }) null else listTime(songs.sumOf { it.durationSec })

/**
 * The quiet line about a page: "2024 · 12 songs · 41 min". What the page itself doesn't say is
 * counted from its songs, as long as all of them are here ([complete]).
 */
internal fun pageFacts(year: String?, countText: String, songs: List<Song>, complete: Boolean = true): String {
    val said = factParts(countText).map(::shortTime)
    val counted = when {
        said.isNotEmpty() -> said
        songs.isEmpty() -> emptyList()
        complete -> listOf(songCount(songs.size))
        else -> listOf("${songs.size}+ songs")
    }
    val time = if (complete && counted.none { SaysTime.containsMatchIn(it) }) totalTime(songs) else null
    return (listOf(year) + counted + time)
        .mapNotNull { part -> part?.trim()?.takeIf { it.isNotEmpty() } }
        .distinctBy { it.lowercase() }
        .joinToString(" · ")
}

private val TiedSpace = Regex("(?<=\\d) | (?= *·)")

/** Facts too long for one line: "14 songs" stays together, and no line starts with a dot. */
internal fun wrapAfterDots(facts: String): String = facts.replace(TiedSpace, "\u00A0")

/** What a page's header says and shows. */
internal data class PageHead(
    val title: String,
    val author: String,
    /** "Album", "Playlist"… */
    val kind: String,
    val facts: String,
    val art: String?,
) {
    /** The two lines under the title. Without an author the kind moves up, so there are always two. */
    val by: String get() = author.ifEmpty { kind }
    val about: String get() = if (author.isEmpty()) facts else listOf(kind, facts).filter { it.isNotEmpty() }.joinToString(" · ")
}

internal fun isAlbum(kind: String?): Boolean = kind == "Album" || kind == "Single" || kind == "EP"

internal fun pageHead(page: PlaylistPage): PageHead = PageHead(
    title = page.title,
    author = page.author.trim(),
    kind = page.kind?.trim()?.takeIf { it.isNotEmpty() } ?: "Playlist",
    facts = pageFacts(page.year, page.countText, page.tracks, complete = page.continuation == null),
    art = page.thumbnail,
)

/** What the card a page was opened from already tells: "Album • Ida Morrow • 2024" names all but the songs. */
internal fun pageHead(preview: PagePreview?): PageHead {
    val parts = factParts(preview?.subtitle.orEmpty())
    val kind = parts.firstOrNull { it.lowercase() in KindWords }
    val facts = parts.filter { it != kind && (Year.matches(it) || Counted.containsMatchIn(it)) }
    return PageHead(
        title = preview?.title.orEmpty(),
        author = (parts - facts.toSet() - setOfNotNull(kind)).joinToString(", "),
        kind = kind ?: "Playlist",
        facts = facts.joinToString(" · ") { shortTime(it) },
        art = preview?.art,
    )
}

/** A card's subtitle without what its shelf already says: "Album • Ida Morrow • 2024" among albums is "Ida Morrow · 2024". */
internal fun cardFacts(subtitle: String, kind: ItemKind): String =
    factParts(subtitle).filterNot { it.equals(kind.name, ignoreCase = true) }.joinToString(" · ")

private val NetworkWords = listOf("resolve host", "timeout", "timed out", "failed to connect", "connection", "network", "socket", "unreachable", "ssl", "handshake", "stream was reset")
private val TechnicalWords = listOf("http", "exception", "json", "null", "unexpected", "java", "kotlin", "code", "parse", "token")

/** Why something didn't load, in words that help. Messages written for people stay as they are. */
internal fun failureText(message: String): String {
    val said = message.lowercase()
    return when {
        NetworkWords.any { it in said } -> "Check your internet connection and try again."
        said.isBlank() || TechnicalWords.any { it in said } -> "Something went wrong on the way. Try again in a moment."
        else -> message.trim().let { if (it.last().isLetterOrDigit()) "$it." else it }
    }
}

/** A steady key for every song, also when one is in the list twice, so moving a song keeps its row. */
internal fun songKeys(songs: List<Song>): List<String> {
    val seen = HashMap<String, Int>()
    return songs.map { song ->
        val nth = seen.merge(song.videoId, 1, Int::plus)
        "${song.videoId}#$nth"
    }
}

/**
 * How many lines the names in a grid get: the same for all cards of a row, two where one of them
 * is longer than [fits] letters, so the cards beside each other end at the same height.
 */
internal fun nameLines(names: List<String>, columns: Int, fits: Int): List<Int> =
    names.chunked(columns).flatMap { row -> row.map { if (row.any { name -> name.length > fits }) 2 else 1 } }

/** Where a row has to be scrolled to so that [spot] is in view, with a bit of what lies [beside] it: a hint that there is more. */
internal fun scrollToShow(spot: IntRange, beside: Int, scrolled: Int, room: Int): Int = when {
    spot.first - beside < scrolled -> maxOf(0, spot.first - beside)
    spot.last + beside > scrolled + room -> spot.last + beside - room
    else -> scrolled
}

/** The history by day: a day that comes twice becomes one, and empty ones go. */
internal fun historyDays(shelves: List<HistoryShelf>): List<HistoryShelf> =
    shelves.filter { it.items.isNotEmpty() }
        .groupBy { it.title.trim().lowercase() }
        .values
        .map { same -> HistoryShelf(same.first().title.trim(), same.flatMap { it.items }.distinctBy { "${it.kind}-${it.id}" }) }

/** How far something at [from]..[to] px down the first item has scrolled away: 0 not at all, 1 completely. */
internal fun scrolledPast(item: Int, offset: Int, from: Float, to: Float): Float = when {
    item > 0 -> 1f
    to <= from -> if (offset >= to) 1f else 0f
    else -> ((offset - from) / (to - from)).coerceIn(0f, 1f)
}

/**
 * The room a line of a big title needs, in ems, so nothing above or below the letters is cut.
 * Plain Latin letters can sit tight; Å and É need a little more, and scripts that stack signs
 * above and below their letters need much more.
 */
internal fun titleLeading(text: String): Float {
    var leading = 1f
    var i = 0
    while (i < text.length) {
        val c = text.codePointAt(i)
        leading = maxOf(leading, leadingOf(c))
        i += Character.charCount(c)
    }
    return leading
}

private fun leadingOf(c: Int): Float = when (Character.UnicodeScript.of(c)) {
    Character.UnicodeScript.LATIN, Character.UnicodeScript.GREEK, Character.UnicodeScript.CYRILLIC ->
        if (Character.isUpperCase(c) && Normalizer.normalize(String(Character.toChars(c)), Normalizer.Form.NFD).length > 1) 1.12f else 1f
    Character.UnicodeScript.COMMON, Character.UnicodeScript.INHERITED -> 1f
    Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA, Character.UnicodeScript.HANGUL -> 1.18f
    Character.UnicodeScript.ARABIC, Character.UnicodeScript.THAI, Character.UnicodeScript.LAO,
    Character.UnicodeScript.KHMER, Character.UnicodeScript.MYANMAR, Character.UnicodeScript.TIBETAN -> 1.5f
    else -> 1.36f
}

/** Big titles are set tight, but only where letters stand alone: Devanagari and Arabic letters join up. */
internal fun titleTightens(text: String): Boolean = text.all { c ->
    !c.isLetter() || when (Character.UnicodeScript.of(c.code)) {
        Character.UnicodeScript.LATIN, Character.UnicodeScript.GREEK, Character.UnicodeScript.CYRILLIC -> true
        else -> false
    }
}

/** A title ready to set: [text] with its line breaks, the size, and whether lines may break further by themselves. */
internal data class TitlePlan(val text: String, val size: Float, val wraps: Boolean)

/** How many lines a poster's title gets. */
internal fun posterLines(words: Int): Int = when {
    words <= 1 -> 1
    words <= 3 -> 2
    else -> 3
}

/**
 * Sets a title as large as its lines allow. The words are cut into balanced lines, as many as
 * [lines] says: the first that comes out [enough] large is taken, or else the largest. Anything
 * that would get smaller than [smallest] that way becomes running text, so a long title is read
 * to its end instead of ending in dots. All sizes and widths in px.
 */
internal fun titlePlan(
    title: String,
    width: Float,
    smallest: Float,
    largest: Float,
    enough: Float,
    lines: (words: Int) -> List<Int>,
    widthAt100: (String) -> Float,
): TitlePlan {
    val words = title.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return TitlePlan("", smallest, wraps = false)
    val cuts = lines(words.size).filter { it <= words.size }.ifEmpty { listOf(words.size) }.map { count ->
        val cut = cutLines(words, count)
        cut to 100f * width / cut.maxOf(widthAt100).coerceAtLeast(1f)
    }
    val (cut, size) = cuts.firstOrNull { it.second >= enough } ?: cuts.maxBy { it.second }
    if (size >= smallest) return TitlePlan(cut.joinToString("\n"), size.coerceAtMost(largest), wraps = false)
    // A very long one gets a little smaller still, so it doesn't push the page off the screen.
    val text = words.joinToString(" ")
    val rows = widthAt100(text) * smallest / 100f / width
    return TitlePlan(text, if (rows > 4f) smallest * 0.8f else smallest, wraps = true)
}

private val SizeInUrl = Regex("=[ws]\\d+[^/]*$")

/**
 * A picture from Google's image host cut to [width] x [height] px there, around the face if it
 * finds one. Artists' photos are wide banners: asked for by width alone they come out low and
 * blurred. Other pictures stay as they are.
 */
internal fun cropped(url: String?, width: Int, height: Int): String? = when {
    url.isNullOrBlank() -> null
    !url.contains("googleusercontent.com", ignoreCase = true) && !url.contains("ggpht.com", ignoreCase = true) -> url
    else -> url.replace(SizeInUrl, "=w$width-h$height-p-l90-rj")
}
