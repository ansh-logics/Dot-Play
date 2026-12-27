package com.anshbhatt.dotmusic.android.data.link

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object RemoteCrypto {
    const val PAIR_INFO = "dot-music remote pair v1"
    const val DEVICE_INFO = "dot-music remote device v1"

    private const val HMAC_ALGORITHM = "HmacSHA256"
    private const val HASH_LEN = 32
    private const val AES_GCM_TAG_BITS = 128
    private const val NONCE_LEN = 12
    private const val MIN_SEALED_LEN = NONCE_LEN + (AES_GCM_TAG_BITS / 8)

    private val secureRandom = SecureRandom()
    private val b64Encoder = Base64.getUrlEncoder().withoutPadding()
    private val b64Decoder = Base64.getUrlDecoder()

    fun b64(bytes: ByteArray): String = b64Encoder.encodeToString(bytes)

    fun unb64(text: String): ByteArray = b64Decoder.decode(text)

    fun hkdf(ikm: ByteArray, info: String, length: Int = 32): ByteArray {
        require(length in 0..(255 * HASH_LEN)) { "Invalid HKDF output length: $length" }
        if (length == 0) return ByteArray(0)

        val salt = ByteArray(HASH_LEN)
        val extractMac = Mac.getInstance(HMAC_ALGORITHM)
        extractMac.init(SecretKeySpec(salt, HMAC_ALGORITHM))
        val prk = extractMac.doFinal(ikm)

        val expandMac = Mac.getInstance(HMAC_ALGORITHM)
        expandMac.init(SecretKeySpec(prk, HMAC_ALGORITHM))
        val infoBytes = info.toByteArray(Charsets.UTF_8)

        val okm = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            expandMac.update(t)
            expandMac.update(infoBytes)
            expandMac.update(counter.toByte())
            t = expandMac.doFinal()
            val copyLen = minOf(t.size, length - offset)
            System.arraycopy(t, 0, okm, offset, copyLen)
            offset += copyLen
            counter++
        }
        return okm
    }

    fun key(secret: ByteArray, info: String): ByteArray = hkdf(secret, info)

    fun seal(
        key: ByteArray,
        aad: String,
        plaintext: String,
        nonce: ByteArray = randomBytes(NONCE_LEN),
    ): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(AES_GCM_TAG_BITS, nonce))
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        val ciphertextWithTag = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))

        val out = ByteArray(nonce.size + ciphertextWithTag.size)
        System.arraycopy(nonce, 0, out, 0, nonce.size)
        System.arraycopy(ciphertextWithTag, 0, out, nonce.size, ciphertextWithTag.size)
        return b64(out)
    }

    fun open(key: ByteArray, aad: String, sealed: String): String? {
        return try {
            val bytes = unb64(sealed)
            if (bytes.size < MIN_SEALED_LEN) return null
            val nonce = bytes.copyOfRange(0, NONCE_LEN)
            val ciphertextWithTag = bytes.copyOfRange(NONCE_LEN, bytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(AES_GCM_TAG_BITS, nonce))
            cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
            val plain = cipher.doFinal(ciphertextWithTag)
            String(plain, Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun randomBytes(n: Int): ByteArray {
        val bytes = ByteArray(n)
        secureRandom.nextBytes(bytes)
        return bytes
    }
}
