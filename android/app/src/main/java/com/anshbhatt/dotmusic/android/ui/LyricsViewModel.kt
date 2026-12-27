package com.anshbhatt.dotmusic.android.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.anshbhatt.dotmusic.android.data.Radio
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.data.lyrics.Lyrics
import com.anshbhatt.dotmusic.android.data.lyrics.LyricsParse
import com.anshbhatt.dotmusic.android.data.lyrics.LyricsQuery
import com.anshbhatt.dotmusic.android.data.lyrics.LyricsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class LyricsViewModel(app: Application) : AndroidViewModel(app) {

    private val _lyrics = MutableStateFlow<LoadState<Lyrics>?>(null)
    val lyrics: StateFlow<LoadState<Lyrics>?> = _lyrics.asStateFlow()

    private val _offset = MutableStateFlow(0.0)
    val offset: StateFlow<Double> = _offset.asStateFlow()

    private var lastId: String? = null
    private var currentKey: String? = null
    private var job: Job? = null

    init {
        LyricsStore.init(app)
    }

    fun load(song: Song?) {
        if (song == null) {
            job?.cancel()
            lastId = null
            currentKey = null
            _lyrics.value = null
            _offset.value = 0.0
            return
        }
        if (song.videoId == lastId) return
        lastId = song.videoId
        job?.cancel()
        _lyrics.value = LoadState.Loading
        val key = LyricsStore.cacheKey(song.videoId, song.title, song.artist)
        currentKey = key
        _offset.value = LyricsStore.offsetFor(key)
        job = viewModelScope.launch {
            try {
                val q = LyricsQuery(
                    song.videoId,
                    Radio.cleanTitle(song.title),
                    Radio.primaryArtist(song.artist),
                    null,
                    song.durationSec.toDouble(),
                )
                val payload = LyricsStore.lyricsFor(q)
                _lyrics.value = LoadState.Ready(
                    LyricsParse.process(payload, song.durationSec.toDouble()).copy(source = payload?.source),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _lyrics.value = LoadState.Failed("Couldn't load lyrics")
            }
        }
    }

    fun changeOffset(delta: Double) {
        val key = currentKey ?: return
        if (delta == 0.0) {
            LyricsStore.changeOffset(key, -_offset.value)
        } else {
            LyricsStore.changeOffset(key, delta)
        }
        _offset.value = LyricsStore.offsetFor(key)
    }
}
