package com.anshbhatt.dotmusic.android.ui

import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anshbhatt.dotmusic.android.data.ArtistPage
import com.anshbhatt.dotmusic.android.data.ItemKind
import com.anshbhatt.dotmusic.android.data.MusicItem
import com.anshbhatt.dotmusic.android.data.PlaylistPage
import com.anshbhatt.dotmusic.android.data.Privacy
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.local.PhoneId
import com.anshbhatt.dotmusic.android.ui.player.OnArtButton

/*
 * The pages of a playlist, an album and an artist. Each is one list from its first frame: the
 * header shows what the tapped card already told ([PagePreview]) and stays where it is while the
 * songs under it arrive, so nothing jumps.
 */

@Composable
fun PlaylistPageScreen(
    state: LoadState<PlaylistPage>,
    currentVideoId: String?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPlayList: (List<Song>, Int) -> Unit,
    onPlaySong: (List<Song>, Int) -> Unit,
    onShuffle: (List<Song>) -> Unit,
    onRadio: (String) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    owned: Boolean,
    onToggleSave: () -> Unit,
    onEdit: (String?, String?, Privacy?) -> Unit,
    onDelete: () -> Unit,
    onRemoveTrack: (Int) -> Unit,
    onMoveTrack: (Int, Int) -> Unit,
    preview: PagePreview? = null,
) {
    val page = (state as? LoadState.Ready)?.value
    val tracks = page?.tracks.orEmpty()
    val first = remember(preview) { pageHead(preview) }
    val head = remember(page, first) { page?.let { pageHead(it) } ?: first }
    val art = head.art?.takeIf { it.isNotBlank() } ?: tracks.firstOrNull()?.thumbnail
    val pulse = if (state is LoadState.Loading) rememberSkeletonPulse() else null
    val signature = LocalSkin.current == Skin.SIGNATURE
    val play = { onPlayList(tracks, 0) }

    PageStage(art) {
        val list = rememberLazyListState()
        val top = statusBarHeight() + if (signature) PageBarHeight + 6.dp else 10.dp
        val scroll = rememberHeaderScroll(list, top)
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(top = top, bottom = barRoom(150.dp)),
            modifier = scroll.underBar().fillMaxSize(),
        ) {
            item(key = "head", contentType = "head") {
                val radioId = page?.radioId
                val saved = page?.saved?.takeIf { page.saveId != null }
                if (signature) {
                    SleevePoster(
                        kind = head.kind,
                        label = head.author,
                        title = head.title,
                        meta = head.facts,
                        image = art,
                        firstImage = first.art,
                        pulse = pulse,
                        enabled = tracks.isNotEmpty(),
                        onPlay = play,
                        onShuffle = { onShuffle(tracks) },
                        modifier = scroll.header(),
                        titleModifier = scroll.title(),
                        extras = {
                            if (radioId != null) {
                                RoundAction(Icons.Rounded.Radio, "Radio", filled = false, onClick = { onRadio(radioId) })
                                Spacer(Modifier.width(8.dp))
                            }
                            if (saved != null) {
                                RoundAction(
                                    icon = if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                    contentDescription = if (saved) "Saved" else "Save",
                                    filled = false,
                                    onClick = onToggleSave,
                                    tint = if (saved) Dot.Red else null,
                                )
                            }
                        },
                    )
                } else {
                    CoverHeader(head, first.art, scroll, pulse) {
                        MainAction("Play", Icons.Rounded.PlayArrow, play, Modifier.weight(1f), enabled = tracks.isNotEmpty())
                        Spacer(Modifier.width(10.dp))
                        SideAction(Icons.Rounded.Shuffle, "Shuffle", { onShuffle(tracks) }, enabled = tracks.isNotEmpty())
                        LateAction(pulse, button = radioId?.let { id -> { SideAction(Icons.Rounded.Radio, "Radio", { onRadio(id) }) } })
                        LateAction(
                            pulse,
                            button = saved?.let {
                                {
                                    SideAction(
                                        icon = if (it) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                        label = if (it) "Saved" else "Save",
                                        onClick = onToggleSave,
                                        on = it,
                                    )
                                }
                            },
                        )
                    }
                }
            }
            when (state) {
                is LoadState.Loading -> loadingRows(pulse)
                is LoadState.Failed -> failed("This didn't load", state.message, onRetry)
                is LoadState.Ready -> {
                    playlistSongs(state.value, currentVideoId, owned, onPlaySong, onPlayNext, onAddToQueue, onRemoveTrack, onMoveTrack)
                    about(state.value.description)
                }
            }
        }
        PageBar(
            title = head.title,
            scroll = scroll,
            onBack = onBack,
            onPlay = play.takeIf { tracks.isNotEmpty() },
            actions = { if (owned && page != null) PlaylistOptions(page, onEdit, onDelete) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArtistPageScreen(
    state: LoadState<ArtistPage>,
    currentVideoId: String?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPlaySong: (List<Song>, Int) -> Unit,
    onShuffle: (List<Song>) -> Unit,
    onRadio: (playlistId: String, videoId: String?) -> Unit,
    onOpen: (MusicItem) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onToggleSubscribe: () -> Unit,
    preview: PagePreview? = null,
) {
    val page = (state as? LoadState.Ready)?.value
    val songs = page?.songs.orEmpty()
    val name = page?.name ?: preview?.title.orEmpty()
    val listeners = page?.subscribers ?: remember(preview) { cardFacts(preview?.subtitle.orEmpty(), ItemKind.ARTIST) }
    val art = (page?.thumbnail ?: preview?.art)?.takeIf { it.isNotBlank() }
    val pulse = if (state is LoadState.Loading) rememberSkeletonPulse() else null
    val signature = LocalSkin.current == Skin.SIGNATURE
    val radio: (() -> Unit)? = page?.radioPlaylistId?.let { id -> { onRadio(id, page.radioVideoId) } }
    val followed = page?.subscribed?.takeIf { page.channelId != null }

    PageStage(art) {
        val list = rememberLazyListState()
        val top = if (signature) statusBarHeight() + PageBarHeight + 6.dp else 0.dp
        val scroll = rememberHeaderScroll(list, top)
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(top = top, bottom = barRoom(150.dp)),
            modifier = scroll.underBar().fillMaxSize(),
        ) {
            item(key = "head", contentType = "head") {
                if (signature) {
                    ArtistPoster(
                        name = name,
                        subscribers = listeners,
                        image = art,
                        firstImage = preview?.art,
                        pulse = pulse,
                        modifier = scroll.header(),
                        titleModifier = scroll.title(),
                    )
                } else {
                    PhotoHeader(
                        name = name,
                        listeners = listeners,
                        photo = art,
                        firstPhoto = preview?.art,
                        scroll = scroll,
                        pulse = pulse,
                        follow = followed?.let { { FollowButton(it, onToggleSubscribe) } },
                    ) {
                        MainAction("Shuffle", Icons.Rounded.Shuffle, { onShuffle(songs) }, Modifier.weight(1f), enabled = songs.isNotEmpty())
                        if (radio != null || pulse != null) {
                            Spacer(Modifier.width(10.dp))
                            SidePill("Radio", { radio?.invoke() }, Modifier.weight(1f), icon = Icons.Rounded.Radio, enabled = radio != null)
                        }
                    }
                }
            }
            if (signature) {
                item(key = "actions", contentType = "actions") {
                    // With large text on a small phone the last button goes to a second line.
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = PageEdge, vertical = 12.dp),
                    ) {
                        val middle = Modifier.align(Alignment.CenterVertically)
                        DotButton("Shuffle", { onShuffle(songs) }, middle, DotButtonKind.Primary, Icons.Rounded.Shuffle, enabled = songs.isNotEmpty())
                        if (followed != null) DotButton(if (followed) "Following" else "Follow", onToggleSubscribe, middle)
                        if (radio != null) RoundAction(Icons.Rounded.Radio, "Radio", filled = false, onClick = radio)
                    }
                }
            }
            when (state) {
                is LoadState.Loading -> {
                    item(key = "top-songs", contentType = "title") { Arriving { PageSection("Top songs") } }
                    loadingRows(pulse)
                }
                is LoadState.Failed -> failed("This didn't load", state.message, onRetry)
                is LoadState.Ready -> {
                    artistMusic(state.value, currentVideoId, onPlaySong, onOpen, onPlayNext, onAddToQueue)
                    about(state.value.description)
                }
            }
        }
        PageBar(
            title = name,
            scroll = scroll,
            onBack = onBack,
            onPlay = { onShuffle(songs) }.takeIf { songs.isNotEmpty() },
            playIcon = Icons.Rounded.Shuffle,
            playLabel = "Shuffle",
        )
    }
}

/** What comes and goes under a header fades in place; songs that are moved slide to their new row. */
@Composable
private fun LazyItemScope.Arriving(content: @Composable () -> Unit) {
    Box(
        Modifier.animateItem(
            fadeInSpec = tween(Motion.MEDIUM, easing = Motion.StandardEase),
            placementSpec = spring(dampingRatio = 0.85f, stiffness = 380f),
            fadeOutSpec = tween(Motion.FAST),
        ),
    ) { content() }
}

private fun LazyListScope.loadingRows(pulse: State<Float>?) = item(key = "loading", contentType = "loading") {
    Arriving { SkeletonRows(8, pulse = pulse ?: rememberSkeletonPulse()) }
}

private fun LazyListScope.failed(title: String, message: String, onRetry: () -> Unit) = item(key = "failed", contentType = "failed") {
    Arriving { FailedNote(title, message, onRetry, Modifier.padding(horizontal = PageEdge, vertical = 12.dp)) }
}

private fun LazyListScope.about(description: String) {
    if (description.isBlank()) return
    item(key = "about", contentType = "about") {
        Arriving { AboutCard(description, Modifier.padding(start = PageEdge, end = PageEdge, top = 22.dp, bottom = 12.dp)) }
    }
}

private fun LazyListScope.playlistSongs(
    page: PlaylistPage,
    currentVideoId: String?,
    owned: Boolean,
    onPlaySong: (List<Song>, Int) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onRemoveTrack: (Int) -> Unit,
    onMoveTrack: (Int, Int) -> Unit,
) {
    val tracks = page.tracks
    val numbered = isAlbum(page.kind)
    val keys = songKeys(tracks)
    itemsIndexed(tracks, key = { index, _ -> keys[index] }, contentType = { _, _ -> "song" }) { index, song ->
        Arriving {
            SongListRow(
                song = song,
                number = if (numbered) index + 1 else null,
                isCurrent = song.videoId == currentVideoId,
                onClick = { onPlaySong(tracks, index) },
                onPlayNext = { onPlayNext(song) },
                onAddToQueue = { onAddToQueue(song) },
                extra = if (owned) ownerEntries(index, tracks.lastIndex, onRemoveTrack, onMoveTrack) else emptyList(),
            )
        }
    }
    if (tracks.isEmpty()) {
        item(key = "empty", contentType = "empty") { Quiet("No songs in here yet.") }
    } else if (page.continuation != null) {
        item(key = "more", contentType = "empty") { Quiet("These are the first ${songCount(tracks.size)}.") }
    }
}

/** What the owner of a playlist can do with one of its songs, for the song sheet. */
private fun ownerEntries(index: Int, last: Int, onRemove: (Int) -> Unit, onMove: (Int, Int) -> Unit): List<SongMenuEntry> = buildList {
    if (index > 0) add(SongMenuEntry(Icons.Rounded.ArrowUpward, "Move up") { onMove(index, index - 1) })
    if (index < last) add(SongMenuEntry(Icons.Rounded.ArrowDownward, "Move down") { onMove(index, index + 1) })
    add(SongMenuEntry(Icons.Rounded.PlaylistRemove, "Remove from this playlist") { onRemove(index) })
}

@Composable
private fun Quiet(text: String) {
    Text(
        text,
        style = DotText.Body.copy(color = Dot.Text2, textAlign = TextAlign.Center, lineHeight = 20.sp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = PageEdge, vertical = 20.dp),
    )
}

private fun LazyListScope.artistMusic(
    page: ArtistPage,
    currentVideoId: String?,
    onPlaySong: (List<Song>, Int) -> Unit,
    onOpen: (MusicItem) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
) {
    val songs = page.songs
    if (songs.isNotEmpty()) {
        item(key = "top-songs", contentType = "title") {
            val all = page.songsPlaylistId
            Arriving {
                PageSection(if (PhoneId.isArtist(page.id)) "Songs" else "Top songs", action = if (all != null) "See all" else null) {
                    if (all != null) onOpen(MusicItem(ItemKind.PLAYLIST, all, "Top songs", "Playlist • ${page.name}", page.thumbnail))
                }
            }
        }
        val keys = songKeys(songs)
        itemsIndexed(songs, key = { index, _ -> keys[index] }, contentType = { _, _ -> "song" }) { index, song ->
            Arriving {
                SongListRow(
                    song = song,
                    number = null,
                    isCurrent = song.videoId == currentVideoId,
                    onClick = { onPlaySong(songs, index) },
                    onPlayNext = { onPlayNext(song) },
                    onAddToQueue = { onAddToQueue(song) },
                )
            }
        }
    }
    cardShelf("albums", "Albums", page.albums, onOpen)
    cardShelf("singles", "Singles & EPs", page.singles, onOpen)
    page.sections.forEachIndexed { i, (title, items) -> cardShelf("section-$i", title, items, onOpen, onPlaySong) }
}

/** A titled row of cards. Songs among them play as a list of their own ([onPlay]); the rest opens. */
private fun LazyListScope.cardShelf(
    key: String,
    title: String,
    items: List<MusicItem>,
    onOpen: (MusicItem) -> Unit,
    onPlay: ((List<Song>, Int) -> Unit)? = null,
) {
    if (items.isEmpty()) return
    item(key = key, contentType = "shelf") {
        Arriving {
            Column {
                PageSection(title)
                val songs = remember(items) { items.mapNotNull { it.song } }
                val lines = if (items.any { it.title.length > 16 }) 2 else 1
                LazyRow(
                    contentPadding = PaddingValues(horizontal = PageEdge),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(items, key = { index, item -> "${item.kind}-${item.id}-$index" }) { _, item ->
                        val song = item.song.takeIf { onPlay != null && item.kind == ItemKind.SONG }
                        ItemCard(
                            item,
                            onClick = { if (song != null) onPlay?.invoke(songs, songs.indexOf(song)) else onOpen(item) },
                            modifier = Modifier.width(156.dp),
                            lines = lines,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FollowButton(following: Boolean, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    DotButton(
        text = if (following) "Following" else "Follow",
        onClick = {
            haptics.confirm()
            onClick()
        },
        kind = DotButtonKind.Secondary,
    )
}

/** The owner's menu of a playlist, with what it opens. */
@Composable
private fun PlaylistOptions(page: PlaylistPage, onEdit: (String?, String?, Privacy?) -> Unit, onDelete: () -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }

    Box(Modifier.padding(start = 10.dp)) {
        if (LocalSkin.current == Skin.GLASS) {
            OnArtButton(Icons.Rounded.MoreVert, "Playlist options", { menuOpen = true })
        } else {
            DotIconButton(Icons.Rounded.MoreVert, "Playlist options", { menuOpen = true }, kind = DotIconKind.Glass)
        }
        GlassDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            MenuLine("Edit playlist") { menuOpen = false; editing = true }
            MenuLine("Delete playlist") { menuOpen = false; deleting = true }
        }
    }

    if (editing) {
        EditPlaylistDialog(
            initialTitle = page.title,
            initialDescription = page.description,
            onConfirm = { name, description, privacy ->
                editing = false
                if (name != null || description != null || privacy != null) onEdit(name, description, privacy)
            },
            onDismiss = { editing = false },
        )
    }
    if (deleting) {
        DotDialog(
            onDismiss = { deleting = false },
            title = "Delete ${page.title}?",
            actions = {
                DotButton("Cancel", { deleting = false }, kind = DotButtonKind.Secondary, small = true)
                DotButton(
                    text = "Delete",
                    onClick = {
                        deleting = false
                        onDelete()
                    },
                    kind = DotButtonKind.Accent,
                    small = true,
                )
            },
        ) {
            Text("It goes from your library for good. The songs themselves stay.", style = DotText.Body.copy(color = Dot.Text2, lineHeight = 20.sp))
        }
    }
}

@Composable
private fun MenuLine(text: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text, fontFamily = Geist, fontSize = DotType.Base, color = DotColors.OnSurface) },
        onClick = onClick,
    )
}

@Composable
private fun EditPlaylistDialog(
    initialTitle: String,
    initialDescription: String,
    onConfirm: (String?, String?, Privacy?) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initialTitle) }
    var description by remember { mutableStateOf(initialDescription) }
    var privacy by remember { mutableStateOf<Privacy?>(null) }
    val privacyOptions: List<Pair<Privacy?, String>> = listOf(
        null to "Keep as is",
        Privacy.PRIVATE to "Private",
        Privacy.UNLISTED to "Unlisted",
        Privacy.PUBLIC to "Public",
    )

    DotDialog(
        onDismiss = onDismiss,
        title = "Edit playlist",
        actions = {
            DotButton(
                text = "Cancel",
                onClick = onDismiss,
                kind = DotButtonKind.Secondary,
                small = true,
            )
            DotButton(
                text = "Save",
                onClick = {
                    val trimmedName = name.trim()
                    val trimmedDesc = description.trim()
                    val nameArg = trimmedName.takeIf { it != initialTitle.trim() }
                    val descArg = trimmedDesc.takeIf { it != initialDescription.trim() }
                    onConfirm(nameArg, descArg, privacy)
                },
                kind = DotButtonKind.Primary,
                small = true,
                enabled = name.isNotBlank(),
            )
        },
    ) {
        DotTextField(
            value = name,
            onValueChange = { if (it.length <= 150) name = it },
            placeholder = "Name",
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        DotTextField(
            value = description,
            onValueChange = { if (it.length <= 5000) description = it },
            placeholder = "Description",
            modifier = Modifier.fillMaxWidth(),
            singleLine = false,
        )
        privacyOptions.forEach { (option, label) ->
            DotOptionRow(
                label = label,
                selected = privacy == option,
                onClick = { privacy = option },
            )
        }
    }
}

