package com.anshbhatt.dotmusic.android.ui.pod

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class PodBody { WHITE, BLACK, SILVER }
enum class PodScreenStyle { COLOUR, MONO }

object PodPrefs {
    private const val PREFS_NAME = "dot_ui"
    private const val KEY_BODY = "pod_body"
    private const val KEY_SCREEN = "pod_screen"
    private const val KEY_CLICKER = "pod_clicker"
    private const val KEY_HAPTICS = "pod_haptics"
    private const val KEY_RETRO_TYPING = "pod_retro_typing"
    private const val KEY_TIPS_SEEN = "pod_tips_seen"

    private var prefs: SharedPreferences? = null

    private val _body = MutableStateFlow(PodBody.WHITE)
    val body: StateFlow<PodBody> = _body.asStateFlow()

    private val _screen = MutableStateFlow(PodScreenStyle.COLOUR)
    val screen: StateFlow<PodScreenStyle> = _screen.asStateFlow()

    private val _clicker = MutableStateFlow(true)
    val clicker: StateFlow<Boolean> = _clicker.asStateFlow()

    private val _haptics = MutableStateFlow(true)
    val haptics: StateFlow<Boolean> = _haptics.asStateFlow()

    private val _retroTyping = MutableStateFlow(false)
    val retroTyping: StateFlow<Boolean> = _retroTyping.asStateFlow()

    private val _tipsSeen = MutableStateFlow(false)
    val tipsSeen: StateFlow<Boolean> = _tipsSeen.asStateFlow()

    fun init(context: Context) {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        _body.value = parseEnum(sp.getString(KEY_BODY, null), PodBody.WHITE)
        _screen.value = parseEnum(sp.getString(KEY_SCREEN, null), PodScreenStyle.COLOUR)
        _clicker.value = sp.getBoolean(KEY_CLICKER, true)
        _haptics.value = sp.getBoolean(KEY_HAPTICS, true)
        _retroTyping.value = sp.getBoolean(KEY_RETRO_TYPING, false)
        _tipsSeen.value = sp.getBoolean(KEY_TIPS_SEEN, false)
    }

    fun setBody(b: PodBody) {
        _body.value = b
        prefs?.edit()?.putString(KEY_BODY, b.name)?.apply()
    }

    fun setScreen(s: PodScreenStyle) {
        _screen.value = s
        prefs?.edit()?.putString(KEY_SCREEN, s.name)?.apply()
    }

    fun setClicker(on: Boolean) {
        _clicker.value = on
        prefs?.edit()?.putBoolean(KEY_CLICKER, on)?.apply()
    }

    fun setHaptics(on: Boolean) {
        _haptics.value = on
        prefs?.edit()?.putBoolean(KEY_HAPTICS, on)?.apply()
    }

    fun setRetroTyping(on: Boolean) {
        _retroTyping.value = on
        prefs?.edit()?.putBoolean(KEY_RETRO_TYPING, on)?.apply()
    }

    fun setTipsSeen(seen: Boolean) {
        _tipsSeen.value = seen
        prefs?.edit()?.putBoolean(KEY_TIPS_SEEN, seen)?.apply()
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String?, default: T): T =
        if (raw == null) default else runCatching { enumValueOf<T>(raw) }.getOrDefault(default)
}
