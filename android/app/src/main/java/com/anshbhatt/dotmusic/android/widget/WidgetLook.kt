package com.anshbhatt.dotmusic.android.widget

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.anshbhatt.dotmusic.android.data.Hsl
import com.anshbhatt.dotmusic.android.ui.CoverWashMath
import com.anshbhatt.dotmusic.android.ui.DotPalette
import com.anshbhatt.dotmusic.android.ui.Palettes
import com.anshbhatt.dotmusic.android.ui.PlainColors
import com.anshbhatt.dotmusic.android.ui.Skin
import com.anshbhatt.dotmusic.android.ui.ThemeFamily
import com.anshbhatt.dotmusic.android.ui.ThemeMode
import com.anshbhatt.dotmusic.android.ui.player.ArtAccent

/** What a widget is made of: a flat card, glass over the blurred cover, or Plain's dark panel. */
enum class Material { SOLID, GLASS, FLAT }

/** The colours of a widget, as the plain numbers a Canvas takes: widgets are drawn outside Compose. */
data class WidgetLook(
    val material: Material,
    val light: Boolean,
    val ground: Int,
    val ink: Int,
    /** The artist and the line after this one. */
    val quiet: Int,
    /** The brand's red, for when nothing was played yet. */
    val brand: Int,
    val onBrand: Int,
) {
    val glass: Boolean get() = material == Material.GLASS

    /** The disc behind previous and next. */
    val soft: Int get() = ink.withAlpha(if (glass) 0.15f else 0.09f)

    /** A dot still to come. */
    val dim: Int get() = ink.withAlpha(if (glass) 0.34f else if (light) 0.26f else 0.24f)

    /** A dot already played, while the song is paused: the colour is only there when it plays. */
    val asleep: Int get() = ink.withAlpha(if (light) 0.62f else 0.66f)

    /** The cover's colour for the play button and the dots; the text's own for a grey cover. */
    fun accent(art: ArtAccent?): Int = when {
        art == null -> ink
        glass -> art.onGlass.toArgb()
        light -> deepEnough(art.onDark)
        else -> art.onDark.toArgb()
    }

    /** The sign on a button in the [accent]'s colour. */
    val onAccent: Int get() = if (light) ground else 0xFF121212.toInt()

    /** The cover's hue dark enough to stand out from a light ground: yellow has to go further down than blue. */
    private fun deepEnough(hue: Hsl): Int {
        val back = CoverWashMath.luminance(ground)
        var l = 0.42f
        while (l > 0.2f) {
            val c = hue.copy(l = l).toArgb()
            if ((back + 0.05f) / (CoverWashMath.luminance(c) + 0.05f) >= 3.6f) return c
            l -= 0.02f
        }
        return hue.copy(l = l).toArgb()
    }

    companion object {
        fun of(skin: Skin, family: ThemeFamily, mode: ThemeMode, systemDark: Boolean) = of(skin, Palettes.resolve(skin, family, mode, systemDark))

        fun of(skin: Skin, p: DotPalette): WidgetLook = when (skin) {
            Skin.SIGNATURE -> WidgetLook(
                material = Material.SOLID,
                light = p.isLight,
                ground = (if (p.isLight) p.bg else p.surface).toArgb(),
                ink = p.text.toArgb(),
                quiet = p.text2.toArgb(),
                brand = p.accent.toArgb(),
                onBrand = p.onAccent.toArgb(),
            )
            Skin.GLASS -> WidgetLook(
                material = Material.GLASS,
                light = false,
                ground = GLASS_WITHOUT_COVER,
                ink = Color.White.toArgb(),
                quiet = Color.White.copy(alpha = 0.80f).toArgb(),
                brand = p.accent.toArgb(),
                onBrand = p.onAccent.toArgb(),
            )
            // Cassette and Pod are screens of their own; outside the app they are as plain as Plain.
            else -> WidgetLook(
                material = Material.FLAT,
                light = false,
                ground = PlainColors.Panel.toArgb(),
                ink = Color.White.toArgb(),
                quiet = Color.White.copy(alpha = 0.66f).toArgb(),
                brand = Palettes.Glass.accent.toArgb(),
                onBrand = Palettes.Glass.onAccent.toArgb(),
            )
        }

        private const val GLASS_WITHOUT_COVER = 0xFF1B1720.toInt()
    }
}

fun Int.withAlpha(alpha: Float): Int = (this and 0xFFFFFF) or ((alpha.coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 24)

/** Between two colours: 0 is [this], 1 is [other]. */
fun Int.mix(other: Int, share: Float): Int {
    fun part(shift: Int): Int {
        val a = (this ushr shift) and 0xFF
        val b = (other ushr shift) and 0xFF
        return (a + (b - a) * share + 0.5f).toInt().coerceIn(0, 255) shl shift
    }
    return part(24) or part(16) or part(8) or part(0)
}
