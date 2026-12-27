package com.anshbhatt.dotmusic.android.ui.kinetic

enum class Script { LATIN, DEVANAGARI, GURMUKHI, ARABIC, OTHER }

object LyricScript {
    /** The script most of [text]'s letters are in; LATIN when it has no letters. */
    fun detect(text: String): Script = majority(counts(text))

    /** The script most letters across all [texts] are in. */
    fun detectAll(texts: List<String>): Script {
        val total = IntArray(Script.entries.size)
        texts.forEach { t -> counts(t).forEachIndexed { i, n -> total[i] += n } }
        return majority(total)
    }

    private fun counts(text: String): IntArray {
        val c = IntArray(Script.entries.size)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (!Character.isLetter(cp) && Character.getType(cp) != Character.NON_SPACING_MARK.toInt() &&
                Character.getType(cp) != Character.COMBINING_SPACING_MARK.toInt()) continue
            val s = when (cp) {
                in 0x0900..0x097F, in 0xA8E0..0xA8FF -> Script.DEVANAGARI
                in 0x0A00..0x0A7F -> Script.GURMUKHI
                in 0x0600..0x06FF, in 0x0750..0x077F, in 0xFB50..0xFDFF, in 0xFE70..0xFEFF -> Script.ARABIC
                in 0x0041..0x024F -> Script.LATIN
                else -> Script.OTHER
            }
            c[s.ordinal]++
        }
        return c
    }

    private fun majority(c: IntArray): Script {
        val best = c.indices.maxByOrNull { c[it] } ?: return Script.LATIN
        return if (c[best] == 0) Script.LATIN else Script.entries[best]
    }
}

/** The lyric font for a script: Geist for Latin, Mukta for Hindi, Baloo Paaji 2 for Punjabi, the system font otherwise. */
fun lyricFont(script: Script): androidx.compose.ui.text.font.FontFamily = when (script) {
    Script.LATIN -> com.anshbhatt.dotmusic.android.ui.Geist
    Script.DEVANAGARI -> com.anshbhatt.dotmusic.android.ui.Mukta
    Script.GURMUKHI -> com.anshbhatt.dotmusic.android.ui.BalooPaaji
    Script.ARABIC, Script.OTHER -> androidx.compose.ui.text.font.FontFamily.Default
}
