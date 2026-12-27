package com.anshbhatt.dotmusic.android.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Plays made in the app, kept on the device so history survives restarts and shows up
 * even when the listener is signed out.
 */
object HistoryStore {

    private const val PREFS_NAME = "dot_history"
    private const val KEY_PLAYS = "plays"
    private const val KEY_YOUTUBE = "youtube"
    private const val KEY_SYNCED_AT = "syncedAt"

    private val _plays = MutableStateFlow<List<LocalPlay>>(emptyList())
    val plays: StateFlow<List<LocalPlay>> = _plays.asStateFlow()

    private val _youtube = MutableStateFlow<List<HistoryShelf>>(emptyList())
    val youtube: StateFlow<List<HistoryShelf>> = _youtube.asStateFlow()

    var syncedAt: Long? = null
        private set

    private var prefs: SharedPreferences? = null

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = p
        _plays.value = History.decodePlays(p.getString(KEY_PLAYS, null))
        _youtube.value = History.decodeShelves(p.getString(KEY_YOUTUBE, null))
        syncedAt = p.getLong(KEY_SYNCED_AT, -1L).takeIf { it >= 0L }
    }

    fun record(song: Song) {
        val updated = History.addLocalPlay(_plays.value, song, System.currentTimeMillis())
        _plays.value = updated
        prefs?.edit()?.putString(KEY_PLAYS, History.encodePlays(updated))?.apply()
    }

    fun saveYoutube(shelves: List<HistoryShelf>, now: Long) {
        _youtube.value = shelves
        syncedAt = now
        prefs?.edit()
            ?.putString(KEY_YOUTUBE, History.encodeShelves(shelves))
            ?.putLong(KEY_SYNCED_AT, now)
            ?.apply()
    }

    fun clearYoutube() {
        _youtube.value = emptyList()
        syncedAt = null
        prefs?.edit()
            ?.remove(KEY_YOUTUBE)
            ?.remove(KEY_SYNCED_AT)
            ?.apply()
    }

    fun clear() {
        _plays.value = emptyList()
        _youtube.value = emptyList()
        syncedAt = null
        prefs?.edit()
            ?.remove(KEY_PLAYS)
            ?.remove(KEY_YOUTUBE)
            ?.remove(KEY_SYNCED_AT)
            ?.apply()
    }
}
