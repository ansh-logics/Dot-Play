package com.anshbhatt.dotmusic.android.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class Skin(val label: String) { SIGNATURE("Signature"), GLASS("Glass"), PLAIN("Plain"), CASSETTE("Cassette"), POD("Pod") }

/** Skins that are built and can be picked today. */
val AvailableSkins = listOf(Skin.SIGNATURE, Skin.GLASS, Skin.PLAIN, Skin.CASSETTE, Skin.POD)

/** Plain skin colours: charcoal panels on true black. */
object PlainColors {
    val Page = Color(0xFF000000)
    val Panel = Color(0xFF1C1C1E)
    val PanelRaised = Color(0xFF242426)
    val Hairline = Color.White.copy(alpha = 0.08f)
}

/** Cassette skin colours: warm tape-room tones. */
object CassetteColors {
    val Page = Color(0xFF14100C)
    val Panel = Color(0xFF241C15)
    val PanelRaised = Color(0xFF2E241B)
    val Hairline = Color(0xFFF1E9D6).copy(alpha = 0.10f)
    val Paper = Color(0xFFF1E9D6)
    val Ink = Color(0xFF26202C)
    val Accent = Color(0xFFEC6C2C)
    val Shell = Color(0xFF1E1A17)
}

/** Pod skin colours: cool graphite panels. */
object PodColors {
    val Page = Color(0xFF0F1114)
    val Panel = Color(0xFF1A1D22)
    val PanelRaised = Color(0xFF22262C)
    val Hairline = Color.White.copy(alpha = 0.09f)
}

/** True for the skins that draw solid panels instead of glass. */
val Skin.solid: Boolean get() = this == Skin.SIGNATURE || this == Skin.PLAIN || this == Skin.CASSETTE || this == Skin.POD

val LocalSkin = staticCompositionLocalOf { Skin.SIGNATURE }

object SkinPref {
    private const val PREFS_NAME = "dot_ui"
    private const val KEY_SKIN = "skin"

    private val _skin = MutableStateFlow(Skin.SIGNATURE)
    val skin: StateFlow<Skin> = _skin.asStateFlow()

    private var prefs: SharedPreferences? = null
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        val appCtx = context.applicationContext
        val sp = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        val saved = sp.getString(KEY_SKIN, null)
        _skin.value = saved?.let { name -> Skin.entries.firstOrNull { it.name == name } } ?: Skin.SIGNATURE
    }

    fun set(skin: Skin) {
        _skin.value = skin
        prefs?.edit()?.putString(KEY_SKIN, skin.name)?.apply()
    }
}
