package com.anshbhatt.dotmusic.android.ui.player

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The player designs. Each one works in Signature, Glass and Plain. */
enum class PlayerStyle(val label: String, val line: String) {
    CARDS("Cards", "Cover, controls and lyrics, stacked"),
    SCURVE("S-Curve", "The song runs down the curve"),
    ORBIT("Orbit", "The song circles the cover"),
    WAVE("Wave", "The cover breaks into a wave"),
    STACK("Stack", "Flick through what's next"),
    LOOP("Loop", "The song turns once round play"),
    HORIZON("Horizon", "The song runs along a planet"),
    DOTS("Dots", "The cover comes loose in dots"),
    DRIFT("Drift", "The cover glides past as the song plays"),
    ;

    /** While somebody sings, the line takes the title's place on the page. */
    val hasWords: Boolean get() = this == SCURVE || this == LOOP || this == HORIZON || this == DOTS || this == DRIFT
}

/** The chosen player design, and whether it shows the line being sung. */
object PlayerStylePref {
    private const val PREFS_NAME = "dot_ui"
    private const val KEY_STYLE = "player_style"
    private const val KEY_WORDS = "player_words"

    private val _style = MutableStateFlow(PlayerStyle.CARDS)
    val style: StateFlow<PlayerStyle> = _style.asStateFlow()

    private val _words = MutableStateFlow(true)
    val words: StateFlow<Boolean> = _words.asStateFlow()

    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        _style.value = from(sp.getString(KEY_STYLE, null))
        _words.value = sp.getBoolean(KEY_WORDS, true)
    }

    fun set(style: PlayerStyle) {
        _style.value = style
        prefs?.edit()?.putString(KEY_STYLE, style.name)?.apply()
    }

    fun setWords(on: Boolean) {
        _words.value = on
        prefs?.edit()?.putBoolean(KEY_WORDS, on)?.apply()
    }

    /** The design a saved name stands for; anything unknown is Cards. */
    fun from(name: String?): PlayerStyle = PlayerStyle.entries.firstOrNull { it.name == name } ?: PlayerStyle.CARDS
}
