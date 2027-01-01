package com.anshbhatt.dotmusic.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import com.anshbhatt.dotmusic.android.data.ArtistLookup

/** Opens an artist's page from their name; provided by the app shell. */
val LocalOpenArtist = staticCompositionLocalOf<((String) -> Unit)?> { null }

/** Makes a whole text tappable as one artist: it opens that artist's page. */
@Composable
fun Modifier.artistLink(name: String): Modifier {
    val open = LocalOpenArtist.current ?: return this
    if (name.isBlank()) return this
    return this.clickable(onClickLabel = "Open artist") { open(name) }
}

/**
 * An artist credit line where every name is its own link: in "Shashwat Sachdev, Arijit Singh"
 * tapping "Arijit Singh" opens Arijit Singh. The text looks the same; only taps change.
 */
@Composable
fun artistLinks(text: String, open: ((String) -> Unit)? = LocalOpenArtist.current): AnnotatedString {
    if (open == null) return AnnotatedString(text)
    return buildAnnotatedString {
        for ((part, isName) in ArtistLookup.creditParts(text)) {
            if (isName) {
                val name = part.trim()
                withLink(LinkAnnotation.Clickable(tag = name) { open(name) }) { append(part) }
            } else {
                append(part)
            }
        }
    }
}
