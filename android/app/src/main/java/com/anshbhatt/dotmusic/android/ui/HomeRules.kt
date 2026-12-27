package com.anshbhatt.dotmusic.android.ui

import com.anshbhatt.dotmusic.android.data.ItemKind
import com.anshbhatt.dotmusic.android.data.MusicItem
import com.anshbhatt.dotmusic.android.data.Shelf
import com.anshbhatt.dotmusic.android.data.Song
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin

/* What goes where on Home, and how the carousel moves. No screen in here, so it can be tested. */

internal const val MAX_PICKS = 8

/** The shelf the carousel takes its songs from: one near the top with plenty, else the first with a few. -1 when none has any. */
internal fun topShelf(shelves: List<Shelf>): Int {
    val plenty = shelves.take(4).indexOfFirst { it.items.size >= 6 }
    if (plenty >= 0) return plenty
    val some = shelves.indexOfFirst { it.items.size >= 3 }
    if (some >= 0) return some
    return shelves.indexOfFirst { it.items.isNotEmpty() }
}

/** The carousel's songs, none twice. When the [top] shelf has only a few, others and what played last fill it up. */
internal fun topPicks(shelves: List<Shelf>, top: Int, recent: List<Song>): List<Song> {
    val own = shelves.getOrNull(top)?.items.orEmpty().distinctBy { it.videoId }.take(MAX_PICKS)
    if (own.isEmpty() || own.size >= 5) return own
    val others = shelves.filterIndexed { i, _ -> i != top }.flatMap { it.items }
    return (own + others + recent).distinctBy { it.videoId }.take(MAX_PICKS)
}

/** Everything on a shelf, in its order. */
internal fun Shelf.everything(): List<MusicItem> =
    all.ifEmpty { items.map { MusicItem(ItemKind.SONG, it.videoId, it.title, it.artist, it.thumbnail.orEmpty(), it) } }

/**
 * The shelves under the carousel. Its own shelf stays with what the carousel doesn't show, unless
 * only a song or two would be left on it.
 */
internal fun shelvesBelow(shelves: List<Shelf>, top: Int, picks: List<Song>): List<Shelf> {
    val shown = picks.mapTo(HashSet()) { it.videoId }
    return shelves.mapIndexedNotNull { i, shelf ->
        if (i != top) return@mapIndexedNotNull shelf.takeIf { it.everything().isNotEmpty() }
        val songs = shelf.items.filterNot { it.videoId in shown }
        val all = shelf.everything().filterNot { it.kind == ItemKind.SONG && it.id in shown }
        Shelf(shelf.title, songs, all).takeIf { songs.size >= 3 || all.size > songs.size }
    }
}

/** A shelf of nothing but songs, enough of them to stand in columns. */
internal fun standsInColumns(shelf: Shelf): Boolean =
    shelf.items.size >= 4 && shelf.everything().all { it.kind == ItemKind.SONG }

/** How many songs stand in one column: four, or three on a short screen or when that leaves fewer gaps at the end. */
internal fun columnRows(songs: Int, screenHeightDp: Int): Int {
    fun gaps(rows: Int) = (rows - songs % rows) % rows
    return if (screenHeightDp < 700 || gaps(3) < gaps(4)) 3 else 4
}

/** The "Jump back in" tiles: full rows of [columns] only, so no tile stands alone, unless there is just one row's worth. */
internal fun jumpBackSongs(recent: List<Song>, columns: Int): List<Song> {
    val songs = recent.distinctBy { it.videoId }.take(6)
    return if (songs.size <= columns) songs else songs.take(songs.size - songs.size % columns)
}

/** One line for a shelf's titles, or two when its longest may not fit in one: all its cards stay level. */
internal fun titleLines(titles: List<String>, widthDp: Float, textDp: Float): Int =
    if (titles.any { roughWidth(it) * textDp > widthDp }) 2 else 1

/** A little more than a title is wide, in text sizes. Chinese, Japanese and Korean letters are as wide as they are high. */
private fun roughWidth(title: String): Float {
    val square = title.count { it.code >= 0x2E80 }
    return square + 0.6f * (title.length - square)
}

/** The front cover's size: most of the width, but never so high that nothing else fits on the screen. */
internal fun heroSize(screenWidthDp: Int, screenHeightDp: Int): Float =
    min(screenWidthDp * 0.66f, screenHeightDp * 0.30f).coerceIn(180f, 300f)

/** How far from the middle a neighbour rests: its outer side just inside the screen, on wide screens close to the front cover. */
internal fun neighbourAt(screenWidthDp: Float, coverDp: Float): Float =
    min(screenWidthDp / 2f - 8f - coverDp * SIDE_SCALE / 2f, coverDp * 0.58f)

internal const val SIDE_SCALE = 0.82f

/**
 * Where a cover is, from the middle, when it is [at] pages from the front. It leaves with the
 * finger, passes the coming one side by side and tucks in behind it at [rest]. That way the two
 * hardly cover each other when they change places, and nobody sees which one is on top.
 */
internal fun coverAt(at: Float, rest: Float, page: Float): Float {
    val far = abs(at)
    val swing = (page - rest) / PI.toFloat()
    val x = if (far <= 1f) rest * far + swing * sin(PI.toFloat() * far) else rest + (far - 1f) * page * 0.1f
    return x * sign(at)
}

internal fun coverScale(at: Float): Float {
    val far = abs(at)
    return when {
        far < 0.5f -> 1f - (1f - SIDE_SCALE) * sin(PI.toFloat() * far)
        far <= 1f -> SIDE_SCALE
        else -> SIDE_SCALE - 0.12f * (far - 1f).coerceAtMost(1f)
    }
}

/** The covers beyond the neighbours fade in and out behind them. */
internal fun coverAlpha(at: Float): Float = (1f - (abs(at) - 1f) / 0.6f).coerceIn(0f, 1f)

/** How much of the "this one" look dot [index] of [count] has when the carousel stands at [at]: 1 on it, 0 a whole step away, round the ends too. */
internal fun dotShare(index: Int, at: Float, count: Int): Float {
    val from = at - floor(at / count) * count
    val apart = abs(index - from)
    return (1f - min(apart, count - apart)).coerceAtLeast(0f)
}

/** What Home says when it has no shelves to show. */
internal class Notice(val title: String, val body: String, val button: String)

internal fun homeNotice(feed: FeedState): Notice? = when (feed) {
    FeedState.SignedOut -> Notice(
        title = "Make it yours",
        body = "Sign in and your mixes, albums and playlists from YouTube Music show up here. You can search and play without it too.",
        button = "Sign in",
    )
    FeedState.Failed -> Notice(
        title = "Home didn't load",
        body = "Check your internet connection and try again.",
        button = "Try again",
    )
    FeedState.Loading -> null
    is FeedState.Ready -> if (feed.shelves.any { it.everything().isNotEmpty() }) null else Notice(
        title = "Nothing here yet",
        body = "Play a few songs you like, and picks for you show up here.",
        button = "Look again",
    )
}
