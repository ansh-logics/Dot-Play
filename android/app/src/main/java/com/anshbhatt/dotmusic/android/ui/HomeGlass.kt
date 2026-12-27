package com.anshbhatt.dotmusic.android.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anshbhatt.dotmusic.android.data.ItemKind
import com.anshbhatt.dotmusic.android.data.Song

/* What only Glass and Plain have on Home: tiles for what was on last, and songs in columns. */

/** The last songs as small panes, two in a row: the likeliest next tap, without scrolling. */
@Composable
internal fun JumpBackTiles(recent: List<Song>, currentVideoId: String?, onPlayList: (List<Song>, Int) -> Unit) {
    val columns = if (LocalConfiguration.current.screenWidthDp >= 600) 3 else 2
    val songs = remember(recent, columns) { jumpBackSongs(recent, columns) }
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(horizontal = Dot.SpaceEdge),
    ) {
        songs.chunked(columns).forEachIndexed { r, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.height(IntrinsicSize.Min)) {
                row.forEachIndexed { c, song ->
                    JumpBackTile(
                        song = song,
                        isCurrent = song.videoId == currentVideoId,
                        onClick = { onPlayList(songs, r * columns + c) },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun JumpBackTile(song: Song, isCurrent: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val press = remember { MutableInteractionSource() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .pressScale(press)
            .glass(RoundedCornerShape(18.dp))
            .combinedClickable(
                interactionSource = press,
                indication = null,
                role = Role.Button,
                onLongClickLabel = "More options",
                onLongClick = holdForMenu(song),
                onClick = onClick,
            )
            .heightIn(min = 60.dp)
            .padding(6.dp),
    ) {
        SmallCover(song.thumbnail, ItemKind.SONG, size = 48.dp, radius = 12.dp)
        Text(
            text = song.title,
            style = DotText.Body.copy(fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium, lineHeight = 18.sp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
        )
        if (isCurrent) {
            LiveDot()
            Spacer(Modifier.width(10.dp))
        }
    }
}

/** The air above the first row and below the last isn't counted, so all sections stand equally far apart. */
private fun Modifier.withoutAir(air: Dp): Modifier = layout { measurable, constraints ->
    val rows = measurable.measure(constraints)
    layout(rows.width, rows.height - 2 * air.roundToPx()) { rows.place(0, -air.roundToPx()) }
}

/** Songs in short columns to flick through sideways: a dozen of them in the height of four. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SongColumns(
    songs: List<Song>,
    currentVideoId: String?,
    onPlayList: (List<Song>, Int) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
) {
    val screen = LocalConfiguration.current
    val rows = columnRows(songs.size, screen.screenHeightDp)
    val columns = remember(songs, rows) { songs.chunked(rows) }
    // The next column looks in from the side, so it is clear there is more.
    val width = if (columns.size == 1) screen.screenWidthDp.dp - 16.dp else minOf(screen.screenWidthDp.dp - 48.dp, 380.dp)
    val list = rememberLazyListState()
    LazyRow(
        state = list,
        flingBehavior = rememberSnapFlingBehavior(list, SnapPosition.Start),
        // Each row brings the other half of the page's margin itself, for the pane behind the current song.
        contentPadding = PaddingValues(horizontal = 8.dp),
        modifier = Modifier.withoutAir(6.dp),
    ) {
        itemsIndexed(columns, key = { c, column -> "$c-${column.first().videoId}" }, contentType = { _, _ -> "column" }) { c, column ->
            Column(Modifier.width(width)) {
                column.forEachIndexed { r, song ->
                    SongRow(
                        song = song,
                        subtitle = artistLinks(song.artist),
                        isCurrent = song.videoId == currentVideoId,
                        onClick = { onPlayList(songs, c * rows + r) },
                        onSwipe = { side -> if (side == SwipeSide.PLAY_NEXT) onPlayNext(song) else onAddToQueue(song) },
                        swipes = false,
                        edge = 8.dp,
                        height = 62.dp,
                        cover = 50.dp,
                        time = false,
                    )
                }
            }
        }
    }
}
