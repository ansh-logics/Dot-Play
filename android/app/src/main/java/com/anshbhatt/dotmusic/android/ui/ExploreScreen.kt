package com.anshbhatt.dotmusic.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** A mix for every mood: two photos to a row on any phone, more on a tablet or sideways. */
@Composable
fun ExploreScreen(onMood: (MoodTile) -> Unit) {
    val grid = rememberLazyGridState()
    val columns = moodColumns(LocalConfiguration.current.screenWidthDp)
    ScrollToTopOnTap(grid)
    LazyVerticalGrid(
        state = grid,
        columns = GridCells.Fixed(columns),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Dot.SpaceEdge, end = Dot.SpaceEdge, top = 8.dp, bottom = barRoom(190.dp)),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { ExploreTitle() }
        items(MOOD_TILES, key = { it.id }) { tile ->
            MoodCard(
                tile = tile,
                onClick = { onMood(tile) },
                modifier = Modifier.fillMaxWidth().aspectRatio(1.3f),
                label = DotText.Heading.copy(fontSize = DotType.Xl),
            )
        }
    }
}

/** As many as fit at 156 dp each, with 16 dp at the sides and 12 dp between them. */
internal fun moodColumns(screenWidthDp: Int): Int = ((screenWidthDp - 20) / 168).coerceAtLeast(2)

/** Signature writes the page's name huge and faint across the top, like its posters. */
@Composable
private fun ExploreTitle() {
    val signature = LocalSkin.current == Skin.SIGNATURE
    Column(
        horizontalAlignment = if (signature) Alignment.CenterHorizontally else Alignment.Start,
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
    ) {
        if (signature) {
            PosterWord("Explore", Modifier.padding(top = 8.dp, bottom = 12.dp).semantics { heading() })
        } else {
            Text("Explore", style = DotText.Title, modifier = Modifier.padding(bottom = 2.dp).semantics { heading() })
        }
        Text(
            text = "Mixes for every mood",
            style = DotText.Body.copy(color = Dot.Text2),
            textAlign = if (signature) TextAlign.Center else TextAlign.Start,
        )
    }
}
