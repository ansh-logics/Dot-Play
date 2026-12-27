package com.anshbhatt.dotmusic.android.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/** Taps on the tab you are already on: its page goes back to the top. */
class TopTaps {
    private val taps = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    fun tap() {
        taps.tryEmit(Unit)
    }

    suspend fun onEach(action: suspend () -> Unit) {
        // In a scope of its own: a finger that stops the scrolling ends that scroll, not the listening.
        taps.collect { coroutineScope { launch { action() } } }
    }
}

/** The current tab's taps; null where nothing sends them. */
val LocalTopTaps = staticCompositionLocalOf<TopTaps?> { null }

/** Call once in a tab's screen with the list it scrolls. */
@Composable
fun ScrollToTopOnTap(list: LazyListState) {
    val taps = LocalTopTaps.current ?: return
    LaunchedEffect(taps, list) {
        taps.onEach {
            // From far down it jumps most of the way first, so it never takes long.
            if (list.firstVisibleItemIndex > 12) list.scrollToItem(12)
            list.animateScrollToItem(0)
        }
    }
}

@Composable
fun ScrollToTopOnTap(grid: LazyGridState) {
    val taps = LocalTopTaps.current ?: return
    LaunchedEffect(taps, grid) {
        taps.onEach {
            if (grid.firstVisibleItemIndex > 24) grid.scrollToItem(24)
            grid.animateScrollToItem(0)
        }
    }
}

@Composable
fun ScrollToTopOnTap(scroll: ScrollState) {
    val taps = LocalTopTaps.current ?: return
    LaunchedEffect(taps, scroll) { taps.onEach { scroll.animateScrollTo(0) } }
}
