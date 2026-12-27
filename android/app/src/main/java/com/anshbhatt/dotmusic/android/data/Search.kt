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

enum class SearchFilter(val params: String?) {
    ALL(null),
    SONGS("EgWKAQIIAWoMEA4QChADEAQQCRAF"),
    VIDEOS("EgWKAQIQAWoMEA4QChADEAQQCRAF"),
    ALBUMS("EgWKAQIYAWoMEA4QChADEAQQCRAF"),
    ARTISTS("EgWKAQIgAWoMEA4QChADEAQQCRAF"),
    PLAYLISTS("EgWKAQIoAWoMEA4QChADEAQQCRAF"),
}

data class SearchResults(
    val top: MusicItem? = null,
    val songs: List<MusicItem> = emptyList(),
    val videos: List<MusicItem> = emptyList(),
    val artists: List<MusicItem> = emptyList(),
    val albums: List<MusicItem> = emptyList(),
    val playlists: List<MusicItem> = emptyList(),
    val continuation: String? = null,
)

object Search {

    private enum class Group { SONG, VIDEO, ARTIST, ALBUM, PLAYLIST }

    private data class Entry(val group: Group, val item: MusicItem)

    private val DURATION_REGEX = Regex("""^\d+:\d{2}(:\d{2})?$""")
    private val TYPE_WORDS = setOf("song", "video", "artist", "album", "single", "ep", "playlist")

    fun parse(json: String): SearchResults {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return SearchResults()
        val sections = root.at(
            "contents",
            "tabbedSearchResultsRenderer",
            "tabs",
            0,
            "tabRenderer",
            "content",
            "sectionListRenderer",
            "contents",
        ) as? JsonArray ?: return SearchResults()

        var top: MusicItem? = null
        var topArtist: String? = null
        var continuation: String? = null
        val rows = mutableListOf<JsonElement>()
        var cardRows = 0

        for (section in sections) {
            val card = section.at("musicCardShelfRenderer")
            if (card != null) {
                val topEntry = searchCard(card)
                if (topEntry != null) {
                    top = topEntry.item
                    if (topEntry.group == Group.ARTIST) {
                        topArtist = topEntry.item.title
                    }
                }
                val cardContents = card.at("contents") as? JsonArray
                if (cardContents != null) {
                    for (item in cardContents) {
                        item.at("musicResponsiveListItemRenderer")?.let { rows += it }
                    }
                    cardRows = rows.size
                }
                continue
            }

            section.at("musicShelfRenderer")?.let { shelf ->
                if (continuation == null) {
                    continuation = nextContinuation(shelf)
                }
            }

            val items = (
                section.at("itemSectionRenderer", "contents")
                    ?: section.at("musicShelfRenderer", "contents")
                ) as? JsonArray
            if (items != null) {
                for (item in items) {
                    item.at("musicResponsiveListItemRenderer")?.let { rows += it }
                }
            }
        }

        val initialSeen = mutableSetOf<Pair<ItemKind, String>>()
        if (top != null) {
            initialSeen += top.kind to top.id
        }

        val grouped = sortRows(rows, cardRows, topArtist, initialSeen)
        return SearchResults(
            top = top,
            songs = grouped.songs,
            videos = grouped.videos,
            artists = grouped.artists,
            albums = grouped.albums,
            playlists = grouped.playlists,
            continuation = continuation,
        )
    }

    fun parseMore(json: String): Pair<List<MusicItem>, String?> {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull()
            ?: return emptyList<MusicItem>() to null
        val shelf = root.at("continuationContents", "musicShelfContinuation")
            ?: return emptyList<MusicItem>() to null
        val token = nextContinuation(shelf)
        val contents = shelf.at("contents") as? JsonArray
            ?: return emptyList<MusicItem>() to token

        val seen = mutableSetOf<Pair<ItemKind, String>>()
        val items = mutableListOf<MusicItem>()
        for (entry in contents) {
            val renderer = entry.at("musicResponsiveListItemRenderer") ?: continue
            val parsed = searchRow(renderer) ?: continue
            if (seen.add(parsed.item.kind to parsed.item.id)) {
                items += parsed.item
            }
        }
        return items to token
    }

    fun parseSuggestions(json: String): List<String> {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return emptyList()
        val sections = root.at("contents") as? JsonArray ?: return emptyList()
        val out = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        for (section in sections) {
            val items = section.at("searchSuggestionsSectionRenderer", "contents") as? JsonArray ?: continue
            for (item in items) {
                val query = item.at(
                    "searchSuggestionRenderer",
                    "navigationEndpoint",
                    "searchEndpoint",
                    "query",
                ).str()?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                if (seen.add(query)) {
                    out += query
                }
            }
        }
        return out
    }

    fun appendTo(
        a: SearchResults,
        filter: SearchFilter,
        more: List<MusicItem>,
        token: String?,
    ): SearchResults = when (filter) {
        SearchFilter.SONGS -> a.copy(songs = a.songs.appendUnique(more), continuation = token)
        SearchFilter.VIDEOS -> a.copy(videos = a.videos.appendUnique(more), continuation = token)
        SearchFilter.ARTISTS -> a.copy(artists = a.artists.appendUnique(more), continuation = token)
        SearchFilter.ALBUMS -> a.copy(albums = a.albums.appendUnique(more), continuation = token)
        SearchFilter.PLAYLISTS -> a.copy(playlists = a.playlists.appendUnique(more), continuation = token)
        SearchFilter.ALL -> a.copy(
            songs = a.songs.appendUnique(more.filter { it.kind == ItemKind.SONG }),
            artists = a.artists.appendUnique(more.filter { it.kind == ItemKind.ARTIST }),
            albums = a.albums.appendUnique(more.filter { it.kind == ItemKind.ALBUM }),
            playlists = a.playlists.appendUnique(more.filter { it.kind == ItemKind.PLAYLIST }),
            continuation = token,
        )
    }

    suspend fun search(query: String, filter: SearchFilter): SearchResults = withContext(Dispatchers.Default) {
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext SearchResults()
        val body = buildJsonObject {
            put("query", clean)
            filter.params?.let { put("params", it) }
        }
        val response = Ytm.post("search", body, cookie = null, authUser = null)
        parse(response)
    }

    suspend fun more(token: String): Pair<List<MusicItem>, String?> = withContext(Dispatchers.Default) {
        val clean = token.trim()
        if (clean.isEmpty()) return@withContext emptyList<MusicItem>() to null
        val response = Ytm.post(
            "search",
            buildJsonObject {},
            mapOf("ctoken" to clean, "continuation" to clean, "type" to "next"),
            cookie = null,
            authUser = null,
        )
        parseMore(response)
    }

    suspend fun suggestions(input: String): List<String> = withContext(Dispatchers.Default) {
        val clean = input.trim()
        if (clean.isEmpty()) return@withContext emptyList()
        try {
            val response = Ytm.post(
                "music/get_search_suggestions",
                buildJsonObject { put("input", clean) },
                cookie = null,
                authUser = null,
            )
            parseSuggestions(response)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addRecent(recents: List<String>, query: String): List<String> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return recents
        val filtered = recents.filterNot { it.equals(trimmed, ignoreCase = true) }
        return (listOf(trimmed) + filtered).take(12)
    }

    private fun List<MusicItem>.appendUnique(extra: List<MusicItem>): List<MusicItem> {
        if (extra.isEmpty()) return this
        val seen = mapTo(HashSet()) { it.id }
        val out = toMutableList()
        for (item in extra) {
            if (seen.add(item.id)) {
                out += item
            }
        }
        return out
    }

    private fun sortRows(
        rows: List<JsonElement>,
        cardRows: Int,
        topArtist: String?,
        seen: MutableSet<Pair<ItemKind, String>>,
    ): SearchResults {
        val songs = mutableListOf<MusicItem>()
        val videos = mutableListOf<MusicItem>()
        val artists = mutableListOf<MusicItem>()
        val albums = mutableListOf<MusicItem>()
        val playlists = mutableListOf<MusicItem>()

        for ((index, row) in rows.withIndex()) {
            val entry = searchRow(row) ?: continue
            var item = entry.item
            if (index < cardRows && entry.group == Group.SONG && item.song != null && item.song.artist.isEmpty() && !topArtist.isNullOrEmpty()) {
                item = item.copy(
                    subtitle = topArtist,
                    song = item.song.copy(artist = topArtist),
                )
            }
            if (!seen.add(item.kind to item.id)) continue
            when (entry.group) {
                Group.SONG -> songs += item
                Group.VIDEO -> videos += item
                Group.ARTIST -> artists += item
                Group.ALBUM -> albums += item
                Group.PLAYLIST -> playlists += item
            }
        }

        return SearchResults(
            songs = songs,
            videos = videos,
            artists = artists,
            albums = albums,
            playlists = playlists,
        )
    }

    private fun searchCard(card: JsonElement): Entry? {
        val titleRun = card.at("title", "runs", 0) ?: return null
        val title = titleRun.at("text").str()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val subtitleRuns = card.at("subtitle", "runs") as? JsonArray
        val browse = titleRun.at("navigationEndpoint", "browseEndpoint")
        val watch = titleRun.at("navigationEndpoint", "watchEndpoint")
        return searchEntry(title, subtitleRuns, browse, watch, rawThumbnailUrl(card))
    }

    private fun searchRow(row: JsonElement): Entry? {
        val titleRun = row.at("flexColumns", 0, "musicResponsiveListItemFlexColumnRenderer", "text", "runs", 0)
            ?: return null
        val title = titleRun.at("text").str()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val subtitleRuns = row.at(
            "flexColumns",
            1,
            "musicResponsiveListItemFlexColumnRenderer",
            "text",
            "runs",
        ) as? JsonArray
        val browse = row.at("navigationEndpoint", "browseEndpoint")
        val watch = row.at(
            "overlay",
            "musicItemThumbnailOverlayRenderer",
            "content",
            "musicPlayButtonRenderer",
            "playNavigationEndpoint",
            "watchEndpoint",
        ) ?: titleRun.at("navigationEndpoint", "watchEndpoint")
        return searchEntry(title, subtitleRuns, browse, watch, rawThumbnailUrl(row))
    }

    private fun searchEntry(
        title: String,
        subtitleRuns: JsonArray?,
        browse: JsonElement?,
        watch: JsonElement?,
        rawThumb: String?,
    ): Entry? {
        if (browse != null) {
            val browseId = browse.at("browseId").str()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val pageType = browse.at(
                "browseEndpointContextSupportedConfigs",
                "browseEndpointContextMusicConfig",
                "pageType",
            ).str()?.trim() ?: return null
            val parts = subtitleParts(subtitleRuns)
            val thumbnail = if (rawThumb == null) "" else HomeFeed.upscaleThumbnail(rawThumb, "")

            return when (pageType) {
                "MUSIC_PAGE_TYPE_ARTIST" -> Entry(
                    Group.ARTIST,
                    MusicItem(
                        kind = ItemKind.ARTIST,
                        id = browseId,
                        title = title,
                        subtitle = parts.joinToString(" • "),
                        thumbnail = thumbnail,
                    ),
                )
                "MUSIC_PAGE_TYPE_ALBUM" -> Entry(
                    Group.ALBUM,
                    MusicItem(
                        kind = ItemKind.ALBUM,
                        id = browseId,
                        title = title,
                        subtitle = parts.firstOrNull().orEmpty(),
                        thumbnail = thumbnail,
                    ),
                )
                "MUSIC_PAGE_TYPE_PLAYLIST" -> {
                    val playlistId = browseId.removePrefix("VL").takeIf { it.isNotEmpty() } ?: return null
                    Entry(
                        Group.PLAYLIST,
                        MusicItem(
                            kind = ItemKind.PLAYLIST,
                            id = playlistId,
                            title = title,
                            subtitle = parts.firstOrNull().orEmpty(),
                            thumbnail = thumbnail,
                        ),
                    )
                }
                else -> null
            }
        }

        if (watch == null) return null
        val videoId = watch.at("videoId").str()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val videoType = watch.at(
            "watchEndpointMusicSupportedConfigs",
            "watchEndpointMusicConfig",
            "musicVideoType",
        ).str()?.trim() ?: "MUSIC_VIDEO_TYPE_ATV"

        val group = when (videoType) {
            "MUSIC_VIDEO_TYPE_PODCAST_EPISODE" -> return null
            "MUSIC_VIDEO_TYPE_ATV" -> Group.SONG
            else -> Group.VIDEO
        }

        val artist = Ytm.artistFromRuns(subtitleRuns)
        val durationSec = subtitleParts(subtitleRuns)
            .lastOrNull { DURATION_REGEX.matches(it) }
            ?.let { Ytm.durationSec(it) }
            ?: 0L
        val thumbnail = HomeFeed.upscaleThumbnail(rawThumb, videoId)
        val song = Song(
            videoId = videoId,
            url = "${Ytm.ORIGIN}/watch?v=$videoId",
            title = title,
            artist = artist,
            durationSec = durationSec,
            thumbnail = thumbnail,
        )
        return Entry(
            group,
            MusicItem(
                kind = ItemKind.SONG,
                id = videoId,
                title = title,
                subtitle = artist,
                thumbnail = thumbnail,
                song = song,
            ),
        )
    }

    private fun subtitleParts(runs: JsonArray?): List<String> {
        if (runs == null) return emptyList()
        val text = runs.mapNotNull { it.at("text").str() }.joinToString("")
        val parts = text.split('•', '·')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toMutableList()
        if (parts.firstOrNull()?.lowercase() in TYPE_WORDS) {
            parts.removeAt(0)
        }
        return parts
    }

    private fun rawThumbnailUrl(node: JsonElement): String? {
        val array = (
            node.at("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails")
                ?: node.at("thumbnailRenderer", "musicThumbnailRenderer", "thumbnail", "thumbnails")
                ?: node.at("thumbnail", "thumbnails")
            ) as? JsonArray ?: return null
        return array.lastOrNull()?.at("url").str()?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun nextContinuation(shelf: JsonElement): String? =
        shelf.at("continuations", 0, "nextContinuationData", "continuation")
            .str()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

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
