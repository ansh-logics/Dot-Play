package com.anshbhatt.dotmusic.android.data.innertube.potoken

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JavaScriptUtilTest {

    @Test
    fun parseIntegrityTokenData_decodesBase64AndExpiry() {
        val raw = """["AQID", 3600]"""
        val (u8Expr, ttl) = parseIntegrityTokenData(raw)
        assertEquals("new Uint8Array([1,2,3])", u8Expr)
        assertEquals(3600L, ttl)
    }

    @Test
    fun u8ToBase64_encodesUrlSafeBase64() {
        val encoded = u8ToBase64("251,255,63")
        assertEquals("-_8_", encoded)
    }

    @Test
    fun stringToU8_encodesUtf8Bytes() {
        val expr = stringToU8("abc")
        assertEquals("new Uint8Array([97,98,99])", expr)
    }

    @Test
    fun parseChallengeData_extractsUnscrambledFields() {
        val raw = """[["msg1",["script_body"],null,"hash1","prog1","gName",0,"blob1"]]"""
        val json = parseChallengeData(raw)
        assertTrue(json.contains("\"messageId\":\"msg1\""))
        assertTrue(json.contains("\"globalName\":\"gName\""))
        assertTrue(json.contains("\"privateDoNotAccessOrElseSafeScriptWrappedValue\":\"script_body\""))
    }
}
