package com.anshbhatt.dotmusic.android.ui

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How the library shows playlists, albums and artists: big covers, or a compact list. */
enum class LibraryLayout { GRID, LIST }

/** The chosen library layout, remembered on this phone. */
object LibraryLayoutPref {
    private const val PREFS_NAME = "dot_ui"
    private const val KEY_LAYOUT = "library_layout"

    private val _layout = MutableStateFlow(LibraryLayout.GRID)
    val layout: StateFlow<LibraryLayout> = _layout.asStateFlow()

    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        _layout.value = from(sp.getString(KEY_LAYOUT, null))
    }

    fun set(layout: LibraryLayout) {
        _layout.value = layout
        prefs?.edit()?.putString(KEY_LAYOUT, layout.name)?.apply()
    }

    /** The layout a saved name stands for; anything unknown is the grid. */
    fun from(name: String?): LibraryLayout = LibraryLayout.entries.firstOrNull { it.name == name } ?: LibraryLayout.GRID
}
