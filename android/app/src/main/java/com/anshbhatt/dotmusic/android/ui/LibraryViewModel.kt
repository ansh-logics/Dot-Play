package com.anshbhatt.dotmusic.android.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.anshbhatt.dotmusic.android.DotApp
import com.anshbhatt.dotmusic.android.data.ArtistPage
import com.anshbhatt.dotmusic.android.data.BlockedArtists
import com.anshbhatt.dotmusic.android.data.History
import com.anshbhatt.dotmusic.android.data.HistoryShelf
import com.anshbhatt.dotmusic.android.data.HistoryStore
import com.anshbhatt.dotmusic.android.data.Library
import com.anshbhatt.dotmusic.android.data.LibraryTab
import com.anshbhatt.dotmusic.android.data.Moods
import com.anshbhatt.dotmusic.android.data.MusicItem
import com.anshbhatt.dotmusic.android.data.Pages
import com.anshbhatt.dotmusic.android.data.PlaylistEdit
import com.anshbhatt.dotmusic.android.data.PlaylistPage
import com.anshbhatt.dotmusic.android.data.Privacy
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.local.PhoneId
import com.anshbhatt.dotmusic.android.local.PhoneLibrary
import com.anshbhatt.dotmusic.android.local.PhoneStore
import java.io.IOException
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data class Ready<T>(val value: T) : LoadState<T>
    data class Failed(val message: String) : LoadState<Nothing>
}

class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    private val authStore = (app as DotApp).authStore

    private val _tab = MutableStateFlow(LibraryTab.PLAYLISTS)
    val tab: StateFlow<LibraryTab> = _tab.asStateFlow()

    private val _tabs = MutableStateFlow<Map<LibraryTab, LoadState<List<MusicItem>>>>(emptyMap())
    val tabs: StateFlow<Map<LibraryTab, LoadState<List<MusicItem>>>> = _tabs.asStateFlow()

    private val _pages = MutableStateFlow<Map<String, LoadState<Any>>>(emptyMap())
    val pages: StateFlow<Map<String, LoadState<Any>>> = _pages.asStateFlow()

    private val _history = MutableStateFlow<LoadState<List<HistoryShelf>>>(LoadState.Loading)
    val history: StateFlow<LoadState<List<HistoryShelf>>> = _history.asStateFlow()

    private val _showingHistory = MutableStateFlow(false)
    val showingHistory: StateFlow<Boolean> = _showingHistory.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _owned = MutableStateFlow<Set<String>>(emptySet())
    val owned: StateFlow<Set<String>> = _owned.asStateFlow()

    private val tabJobs = mutableMapOf<LibraryTab, Job>()
    private val pageJobs = mutableMapOf<String, Job>()
    private val moodDays = mutableMapOf<String, String>()
    private var historyJob: Job? = null

    init {
        HistoryStore.init(app)
        BlockedArtists.init(app)
        viewModelScope.launch {
            combine(HistoryStore.youtube, HistoryStore.plays) { youtube, plays ->
                youtube to plays
            }.collect { (youtube, plays) ->
                if (_showingHistory.value || _history.value is LoadState.Ready) {
                    _history.value = LoadState.Ready(
                        History.merge(youtube, plays, System.currentTimeMillis(), ZoneId.systemDefault()),
                    )
                }
            }
        }
    }

    private fun auth(): Pair<String?, String?> =
        (if (authStore.isSignedIn) authStore.cookie else null) to authStore.authUser

    fun selectTab(t: LibraryTab) {
        _showingHistory.value = false
        _tab.value = t
        load(t)
    }

    fun showHistory() {
        _showingHistory.value = true
        loadHistory()
    }

    fun loadHistory(force: Boolean = false) {
        val merged = History.merge(
            HistoryStore.youtube.value,
            HistoryStore.plays.value,
            System.currentTimeMillis(),
            ZoneId.systemDefault(),
        )
        val signedIn = authStore.isSignedIn
        val needFetch = signedIn && (force || History.isStale(HistoryStore.syncedAt, System.currentTimeMillis()))
        if (merged.isNotEmpty() || !needFetch) {
            _history.value = LoadState.Ready(merged)
        } else {
            _history.value = LoadState.Loading
        }
        if (!needFetch || historyJob?.isActive == true) return
        historyJob = viewModelScope.launch {
            val (cookie, authUser) = auth()
            try {
                val youtube = History.fetch(cookie, authUser)
                HistoryStore.saveYoutube(youtube, System.currentTimeMillis())
                _history.value = LoadState.Ready(
                    History.merge(youtube, HistoryStore.plays.value, System.currentTimeMillis(), ZoneId.systemDefault()),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (_history.value !is LoadState.Ready) {
                    _history.value = LoadState.Failed("Couldn't load your history")
                }
            }
        }
    }

    fun load(t: LibraryTab, force: Boolean = false) {
        val current = _tabs.value[t]
        if (!force && (current is LoadState.Ready || current is LoadState.Loading)) return
        tabJobs[t]?.cancel()
        _tabs.update { it + (t to LoadState.Loading) }
        tabJobs[t] = viewModelScope.launch {
            val (cookie, authUser) = auth()
            try {
                val items = Library.tab(t, cookie, authUser)
                _tabs.update { it + (t to LoadState.Ready(items)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _tabs.update {
                    it + (t to LoadState.Failed(e.message ?: "Couldn't load your library"))
                }
            }
        }
    }

    fun reset() {
        tabJobs.values.forEach { it.cancel() }
        tabJobs.clear()
        pageJobs.values.forEach { it.cancel() }
        pageJobs.clear()
        historyJob?.cancel()
        historyJob = null
        _tabs.value = emptyMap()
        _pages.value = emptyMap()
        _owned.value = emptySet()
        moodDays.clear()
        _showingHistory.value = false
        _history.value = LoadState.Ready(emptyList())
        HistoryStore.clearYoutube()
    }

    /** Albums and artists on this phone are known at once, so their pages never show a page that is loading. */
    private fun openPhonePage(key: String, missing: String = "These songs are no longer on your phone.", page: (PhoneLibrary) -> Any?) {
        val ready = PhoneStore.here?.let(page)
        if (ready != null) {
            pageJobs[key]?.cancel()
            _pages.update { it + (key to LoadState.Ready(ready)) }
        } else {
            openPage(key, force = true) { _, _ -> page(PhoneStore.library()) ?: throw IOException(missing) }
        }
    }

    fun openPlaylist(id: String, force: Boolean = false) {
        if (PhoneId.isAlbum(id)) return openPhonePage("playlist:$id") { it.albumPage(id) }
        if (id == PhoneId.EVERYTHING) {
            val missing = if (PhoneStore.isAllowed) "No music files on this phone yet." else "dot(.)music may not see the music on this phone. You can allow it in the phone's settings."
            return openPhonePage("playlist:$id", missing) { it.everything() }
        }
        openPage("playlist:$id", force) { cookie, authUser ->
            val page = Pages.playlist(id, cookie, authUser)
            if (PlaylistEdit.isEditable(id) && authStore.isSignedIn && page.tracks.isNotEmpty()) {
                val videoId = page.tracks[0].videoId
                viewModelScope.launch {
                    try {
                        val options = PlaylistEdit.playlistsFor(videoId, cookie, authUser)
                        if (PlaylistEdit.owns(id, options)) {
                            _owned.update { it + PlaylistEdit.normalize(id) }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                }
            }
            page
        }
    }

    fun openMood(moodId: String, likedIds: Set<String>, force: Boolean = false) {
        val key = "playlist:mood:$moodId"
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val today = Moods.localDay(now, zone)
        val current = _pages.value[key]
        val stale = moodDays[key] != today
        if (!force && !stale && (current is LoadState.Ready || current is LoadState.Loading)) return
        pageJobs[key]?.cancel()
        moodDays[key] = today
        _pages.update { it + (key to LoadState.Loading) }
        val label = Moods.MOODS.firstOrNull { it.id == moodId }?.label ?: moodId
        val failMessage = if (moodId == "for-you") {
            "Could not build your mix. Play a few songs and try again."
        } else {
            "Could not load the $label mix."
        }
        pageJobs[key] = viewModelScope.launch {
            val (cookie, authUser) = auth()
            try {
                // YouTube doesn't know the songs that are files on this phone.
                val local = HistoryStore.plays.value.filterNot { PhoneId.isSong(it.song.videoId) }
                val youtube = HistoryStore.youtube.value
                val page = if (moodId == "for-you") {
                    val taste = Moods.taste(local, youtube, likedIds, now, Moods.AvoidMode.ALL)
                    Moods.forYouMix(Moods.forYouSeeds(local, youtube), taste, cookie, authUser, now, zone)
                } else {
                    val taste = Moods.taste(local, youtube, likedIds, now, Moods.AvoidMode.RECENT)
                    Moods.moodMix(moodId, taste, cookie, authUser, now, zone)
                }
                _pages.update { it + (key to LoadState.Ready(page)) }
            } catch (e: CancellationException) {
                moodDays.remove(key)
                throw e
            } catch (_: Exception) {
                moodDays.remove(key)
                _pages.update { it + (key to LoadState.Failed(failMessage)) }
            }
        }
    }

    fun openArtist(id: String, force: Boolean = false) {
        if (PhoneId.isArtist(id)) return openPhonePage("artist:$id") { it.artistPage(id) }
        openPage("artist:$id", force) { cookie, authUser ->
            Pages.artist(id, cookie, authUser)
        }
    }

    fun toggleSave(id: String) {
        val key = "playlist:$id"
        val page = (_pages.value[key] as? LoadState.Ready)?.value as? PlaylistPage ?: return
        val saveId = page.saveId ?: return
        val wasSaved = page.saved ?: return
        if (!authStore.isSignedIn) {
            _messages.tryEmit("Sign in to save to your library.")
            return
        }
        val newValue = !wasSaved
        updatePlaylistPage(key) { it.copy(saved = newValue) }
        viewModelScope.launch {
            val (cookie, authUser) = auth()
            try {
                PlaylistEdit.save(saveId, newValue, cookie, authUser)
                _messages.emit(if (newValue) "Saved to your library" else "Removed from your library")
                _tabs.update { it - LibraryTab.ALBUMS - LibraryTab.PLAYLISTS }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                updatePlaylistPage(key) { it.copy(saved = wasSaved) }
                _messages.emit("Couldn't update your library. Try again.")
            }
        }
    }

    fun toggleSubscribe(id: String) {
        val key = "artist:$id"
        val page = (_pages.value[key] as? LoadState.Ready)?.value as? ArtistPage ?: return
        val channelId = page.channelId ?: return
        val wasSubscribed = page.subscribed ?: return
        if (!authStore.isSignedIn) {
            _messages.tryEmit("Sign in to follow artists.")
            return
        }
        val newValue = !wasSubscribed
        updateArtistPage(key) { it.copy(subscribed = newValue) }
        viewModelScope.launch {
            val (cookie, authUser) = auth()
            try {
                PlaylistEdit.subscribe(channelId, newValue, cookie, authUser)
                _messages.emit(if (newValue) "Following" else "Unfollowed")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                updateArtistPage(key) { it.copy(subscribed = wasSubscribed) }
                _messages.emit("Couldn't save that. Try again.")
            }
        }
    }

    fun editPlaylist(id: String, name: String?, description: String?, privacy: Privacy?) {
        val key = "playlist:$id"
        viewModelScope.launch {
            val (cookie, authUser) = auth()
            try {
                PlaylistEdit.edit(id, name, description, privacy, cookie, authUser)
                updatePlaylistPage(key) { page ->
                    page.copy(
                        title = name?.trim() ?: page.title,
                        description = description?.trim() ?: page.description,
                    )
                }
                _messages.emit("Playlist updated")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _messages.emit("Couldn't update the playlist. Try again.")
            }
        }
    }

    fun deletePlaylist(id: String, onDone: () -> Unit) {
        val key = "playlist:$id"
        viewModelScope.launch {
            val (cookie, authUser) = auth()
            try {
                PlaylistEdit.delete(id, cookie, authUser)
                pageJobs.remove(key)?.cancel()
                _pages.update { it - key }
                _owned.update { it - PlaylistEdit.normalize(id) }
                _tabs.update { it - LibraryTab.PLAYLISTS }
                _messages.emit("Playlist deleted")
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _messages.emit("Couldn't delete the playlist. Try again.")
            }
        }
    }

    fun removeTrack(id: String, index: Int) {
        val key = "playlist:$id"
        val page = (_pages.value[key] as? LoadState.Ready)?.value as? PlaylistPage ?: return
        if (index !in page.tracks.indices) return
        val removedTrack = page.tracks[index]
        val hasSetId = index in page.setVideoIds.indices
        val removedSetId = page.setVideoIds.getOrNull(index)
        updatePlaylistPage(key) { current ->
            if (index !in current.tracks.indices) return@updatePlaylistPage current
            val nextTracks = current.tracks.toMutableList().apply { removeAt(index) }
            val nextSetIds = if (index in current.setVideoIds.indices) {
                current.setVideoIds.toMutableList().apply { removeAt(index) }
            } else {
                current.setVideoIds
            }
            current.copy(tracks = nextTracks, setVideoIds = nextSetIds)
        }
        viewModelScope.launch {
            val (cookie, authUser) = auth()
            try {
                PlaylistEdit.setSong(id, removedTrack.videoId, add = false, cookie = cookie, authUser = authUser)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                updatePlaylistPage(key) { current ->
                    val insertAt = index.coerceIn(0, current.tracks.size)
                    val nextTracks = current.tracks.toMutableList().apply { add(insertAt, removedTrack) }
                    val nextSetIds = if (hasSetId) {
                        val idInsertAt = index.coerceIn(0, current.setVideoIds.size)
                        current.setVideoIds.toMutableList().apply { add(idInsertAt, removedSetId) }
                    } else {
                        current.setVideoIds
                    }
                    current.copy(tracks = nextTracks, setVideoIds = nextSetIds)
                }
                _messages.emit("Couldn't remove the song. Try again.")
            }
        }
    }

    fun moveTrack(id: String, from: Int, to: Int) {
        val key = "playlist:$id"
        val page = (_pages.value[key] as? LoadState.Ready)?.value as? PlaylistPage ?: return
        if (from !in page.tracks.indices || to !in page.tracks.indices || from == to) return
        val setVideoId = page.setVideoIds.getOrNull(from)
        if (setVideoId.isNullOrBlank() || page.setVideoIds.size != page.tracks.size) {
            _messages.tryEmit("This song can't be moved.")
            return
        }
        val oldTracks = page.tracks
        val oldSetIds = page.setVideoIds
        val newTracks = oldTracks.toMutableList().apply {
            val item = removeAt(from)
            add(to, item)
        }
        val newSetIds = oldSetIds.toMutableList().apply {
            val item = removeAt(from)
            add(to, item)
        }
        val successor = if (to == newSetIds.lastIndex) {
            null
        } else {
            val nextId = newSetIds[to + 1]
            if (nextId.isNullOrBlank()) {
                _messages.tryEmit("This song can't be moved.")
                return
            }
            nextId
        }
        updatePlaylistPage(key) { it.copy(tracks = newTracks, setVideoIds = newSetIds) }
        viewModelScope.launch {
            val (cookie, authUser) = auth()
            try {
                PlaylistEdit.move(id, setVideoId, successor, cookie, authUser)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                updatePlaylistPage(key) { it.copy(tracks = oldTracks, setVideoIds = oldSetIds) }
                _messages.emit("Couldn't move the song. Try again.")
            }
        }
    }

    private fun updatePlaylistPage(key: String, transform: (PlaylistPage) -> PlaylistPage) {
        _pages.update { map ->
            val ready = map[key] as? LoadState.Ready ?: return@update map
            val page = ready.value as? PlaylistPage ?: return@update map
            map + (key to LoadState.Ready(transform(page)))
        }
    }

    private fun updateArtistPage(key: String, transform: (ArtistPage) -> ArtistPage) {
        _pages.update { map ->
            val ready = map[key] as? LoadState.Ready ?: return@update map
            val page = ready.value as? ArtistPage ?: return@update map
            map + (key to LoadState.Ready(transform(page)))
        }
    }

    private fun openPage(
        key: String,
        force: Boolean,
        fetch: suspend (cookie: String?, authUser: String?) -> Any,
    ) {
        val current = _pages.value[key]
        if (!force && (current is LoadState.Ready || current is LoadState.Loading)) return
        pageJobs[key]?.cancel()
        _pages.update { it + (key to LoadState.Loading) }
        pageJobs[key] = viewModelScope.launch {
            val (cookie, authUser) = auth()
            try {
                val page = fetch(cookie, authUser)
                _pages.update { it + (key to LoadState.Ready(page)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _pages.update {
                    it + (key to LoadState.Failed(e.message ?: "Couldn't load this page"))
                }
            }
        }
    }

    fun radio(playlistId: String, videoId: String?, onSongs: (List<Song>) -> Unit) {
        viewModelScope.launch {
            val (cookie, authUser) = auth()
            val songs = Pages.radio(playlistId, videoId, cookie, authUser)
            val filtered = BlockedArtists.without(songs, BlockedArtists.list.value) { s, l ->
                BlockedArtists.isSongBlocked(s, l)
            }.ifEmpty { songs }
            if (filtered.isNotEmpty()) onSongs(filtered)
        }
    }
}
