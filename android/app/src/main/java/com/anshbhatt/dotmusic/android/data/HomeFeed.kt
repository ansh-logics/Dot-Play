package com.anshbhatt.dotmusic.android.data

import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class Shelf(
    val title: String,
    val items: List<Song>,
    val all: List<MusicItem> = emptyList(),
)

data class Feed(
    val shelves: List<Shelf>,
    val continuation: String?,
)

object HomeFeed {

    private const val ORIGIN = "https://music.youtube.com"
    private const val REFERER = "$ORIGIN/"
    private const val BROWSE_URL = "$ORIGIN/youtubei/v1/browse"
    private const val CLIENT_VERSION = "1.20240101.01.00"
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private val DURATION_REGEX = Regex("""^\d+:\d{2}(:\d{2})?$""")
    private val VIEWS_REGEX = Regex("""^[\d.,]+\s*[KMB]?\s*(views|plays)$""", RegexOption.IGNORE_CASE)
    private val YEAR_REGEX = Regex("""^\d{4}$""")
    private val NON_SONG_LABELS = setOf(
        "playlist",
        "album",
        "ep",
        "single",
        "featured playlist",
        "community playlist",
    )

    private val client = OkHttpClient.Builder()
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    var call: (url: String, headers: Map<String, String>, body: String) -> String = { url, headers, body ->
        val requestBuilder = Request.Builder()
            .url(url)
            .post(body.toRequestBody("application/json".toMediaType()))
        headers.forEach { (name, value) -> requestBuilder.addHeader(name, value) }
        client.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}: ${response.message}")
            }
            response.body.string()
        }
    }

    var get: (url: String, headers: Map<String, String>) -> String = { url, headers ->
        val requestBuilder = Request.Builder()
            .url(url)
            .get()
        headers.forEach { (name, value) -> requestBuilder.addHeader(name, value) }
        client.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}: ${response.message}")
            }
            response.body.string()
        }
    }

    suspend fun load(cookie: String?, authUser: String? = null): Feed = withContext(Dispatchers.Default) {
        if (cookie.isNullOrBlank()) return@withContext Feed(emptyList(), null)
        val body = buildJsonObject {
            put("context", buildContext())
            put("browseId", "FEmusic_home")
        }.toString()
        val headers = buildHeaders(cookie, authUser)
        val response = withContext(Dispatchers.IO) { call(BROWSE_URL, headers, body) }
        parseHome(response)
    }

    suspend fun more(token: String, cookie: String?, authUser: String? = null): Feed = withContext(Dispatchers.Default) {
        if (cookie.isNullOrBlank() || token.isBlank()) return@withContext Feed(emptyList(), null)
        val encoded = URLEncoder.encode(token, "UTF-8")
        val url = "$BROWSE_URL?continuation=$encoded&ctoken=$encoded"
        val body = buildJsonObject {
            put("context", buildContext())
            put("continuation", token)
        }.toString()
        val headers = buildHeaders(cookie, authUser)
        val response = withContext(Dispatchers.IO) { call(url, headers, body) }
        parseMore(response)
    }

    fun parseHome(json: String): Feed {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return Feed(emptyList(), null)
        val sectionList = root.at(
            "contents",
            "singleColumnBrowseResultsRenderer",
            "tabs",
            0,
            "tabRenderer",
            "content",
            "sectionListRenderer",
        )
        return parseSectionList(sectionList)
    }

    fun parseMore(json: String): Feed {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return Feed(emptyList(), null)
        val sectionList = root.at("continuationContents", "sectionListContinuation")
        return parseSectionList(sectionList)
    }

    fun sapisidHash(
        sapisid: String,
        timestampSec: Long = System.currentTimeMillis() / 1000L,
    ): String {
        val input = "$timestampSec $sapisid $ORIGIN"
        val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return "${timestampSec}_$hex"
    }

    private fun buildContext(): JsonObject = buildJsonObject {
        putJsonObject("client") {
            put("clientName", "WEB_REMIX")
            put("clientVersion", CLIENT_VERSION)
        }
    }

    internal fun ytmHeaders(cookie: String?, authUser: String?): Map<String, String> = buildMap {
        put("User-Agent", USER_AGENT)
        put("Referer", REFERER)
        put("Origin", ORIGIN)
        put("Content-Type", "application/json")
        if (!cookie.isNullOrBlank()) {
            put("Cookie", cookie)
            put("X-Origin", ORIGIN)
            put("X-Goog-AuthUser", authUser?.takeIf { it.isNotBlank() } ?: "0")
            extractSapisid(cookie)?.let { sapisid ->
                put("Authorization", "SAPISIDHASH ${sapisidHash(sapisid)}")
            }
        }
    }

    private fun buildHeaders(cookie: String, authUser: String?): Map<String, String> = ytmHeaders(cookie, authUser)

    private fun extractSapisid(cookie: String): String? {
        val cookies = cookie.split(';')
            .mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) null
                else part.substring(0, idx).trim() to part.substring(idx + 1).trim()
            }
            .toMap()
        return cookies["SAPISID"]?.takeIf { it.isNotEmpty() }
            ?: cookies["__Secure-3PAPISID"]?.takeIf { it.isNotEmpty() }
            ?: cookies["__Secure-1PAPISID"]?.takeIf { it.isNotEmpty() }
    }

    private fun parseSectionList(sectionList: JsonElement?): Feed {
        if (sectionList == null) return Feed(emptyList(), null)
        val contents = sectionList.at("contents") as? JsonArray
        val shelves = mutableListOf<Shelf>()
        val headerContinuation = sectionList.at("continuations", 0, "nextContinuationData", "continuation")
            .str()
            ?.takeIf { it.isNotBlank() }
        var trailingContinuation: String? = null

        fun collect(entries: JsonArray?) {
            entries?.forEach { entry ->
                entry.at(
                    "continuationItemRenderer",
                    "continuationEndpoint",
                    "continuationCommand",
                    "token",
                ).str()?.takeIf { it.isNotBlank() }?.let { trailingContinuation = it }

                entry.at("itemSectionRenderer", "contents")?.let { nested ->
                    collect(nested as? JsonArray)
                }

                val carousel = entry.at("musicCarouselShelfRenderer")
                if (carousel != null) {
                    val title = carousel.at("header", "musicCarouselShelfBasicHeaderRenderer", "title", "runs", 0, "text")
                        .str()?.takeIf { it.isNotBlank() } ?: "Featured"
                    addShelf(title, carousel.at("contents") as? JsonArray, shelves)
                }

                val listShelf = entry.at("musicShelfRenderer")
                if (listShelf != null) {
                    val title = listShelf.at("title", "runs", 0, "text")
                        .str()?.takeIf { it.isNotBlank() } ?: "Featured"
                    addShelf(title, listShelf.at("contents") as? JsonArray, shelves)
                }
            }
        }

        collect(contents)
        return Feed(shelves = shelves, continuation = headerContinuation ?: trailingContinuation)
    }

    private fun addShelf(title: String, contents: JsonArray?, shelves: MutableList<Shelf>) {
        val items = mutableListOf<Song>()
        val all = mutableListOf<MusicItem>()
        contents?.forEach { entry ->
            val renderer = entry.at("musicTwoRowItemRenderer") ?: entry.at("musicResponsiveListItemRenderer")
            val song = parseSong(renderer)
            if (song != null) {
                items += song
                all += MusicItem(
                    kind = ItemKind.SONG,
                    id = song.videoId,
                    title = song.title,
                    subtitle = song.artist,
                    thumbnail = song.thumbnail.orEmpty(),
                    song = song,
                )
            } else {
                (entry as? JsonObject)?.let { Ytm.parseItem(it) }?.let { all += it }
            }
        }
        if (all.isNotEmpty()) {
            shelves += Shelf(title = title, items = items, all = all)
        }
    }

    private fun parseSong(renderer: JsonElement?): Song? {
        if (renderer == null) return null

        val title = (
            renderer.at("title", "runs", 0, "text").str()
                ?: renderer.at("flexColumns", 0, "musicResponsiveListItemFlexColumnRenderer", "text", "runs", 0, "text").str()
            )?.trim()?.takeIf { it.isNotEmpty() } ?: return null

        val subtitleRuns = (
            renderer.at("subtitle", "runs")
                ?: renderer.at("flexColumns", 1, "musicResponsiveListItemFlexColumnRenderer", "text", "runs")
            ) as? JsonArray

        val videoId = extractVideoId(renderer)?.takeIf { it.isNotBlank() } ?: return null
        if (!isSongItem(renderer, subtitleRuns)) return null

        val artist = extractArtist(subtitleRuns)
        val durationSec = parseDurationSec(subtitleRuns)
        val thumbnails = (
            renderer.at("thumbnailRenderer", "musicThumbnailRenderer", "thumbnail", "thumbnails")
                ?: renderer.at("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails")
            ) as? JsonArray
        val rawThumb = thumbnails?.lastOrNull()?.at("url").str()?.takeIf { it.isNotBlank() }
        val thumbnail = upscaleThumbnail(rawThumb, videoId)

        return Song(
            videoId = videoId,
            url = "$ORIGIN/watch?v=$videoId",
            title = title,
            artist = artist,
            durationSec = durationSec,
            thumbnail = thumbnail,
        )
    }

    private fun extractVideoId(renderer: JsonElement): String? =
        renderer.at("navigationEndpoint", "watchEndpoint", "videoId").str()
            ?: renderer.at("title", "runs", 0, "navigationEndpoint", "watchEndpoint", "videoId").str()
            ?: renderer.at(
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
            ?: renderer.at("playlistItemData", "videoId").str()
            ?: (renderer.at("thumbnailOverlay") ?: renderer.at("overlay")).at(
                "musicItemThumbnailOverlayRenderer",
                "content",
                "musicPlayButtonRenderer",
                "playNavigationEndpoint",
                "watchEndpoint",
                "videoId",
            ).str()

    private fun isSongItem(renderer: JsonElement, subtitleRuns: JsonArray?): Boolean {
        val texts = subtitleRuns?.mapNotNull { it.at("text").str()?.trim() }.orEmpty()
        if (texts.any { it == "Song" || it == "Video" }) return true
        if (texts.any { it.lowercase() in NON_SONG_LABELS }) return false
        if (renderer.at("navigationEndpoint", "browseEndpoint") != null) return false
        return true
    }

    private fun extractArtist(runs: JsonArray?): String {
        if (runs == null) return ""
        val linked = runs.mapNotNull { run ->
            val browse = run.at("navigationEndpoint", "browseEndpoint") ?: return@mapNotNull null
            val browseId = browse.at("browseId").str()
            val pageType = browse.at(
                "browseEndpointContextSupportedConfigs",
                "browseEndpointContextMusicConfig",
                "pageType",
            ).str()
            val isArtist = pageType == "MUSIC_PAGE_TYPE_ARTIST" ||
                pageType == "MUSIC_PAGE_TYPE_USER_CHANNEL" ||
                browseId?.startsWith("UC") == true
            if (isArtist) {
                run.at("text").str()?.trim()?.takeIf { it.isNotEmpty() }
            } else {
                null
            }
        }
        if (linked.isNotEmpty()) return linked.joinToString(", ")

        return runs.mapNotNull { run ->
            val text = run.at("text").str()?.trim() ?: return@mapNotNull null
            val excluded = text.isEmpty() ||
                text == "•" ||
                text == "Song" ||
                text == "Video" ||
                DURATION_REGEX.matches(text) ||
                VIEWS_REGEX.matches(text) ||
                YEAR_REGEX.matches(text)
            if (excluded) null else text
        }.firstOrNull() ?: ""
    }

    private fun parseDurationSec(runs: JsonArray?): Long {
        if (runs == null) return 0L
        for (run in runs) {
            val text = run.at("text").str()?.trim() ?: continue
            if (DURATION_REGEX.matches(text)) {
                return text.split(':').fold(0L) { acc, part -> acc * 60 + part.toLong() }
            }
        }
        return 0L
    }

    internal fun upscaleThumbnail(url: String?, videoId: String): String {
        if (url == null) return "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        if (url.contains("googleusercontent.com") || url.contains("ggpht.com")) {
            val wIdx = url.lastIndexOf("=w")
            if (wIdx >= 0) return url.substring(0, wIdx) + "=w800-h800-l90-rj"
            val sIdx = url.lastIndexOf("=s")
            if (sIdx >= 0) return url.substring(0, sIdx) + "=s800-l90-rj"
        }
        return url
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
