package com.anshbhatt.dotmusic.android.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The colour roles every screen draws with (docs/signature-ui-plan.md). 60-30-10: bg and
 * surfaces carry the screen, text the content, accent only play, live states and the dot.
 */
data class DotPalette(
    val name: String,
    val isLight: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val text: Color,
    val text2: Color,
    val text3: Color,
    val border: Color,
    val accent: Color,
    val onAccent: Color,
    /** The dark base under the Signature sheet, and what sits on it. */
    val base: Color = Color(0xFF000000),
    val baseRaised: Color = Color(0xFF1A1A1E),
    val onBase: Color = Color(0xFFFFFFFF),
)

object Palettes {
    /** The first dark look, used by the Plain, Cassette and Pod skins so they don't change. */
    val Legacy = DotPalette(
        name = "Legacy", isLight = false,
        bg = Color(0xFF000000), surface = Color(0xFF0A0A0C), surfaceHigh = Color(0xFF1A1A1E),
        text = Color(0xFFFFFFFF), text2 = Color(0xFF8E8E93), text3 = Color(0xFF6E6E73),
        border = Color(0x1FFFFFFF), accent = Color(0xFFD71921), onAccent = Color(0xFFFFFFFF),
    )

    /**
     * Glass: quieter text is see-through white, so it takes on the cover behind it instead of
     * looking grey, and the red is the lighter one that reads on any colour.
     */
    val Glass = Legacy.copy(
        name = "Glass",
        surface = Color(0xFF141417), surfaceHigh = Color(0xFF232328),
        text2 = Color(0xB8FFFFFF), text3 = Color(0x85FFFFFF),
        border = Color(0x29FFFFFF), accent = Color(0xFFFF5A5F), onAccent = Color(0xFF1A0506),
    )

    val ClassicWhite = DotPalette(
        name = "Classic chalk", isLight = true,
        // Chalk white, not pure white: softer on the eye and warmer next to album art.
        bg = Color(0xFFF0EDE6), surface = Color(0xFFF7F5EF), surfaceHigh = Color(0xFFE5E1D8),
        text = Color(0xFF151413), text2 = Color(0xFF5F5B55), text3 = Color(0xFF85807A),
        border = Color(0xFFD7D2C7), accent = Color(0xFFD71921), onAccent = Color(0xFFFFFFFF),
        base = Color(0xFF0B0B0C), baseRaised = Color(0xFF1E1E21), onBase = Color(0xFFEDEAE2),
    )
    val ClassicBlack = DotPalette(
        name = "Classic black", isLight = false,
        bg = Color(0xFF151517), surface = Color(0xFF1B1B1E), surfaceHigh = Color(0xFF212124),
        text = Color(0xFFEDEAE2), text2 = Color(0xFFA09D99), text3 = Color(0xFF7A7773),
        border = Color(0xFF2E2E32), accent = Color(0xFFFF5A5F), onAccent = Color(0xFF1A0506),
        base = Color(0xFF000000), baseRaised = Color(0xFF1C1C1F), onBase = Color(0xFFEDEAE2),
    )
    val Latte = DotPalette(
        name = "Cappuccino", isLight = true,
        // Cappuccino: a deeper milk-coffee tan that sits well with the brown text and cards.
        bg = Color(0xFFD9C3A9), surface = Color(0xFFE6D5BF), surfaceHigh = Color(0xFFC9B193),
        text = Color(0xFF2A1D15), text2 = Color(0xFF54402F), text3 = Color(0xFF6F5946),
        border = Color(0xFFB99F80), accent = Color(0xFF7A3F18), onAccent = Color(0xFFFFF8F0),
        base = Color(0xFF1A120D), baseRaised = Color(0xFF2A1F18), onBase = Color(0xFFF3EAE0),
    )
    val Espresso = DotPalette(
        name = "Espresso", isLight = false,
        bg = Color(0xFF1C1511), surface = Color(0xFF251C16), surfaceHigh = Color(0xFF2C211A),
        text = Color(0xFFF3EAE0), text2 = Color(0xFFB29F8E), text3 = Color(0xFF8A7867),
        border = Color(0xFF3B2E24), accent = Color(0xFFE3A86F), onAccent = Color(0xFF24140A),
        base = Color(0xFF080504), baseRaised = Color(0xFF1E1611), onBase = Color(0xFFF3EAE0),
    )
    val Stone = DotPalette(
        name = "Stone", isLight = true,
        bg = Color(0xFFECECEA), surface = Color(0xFFF7F7F5), surfaceHigh = Color(0xFFDFDFDC),
        text = Color(0xFF1A1B1C), text2 = Color(0xFF5C5F62), text3 = Color(0xFF7F8285),
        border = Color(0xFFCFCFCB), accent = Color(0xFFC4262E), onAccent = Color(0xFFFFFFFF),
        base = Color(0xFF141516), baseRaised = Color(0xFF232527), onBase = Color(0xFFF1F1EF),
    )
    val Graphite = DotPalette(
        name = "Graphite", isLight = false,
        bg = Color(0xFF17181A), surface = Color(0xFF1F2023), surfaceHigh = Color(0xFF27292B),
        text = Color(0xFFF1F1EF), text2 = Color(0xFFA2A5A8), text3 = Color(0xFF7C7F82),
        border = Color(0xFF34363A), accent = Color(0xFFFF6B6B), onAccent = Color(0xFF1C0707),
        base = Color(0xFF050506), baseRaised = Color(0xFF1A1B1D), onBase = Color(0xFFF1F1EF),
    )

    /** The same family's palette for the other mode (light <-> dark); Legacy has none. */
    fun counterpart(p: DotPalette): DotPalette = when (p) {
        ClassicWhite -> ClassicBlack
        ClassicBlack -> ClassicWhite
        Latte -> Espresso
        Espresso -> Latte
        Stone -> Graphite
        Graphite -> Stone
        else -> p
    }

    fun resolve(skin: Skin, family: ThemeFamily, mode: ThemeMode, systemDark: Boolean): DotPalette {
        if (skin == Skin.GLASS) return Glass
        if (skin != Skin.SIGNATURE) return Legacy
        val dark = when (mode) {
            ThemeMode.SYSTEM -> systemDark
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
        return when (family) {
            ThemeFamily.CLASSIC -> if (dark) ClassicBlack else ClassicWhite
            ThemeFamily.COFFEE -> if (dark) Espresso else Latte
            ThemeFamily.GREY -> if (dark) Graphite else Stone
        }
    }
}

/**
 * The palette in use. Snapshot state, so composables and draw lambdas that read it redraw when
 * it changes. Set only from MainActivity, outside composition.
 */
object ThemeState {
    var palette by mutableStateOf(Palettes.Legacy)
}

enum class ThemeFamily(val label: String) { CLASSIC("Classic"), COFFEE("Coffee"), GREY("Grey") }
enum class ThemeMode(val label: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark") }

object ThemePrefs {
    private const val PREFS_NAME = "dot_ui"
    private const val KEY_FAMILY = "theme_family"
    private const val KEY_MODE = "theme_mode"

    private val _family = MutableStateFlow(ThemeFamily.CLASSIC)
    val family: StateFlow<ThemeFamily> = _family.asStateFlow()
    private val _mode = MutableStateFlow(ThemeMode.SYSTEM)
    val mode: StateFlow<ThemeMode> = _mode.asStateFlow()

    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        _family.value = sp.getString(KEY_FAMILY, null)
            ?.let { n -> ThemeFamily.entries.firstOrNull { it.name == n } } ?: ThemeFamily.CLASSIC
        _mode.value = sp.getString(KEY_MODE, null)
            ?.let { n -> ThemeMode.entries.firstOrNull { it.name == n } } ?: ThemeMode.SYSTEM
    }

    fun setFamily(f: ThemeFamily) {
        _family.value = f
        prefs?.edit()?.putString(KEY_FAMILY, f.name)?.apply()
    }

    fun setMode(m: ThemeMode) {
        _mode.value = m
        prefs?.edit()?.putString(KEY_MODE, m.name)?.apply()
    }
}
