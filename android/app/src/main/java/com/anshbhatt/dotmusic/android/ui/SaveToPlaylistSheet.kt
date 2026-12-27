package com.anshbhatt.dotmusic.android.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anshbhatt.dotmusic.android.data.PlaylistOption
import com.anshbhatt.dotmusic.android.data.Privacy
import com.anshbhatt.dotmusic.android.data.Song
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Long lists get a search field. */
private const val SEARCH_FROM = 7

/** Adds a song to a playlist, or takes it out again. */
@Composable
fun SaveToPlaylistSheet(
    song: Song,
    options: LoadState<List<PlaylistOption>>,
    onToggle: (PlaylistOption) -> Unit,
    onCreate: (String, Privacy) -> Unit,
    onDismiss: () -> Unit,
) {
    // Above the keyboard, so the playlists stay in sight while searching.
    DotGlassSheet(onDismiss = onDismiss, modifier = Modifier.imePadding(), maxHeightFraction = 0.8f) {
        val close = LocalCloseSheet.current
        val haptics = rememberHaptics()
        val scope = rememberCoroutineScope()
        var creating by remember { mutableStateOf(false) }

        SongInSheet(song)
        DotSheetRow("New playlist", { creating = true }, icon = Icons.Rounded.Add)
        when (options) {
            LoadState.Loading -> PlaylistsToCome()
            is LoadState.Failed -> SheetNote(failureText(options.message))
            is LoadState.Ready -> Playlists(options.value) { option ->
                haptics.confirm()
                onToggle(option)
                // Saved: the tick is seen, then the sheet goes. Taking a song out leaves it open.
                if (!option.contains) {
                    scope.launch {
                        delay(260)
                        close()
                    }
                }
            }
        }

        if (creating) {
            NewPlaylistDialog(
                onConfirm = { name, privacy ->
                    creating = false
                    onCreate(name, privacy)
                    close()
                },
                onDismiss = { creating = false },
            )
        }
    }
}

/** Which song this is about, with its cover, like the song sheet it is opened from. */
@Composable
private fun SongInSheet(song: Song) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp),
    ) {
        ArtOr(thumb(song.thumbnail, 240), Icons.Rounded.MusicNote, signSize = 24.dp, modifier = Modifier.size(60.dp).clip(SquircleShape(16.dp)))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Save to playlist", style = DotText.CardTitle)
            Spacer(Modifier.height(2.dp))
            Text(
                song.title,
                style = DotText.Body.copy(color = Dot.Text2, lineHeight = 19.sp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ColumnScope.Playlists(all: List<PlaylistOption>, onClick: (PlaylistOption) -> Unit) {
    var query by remember { mutableStateOf("") }
    if (all.size >= SEARCH_FROM) {
        DotTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = "Search playlists",
            pill = true,
            leadingIcon = Icons.Rounded.Search,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        )
    }
    val found = remember(all, query) { all.filter { it.title.contains(query.trim(), ignoreCase = true) } }
    when {
        all.isEmpty() -> SheetNote("You don't have a playlist yet. Make the first one with this song.")
        found.isEmpty() -> SheetNote("No playlist with that name.")
    }
    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
        items(found, key = { it.id }) { option ->
            DotSheetRow(
                label = option.title,
                onClick = { onClick(option) },
                icon = when (option.privacy) {
                    Privacy.PRIVATE -> Icons.Rounded.Lock
                    Privacy.UNLISTED -> Icons.Rounded.Link
                    Privacy.PUBLIC -> Icons.Rounded.Public
                    null -> Icons.AutoMirrored.Rounded.QueueMusic
                },
                subtitle = option.privacy?.let(::privacyLabel),
                modifier = Modifier.semantics { stateDescription = if (option.contains) "The song is in it" else "The song is not in it" },
                trailing = {
                    Icon(
                        imageVector = if (option.contains) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline,
                        contentDescription = null,
                        tint = if (option.contains) Dot.Red else Dot.Text2,
                        modifier = Modifier.size(24.dp),
                    )
                },
            )
        }
    }
}

/** Playlists still loading: rows in the place they will have. */
@Composable
private fun PlaylistsToCome() {
    val pulse = rememberSkeletonPulse()
    Column(Modifier.clearAndSetSemantics { contentDescription = "Loading your playlists" }) {
        repeat(4) { i ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 20.dp)) {
                Spacer(Modifier.size(22.dp).skeleton(pulse, CircleShape))
                Spacer(Modifier.width(16.dp))
                Spacer(Modifier.width((110 + (i * 53) % 90).dp).height(14.dp).skeleton(pulse, cardShape(5.dp)))
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.size(22.dp).skeleton(pulse, CircleShape))
            }
        }
    }
}

@Composable
private fun SheetNote(text: String) {
    Text(
        text,
        style = DotText.Body.copy(color = Dot.Text2, lineHeight = 20.sp),
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
    )
}

@Composable
private fun NewPlaylistDialog(onConfirm: (String, Privacy) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var privacy by remember { mutableStateOf(Privacy.PRIVATE) }
    val field = remember { FocusRequester() }

    DotDialog(
        onDismiss = onDismiss,
        title = "New playlist",
        actions = {
            DotButton("Cancel", onDismiss, kind = DotButtonKind.Secondary, small = true)
            DotButton("Create", { onConfirm(name, privacy) }, kind = DotButtonKind.Primary, small = true, enabled = name.isNotBlank())
        },
    ) {
        DotTextField(
            value = name,
            onValueChange = { if (it.length <= 150) name = it },
            placeholder = "Name",
            focusRequester = field,
            modifier = Modifier.fillMaxWidth(),
        )
        // Ready to type: the dialog is a window of its own, and only one that has the focus gets a keyboard.
        val inFront = LocalWindowInfo.current.isWindowFocused
        LaunchedEffect(inFront) { if (inFront) field.requestFocus() }
        Column {
            Privacy.entries.forEach { option ->
                DotOptionRow(
                    label = privacyLabel(option),
                    selected = privacy == option,
                    onClick = { privacy = option },
                )
            }
        }
    }
}

private fun privacyLabel(privacy: Privacy): String = when (privacy) {
    Privacy.PRIVATE -> "Private"
    Privacy.UNLISTED -> "Unlisted"
    Privacy.PUBLIC -> "Public"
}
