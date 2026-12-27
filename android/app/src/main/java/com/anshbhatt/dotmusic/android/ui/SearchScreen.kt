package com.anshbhatt.dotmusic.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anshbhatt.dotmusic.android.data.ItemKind
import com.anshbhatt.dotmusic.android.data.MusicItem
import com.anshbhatt.dotmusic.android.data.SearchFilter
import com.anshbhatt.dotmusic.android.data.SearchResults
import com.anshbhatt.dotmusic.android.data.Shelf
import com.anshbhatt.dotmusic.android.data.Song

/** What the page shows right now. One that fades out keeps what it had. */
private class SearchPage(val body: SearchBody, val results: LoadState<SearchResults>?, val filter: SearchFilter, val text: String)

/** The field on top; under it earlier searches, suggestions while typing, then what was found in groups. */
@Composable
fun SearchScreen(
    vm: SearchViewModel,
    currentVideoId: String?,
    onPlayList: (List<Song>, Int) -> Unit,
    onOpen: (MusicItem) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
) {
    val filter by vm.filter.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val loadingMore by vm.loadingMore.collectAsStateWithLifecycle()
    val suggestions by vm.suggestions.collectAsStateWithLifecycle()
    val recents by vm.recents.collectAsStateWithLifecycle()

    val focus = LocalFocusManager.current
    val fieldFocus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    // While it is typed in the field keeps its own text, so no letter gets lost on the way to the view model and back.
    var field by remember { mutableStateOf(atEnd(vm.query.value)) }
    // Kept with the page: after a look at another one, words only typed so far aren't taken for searched ones.
    var searched by rememberSaveable { mutableStateOf(vm.query.value.trim()) }
    LaunchedEffect(vm) {
        vm.query.collect { if (!focused && it != field.text) field = atEnd(it) }
    }
    val text = field.text.trim()

    fun type(value: TextFieldValue) {
        val changed = value.text != field.text
        field = value
        if (changed) vm.onQueryChange(value.text)
    }
    fun search(words: String) {
        if (words.isBlank()) return
        focus.clearFocus()
        searched = words.trim()
        field = atEnd(searched)
        vm.submit(searched)
    }

    val body = searchBody(text, typing = focused || text != searched, results, filter, recents.isNotEmpty())
    // Back first closes the keyboard, then the suggestions, and only then leaves the page.
    BackHandler(enabled = focused && results != null && text == searched && text.isNotEmpty()) { focus.clearFocus() }
    // What was found starts at its top, and is still where it was left after a look at a page or the suggestions.
    val found = rememberSaveable(searched, filter, saver = LazyListState.Saver) { LazyListState() }
    ScrollToTopOnTap(found)

    Column(Modifier.fillMaxSize()) {
        SearchField(
            value = field,
            onValueChange = ::type,
            onSearch = { search(field.text) },
            onClear = {
                type(TextFieldValue())
                fieldFocus.requestFocus()
            },
            onFocus = { focused = it },
            focus = fieldFocus,
            modifier = Modifier.fillMaxWidth().padding(horizontal = Dot.SpaceEdge),
        )
        if (body.searched) FilterChips(filter, vm::setFilter)

        AnimatedContent(
            targetState = SearchPage(body, results, filter, text),
            contentKey = { it.body },
            transitionSpec = {
                (fadeIn(tween(Motion.MEDIUM, delayMillis = 40, easing = Motion.StandardEase)) +
                    slideInVertically(tween(Motion.SLOW, easing = Motion.EnterEase)) { it / 40 }) togetherWith
                    fadeOut(tween(Motion.FAST))
            },
            label = "searchBody",
            modifier = Modifier.weight(1f).fillMaxWidth().aboveKeyboard(barRoom(120.dp)),
        ) { page ->
            when (page.body) {
                SearchBody.HINT -> SearchMessage(
                    icon = Icons.Rounded.Search,
                    title = "What do you want to hear?",
                    body = "Search for songs, artists, albums and playlists.",
                )
                SearchBody.RECENT, SearchBody.SUGGEST -> SearchLines(
                    lines = if (page.body == SearchBody.RECENT) recents.map { SearchLine(it, recent = true) } else searchLines(page.text, recents, suggestions),
                    typed = page.text,
                    onSearch = ::search,
                    onRemove = vm::removeRecent,
                    onFill = {
                        type(atEnd("$it "))
                        fieldFocus.requestFocus()
                    },
                    onClearAll = if (page.body == SearchBody.RECENT) vm::clearRecents else null,
                )
                SearchBody.LOADING -> ResultsSkeleton(all = page.filter == SearchFilter.ALL)
                SearchBody.FAILED -> SearchMessage(
                    icon = Icons.Rounded.CloudOff,
                    title = "Search didn't work",
                    body = "Check your internet connection and try again.",
                    button = "Try again",
                    onClick = { vm.search() },
                )
                SearchBody.EMPTY -> {
                    val notice = nothingFound(page.text, page.filter)
                    SearchMessage(Icons.Rounded.SearchOff, notice.title, notice.body, notice.button) { vm.setFilter(SearchFilter.ALL) }
                }
                SearchBody.RESULTS -> {
                    val res = (page.results as? LoadState.Ready)?.value ?: return@AnimatedContent
                    if (page.filter == SearchFilter.ALL) {
                        AllResults(res, found, currentVideoId, onPlayList, onOpen, onPlayNext, onAddToQueue, onShowAll = vm::setFilter)
                    } else {
                        ResultsOfOneKind(
                            items = res.of(page.filter),
                            list = found,
                            hasMore = res.continuation != null,
                            loadingMore = loadingMore,
                            currentVideoId = currentVideoId,
                            onPlayList = onPlayList,
                            onOpen = onOpen,
                            onPlayNext = onPlayNext,
                            onAddToQueue = onAddToQueue,
                            onLoadMore = vm::loadMore,
                        )
                    }
                }
            }
        }
    }
}

private fun atEnd(text: String) = TextFieldValue(text, TextRange(text.length))

/** Earlier searches, or what goes with the words typed so far. Scrolling puts the keyboard away. */
@Composable
private fun SearchLines(
    lines: List<SearchLine>,
    typed: String,
    onSearch: (String) -> Unit,
    onRemove: (String) -> Unit,
    onFill: (String) -> Unit,
    onClearAll: (() -> Unit)?,
) {
    val list = rememberLazyListState()
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(list.isScrollInProgress) {
        if (list.isScrollInProgress) keyboard?.hide()
    }
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(top = 8.dp, bottom = barRoom(170.dp)),
        modifier = Modifier.fillMaxSize().meltAtTop(list),
    ) {
        if (onClearAll != null) {
            item(key = "heading") { SectionHeading("Recent searches", "Clear", onClearAll, DotText.CardTitle) }
        }
        items(lines, key = { "${it.recent}:${it.text}" }) { line ->
            SearchLineRow(
                line = line,
                typed = typed,
                onClick = { onSearch(line.text) },
                onRemove = { onRemove(line.text) },
                onFill = { onFill(line.text) },
                modifier = Modifier.animateItem(),
            )
        }
    }
}

/** The best result, then a few of each kind: songs and videos as rows, the rest as cards. */
@Composable
private fun AllResults(
    res: SearchResults,
    list: LazyListState,
    currentVideoId: String?,
    onPlayList: (List<Song>, Int) -> Unit,
    onOpen: (MusicItem) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onShowAll: (SearchFilter) -> Unit,
) {
    val best = res.best()
    val groups = remember(res) { res.groups() }
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(top = 8.dp, bottom = barRoom(170.dp)),
        modifier = Modifier.fillMaxSize().meltAtTop(list),
    ) {
        if (best != null) {
            item(key = "best") {
                val song = best.song
                BestResult(
                    item = best,
                    isCurrent = song != null && song.videoId == currentVideoId,
                    onClick = { if (song != null) onPlayList(listOf(song), 0) else onOpen(best) },
                    onPlayNext = { if (song != null) onPlayNext(song) },
                )
            }
        }
        for (group in groups) {
            item(key = "heading:${group.filter}", contentType = "heading") {
                Column(Modifier.padding(top = 20.dp)) {
                    SectionHeading(group.title, "Show all", { onShowAll(group.filter) }, DotText.CardTitle)
                }
            }
            if (group.filter.asCards) {
                item(key = "cards:${group.filter}", contentType = "cards") {
                    val shelf = remember(group) { Shelf(group.title, emptyList(), group.items) }
                    CardShelf(shelf, currentVideoId, onPlayList, onOpen, size = if (group.filter == SearchFilter.ARTISTS) 116.dp else 148.dp)
                }
            } else {
                resultRows(group.title, group.items, currentVideoId, onPlayList, onOpen, onPlayNext, onAddToQueue)
            }
        }
    }
}

/** Everything of one kind; more comes while scrolling. */
@Composable
private fun ResultsOfOneKind(
    items: List<MusicItem>,
    list: LazyListState,
    hasMore: Boolean,
    loadingMore: Boolean,
    currentVideoId: String?,
    onPlayList: (List<Song>, Int) -> Unit,
    onOpen: (MusicItem) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onLoadMore: () -> Unit,
) {
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(top = 4.dp, bottom = barRoom(170.dp)),
        modifier = Modifier.fillMaxSize().meltAtTop(list),
    ) {
        resultRows("all", items, currentVideoId, onPlayList, onOpen, onPlayNext, onAddToQueue)
        if (hasMore) {
            item(key = "more") {
                LaunchedEffect(items.size) { onLoadMore() }
                if (loadingMore) SkeletonRows(2)
            }
        }
    }
}

/** Rows for [items]. A song plays on through the others around it. [group] keeps the keys of two groups apart. */
private fun LazyListScope.resultRows(
    group: String,
    items: List<MusicItem>,
    currentVideoId: String?,
    onPlayList: (List<Song>, Int) -> Unit,
    onOpen: (MusicItem) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
) {
    val songs = items.mapNotNull { it.song }
    itemsIndexed(items, key = { index, item -> "$group:${item.kind}:${item.id}:$index" }, contentType = { _, item -> item.kind == ItemKind.SONG }) { _, item ->
        val song = item.song
        MusicItemRow(
            item = item,
            isCurrent = song != null && song.videoId == currentVideoId,
            onClick = { if (song != null) onPlayList(songs, songs.indexOf(song)) else onOpen(item) },
            onPlayNext = song?.let { { onPlayNext(it) } },
            onAddToQueue = song?.let { { onAddToQueue(it) } },
            edge = Dot.SpaceEdge,
        )
    }
}
