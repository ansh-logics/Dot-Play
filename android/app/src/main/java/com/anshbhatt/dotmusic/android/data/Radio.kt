package com.anshbhatt.dotmusic.android.data

import com.anshbhatt.dotmusic.android.local.PhoneId
import com.anshbhatt.dotmusic.android.local.PhoneStore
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
import kotlinx.serialization.json.putJsonObject

data class RadioPage(
    val songs: List<Song>,
    val continuation: String?,
)

object Radio {

    private const val ORIGIN = "https://music.youtube.com"
    private const val NEXT_URL = "$ORIGIN/youtubei/v1/next"
    private const val CLIENT_VERSION = "1.20240101.01.00"

    private val EMPTY_PAGE = RadioPage(emptyList(), null)
    private val ARTIST_SEPARATOR = Regex("""(?i)\s*(?:&|,|;|•|\||feat\.?|ft\.?|with)\s*""")
    private val TOPIC_SUFFIX = Regex("""(?i)\s*-\s*topic\s*$""")
    private val NON_KEY_CHAR = Regex("""[^a-z0-9]""")

    fun cleanTitle(title: String): String {
        val cut = title.indexOfFirst { it == '(' || it == '[' }
        return (if (cut >= 0) title.substring(0, cut) else title).trim()
    }

    fun primaryArtist(artist: String): String {
        val trimmed = artist.trim()
        if (trimmed.isEmpty()) return ""
        val withoutTopic = trimmed.replace(TOPIC_SUFFIX, "").trim()
        if (withoutTopic.isEmpty()) return ""
        val match = ARTIST_SEPARATOR.find(withoutTopic)
        val primary = if (match != null) {
            withoutTopic.substring(0, match.range.first).trim()
        } else {
            withoutTopic
        }
        return primary.ifEmpty { withoutTopic }
    }

    fun songKey(title: String, artist: String): String {
        val titleKey = cleanTitle(title).lowercase().replace(NON_KEY_CHAR, "")
        val artistKey = primaryArtist(artist).lowercase().replace(NON_KEY_CHAR, "")
        return "$titleKey|$artistKey"
    }

    fun parseNext(json: String): RadioPage {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return EMPTY_PAGE
        val panel = root.at(
            "contents",
            "singleColumnMusicWatchNextResultsRenderer",
            "tabbedRenderer",
            "watchNextTabbedResultsRenderer",
            "tabs",
            0,
            "tabRenderer",
            "content",
            "musicQueueRenderer",
            "content",
            "playlistPanelRenderer",
        )
        return parsePanel(panel)
    }

    fun parseContinuation(json: String): RadioPage {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return EMPTY_PAGE
        val panel = root.at("continuationContents", "playlistPanelContinuation")
        return parsePanel(panel)
    }

    fun pick(
        candidates: List<Song>,
        excludeIds: Set<String>,
        excludeKeys: Set<String>,
        limit: Int,
    ): List<Song> {
        if (limit <= 0) return emptyList()
        val picked = mutableListOf<Song>()
        val pickedIds = mutableSetOf<String>()
        val pickedKeys = mutableSetOf<String>()
        for (candidate in candidates) {
            if (picked.size >= limit) break
            if (candidate.videoId.isBlank()) continue
            if (candidate.videoId in excludeIds || candidate.videoId in pickedIds) continue
            val key = songKey(candidate.title, candidate.artist)
            if (key in excludeKeys || key in pickedKeys) continue
            pickedIds += candidate.videoId
            pickedKeys += key
            picked += candidate
        }
        return picked
    }

    suspend fun related(
        seed: Song,
        heard: List<Song>,
        cookie: String?,
        authUser: String?,
        limit: Int = 10,
    ): List<Song> = withContext(Dispatchers.Default) {
        val max = limit.coerceIn(1, 20)
        // After a song from this phone come others from this phone: YouTube doesn't know it, and there may be no internet.
        if (PhoneId.isSong(seed.videoId)) return@withContext PhoneStore.library().more(seed, heard.mapTo(HashSet()) { it.videoId }, max)
        val excludeIds = buildSet {
            add(seed.videoId)
            heard.forEach { add(it.videoId) }
        }
        val excludeKeys = buildSet {
            add(songKey(seed.title, seed.artist))
            heard.forEach { add(songKey(it.title, it.artist)) }
        }

        val page = try {
            val body = buildJsonObject {
                put("context", buildContext())
                put("videoId", seed.videoId)
                put("playlistId", "RDAMVM" + seed.videoId)
                put("isAudioOnly", true)
            }.toString()
            val response = withContext(Dispatchers.IO) {
                HomeFeed.call(NEXT_URL, HomeFeed.ytmHeaders(cookie, authUser), body)
            }
            parseNext(response)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return@withContext emptyList()
        }

        val picked = mutableListOf<Song>()
        picked += pick(page.songs, excludeIds, excludeKeys, max)

        val threshold = minOf(3, max)
        val token = page.continuation
        if (picked.size < threshold && !token.isNullOrBlank()) {
            try {
                val body = buildJsonObject {
                    put("context", buildContext())
                    put("continuation", token)
                }.toString()
                val response = withContext(Dispatchers.IO) {
                    HomeFeed.call(NEXT_URL, HomeFeed.ytmHeaders(cookie, authUser), body)
                }
                val more = parseContinuation(response)
                picked += pick(
                    more.songs,
                    excludeIds + picked.map { it.videoId },
                    excludeKeys + picked.map { songKey(it.title, it.artist) },
                    max - picked.size,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                return@withContext picked
            }
        }

        picked
    }

    private fun buildContext(): JsonObject = buildJsonObject {
        putJsonObject("client") {
            put("clientName", "WEB_REMIX")
            put("clientVersion", CLIENT_VERSION)
        }
    }

    private fun parsePanel(panel: JsonElement?): RadioPage {
        if (panel == null) return EMPTY_PAGE
        val songs = (panel.at("contents") as? JsonArray)
            ?.mapNotNull { entry -> parseItem(entry.at("playlistPanelVideoRenderer")) }
            .orEmpty()
        val continuation = panel.at("continuations", 0, "nextRadioContinuationData", "continuation")
            .str()
            ?.takeIf { it.isNotBlank() }
        return RadioPage(songs, continuation)
    }

    private fun parseItem(renderer: JsonElement?): Song? {
        if (renderer == null) return null
        val videoId = renderer.at("videoId").str()?.takeIf { it.isNotBlank() } ?: return null
        val title = renderer.at("title", "runs", 0, "text").str()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: "Unknown Title"
        val byline = (
            renderer.at("longBylineText", "runs")
                ?: renderer.at("shortBylineText", "runs")
            ) as? JsonArray
        val artist = parseArtist(byline)
        val durationSec = parseDuration(renderer.at("lengthText", "runs", 0, "text").str())
        val rawThumb = (renderer.at("thumbnail", "thumbnails") as? JsonArray)
            ?.lastOrNull()
            ?.at("url")
            .str()
            ?.takeIf { it.isNotBlank() }
        val thumbnail = HomeFeed.upscaleThumbnail(rawThumb, videoId)

        return Song(
            videoId = videoId,
            url = "$ORIGIN/watch?v=$videoId",
            title = title,
            artist = artist,
            durationSec = durationSec,
            thumbnail = thumbnail,
        )
    }

    private fun parseArtist(runs: JsonArray?): String {
        if (runs == null) return ""
        val parts = mutableListOf<String>()
        for (run in runs) {
            val text = run.at("text").str()?.trim() ?: continue
            if (text == "•") break
            if (text.isNotEmpty()) parts += text
        }
        return parts.joinToString(" ").trim()
    }

    private fun parseDuration(text: String?): Long {
        val value = text?.trim()?.takeIf { it.isNotEmpty() } ?: return 0L
        val parts = value.split(':')
        if (parts.size !in 2..3) return 0L
        var total = 0L
        for (part in parts) {
            val unit = part.trim().toLongOrNull() ?: return 0L
            total = total * 60 + unit
        }
        return total
    }

    private fun JsonElement?.at(vararg path: Any): JsonElement? {
        var cur = this
        for (key in path) {
            cur = when (key) {
                is String -> (cur as? JsonObject)?.get(key)
                is Int -> (cur as? JsonArray)?.getOrNull(key)
                else -> null
            }
            if (cur == null) return null
        }
        return cur
    }

    private fun JsonElement?.str(): String? =
        (this as? JsonPrimitive)?.contentOrNull
}
