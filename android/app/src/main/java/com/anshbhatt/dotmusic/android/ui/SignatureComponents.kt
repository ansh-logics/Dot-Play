package com.anshbhatt.dotmusic.android.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.ui.unit.em
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

// Signature components (docs/signature-ui-plan.md). Each reads the palette through Dot, so
// every theme and light/dark mode restyles them; shapes come from Squircle.

/** Soft tinted card: the quiet container for notices, picks and grouped content. */
@Composable
fun SoftCard(
    modifier: Modifier = Modifier,
    tint: Color = Dot.Elevated,
    shape: Shape = Squircle.Card,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.clip(shape).background(tint), content = content)
}

/**
 * The one inverted card on a page: dark on light themes, light on dark ones. Art on the left,
 * a small label, title and subtitle, and a round play button.
 */
@Composable
fun HeroCard(
    label: String,
    title: String,
    subtitle: String,
    image: String?,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .pressScale(interaction)
            .clip(Squircle.Card)
            .background(Dot.Text)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = thumb(image, 400),
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(96.dp)
                .clip(Squircle.Tile)
                .background(Dot.Text.copy(alpha = 0.2f)),
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(label, fontFamily = Geist, fontSize = DotType.Xs, color = Dot.Black.copy(alpha = 0.55f))
            Spacer(Modifier.height(4.dp))
            Text(
                title,
                fontFamily = Geist,
                fontSize = DotType.Lg,
                fontWeight = FontWeight.SemiBold,
                color = Dot.Black,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                fontFamily = Geist,
                fontSize = DotType.Sm,
                color = Dot.Black.copy(alpha = 0.6f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Dot.Black)
                .clickable(onClick = onPlay),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play $title",
                tint = Dot.Text,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/**
 * "Picked for you" card: a soft tinted squircle with round art and a centred title, like the
 * reference's mix cards. [index] picks the tint so neighbours differ.
 */
@Composable
fun PickCard(
    title: String,
    subtitle: String,
    image: String?,
    index: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val tint = if (index % 2 == 0) Dot.Elevated else Dot.Red.copy(alpha = if (Dot.isLight) 0.08f else 0.12f)
    Column(
        modifier = modifier
            .width(164.dp)
            .pressScale(interaction)
            .cutOnce(Squircle.Card)
            .background(tint)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AsyncImage(
            model = thumb(image, 400),
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(124.dp)
                .clip(CircleShape)
                .background(Dot.Text.copy(alpha = 0.08f)),
        )
        Spacer(Modifier.height(14.dp))
        Text(
            title,
            fontFamily = Geist,
            fontSize = DotType.Base,
            fontWeight = FontWeight.SemiBold,
            color = Dot.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            subtitle,
            style = DotText.Caption,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** A row of [PickCard]s or tiles with the page's side padding. */
@Composable
fun CardStrip(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    androidx.compose.foundation.lazy.LazyRow(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/** Fills its box; used where a component needs an empty art placeholder. */
@Composable
fun ArtPlaceholder(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(Dot.Text.copy(alpha = 0.06f)))
}

/** True inside a banner drawn in the artwork's colour, where controls are light on dark. */
val LocalOnArt = androidx.compose.runtime.staticCompositionLocalOf { false }

/**
 * Playlist / album header, laid out like the desktop app's: a banner in the artwork's own
 * colour, with everything left-aligned at the bottom: the cover, a small kind label, a big
 * title, a meta line (author in bold), and a white round play button with round buttons beside
 * it. [extras] adds optional round buttons (radio, save) after shuffle.
 */
@Composable
fun PlaylistHero(
    label: String?,
    title: String,
    meta: String,
    image: String?,
    enabled: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    modifier: Modifier = Modifier,
    kind: String = "Playlist",
    extras: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
) {
    // The artwork's colour, deepened so white text always reads on it.
    val cover = rememberCoverColor(image, Dot.Elevated)
    val banner = androidx.compose.ui.graphics.lerp(cover, Color.Black, 0.38f)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(Squircle.Card)
            .background(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    0f to androidx.compose.ui.graphics.lerp(cover, Color.Black, 0.18f),
                    1f to banner,
                ),
            )
            .padding(start = 18.dp, end = 18.dp, top = 22.dp, bottom = 18.dp),
    ) {
        AsyncImage(
            model = image,
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(150.dp)
                .clip(Squircle.Tile)
                .background(Color.White.copy(alpha = 0.10f))
                .clickable(enabled = enabled, onClick = onPlay),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = kind.uppercase(),
            fontFamily = Geist,
            fontSize = DotType.Xs,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.08.em,
            color = Color.White.copy(alpha = 0.75f),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = title,
            fontFamily = Geist,
            fontSize = 30.sp,
            lineHeight = 33.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.025).em,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = androidx.compose.ui.text.buildAnnotatedString {
                if (!label.isNullOrBlank()) {
                    pushStyle(androidx.compose.ui.text.SpanStyle(color = Color.White, fontWeight = FontWeight.SemiBold))
                    append(label)
                    pop()
                    if (meta.isNotBlank()) append("  •  ")
                }
                append(meta)
            },
            fontFamily = Geist,
            fontSize = DotType.Md,
            color = Color.White.copy(alpha = 0.7f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(16.dp))
        androidx.compose.runtime.CompositionLocalProvider(LocalOnArt provides true) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // The white round play button, as on desktop.
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .clickable(enabled = enabled, onClick = onPlay),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Play", tint = Color.Black, modifier = Modifier.size(28.dp))
                }
                Spacer(Modifier.width(12.dp))
                RoundAction(
                    icon = Icons.Rounded.Shuffle,
                    contentDescription = "Shuffle",
                    filled = false,
                    enabled = enabled,
                    onClick = onShuffle,
                )
                Spacer(Modifier.width(8.dp))
                extras()
            }
        }
    }
}

/** A round 48dp action: filled = dark (inverse) play-style button, else a quiet tinted one. */
@Composable
fun RoundAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    filled: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tint: Color? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .pressScale(interaction)
            .size(48.dp)
            .clip(CircleShape)
            .background(
                when {
                    LocalOnArt.current -> if (filled) Color.White else Color.White.copy(alpha = 0.14f)
                    filled -> Dot.Text
                    else -> Dot.Text.copy(alpha = 0.07f)
                },
            )
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = when {
                LocalOnArt.current -> if (filled) Color.Black else Color.White
                else -> tint ?: (if (filled) Dot.Black else Dot.Text).copy(alpha = if (enabled) 1f else 0.4f)
            },
            modifier = Modifier.size(22.dp),
        )
    }
}

/**
 * Library grid item: just the cover (round for artists) with the title and a quiet subtitle
 * under it. No container: the artwork is the card. [lines] is the room for the title.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CollectionCard(
    title: String,
    subtitle: String,
    image: String?,
    round: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    lines: Int = 1,
    onLongClick: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .pressScale(interaction)
            .combinedClickable(interaction, indication = null, role = Role.Button, onLongClickLabel = "More", onLongClick = onLongClick, onClick = onClick),
        horizontalAlignment = if (round) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        ArtOr(
            thumb(image, 500), sign = if (round) Icons.Rounded.Person else Icons.Rounded.MusicNote, signSize = 40.dp,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(if (round) CircleShape else Squircle.Card)
                .background(Dot.Elevated),
        )
        CardWords(title, subtitle, if (round) TextAlign.Center else TextAlign.Start, lines, Modifier.padding(top = 10.dp))
    }
}
