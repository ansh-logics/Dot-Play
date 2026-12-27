package com.anshbhatt.dotmusic.android.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.anshbhatt.dotmusic.android.DotApp
import com.anshbhatt.dotmusic.android.data.BlockedArtist
import com.anshbhatt.dotmusic.android.data.BlockedArtists
import com.anshbhatt.dotmusic.android.data.HomeFeed
import com.anshbhatt.dotmusic.android.data.ItemKind
import com.anshbhatt.dotmusic.android.data.MusicRepository
import com.anshbhatt.dotmusic.android.data.RecentStore
import com.anshbhatt.dotmusic.android.data.Shelf
import com.anshbhatt.dotmusic.android.data.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface FeedState {
    data object SignedOut : FeedState
    data object Loading : FeedState
    data class Ready(val shelves: List<Shelf>) : FeedState
    data object Failed : FeedState
}

class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val authStore = (app as DotApp).authStore
    private val store = RecentStore(app)

    private val _feed = MutableStateFlow<FeedState>(FeedState.Loading)
    val feed: StateFlow<FeedState> = _feed.asStateFlow()

    private val _loadingMore = MutableStateFlow(false)
    val loadingMore: StateFlow<Boolean> = _loadingMore.asStateFlow()

    private var continuation: String? = null
    private var feedJob: Job? = null
    private var rawShelves: List<Shelf> = emptyList()
    private var rawQuickPicks: List<Song> = emptyList()

    private val _recent = MutableStateFlow(store.load())
    val recent: StateFlow<List<Song>> = _recent.asStateFlow()

    private val _quickPicks = MutableStateFlow<List<Song>>(emptyList())
    val quickPicks: StateFlow<List<Song>> = _quickPicks.asStateFlow()

    private val _loadingPicks = MutableStateFlow(false)
    val loadingPicks: StateFlow<Boolean> = _loadingPicks.asStateFlow()

    private var picksJob: Job? = null

    init {
        BlockedArtists.init(app)
        viewModelScope.launch {
            BlockedArtists.list.collect { blocked ->
                if (_feed.value is FeedState.Ready) {
                    _feed.value = FeedState.Ready(filterShelves(rawShelves, blocked))
                }
                if (rawQuickPicks.isNotEmpty()) {
                    _quickPicks.value = filterSongs(rawQuickPicks, blocked)
                }
            }
        }
        refreshPicks()
    }

    fun onPlayed(song: Song) {
        if (_recent.value.firstOrNull()?.videoId == song.videoId) return
        val oldSeed = _recent.value.firstOrNull()?.artist
        _recent.value = store.add(song)
        if (song.artist != oldSeed) {
            refreshPicks()
        }
    }

    fun refreshPicks() {
        val seed = _recent.value.firstOrNull()?.artist
        if (seed.isNullOrBlank()) {
            rawQuickPicks = emptyList()
            _quickPicks.value = emptyList()
            return
        }
        picksJob?.cancel()
        picksJob = viewModelScope.launch {
            _loadingPicks.value = true
            try {
                val skip = _recent.value.take(5).map { it.videoId }.toSet()
                val picks = MusicRepository.search(seed)
                    .filter { it.videoId !in skip }
                    .distinctBy { it.videoId }
                    .take(12)
                rawQuickPicks = picks
                _quickPicks.value = filterSongs(picks, BlockedArtists.list.value)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep the previous quick picks on failure.
            } finally {
                _loadingPicks.value = false
            }
        }
    }

    fun reload() {
        feedJob?.cancel()
        continuation = null
        rawShelves = emptyList()
        _loadingMore.value = false
        if (!authStore.isSignedIn) {
            _feed.value = FeedState.SignedOut
            return
        }
        _feed.value = FeedState.Loading
        feedJob = viewModelScope.launch {
            try {
                val f = HomeFeed.load(authStore.cookie, authStore.authUser)
                continuation = f.continuation
                if (f.shelves.isEmpty()) {
                    rawShelves = emptyList()
                    _feed.value = FeedState.Failed
                } else {
                    rawShelves = f.shelves
                    _feed.value = FeedState.Ready(filterShelves(rawShelves, BlockedArtists.list.value))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _feed.value = FeedState.Failed
            }
        }
    }

    fun loadMore() {
        val token = continuation ?: return
        if (_feed.value !is FeedState.Ready) return
        if (_loadingMore.value) return
        _loadingMore.value = true
        feedJob = viewModelScope.launch {
            try {
                val f = HomeFeed.more(token, authStore.cookie, authStore.authUser)
                continuation = f.continuation
                rawShelves = rawShelves + f.shelves
                _feed.value = FeedState.Ready(filterShelves(rawShelves, BlockedArtists.list.value))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                continuation = null
            } finally {
                _loadingMore.value = false
            }
        }
    }

    private fun filterShelves(shelves: List<Shelf>, blocked: List<BlockedArtist>): List<Shelf> {
        if (blocked.isEmpty()) return shelves
        return shelves.mapNotNull { shelf ->
            val keptItems = filterSongs(shelf.items, blocked)
            val keptAll = BlockedArtists.without(shelf.all, blocked) { item, l ->
                item.kind == ItemKind.SONG && item.song != null && BlockedArtists.isSongBlocked(item.song, l)
            }
            if (keptAll.isEmpty()) {
                null
            } else if (keptItems === shelf.items && keptAll === shelf.all) {
                shelf
            } else {
                shelf.copy(items = keptItems, all = keptAll)
            }
        }
    }

    private fun filterSongs(songs: List<Song>, blocked: List<BlockedArtist>): List<Song> =
        BlockedArtists.without(songs, blocked) { s, l ->
            BlockedArtists.isSongBlocked(s, l)
        }
}
