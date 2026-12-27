package com.anshbhatt.dotmusic.android.ui.kinetic

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object LyricsStylePref {
    private const val PREFS_NAME = "dot_ui"
    private const val KEY_KINETIC = "lyrics_kinetic"

    private val _kinetic = MutableStateFlow(true)
    val kinetic: StateFlow<Boolean> = _kinetic.asStateFlow()

    private var prefs: SharedPreferences? = null
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        _kinetic.value = sp.getBoolean(KEY_KINETIC, true)
    }

    fun setKinetic(on: Boolean) {
        _kinetic.value = on
        prefs?.edit()?.putBoolean(KEY_KINETIC, on)?.apply()
    }
}
