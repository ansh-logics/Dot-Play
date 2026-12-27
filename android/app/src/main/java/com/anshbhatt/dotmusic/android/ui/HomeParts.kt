package com.anshbhatt.dotmusic.android.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.anshbhatt.dotmusic.android.data.ItemKind
import com.anshbhatt.dotmusic.android.data.MusicItem
import com.anshbhatt.dotmusic.android.data.Shelf
import com.anshbhatt.dotmusic.android.data.Song

/** Glass and Plain lay Home out in tiles, columns and big cards; the other looks in strips of cards. */
internal val Skin.tiled: Boolean get() = this == Skin.GLASS || this == Skin.PLAIN

/** A section's name and, on the right, the way to the rest of it. */
@Composable
internal fun SectionHeading(title: String, action: String? = null, onAction: () -> Unit = {}, style: TextStyle = DotText.Heading) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
    ) {
        Text(
            text = title,
            style = style,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = Dot.SpaceEdge, end = 12.dp).semantics { heading() },
        )
        if (action != null) {
            // Tall and wide enough for a thumb, while the word itself ends on the page's edge line.
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .padding(end = Dot.SpaceEdge - 12.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onAction)
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 12.dp),
            ) {
                Text(action, style = DotText.Label.copy(color = Dot.Text2), maxLines = 1)
            }
        }
    }
}

/** How big Home's cards are in this look. */
@Composable
internal fun cardSize(): Dp = if (LocalSkin.current.tiled) 168.dp else 148.dp

/** A shelf as cards side by side. A song plays on through the shelf's songs; anything else opens its page. */
@Composable
internal fun CardShelf(
    shelf: Shelf,
    currentVideoId: String?,
    onPlayList: (List<Song>, Int) -> Unit,
    onOpen: (MusicItem) -> Unit,
    size: Dp = cardSize(),
) {
    val cards = remember(shelf) { shelf.everything() }
    val textDp = with(LocalDensity.current) { cardTitle().fontSize.toDp().value }
    val lines = remember(cards, size, textDp) { titleLines(cards.map { it.title }, size.value, textDp) }
    LazyRow(
        contentPadding = PaddingValues(horizontal = Dot.SpaceEdge),
        horizontalArrangement = Arrangement.spacedBy(if (LocalSkin.current.tiled) 12.dp else 14.dp),
    ) {
        itemsIndexed(
            cards,
            key = { index, item -> "${item.kind}-${item.id}-$index" },
            contentType = { _, item -> if (item.kind == ItemKind.ARTIST) "artist_card" else "card" },
        ) { _, item ->
            val song = item.song
            ShelfCard(
                item = item,
                size = size,
                isCurrent = song != null && song.videoId == currentVideoId,
                titleLines = lines,
                onClick = {
                    if (song == null) {
                        onOpen(item)
                    } else {
                        val at = shelf.items.indexOfFirst { it.videoId == song.videoId }
                        if (at >= 0) onPlayList(shelf.items, at) else onPlayList(listOf(song), 0)
                    }
                },
            )
        }
    }
}

@Composable
private fun cardTitle(): TextStyle =
    DotText.BodyStrong.copy(fontSize = if (LocalSkin.current.tiled) DotType.Lg else DotType.Base)

/**
 * A cover with its name below. Holding a song opens its sheet. All cards of a shelf keep room for
 * [titleLines], or the page would jump when the one with the long title comes in.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ShelfCard(item: MusicItem, size: Dp, isCurrent: Boolean, titleLines: Int, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    var spare by remember { mutableIntStateOf(0) }
    val round = item.kind == ItemKind.ARTIST
    val align = if (round) TextAlign.Center else TextAlign.Start
    Column(
        horizontalAlignment = if (round) Alignment.CenterHorizontally else Alignment.Start,
        modifier = Modifier
            .width(size)
            .pressScale(press)
            .combinedClickable(
                interactionSource = press,
                indication = null,
                role = Role.Button,
                onLongClickLabel = "More options",
                onLongClick = holdForMenu(item.song),
                onClick = onClick,
            ),
    ) {
        CardCover(item, size, isCurrent)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
        ) {
            if (isCurrent) {
                LiveDot()
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = item.title,
                style = cardTitle(),
                minLines = titleLines,
                maxLines = titleLines,
                overflow = TextOverflow.Ellipsis,
                textAlign = align,
                onTextLayout = { spare = it.size.height - it.getLineBottom(it.lineCount - 1).toInt() },
            )
        }
        Text(
            text = if (item.song != null) artistLinks(item.subtitle) else AnnotatedString(item.subtitle),
            style = DotText.Caption.copy(fontSize = if (LocalSkin.current.tiled) DotType.Md else DotType.Sm),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = align,
            // Right under the title, also where that has a line to spare.
            modifier = Modifier.offset { IntOffset(0, -spare) },
        )
    }
}

@Composable
private fun CardCover(item: MusicItem, size: Dp, isCurrent: Boolean) {
    val skin = LocalSkin.current
    val shape = when {
        item.kind == ItemKind.ARTIST -> CircleShape
        skin == Skin.SIGNATURE -> Squircle.Tile
        else -> RoundedCornerShape(if (skin.tiled) 22.dp else 12.dp)
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .cutOnce(shape)
            .background(if (skin == Skin.SIGNATURE) Dot.Elevated else Dot.Text.copy(alpha = 0.06f))
            .edgeLine(shape),
    ) {
        if (item.thumbnail.isBlank()) {
            Icon(item.kind.sign, contentDescription = null, tint = Dot.Text3, modifier = Modifier.size(size * 0.3f))
        } else {
            AsyncImage(
                model = thumb(item.thumbnail, if (size > 150.dp) 500 else 400),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (isCurrent) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Dot.Red),
            ) {
                Icon(Icons.Rounded.GraphicEq, contentDescription = "On now", tint = Dot.OnRed, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** A hair of light along a cover's edge, so a dark one doesn't melt into the page. Goes after the clip, which takes the outer half away. */
@Composable
internal fun Modifier.edgeLine(shape: Shape): Modifier {
    val strength = if (LocalSkin.current == Skin.GLASS) 0.18f else 0.08f
    return drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val line = Stroke(1.5.dp.toPx())
        onDrawWithContent {
            drawContent()
            drawOutline(outline, Dot.Text, alpha = strength, style = line)
        }
    }
}
