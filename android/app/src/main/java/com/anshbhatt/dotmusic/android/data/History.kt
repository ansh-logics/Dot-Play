package com.anshbhatt.dotmusic.android.data

import com.anshbhatt.dotmusic.android.local.PhoneId
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

data class HistoryShelf(
    val title: String,
    val items: List<MusicItem>,
)

data class LocalPlay(
    val song: Song,
    val playedAt: Long,
)

/**
 * Listening history = songs played in dot(.)music (kept here, with the time of each play)
 * + YouTube Music's history (pulled down, one way). The app never relies on its plays
 * reaching YouTube: the pings are best effort, so local plays are kept for good and
 * merged with YouTube's list; a song in both shows once.
 */
object History {

    const val MAX_LOCAL = 200
    const val REFRESH_MS = 5 * 60_000L

    private const val BROWSE_ID = "FEmusic_history"
    private const val DEFAULT_TITLE = "History"
    private const val DAY_MS = 24L * 60L * 60L * 1000L

    private val MONTHS = listOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December",
    )

    private val MONTH_TITLE_REGEX = Regex("""^([a-z]+)(?:\s+(\d{4}))?$""")

    /** YouTube's FEmusic_history shelves, newest first. */
    fun parse(json: String): List<HistoryShelf> {
        val root = Json.parseToJsonElement(json)
        val shelves = mutableListOf<HistoryShelf>()
        collectShelves(root, shelves)
        return shelves
    }

    /** Puts [song] at the top of [plays], drops any earlier play of the same video, caps the list. */
    fun addLocalPlay(plays: List<LocalPlay>, song: Song, now: Long): List<LocalPlay> =
        (listOf(LocalPlay(song, now)) + plays.filter { it.song.videoId != song.videoId })
            .take(MAX_LOCAL)

    fun encodePlays(plays: List<LocalPlay>): String = buildJsonArray {
        plays.forEach { play ->
            val song = play.song
            add(
                buildJsonObject {
                    put("videoId", song.videoId)
                    put("url", song.url)
                    put("title", song.title)
                    put("artist", song.artist)
                    put("durationSec", song.durationSec)
                    song.thumbnail?.let { put("thumbnail", it) }
                    put("playedAt", play.playedAt)
                },
            )
        }
    }.toString()

    /** Reads [encodePlays] output back; anything malformed is skipped rather than thrown. */
    fun decodePlays(json: String?): List<LocalPlay> {
        val text = json?.trim().orEmpty()
        if (text.isEmpty()) return emptyList()
        val array = runCatching { Json.parseToJsonElement(text) as? JsonArray }.getOrNull() ?: return emptyList()
        return array.mapNotNull { entry ->
            val obj = entry as? JsonObject ?: return@mapNotNull null
            val videoId = obj.text("videoId")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val playedAt = obj.long("playedAt") ?: return@mapNotNull null
            val song = Song(
                videoId = videoId,
                url = obj.text("url")?.takeIf { it.isNotBlank() } ?: "${Ytm.ORIGIN}/watch?v=$videoId",
                title = obj.text("title").orEmpty(),
                artist = obj.text("artist").orEmpty(),
                durationSec = obj.long("durationSec") ?: 0L,
                thumbnail = obj.text("thumbnail")?.takeIf { it.isNotBlank() },
            )
            LocalPlay(song, playedAt)
        }
    }

    fun isStale(syncedAt: Long?, now: Long): Boolean =
        syncedAt == null || now - syncedAt >= REFRESH_MS

    fun encodeShelves(shelves: List<HistoryShelf>): String = buildJsonArray {
        shelves.forEach { shelf ->
            add(
                buildJsonObject {
                    put("title", shelf.title)
                    put(
                        "items",
                        buildJsonArray {
                            shelf.items.forEach { item ->
                                add(
                                    buildJsonObject {
                                        put("kind", item.kind.name)
                                        put("id", item.id)
                                        put("title", item.title)
                                        put("subtitle", item.subtitle)
                                        put("thumbnail", item.thumbnail)
                                        item.song?.let { song ->
                                            put(
                                                "song",
                                                buildJsonObject {
                                                    put("videoId", song.videoId)
                                                    put("url", song.url)
                                                    put("title", song.title)
                                                    put("artist", song.artist)
                                                    put("durationSec", song.durationSec)
                                                    song.thumbnail?.let { put("thumbnail", it) }
                                                },
                                            )
                                        }
                                    },
                                )
                            }
                        },
                    )
                },
            )
        }
    }.toString()

    /** Reads [encodeShelves] output back; malformed entries are skipped and empty shelves dropped. */
    fun decodeShelves(json: String?): List<HistoryShelf> {
        val text = json?.trim().orEmpty()
        if (text.isEmpty()) return emptyList()
        val array = runCatching { Json.parseToJsonElement(text) as? JsonArray }.getOrNull() ?: return emptyList()
        return array.mapNotNull { shelfEl ->
            val shelfObj = shelfEl as? JsonObject ?: return@mapNotNull null
            val itemsArray = shelfObj["items"] as? JsonArray ?: return@mapNotNull null
            val title = shelfObj.text("title")?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_TITLE
            val items = itemsArray.mapNotNull { itemEl ->
                val itemObj = itemEl as? JsonObject ?: return@mapNotNull null
                val kindName = itemObj.text("kind")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val kind = runCatching { ItemKind.valueOf(kindName) }.getOrNull() ?: return@mapNotNull null
                val id = itemObj.text("id")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val songObj = itemObj["song"] as? JsonObject
                val song = songObj?.text("videoId")?.trim()?.takeIf { it.isNotEmpty() }?.let { videoId ->
                    Song(
                        videoId = videoId,
                        url = songObj.text("url")?.takeIf { it.isNotBlank() } ?: "${Ytm.ORIGIN}/watch?v=$videoId",
                        title = songObj.text("title").orEmpty(),
                        artist = songObj.text("artist").orEmpty(),
                        durationSec = songObj.long("durationSec") ?: 0L,
                        thumbnail = songObj.text("thumbnail")?.takeIf { it.isNotBlank() },
                    )
                }
                MusicItem(
                    kind = kind,
                    id = id,
                    title = itemObj.text("title").orEmpty(),
                    subtitle = itemObj.text("subtitle").orEmpty(),
                    thumbnail = itemObj.text("thumbnail").orEmpty(),
                    song = song,
                )
            }
            if (items.isEmpty()) null else HistoryShelf(title = title, items = items)
        }
    }

    /** The shelf a local play belongs in, named the way YouTube Music names its shelves. */
    fun shelfTitle(playedAt: Long, now: Long, zone: ZoneId): String {
        val today: LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val startOfToday = today.atStartOfDay(zone).toInstant().toEpochMilli()
        if (playedAt >= startOfToday) return "Today"
        if (playedAt >= startOfToday - DAY_MS) return "Yesterday"
        if (playedAt >= startOfToday - 7 * DAY_MS) return "This week"
        if (playedAt >= startOfToday - 14 * DAY_MS) return "Last week"
        val played = Instant.ofEpochMilli(playedAt).atZone(zone)
        val month = MONTHS[played.monthValue - 1]
        return if (played.year == today.year) month else "$month ${played.year}"
    }

    /** Sort key for a shelf title, newest first; titles it can't read sort last. */
    fun shelfRank(title: String, now: Long, zone: ZoneId): Int {
        val lower = title.trim().lowercase()
        when (lower) {
            "today" -> return 0
            "yesterday" -> return 1
            "this week" -> return 2
            "last week" -> return 3
        }
        val match = MONTH_TITLE_REGEX.find(lower) ?: return Int.MAX_VALUE
        val monthIndex = MONTHS.indexOfFirst { it.lowercase() == match.groupValues[1] }
        if (monthIndex < 0) return Int.MAX_VALUE

        val current = Instant.ofEpochMilli(now).atZone(zone)
        val explicitYear = match.groupValues[2].toIntOrNull()
        val year = explicitYear ?: if (monthIndex + 1 > current.monthValue) current.year - 1 else current.year
        val monthsAgo = (current.year - year) * 12 + (current.monthValue - (monthIndex + 1))
        return 4 + maxOf(0, monthsAgo)
    }

    /**
     * Merged shelves, newest first. Local plays go first inside a shelf since they carry
     * exact times, and each song appears once, at its most recent shelf.
     */
    fun merge(
        youtube: List<HistoryShelf>,
        local: List<LocalPlay>,
        now: Long,
        zone: ZoneId,
    ): List<HistoryShelf> {
        val merged = youtube.mapTo(mutableListOf()) { HistoryShelf(it.title, it.items.toMutableList()) }

        val localShelves = mutableListOf<Pair<String, MutableList<MusicItem>>>()
        for (play in local) {
            val title = shelfTitle(play.playedAt, now, zone)
            val item = play.toMusicItem()
            val last = localShelves.lastOrNull()
            if (last != null && last.first.equals(title, ignoreCase = true)) {
                last.second.add(item)
            } else {
                localShelves += title to mutableListOf(item)
            }
        }

        var floor = 0
        for ((title, items) in localShelves) {
            val matchIndex = merged.indexOfFirst { it.title.equals(title, ignoreCase = true) }
            if (matchIndex >= 0) {
                val existing = merged[matchIndex]
                merged[matchIndex] = HistoryShelf(existing.title, items + existing.items)
                floor = matchIndex + 1
                continue
            }
            val rank = shelfRank(title, now, zone)
            var at = floor.coerceAtMost(merged.size)
            while (at < merged.size && shelfRank(merged[at].title, now, zone) <= rank) {
                at++
            }
            merged.add(at, HistoryShelf(title, items))
            floor = at + 1
        }

        val seen = HashSet<String>()
        return merged.mapNotNull { shelf ->
            val items = shelf.items.filter { item -> seen.add("${item.kind}:${item.id}") }
            if (items.isEmpty()) null else HistoryShelf(shelf.title, items)
        }
    }

    /** YouTube's history; errors propagate so the caller keeps its saved copy. */
    suspend fun fetch(cookie: String?, authUser: String?): List<HistoryShelf> = withContext(Dispatchers.Default) {
        if (cookie.isNullOrBlank()) return@withContext emptyList()
        val body = buildJsonObject { put("browseId", BROWSE_ID) }
        parse(Ytm.post("browse", body, cookie = cookie, authUser = authUser))
    }

    fun cpn(nanos: Long): String {
        val digest = MessageDigest.getInstance("SHA-1").digest("cpn_$nanos".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(16)
    }

    /**
     * Reports a play to YouTube so it can show up in the listener's history. Best effort:
     * this mimics the web player's pings and YouTube may ignore them, so nothing here
     * may ever surface as an error to the caller.
     */
    suspend fun recordPlayback(
        videoId: String,
        durationSec: Long,
        elapsedSec: Long,
        cookie: String?,
        authUser: String?,
    ) {
        try {
            if (cookie.isNullOrBlank() || videoId.isBlank() || PhoneId.isSong(videoId)) return
            withContext(Dispatchers.IO) {
                val playerJson = Ytm.post(
                    "player",
                    buildJsonObject { put("videoId", videoId) },
                    cookie = cookie,
                    authUser = authUser,
                )
                val tracking = runCatching { Json.parseToJsonElement(playerJson) }
                    .getOrNull()
                    ?.at("playbackTracking") ?: return@withContext

                val playbackUrl = tracking.text("videostatsPlaybackUrl", "baseUrl")?.takeIf { it.isNotBlank() }
                val watchtimeUrl = tracking.text("videostatsWatchtimeUrl", "baseUrl")?.takeIf { it.isNotBlank() }
                val atrUrl = tracking.text("atrUrl", "baseUrl")?.takeIf { it.isNotBlank() }

                val c = cpn(System.nanoTime())
                val cmt = maxOf(elapsedSec, 1L)
                val len = if (durationSec > 0L) durationSec else cmt
                val headers = HomeFeed.ytmHeaders(cookie, authUser)

                fun ping(base: String, query: String) {
                    val separator = if (base.contains('?')) '&' else '?'
                    runCatching { HomeFeed.get("$base$separator$query", headers) }
                }

                playbackUrl?.let { ping(it, "cpn=$c") }
                watchtimeUrl?.let { ping(it, "cpn=$c&cmt=$cmt&len=$len&st=0.0&et=$cmt&state=playing") }
                atrUrl?.let { ping(it, "cpn=$c") }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Best effort: YouTube's tracking is optional, never an error for the player.
        }
    }

    private fun LocalPlay.toMusicItem(): MusicItem {
        val thumb = song.thumbnail ?: HomeFeed.upscaleThumbnail(null, song.videoId)
        return MusicItem(
            kind = ItemKind.SONG,
            id = song.videoId,
            title = song.title,
            subtitle = song.artist,
            thumbnail = thumb,
            song = song,
        )
    }

    private fun collectShelves(element: JsonElement?, out: MutableList<HistoryShelf>) {
        when (element) {
            is JsonObject -> {
                val shelf = element["musicShelfRenderer"]
                if (shelf is JsonObject) {
                    addShelf(shelf, out)
                } else {
                    element.values.forEach { collectShelves(it, out) }
                }
            }
            is JsonArray -> element.forEach { collectShelves(it, out) }
            else -> Unit
        }
    }

    private fun addShelf(shelf: JsonObject, out: MutableList<HistoryShelf>) {
        val contents = shelf["contents"] as? JsonArray ?: return
        val items = contents.mapNotNull { Ytm.parseItem(it) }
        if (items.isEmpty()) return
        val title = (
            shelf.at("title", "runs", 0, "text").str()
                ?: shelf.at("header", "musicShelfHeaderRenderer", "title", "runs", 0, "text").str()
                ?: shelf.at("header", "musicHeaderRenderer", "title", "runs", 0, "text").str()
                ?: shelf.at("bottomEndpoint", "searchEndpoint", "query").str()
            )?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_TITLE
        out += HistoryShelf(title = title, items = items)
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

    private fun JsonElement?.text(vararg path: Any): String? =
        (at(*path) as? JsonPrimitive)?.contentOrNull

    private fun JsonElement?.long(key: String): Long? =
        at(key).str()?.trim()?.toLongOrNull()
}
