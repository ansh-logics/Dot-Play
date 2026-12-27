package com.anshbhatt.dotmusic.android.data

import java.time.Instant
import java.time.ZoneId
import kotlin.math.pow
import kotlin.math.round
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

data class MoodDef(
    val id: String,
    val label: String,
    val params: String?,
)

data class TasteArtist(
    val name: String,
    val weight: Double,
)

data class TasteProfile(
    val artists: List<TasteArtist>,
    val likedIds: Set<String>,
    val avoidIds: Set<String>,
)

/**
 * Mood mixes and "For you" mixes built from YouTube Music's mood playlists or song radios,
 * ranked by reciprocal rank fusion and personalised with the listener's taste profile.
 */
object Moods {

    const val MIX_SIZE = 50
    private const val MAX_PER_ARTIST = 3
    private const val PLAYLISTS_PER_MIX = 6
    private const val RRF_K = 60.0
    private const val TASTE_MAX = 1.0 / 61.0
    private const val LIKED_BONUS = 0.5
    private const val AVOID_FACTOR = 0.5
    private const val JITTER = 0.05

    private const val DAY_MS = 24L * 60L * 60L * 1000L
    private const val HALF_LIFE_DAYS = 30.0
    private const val YOUTUBE_PLAY_WEIGHT = 0.25
    private const val MAX_ARTISTS = 40
    private const val MAX_SEEDS = 5

    val MOODS: List<MoodDef> = listOf(
        MoodDef("for-you", "For you", null),
        MoodDef("workout", "Gym", "ggMPOg1uX09LWkhnTjRGRUJh"),
        MoodDef("chill", "Chill", "ggMPOg1uX1JOQWZFeDByc2Jm"),
        MoodDef("focus", "Focus", "ggMPOg1uX0NvNGNhWThMYWRh"),
        MoodDef("party", "Party", "ggMPOg1uX0pmQ0s2V0JRclZs"),
        MoodDef("romance", "Romance", "ggMPOg1uX0FzQ2FhZWtUY211"),
        MoodDef("sad", "Sad", "ggMPOg1uX0JLQ0gySWZKZVY1"),
        MoodDef("sleep", "Sleep", "ggMPOg1uX1MxaFQ3Z0JMZkN4"),
    )

    enum class AvoidMode { RECENT, ALL }

    private data class MixEntry(
        val track: Song,
        val key: String,
        val artist: String,
        var score: Double,
    )

    fun localDay(now: Long, zone: ZoneId): String =
        Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toString()

    fun taste(
        local: List<LocalPlay>,
        youtube: List<HistoryShelf>,
        likedIds: Set<String>,
        now: Long,
        avoid: AvoidMode,
    ): TasteProfile {
        val weights = HashMap<String, Double>()
        val displayNames = HashMap<String, String>()

        fun add(artist: String, weight: Double) {
            val primary = Radio.primaryArtist(artist)
            val key = squash(primary)
            if (key.isEmpty()) return
            displayNames.putIfAbsent(key, primary)
            weights[key] = (weights[key] ?: 0.0) + weight
        }

        for (play in local) {
            val ageDays = maxOf(0L, now - play.playedAt).toDouble() / DAY_MS
            add(play.song.artist, 0.5.pow(ageDays / HALF_LIFE_DAYS))
        }

        val youtubeItems = youtube.asSequence()
            .flatMap { it.items.asSequence() }
            .filter { it.id.isNotBlank() }
            .toList()
        for (item in youtubeItems) {
            add(item.subtitle, YOUTUBE_PLAY_WEIGHT)
        }

        val top = weights.values.maxOrNull() ?: 0.0
        val artists = if (top > 0.0) {
            weights.entries
                .map { (key, weight) ->
                    TasteArtist(
                        name = displayNames.getValue(key),
                        weight = round((weight / top) * 1000.0) / 1000.0,
                    )
                }
                .sortedWith(compareByDescending<TasteArtist> { it.weight }.thenBy { it.name })
                .take(MAX_ARTISTS)
        } else {
            emptyList()
        }

        val avoidIds = when (avoid) {
            AvoidMode.ALL -> buildSet {
                local.forEach { if (it.song.videoId.isNotBlank()) add(it.song.videoId) }
                youtubeItems.forEach { add(it.id) }
            }
            AvoidMode.RECENT -> buildSet {
                for (play in local) {
                    if (now - play.playedAt < DAY_MS && play.song.videoId.isNotBlank()) {
                        add(play.song.videoId)
                    }
                }
            }
        }

        return TasteProfile(artists = artists, likedIds = likedIds, avoidIds = avoidIds)
    }

    fun forYouSeeds(local: List<LocalPlay>, youtube: List<HistoryShelf>): List<String> {
        val seeds = LinkedHashSet<String>()
        for (play in local.sortedByDescending { it.playedAt }) {
            val id = play.song.videoId
            if (id.isNotBlank()) {
                seeds += id
                if (seeds.size >= MAX_SEEDS) return seeds.toList()
            }
        }
        for (shelf in youtube) {
            for (item in shelf.items) {
                if (item.id.isNotBlank()) {
                    seeds += item.id
                    if (seeds.size >= MAX_SEEDS) return seeds.toList()
                }
            }
        }
        return seeds.toList()
    }

    fun hash64(seed: Long, text: String): Long {
        var h = 0xcbf2_9ce4_8422_2325uL.toLong() xor seed
        for (b in text.toByteArray(Charsets.UTF_8)) {
            h = h xor (b.toLong() and 0xFFL)
            h *= 0x0000_0100_0000_01b3L
        }
        h = h xor (h ushr 30)
        h *= 0xbf58_476d_1ce4_e5b9uL.toLong()
        h = h xor (h ushr 27)
        h *= 0x94d0_49bb_1331_11ebuL.toLong()
        return h xor (h ushr 31)
    }

    fun scoreMix(
        lists: List<List<Song>>,
        taste: TasteProfile,
        seed: Long,
        limit: Int = MIX_SIZE,
    ): List<Song> {
        if (limit <= 0) return emptyList()

        val index = HashMap<String, Int>()
        val entries = mutableListOf<MixEntry>()
        for (list in lists) {
            val seen = HashSet<String>()
            var position = 0.0
            for (track in list) {
                if (track.videoId.isBlank()) continue
                val key = Radio.songKey(track.title, track.artist)
                if (!seen.add(key)) continue
                position += 1.0
                val gain = 1.0 / (RRF_K + position)
                val existing = index[key]
                if (existing != null) {
                    entries[existing].score += gain
                } else {
                    index[key] = entries.size
                    entries += MixEntry(
                        track = track,
                        key = key,
                        artist = artistKey(track.artist),
                        score = gain,
                    )
                }
            }
        }

        val weights = HashMap<String, Double>()
        for (artist in taste.artists) {
            val key = artistKey(artist.name)
            if (key.isEmpty() || !artist.weight.isFinite()) continue
            val clamped = artist.weight.coerceIn(0.0, 1.0)
            val prev = weights[key] ?: 0.0
            if (clamped > prev) weights[key] = clamped
        }

        for (entry in entries) {
            var matchStrength = weights[entry.artist] ?: 0.0
            if (entry.track.videoId in taste.likedIds) {
                matchStrength += LIKED_BONUS
            }
            entry.score += minOf(matchStrength, 1.0) * TASTE_MAX
            if (entry.track.videoId in taste.avoidIds) {
                entry.score *= AVOID_FACTOR
            }
            entry.score *= 1.0 + JITTER * (2.0 * unit(seed, entry.key) - 1.0)
        }

        entries.sortWith(compareByDescending<MixEntry> { it.score }.thenBy { it.key })

        val perArtist = HashMap<String, Int>()
        val picked = mutableListOf<MixEntry>()
        for (entry in entries) {
            if (picked.size >= limit) break
            val count = perArtist[entry.artist] ?: 0
            if (count >= MAX_PER_ARTIST) continue
            perArtist[entry.artist] = count + 1
            picked += entry
        }

        val ordered = ArrayList<MixEntry>(picked.size)
        while (picked.isNotEmpty()) {
            val last = ordered.lastOrNull()?.artist
            val before = if (ordered.size >= 2) ordered[ordered.size - 2].artist else null
            var next = picked.indexOfFirst { it.artist != last && it.artist != before }
            if (next < 0) {
                next = picked.indexOfFirst { it.artist != last }
            }
            if (next < 0) {
                next = 0
            }
            ordered += picked.removeAt(next)
        }
        return ordered.map { it.track }
    }

    fun pickPlaylists(shelves: List<List<String>>, count: Int = PLAYLISTS_PER_MIX): List<String> {
        if (count <= 0) return emptyList()
        val filtered = shelves
            .map { shelf -> shelf.filter { it.isNotBlank() && !it.startsWith("UC") } }
            .filter { it.isNotEmpty() }
        if (filtered.isEmpty()) return emptyList()

        val out = ArrayList<String>(count)
        val seen = HashSet<String>()
        fun push(id: String) {
            if (out.size < count && seen.add(id)) {
                out += id
            }
        }

        filtered.first().take(4).forEach(::push)
        for (i in 1 until filtered.size) {
            push(filtered[i].first())
        }
        for (shelf in filtered) {
            shelf.forEach(::push)
        }
        return out
    }

    fun paramsForTitle(json: String, title: String): String? {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return null
        val sections = root.at(
            "contents",
            "singleColumnBrowseResultsRenderer",
            "tabs",
            0,
            "tabRenderer",
            "content",
            "sectionListRenderer",
            "contents",
        ) as? JsonArray ?: return null

        for (section in sections) {
            val items = section.at("gridRenderer", "items") as? JsonArray ?: continue
            for (item in items) {
                val button = item.at("musicNavigationButtonRenderer") ?: continue
                val name = button.at("buttonText", "runs", 0, "text").str().orEmpty()
                if (name.equals(title, ignoreCase = true)) {
                    return button.at("clickCommand", "browseEndpoint", "params").str()
                }
            }
        }
        return null
    }

    suspend fun moodMix(
        moodId: String,
        taste: TasteProfile,
        cookie: String?,
        authUser: String?,
        now: Long,
        zone: ZoneId,
    ): PlaylistPage = withContext(Dispatchers.Default) {
        val mood = MOODS.firstOrNull { it.id == moodId }
        val initialParams = mood?.params ?: throw IllegalArgumentException("Unknown mood '$moodId'")
        val ytmTitle = if (mood.id == "workout") "Workout" else mood.label

        var shelves = runCatchingOrNull { moodShelves(initialParams, cookie, authUser) }
            ?.takeIf { it.isNotEmpty() }
        if (shelves == null) {
            val listBody = buildJsonObject { put("browseId", "FEmusic_moods_and_genres") }
            val listJson = browsePublic(listBody, cookie, authUser)
            val liveParams = listJson?.let { paramsForTitle(it, ytmTitle) }
                ?.takeIf { it != initialParams }
            if (liveParams != null) {
                shelves = runCatchingOrNull { moodShelves(liveParams, cookie, authUser) }
                    ?.takeIf { it.isNotEmpty() }
            }
        }

        val playlistIds = shelves?.let { pickPlaylists(it, PLAYLISTS_PER_MIX) }.orEmpty()
        if (playlistIds.isEmpty()) {
            throw IllegalStateException("Could not load this mood's playlists")
        }

        val lists = coroutineScope {
            playlistIds.map { playlistId ->
                async { fetchPlaylistTracks(playlistId, cookie, authUser) }
            }.awaitAll()
        }.filter { it.isNotEmpty() }

        if (lists.isEmpty()) {
            throw IllegalStateException("Could not load this mood's playlists")
        }

        val day = localDay(now, zone)
        val seed = hash64(0L, "$moodId|$day")
        val tracks = scoreMix(lists, taste, seed, MIX_SIZE)
        PlaylistPage(
            id = "mood:$moodId",
            title = "${mood.label} mix",
            author = "Made for you",
            countText = "${tracks.size} songs",
            description = "",
            thumbnail = tracks.firstOrNull()?.thumbnail.orEmpty(),
            kind = "Mix",
            year = null,
            radioId = null,
            tracks = tracks,
            continuation = null,
        )
    }

    suspend fun forYouMix(
        seeds: List<String>,
        taste: TasteProfile,
        cookie: String?,
        authUser: String?,
        now: Long,
        zone: ZoneId,
    ): PlaylistPage = withContext(Dispatchers.Default) {
        val cleanSeeds = seeds.asSequence()
            .map { it.trim() }
            .filter { isVideoId(it) }
            .distinct()
            .take(MAX_SEEDS)
            .toList()
        if (cleanSeeds.isEmpty()) {
            throw IllegalStateException("Could not load recommendations from YouTube Music.")
        }

        val radios = coroutineScope {
            cleanSeeds.map { videoId ->
                async {
                    try {
                        Pages.radio("RDAMVM$videoId", videoId, cookie, authUser)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            }.awaitAll()
        }

        val seedSet = cleanSeeds.toSet()
        val seedKeys = radios.asSequence()
            .flatten()
            .filter { it.videoId in seedSet }
            .map { Radio.songKey(it.title, it.artist) }
            .toSet()

        val lists = radios.mapNotNull { radio ->
            radio.filter { song ->
                song.videoId !in seedSet && Radio.songKey(song.title, song.artist) !in seedKeys
            }.ifEmpty { null }
        }
        if (lists.isEmpty()) {
            throw IllegalStateException("Could not load recommendations from YouTube Music.")
        }

        val day = localDay(now, zone)
        val seed = hash64(0L, "for-you|$day")
        val tracks = scoreMix(lists, taste, seed, MIX_SIZE)
        PlaylistPage(
            id = "mood:for-you",
            title = "For you",
            author = "Made for you",
            countText = "${tracks.size} songs",
            description = "",
            thumbnail = tracks.firstOrNull()?.thumbnail.orEmpty(),
            kind = "Mix",
            year = null,
            radioId = null,
            tracks = tracks,
            continuation = null,
        )
    }

    private suspend fun moodShelves(
        params: String,
        cookie: String?,
        authUser: String?,
    ): List<List<String>> {
        val body = buildJsonObject {
            put("browseId", "FEmusic_moods_and_genres_category")
            put("params", params)
        }
        val first = browsePublic(body, cookie, authUser)
        val shelves = first?.let(::parseMoodShelves).orEmpty()
        if (shelves.isNotEmpty() || cookie.isNullOrBlank()) return shelves
        val fallback = runCatchingOrNull { Ytm.post("browse", body, cookie = null, authUser = null) }
        return fallback?.let(::parseMoodShelves).orEmpty()
    }

    private suspend fun browsePublic(
        body: JsonObject,
        cookie: String?,
        authUser: String?,
    ): String? {
        val signedIn = runCatchingOrNull { Ytm.post("browse", body, cookie = cookie, authUser = authUser) }
        if (signedIn != null || cookie.isNullOrBlank()) return signedIn
        return runCatchingOrNull { Ytm.post("browse", body, cookie = null, authUser = null) }
    }

    private suspend fun fetchPlaylistTracks(
        playlistId: String,
        cookie: String?,
        authUser: String?,
    ): List<Song> {
        val first = runCatchingOrNull { Pages.playlist(playlistId, cookie, authUser).tracks }
        if (!first.isNullOrEmpty() || cookie.isNullOrBlank()) return first.orEmpty()
        return runCatchingOrNull { Pages.playlist(playlistId, null, null).tracks }.orEmpty()
    }

    private fun parseMoodShelves(json: String): List<List<String>> {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return emptyList()
        val sections = root.at(
            "contents",
            "singleColumnBrowseResultsRenderer",
            "tabs",
            0,
            "tabRenderer",
            "content",
            "sectionListRenderer",
            "contents",
        ) as? JsonArray ?: return emptyList()

        val shelves = mutableListOf<List<String>>()
        for (section in sections) {
            val contents = (
                section.at("musicCarouselShelfRenderer", "contents")
                    ?: section.at("musicShelfRenderer", "contents")
                    ?: section.at("gridRenderer", "items")
                ) as? JsonArray ?: continue
            val ids = contents.mapNotNull { entry ->
                val item = Ytm.parseItem(entry) ?: return@mapNotNull null
                if (item.kind == ItemKind.PLAYLIST || item.kind == ItemKind.ALBUM) item.id else null
            }
            if (ids.isNotEmpty()) {
                shelves += ids
            }
        }
        return shelves
    }

    private suspend inline fun <T> runCatchingOrNull(block: () -> T): T? =
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }

    private fun unit(seed: Long, text: String): Double =
        (hash64(seed, text) ushr 11).toDouble() / (1L shl 53).toDouble()

    private fun squash(text: String): String = buildString(text.length) {
        for (ch in text) {
            if (ch.isLetterOrDigit()) {
                append(ch.lowercaseChar())
            }
        }
    }

    private fun artistKey(artist: String): String = squash(Radio.primaryArtist(artist))

    private fun isVideoId(id: String): Boolean =
        id.isNotEmpty() &&
            id.length <= 20 &&
            id.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '_' }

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
