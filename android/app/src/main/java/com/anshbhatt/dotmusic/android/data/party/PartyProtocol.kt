package com.anshbhatt.dotmusic.android.data.party

import java.security.SecureRandom
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

object PartyProtocol {
    const val RELAY = "https://dot-music-remote.anshbhatt140.workers.dev"

    val TERMINAL_ERRORS: Set<String> = setOf(
        "full",
        "badSecret",
        "kicked",
        "noRoom",
        "locked",
        "badName",
    )

    private const val NAME_MAX_CODE_POINTS = 32
    private val HEX_CHARS = "0123456789abcdef".toCharArray()
    private val BARE_ROOM_ID_REGEX = Regex("^[a-f0-9]{32}$")
    private val INVITE_PATH_REGEX = Regex("/party/([a-f0-9]{32})(?:[/?#]|$)")
    private val secureRandom = SecureRandom()

    fun randomHex(bytes: Int): String {
        val buf = ByteArray(bytes)
        secureRandom.nextBytes(buf)
        val out = CharArray(bytes * 2)
        for (i in buf.indices) {
            val v = buf[i].toInt() and 0xFF
            out[i * 2] = HEX_CHARS[v ushr 4]
            out[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return String(out)
    }

    fun newRoomId(): String = randomHex(16)

    fun newMemberId(): String = randomHex(8)

    fun newSecret(): String = randomHex(32)

    fun socketUrl(roomId: String, relay: String = RELAY): String {
        val base = relay.trimEnd('/')
        val wsBase = when {
            base.startsWith("https://") -> "wss://" + base.removePrefix("https://")
            base.startsWith("http://") -> "ws://" + base.removePrefix("http://")
            else -> base
        }
        return "$wsBase/party/$roomId"
    }

    fun inviteUrl(roomId: String, relay: String = RELAY): String {
        val base = relay.trimEnd('/')
        return "$base/party/$roomId"
    }

    fun parseInvite(text: String): String? {
        val s = text.trim().lowercase()
        if (BARE_ROOM_ID_REGEX.matches(s)) {
            return s
        }
        return INVITE_PATH_REGEX.find(s)?.groupValues?.get(1)
    }

    fun join(memberId: String, secret: String, name: String, create: Boolean): String {
        val trimmed = name.trim()
        val capped = if (trimmed.codePointCount(0, trimmed.length) > NAME_MAX_CODE_POINTS) {
            val endIndex = trimmed.offsetByCodePoints(0, NAME_MAX_CODE_POINTS)
            trimmed.substring(0, endIndex).trim()
        } else {
            trimmed
        }
        return buildJsonObject {
            put("t", "join")
            put("memberId", memberId)
            put("secret", secret)
            put("name", capped)
            put("create", create)
        }.toString()
    }

    fun ping(localMs: Double): String = buildJsonObject {
        put("t", "ping")
        put("c", localMs)
    }.toString()

    fun play(position: Double, at: Long): String = buildJsonObject {
        put("t", "play")
        put("position", position)
        put("at", at)
    }.toString()

    fun pause(position: Double): String = buildJsonObject {
        put("t", "pause")
        put("position", position)
    }.toString()

    fun seek(position: Double, at: Long): String = buildJsonObject {
        put("t", "seek")
        put("position", position)
        put("at", at)
    }.toString()

    fun setTrack(track: Track, position: Double? = null, paused: Boolean? = null): String = buildJsonObject {
        put("t", "setTrack")
        put("track", trackJson(track))
        if (position != null) put("position", position)
        if (paused != null) put("paused", paused)
    }.toString()

    fun queueAdd(tracks: List<Track>, next: Boolean = false): String = buildJsonObject {
        put("t", "queueAdd")
        put("tracks", buildJsonArray { tracks.forEach { add(trackJson(it)) } })
        put("next", next)
    }.toString()

    fun queueRemove(entryId: String): String = buildJsonObject {
        put("t", "queueRemove")
        put("entryId", entryId)
    }.toString()

    fun queueClear(): String = buildJsonObject {
        put("t", "queueClear")
    }.toString()

    fun queueMove(entryId: String, toIndex: Int): String = buildJsonObject {
        put("t", "queueMove")
        put("entryId", entryId)
        put("toIndex", toIndex)
    }.toString()

    fun next(): String = buildJsonObject {
        put("t", "next")
    }.toString()

    fun previous(): String = buildJsonObject {
        put("t", "previous")
    }.toString()

    fun playEntry(entryId: String): String = buildJsonObject {
        put("t", "playEntry")
        put("entryId", entryId)
    }.toString()

    fun ended(entryId: String): String = buildJsonObject {
        put("t", "ended")
        put("entryId", entryId)
    }.toString()

    fun grant(memberId: String): String = buildJsonObject {
        put("t", "grant")
        put("memberId", memberId)
    }.toString()

    fun revoke(memberId: String): String = buildJsonObject {
        put("t", "revoke")
        put("memberId", memberId)
    }.toString()

    fun kick(memberId: String): String = buildJsonObject {
        put("t", "kick")
        put("memberId", memberId)
    }.toString()

    fun lock(): String = buildJsonObject {
        put("t", "lock")
    }.toString()

    fun unlock(): String = buildJsonObject {
        put("t", "unlock")
    }.toString()

    fun leave(): String = buildJsonObject {
        put("t", "leave")
    }.toString()

    fun parse(text: String): ServerMessage? {
        if (text == "pong" || text.isBlank()) return null
        return try {
            val root = Json.parseToJsonElement(text).jsonObject
            when (root.stringOrNull("t")) {
                "welcome" -> {
                    val you = root.stringOrNull("you") ?: return null
                    val state = root["state"]?.jsonObject?.let(::parsePublicState) ?: return null
                    val serverTime = root.longOrNull("serverTime") ?: return null
                    ServerMessage.Welcome(you = you, state = state, serverTime = serverTime)
                }

                "update" -> {
                    val seq = root.longOrNull("seq") ?: return null
                    val by = root.optionalString("by")
                    val kind = root.stringOrNull("kind") ?: return null
                    val state = root["state"]?.jsonObject?.let(::parsePublicState) ?: return null
                    ServerMessage.Update(seq = seq, by = by, kind = kind, state = state)
                }

                "pong" -> {
                    val c = root.doubleOrNull("c") ?: return null
                    val s = root.longOrNull("s") ?: return null
                    ServerMessage.Pong(c = c, s = s)
                }

                "error" -> {
                    val code = root.stringOrNull("code") ?: return null
                    ServerMessage.Error(code = code)
                }

                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun isTerminalClose(code: Int): Boolean = code == 4000 || code == 4001 || code == 4002

    private fun trackJson(track: Track): JsonObject = buildJsonObject {
        put("videoId", track.videoId)
        put("title", track.title)
        put("artist", track.artist)
        put("thumb", track.thumb)
        put("duration", track.duration)
    }

    private fun parsePublicState(obj: JsonObject): PublicState? {
        val membersObj = obj["members"]?.jsonObject ?: return null
        val members = parseMembers(membersObj) ?: return null
        val queueArr = obj["queue"]?.jsonArray ?: return null
        val queue = parseQueue(queueArr) ?: return null
        val current = obj.intOrNull("current") ?: return null
        val anchorElem = obj["anchor"]
        val anchor = if (anchorElem == null || anchorElem is JsonNull) {
            null
        } else {
            parseAnchor(anchorElem.jsonObject) ?: return null
        }
        val seq = obj.longOrNull("seq") ?: return null
        val locked = obj.booleanOrNull("locked") ?: return null
        return PublicState(
            members = members,
            queue = queue,
            current = current,
            anchor = anchor,
            seq = seq,
            locked = locked,
        )
    }

    private fun parseMembers(obj: JsonObject): Map<String, Member>? {
        val out = LinkedHashMap<String, Member>(obj.size)
        for ((key, value) in obj) {
            val member = parseMember(value.jsonObject) ?: return null
            out[key] = member
        }
        return out
    }

    private fun parseMember(obj: JsonObject): Member? {
        val id = obj.stringOrNull("id") ?: return null
        val name = obj.stringOrNull("name") ?: return null
        val role = when (obj.stringOrNull("role")) {
            "host" -> Role.HOST
            "controller" -> Role.CONTROLLER
            "listener" -> Role.LISTENER
            else -> return null
        }
        val joinedAt = obj.longOrNull("joinedAt") ?: return null
        val controlSince = obj.optionalLong("controlSince")
        val online = obj.booleanOrNull("online") ?: return null
        return Member(
            id = id,
            name = name,
            role = role,
            joinedAt = joinedAt,
            controlSince = controlSince,
            online = online,
        )
    }

    private fun parseQueue(arr: JsonArray): List<QueueEntry>? {
        val out = ArrayList<QueueEntry>(arr.size)
        for (elem in arr) {
            val entry = parseQueueEntry(elem.jsonObject) ?: return null
            out.add(entry)
        }
        return out
    }

    private fun parseQueueEntry(obj: JsonObject): QueueEntry? {
        val entryId = obj.stringOrNull("entryId") ?: return null
        val videoId = obj.stringOrNull("videoId") ?: return null
        val title = obj.stringOrNull("title") ?: return null
        val artist = obj.stringOrNull("artist") ?: return null
        val thumb = obj.stringOrNull("thumb") ?: return null
        val duration = obj.doubleOrNull("duration") ?: return null
        val addedBy = obj.optionalString("addedBy")
        return QueueEntry(
            entryId = entryId,
            track = Track(
                videoId = videoId,
                title = title,
                artist = artist,
                thumb = thumb,
                duration = duration,
            ),
            addedBy = addedBy,
        )
    }

    private fun parseAnchor(obj: JsonObject): Anchor? {
        val entryId = obj.stringOrNull("entryId") ?: return null
        val playing = obj.booleanOrNull("playing") ?: return null
        val position = obj.doubleOrNull("position") ?: return null
        val at = obj.longOrNull("at") ?: return null
        return Anchor(
            entryId = entryId,
            playing = playing,
            position = position,
            at = at,
        )
    }

    private fun JsonObject.stringOrNull(key: String): String? {
        val elem = this[key] ?: return null
        if (elem is JsonNull) return null
        val prim = elem.jsonPrimitive
        return if (prim.isString) prim.contentOrNull else null
    }

    private fun JsonObject.optionalString(key: String): String? {
        val elem = this[key] ?: return null
        if (elem is JsonNull) return null
        val prim = elem.jsonPrimitive
        return if (prim.isString) prim.contentOrNull else null
    }

    private fun JsonObject.longOrNull(key: String): Long? {
        val elem = this[key] ?: return null
        if (elem is JsonNull) return null
        return elem.jsonPrimitive.longOrNull
    }

    private fun JsonObject.optionalLong(key: String): Long? {
        val elem = this[key] ?: return null
        if (elem is JsonNull) return null
        return elem.jsonPrimitive.longOrNull
    }

    private fun JsonObject.intOrNull(key: String): Int? {
        val elem = this[key] ?: return null
        if (elem is JsonNull) return null
        return elem.jsonPrimitive.intOrNull
    }

    private fun JsonObject.doubleOrNull(key: String): Double? {
        val elem = this[key] ?: return null
        if (elem is JsonNull) return null
        return elem.jsonPrimitive.doubleOrNull
    }

    private fun JsonObject.booleanOrNull(key: String): Boolean? {
        val elem = this[key] ?: return null
        if (elem is JsonNull) return null
        return elem.jsonPrimitive.booleanOrNull
    }
}
