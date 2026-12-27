package com.anshbhatt.dotmusic.android.ui

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.round

data class ModeInfo(val id: Int, val width: Int, val height: Int, val refreshRate: Float)

object RefreshRate {
    /** 0 (= Auto) followed by the distinct rounded rates at [current]'s resolution, ascending; just [0] when there is only one rate. */
    fun choices(modes: List<ModeInfo>, current: ModeInfo): List<Int> {
        val rates = modes.filter { it.width == current.width && it.height == current.height }
            .map { round(it.refreshRate).toInt() }.filter { it >= 60 }.distinct().sorted()
        return if (rates.size <= 1) listOf(0) else listOf(0) + rates
    }

    /** Mode id to request for [targetHz] at [current]'s resolution: exact rate, else the highest below it; 0 = no preference. */
    fun pickMode(modes: List<ModeInfo>, current: ModeInfo, targetHz: Int): Int {
        if (targetHz <= 0) return 0
        val same = modes.filter { it.width == current.width && it.height == current.height }
        same.firstOrNull { round(it.refreshRate).toInt() == targetHz }?.let { return it.id }
        return same.filter { round(it.refreshRate).toInt() < targetHz }
            .maxByOrNull { it.refreshRate }?.id ?: 0
    }
}

object DisplayPrefs {
    private const val PREFS_NAME = "dot_ui"
    private const val KEY_HZ = "refresh_hz"

    private val _hz = MutableStateFlow(0)
    val hz: StateFlow<Int> = _hz.asStateFlow()

    private var prefs: SharedPreferences? = null
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        _hz.value = sp.getInt(KEY_HZ, 0)
    }

    fun setHz(value: Int) {
        _hz.value = value
        prefs?.edit()?.putInt(KEY_HZ, value)?.apply()
    }
}

/** The display's modes and the current one, or null below API 23. */
fun readDisplayModes(activity: Activity): Pair<List<ModeInfo>, ModeInfo>? {
    val display = if (Build.VERSION.SDK_INT >= 30) activity.display else @Suppress("DEPRECATION") activity.windowManager.defaultDisplay
    display ?: return null
    if (Build.VERSION.SDK_INT < 23) return null
    val modes = display.supportedModes.map { ModeInfo(it.modeId, it.physicalWidth, it.physicalHeight, it.refreshRate) }
    val cur = display.mode.let { ModeInfo(it.modeId, it.physicalWidth, it.physicalHeight, it.refreshRate) }
    return modes to cur
}

/** Ask the system to run this window at [hz] (0 = let the system decide). */
fun applyRefreshRate(activity: Activity, hz: Int) {
    if (Build.VERSION.SDK_INT < 23) return
    val (modes, cur) = readDisplayModes(activity) ?: return
    val id = RefreshRate.pickMode(modes, cur, hz)
    val rate = modes.firstOrNull { it.id == id }?.refreshRate ?: 0f
    val lp = activity.window.attributes
    lp.preferredDisplayModeId = id
    lp.preferredRefreshRate = rate
    activity.window.attributes = lp
}
