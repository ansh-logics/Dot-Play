package com.anshbhatt.dotmusic.android.widget

import com.anshbhatt.dotmusic.android.data.Hsl
import com.anshbhatt.dotmusic.android.ui.CoverWashMath
import com.anshbhatt.dotmusic.android.ui.Skin
import com.anshbhatt.dotmusic.android.ui.ThemeFamily
import com.anshbhatt.dotmusic.android.ui.ThemeMode
import com.anshbhatt.dotmusic.android.ui.player.ArtAccent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLookTest {
    private val solid = Skin.entries.filter { it != Skin.GLASS }.flatMap { skin ->
        ThemeFamily.entries.flatMap { family -> listOf(false, true).map { dark -> "$skin $family dark $dark" to WidgetLook.of(skin, family, ThemeMode.SYSTEM, dark) } }
    }

    private fun contrast(a: Int, b: Int): Double {
        val (x, y) = listOf(a, b).map { CoverWashMath.luminance(it).toDouble() + 0.05 }
        return maxOf(x, y) / minOf(x, y)
    }

    /** [this] as it looks on [ground]. */
    private fun Int.on(ground: Int) = ground.mix(this or (0xFF shl 24), (this ushr 24) / 255f)

    @Test fun allTextCanBeRead() = solid.forEach { (name, look) ->
        assertTrue("$name title", contrast(look.ink.on(look.ground), look.ground) >= 7.0)
        assertTrue("$name artist", contrast(look.quiet.on(look.ground), look.ground) >= 4.5)
        assertTrue("$name dots of a paused song", contrast(look.asleep.on(look.ground), look.ground) >= 3.0)
    }

    @Test fun thePlayButtonStandsOutInEveryColour() = solid.forEach { (name, look) ->
        // All that artAccent can give.
        for (hue in 0 until 360 step 15) for (s in listOf(0.45f, 0.85f)) {
            val button = look.accent(ArtAccent(onDark = Hsl(hue.toFloat(), s, 0.66f), onGlass = Hsl(hue.toFloat(), s, 0.80f)))
            assertTrue("$name $hue on the ground", contrast(button, look.ground) >= 3.0)
            assertTrue("$name $hue sign", contrast(look.onAccent, button) >= 3.0)
        }
        assertEquals("a grey cover has no colour to give", look.ink, look.accent(null))
    }

    @Test fun onlyInSystemModeItFollowsThePhone() {
        fun of(mode: ThemeMode, dark: Boolean) = WidgetLook.of(Skin.SIGNATURE, ThemeFamily.COFFEE, mode, dark)
        assertNotEquals(of(ThemeMode.SYSTEM, true), of(ThemeMode.SYSTEM, false))
        assertEquals(of(ThemeMode.DARK, true), of(ThemeMode.DARK, false))
        assertEquals(of(ThemeMode.LIGHT, true), of(ThemeMode.LIGHT, false))
        assertEquals(of(ThemeMode.SYSTEM, true), of(ThemeMode.DARK, false))
    }
}
