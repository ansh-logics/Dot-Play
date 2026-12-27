package com.anshbhatt.dotmusic.android.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

data class PlaylistPage(
    val id: String,
    val title: String,
    val author: String,
    val countText: String,
    val description: String,
    val thumbnail: String,
    val kind: String?,
    val year: String?,
    val radioId: String?,
    val tracks: List<Song>,
    val continuation: String?,
    val saveId: String? = null,
    val saved: Boolean? = null,
    val setVideoIds: List<String?> = emptyList(),
)

data class ArtistPage(
    val id: String,
    val name: String,
    val thumbnail: String,
    val subscribers: String,
    val description: String,
    val songs: List<Song>,
    val songsPlaylistId: String?,
    val albums: List<MusicItem>,
    val singles: List<MusicItem>,
    val sections: List<Pair<String, List<MusicItem>>>,
    val radioPlaylistId: String?,
    val radioVideoId: String?,
    val channelId: String? = null,
    val subscribed: Boolean? = null,
)

object Pages {

    private val ARTIST_ID_REGEX = Regex("""^UC[A-Za-z0-9_-]*$""")
    private val HEADER_KINDS = setOf(
        "Album",
        "Single",
        "EP",
        "Playlist",
        "Podcast",
        "Audiobook",
    )

    fun browseIdFor(id: String): String {
        val clean = id.trim()
        return if (clean.startsWith("VL") || clean.startsWith("MPRE")) clean else "VL$clean"
    }

    fun isValidArtistId(id: String): Boolean =
        id.length <= 64 && ARTIST_ID_REGEX.matches(id)

    fun parsePlaylist(json: String, id: String): PlaylistPage? {
        val root = parseRoot(json) ?: return null
        val header = (
            root.at("header", "musicDetailHeaderRenderer") as? JsonObject
                ?: root.at("header", "musicResponsiveHeaderRenderer") as? JsonObject
                ?: root.at(
                    "contents",
                    "twoColumnBrowseResultsRenderer",
                    "tabs",
                    0,
                    "tabRenderer",
                    "content",
                    "sectionListRenderer",
                    "contents",
                    0,
                    "musicResponsiveHeaderRenderer",
                ) as? JsonObject
            )

        val title = header?.at("title", "runs", 0, "text").str() ?: "Playlist"
        val subtitleRuns = header?.at("subtitle", "runs")
        val author = joinedRuns(header?.at("straplineTextOne", "runs"))
            ?.takeIf { it.isNotBlank() }
            ?: joinedRuns(subtitleRuns)?.takeIf { it.isNotBlank() }
            ?: "YouTube Music"
        val countText = joinedRuns(header?.at("secondSubtitle", "runs")) ?: ""
        val description = (
            joinedRuns(header?.at("description", "runs"))
                ?: joinedRuns(header?.at("description", "musicDescriptionShelfRenderer", "description", "runs"))
                ?: ""
            ).trim()

        val subtitle = joinedRuns(subtitleRuns) ?: ""
        var kind: String? = null
        var year: String? = null
        for (rawPart in subtitle.split('•')) {
            val part = rawPart.trim()
            if (part.isEmpty()) continue
            if (kind == null && part in HEADER_KINDS) {
                kind = part
            } else if (year == null && part.length == 4 && part.all { it in '0'..'9' }) {
                year = part
            }
        }

        val (radioId, saveId, saved) = headerActions(header, id)

        val rawThumbnail = lastThumbUrl(
            header?.at("thumbnail", "croppedSquareThumbnailRenderer", "thumbnail", "thumbnails"),
            header?.at("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails"),
        ) ?: ""
        val thumbnail = HomeFeed.upscaleThumbnail(rawThumbnail, "")

        val sectionList = (
            root.at(
                "contents",
                "twoColumnBrowseResultsRenderer",
                "secondaryContents",
                "sectionListRenderer",
                "contents",
            ) as? JsonArray
                ?: root.at(
                    "contents",
                    "twoColumnBrowseResultsRenderer",
                    "tabs",
                    0,
                    "tabRenderer",
                    "content",
                    "sectionListRenderer",
                    "contents",
                ) as? JsonArray
                ?: root.at(
                    "contents",
                    "singleColumnBrowseResultsRenderer",
                    "tabs",
                    0,
                    "tabRenderer",
                    "content",
                    "sectionListRenderer",
                    "contents",
                ) as? JsonArray
            )
        val shelf = findPlaylistShelf(sectionList)
        val items = shelf?.at("contents") as? JsonArray
        val parsedRows = items?.mapNotNull { parseTrackWithSetId(it, rawThumbnail) }.orEmpty()
        val tracks = parsedRows.map { it.first }
        val setVideoIds = parsedRows.map { it.second }
        val continuation = continuationToken(items, shelf)

        return PlaylistPage(
            id = id,
            title = title,
            author = author,
            countText = countText,
            description = description,
            thumbnail = thumbnail,
            kind = kind,
            year = year,
            radioId = radioId,
            tracks = tracks,
            continuation = continuation,
            saveId = saveId,
            saved = saved,
            setVideoIds = setVideoIds,
        )
    }

    internal fun parsePlaylistMoreWithIds(json: String): Triple<List<Song>, List<String?>, String?> {
        val root = parseRoot(json) ?: return Triple(emptyList(), emptyList(), null)

        val shelf = (
            root.at("continuationContents", "musicPlaylistShelfContinuation") as? JsonObject
                ?: root.at("continuationContents", "musicShelfContinuation") as? JsonObject
            )
        if (shelf != null) {
            val items = shelf.at("contents") as? JsonArray
            val parsedRows = items?.mapNotNull { parseTrackWithSetId(it, "") }.orEmpty()
            return Triple(
                parsedRows.map { it.first },
                parsedRows.map { it.second },
                continuationToken(items, shelf),
            )
        }

        val items = root.at(
            "onResponseReceivedActions",
            0,
            "appendContinuationItemsAction",
            "continuationItems",
        ) as? JsonArray
        val parsedRows = items?.mapNotNull { parseTrackWithSetId(it, "") }.orEmpty()
        return Triple(
            parsedRows.map { it.first },
            parsedRows.map { it.second },
            continuationToken(items, null),
        )
    }

    fun parsePlaylistMore(json: String): Pair<List<Song>, String?> {
        val (songs, _, token) = parsePlaylistMoreWithIds(json)
        return Pair(songs, token)
    }

    fun parseArtist(json: String, id: String): ArtistPage? {
        val root = parseRoot(json) ?: return null
        val header = (
            root.at("header", "musicImmersiveHeaderRenderer") as? JsonObject
                ?: root.at("header", "musicVisualHeaderRenderer") as? JsonObject
                ?: root.at("contents", "musicImmersiveHeaderRenderer") as? JsonObject
                ?: root.at("contents", "musicVisualHeaderRenderer") as? JsonObject
                ?: root.at("musicImmersiveHeaderRenderer") as? JsonObject
                ?: root.at("musicVisualHeaderRenderer") as? JsonObject
            )

        val name = header?.at("title", "runs", 0, "text").str() ?: ""
        val description = (
            joinedRuns(header?.at("description", "runs"))
                ?: joinedRuns(
                    header?.at(
                        "description",
                        "musicDescriptionShelfRenderer",
                        "description",
                        "runs",
                    ),
                )
                ?: ""
            ).trim()

        val rawThumbnail = lastThumbUrl(
            header?.at("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails"),
            header?.at("thumbnail", "croppedSquareThumbnailRenderer", "thumbnail", "thumbnails"),
            header?.at("thumbnail", "thumbnails"),
        ) ?: ""
        val thumbnail = HomeFeed.upscaleThumbnail(rawThumbnail, "")

        val rawSubscribers = listOfNotNull(
            header?.at(
                "subscriptionButton",
                "subscribeButtonRenderer",
                "longSubscriberCountText",
                "runs",
                0,
                "text",
            ).str(),
            header?.at(
                "subscriptionButton",
                "subscribeButtonRenderer",
                "subscriberCountText",
                "runs",
                0,
                "text",
            ).str(),
            header?.at(
                "subscriptionButton",
                "subscribeButtonRenderer",
                "subscriberCountText",
                "simpleText",
            ).str(),
        ).map { it.trim() }.firstOrNull { it.isNotEmpty() }
        val subscribers = rawSubscribers?.let { text ->
            if (text.lowercase().contains("subscriber")) text else "$text subscribers"
        } ?: ""

        val subscribeButton = header?.at("subscriptionButton", "subscribeButtonRenderer") as? JsonObject
        val channelId = subscribeButton?.at("channelId").str()?.takeIf { it.isNotBlank() }
        val subscribed = if (channelId != null) {
            (subscribeButton?.at("subscribed") as? JsonPrimitive)?.booleanOrNull
        } else {
            null
        }

        val watch = header?.at(
            "startRadioButton",
            "buttonRenderer",
            "navigationEndpoint",
            "watchEndpoint",
        )
        val radioPlaylistId = watch?.at("playlistId").str()?.takeIf { it.isNotBlank() }
        val radioVideoId = watch?.at("videoId").str()?.takeIf { it.isNotBlank() }

        val sectionList = (
            root.at(
                "contents",
                "singleColumnBrowseResultsRenderer",
                "tabs",
                0,
                "tabRenderer",
                "content",
                "sectionListRenderer",
                "contents",
            ) as? JsonArray
                ?: root.at(
                    "contents",
                    "twoColumnBrowseResultsRenderer",
                    "tabs",
                    0,
                    "tabRenderer",
                    "content",
                    "sectionListRenderer",
                    "contents",
                ) as? JsonArray
                ?: root.at("contents", "sectionListRenderer", "contents") as? JsonArray
            )

        val flattened = mutableListOf<JsonElement>()
        if (sectionList != null) {
            for (section in sectionList) {
                val inner = section.at("itemSectionRenderer", "contents") as? JsonArray
                if (inner != null) {
                    flattened.addAll(inner)
                } else {
                    flattened.add(section)
                }
            }
        }

        val songs = mutableListOf<Song>()
        var songsPlaylistId: String? = null
        val albums = mutableListOf<MusicItem>()
        val singles = mutableListOf<MusicItem>()
        val sections = mutableListOf<Pair<String, List<MusicItem>>>()

        for (section in flattened) {
            val shelf = section.at("musicShelfRenderer") as? JsonObject
            if (shelf != null) {
                if (songsPlaylistId == null) {
                    val browseId = shelf.at(
                        "title",
                        "runs",
                        0,
                        "navigationEndpoint",
                        "browseEndpoint",
                        "browseId",
                    ).str()
                        ?: shelf.at("bottomEndpoint", "browseEndpoint", "browseId").str()
                    if (browseId != null) {
                        val clean = if (browseId.startsWith("VL")) browseId.substring(2) else browseId
                        if (clean.isNotEmpty()) songsPlaylistId = clean
                    }
                }
                val contents = shelf.at("contents") as? JsonArray
                if (contents != null) {
                    for (item in contents) {
                        parseTrack(item, rawThumbnail)?.let { songs.add(it) }
                    }
                }
                continue
            }

            val carousel = section.at("musicCarouselShelfRenderer") as? JsonObject ?: continue
            val titleRuns = carousel.at(
                "header",
                "musicCarouselShelfBasicHeaderRenderer",
                "title",
                "runs",
            )
            val headerTitle = joinedRuns(titleRuns) ?: ""
            val shelfTitle = headerTitle.trim()
            val lowerTitle = headerTitle.lowercase()
            val isAlbums = lowerTitle.contains("album")
            val words = lowerTitle.split(Regex("""[^\p{L}\p{N}]+"""))
            val isSingles = lowerTitle.contains("single") ||
                words.any { it == "ep" || it == "eps" }

            val contents = carousel.at("contents") as? JsonArray
            val parsedItems = contents?.mapNotNull { Ytm.parseItem(it) }.orEmpty()

            if (isAlbums || isSingles) {
                val normalized = parsedItems.map { item ->
                    if (item.id.startsWith("MPRE")) item.copy(kind = ItemKind.ALBUM) else item
                }
                if (isAlbums) {
                    albums.addAll(normalized)
                } else {
                    singles.addAll(normalized)
                }
            } else if (shelfTitle.isNotEmpty() && parsedItems.isNotEmpty()) {
                sections.add(shelfTitle to parsedItems)
            }
        }

        if (name.isEmpty() && songs.isEmpty() && albums.isEmpty() && singles.isEmpty()) {
            return null
        }

        return ArtistPage(
            id = id,
            name = name,
            thumbnail = thumbnail,
            subscribers = subscribers,
            description = description,
            songs = songs,
            songsPlaylistId = songsPlaylistId,
            albums = albums,
            singles = singles,
            sections = sections,
            radioPlaylistId = radioPlaylistId,
            radioVideoId = radioVideoId,
            channelId = channelId,
            subscribed = subscribed,
        )
    }

    suspend fun playlist(
        id: String,
        cookie: String?,
        authUser: String?,
        maxTracks: Int = 1000,
    ): PlaylistPage = withContext(Dispatchers.Default) {
        val cleanId = id.trim()
        val response = Ytm.post(
            "browse",
            buildJsonObject { put("browseId", browseIdFor(cleanId)) },
            cookie = cookie,
            authUser = authUser,
        )
        val first = parsePlaylist(response, cleanId)
            ?: throw IllegalStateException("Couldn't load playlist.")

        val limit = maxTracks.coerceAtLeast(0)
        val tracks = mutableListOf<Song>()
        val setVideoIds = mutableListOf<String?>()
        tracks.addAll(first.tracks.take(limit))
        setVideoIds.addAll(first.setVideoIds.take(limit))
        var nextToken = first.continuation?.takeIf { it.isNotBlank() }
        val seenTokens = mutableSetOf<String>()

        while (tracks.size < limit) {
            val token = nextToken ?: break
            if (!seenTokens.add(token)) {
                nextToken = null
                break
            }
            var moreSongs: List<Song>? = null
            var moreSetIds: List<String?>? = null
            var followingToken: String? = null
            try {
                val pageResponse = Ytm.post(
                    "browse",
                    buildJsonObject { put("continuation", token) },
                    mapOf(
                        "ctoken" to token,
                        "continuation" to token,
                        "type" to "next",
                    ),
                    cookie,
                    authUser,
                )
                val parsed = parsePlaylistMoreWithIds(pageResponse)
                moreSongs = parsed.first
                moreSetIds = parsed.second
                followingToken = parsed.third
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                break
            }
            val remaining = limit - tracks.size
            tracks.addAll(moreSongs.orEmpty().take(remaining))
            setVideoIds.addAll(moreSetIds.orEmpty().take(remaining))
            nextToken = followingToken?.takeIf { it.isNotBlank() }
        }

        first.copy(tracks = tracks, continuation = nextToken, setVideoIds = setVideoIds)
    }

    suspend fun artist(id: String, cookie: String?, authUser: String?): ArtistPage = withContext(Dispatchers.Default) {
        val cleanId = id.trim()
        if (!isValidArtistId(cleanId)) {
            throw IllegalArgumentException("This isn't an artist page.")
        }
        val response = Ytm.post(
            "browse",
            buildJsonObject { put("browseId", cleanId) },
            cookie = cookie,
            authUser = authUser,
        )
        parseArtist(response, cleanId)
            ?: throw IllegalArgumentException("This isn't an artist page.")
    }

    suspend fun radio(
        playlistId: String,
        videoId: String?,
        cookie: String?,
        authUser: String?,
    ): List<Song> = withContext(Dispatchers.Default) {
        if (!playlistId.startsWith("RD")) return@withContext emptyList()
        try {
            val body = buildJsonObject {
                put("playlistId", playlistId)
                put("isAudioOnly", true)
                if (!videoId.isNullOrBlank()) put("videoId", videoId)
            }
            val response = Ytm.post("next", body, cookie = cookie, authUser = authUser)
            Radio.parseNext(response).songs
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseTrackWithSetId(item: JsonElement?, fallbackThumb: String): Pair<Song, String?>? {
        val song = parseTrack(item, fallbackThumb) ?: return null
        val setVideoId = item.at("musicResponsiveListItemRenderer", "playlistItemData", "playlistSetVideoId")
            .str()
            ?.takeIf { it.isNotBlank() }
        return song to setVideoId
    }

    private fun parseTrack(item: JsonElement?, fallbackThumb: String): Song? {
        val renderer = item.at("musicResponsiveListItemRenderer") as? JsonObject ?: return null
        val videoId = listOfNotNull(
            renderer.at("playlistItemData", "videoId").str(),
            renderer.at(
                "overlay",
                "musicItemThumbnailOverlayRenderer",
                "content",
                "musicPlayButtonRenderer",
                "playNavigationEndpoint",
                "watchEndpoint",
                "videoId",
            ).str(),
            renderer.at(
                "flexColumns",
                0,
                "musicResponsiveListItemFlexColumnRenderer",
                "text",
                "runs",
                0,
                "navigationEndpoint",
                "watchEndpoint",
                "videoId",
            ).str(),
            renderer.at(
                "thumbnailOverlay",
                "musicItemThumbnailOverlayRenderer",
                "content",
                "musicPlayButtonRenderer",
                "playNavigationEndpoint",
                "watchEndpoint",
                "videoId",
            ).str(),
        ).firstOrNull { it.isNotBlank() } ?: return null

        val title = renderer.at(
            "flexColumns",
            0,
            "musicResponsiveListItemFlexColumnRenderer",
            "text",
            "runs",
            0,
            "text",
        ).str() ?: return null

        val artistRuns = renderer.at(
            "flexColumns",
            1,
            "musicResponsiveListItemFlexColumnRenderer",
            "text",
            "runs",
        ) as? JsonArray
        val artist = Ytm.artistFromRuns(artistRuns).takeIf { it.isNotBlank() } ?: "Artist"

        val durationText = renderer.at(
            "fixedColumns",
            0,
            "musicResponsiveListItemFixedColumnRenderer",
            "text",
            "runs",
            0,
            "text",
        ).str()
        val durationSec = Ytm.durationSec(durationText)

        val rawTrackThumbnail = lastThumbUrl(
            renderer.at("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails"),
        )
        val cover = rawTrackThumbnail ?: fallbackThumb.takeIf { it.isNotBlank() }
        val thumbnail = HomeFeed.upscaleThumbnail(cover, videoId)

        return Song(
            videoId = videoId,
            url = "${Ytm.ORIGIN}/watch?v=$videoId",
            title = title,
            artist = artist,
            durationSec = durationSec,
            thumbnail = thumbnail,
        )
    }

    private fun findPlaylistShelf(sections: JsonArray?): JsonObject? {
        if (sections == null) return null
        for (section in sections) {
            val candidates = listOfNotNull(
                section.at("musicPlaylistShelfRenderer") as? JsonObject,
                section.at("musicShelfRenderer") as? JsonObject,
            )
            for (shelf in candidates) {
                val contents = shelf.at("contents") as? JsonArray
                if (contents != null && contents.isNotEmpty()) return shelf
            }
        }
        return null
    }

    private fun continuationToken(items: JsonArray?, shelf: JsonElement?): String? {
        val trailing = items?.lastOrNull()
            ?.at(
                "continuationItemRenderer",
                "continuationEndpoint",
                "continuationCommand",
                "token",
            )
            .str()
            ?.takeIf { it.isNotBlank() }
        if (trailing != null) return trailing
        return shelf?.at(
            "continuations",
            0,
            "nextContinuationData",
            "continuation",
        ).str()?.takeIf { it.isNotBlank() }
    }

    private fun findAll(element: JsonElement?, key: String): List<JsonElement> {
        if (element == null) return emptyList()
        val results = mutableListOf<JsonElement>()
        fun walk(node: JsonElement) {
            when (node) {
                is JsonObject -> {
                    for ((k, v) in node) {
                        if (k == key) results += v
                        walk(v)
                    }
                }
                is JsonArray -> {
                    for (item in node) {
                        walk(item)
                    }
                }
                else -> Unit
            }
        }
        walk(element)
        return results
    }

    private fun headerActions(header: JsonElement?, pageId: String): Triple<String?, String?, Boolean?> {
        if (header == null) return Triple(null, null, null)

        val playlistIds = findAll(header, "watchPlaylistEndpoint")
            .mapNotNull { it.at("playlistId").str()?.takeIf { id -> id.isNotBlank() } }
        val radioId = playlistIds.firstOrNull { it.startsWith("RDAMPL") }

        val bookmark = findAll(header.at("buttons"), "toggleButtonRenderer").firstOrNull { toggle ->
            val iconType = toggle.at("defaultIcon", "iconType").str()
            iconType == "BOOKMARK_BORDER" || iconType == "LIBRARY_ADD"
        } ?: return Triple(radioId, null, null)

        val likeTarget = findAll(bookmark, "likeEndpoint")
            .firstNotNullOfOrNull { it.at("target", "playlistId").str()?.takeIf { id -> id.isNotBlank() } }
        val saveId = likeTarget ?: if (pageId.startsWith("MPRE")) {
            playlistIds.firstOrNull { it.startsWith("OLAK") }
        } else {
            pageId.removePrefix("VL").takeIf { it.isNotEmpty() }
        }
        val saved = if (saveId != null) {
            (bookmark.at("isToggled") as? JsonPrimitive)?.booleanOrNull ?: false
        } else {
            null
        }
        return Triple(radioId, saveId, saved)
    }

    private fun joinedRuns(runs: JsonElement?): String? {
        val array = runs as? JsonArray ?: return null
        val builder = StringBuilder()
        for (run in array) {
            run.at("text").str()?.let { builder.append(it) }
        }
        return builder.toString()
    }

    private fun lastThumbUrl(vararg arrays: JsonElement?): String? {
        for (array in arrays) {
            val items = array as? JsonArray ?: continue
            for (index in items.lastIndex downTo 0) {
                val url = items[index].at("url").str()
                if (!url.isNullOrBlank()) return url
            }
        }
        return null
    }

    private fun parseRoot(json: String): JsonElement? =
        runCatching { Json.parseToJsonElement(json) }.getOrNull()

    private fun JsonElement?.at(vararg path: Any): JsonElement? {
        var current: JsonElement? = this
        for (key in path) {
            current = when (key) {
                is String -> (current as? JsonObject)?.get(key)
                is Int -> (current as? JsonArray)?.getOrNull(key)
                else -> null
            }
            if (current == null) return null
        }
        return current
    }

    private fun JsonElement?.str(): String? =
        (this as? JsonPrimitive)?.contentOrNull
}
