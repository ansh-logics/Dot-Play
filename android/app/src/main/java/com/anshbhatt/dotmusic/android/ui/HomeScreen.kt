package com.anshbhatt.dotmusic.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.anshbhatt.dotmusic.android.data.MusicItem
import com.anshbhatt.dotmusic.android.data.Shelf
import com.anshbhatt.dotmusic.android.data.Song

/**
 * Home: today's picks in the carousel, what was on last, then the shelves. Signature has the faded
 * word behind the carousel and strips of cards; Glass a bigger front cover, tiles and columns.
 * [onTogglePlay] pauses and goes on with the song that is on, right from its cover.
 */
@Composable
fun HomeScreen(
    feed: FeedState,
    recent: List<Song>,
    quickPicks: List<Song>,
    loadingMore: Boolean,
    currentVideoId: String?,
    isPlaying: Boolean,
    onPlaySong: (List<Song>, Int) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onMood: (MoodTile) -> Unit,
    onSignIn: () -> Unit,
    onRetry: () -> Unit,
    onNearEnd: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    onBackdrop: (String?) -> Unit = {},
    onSeeAll: () -> Unit = {},
    onHistory: () -> Unit = {},
    onOpen: (MusicItem) -> Unit = {},
    onTogglePlay: (() -> Unit)? = null,
) {
    val skin = LocalSkin.current
    val signature = skin == Skin.SIGNATURE
    val shelves = (feed as? FeedState.Ready)?.shelves.orEmpty()
    // Not worked out again when only what played last changes, so the carousel stays put under the finger.
    val picks = remember(shelves) { topPicks(shelves, topShelf(shelves), recent) }
    val below = remember(shelves) { shelvesBelow(shelves, topShelf(shelves), picks) }
    val notice = homeNotice(feed)
    val pulse = if (feed is FeedState.Loading || loadingMore) rememberSkeletonPulse() else null

    var focused by remember { mutableStateOf<Song?>(null) }
    val heroHeight = with(LocalDensity.current) { 220.dp.roundToPx() }
    LaunchedEffect(listState, picks.isEmpty(), heroHeight) {
        // The page takes on the colours of the cover in front for as long as it can be seen.
        snapshotFlow {
            val inView = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < heroHeight
            if (inView && picks.isNotEmpty()) focused?.thumbnail else null
        }.collect { onBackdrop(it) }
    }
    ScrollToTopOnTap(listState)

    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            // Signature: the sheet already ends above the bar, so little bottom room is needed.
            contentPadding = PaddingValues(top = statusTop + 70.dp, bottom = if (signature) 32.dp else 190.dp),
            verticalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            if (picks.isNotEmpty()) {
                item(key = "top_picks", contentType = "carousel") {
                    TopPicksStage(enabled = signature) {
                        TopPicksCarousel(
                            items = picks,
                            currentVideoId = currentVideoId,
                            isPlaying = isPlaying,
                            onPlay = { onPlaySong(picks, picks.indexOf(it)) },
                            onFocus = { focused = it },
                            onTogglePlay = onTogglePlay,
                        )
                    }
                }
            } else if (feed is FeedState.Loading && pulse != null) {
                item(key = "top_picks_loading", contentType = "carousel_loading") {
                    TopPicksStage(enabled = signature) { CarouselSkeleton(pulse) }
                }
            } else if (notice != null) {
                item(key = "notice", contentType = "notice") {
                    val icon = when (feed) {
                        FeedState.SignedOut -> Icons.Rounded.Person
                        FeedState.Failed -> Icons.Rounded.CloudOff
                        else -> Icons.Rounded.MusicNote
                    }
                    HomeNotice(notice, icon, onClick = if (feed is FeedState.SignedOut) onSignIn else onRetry)
                }
            }

            if (recent.isNotEmpty()) {
                section("jump_back_in", "Jump back in", "See all", onSeeAll) {
                    if (skin.tiled) {
                        JumpBackTiles(recent, currentVideoId, onPlaySong)
                    } else {
                        val last = remember(recent) { Shelf("Jump back in", recent.take(12)) }
                        CardShelf(last, currentVideoId, onPlaySong, onOpen)
                    }
                }
            }

            below.forEachIndexed { i, shelf ->
                // Both lead to the same page, so Glass needs only the one on top.
                val history = i == 0 && (signature || recent.isEmpty())
                val columns = skin.tiled && standsInColumns(shelf)
                section("shelf-$i-${shelf.title}", shelf.title, if (history) "History" else null, onHistory, type = if (columns) "columns" else "cards") {
                    if (columns) {
                        SongColumns(shelf.items, currentVideoId, onPlaySong, onPlayNext, onAddToQueue)
                    } else {
                        CardShelf(shelf, currentVideoId, onPlaySong, onOpen)
                    }
                    if (i == below.lastIndex) LaunchedEffect(shelves.size) { onNearEnd() }
                }
            }

            if (feed !is FeedState.Ready && quickPicks.isNotEmpty()) {
                section("quick_picks", "Picked for you", "History", onHistory) {
                    if (skin.tiled) {
                        SongColumns(quickPicks, currentVideoId, onPlaySong, onPlayNext, onAddToQueue)
                    } else {
                        PickedCards(quickPicks, onPlaySong)
                    }
                }
            }

            if (feed is FeedState.SignedOut) {
                section("moods", "Mixes for every mood") { MoodTilesRow(onMood) }
            }
            if (pulse != null) {
                item(key = "loading_more", contentType = "loading") { ShelfSkeleton(cards = !skin.tiled || loadingMore, pulse) }
            }
        }
        if (signature) StatusBarFade(statusTop)
    }
}

/** A heading and what stands under it. Sections of one [type] are built alike, so the list can use one again for the next. */
private fun LazyListScope.section(
    key: String,
    title: String,
    action: String? = null,
    onAction: () -> Unit = {},
    type: String = key,
    content: @Composable () -> Unit,
) {
    item(key = key, contentType = type) {
        Column(Modifier.fillMaxWidth()) {
            SectionHeading(title, action, onAction)
            Spacer(Modifier.height(4.dp))
            content()
        }
    }
}

/** Songs that go with what was on last, while there are no shelves: soft cards in Signature's own shape. */
@Composable
private fun PickedCards(songs: List<Song>, onPlaySong: (List<Song>, Int) -> Unit) {
    CardStrip {
        itemsIndexed(songs, key = { i, song -> "${song.videoId}-$i" }) { i, song ->
            PickCard(
                title = song.title,
                subtitle = song.artist,
                image = song.thumbnail,
                index = i,
                onClick = { onPlaySong(songs, i) },
                modifier = Modifier.alsoHold(holdForMenu(song)),
            )
        }
    }
}

/**
 * A strip behind the status bar so scrolled content doesn't run under the clock; it fades out below
 * the bar so the page melts into it instead of ending on a hard line.
 */
@Composable
private fun StatusBarFade(statusTop: Dp) {
    val fade = 36.dp
    val solid = statusTop / (statusTop + fade)
    Box(
        Modifier
            .fillMaxWidth()
            .height(statusTop + fade)
            .background(
                Brush.verticalGradient(
                    0f to Dot.Black,
                    solid * 0.7f to Dot.Black,
                    solid to Dot.Black.copy(alpha = 0.82f),
                    solid + (1f - solid) * 0.5f to Dot.Black.copy(alpha = 0.32f),
                    1f to Dot.Black.copy(alpha = 0f),
                ),
            ),
    )
}

/** "Good morning" / "Good afternoon" / "Good evening" for the Home title. */
internal fun greeting(): String {
    val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    return when (h) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        else -> "Good evening"
    }
}
