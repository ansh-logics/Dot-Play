package com.anshbhatt.dotmusic.android.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

data class BlockedArtist(
    val name: String,
    val browseId: String = "",
)

/**
 * Artists the listener does not want auto-played or recommended. Kept locally in
 * SharedPreferences because YouTube Music has no equivalent setting.
 */
object BlockedArtists {

    private const val PREFS_NAME = "dot_blocked"
    private const val KEY_ARTISTS = "artists"
    private val NAME_SPLIT_REGEX = Regex("""(?i)\s*(?:,|&| feat\.? | ft\.? | x )\s*""")

    private var prefs: SharedPreferences? = null
    private val _list = MutableStateFlow<List<BlockedArtist>>(emptyList())
    val list: StateFlow<List<BlockedArtist>> = _list.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        _list.value = decode(sp.getString(KEY_ARTISTS, null))
    }

    fun add(artist: BlockedArtist) {
        val current = _list.value
        val next = block(current, artist)
        if (next !== current) {
            _list.value = next
            prefs?.edit()?.putString(KEY_ARTISTS, encode(next))?.apply()
        }
    }

    fun remove(artist: BlockedArtist) {
        val current = _list.value
        val next = unblock(current, artist)
        if (next !== current) {
            _list.value = next
            prefs?.edit()?.putString(KEY_ARTISTS, encode(next))?.apply()
        }
    }

    fun isBlocked(song: Song): Boolean = isSongBlocked(song, _list.value)

    fun namesInLine(line: String): List<String> {
        val credit = line.substringBefore(" • ")
        return credit.split(NAME_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    fun matches(entry: BlockedArtist, name: String, browseId: String?): Boolean =
        (entry.browseId.isNotEmpty() && entry.browseId == browseId) ||
            entry.name.trim().lowercase() == name.trim().lowercase()

    fun isSongBlocked(song: Song, list: List<BlockedArtist>): Boolean {
        if (list.isEmpty()) return false
        return namesInLine(song.artist).any { name ->
            list.any { entry -> matches(entry, name, null) }
        }
    }

    fun isItemBlocked(item: MusicItem, list: List<BlockedArtist>): Boolean {
        if (list.isEmpty()) return false
        return when (item.kind) {
            ItemKind.ARTIST -> list.any { entry -> matches(entry, item.title, item.id) }
            ItemKind.SONG -> item.song?.let { isSongBlocked(it, list) } ?: false
            ItemKind.ALBUM -> namesInLine(item.subtitle).any { name ->
                list.any { entry -> matches(entry, name, null) }
            }
            ItemKind.PLAYLIST -> false
        }
    }

    fun artistToBlock(song: Song): BlockedArtist? {
        val first = namesInLine(song.artist).firstOrNull() ?: return null
        return BlockedArtist(name = first, browseId = "")
    }

    fun block(list: List<BlockedArtist>, a: BlockedArtist): List<BlockedArtist> {
        val name = a.name.trim()
        if (name.isEmpty()) return list
        if (list.any { matches(it, name, a.browseId) }) return list
        return list + BlockedArtist(name = name, browseId = a.browseId)
    }

    fun unblock(list: List<BlockedArtist>, a: BlockedArtist): List<BlockedArtist> {
        val next = list.filterNot { matches(it, a.name, a.browseId) }
        return if (next.size == list.size) list else next
    }

    fun <T> without(
        items: List<T>,
        list: List<BlockedArtist>,
        blocked: (T, List<BlockedArtist>) -> Boolean,
    ): List<T> {
        if (list.isEmpty() || items.isEmpty()) return items
        val kept = items.filterNot { blocked(it, list) }
        return if (kept.size == items.size) items else kept
    }

    fun encode(list: List<BlockedArtist>): String = buildJsonArray {
        list.forEach { entry ->
            add(
                buildJsonObject {
                    put("name", entry.name)
                    put("browseId", entry.browseId)
                },
            )
        }
    }.toString()

    fun decode(json: String?): List<BlockedArtist> {
        val text = json?.trim().orEmpty()
        if (text.isEmpty()) return emptyList()
        val array = runCatching { Json.parseToJsonElement(text) as? JsonArray }.getOrNull() ?: return emptyList()
        return array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val name = (obj["name"] as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.contentOrNull
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            val browseId = (obj["browseId"] as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.contentOrNull
                .orEmpty()
            BlockedArtist(name = name, browseId = browseId)
        }
    }
}
