package com.anshbhatt.dotmusic.android.data

import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

enum class ItemKind { SONG, ALBUM, PLAYLIST, ARTIST }

data class MusicItem(
    val kind: ItemKind,
    val id: String,
    val title: String,
    val subtitle: String,
    val thumbnail: String,
    val song: Song? = null,
)

object Ytm {

    const val ORIGIN = "https://music.youtube.com"
    private const val CLIENT_VERSION = "1.20240101.01.00"

    private val DURATION_REGEX = Regex("""^\d+:\d{2}(:\d{2})?$""")
    private val YEAR_REGEX = Regex("""^\d{4}$""")
    private val PLAYLIST_PREFIX_REGEX = Regex("""^(?:Featured |Community )?Playlist\s*[•·]\s*""", RegexOption.IGNORE_CASE)
    private val ARTIST_PREFIX_REGEX = Regex("""^Artist\s*[•·]\s*""", RegexOption.IGNORE_CASE)
    private val SEPARATORS = setOf("•", "·", "|", "-")
    private val TYPE_BADGES = setOf(
        "song",
        "video",
        "track",
        "audio",
        "single",
        "ep",
        "album",
        "playlist",
        "featured playlist",
        "community playlist",
    )

    fun context(): JsonObject = buildJsonObject {
        putJsonObject("client") {
            put("clientName", "WEB_REMIX")
            put("clientVersion", CLIENT_VERSION)
        }
    }

    suspend fun post(
        endpoint: String,
        body: JsonObject,
        query: Map<String, String> = emptyMap(),
        cookie: String?,
        authUser: String?,
    ): String {
        val baseUrl = "$ORIGIN/youtubei/v1/$endpoint"
        val url = if (query.isEmpty()) {
            baseUrl
        } else {
            val qs = query.entries.joinToString("&") { (k, v) ->
                "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
            }
            "$baseUrl?$qs"
        }
        val payload = buildJsonObject {
            body.forEach { (k, v) -> put(k, v) }
            put("context", context())
        }.toString()
        val headers = HomeFeed.ytmHeaders(cookie, authUser)
        return withContext(Dispatchers.IO) {
            HomeFeed.call(url, headers, payload)
        }
    }

    fun parseItem(renderer: JsonElement?): MusicItem? {
        if (renderer == null) return null
        val node = renderer.at("musicTwoRowItemRenderer")
            ?: renderer.at("musicResponsiveListItemRenderer")
            ?: return null

        val title = (
            node.at("title", "runs", 0, "text").str()
                ?: node.at("flexColumns", 0, "musicResponsiveListItemFlexColumnRenderer", "text", "runs", 0, "text").str()
            )?.trim()?.takeIf { it.isNotEmpty() } ?: return null

        val subtitleRuns = (
            node.at("subtitle", "runs")
                ?: node.at("flexColumns", 1, "musicResponsiveListItemFlexColumnRenderer", "text", "runs")
            ) as? JsonArray

        val videoId = extractVideoId(node).orEmpty()
        val rawThumb = extractRawThumbnail(node)
        val thumbnail = if (rawThumb == null && videoId.isBlank()) {
            ""
        } else {
            HomeFeed.upscaleThumbnail(rawThumb, videoId)
        }

        val browseEndpoint = node.at("navigationEndpoint", "browseEndpoint")
            ?: node.at("title", "runs", 0, "navigationEndpoint", "browseEndpoint")
            ?: node.at("flexColumns", 0, "musicResponsiveListItemFlexColumnRenderer", "text", "runs", 0, "navigationEndpoint", "browseEndpoint")
        val browseId = browseEndpoint?.at("browseId").str()?.trim()?.takeIf { it.isNotEmpty() }
        val pageType = browseEndpoint?.at(
            "browseEndpointContextSupportedConfigs",
            "browseEndpointContextMusicConfig",
            "pageType",
        ).str()?.trim()

        val subtitleTexts = subtitleRuns?.mapNotNull { it.at("text").str()?.trim() }.orEmpty()
        val kind = classifyKind(subtitleTexts, browseId, pageType, videoId) ?: return null

        return when (kind) {
            ItemKind.SONG -> {
                if (videoId.isBlank()) return null
                val artist = artistFromRuns(subtitleRuns)
                val duration = extractDurationSec(node, subtitleRuns)
                val song = Song(
                    videoId = videoId,
                    url = "$ORIGIN/watch?v=$videoId",
                    title = title,
                    artist = artist,
                    durationSec = duration,
                    thumbnail = thumbnail,
                )
                MusicItem(
                    kind = ItemKind.SONG,
                    id = videoId,
                    title = title,
                    subtitle = artist,
                    thumbnail = thumbnail,
                    song = song,
                )
            }
            ItemKind.ALBUM -> {
                val id = browseId ?: return null
                MusicItem(
                    kind = ItemKind.ALBUM,
                    id = id,
                    title = title,
                    subtitle = artistFromRuns(subtitleRuns),
                    thumbnail = thumbnail,
                )
            }
            ItemKind.PLAYLIST -> {
                val id = browseId?.removePrefix("VL")?.takeIf { it.isNotEmpty() } ?: return null
                val joined = subtitleRuns?.mapNotNull { it.at("text").str() }?.joinToString("")?.trim().orEmpty()
                val subtitle = joined.replaceFirst(PLAYLIST_PREFIX_REGEX, "").trim()
                MusicItem(
                    kind = ItemKind.PLAYLIST,
                    id = id,
                    title = title,
                    subtitle = subtitle,
                    thumbnail = thumbnail,
                )
            }
            ItemKind.ARTIST -> {
                val id = browseId ?: return null
                val joined = subtitleRuns?.mapNotNull { it.at("text").str() }?.joinToString("")?.trim().orEmpty()
                val subtitle = joined.replaceFirst(ARTIST_PREFIX_REGEX, "").trim()
                MusicItem(
                    kind = ItemKind.ARTIST,
                    id = id,
                    title = title,
                    subtitle = subtitle,
                    thumbnail = thumbnail,
                )
            }
        }
    }

    fun artistFromRuns(runs: JsonArray?): String {
        if (runs == null) return ""
        val linked = mutableListOf<String>()
        for (run in runs) {
            val browse = run.at("navigationEndpoint", "browseEndpoint") ?: continue
            val browseId = browse.at("browseId").str()
            val pageType = browse.at(
                "browseEndpointContextSupportedConfigs",
                "browseEndpointContextMusicConfig",
                "pageType",
            ).str()
            val isArtist = pageType == "MUSIC_PAGE_TYPE_ARTIST" ||
                pageType == "MUSIC_PAGE_TYPE_USER_CHANNEL" ||
                browseId?.startsWith("UC") == true ||
                browseId?.startsWith("FEmusic_library_privately_owned_artist") == true
            if (isArtist) {
                val text = run.at("text").str()?.trim()?.takeIf { it.isNotEmpty() }
                if (text != null && text !in linked) {
                    linked += text
                }
            }
        }
        if (linked.isNotEmpty()) return linked.joinToString(", ")

        for (run in runs) {
            val text = run.at("text").str()?.trim() ?: continue
            if (text.isEmpty() || text in SEPARATORS) continue
            if (text.lowercase() in TYPE_BADGES) continue
            if (isStopToken(text)) break
            return text
        }
        return ""
    }

    fun durationSec(text: String?): Long {
        val value = text?.trim()?.takeIf { it.isNotEmpty() } ?: return 0L
        val parts = value.split(':')
        if (parts.size !in 2..3) return 0L
        var total = 0L
        for (part in parts) {
            val unit = part.trim().toLongOrNull() ?: return 0L
            if (unit < 0L) return 0L
            total = total * 60L + unit
        }
        return total
    }

    private fun classifyKind(
        subtitleTexts: List<String>,
        browseId: String?,
        pageType: String?,
        videoId: String,
    ): ItemKind? {
        if (subtitleTexts.any { it.equals("Song", ignoreCase = true) || it.equals("Video", ignoreCase = true) }) {
            return ItemKind.SONG
        }
        if (browseId?.startsWith("UC") == true ||
            pageType == "MUSIC_PAGE_TYPE_ARTIST" ||
            pageType == "MUSIC_PAGE_TYPE_USER_CHANNEL"
        ) {
            return ItemKind.ARTIST
        }
        if (browseId?.startsWith("MPRE") == true ||
            pageType == "MUSIC_PAGE_TYPE_ALBUM" ||
            subtitleTexts.any {
                it.equals("Album", ignoreCase = true) ||
                    it.equals("EP", ignoreCase = true) ||
                    it.equals("Single", ignoreCase = true)
            }
        ) {
            return ItemKind.ALBUM
        }
        if (browseId != null ||
            subtitleTexts.any {
                it.equals("Playlist", ignoreCase = true) ||
                    it.equals("Featured Playlist", ignoreCase = true) ||
                    it.equals("Community Playlist", ignoreCase = true)
            }
        ) {
            return ItemKind.PLAYLIST
        }
        if (videoId.isNotBlank()) return ItemKind.SONG
        return null
    }

    private fun extractVideoId(node: JsonElement): String? =
        (
            node.at("navigationEndpoint", "watchEndpoint", "videoId").str()
                ?: node.at("title", "runs", 0, "navigationEndpoint", "watchEndpoint", "videoId").str()
                ?: node.at(
                    "flexColumns",
                    0,
                    "musicResponsiveListItemFlexColumnRenderer",
                    "text",
                    "runs",
                    0,
                    "navigationEndpoint",
                    "watchEndpoint",
                    "videoId",
                ).str()
                ?: node.at("playlistItemData", "videoId").str()
                ?: (node.at("thumbnailOverlay") ?: node.at("overlay")).at(
                    "musicItemThumbnailOverlayRenderer",
                    "content",
                    "musicPlayButtonRenderer",
                    "playNavigationEndpoint",
                    "watchEndpoint",
                    "videoId",
                ).str()
            )?.trim()?.takeIf { it.isNotEmpty() }

    private fun extractRawThumbnail(node: JsonElement): String? {
        val candidates = listOfNotNull(
            node.at("thumbnailRenderer", "musicThumbnailRenderer", "thumbnail", "thumbnails") as? JsonArray,
            node.at("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails") as? JsonArray,
            node.at("thumbnail", "thumbnails") as? JsonArray,
            node.at("thumbnailRenderer", "thumbnails") as? JsonArray,
            node.at("thumbnail", "croppedSquareThumbnailRenderer", "thumbnail", "thumbnails") as? JsonArray,
            node.at("thumbnails") as? JsonArray,
        )
        val array = candidates.firstOrNull { it.isNotEmpty() } ?: return null
        return array.lastOrNull()?.at("url").str()?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun extractDurationSec(node: JsonElement, subtitleRuns: JsonArray?): Long {
        if (subtitleRuns != null) {
            for (run in subtitleRuns) {
                val text = run.at("text").str()?.trim() ?: continue
                if (DURATION_REGEX.matches(text)) {
                    return durationSec(text)
                }
            }
        }
        val fixed = node.at(
            "fixedColumns",
            0,
            "musicResponsiveListItemFixedColumnRenderer",
            "text",
            "runs",
            0,
            "text",
        ).str()?.trim()
        return if (fixed != null && DURATION_REGEX.matches(fixed)) durationSec(fixed) else 0L
    }

    private fun isStopToken(text: String): Boolean {
        if (DURATION_REGEX.matches(text)) return true
        if (YEAR_REGEX.matches(text)) return true
        val lower = text.lowercase()
        return lower.contains("views") || lower.contains("plays") || lower.contains("subscribers")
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
