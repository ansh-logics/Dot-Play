package com.anshbhatt.dotmusic.android.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anshbhatt.dotmusic.android.data.HistoryShelf
import com.anshbhatt.dotmusic.android.data.ItemKind
import com.anshbhatt.dotmusic.android.data.LibraryTab
import com.anshbhatt.dotmusic.android.data.MusicItem
import com.anshbhatt.dotmusic.android.data.Song
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

private val LibraryTab.label: String
    get() = when (this) {
        LibraryTab.PLAYLISTS -> "Playlists"
        LibraryTab.SONGS -> "Liked songs"
        LibraryTab.ALBUMS -> "Albums"
        LibraryTab.ARTISTS -> "Artists"
    }

/** The tabs in the order of their chips; History comes after them. */
private val Tabs = listOf(LibraryTab.PLAYLISTS, LibraryTab.SONGS, LibraryTab.ALBUMS, LibraryTab.ARTISTS)

/** What songs and cards in the library do when they are tapped. */
@Immutable
private class LibraryActions(
    val currentVideoId: String?,
    val onOpen: (MusicItem) -> Unit,
    val onPlayList: (List<Song>, Int) -> Unit,
    val onPlaySong: (List<Song>, Int) -> Unit,
    val onPlayNext: (Song) -> Unit,
    val onAddToQueue: (Song) -> Unit,
)

@Composable
fun LibraryScreen(
    signedIn: Boolean,
    tab: LibraryTab,
    state: LoadState<List<MusicItem>>,
    showingHistory: Boolean,
    history: LoadState<List<HistoryShelf>>,
    onSelectHistory: () -> Unit,
    onRetryHistory: () -> Unit,
    currentVideoId: String?,
    onSelectTab: (LibraryTab) -> Unit,
    onRetry: () -> Unit,
    onSignIn: () -> Unit,
    onOpen: (MusicItem) -> Unit,
    onPlayList: (List<Song>, Int) -> Unit,
    onPlaySong: (List<Song>, Int) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
) {
    val actions = LibraryActions(currentVideoId, onOpen, onPlayList, onPlaySong, onPlayNext, onAddToQueue)
    if (!signedIn) {
        // What was played on this phone is there without an account.
        LaunchedEffect(Unit) { onSelectHistory() }
        SignedOut(history, onSignIn, actions)
        return
    }

    val layout by LibraryLayoutPref.layout.collectAsStateWithLifecycle()
    val shown = Below(tab.takeIf { !showingHistory }, state, history, layout)
    val title = remember { TitleScroll() }
    LocalTopTaps.current?.let { taps -> LaunchedEffect(taps) { taps.onEach { title.bringBack() } } }

    TitleAway(
        scroll = title,
        title = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = TabEdge, end = TabEdge, top = 4.dp)) {
                    BigTitle("Library", PlainTitleLook, Modifier.weight(1f))
                    AnimatedVisibility(visible = shown.isCollection, enter = fadeIn(tween(200)), exit = fadeOut(tween(150))) {
                        LayoutSwitch(layout, LibraryLayoutPref::set)
                    }
                }
                OnThisPhoneCard(onOpen, Modifier.padding(start = TabEdge, end = TabEdge, top = 12.dp, bottom = 4.dp))
            }
        },
        pinned = { Chips(tab, showingHistory, onSelectTab, onSelectHistory) },
    ) {
        val places = rememberSaveableStateHolder()
        AnimatedContent(
            targetState = shown,
            contentKey = { it.key },
            transitionSpec = {
                fadeIn(tween(Motion.MEDIUM, delayMillis = 40, easing = Motion.StandardEase)) togetherWith fadeOut(tween(100))
            },
            label = "library",
            modifier = Modifier.fillMaxSize(),
        ) { below ->
            // Every list keeps its own place while another one is shown.
            places.SaveableStateProvider(below.key) {
                if (below.tab == null) {
                    HistoryBody(below.days, onRetryHistory, actions)
                } else {
                    TabBody(below.tab, below.items, below.layout, onRetry, actions)
                }
            }
        }
    }
}

/** What is under the chips: a tab, or the history when [tab] is null. */
@Immutable
private data class Below(
    val tab: LibraryTab?,
    val items: LoadState<List<MusicItem>>,
    val days: LoadState<List<HistoryShelf>>,
    val layout: LibraryLayout,
) {
    val isCollection: Boolean get() = tab != null && tab != LibraryTab.SONGS

    val key: String
        get() {
            val stage = when (if (tab == null) days else items) {
                is LoadState.Loading -> "loading"
                is LoadState.Failed -> "failed"
                is LoadState.Ready -> "ready"
            }
            return "${tab?.name ?: "HISTORY"}-$stage-${if (isCollection) layout.name else ""}"
        }
}

/**
 * How far the page's title has scrolled away. The lists below hand their scrolling through here
 * first; it is one number for all of them, so the chips stay where they are when a tab changes.
 */
@Stable
private class TitleScroll : NestedScrollConnection {
    var height by mutableIntStateOf(0)
    var gone by mutableFloatStateOf(0f)
        private set

    private fun move(by: Float): Float {
        val next = (gone + by).coerceIn(0f, height.toFloat())
        return (next - gone).also { gone = next }
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
        if (available.y < 0f) Offset(0f, -move(-available.y)) else Offset.Zero

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        if (available.y > 0f) Offset(0f, -move(-available.y)) else Offset.Zero

    suspend fun bringBack() = animate(gone, 0f, animationSpec = spring(dampingRatio = 1f, stiffness = 300f)) { value, _ -> gone = value }
}

/** A [title] that scrolls away over a row that stays ([pinned]). Scrolling only places; nothing is measured again. */
@Composable
private fun TitleAway(
    scroll: TitleScroll,
    title: @Composable () -> Unit,
    pinned: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    Layout(
        contents = listOf(
            {
                Box(Modifier.graphicsLayer { alpha = 1f - (scroll.gone / scroll.height.coerceAtLeast(1) * 1.5f).coerceAtMost(1f) }) { title() }
            },
            pinned,
            content,
        ),
        modifier = Modifier.fillMaxSize().clipToBounds().nestedScroll(scroll),
    ) { (titles, pins, bodies), constraints ->
        val free = Constraints(maxWidth = constraints.maxWidth)
        val top = titles.map { it.measure(free) }
        val bar = pins.map { it.measure(free) }
        val topHeight = top.maxOf { it.height }
        val barHeight = bar.maxOf { it.height }
        val body = bodies.map { it.measure(Constraints.fixed(constraints.maxWidth, (constraints.maxHeight - barHeight).coerceAtLeast(0))) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            scroll.height = topHeight
            val y = topHeight - scroll.gone.roundToInt()
            body.forEach { it.place(0, y + barHeight) }
            top.forEach { it.place(0, y - topHeight) }
            bar.forEach { it.place(0, y) }
        }
    }
}

/** The tabs. The row keeps its place and its scroll; a chip that is picked half hidden comes into view. */
@Composable
private fun Chips(tab: LibraryTab, showingHistory: Boolean, onSelectTab: (LibraryTab) -> Unit, onSelectHistory: () -> Unit) {
    val haptics = rememberHaptics()
    val density = LocalDensity.current
    val scroll = rememberScrollState()
    val picked = if (showingHistory) Tabs.size else Tabs.indexOf(tab)
    // Where each chip lies in the row.
    val spots = remember { mutableStateMapOf<Int, IntRange>() }
    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(picked) {
        // Not before the row has its place.
        val spot = snapshotFlow { spots[picked].takeIf { scroll.viewportSize > 0 } }.filterNotNull().first()
        val to = with(density) { scrollToShow(spot, 40.dp.roundToPx(), scroll.value, scroll.viewportSize) }
        if (opened) scroll.animateScrollTo(to) else scroll.scrollTo(to)
        opened = true
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(54.dp).horizontalScroll(scroll).padding(horizontal = TabEdge),
    ) {
        for (i in 0..Tabs.size) {
            DotChip(
                text = Tabs.getOrNull(i)?.label ?: "History",
                selected = i == picked,
                onClick = {
                    haptics.tick()
                    Tabs.getOrNull(i)?.let(onSelectTab) ?: onSelectHistory()
                },
                modifier = Modifier
                    .onPlaced {
                        val start = with(density) { TabEdge.roundToPx() } + it.positionInParent().x.roundToInt()
                        spots[i] = start..start + it.size.width
                    }
                    .semantics { selected = i == picked },
            )
        }
    }
}

/** Big covers or a list. */
@Composable
private fun LayoutSwitch(layout: LibraryLayout, onPick: (LibraryLayout) -> Unit) {
    val haptics = rememberHaptics()
    Row(Modifier.glass(CircleShape, 0.8f).padding(3.dp)) {
        for (option in LibraryLayout.entries) {
            val on = option == layout
            val fill by animateColorAsState(Dot.Text.copy(alpha = if (on) 0.18f else 0f), tween(200), label = "layoutFill")
            val ink by animateColorAsState(if (on) Dot.Text else Dot.Text2, tween(200), label = "layoutInk")
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(width = 46.dp, height = 38.dp)
                    .clip(CircleShape)
                    .background(fill)
                    .selectable(on, remember { MutableInteractionSource() }, indication = null, role = Role.RadioButton) {
                        if (!on) haptics.tick()
                        onPick(option)
                    }
                    .semantics { contentDescription = if (option == LibraryLayout.GRID) "Big covers" else "List" },
            ) {
                Icon(
                    if (option == LibraryLayout.GRID) Icons.Rounded.GridView else Icons.AutoMirrored.Rounded.ViewList,
                    contentDescription = null,
                    tint = ink,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun TabBody(tab: LibraryTab, state: LoadState<List<MusicItem>>, layout: LibraryLayout, onRetry: () -> Unit, actions: LibraryActions) {
    when (state) {
        is LoadState.Loading -> when {
            tab == LibraryTab.SONGS -> SongsToCome()
            layout == LibraryLayout.LIST -> SkeletonRows(9, Modifier.toTabEdge().padding(top = 2.dp))
            else -> CardsToCome(round = tab == LibraryTab.ARTISTS)
        }
        is LoadState.Failed -> Middle { FailedNote("Your library didn't load", state.message, onRetry, Modifier.padding(horizontal = TabEdge)) }
        is LoadState.Ready -> when {
            state.value.isEmpty() -> Middle { NothingIn(tab) }
            tab == LibraryTab.SONGS -> Songs(state.value, actions)
            layout == LibraryLayout.LIST -> ItemList(state.value, actions)
            else -> ItemGrid(state.value, actions)
        }
    }
}

/** How many cards stand beside each other: more on a wide screen, and artists are smaller in Glass. */
@Composable
private fun columns(round: Boolean): Int {
    val width = LocalConfiguration.current.screenWidthDp
    return if (round && LocalSkin.current != Skin.SIGNATURE) maxOf(3, width / 140) else maxOf(2, width / 200)
}

@Composable
private fun ItemGrid(items: List<MusicItem>, actions: LibraryActions) {
    val grid = rememberLazyGridState()
    ScrollToTopOnTap(grid)
    val count = columns(round = items.all { it.kind == ItemKind.ARTIST })
    val signature = LocalSkin.current == Skin.SIGNATURE
    val gap = if (signature) 14.dp else 12.dp
    val letters = with(LocalDensity.current) {
        val card = (LocalConfiguration.current.screenWidthDp.dp - TabEdge * 2 - gap * (count - 1)) / count
        ((card - if (signature) 0.dp else 28.dp) / 8.2.sp.toDp()).toInt()
    }
    val lines = remember(items, count, letters) { nameLines(items.map { it.title }, count, letters) }
    LazyVerticalGrid(
        columns = GridCells.Fixed(count),
        state = grid,
        contentPadding = PaddingValues(start = TabEdge, end = TabEdge, top = 6.dp, bottom = barRoom(150.dp)),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalArrangement = Arrangement.spacedBy(if (signature) 20.dp else gap),
        modifier = Modifier.meltTop { scrolledPast(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset, 0f, 24f) }.fillMaxSize(),
    ) {
        gridItemsIndexed(items, key = { index, item -> "${item.kind}-${item.id}-$index" }, contentType = { _, _ -> "card" }) { index, item ->
            ItemCard(item, onClick = { actions.onOpen(item) }, lines = lines[index])
        }
    }
}

@Composable
private fun ItemList(items: List<MusicItem>, actions: LibraryActions) {
    val list = rememberLazyListState()
    ScrollToTopOnTap(list)
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(bottom = barRoom(150.dp)),
        modifier = Modifier.meltTop(list).fillMaxSize(),
    ) {
        itemsIndexed(items, key = { index, item -> "${item.kind}-${item.id}-$index" }, contentType = { _, _ -> "row" }) { _, item ->
            MusicItemRow(item = item, isCurrent = false, onClick = { actions.onOpen(item) }, edge = TabEdge)
        }
    }
}

/** The liked songs: how many and how long, to play or to shuffle, and then each of them. */
@Composable
private fun Songs(items: List<MusicItem>, actions: LibraryActions) {
    val list = rememberLazyListState()
    ScrollToTopOnTap(list)
    val songs = remember(items) { items.mapNotNull { it.song } }
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(top = 6.dp, bottom = barRoom(150.dp)),
        modifier = Modifier.meltTop(list).fillMaxSize(),
    ) {
        item(key = "head", contentType = "head") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .padding(start = TabEdge, end = TabEdge, bottom = 10.dp)
                    .fillMaxWidth()
                    .pageCard(cardShape(24.dp))
                    .padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
            ) {
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
                    Text(songCount(songs.size), style = DotText.Title.copy(lineHeight = 32.sp))
                    totalTime(songs)?.let {
                        Spacer(Modifier.height(2.dp))
                        Text(it, style = DotText.Body.copy(color = Dot.Text2))
                    }
                }
                SideAction(Icons.Rounded.Shuffle, "Shuffle", { actions.onPlayList(songs.shuffled(), 0) }, size = 52.dp)
                Spacer(Modifier.width(10.dp))
                RoundPlay(Icons.Rounded.PlayArrow, "Play", { actions.onPlayList(songs, 0) }, size = 60.dp)
            }
        }
        songRows(items, songs, songKeys(songs), actions)
    }
}

/** Songs as rows that play in the order they stand; anything else opens. */
private fun LazyListScope.songRows(items: List<MusicItem>, songs: List<Song>, songKeys: List<String>, actions: LibraryActions, prefix: String = "") {
    // Where each item's song stands in [songs].
    var next = 0
    val places = items.map { if (it.song != null) next++ else -1 }
    itemsIndexed(
        items,
        key = { index, item -> prefix + if (places[index] >= 0) songKeys[places[index]] else "${item.kind}-${item.id}-$index" },
        contentType = { index, _ -> if (places[index] >= 0) "song" else "row" },
    ) { index, item ->
        val song = item.song
        if (song != null && item.kind == ItemKind.SONG) {
            SongListRow(
                song = song,
                number = null,
                isCurrent = song.videoId == actions.currentVideoId,
                onClick = { actions.onPlaySong(songs, places[index]) },
                onPlayNext = { actions.onPlayNext(song) },
                onAddToQueue = { actions.onAddToQueue(song) },
                edge = TabEdge,
            )
        } else {
            MusicItemRow(item = item, isCurrent = false, onClick = { actions.onOpen(item) }, edge = TabEdge)
        }
    }
}

@Composable
private fun HistoryBody(history: LoadState<List<HistoryShelf>>, onRetry: () -> Unit, actions: LibraryActions) {
    when (history) {
        is LoadState.Loading -> SkeletonRows(9, Modifier.toTabEdge().padding(top = 48.dp))
        is LoadState.Failed -> Middle { FailedNote("Your history didn't load", history.message, onRetry, Modifier.padding(horizontal = TabEdge)) }
        is LoadState.Ready -> {
            val days = remember(history.value) { historyDays(history.value) }
            if (days.isEmpty()) {
                Middle { NothingIn(null) }
                return
            }
            val list = rememberLazyListState()
            ScrollToTopOnTap(list)
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(bottom = barRoom(150.dp)),
                modifier = Modifier.meltTop(list).fillMaxSize(),
            ) { historyRows(days, actions) }
        }
    }
}

private fun LazyListScope.historyRows(days: List<HistoryShelf>, actions: LibraryActions) {
    days.forEachIndexed { i, day ->
        item(key = "day-$i", contentType = "day") {
            PageSection(day.title, edge = TabEdge, above = if (i == 0) 4.dp else 22.dp)
        }
        val songs = day.items.mapNotNull { it.song }
        songRows(day.items, songs, songKeys(songs), actions, prefix = "$i-")
    }
}

/** Without an account: what signing in brings, and what was played on this phone. */
@Composable
private fun SignedOut(history: LoadState<List<HistoryShelf>>, onSignIn: () -> Unit, actions: LibraryActions) {
    val days = (history as? LoadState.Ready)?.value.orEmpty().let { remember(it) { historyDays(it) } }
    val list = rememberLazyListState()
    ScrollToTopOnTap(list)
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(top = 4.dp, bottom = barRoom(150.dp)),
        modifier = Modifier.meltTop(list).fillMaxSize(),
    ) {
        item(key = "title", contentType = "title") { BigTitle("Library", PlainTitleLook, Modifier.padding(horizontal = TabEdge)) }
        item(key = "phone", contentType = "phone") {
            OnThisPhoneCard(actions.onOpen, Modifier.padding(start = TabEdge, end = TabEdge, top = 14.dp))
        }
        item(key = "sign-in", contentType = "sign-in") {
            Column(
                Modifier
                    .padding(start = TabEdge, end = TabEdge, top = 14.dp)
                    .fillMaxWidth()
                    .pageCard(cardShape(24.dp))
                    .padding(20.dp),
            ) {
                Text("Sign in to see your library", style = DotText.CardTitle, modifier = Modifier.semantics { heading() })
                Spacer(Modifier.height(6.dp))
                Text(
                    "Your playlists, liked songs, albums and artists show up here.",
                    style = DotText.Body.copy(color = Dot.Text2, lineHeight = 20.sp),
                )
                Spacer(Modifier.height(18.dp))
                MainAction("Sign in", Icons.AutoMirrored.Rounded.Login, onSignIn)
            }
        }
        if (days.isNotEmpty()) {
            item(key = "here", contentType = "title") {
                Text(
                    "Played on this phone",
                    style = DotText.Body.copy(color = Dot.Text2),
                    modifier = Modifier.padding(start = TabEdge, end = TabEdge, top = 26.dp),
                )
            }
            historyRows(days, actions)
        }
    }
}

/** In the middle of what the bar leaves free; scrolls where it doesn't fit. */
@Composable
private fun Middle(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().padding(bottom = barRoom(150.dp)), contentAlignment = Alignment.Center) {
        Box(Modifier.verticalScroll(rememberScrollState())) { content() }
    }
}

@Composable
private fun NothingIn(tab: LibraryTab?) {
    val (icon: ImageVector, title, text) = when (tab) {
        LibraryTab.PLAYLISTS -> Triple(Icons.AutoMirrored.Rounded.QueueMusic, "No playlists yet", "Save one you like, or make your own: hold a song and pick Save to playlist.")
        LibraryTab.SONGS -> Triple(Icons.Rounded.FavoriteBorder, "No liked songs yet", "Tap the heart in the player, and the song shows up here.")
        LibraryTab.ALBUMS -> Triple(Icons.Rounded.Album, "No albums yet", "Open an album and tap Save to keep it here.")
        LibraryTab.ARTISTS -> Triple(Icons.Rounded.Person, "No artists yet", "Follow an artist, and you find them here.")
        null -> Triple(Icons.Rounded.History, "Nothing played yet", "What you listen to shows up here, day by day.")
    }
    EmptyNote(icon, title, text)
}

/** The grid still to come, in the cards' own shape. */
@Composable
private fun CardsToCome(round: Boolean) {
    val pulse = rememberSkeletonPulse()
    val count = columns(round)
    val signature = LocalSkin.current == Skin.SIGNATURE
    val gap = if (signature) 14.dp else 12.dp
    Column(
        verticalArrangement = Arrangement.spacedBy(if (signature) 20.dp else gap),
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .padding(start = TabEdge, end = TabEdge, top = 6.dp)
            .clearAndSetSemantics { contentDescription = "Loading" },
    ) {
        repeat(4) {
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                repeat(count) { CardToCome(round, signature, pulse, Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun CardToCome(round: Boolean, signature: Boolean, pulse: State<Float>, modifier: Modifier) {
    val pane = !round && !signature
    val shape = if (round) CircleShape else if (signature) Squircle.Card else RoundedCornerShape(16.dp)
    BoxWithConstraints(if (pane) modifier.glass(RoundedCornerShape(24.dp), 0.9f).padding(8.dp) else modifier) {
        val width = maxWidth
        Column(horizontalAlignment = if (round) Alignment.CenterHorizontally else Alignment.Start) {
            Spacer(Modifier.size(width).skeleton(pulse, shape))
            val inset = if (pane) 6.dp else 0.dp
            Column(
                horizontalAlignment = if (round) Alignment.CenterHorizontally else Alignment.Start,
                modifier = Modifier.padding(start = inset, end = inset, top = 10.dp, bottom = inset),
            ) {
                LineToCome(DotText.Body.copy(lineHeight = 20.sp), width * 0.6f, pulse)
                if (!round) LineToCome(DotText.Caption.copy(lineHeight = 17.sp), width * 0.35f, pulse, Modifier.padding(top = 2.dp))
            }
        }
    }
}

/** The liked songs still to come. */
@Composable
private fun SongsToCome() {
    val pulse = rememberSkeletonPulse()
    Column(Modifier.padding(top = 6.dp)) {
        Spacer(Modifier.padding(start = TabEdge, end = TabEdge, bottom = 10.dp).fillMaxWidth().height(92.dp).skeleton(pulse, cardShape(24.dp)))
        SkeletonRows(7, Modifier.toTabEdge(), pulse)
    }
}
