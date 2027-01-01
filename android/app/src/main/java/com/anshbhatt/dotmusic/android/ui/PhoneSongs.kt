package com.anshbhatt.dotmusic.android.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.local.PhoneId
import com.anshbhatt.dotmusic.android.local.PhoneState
import com.anshbhatt.dotmusic.android.local.PhoneStore

/* How songs that are files on this phone show it, wherever they are. */

/** False where every song is on this phone: a sign on each of them would say nothing. */
private val LocalPhoneSigns = staticCompositionLocalOf { true }

private const val SIGN = "phone"

/** Whether this song is a file on this phone. */
internal val Song.isOnPhone: Boolean get() = PhoneId.isSong(videoId)

/** Who opens when [name] is tapped on [song]: for a song on this phone, the artist's songs on it. */
internal fun artistToOpen(song: Song, name: String): String = if (song.isOnPhone) PhoneId.artist(name) else name

/** The artists of [song], each a link. */
@Composable
internal fun songArtistLinks(song: Song): AnnotatedString {
    val open = LocalOpenArtist.current
    if (open == null || !song.isOnPhone) return artistLinks(song.artist)
    return artistLinks(song.artist, remember(open, song) { { name -> open(artistToOpen(song, name)) } })
}

/** The artists of [song], with a small phone in front of them when it is a file on this phone. Goes with [phoneSign]. */
@Composable
internal fun artistLine(song: Song, links: Boolean = true): AnnotatedString {
    val artists = if (links) songArtistLinks(song) else AnnotatedString(song.artist)
    if (!song.isOnPhone || !LocalPhoneSigns.current) return artists
    return buildAnnotatedString {
        if (song.artist.isBlank()) {
            appendInlineContent(SIGN, " ")
            append(" On this phone")
        } else {
            appendInlineContent(SIGN, "On this phone,")
            append(" ")
            append(artists)
        }
    }
}

/** The small phone itself, in the colour of the words it stands in. */
@Composable
internal fun phoneSign(song: Song, ink: Color): Map<String, InlineTextContent> {
    if (!song.isOnPhone) return emptyMap()
    return remember(ink) {
        mapOf(
            SIGN to InlineTextContent(Placeholder(1.05.em, 1.05.em, PlaceholderVerticalAlign.TextCenter)) {
                Icon(Icons.Rounded.Smartphone, contentDescription = null, tint = ink, modifier = Modifier.fillMaxSize())
            },
        )
    }
}

/**
 * Around a page of songs that are all on this phone ([on]): the page is made again when files come
 * or go, and an artist's name opens the artist's songs on this phone.
 */
@Composable
internal fun PhonePage(on: Boolean, reload: () -> Unit = {}, content: @Composable () -> Unit) {
    if (!on) {
        content()
        return
    }
    val music by PhoneStore.state.collectAsStateWithLifecycle()
    val again by rememberUpdatedState(reload)
    LaunchedEffect(music) { if (music is PhoneState.Here) again() }
    LifecycleResumeEffect(Unit) {
        PhoneStore.open()
        onPauseOrDispose { }
    }
    val open = LocalOpenArtist.current
    val openHere: ((String) -> Unit)? = remember(open) {
        open?.let { { name -> it(if (PhoneId.isArtist(name)) name else PhoneId.artist(name)) } }
    }
    CompositionLocalProvider(LocalPhoneSigns provides false, LocalOpenArtist provides openHere, content = content)
}
