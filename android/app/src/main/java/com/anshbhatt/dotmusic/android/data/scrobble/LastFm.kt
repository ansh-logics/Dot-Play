package com.anshbhatt.dotmusic.android.data.scrobble

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

enum class LastFmResult { OK, RETRY, SIGNED_OUT, REJECTED }

data class LastFmSession(val username: String, val key: String)

object LastFm {
    const val ENDPOINT = "https://ws.audioscrobbler.com/2.0/"

    private val jsonFormat = Json { ignoreUnknownKeys = true }

    private val defaultClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    var post: suspend (url: String, form: Map<String, String>) -> Pair<Int, String> = { url, form ->
        withContext(Dispatchers.IO) {
            val bodyBuilder = FormBody.Builder()
            for ((k, v) in form) {
                bodyBuilder.add(k, v)
            }
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "DotMusic/0.1")
                .post(bodyBuilder.build())
                .build()
            defaultClient.newCall(request).execute().use { response ->
                response.code to response.body.string()
            }
        }
    }

    fun signature(params: Map<String, String>, secret: String): String {
        val text = buildString {
            for ((name, value) in params.entries.sortedBy { it.key }) {
                if (name == "format" || name == "callback") continue
                append(name)
                append(value)
            }
            append(secret)
        }
        val digest = MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun classify(code: Int): LastFmResult = when (code) {
        4, 9, 14, 15, 26 -> LastFmResult.SIGNED_OUT
        8, 11, 16, 29 -> LastFmResult.RETRY
        else -> LastFmResult.REJECTED
    }

    fun trackParams(l: Listen): Map<String, String> = buildMap {
        put("artist", l.artist)
        put("track", l.track)
        val album = l.album
        if (!album.isNullOrBlank()) {
            put("album", album)
        }
        val duration = l.durationSec
        if (duration != null && duration > 0L) {
            put("duration", duration.toString())
        }
    }

    fun scrobbleParams(batch: List<Listen>): Map<String, String> = buildMap {
        for ((index, listen) in batch.take(Scrobble.BATCH).withIndex()) {
            put("artist[$index]", listen.artist)
            put("track[$index]", listen.track)
            val album = listen.album
            if (!album.isNullOrBlank()) {
                put("album[$index]", album)
            }
            val duration = listen.durationSec
            if (duration != null && duration > 0L) {
                put("duration[$index]", duration.toString())
            }
            put("timestamp[$index]", listen.startedAt.toString())
        }
    }

    fun authUrl(apiKey: String, token: String): String =
        "https://www.last.fm/api/auth/?api_key=$apiKey&token=$token"

    private sealed interface CallOutcome {
        data class Success(val json: JsonObject) : CallOutcome
        data class Error(val result: LastFmResult, val code: Int?, val message: String) : CallOutcome
    }

    private suspend fun callSigned(
        method: String,
        apiKey: String,
        secret: String,
        params: Map<String, String>,
    ): CallOutcome {
        val form = params.toMutableMap()
        form["method"] = method
        form["api_key"] = apiKey
        form["api_sig"] = signature(form, secret)
        form["format"] = "json"

        val (httpCode, body) = try {
            post(ENDPOINT, form)
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: IOException) {
            return CallOutcome.Error(LastFmResult.RETRY, null, e.message ?: "Network error")
        } catch (e: Exception) {
            return CallOutcome.Error(LastFmResult.RETRY, null, e.message ?: "Request failed")
        }

        val json = try {
            jsonFormat.parseToJsonElement(body).jsonObject
        } catch (e: Exception) {
            return if (httpCode in 500..599) {
                CallOutcome.Error(LastFmResult.RETRY, null, "Last.fm answered $httpCode")
            } else {
                CallOutcome.Error(LastFmResult.RETRY, null, e.message ?: "Invalid JSON")
            }
        }

        val errorCode = json["error"]?.jsonPrimitive?.intOrNull
        if (errorCode != null) {
            val message = json["message"]?.jsonPrimitive?.contentOrNull ?: "Last.fm error $errorCode"
            return CallOutcome.Error(classify(errorCode), errorCode, message)
        }

        if (httpCode in 500..599) {
            return CallOutcome.Error(LastFmResult.RETRY, null, "Last.fm answered $httpCode")
        }

        return CallOutcome.Success(json)
    }

    suspend fun getToken(apiKey: String, secret: String): String {
        return when (val outcome = callSigned("auth.getToken", apiKey, secret, emptyMap())) {
            is CallOutcome.Success -> {
                outcome.json["token"]?.jsonPrimitive?.contentOrNull
                    ?.takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException("Last.fm sent no token")
            }
            is CallOutcome.Error -> throw IllegalStateException(outcome.message)
        }
    }

    suspend fun getSession(apiKey: String, secret: String, token: String): LastFmSession? {
        return when (val outcome = callSigned("auth.getSession", apiKey, secret, mapOf("token" to token))) {
            is CallOutcome.Success -> {
                val session = outcome.json["session"]?.jsonObject
                    ?: throw IllegalStateException("Last.fm sent no session")
                val name = session["name"]?.jsonPrimitive?.contentOrNull
                    ?.takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException("Last.fm sent no user")
                val key = session["key"]?.jsonPrimitive?.contentOrNull
                    ?.takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException("Last.fm sent no session")
                LastFmSession(username = name, key = key)
            }
            is CallOutcome.Error -> {
                if (outcome.code == 14) null else throw IllegalStateException(outcome.message)
            }
        }
    }

    suspend fun nowPlaying(apiKey: String, secret: String, sk: String, l: Listen): LastFmResult {
        val params = buildMap {
            put("sk", sk)
            putAll(trackParams(l))
        }
        return when (val outcome = callSigned("track.updateNowPlaying", apiKey, secret, params)) {
            is CallOutcome.Success -> LastFmResult.OK
            is CallOutcome.Error -> outcome.result
        }
    }

    suspend fun scrobble(apiKey: String, secret: String, sk: String, batch: List<Listen>): LastFmResult {
        if (batch.isEmpty()) return LastFmResult.OK
        val params = buildMap {
            put("sk", sk)
            putAll(scrobbleParams(batch))
        }
        return when (val outcome = callSigned("track.scrobble", apiKey, secret, params)) {
            is CallOutcome.Success -> LastFmResult.OK
            is CallOutcome.Error -> outcome.result
        }
    }
}
