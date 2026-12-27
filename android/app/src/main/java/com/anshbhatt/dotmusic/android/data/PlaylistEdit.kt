package com.anshbhatt.dotmusic.android.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

enum class Privacy { PRIVATE, UNLISTED, PUBLIC }

data class PlaylistOption(
    val id: String,
    val title: String,
    val contains: Boolean,
    val privacy: Privacy?,
)

object PlaylistEdit {

    private val SET_VIDEO_ID_REGEX = Regex("""^[A-Za-z0-9_-]+$""")

    fun normalize(id: String): String =
        id.trim().removePrefix("VL")

    fun isEditable(id: String): Boolean {
        val clean = normalize(id)
        if (clean.isEmpty() || clean == "LM" || clean == "SE" || clean.startsWith("mood:")) {
            return false
        }
        return !(
            clean.startsWith("MPRE") ||
                clean.startsWith("OLAK") ||
                clean.startsWith("RD") ||
                clean.startsWith("FEmusic_") ||
                clean.startsWith("UC")
            )
    }

    fun owns(id: String, own: List<PlaylistOption>): Boolean {
        val target = normalize(id)
        if (target.isEmpty()) return false
        return own.any { normalize(it.id) == target }
    }

    fun editActions(name: String?, description: String?, privacy: Privacy?): JsonArray {
        val actions = mutableListOf<JsonObject>()
        if (name != null) {
            val trimmed = name.trim()
            if (trimmed.isEmpty()) {
                throw IllegalArgumentException("Give the playlist a name")
            }
            actions += buildJsonObject {
                put("action", "ACTION_SET_PLAYLIST_NAME")
                put("playlistName", trimmed)
            }
        }
        if (description != null) {
            actions += buildJsonObject {
                put("action", "ACTION_SET_PLAYLIST_DESCRIPTION")
                put("playlistDescription", description.trim())
            }
        }
        if (privacy != null) {
            actions += buildJsonObject {
                put("action", "ACTION_SET_PLAYLIST_PRIVACY")
                put("playlistPrivacy", privacy.name)
            }
        }
        if (actions.isEmpty()) {
            throw IllegalArgumentException("Nothing to change")
        }
        return JsonArray(actions)
    }

    fun moveAction(setVideoId: String, successor: String?): JsonObject {
        if (!SET_VIDEO_ID_REGEX.matches(setVideoId) ||
            (successor != null && !SET_VIDEO_ID_REGEX.matches(successor))
        ) {
            throw IllegalArgumentException("This song can't be moved")
        }
        if (successor == setVideoId) {
            throw IllegalArgumentException("Nothing to move")
        }
        return buildJsonObject {
            put("action", "ACTION_MOVE_VIDEO_BEFORE")
            put("setVideoId", setVideoId)
            if (successor != null) {
                put("movedSetVideoIdSuccessor", successor)
            }
        }
    }

    fun parseOptions(json: String): List<PlaylistOption> {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() as? JsonObject
        val contents = root?.get("contents") as? JsonArray
        val addToRenderer = (contents?.getOrNull(0) as? JsonObject)?.get("addToPlaylistRenderer") as? JsonObject
        val playlists = addToRenderer?.get("playlists") as? JsonArray
            ?: throw IllegalStateException("YouTube Music didn't send your playlists")

        return playlists.mapNotNull { entry ->
            val renderer = (entry as? JsonObject)?.get("playlistAddToOptionRenderer") as? JsonObject
                ?: return@mapNotNull null
            val playlistId = (renderer["playlistId"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val title = textOf(renderer["title"] as? JsonObject) ?: "Untitled playlist"
            val contains = (renderer["containsSelectedVideos"] as? JsonPrimitive)?.contentOrNull == "ALL"
            val privacy = (renderer["privacy"] as? JsonPrimitive)?.contentOrNull?.let { raw ->
                Privacy.entries.firstOrNull { it.name == raw }
            }
            PlaylistOption(
                id = playlistId,
                title = title,
                contains = contains,
                privacy = privacy,
            )
        }
    }

    fun checkStatus(json: String) {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() as? JsonObject ?: return
        val status = (root["status"] as? JsonPrimitive)?.contentOrNull ?: return
        if (status != "STATUS_SUCCEEDED") {
            throw IllegalStateException("YouTube Music couldn't change the playlist ($status)")
        }
    }

    suspend fun playlistsFor(
        videoId: String,
        cookie: String?,
        authUser: String?,
    ): List<PlaylistOption> = withContext(Dispatchers.Default) {
        requireCookie(cookie)
        val body = buildJsonObject {
            putJsonArray("videoIds") { add(JsonPrimitive(videoId)) }
            put("excludeWatchLater", true)
        }
        val response = Ytm.post("playlist/get_add_to_playlist", body, cookie = cookie, authUser = authUser)
        parseOptions(response)
    }

    suspend fun setSong(
        playlistId: String,
        videoId: String,
        add: Boolean,
        cookie: String?,
        authUser: String?,
    ) {
        requireCookie(cookie)
        val id = normalize(playlistId)
        val action = buildJsonObject {
            if (add) {
                put("action", "ACTION_ADD_VIDEO")
                put("addedVideoId", videoId)
            } else {
                put("action", "ACTION_REMOVE_VIDEO_BY_VIDEO_ID")
                put("removedVideoId", videoId)
            }
        }
        val body = buildJsonObject {
            put("playlistId", id)
            putJsonArray("actions") { add(action) }
        }
        val response = Ytm.post("browse/edit_playlist", body, cookie = cookie, authUser = authUser)
        checkStatus(response)
    }

    suspend fun create(
        title: String,
        privacy: Privacy,
        videoIds: List<String>,
        cookie: String?,
        authUser: String?,
    ): String {
        requireCookie(cookie)
        val trimmed = title.trim()
        if (trimmed.isEmpty()) {
            throw IllegalArgumentException("Give the playlist a name")
        }
        val body = buildJsonObject {
            put("title", trimmed)
            put("description", "")
            put("privacyStatus", privacy.name)
            if (videoIds.isNotEmpty()) {
                putJsonArray("videoIds") {
                    for (videoId in videoIds) {
                        add(JsonPrimitive(videoId))
                    }
                }
            }
        }
        val response = Ytm.post("playlist/create", body, cookie = cookie, authUser = authUser)
        val root = runCatching { Json.parseToJsonElement(response) }.getOrNull() as? JsonObject
        return (root?.get("playlistId") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("YouTube Music didn't create the playlist")
    }

    suspend fun edit(
        playlistId: String,
        name: String?,
        description: String?,
        privacy: Privacy?,
        cookie: String?,
        authUser: String?,
    ) {
        requireCookie(cookie)
        val id = normalize(playlistId)
        val actions = editActions(name, description, privacy)
        val body = buildJsonObject {
            put("playlistId", id)
            put("actions", actions)
        }
        val response = Ytm.post("browse/edit_playlist", body, cookie = cookie, authUser = authUser)
        checkStatus(response)
    }

    suspend fun move(
        playlistId: String,
        setVideoId: String,
        successor: String?,
        cookie: String?,
        authUser: String?,
    ) {
        requireCookie(cookie)
        val id = normalize(playlistId)
        val action = moveAction(setVideoId, successor)
        val body = buildJsonObject {
            put("playlistId", id)
            putJsonArray("actions") { add(action) }
        }
        val response = Ytm.post("browse/edit_playlist", body, cookie = cookie, authUser = authUser)
        checkStatus(response)
    }

    suspend fun delete(
        playlistId: String,
        cookie: String?,
        authUser: String?,
    ) {
        requireCookie(cookie)
        val id = normalize(playlistId)
        val body = buildJsonObject {
            put("playlistId", id)
        }
        Ytm.post("playlist/delete", body, cookie = cookie, authUser = authUser)
    }

    suspend fun save(
        saveId: String,
        save: Boolean,
        cookie: String?,
        authUser: String?,
    ) {
        requireCookie(cookie)
        val id = normalize(saveId)
        val endpoint = if (save) "like/like" else "like/removelike"
        val body = buildJsonObject {
            putJsonObject("target") {
                put("playlistId", id)
            }
        }
        Ytm.post(endpoint, body, cookie = cookie, authUser = authUser)
    }

    suspend fun subscribe(
        channelId: String,
        subscribe: Boolean,
        cookie: String?,
        authUser: String?,
    ) {
        requireCookie(cookie)
        val id = channelId.trim()
        if (!id.startsWith("UC")) {
            throw IllegalArgumentException("Not an artist channel")
        }
        val endpoint = if (subscribe) "subscription/subscribe" else "subscription/unsubscribe"
        val body = buildJsonObject {
            put("channelIds", buildJsonArray { add(JsonPrimitive(id)) })
        }
        Ytm.post(endpoint, body, cookie = cookie, authUser = authUser)
    }

    private fun requireCookie(cookie: String?) {
        if (cookie.isNullOrBlank()) {
            throw IllegalStateException("Sign in to edit playlists")
        }
    }

    private fun textOf(obj: JsonObject?): String? {
        if (obj == null) return null
        val simple = (obj["simpleText"] as? JsonPrimitive)?.contentOrNull
        if (!simple.isNullOrEmpty()) return simple
        val runs = obj["runs"] as? JsonArray ?: return null
        val joined = buildString {
            for (run in runs) {
                val text = ((run as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull
                if (text != null) append(text)
            }
        }
        return joined.takeIf { it.isNotEmpty() }
    }
}
