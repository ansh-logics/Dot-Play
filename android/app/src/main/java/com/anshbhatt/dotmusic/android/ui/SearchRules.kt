package com.anshbhatt.dotmusic.android.ui

import com.anshbhatt.dotmusic.android.data.MusicItem
import com.anshbhatt.dotmusic.android.data.SearchFilter
import com.anshbhatt.dotmusic.android.data.SearchResults

/* What the search page shows when. No screen in here, so it can be tested. */

internal enum class SearchBody { HINT, RECENT, SUGGEST, LOADING, FAILED, EMPTY, RESULTS }

/** What stands under the field. [typing]: the field is being typed in, so what was found is for older words. */
internal fun searchBody(
    text: String,
    typing: Boolean,
    results: LoadState<SearchResults>?,
    filter: SearchFilter,
    hasRecents: Boolean,
): SearchBody = when {
    text.isBlank() -> if (hasRecents) SearchBody.RECENT else SearchBody.HINT
    typing || results == null -> SearchBody.SUGGEST
    results is LoadState.Ready -> if (results.value.found(filter)) SearchBody.RESULTS else SearchBody.EMPTY
    results is LoadState.Failed -> SearchBody.FAILED
    else -> SearchBody.LOADING
}

/** Whether something has been searched for, so there is something to filter. */
internal val SearchBody.searched: Boolean
    get() = this == SearchBody.LOADING || this == SearchBody.FAILED || this == SearchBody.EMPTY || this == SearchBody.RESULTS

/** One line under the field while typing. */
internal class SearchLine(val text: String, val recent: Boolean)

/** What is typed itself first, then earlier searches that go with it, then what others look for. None twice. */
internal fun searchLines(text: String, recents: List<String>, suggestions: List<String>): List<SearchLine> {
    val typed = text.trim()
    val before = recents.filter { it.contains(typed, ignoreCase = true) }.take(4)
    return (listOf(SearchLine(typed, recent = false)) + before.map { SearchLine(it, recent = true) } + suggestions.map { SearchLine(it, recent = false) })
        .filter { it.text.isNotBlank() }
        .distinctBy { it.text.trim().lowercase() }
}

internal fun SearchResults.of(filter: SearchFilter): List<MusicItem> = when (filter) {
    SearchFilter.ALL -> listOfNotNull(top) + songs + artists + albums + playlists + videos
    SearchFilter.SONGS -> songs
    SearchFilter.VIDEOS -> videos
    SearchFilter.ALBUMS -> albums
    SearchFilter.ARTISTS -> artists
    SearchFilter.PLAYLISTS -> playlists
}

private fun SearchResults.found(filter: SearchFilter): Boolean = of(filter).isNotEmpty()

/** The one that is most likely meant. */
internal fun SearchResults.best(): MusicItem? = top ?: songs.firstOrNull()

/** Results of one kind, for the page that shows a few of each. */
internal class ResultGroup(val title: String, val filter: SearchFilter, val items: List<MusicItem>)

/** A few of each kind, songs first. The best one stands above them already, so it isn't among them again. */
internal fun SearchResults.groups(): List<ResultGroup> {
    val best = best()
    fun group(title: String, filter: SearchFilter, most: Int) =
        ResultGroup(title, filter, of(filter).filterNot { it.kind == best?.kind && it.id == best.id }.take(most))
    return listOf(
        group("Songs", SearchFilter.SONGS, 5),
        group("Artists", SearchFilter.ARTISTS, 8),
        group("Albums", SearchFilter.ALBUMS, 8),
        group("Playlists", SearchFilter.PLAYLISTS, 8),
        group("Videos", SearchFilter.VIDEOS, 5),
    ).filter { it.items.isNotEmpty() }
}

/** What there is to say about the best result besides what it is, which stands above its name already. */
internal fun MusicItem.about(): String = subtitle.removePrefix(kind.word).trimStart(' ', '•')

internal fun nothingFound(text: String, filter: SearchFilter): Notice = Notice(
    title = "Nothing found",
    body = if (filter == SearchFilter.ALL) "There is nothing for “$text”. Check the spelling or try fewer words." else "There are no ${filter.word} for “$text”.",
    button = if (filter == SearchFilter.ALL) "" else "Search everything",
)

/** The filter's name in the middle of a sentence. */
private val SearchFilter.word: String
    get() = when (this) {
        SearchFilter.ALL -> "results"
        SearchFilter.SONGS -> "songs"
        SearchFilter.VIDEOS -> "videos"
        SearchFilter.ALBUMS -> "albums"
        SearchFilter.ARTISTS -> "artists"
        SearchFilter.PLAYLISTS -> "playlists"
    }
