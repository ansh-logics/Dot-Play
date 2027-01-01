package com.anshbhatt.dotmusic.android.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anshbhatt.dotmusic.android.data.ItemKind
import com.anshbhatt.dotmusic.android.data.MusicItem
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.local.PhoneId
import com.anshbhatt.dotmusic.android.local.PhoneLibrary
import com.anshbhatt.dotmusic.android.local.PhoneLikes
import com.anshbhatt.dotmusic.android.local.PhoneState
import com.anshbhatt.dotmusic.android.local.PhoneStore

/* The music files on this phone: the way in from the Library, and their page. */

private const val TITLE = "On this phone"

/** With fewer songs than this everything is in sight, and there is nothing to look for. */
private const val ENOUGH_TO_SEARCH = 12

/** The way to the music files on this phone, at the top of the Library. */
@Composable
internal fun OnThisPhoneCard(onOpen: (MusicItem) -> Unit, modifier: Modifier = Modifier) {
    val state by PhoneStore.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        PhoneStore.open()
        onPauseOrDispose { }
    }
    val library = (state as? PhoneState.Here)?.library
    val covers = remember(library) { library?.let(::newestCovers).orEmpty() }
    val about = when {
        library == null -> "Your own music files, without internet"
        library.isEmpty -> "No music files yet"
        else -> songCount(library.songs.size)
    }
    val press = remember { MutableInteractionSource() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .pressScale(press)
            .pageCard(cardShape(24.dp))
            .clickable(press, indication = null, role = Role.Button) {
                onOpen(MusicItem(ItemKind.PLAYLIST, PhoneId.EVERYTHING, TITLE, "", covers.firstOrNull().orEmpty()))
            }
            .padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
    ) {
        Box(Modifier.size(44.dp).clip(cardShape(14.dp)).background(Dot.Text.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Smartphone, contentDescription = null, tint = Dot.Text, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(TITLE, style = DotText.BodyStrong.copy(fontSize = DotType.Lg), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(about, style = DotText.Body.copy(fontSize = DotType.Md, color = Dot.Text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (cover in covers) SmallCover(cover, ItemKind.SONG, size = 36.dp, radius = 9.dp)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = Dot.Text3, modifier = Modifier.padding(start = 6.dp).size(20.dp))
    }
}

/** The covers of the last two albums that came to this phone. */
private fun newestCovers(library: PhoneLibrary): List<String> = library.newest
    .asSequence()
    .distinctBy { song -> PhoneId.songNumber(song.videoId)?.let(library::file)?.albumNumber }
    .mapNotNull { it.thumbnail }
    .take(2)
    .toList()

private enum class Shelf(val label: String) { SONGS("Songs"), ALBUMS("Albums"), ARTISTS("Artists"), LIKED("Liked") }

/** What the lists on the page do when something in them is tapped. */
@Immutable
private class PhoneActions(
    val currentVideoId: String?,
    val onOpen: (MusicItem) -> Unit,
    val onPlaySong: (List<Song>, Int) -> Unit,
    val onPlayNext: (Song) -> Unit,
    val onAddToQueue: (Song) -> Unit,
)

@Composable
internal fun OnThisPhoneScreen(
    currentVideoId: String?,
    onBack: () -> Unit,
    onOpen: (MusicItem) -> Unit,
    onPlayList: (List<Song>, Int) -> Unit,
    onPlaySong: (List<Song>, Int) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
) = PhonePage(on = true) {
    val state by PhoneStore.state.collectAsStateWithLifecycle()
    val library = (state as? PhoneState.Here)?.library
    val likes by PhoneLikes.ids.collectAsStateWithLifecycle()
    val liked = remember(library, likes) { library?.songs.orEmpty().filter { it.videoId in likes } }
    var picked by rememberSaveable { mutableStateOf(Shelf.SONGS) }
    // The last heart may be taken back while the page is on it.
    val shelf = if (picked == Shelf.LIKED && liked.isEmpty()) Shelf.SONGS else picked
    var newestFirst by rememberSaveable { mutableStateOf(false) }
    var typed by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    val songs = remember(library, liked, shelf, newestFirst, typed.text) {
        val all = when {
            library == null -> emptyList()
            shelf == Shelf.LIKED -> liked
            newestFirst -> library.newest
            else -> library.songs
        }
        library?.find(typed.text, all) ?: all
    }
    val actions = PhoneActions(currentVideoId, onOpen, onPlaySong, onPlayNext, onAddToQueue)
    val play = { onPlayList(songs, 0) }
    val shuffle = { onPlayList(songs.shuffled(), 0) }
    val beside = maxOf(2, LocalConfiguration.current.screenWidthDp / 200)

    PageStage(library?.newest?.firstOrNull()?.thumbnail) {
        val list = rememberLazyListState()
        val top = statusBarHeight() + PageBarHeight + 6.dp
        val scroll = rememberHeaderScroll(list, top)
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(top = top, bottom = barRoom(150.dp)),
            modifier = scroll.underBar().fillMaxSize(),
        ) {
            item(key = "head", contentType = "head") {
                Header(library, songs.isNotEmpty(), play, shuffle, scroll.header(), scroll.title())
            }
            when (state) {
                PhoneState.Closed -> item(key = "ask", contentType = "note") { AskForMusic(Modifier.padding(top = 28.dp)) }
                PhoneState.Looking -> item(key = "loading", contentType = "note") { SkeletonRows(8, Modifier.padding(top = 12.dp)) }
                PhoneState.Failed -> item(key = "failed", contentType = "note") {
                    FailedNote("Your music didn't load", "The phone didn't say which files there are.", { PhoneStore.open(again = true) }, Modifier.padding(PageEdge))
                }
                is PhoneState.Here -> if (library == null || library.isEmpty) {
                    item(key = "empty", contentType = "note") {
                        EmptyNote(
                            Icons.Rounded.Smartphone,
                            "No music files yet",
                            "Copy songs to this phone, for example into its Music folder. They show up here by themselves.",
                            Modifier.padding(top = 28.dp),
                        )
                    }
                } else {
                    item(key = "shelves", contentType = "shelves") { Shelves(shelf, liked.isNotEmpty()) { picked = it } }
                    if (library.songs.size >= ENOUGH_TO_SEARCH) {
                        item(key = "find", contentType = "find") {
                            Find(typed, { typed = it }, newestFirst.takeIf { shelf == Shelf.SONGS }, { newestFirst = !newestFirst })
                        }
                    }
                    when (shelf) {
                        Shelf.SONGS, Shelf.LIKED -> songRows(songs, actions)
                        Shelf.ALBUMS -> albumCards(named(library.albums, typed.text), beside, actions)
                        Shelf.ARTISTS -> artistRows(named(library.artists, typed.text), actions)
                    }
                }
            }
        }
        PageBar(title = TITLE, scroll = scroll, onBack = onBack, onPlay = play.takeIf { songs.isNotEmpty() })
    }
}

@Composable
private fun Header(library: PhoneLibrary?, canPlay: Boolean, onPlay: () -> Unit, onShuffle: () -> Unit, modifier: Modifier, titleModifier: Modifier) {
    val signature = LocalSkin.current == Skin.SIGNATURE
    Column(modifier.fillMaxWidth().padding(horizontal = PageEdge)) {
        BigTitle(TITLE, if (signature) PosterLook else PlainTitleLook, titleModifier)
        if (library == null || library.isEmpty) return@Column
        Spacer(Modifier.height(if (signature) 12.dp else 4.dp))
        val facts = remember(library) { listOfNotNull(songCount(library.songs.size), totalTime(library.songs)).joinToString(" · ") }
        Text(facts, style = DotText.Body.copy(color = Dot.Text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (signature) {
                RoundPlay(Icons.Rounded.PlayArrow, "Play", onPlay, size = 56.dp, enabled = canPlay)
                Spacer(Modifier.width(12.dp))
                RoundAction(Icons.Rounded.Shuffle, "Shuffle", filled = false, onClick = onShuffle, enabled = canPlay)
            } else {
                MainAction("Play", Icons.Rounded.PlayArrow, onPlay, Modifier.weight(1f), enabled = canPlay)
                Spacer(Modifier.width(10.dp))
                SideAction(Icons.Rounded.Shuffle, "Shuffle", onShuffle, enabled = canPlay)
            }
        }
    }
}

@Composable
private fun Shelves(shelf: Shelf, hasLiked: Boolean, onPick: (Shelf) -> Unit) {
    val haptics = rememberHaptics()
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 14.dp).height(54.dp).horizontalScroll(rememberScrollState()).padding(horizontal = PageEdge),
    ) {
        for (option in Shelf.entries) {
            if (option == Shelf.LIKED && !hasLiked) continue
            DotChip(
                text = option.label,
                selected = option == shelf,
                onClick = {
                    haptics.tick()
                    onPick(option)
                },
                modifier = Modifier.semantics { selected = option == shelf },
            )
        }
    }
}

/** Where to type a name, and beside it the order of the songs; [newestFirst] is null where there is only one. */
@Composable
private fun Find(typed: TextFieldValue, onType: (TextFieldValue) -> Unit, newestFirst: Boolean?, onTurn: () -> Unit) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalFocusManager.current
    val haptics = rememberHaptics()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().padding(start = PageEdge, end = PageEdge, top = 2.dp, bottom = 8.dp),
    ) {
        SearchField(typed, onType, { keyboard.clearFocus() }, { onType(TextFieldValue()) }, {}, focus, Modifier.weight(1f))
        if (newestFirst != null) {
            SidePill(
                if (newestFirst) "Newest" else "A–Z",
                {
                    haptics.tick()
                    onTurn()
                },
                // As high as the field beside it.
                Modifier.heightIn(max = 52.dp),
                icon = Icons.Rounded.SwapVert,
            )
        }
    }
}

private fun named(items: List<MusicItem>, typed: String): List<MusicItem> {
    val asked = PhoneLibrary.plain(typed)
    return if (asked.isEmpty()) items else items.filter { asked in PhoneLibrary.plain("${it.title} ${it.subtitle}") }
}

private fun LazyListScope.songRows(songs: List<Song>, actions: PhoneActions) {
    if (songs.isEmpty()) return nothing()
    val keys = songKeys(songs)
    itemsIndexed(songs, key = { index, _ -> keys[index] }, contentType = { _, _ -> "song" }) { index, song ->
        SongListRow(
            song = song,
            number = null,
            isCurrent = song.videoId == actions.currentVideoId,
            onClick = { actions.onPlaySong(songs, index) },
            onPlayNext = { actions.onPlayNext(song) },
            onAddToQueue = { actions.onAddToQueue(song) },
        )
    }
}

private fun LazyListScope.artistRows(artists: List<MusicItem>, actions: PhoneActions) {
    if (artists.isEmpty()) return nothing()
    itemsIndexed(artists, key = { _, artist -> artist.id }, contentType = { _, _ -> "artist" }) { _, artist ->
        MusicItemRow(item = artist, isCurrent = false, onClick = { actions.onOpen(artist) })
    }
}

/** The albums as cards beside each other. The page is one list, so a row of cards is one of its lines. */
private fun LazyListScope.albumCards(albums: List<MusicItem>, count: Int, actions: PhoneActions) {
    if (albums.isEmpty()) return nothing()
    item(key = "cards-top", contentType = "gap") { Spacer(Modifier.height(4.dp)) }
    items(count = (albums.size + count - 1) / count, key = { "cards-${albums[it * count].id}" }, contentType = { "cards" }) { line ->
        val signature = LocalSkin.current == Skin.SIGNATURE
        val gap = if (signature) 14.dp else 12.dp
        val row = albums.subList(line * count, minOf(albums.size, (line + 1) * count))
        val letters = with(LocalDensity.current) {
            val card = (LocalConfiguration.current.screenWidthDp.dp - PageEdge * 2 - gap * (count - 1)) / count
            ((card - if (signature) 0.dp else 28.dp) / 8.2.sp.toDp()).toInt()
        }
        val lines = remember(row, letters) { nameLines(row.map { it.title }, count, letters).max() }
        Row(
            horizontalArrangement = Arrangement.spacedBy(gap),
            modifier = Modifier.fillMaxWidth().padding(start = PageEdge, end = PageEdge, bottom = if (signature) 20.dp else gap),
        ) {
            for (album in row) ItemCard(album, onClick = { actions.onOpen(album) }, modifier = Modifier.weight(1f), lines = lines)
            repeat(count - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

private fun LazyListScope.nothing() = item(key = "nothing", contentType = "note") {
    Text(
        "Nothing on this phone goes by that name.",
        style = DotText.Body.copy(color = Dot.Text2, textAlign = TextAlign.Center, lineHeight = 20.sp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = PageEdge, vertical = 24.dp),
    )
}

/** Asks Android for the music, only when the person taps the button. */
@Composable
private fun AskForMusic(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var asked by remember { mutableLongStateOf(0L) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        when {
            allowed -> PhoneStore.open()
            // No one answers that fast: Android has been told no twice and doesn't ask any more.
            SystemClock.elapsedRealtime() - asked < 600L -> openAppSettings(context)
        }
    }
    EmptyNote(
        icon = Icons.Rounded.Smartphone,
        title = "Play your own music",
        text = "See the songs, albums and artists from the music files on this phone, and play them without internet. The files stay where they are.",
        modifier = modifier,
    ) {
        DotButton(
            "Show my music",
            {
                asked = SystemClock.elapsedRealtime()
                ask.launch(PhoneStore.permission)
            },
            kind = DotButtonKind.Primary,
        )
    }
}

private fun openAppSettings(context: Context) {
    val name = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) "Music and audio" else "Storage"
    try {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        Toast.makeText(context, "Tap Permissions, then allow $name", Toast.LENGTH_LONG).show()
    } catch (_: ActivityNotFoundException) {
        // A phone without that page; the button can be tapped again.
    }
}
