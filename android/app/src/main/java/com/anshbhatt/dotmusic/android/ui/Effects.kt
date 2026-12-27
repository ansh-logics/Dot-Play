package com.anshbhatt.dotmusic.android.ui

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object Effects {
    private const val PREFS_NAME = "dot_ui"
    private const val KEY_REDUCE = "reduce_effects"

    private val _reduce = MutableStateFlow(false)
    val reduce: StateFlow<Boolean> = _reduce.asStateFlow()

    private var prefs: SharedPreferences? = null
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        val appCtx = context.applicationContext
        val sp = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        val defaultReduce = run {
            val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            (am?.isLowRamDevice == true) || Build.VERSION.SDK_INT < 31
        }
        _reduce.value = if (sp.contains(KEY_REDUCE)) {
            sp.getBoolean(KEY_REDUCE, defaultReduce)
        } else {
            defaultReduce
        }
    }

    fun setReduce(on: Boolean) {
        _reduce.value = on
        prefs?.edit()?.putBoolean(KEY_REDUCE, on)?.apply()
    }
}

val LocalReduceEffects = staticCompositionLocalOf { false }
