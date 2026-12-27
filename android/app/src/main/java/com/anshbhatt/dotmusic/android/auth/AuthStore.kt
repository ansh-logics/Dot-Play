package com.anshbhatt.dotmusic.android.auth

import android.content.Context
import android.content.SharedPreferences

data class AccountProfile(
    val name: String,
    val email: String,
    val avatarUrl: String?,
)

class AuthStore(context: Context) {

    private val prefs: SharedPreferences =
        EncryptedPrefs.open(context, "dotmusic_auth", "dotmusic_auth_plain")

    var cookie: String?
        get() = prefs.getString(KEY_COOKIE, null)
        set(value) = prefs.edit().putString(KEY_COOKIE, value).apply()

    var pageId: String?
        get() = prefs.getString(KEY_PAGE_ID, null)
        set(value) = prefs.edit().putString(KEY_PAGE_ID, value).apply()

    var dataSyncId: String?
        get() = prefs.getString(KEY_DATASYNC_ID, null)
        set(value) = prefs.edit().putString(KEY_DATASYNC_ID, value).apply()

    var authUser: String?
        get() = prefs.getString(KEY_AUTH_USER, null)
        set(value) = prefs.edit().putString(KEY_AUTH_USER, value).apply()

    var clientVersion: String?
        get() = prefs.getString(KEY_CLIENT_VERSION, null)
        set(value) = prefs.edit().putString(KEY_CLIENT_VERSION, value).apply()

    var accountName: String?
        get() = prefs.getString(KEY_ACCOUNT_NAME, null)
        set(value) = prefs.edit().putString(KEY_ACCOUNT_NAME, value).apply()

    var accountEmail: String?
        get() = prefs.getString(KEY_ACCOUNT_EMAIL, null)
        set(value) = prefs.edit().putString(KEY_ACCOUNT_EMAIL, value).apply()

    var accountAvatar: String?
        get() = prefs.getString(KEY_ACCOUNT_AVATAR, null)
        set(value) = prefs.edit().putString(KEY_ACCOUNT_AVATAR, value).apply()

    var premiumAudio: Boolean
        get() = prefs.getBoolean(KEY_PREMIUM_AUDIO, false)
        set(value) = prefs.edit().putBoolean(KEY_PREMIUM_AUDIO, value).apply()

    val isSignedIn: Boolean
        get() = cookie?.let(::hasApiSid) == true

    val profile: AccountProfile?
        get() {
            if (!isSignedIn) return null
            val name = accountName?.takeIf { it.isNotBlank() } ?: "YouTube Music"
            return AccountProfile(
                name = name,
                email = accountEmail.orEmpty(),
                avatarUrl = accountAvatar,
            )
        }

    fun saveSession(session: CapturedSession, account: AccountProfile) {
        prefs.edit()
            .putString(KEY_COOKIE, session.cookie)
            .putString(KEY_PAGE_ID, session.pageId)
            .putString(KEY_DATASYNC_ID, session.dataSyncId)
            .putString(KEY_AUTH_USER, session.authUser)
            .putString(KEY_CLIENT_VERSION, session.clientVersion)
            .putString(KEY_ACCOUNT_NAME, account.name)
            .putString(KEY_ACCOUNT_EMAIL, account.email)
            .putString(KEY_ACCOUNT_AVATAR, account.avatarUrl)
            .apply()
    }

    fun signOut() {
        prefs.edit()
            .remove(KEY_COOKIE)
            .remove(KEY_PAGE_ID)
            .remove(KEY_DATASYNC_ID)
            .remove(KEY_AUTH_USER)
            .remove(KEY_CLIENT_VERSION)
            .remove(KEY_ACCOUNT_NAME)
            .remove(KEY_ACCOUNT_EMAIL)
            .remove(KEY_ACCOUNT_AVATAR)
            .apply()
        BrowserSession.clearGoogleCookies()
    }

    companion object {
        private val API_SID_NAMES = setOf("SAPISID", "__Secure-3PAPISID", "__Secure-1PAPISID")

        fun hasApiSid(cookieHeader: String): Boolean =
            cookieHeader.split(';').any { entry ->
                val name = entry.substringBefore('=').trim()
                val value = entry.substringAfter('=', "").trim()
                name in API_SID_NAMES && value.isNotEmpty()
            }

        private const val KEY_COOKIE = "cookie"
        private const val KEY_PAGE_ID = "page_id"
        private const val KEY_DATASYNC_ID = "datasync_id"
        private const val KEY_AUTH_USER = "auth_user"
        private const val KEY_CLIENT_VERSION = "client_version"
        private const val KEY_ACCOUNT_NAME = "account_name"
        private const val KEY_ACCOUNT_EMAIL = "account_email"
        private const val KEY_ACCOUNT_AVATAR = "account_avatar"
        private const val KEY_PREMIUM_AUDIO = "premium_audio"
    }
}
