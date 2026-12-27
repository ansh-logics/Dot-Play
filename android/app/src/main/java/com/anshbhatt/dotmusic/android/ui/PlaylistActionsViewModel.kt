package com.anshbhatt.dotmusic.android.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.anshbhatt.dotmusic.android.DotApp
import com.anshbhatt.dotmusic.android.data.PlaylistEdit
import com.anshbhatt.dotmusic.android.data.PlaylistOption
import com.anshbhatt.dotmusic.android.data.Privacy
import com.anshbhatt.dotmusic.android.data.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class PlaylistActionsViewModel(app: Application) : AndroidViewModel(app) {
    private val authStore = (app as DotApp).authStore

    private val _sheetSong = MutableStateFlow<Song?>(null)
    val sheetSong: StateFlow<Song?> = _sheetSong.asStateFlow()

    private val _options = MutableStateFlow<LoadState<List<PlaylistOption>>>(LoadState.Loading)
    val options: StateFlow<LoadState<List<PlaylistOption>>> = _options.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var loadJob: Job? = null

    private fun auth(): Pair<String?, String?> =
        (if (authStore.isSignedIn) authStore.cookie else null) to authStore.authUser

    fun openSaveSheet(song: Song) {
        if (!authStore.isSignedIn) {
            _messages.tryEmit("Sign in to save songs to playlists.")
            return
        }
        loadJob?.cancel()
        _sheetSong.value = song
        _options.value = LoadState.Loading
        loadJob = viewModelScope.launch {
            val (cookie, authUser) = auth()
            try {
                val list = PlaylistEdit.playlistsFor(song.videoId, cookie, authUser)
                _options.value = LoadState.Ready(list)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _options.value = LoadState.Failed("Couldn't load your playlists")
            }
        }
    }

    fun toggle(option: PlaylistOption) {
        val song = _sheetSong.value ?: return
        val add = !option.contains
        updateOptionContains(option.id, add)
        viewModelScope.launch {
            val (cookie, authUser) = auth()
            try {
                PlaylistEdit.setSong(
                    playlistId = option.id,
                    videoId = song.videoId,
                    add = add,
                    cookie = cookie,
                    authUser = authUser,
                )
                _messages.emit(if (add) "Saved to ${option.title}" else "Removed from ${option.title}")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                updateOptionContains(option.id, option.contains)
                _messages.emit("Couldn't update ${option.title}. Try again.")
            }
        }
    }

    fun create(title: String, privacy: Privacy) {
        val song = _sheetSong.value ?: return
        val trimmed = title.trim()
        viewModelScope.launch {
            val (cookie, authUser) = auth()
            try {
                val id = PlaylistEdit.create(
                    title = title,
                    privacy = privacy,
                    videoIds = listOf(song.videoId),
                    cookie = cookie,
                    authUser = authUser,
                )
                val created = PlaylistOption(
                    id = id,
                    title = trimmed,
                    contains = true,
                    privacy = privacy,
                )
                _options.update { state ->
                    if (state is LoadState.Ready) {
                        LoadState.Ready(listOf(created) + state.value)
                    } else {
                        LoadState.Ready(listOf(created))
                    }
                }
                _messages.emit("Saved to $trimmed")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _messages.emit("Couldn't create the playlist. Try again.")
            }
        }
    }

    fun closeSheet() {
        loadJob?.cancel()
        loadJob = null
        _sheetSong.value = null
    }

    private fun updateOptionContains(playlistId: String, contains: Boolean) {
        _options.update { state ->
            if (state is LoadState.Ready) {
                LoadState.Ready(
                    state.value.map { if (it.id == playlistId) it.copy(contains = contains) else it },
                )
            } else {
                state
            }
        }
    }
}
