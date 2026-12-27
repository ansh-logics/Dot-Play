package com.anshbhatt.dotmusic.android.ui.kinetic

import org.junit.Assert.assertEquals
import org.junit.Test

class LyricScriptTest {
    @Test
    fun english() = assertEquals(Script.LATIN, LyricScript.detect("Baby, I'm yours tonight"))

    @Test
    fun hindi() = assertEquals(Script.DEVANAGARI, LyricScript.detect("तू अगर मेरी तो ज़माना तेरा"))

    @Test
    fun punjabi() = assertEquals(Script.GURMUKHI, LyricScript.detect("ਤੇਰੇ ਨਾਲ ਨਚਣਾ"))

    @Test
    fun urdu() = assertEquals(Script.ARABIC, LyricScript.detect("دل دیاں گلاں"))

    @Test
    fun mixedLinePicksTheMajorityScript() =
        assertEquals(Script.DEVANAGARI, LyricScript.detect("Oh baby तू मेरी जान है"))

    @Test
    fun punctuationAndDigitsOnlyIsLatin() = assertEquals(Script.LATIN, LyricScript.detect("... 2, 3 !"))

    @Test
    fun emptyIsLatin() = assertEquals(Script.LATIN, LyricScript.detect(""))

    @Test
    fun otherScriptsFallBack() = assertEquals(Script.OTHER, LyricScript.detect("こんにちは世界"))

    @Test
    fun wholeSongPicksTheMajority() = assertEquals(
        Script.GURMUKHI,
        LyricScript.detectAll(listOf("ਤੇਰੇ ਨਾਲ", "yeah yeah", "ਨਚਣਾ ਸੋਹਣੀਏ")),
    )
}
