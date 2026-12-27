package com.anshbhatt.dotmusic.android.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.anshbhatt.dotmusic.android.R

data class MoodTile(
    val id: String,
    val label: String,
    @DrawableRes val photo: Int,
)

val MOOD_TILES: List<MoodTile> = listOf(
    MoodTile(id = "for-you", label = "For you", photo = R.drawable.mood_for_you),
    MoodTile(id = "workout", label = "Gym", photo = R.drawable.mood_workout),
    MoodTile(id = "chill", label = "Chill", photo = R.drawable.mood_chill),
    MoodTile(id = "focus", label = "Focus", photo = R.drawable.mood_focus),
    MoodTile(id = "party", label = "Party", photo = R.drawable.mood_party),
    MoodTile(id = "romance", label = "Romance", photo = R.drawable.mood_romance),
    MoodTile(id = "sad", label = "Sad", photo = R.drawable.mood_sad),
    MoodTile(id = "sleep", label = "Sleep", photo = R.drawable.mood_sleep),
)

/** The moods side by side, for a Home that has nothing of its own yet. */
@Composable
fun MoodTilesRow(onOpen: (MoodTile) -> Unit) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = Dot.SpaceEdge),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(MOOD_TILES, key = { it.id }) { tile ->
            MoodCard(tile, onClick = { onOpen(tile) }, Modifier.size(width = 164.dp, height = 116.dp), play = 34.dp)
        }
    }
}

/** A mood's photo with its name and a play button. All of it is one button. */
@Composable
internal fun MoodCard(
    tile: MoodTile,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: TextStyle = DotText.CardTitle,
    play: Dp = 40.dp,
) {
    val press = remember { MutableInteractionSource() }
    val shape = cardShape(if (LocalSkin.current.tiled) 24.dp else 20.dp)
    Box(
        modifier = modifier
            .pressScale(press)
            .cutOnce(shape)
            .background(Dot.Elevated)
            .edgeLine(shape)
            .clickable(press, indication = null, onClickLabel = "Play", role = Role.Button, onClick = onClick),
    ) {
        AsyncImage(
            model = tile.photo,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().shadeBelow(),
        )
        Text(
            text = tile.label,
            style = label.copy(color = Color.White),
            maxLines = 1,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 14.dp, end = 14.dp + play, bottom = 12.dp),
        )
        PlayBadge(play, Modifier.align(Alignment.BottomEnd).padding(10.dp))
    }
}

/** Darkens a photo towards its lower edge, enough for white letters on a snow field. */
private fun Modifier.shadeBelow(): Modifier = drawWithCache {
    val shade = Brush.verticalGradient(
        0.25f to Color.Transparent,
        0.62f to Color.Black.copy(alpha = 0.34f),
        1f to Color.Black.copy(alpha = 0.74f),
    )
    onDrawWithContent {
        drawContent()
        drawRect(shade)
    }
}

/** Signature's plain red circle, or a small pane of glass over the photo. */
@Composable
private fun PlayBadge(size: Dp, modifier: Modifier) {
    val fill = if (LocalSkin.current.tiled) {
        // Under the glass a little dark, so the sign stands out on a bright photo too.
        Modifier.background(Color.Black.copy(alpha = 0.28f)).glass(CircleShape, 1.5f)
    } else {
        Modifier.background(Dot.Red)
    }
    Box(contentAlignment = Alignment.Center, modifier = modifier.size(size).clip(CircleShape).then(fill)) {
        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.58f))
    }
}
