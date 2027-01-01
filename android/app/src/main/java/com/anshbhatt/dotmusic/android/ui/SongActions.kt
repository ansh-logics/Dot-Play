package com.anshbhatt.dotmusic.android.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.anshbhatt.dotmusic.android.data.ArtistLookup
import com.anshbhatt.dotmusic.android.data.BlockedArtists
import com.anshbhatt.dotmusic.android.data.Song

/** What can be done with any song, wherever it is shown. Provided by the app shell. */
data class SongActions(
    val saveToPlaylist: (Song) -> Unit,
    val toggleBlock: (Song) -> Unit,
    val isBlocked: (Song) -> Boolean,
    val playNext: (Song) -> Unit = {},
    val addToQueue: (Song) -> Unit = {},
)

val LocalSongActions = staticCompositionLocalOf<SongActions?> { null }

/** One more line for the song sheet, for the place it was opened from. */
class SongMenuEntry(val icon: ImageVector, val label: String, val onClick: () -> Unit)

/**
 * The song sheet: everything that can be done with a song, in reach of a thumb. Rows, cards and
 * covers open it with a long press or their ⋮ button: `LocalSongMenu.current?.show(song)`.
 */
@Stable
class SongMenu {
    internal class Request(val song: Song, val extra: List<SongMenuEntry>)

    internal var request by mutableStateOf<Request?>(null)

    /** [extra] comes last, before "Don't play": "Remove from this playlist". */
    fun show(song: Song, extra: List<SongMenuEntry> = emptyList()) {
        request = Request(song, extra)
    }
}

val LocalSongMenu = staticCompositionLocalOf<SongMenu?> { null }

/** Draws the song sheet. Belongs at the app's root, over the player and the bar. */
@Composable
fun SongMenuLayer(menu: SongMenu) {
    val open = menu.request ?: return
    key(open) {
        DotGlassSheet(
            onDismiss = { if (menu.request === open) menu.request = null },
            maxHeightFraction = 0.85f,
        ) { SongSheetContent(open.song, open.extra) }
    }
}

@Composable
private fun SongSheetContent(song: Song, extra: List<SongMenuEntry>) {
    val actions = LocalSongActions.current
    val openArtist = LocalOpenArtist.current
    val context = LocalContext.current
    val close = LocalCloseSheet.current

    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = thumb(song.thumbnail, 240),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(60.dp).clip(SquircleShape(16.dp)).background(Dot.Text.copy(alpha = 0.06f)),
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                BounceMarquee(AnnotatedString(song.title), DotText.CardTitle, align = Alignment.Start)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = song.artist,
                    fontFamily = Geist,
                    fontSize = DotType.Lg,
                    color = Dot.Text2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (actions != null) {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BigChoice(Icons.AutoMirrored.Rounded.PlaylistPlay, "Play next", Modifier.weight(1f)) {
                    actions.playNext(song)
                    close()
                }
                BigChoice(Icons.AutoMirrored.Rounded.QueueMusic, "Add to queue", Modifier.weight(1f)) {
                    actions.addToQueue(song)
                    close()
                }
            }
            if (!song.isOnPhone) DotSheetRow("Save to playlist", {
                actions.saveToPlaylist(song)
                close()
            }, icon = Icons.Rounded.PlaylistAdd)
        }
        if (openArtist != null) {
            val names = remember(song.artist) { artistsToOpen(song.artist) }
            names.forEach { name ->
                DotSheetRow(if (names.size == 1) "Go to artist" else "Go to $name", {
                    openArtist(artistToOpen(song, name))
                    close()
                }, icon = Icons.Rounded.Person)
            }
        }
        DotSheetRow("Share", {
            shareSong(context, song)
            close()
        }, icon = Icons.Rounded.IosShare)
        extra.forEach { entry ->
            DotSheetRow(entry.label, {
                entry.onClick()
                close()
            }, icon = entry.icon)
        }
        val artist = remember(song) { BlockedArtists.artistToBlock(song) }
        if (artist != null && actions != null) {
            val blocked = actions.isBlocked(song)
            DotSheetRow(if (blocked) "Allow ${artist.name} again" else "Don't play ${artist.name}", {
                actions.toggleBlock(song)
                close()
            }, icon = if (blocked) Icons.Rounded.Check else Icons.Rounded.Block)
        }
    }
}

/** The two things people open the sheet for, big enough to hit without looking. */
@Composable
private fun BigChoice(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .pressScale(press)
            .height(76.dp)
            .glass(SquircleShape(22.dp))
            .clickable(press, indication = null, role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Dot.Text, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(6.dp))
        Text(label, fontFamily = Geist, fontWeight = FontWeight.Medium, fontSize = DotType.Md, color = Dot.Text, maxLines = 1)
    }
}

/** The names in a credit line that get a line of their own: the first three. */
internal fun artistsToOpen(credit: String): List<String> =
    ArtistLookup.creditParts(credit).filter { it.second }.map { it.first.trim() }.distinct().take(3)

/** "Night Swim by Low Harbour" and its link. */
internal fun shareText(song: Song): String {
    val by = if (song.artist.isBlank()) "" else " by ${song.artist}"
    // A file on this phone has no address that would open anywhere else.
    if (song.isOnPhone) return "${song.title}$by"
    return "${song.title}$by\nhttps://music.youtube.com/watch?v=${song.videoId}"
}

fun shareSong(context: Context, song: Song) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shareText(song))
    try {
        context.startActivity(Intent.createChooser(send, null))
    } catch (_: ActivityNotFoundException) {
        // Nothing on this phone can take it.
    }
}
