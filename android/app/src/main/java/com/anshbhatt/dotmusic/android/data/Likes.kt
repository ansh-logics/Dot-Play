package com.anshbhatt.dotmusic.android.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

enum class LikeStatus { LIKE, DISLIKE, INDIFFERENT }

object Likes {

    fun parseStatus(json: String, videoId: String): LikeStatus {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return LikeStatus.INDIFFERENT
        return when (findLikeStatus(root, videoId)) {
            "LIKE" -> LikeStatus.LIKE
            "DISLIKE" -> LikeStatus.DISLIKE
            else -> LikeStatus.INDIFFERENT
        }
    }

    suspend fun fetch(videoId: String, cookie: String?, authUser: String?): LikeStatus = withContext(Dispatchers.Default) {
        if (cookie.isNullOrBlank()) return@withContext LikeStatus.INDIFFERENT
        val response = Ytm.post(
            "next",
            buildJsonObject { put("videoId", videoId) },
            cookie = cookie,
            authUser = authUser,
        )
        parseStatus(response, videoId)
    }

    suspend fun rate(videoId: String, status: LikeStatus, cookie: String?, authUser: String?) {
        if (cookie.isNullOrBlank()) throw IllegalStateException("Sign in to like songs")
        val endpoint = when (status) {
            LikeStatus.LIKE -> "like/like"
            LikeStatus.INDIFFERENT -> "like/removelike"
            LikeStatus.DISLIKE -> "like/dislike"
        }
        val body = buildJsonObject {
            putJsonObject("target") {
                put("videoId", videoId)
            }
        }
        Ytm.post(endpoint, body, cookie = cookie, authUser = authUser)
    }

    private fun findLikeStatus(element: JsonElement, videoId: String): String? {
        when (element) {
            is JsonObject -> {
                val button = element["likeButtonRenderer"] as? JsonObject
                if (button != null) {
                    val target = ((button["target"] as? JsonObject)?.get("videoId") as? JsonPrimitive)?.contentOrNull
                    if (target == null || target == videoId) {
                        val status = (button["likeStatus"] as? JsonPrimitive)?.contentOrNull
                        if (status != null) return status
                    }
                }
                for ((_, value) in element) {
                    findLikeStatus(value, videoId)?.let { return it }
                }
            }
            is JsonArray -> {
                for (item in element) {
                    findLikeStatus(item, videoId)?.let { return it }
                }
            }
            else -> Unit
        }
        return null
    }
}

class LikeStore(
    private val fetch: suspend (String) -> LikeStatus,
    private val rate: suspend (String, LikeStatus) -> Unit,
) {
    private val lock = Any()
    private val _statuses = MutableStateFlow<Map<String, LikeStatus>>(emptyMap())
    val statuses: StateFlow<Map<String, LikeStatus>> = _statuses.asStateFlow()

    private val inFlight = mutableSetOf<String>()
    private val versions = mutableMapOf<String, Long>()
    private var epoch = 0L

    suspend fun ensure(videoId: String) {
        val (version, startEpoch) = synchronized(lock) {
            if (_statuses.value.containsKey(videoId) || !inFlight.add(videoId)) {
                return
            }
            (versions[videoId] ?: 0L) to epoch
        }
        try {
            val status = fetch(videoId)
            synchronized(lock) {
                if (epoch == startEpoch && (versions[videoId] ?: 0L) == version) {
                    _statuses.value = _statuses.value + (videoId to status)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A failed load stays unknown so a later call can retry.
        } finally {
            synchronized(lock) {
                if (epoch == startEpoch) {
                    inFlight.remove(videoId)
                }
            }
        }
    }

    suspend fun set(videoId: String, status: LikeStatus) {
        val (previous, version, startEpoch) = synchronized(lock) {
            val prev = _statuses.value[videoId]
            val nextVersion = (versions[videoId] ?: 0L) + 1L
            versions[videoId] = nextVersion
            _statuses.value = _statuses.value + (videoId to status)
            Triple(prev, nextVersion, epoch)
        }
        try {
            rate(videoId, status)
        } catch (t: Throwable) {
            synchronized(lock) {
                if (epoch == startEpoch && versions[videoId] == version) {
                    _statuses.value = if (previous != null) {
                        _statuses.value + (videoId to previous)
                    } else {
                        _statuses.value - videoId
                    }
                }
            }
            throw t
        }
    }

    suspend fun setLiked(videoId: String, liked: Boolean) =
        set(videoId, if (liked) LikeStatus.LIKE else LikeStatus.INDIFFERENT)

    fun clear() {
        synchronized(lock) {
            epoch++
            versions.clear()
            inFlight.clear()
            _statuses.value = emptyMap()
        }
    }
}
