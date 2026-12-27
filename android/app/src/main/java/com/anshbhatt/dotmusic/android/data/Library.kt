package com.anshbhatt.dotmusic.android.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

enum class LibraryTab(val browseId: String?) {
    PLAYLISTS(null),
    SONGS("FEmusic_liked_videos"),
    ALBUMS("FEmusic_liked_albums"),
    ARTISTS("FEmusic_library_corpus_artists"),
}

object Library {

    private const val MAX_PAGES = 60
    private val BODY_KEYS = listOf("contents", "continuationContents", "onResponseReceivedActions")

    fun items(json: String): List<MusicItem> {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() as? JsonObject
            ?: return emptyList()
        val out = mutableListOf<MusicItem>()
        for (key in BODY_KEYS) {
            root[key]?.let { walkItems(it, out) }
        }
        return out
    }

    fun nextToken(json: String): String? {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() as? JsonObject
            ?: return null
        for (key in BODY_KEYS) {
            val found = root[key]?.let { walkToken(it) }
            if (found != null) return found
        }
        return null
    }

    fun playlistItems(json: String): List<MusicItem> =
        items(json).filter { it.kind == ItemKind.PLAYLIST || it.kind == ItemKind.ALBUM }

    suspend fun tab(tab: LibraryTab, cookie: String?, authUser: String?): List<MusicItem> = withContext(Dispatchers.Default) {
        if (cookie.isNullOrBlank()) {
            throw IllegalStateException("Sign in to see your library")
        }
        if (tab == LibraryTab.PLAYLISTS) {
            val liked = fetchPages("FEmusic_liked_playlists", cookie, authUser, ::playlistItems)
            if (liked.isNotEmpty()) return@withContext liked
            return@withContext fetchPages("FEmusic_library_landing", cookie, authUser, ::playlistItems)
        }
        val browseId = tab.browseId ?: return@withContext emptyList()
        fetchPages(browseId, cookie, authUser, ::items)
    }

    private suspend fun fetchPages(
        browseId: String,
        cookie: String,
        authUser: String?,
        extract: (String) -> List<MusicItem>,
    ): List<MusicItem> {
        val firstJson = Ytm.post(
            endpoint = "browse",
            body = buildJsonObject { put("browseId", browseId) },
            cookie = cookie,
            authUser = authUser,
        )
        val result = extract(firstJson).toMutableList()
        var next = nextToken(firstJson)

        for (page in 1 until MAX_PAGES) {
            val token = next ?: break
            val pageJson = try {
                Ytm.post(
                    endpoint = "browse",
                    body = buildJsonObject { put("continuation", token) },
                    query = mapOf("continuation" to token, "ctoken" to token),
                    cookie = cookie,
                    authUser = authUser,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                break
            }
            val more = extract(pageJson)
            if (more.isEmpty()) break
            result += more
            next = nextToken(pageJson)
        }
        return result
    }

    private fun walkItems(element: JsonElement, out: MutableList<MusicItem>) {
        when (element) {
            is JsonObject -> {
                if ("musicTwoRowItemRenderer" in element || "musicResponsiveListItemRenderer" in element) {
                    Ytm.parseItem(element)?.let { out += it }
                } else {
                    element.values.forEach { walkItems(it, out) }
                }
            }
            is JsonArray -> element.forEach { walkItems(it, out) }
            else -> Unit
        }
    }

    private fun walkToken(element: JsonElement): String? {
        return when (element) {
            is JsonObject -> {
                val direct = (element["nextContinuationData"] as? JsonObject)
                    ?.get("continuation")
                    .str()
                    ?.takeIf { it.isNotEmpty() }
                    ?: element["continuationItemRenderer"]
                        .at("continuationEndpoint", "continuationCommand", "token")
                        .str()
                        ?.takeIf { it.isNotEmpty() }
                if (direct != null) return direct
                for (value in element.values) {
                    walkToken(value)?.let { return it }
                }
                null
            }
            is JsonArray -> {
                for (value in element) {
                    walkToken(value)?.let { return it }
                }
                null
            }
            else -> null
        }
    }

    private fun JsonElement?.at(vararg path: String): JsonElement? {
        var cur = this
        for (key in path) {
            cur = (cur as? JsonObject)?.get(key) ?: return null
        }
        return cur
    }

    private fun JsonElement?.str(): String? =
        (this as? JsonPrimitive)?.contentOrNull
}
