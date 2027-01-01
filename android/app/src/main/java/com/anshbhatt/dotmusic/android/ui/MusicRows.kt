package com.anshbhatt.dotmusic.android.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.anshbhatt.dotmusic.android.data.ItemKind
import com.anshbhatt.dotmusic.android.data.MusicItem
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.ui.player.DotTime

/** How far rows keep from the screen's sides, unless a page has its own margin. */
internal val RowEdge = 20.dp

private val RowHeight = 72.dp

/**
 * A song in a list. Swiping it right plays it next, left puts it in the queue; the three dots, or
 * holding it, open its sheet with the same two and more. [number] shows its place on an album
 * instead of the cover. [extra] are this page's own lines for the sheet, [edge] is its side margin.
 */
@Composable
fun SongListRow(
    song: Song,
    number: Int?,
    isCurrent: Boolean,
    onClick: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    extra: List<SongMenuEntry> = emptyList(),
    edge: Dp = RowEdge,
) {
    SongRow(
        song = song,
        subtitle = artistLine(song),
        isCurrent = isCurrent,
        onClick = onClick,
        onSwipe = { side -> if (side == SwipeSide.PLAY_NEXT) onPlayNext() else onAddToQueue() },
        number = number,
        extra = extra,
        edge = edge,
    )
}

/** Anything in a list. Songs work like [SongListRow]; an album, playlist or artist opens its page. */
@Composable
fun MusicItemRow(
    item: MusicItem,
    isCurrent: Boolean,
    onClick: () -> Unit,
    onPlayNext: (() -> Unit)? = null,
    onAddToQueue: (() -> Unit)? = null,
    edge: Dp = RowEdge,
) {
    val song = item.song
    if (song != null && onPlayNext != null && onAddToQueue != null) {
        SongRow(
            song = song,
            subtitle = if (item.subtitle.isBlank() || item.subtitle == song.artist) artistLine(song) else AnnotatedString(item.subtitle),
            isCurrent = isCurrent,
            onClick = onClick,
            onSwipe = { side -> if (side == SwipeSide.PLAY_NEXT) onPlayNext() else onAddToQueue() },
            edge = edge,
        )
        return
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isCurrent) Modifier.currentPane(edge) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = RowHeight)
            // The arrow's tip is 7.5 dp inside its icon, so this lets it end where the page's text does.
            .padding(start = edge, end = (edge - 7.5.dp).coerceAtLeast(0.dp)),
    ) {
        SmallCover(item.thumbnail, item.kind)
        RowText(item.title, AnnotatedString(item.subtitle.ifBlank { item.kind.word }), isCurrent, dot = isCurrent)
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = Dot.Text3,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * The song row behind both of them and Home's columns. Where the rows lie in something that goes
 * sideways itself they can't be swiped ([swipes]); by speech both actions are still there. A list
 * has many of these, so everything a swipe needs is only there while that one row is out of its place.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SongRow(
    song: Song,
    subtitle: AnnotatedString,
    isCurrent: Boolean,
    onClick: () -> Unit,
    onSwipe: (SwipeSide) -> Unit,
    modifier: Modifier = Modifier,
    swipes: Boolean = true,
    number: Int? = null,
    extra: List<SongMenuEntry> = emptyList(),
    edge: Dp = RowEdge,
    height: Dp = if (number == null) RowHeight else 60.dp,
    cover: Dp = 56.dp,
    time: Boolean = true,
) {
    val swipe = remember { RowSwipe() }
    val menu = LocalSongMenu.current
    Box(modifier = if (swipes) modifier.swipeRow(swipe, onSwipe) else modifier) {
        SwipeHint(swipe)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (swipe.side != null) Modifier.graphicsLayer { translationX = swipe.x } else Modifier)
                .then(if (isCurrent) Modifier.currentPane(edge) else Modifier)
                .sameBySpeech(onSwipe)
                .combinedClickable(
                    role = Role.Button,
                    onLongClickLabel = "More options",
                    onLongClick = holdForMenu(song, extra),
                    onClick = onClick,
                )
                .heightIn(min = height)
                .padding(start = edge),
        ) {
            if (number != null) {
                TrackNumber(number, isCurrent)
            } else {
                SmallCover(song.thumbnail, ItemKind.SONG, size = cover)
            }
            RowText(song.title, subtitle, isCurrent, dot = isCurrent && number == null, signs = phoneSign(song, Dot.Text2))
            if (time && song.durationSec > 0 && roomForTime()) {
                DotTime(formatTime(song.durationSec * 1000L), color = Dot.Text2, size = DotType.Md)
            }
            MoreButton(song.title, edge, onClick = { menu?.show(song, extra) })
        }
    }
}

/** Title over subtitle, taking the room that is left. The song that is on has its dot in front. */
@Composable
private fun RowScope.RowText(title: String, subtitle: AnnotatedString, strong: Boolean, dot: Boolean, signs: Map<String, InlineTextContent> = emptyMap()) {
    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.weight(1f).padding(start = 14.dp, end = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (dot) {
                LiveDot()
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = title,
                style = DotText.Body.copy(fontSize = DotType.Lg, fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (subtitle.isNotEmpty()) {
            Text(
                text = subtitle,
                style = DotText.Body.copy(fontSize = DotType.Md, color = Dot.Text2),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                inlineContent = signs,
            )
        }
    }
}

/** A song's place on its album; the dot takes its place while the song is on. */
@Composable
private fun TrackNumber(number: Int, isCurrent: Boolean) {
    Box(Modifier.size(width = 28.dp, height = 56.dp), contentAlignment = Alignment.Center) {
        if (isCurrent) {
            LiveDot()
        } else {
            Text(number.toString(), style = DotText.Body.copy(color = Dot.Text2), maxLines = 1, softWrap = false)
        }
    }
}

/** What swiping does, for people who use the phone by ear. */
private fun Modifier.sameBySpeech(onSwipe: (SwipeSide) -> Unit): Modifier = semantics {
    customActions = listOf(
        CustomAccessibilityAction("Play next") {
            onSwipe(SwipeSide.PLAY_NEXT)
            true
        },
        CustomAccessibilityAction("Add to queue") {
            onSwipe(SwipeSide.QUEUE)
            true
        },
    )
}

/** On narrow screens and with large text the time makes room for the title. */
internal fun fitsTime(screenWidthDp: Int, fontScale: Float): Boolean = screenWidthDp / fontScale >= 340f

@Composable
private fun roomForTime(): Boolean = fitsTime(LocalConfiguration.current.screenWidthDp, LocalDensity.current.fontScale)

/** What an item is, where it says nothing about itself. */
internal val ItemKind.word: String
    get() = when (this) {
        ItemKind.SONG -> "Song"
        ItemKind.ALBUM -> "Album"
        ItemKind.PLAYLIST -> "Playlist"
        ItemKind.ARTIST -> "Artist"
    }
