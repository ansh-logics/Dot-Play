package com.anshbhatt.dotmusic.android.data.link

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteCryptoTest {

    @Test
    fun matchesTheDesktopTestVector() {
        val secret = ByteArray(32) { 7 }
        val key = RemoteCrypto.key(secret, RemoteCrypto.DEVICE_INFO)
        val aad = "abcd1234abcd1234|up"
        val plaintext = "{\"seq\":1}"
        val nonce = ByteArray(12) { 1 }

        val sealed = RemoteCrypto.seal(key, aad, plaintext, nonce)
        assertEquals("AQEBAQEBAQEBAQEBzUHx9VFVBWsjLLqrrf90RB6ehAwwi3-Jjw", sealed)
        assertEquals(plaintext, RemoteCrypto.open(key, aad, sealed))
    }

    @Test
    fun wrongAadFailsToOpen() {
        val secret = ByteArray(32) { 7 }
        val key = RemoteCrypto.key(secret, RemoteCrypto.DEVICE_INFO)
        val sealed = RemoteCrypto.seal(key, "abcd1234abcd1234|up", "{\"seq\":1}")

        assertNull(RemoteCrypto.open(key, "abcd1234abcd1234|down", sealed))

        val otherKey = RemoteCrypto.key(ByteArray(32) { 8 }, RemoteCrypto.DEVICE_INFO)
        assertNull(RemoteCrypto.open(otherKey, "abcd1234abcd1234|up", sealed))
    }

    @Test
    fun roundTripWithRandomNonce() {
        val key = RemoteCrypto.key(ByteArray(32) { 11 }, RemoteCrypto.DEVICE_INFO)
        val aad = "peer1234peer1234|up"
        val plaintext = "hello remote"

        val first = RemoteCrypto.seal(key, aad, plaintext)
        val second = RemoteCrypto.seal(key, aad, plaintext)

        assertNotEquals(first, second)
        assertEquals(plaintext, RemoteCrypto.open(key, aad, first))
        assertEquals(plaintext, RemoteCrypto.open(key, aad, second))
    }

    @Test
    fun rejectsShortAndGarbage() {
        val key = RemoteCrypto.key(ByteArray(32) { 11 }, RemoteCrypto.DEVICE_INFO)
        val aad = "peer1234peer1234|up"

        assertNull(RemoteCrypto.open(key, aad, "AAAA"))
        assertNull(RemoteCrypto.open(key, aad, "!!!"))
    }

    @Test
    fun base64UrlNoPadding() {
        val encoded = RemoteCrypto.b64(byteArrayOf(-5, -1))
        assertFalse(encoded.contains('='))
        assertFalse(encoded.contains('+'))
        assertFalse(encoded.contains('/'))

        for (len in 0..40) {
            val input = ByteArray(len) { idx -> ((idx * 37) - 50).toByte() }
            val roundTripped = RemoteCrypto.unb64(RemoteCrypto.b64(input))
            assertArrayEquals(input, roundTripped)
        }
    }

    @Test
    fun hkdfRfc5869Case3() {
        val ikm = ByteArray(22) { 0x0b }
        val okm = RemoteCrypto.hkdf(ikm, info = "", length = 42)
        assertNotNull(okm)
        val hex = okm.joinToString("") { "%02x".format(it) }
        assertEquals(
            "8da4e775a563c18f715f802a063c5a31b8a11f5c5ee1879ec3454e5f3c738d2d9d201395faa4b61a96c8",
            hex,
        )
    }
}
