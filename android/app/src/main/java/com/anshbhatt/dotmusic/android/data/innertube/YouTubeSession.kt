package com.anshbhatt.dotmusic.android.data.innertube

import android.util.Log
import com.anshbhatt.dotmusic.android.auth.AccountProfile
import com.anshbhatt.dotmusic.android.data.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest
import java.util.Locale

/**
 * Holds YouTube Music session credentials, visitorData, and SAPISIDHASH signing
 * for authenticated requests and stream extraction.
 */
object YouTubeSession {
    private const val TAG = "DotMusicStream"
    private const val MUSIC_ORIGIN = "https://music.youtube.com"
    private const val MUSIC_BASE = "https://music.youtube.com/youtubei/v1"
    private const val WEB_REMIX_CLIENT_ID = "67"
    private const val DEFAULT_WEB_REMIX_VERSION = "1.20260707.12.00"
    private const val WEB_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36"

    private val VISITOR_DATA_REGEX = Regex("""Cg[A-Za-z0-9_%-]{40,}""")
    private val SAPISID_NAMES = listOf("SAPISID", "__Secure-3PAPISID", "__Secure-1PAPISID")
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val visitorMutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    var cookie: String? = null
        set(value) {
            if (field != value) {
                visitorData = null
                pageId = null
                dataSyncId = null
                authUser = null
                clientVersion = null
            }
            field = value
        }

    @Volatile
    var pageId: String? = null

    @Volatile
    var dataSyncId: String? = null

    @Volatile
    var authUser: String? = null

    @Volatile
    var clientVersion: String? = null

    @Volatile
    private var visitorData: String? = null

    val currentLanguage: String
        get() = Locale.getDefault().language.ifBlank { "en" }

    val currentRegion: String
        get() = Locale.getDefault().country.ifBlank { "US" }

    fun adoptSession(
        cookie: String?,
        pageId: String? = null,
        dataSyncId: String? = null,
        authUser: String? = null,
        visitorData: String? = null,
        clientVersion: String? = null,
    ) {
        this.cookie = cookie
        this.pageId = pageId?.takeIf { it.isNotBlank() }
        this.dataSyncId = dataSyncId?.takeIf { it.isNotBlank() }
        this.authUser = authUser?.takeIf { it.isNotBlank() }
        this.clientVersion = clientVersion?.takeIf { it.isNotBlank() }
        if (!visitorData.isNullOrBlank()) {
            this.visitorData = visitorData
        }
    }

    fun clearSession() {
        cookie = null
    }

    suspend fun ensureVisitorData(refresh: Boolean = false): String? {
        if (!refresh && visitorData != null) return visitorData
        return visitorMutex.withLock {
            if (!refresh && visitorData != null) return@withLock visitorData
            runCatching { fetchVisitorData() }
                .onFailure { Log.w(TAG, "Failed to mint visitorData: ${it.message}") }
                .getOrNull()
                ?.also { visitorData = it }
            visitorData
        }
    }

    suspend fun fetchAccount(): AccountProfile? = withContext(Dispatchers.IO) {
        val activeCookie = cookie?.takeIf { it.isNotBlank() } ?: return@withContext null
        val sapisid = sapisidFrom(activeCookie) ?: return@withContext null
        val vd = ensureVisitorData()
        val version = clientVersion ?: DEFAULT_WEB_REMIX_VERSION
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", version)
                    put("hl", currentLanguage)
                    put("gl", currentRegion)
                    vd?.let { put("visitorData", it) }
                }
                putJsonObject("user") {
                    put("lockedSafetyMode", false)
                    (pageId ?: dataSyncId)?.let { put("onBehalfOfUser", it) }
                }
                putJsonObject("request") { put("useSsl", true) }
            }
        }.toString()

        val requestBuilder = Request.Builder()
            .url("$MUSIC_BASE/account/account_menu?prettyPrint=false&hl=$currentLanguage")
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .header("User-Agent", WEB_USER_AGENT)
            .header("X-Origin", MUSIC_ORIGIN)
            .header("Origin", MUSIC_ORIGIN)
            .header("Referer", "$MUSIC_ORIGIN/")
            .header("X-YouTube-Client-Name", WEB_REMIX_CLIENT_ID)
            .header("X-YouTube-Client-Version", version)
            .header("Cookie", activeCookie)
            .header("X-Goog-AuthUser", authUser ?: "0")
            .header("Authorization", sapisidHash(sapisid))
        vd?.let { requestBuilder.header("X-Goog-Visitor-Id", it) }
        pageId?.let { requestBuilder.header("X-Goog-PageId", it) }

        val responseText = Http.client.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                Log.w(TAG, "account_menu HTTP ${response.code}")
                return@withContext null
            }
            response.body.string()
        }

        val root = runCatching { json.parseToJsonElement(responseText) }.getOrNull() ?: return@withContext null
        parseAccount(root)
    }

    private fun parseAccount(root: JsonElement): AccountProfile? {
        val header = findObject(root, "activeAccountHeaderRenderer") ?: return null
        val name = runsText(header["accountName"])
        if (name.isBlank()) return null
        val email = runsText(header["email"])
            .ifBlank { (header["email"] as? JsonObject)?.get("simpleText")?.jsonPrimitive?.contentOrNull.orEmpty() }
            .ifBlank { runsText(header["channelHandle"]) }
        val avatarUrl = (header["accountPhoto"] as? JsonObject)
            ?.get("thumbnails")
            ?.let { it as? JsonArray }
            ?.maxByOrNull { (it as? JsonObject)?.get("width")?.jsonPrimitive?.intOrNull ?: 0 }
            ?.let { (it as? JsonObject)?.get("url")?.jsonPrimitive?.contentOrNull }
        return AccountProfile(
            name = name,
            email = email,
            avatarUrl = avatarUrl,
        )
    }

    private fun findObject(element: JsonElement, key: String): JsonObject? = when (element) {
        is JsonObject -> (element[key] as? JsonObject)
            ?: element.values.firstNotNullOfOrNull { findObject(it, key) }
        is JsonArray -> element.firstNotNullOfOrNull { findObject(it, key) }
        else -> null
    }

    private fun runsText(element: JsonElement?): String {
        val runs = (element as? JsonObject)?.get("runs") as? JsonArray ?: return ""
        return runs.mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }
            .joinToString("")
    }

    private suspend fun fetchVisitorData(): String? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://www.youtube.com/sw.js_data")
            .header("User-Agent", WEB_USER_AGENT)
            .build()
        val body = Http.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext null
            response.body.string()
        }
        val jsonText = body.substringAfter("\n", body.drop(5))
        val payload = Json.parseToJsonElement(jsonText)
        findVisitorData(payload)
    }

    private fun findVisitorData(element: JsonElement): String? = when (element) {
        is JsonArray -> element.firstNotNullOfOrNull(::findVisitorData)
        is JsonPrimitive -> element.contentOrNull?.takeIf { VISITOR_DATA_REGEX.matches(it) }
        else -> null
    }

    private fun sapisidFrom(cookieHeader: String): String? {
        val jar = cookieHeader.split(';')
            .mapNotNull { entry ->
                val name = entry.substringBefore('=').trim()
                val value = entry.substringAfter('=', "").trim()
                if (name.isEmpty() || value.isEmpty()) null else name to value
            }
            .toMap()
        return SAPISID_NAMES.firstNotNullOfOrNull { jar[it] }
    }

    private fun sapisidHash(sapisid: String, origin: String = MUSIC_ORIGIN): String {
        val timestamp = System.currentTimeMillis() / 1000
        val digest = MessageDigest.getInstance("SHA-1")
            .digest("$timestamp $sapisid $origin".toByteArray())
            .joinToString("") { "%02x".format(Locale.ROOT, it) }
        return "SAPISIDHASH ${timestamp}_$digest"
    }
}
