package com.anshbhatt.dotmusic.android.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.anshbhatt.dotmusic.android.data.Search
import com.anshbhatt.dotmusic.android.data.SearchFilter
import com.anshbhatt.dotmusic.android.data.SearchResults
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

class SearchViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("dot_search", Context.MODE_PRIVATE)
    private val cache = mutableMapOf<Pair<String, SearchFilter>, SearchResults>()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _filter = MutableStateFlow(SearchFilter.ALL)
    val filter: StateFlow<SearchFilter> = _filter.asStateFlow()

    private val _results = MutableStateFlow<LoadState<SearchResults>?>(null)
    val results: StateFlow<LoadState<SearchResults>?> = _results.asStateFlow()

    private val _loadingMore = MutableStateFlow(false)
    val loadingMore: StateFlow<Boolean> = _loadingMore.asStateFlow()

    private val _suggestions = MutableStateFlow<List<String>>(emptyList())
    val suggestions: StateFlow<List<String>> = _suggestions.asStateFlow()

    private val _recents = MutableStateFlow(loadRecents())
    val recents: StateFlow<List<String>> = _recents.asStateFlow()

    private var suggestionsJob: Job? = null
    private var searchJob: Job? = null
    private var moreJob: Job? = null

    fun onQueryChange(q: String) {
        _query.value = q
        suggestionsJob?.cancel()
        if (q.trim().length >= 2) {
            suggestionsJob = viewModelScope.launch {
                delay(160L)
                _suggestions.value = Search.suggestions(q)
            }
        } else {
            _suggestions.value = emptyList()
        }
    }

    fun submit(q: String = query.value) {
        val clean = q.trim()
        if (clean.isEmpty()) return
        _query.value = clean
        suggestionsJob?.cancel()
        _suggestions.value = emptyList()
        search(_filter.value)
    }

    fun setFilter(f: SearchFilter) {
        _filter.value = f
        if (_query.value.isNotBlank()) {
            search(f)
        }
    }

    fun search(f: SearchFilter = _filter.value) {
        val clean = _query.value.trim()
        if (clean.isEmpty()) return
        val key = clean to f
        searchJob?.cancel()
        moreJob?.cancel()
        _loadingMore.value = false

        cache[key]?.let { cached ->
            _results.value = LoadState.Ready(cached)
            return
        }

        _results.value = LoadState.Loading
        searchJob = viewModelScope.launch {
            try {
                val res = Search.search(clean, f)
                cache[key] = res
                _results.value = LoadState.Ready(res)
                if (res.hasAnyItem()) {
                    val updated = Search.addRecent(_recents.value, clean)
                    _recents.value = updated
                    saveRecents(updated)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _results.value = LoadState.Failed("Search failed. Check your connection.")
            }
        }
    }

    fun loadMore() {
        val currentState = _results.value as? LoadState.Ready ?: return
        val current = currentState.value
        val token = current.continuation ?: return
        val activeFilter = _filter.value
        if (_loadingMore.value || activeFilter == SearchFilter.ALL) return
        val activeQuery = _query.value.trim()

        _loadingMore.value = true
        moreJob = viewModelScope.launch {
            try {
                val (items, next) = Search.more(token)
                val merged = Search.appendTo(current, activeFilter, items, next)
                cache[activeQuery to activeFilter] = merged
                _results.value = LoadState.Ready(merged)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep the current results on pagination failure.
            } finally {
                _loadingMore.value = false
            }
        }
    }

    fun removeRecent(q: String) {
        val updated = _recents.value.filterNot { it == q }
        _recents.value = updated
        saveRecents(updated)
    }

    fun clearRecents() {
        _recents.value = emptyList()
        saveRecents(emptyList())
    }

    private fun SearchResults.hasAnyItem(): Boolean =
        top != null ||
            songs.isNotEmpty() ||
            videos.isNotEmpty() ||
            artists.isNotEmpty() ||
            albums.isNotEmpty() ||
            playlists.isNotEmpty()

    private fun loadRecents(): List<String> {
        val raw = prefs.getString("recents", null) ?: return emptyList()
        return runCatching {
            val array = Json.parseToJsonElement(raw) as? JsonArray ?: return emptyList()
            array.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
        }.getOrDefault(emptyList())
    }

    private fun saveRecents(list: List<String>) {
        val encoded = JsonArray(list.map(::JsonPrimitive)).toString()
        prefs.edit().putString("recents", encoded).apply()
    }
}
