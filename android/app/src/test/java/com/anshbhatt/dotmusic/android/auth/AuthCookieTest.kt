package com.anshbhatt.dotmusic.android.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthCookieTest {

    @Test
    fun hasApiSid_matchesExactCookieNames() {
        assertTrue(AuthStore.hasApiSid("SID=abc; SAPISID=secret; HSID=def"))
        assertTrue(AuthStore.hasApiSid("SID=abc; __Secure-3PAPISID=secret"))
        assertTrue(AuthStore.hasApiSid("SID=abc; __Secure-1PAPISID=secret"))
        assertTrue(AuthStore.hasApiSid("  SAPISID = secret  "))
        assertFalse(AuthStore.hasApiSid("SID=abc; SAPISID=; HSID=def"))
        assertFalse(AuthStore.hasApiSid("APISID=secret"))
        assertFalse(AuthStore.hasApiSid("NOT-SAPISID=secret"))
        assertFalse(AuthStore.hasApiSid(""))
    }

    @Test
    fun normalizeDataSyncId_handlesDoublePipeFormat() {
        assertEquals("user123", normalizeDataSyncId("delegated||user123"))
        assertEquals("delegated", normalizeDataSyncId("delegated||"))
        assertEquals("plain123", normalizeDataSyncId("plain123"))
        assertNull(normalizeDataSyncId(""))
        assertNull(normalizeDataSyncId(null))
    }
}
