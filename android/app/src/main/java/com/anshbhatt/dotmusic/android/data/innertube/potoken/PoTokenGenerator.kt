package com.anshbhatt.dotmusic.android.data.innertube.potoken

import android.util.Log
import com.metrolist.innertubex.extraction.PoTokenResult
import com.metrolist.innertubex.extraction.TokenProvider
import com.metrolist.innertubex.extraction.TokenProviderCapabilities
import com.metrolist.innertubex.extraction.strategy.PoTokenProviderKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

interface PoTokenMinter {
    val isExpired: Boolean
    val isDead: Boolean
    suspend fun generatePoToken(identifier: String): String
    fun close()
}

class PoTokenGenerator(
    private val createMinter: suspend () -> PoTokenMinter,
    private val available: () -> Boolean = { true },
) {
    private var webViewBadImpl = false
    private val lock = Mutex()
    private var sessionId: String? = null
    private var streamingPot: String? = null
    private var minter: PoTokenMinter? = null

    suspend fun getWebClientPoToken(videoId: String, sessionId: String): PoTokenResult? {
        if (!available() || webViewBadImpl) return null
        return try {
            withTimeout(POTOKEN_TIMEOUT_MS) {
                mint(videoId, sessionId, forceRecreate = false)
            }
        } catch (e: TimeoutCancellationException) {
            Log.w(TAG, "poToken generation timed out after ${POTOKEN_TIMEOUT_MS}ms; proceeding without PoToken")
            clearGenerator()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: BadWebViewException) {
            Log.e(TAG, "Could not obtain PO token because WebView is unavailable", e)
            webViewBadImpl = true
            webViewTooOld = true
            null
        } catch (e: Exception) {
            Log.e(TAG, "PO token generation failed: ${e::class.simpleName}", e)
            throw e
        }
    }

    suspend fun close() {
        clearGenerator()
    }

    private suspend fun clearGenerator() {
        lock.withLock {
            runCatching { minter?.close() }
            minter = null
            streamingPot = null
            sessionId = null
        }
    }

    private suspend fun mint(videoId: String, sessionId: String, forceRecreate: Boolean): PoTokenResult {
        val (activeMinter, sPot, recreated) = lock.withLock {
            val shouldRecreate = forceRecreate ||
                minter == null ||
                minter!!.isExpired ||
                minter!!.isDead ||
                this.sessionId != sessionId

            if (shouldRecreate) {
                minter?.close()
                minter = null
                streamingPot = null
                this.sessionId = null
                val created = createMinter()
                val newStreamingPot = try {
                    created.generatePoToken(sessionId)
                } catch (t: Throwable) {
                    runCatching { created.close() }
                    throw t
                }
                minter = created
                streamingPot = newStreamingPot
                this.sessionId = sessionId
            }
            Triple(minter!!, streamingPot!!, shouldRecreate)
        }

        val playerPot = try {
            activeMinter.generatePoToken(videoId)
        } catch (t: Throwable) {
            if (recreated) throw t
            return mint(videoId = videoId, sessionId = sessionId, forceRecreate = true)
        }

        return PoTokenResult(
            playerRequestToken = sPot,
            streamingDataToken = playerPot,
            visitorData = sessionId,
        )
    }

    fun asTokenProvider(): TokenProvider = object : TokenProvider {
        override val capabilities = TokenProviderCapabilities(
            providers = setOf(PoTokenProviderKind.WEB_BOTGUARD),
            usesWebView = true,
        )

        override suspend fun getPoToken(
            videoId: String,
            visitorData: String,
            cookie: String?,
        ): PoTokenResult? = getWebClientPoToken(videoId, visitorData)

        override suspend fun close() {
            this@PoTokenGenerator.close()
        }
    }

    companion object {
        private const val TAG = "PoTokenGenerator"
        private const val POTOKEN_TIMEOUT_MS = 8_000L

        /** The phone's own web view can't run what YouTube asks for: without that most songs don't play. */
        @Volatile
        var webViewTooOld = false
            private set
    }
}
