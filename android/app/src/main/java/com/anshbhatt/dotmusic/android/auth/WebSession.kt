package com.anshbhatt.dotmusic.android.auth

import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebStorage

enum class WebSessionMode {
    SIGN_IN,
    SWITCH_CHANNEL,
}

data class CapturedSession(
    val cookie: String,
    val pageId: String?,
    val dataSyncId: String?,
    val authUser: String?,
    val visitorData: String?,
    val clientVersion: String?,
    val loggedIn: Boolean,
)

fun normalizeDataSyncId(raw: String?): String? {
    val value = raw?.takeIf { it.isNotBlank() } ?: return null
    if (!value.contains("||")) return value
    return value.substringAfter("||").takeIf { it.isNotBlank() }
        ?: value.substringBefore("||").takeIf { it.isNotBlank() }
}

object BrowserSession {
    private const val TAG = "DotMusicAuth"

    fun installGoogleCookies(cookieHeader: String) {
        clearGoogleCookies()
        val manager = runCatching { CookieManager.getInstance() }.getOrElse { return }
        val entries = cookieHeader.split(';').mapNotNull { entry ->
            val name = entry.substringBefore('=').trim()
            val value = entry.substringAfter('=', "").trim()
            if (name.isEmpty() || value.isEmpty()) null else "$name=$value; Path=/; Secure"
        }
        YOUTUBE_ORIGINS.forEach { origin ->
            entries.forEach { cookie -> manager.setCookie(origin, cookie) }
        }
        runCatching { manager.flush() }
    }

    fun clearGoogleCookies() {
        val manager = runCatching { CookieManager.getInstance() }.getOrElse {
            Log.w(TAG, "No CookieManager to clear: ${it.message}")
            return
        }
        GOOGLE_ORIGINS.forEach { origin ->
            val jar = manager.getCookie(origin) ?: return@forEach
            val host = origin.substringAfter("://")
            jar.split(';').forEach { entry ->
                val name = entry.substringBefore('=').trim()
                if (name.isEmpty()) return@forEach
                val expired = "$name=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Max-Age=0"
                manager.setCookie(origin, "$expired; Path=/")
                manager.setCookie(origin, "$expired; Path=/; Domain=$host")
                manager.setCookie(origin, "$expired; Path=/; Domain=.$host")
                manager.setCookie(origin, "$expired; Path=/accounts")
                manager.setCookie(origin, "$expired; Path=/ServiceLogin")
            }
        }
        runCatching {
            val storage = WebStorage.getInstance()
            GOOGLE_ORIGINS.forEach { origin -> storage.deleteOrigin(origin) }
            manager.flush()
        }
    }

    private val GOOGLE_ORIGINS = listOf(
        "https://music.youtube.com",
        "https://www.youtube.com",
        "https://youtube.com",
        "https://accounts.google.com",
        "https://www.google.com",
        "https://google.com",
    )

    private val YOUTUBE_ORIGINS = listOf(
        "https://music.youtube.com",
        "https://www.youtube.com",
        "https://youtube.com",
    )
}
