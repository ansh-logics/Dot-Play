package com.anshbhatt.dotmusic.android.data.link

import java.net.URI
import java.net.URLDecoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

data class PairLink(
    val relayOrigin: String,
    val room: String,
    val pairSecret: ByteArray,
    val os: String?,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PairLink) return false
        return relayOrigin == other.relayOrigin &&
            room == other.room &&
            pairSecret.contentEquals(other.pairSecret) &&
            os == other.os
    }

    override fun hashCode(): Int {
        var result = relayOrigin.hashCode()
        result = 31 * result + room.hashCode()
        result = 31 * result + pairSecret.contentHashCode()
        result = 31 * result + (os?.hashCode() ?: 0)
        return result
    }
}

data class RemoteNowPlaying(
    val title: String,
    val artist: String,
    val album: String?,
    val duration: Double,
    val position: Double,
    val isPlaying: Boolean,
    val rate: Double,
    val artworkUrl: String?,
    val videoId: String?,
    val ageMs: Long,
)

data class RemoteQueueItem(
    val videoId: String,
    val title: String,
    val artist: String,
    val thumb: String?,
)

data class RemoteState(
    val upcoming: List<RemoteQueueItem>,
    val shuffle: Boolean,
    val repeat: String,
    val volume: Int,
    val muted: Boolean,
    val liked: Boolean?,
    val total: Int,
)

data class RemoteSearchResult(
    val videoId: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String?,
    val duration: Double?,
)

sealed interface RemoteMessage {
    data class NowPlaying(val data: RemoteNowPlaying?) : RemoteMessage
    data class State(val data: RemoteState) : RemoteMessage
    data class Search(val id: Int, val results: List<RemoteSearchResult>) : RemoteMessage
    data class Host(val os: String?) : RemoteMessage
    data class Paired(val name: String?) : RemoteMessage
    data object Denied : RemoteMessage
    data object Revoked : RemoteMessage
}

object RemoteProtocol {
    private val ROOM_REGEX = Regex("^[0-9a-f]{32}$")
    private val VIDEO_ID_REGEX = Regex("^[\\w-]{11}$")
    private val TRACK_COMMAND_TYPES = setOf("playTrack", "playNextTrack", "queueTrack")
    private const val MAX_SEARCH_QUERY_LEN = 120

    sealed interface Incoming {
        data class Host(val online: Boolean) : Incoming
        data class Sealed(val blob: String) : Incoming
    }

    fun parseLink(text: String): PairLink? {
        return try {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return null
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase() ?: return null
            if (scheme != "https" && scheme != "http") return null
            val authority = uri.authority?.takeIf { it.isNotEmpty() } ?: return null
            val fragment = uri.rawFragment?.takeIf { it.isNotEmpty() } ?: return null

            val params = HashMap<String, String>()
            for (pair in fragment.split('&')) {
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                val key = URLDecoder.decode(pair.substring(0, eq), "UTF-8")
                val value = URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
                params[key] = value
            }

            val room = params["r"] ?: return null
            if (!ROOM_REGEX.matches(room)) return null

            val encodedSecret = params["p"] ?: return null
            val pairSecret = RemoteCrypto.unb64(encodedSecret)
            if (pairSecret.size != 32) return null

            val os = params["o"]?.takeIf { it.isNotEmpty() }
            PairLink(
                relayOrigin = "$scheme://$authority",
                room = room,
                pairSecret = pairSecret,
                os = os,
            )
        } catch (_: Exception) {
            null
        }
    }

    fun socketUrl(relayOrigin: String, room: String, peer: String): String {
        val base = relayOrigin.trimEnd('/')
        val wsOrigin = when {
            base.startsWith("https://", ignoreCase = true) -> "wss://" + base.substring(8)
            base.startsWith("http://", ignoreCase = true) -> "ws://" + base.substring(7)
            else -> base
        }
        return "$wsOrigin/room/$room?role=client&peer=$peer"
    }

    fun newPeerId(): String =
        RemoteCrypto.randomBytes(16).joinToString("") { "%02x".format(it) }

    fun nextSeq(prev: Long, nowMillis: Long): Long =
        maxOf(prev + 1L, nowMillis * 1000L)

    fun pairFrame(pairSecret: ByteArray, peer: String, name: String, deviceSecret: ByteArray): String {
        val pairKey = RemoteCrypto.key(pairSecret, RemoteCrypto.PAIR_INFO)
        val payload = buildJsonObject {
            put("name", name)
            put("secret", RemoteCrypto.b64(deviceSecret))
        }.toString()
        val sealed = RemoteCrypto.seal(pairKey, "$peer|pair", payload)
        return buildJsonObject {
            put("pair", sealed)
        }.toString()
    }

    fun messageFrame(deviceKey: ByteArray, peer: String, json: JsonObject): String {
        require("seq" in json) { "Message must contain seq" }
        val sealed = RemoteCrypto.seal(deviceKey, "$peer|up", json.toString())
        return buildJsonObject {
            put("m", sealed)
        }.toString()
    }

    fun hello(seq: Long): JsonObject = buildJsonObject {
        put("type", "hello")
        put("seq", seq)
    }

    fun action(seq: Long, action: String, position: Double? = null): JsonObject = buildJsonObject {
        put("type", "cmd")
        put("seq", seq)
        put("cmd", buildJsonObject {
            put("action", action)
            if (position != null) {
                put("position", position)
            }
        })
    }

    fun command(seq: Long, cmd: JsonObject): JsonObject = buildJsonObject {
        put("type", "cmd")
        put("seq", seq)
        put("cmd", cmd)
    }

    fun search(seq: Long, id: Int, query: String): JsonObject = buildJsonObject {
        put("type", "search")
        put("seq", seq)
        put("id", id)
        put("q", query.trim().take(MAX_SEARCH_QUERY_LEN))
    }

    fun trackCommand(
        seq: Long,
        type: String,
        videoId: String,
        title: String,
        artist: String,
        thumbnailUrl: String?,
    ): JsonObject {
        require(type in TRACK_COMMAND_TYPES) { "Unsupported track command type: $type" }
        require(VIDEO_ID_REGEX.matches(videoId)) { "Invalid videoId" }
        return buildJsonObject {
            put("type", "cmd")
            put("seq", seq)
            put("cmd", buildJsonObject {
                put("type", type)
                put("track", buildJsonObject {
                    put("videoId", videoId)
                    put("title", title)
                    put("artist", artist)
                    if (thumbnailUrl != null) {
                        put("thumbnailUrl", thumbnailUrl)
                    }
                })
            })
        }
    }

    fun parseFrame(text: String): Incoming? {
        return try {
            val obj = Json.parseToJsonElement(text) as? JsonObject ?: return null
            when (obj.stringOrNull("host")) {
                "online" -> return Incoming.Host(online = true)
                "offline" -> return Incoming.Host(online = false)
            }
            val sealed = obj.stringOrNull("m")
            if (sealed != null) Incoming.Sealed(sealed) else null
        } catch (_: Exception) {
            null
        }
    }

    fun parseMessage(json: String): RemoteMessage? {
        return try {
            val obj = Json.parseToJsonElement(json) as? JsonObject ?: return null
            when (obj.stringOrNull("type")) {
                "nowPlaying" -> parseNowPlaying(obj)
                "state" -> parseState(obj)
                "search" -> parseSearch(obj)
                "host" -> RemoteMessage.Host(obj.stringOrNull("os"))
                "paired" -> RemoteMessage.Paired(obj.stringOrNull("name"))
                "denied" -> RemoteMessage.Denied
                "revoked" -> RemoteMessage.Revoked
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun livePosition(np: RemoteNowPlaying, receivedAtMs: Long, nowMs: Long): Double {
        if (!np.isPlaying) return np.position
        val elapsedMs = np.ageMs + maxOf(0L, nowMs - receivedAtMs)
        val t = np.position + (elapsedMs / 1000.0) * np.rate
        return if (np.duration > 0.0) minOf(np.duration, t) else t
    }

    private fun parseNowPlaying(obj: JsonObject): RemoteMessage.NowPlaying? {
        val dataEl = obj["data"]
        if (dataEl == null || dataEl is JsonNull) {
            return RemoteMessage.NowPlaying(null)
        }
        val data = dataEl as? JsonObject ?: return null
        val title = data.stringOrNull("title") ?: return null
        val artist = data.stringOrNull("artist") ?: return null
        return RemoteMessage.NowPlaying(
            RemoteNowPlaying(
                title = title,
                artist = artist,
                album = data.stringOrNull("album"),
                duration = data.doubleOrNull("duration") ?: 0.0,
                position = data.doubleOrNull("position") ?: 0.0,
                isPlaying = data.booleanOrNull("isPlaying") ?: false,
                rate = data.doubleOrNull("rate") ?: 1.0,
                artworkUrl = data.stringOrNull("artworkUrl"),
                videoId = data.stringOrNull("videoId"),
                ageMs = data.longOrNull("ageMs") ?: 0L,
            ),
        )
    }

    private fun parseState(obj: JsonObject): RemoteMessage.State? {
        val data = obj["data"] as? JsonObject ?: return null
        val upcomingArr = data["upcoming"] as? JsonArray
        val upcoming = upcomingArr?.mapNotNull { el ->
            val item = el as? JsonObject ?: return@mapNotNull null
            val videoId = item.stringOrNull("videoId") ?: return@mapNotNull null
            val title = item.stringOrNull("title") ?: return@mapNotNull null
            val artist = item.stringOrNull("artist") ?: return@mapNotNull null
            RemoteQueueItem(
                videoId = videoId,
                title = title,
                artist = artist,
                thumb = item.stringOrNull("thumb"),
            )
        } ?: emptyList()

        return RemoteMessage.State(
            RemoteState(
                upcoming = upcoming,
                shuffle = data.booleanOrNull("shuffle") ?: false,
                repeat = data.stringOrNull("repeat") ?: "off",
                volume = data.intOrNull("volume") ?: 100,
                muted = data.booleanOrNull("muted") ?: false,
                liked = data.booleanOrNull("liked"),
                total = data.intOrNull("total") ?: upcoming.size,
            ),
        )
    }

    private fun parseSearch(obj: JsonObject): RemoteMessage.Search? {
        val id = obj.intOrNull("id") ?: return null
        val resultsArr = obj["results"] as? JsonArray ?: return null
        val results = resultsArr.mapNotNull { el ->
            val item = el as? JsonObject ?: return@mapNotNull null
            val videoId = item.stringOrNull("videoId") ?: return@mapNotNull null
            val title = item.stringOrNull("title") ?: return@mapNotNull null
            val artist = item.stringOrNull("artist") ?: return@mapNotNull null
            RemoteSearchResult(
                videoId = videoId,
                title = title,
                artist = artist,
                thumbnailUrl = item.stringOrNull("thumbnailUrl"),
                duration = item.doubleOrNull("duration"),
            )
        }
        return RemoteMessage.Search(id = id, results = results)
    }

    private fun JsonObject.primitiveOrNull(key: String): JsonPrimitive? =
        (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }

    private fun JsonObject.stringOrNull(key: String): String? =
        primitiveOrNull(key)?.takeIf { it.isString }?.content

    private fun JsonObject.booleanOrNull(key: String): Boolean? =
        primitiveOrNull(key)?.booleanOrNull

    private fun JsonObject.intOrNull(key: String): Int? =
        primitiveOrNull(key)?.intOrNull

    private fun JsonObject.longOrNull(key: String): Long? =
        primitiveOrNull(key)?.longOrNull

    private fun JsonObject.doubleOrNull(key: String): Double? =
        primitiveOrNull(key)?.doubleOrNull
}
