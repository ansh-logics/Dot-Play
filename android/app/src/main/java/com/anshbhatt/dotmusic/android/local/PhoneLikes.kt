package com.anshbhatt.dotmusic.android.local

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The hearts on songs that are files on this phone. They need no account and stay here. */
object PhoneLikes {
    private const val KEY = "liked"
    private var prefs: SharedPreferences? = null
    private val _ids = MutableStateFlow<Set<String>>(emptySet())
    val ids: StateFlow<Set<String>> = _ids.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        val kept = context.applicationContext.getSharedPreferences("dot_music_phone", Context.MODE_PRIVATE)
        prefs = kept
        _ids.value = kept.getStringSet(KEY, null).orEmpty().toSet()
    }

    @Synchronized
    fun set(videoId: String, liked: Boolean) {
        val now = if (liked) _ids.value + videoId else _ids.value - videoId
        _ids.value = now
        prefs?.edit()?.putStringSet(KEY, now)?.apply()
    }
}
