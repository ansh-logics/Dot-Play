package com.anshbhatt.dotmusic.android.data.lyrics

import com.anshbhatt.dotmusic.android.data.Ytm
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request

data class Candidate(val title: String?, val artist: String?, val durationSec: Double?)

data class HttpResult(val code: Int, val body: String)

data class LyricsQuery(
    val videoId: String?,
    val title: String,
    val artist: String,
    val album: String?,
    val durationSec: Double,
)

data class FetchOutcome(val payload: LyricsPayload?, val answered: Boolean)

private data class ProviderOutcome(val payload: LyricsPayload?, val answered: Boolean) {
    companion object {
        val NONE = ProviderOutcome(null, false)
    }
}

object LyricsProviders {

    val DEFAULT_ORDER: List<String> = listOf(
        "SimpMusic",
        "BiniLyrics",
        "lrc.red",
        "BetterLyrics",
        "LyricsPlus",
        "Unison",
        "LRCLIB",
        "YouTube Music",
    )

    private const val USER_AGENT = "DotMusic/0.1 (https://github.com/dot-music)"
    private const val REQUEST_TIMEOUT_MS = 3200L

    private val LYRICS_PLUS_MIRRORS = listOf(
        "https://lyricsplus.prjktla.my.id",
        "https://lyricsplus.atomix.one",
        "https://lyricsplus.binimum.org",
        "https://lyricsplus.prjktla.workers.dev",
        "https://lyricsplus-seven.vercel.app",
    )

    private val VERSION_MARKERS = listOf(
        "live", "remix", "remixed", "acoustic", "unplugged", "instrumental", "karaoke",
        "cover", "sped", "slowed", "reverb", "nightcore", "extended", "remaster",
        "remastered", "demo", "edit", "mixed", "mashup",
    )

    private val IPV4_REGEX = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")

    private val client: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()

    var get: suspend (url: String) -> HttpResult = { url ->
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                HttpResult(response.code, response.body.string())
            }
        }
    }

    @Volatile
    private var lastLyricsPlusMirror: String? = null

    // --- Matching (port of matching.rs) ---

    fun versionMarkers(title: String): Set<String> {
        val lower = title.lowercase()
        return VERSION_MARKERS.filter { lower.contains(it) }.toSet()
    }

    fun isMatching(c: Candidate, wantTitle: String, wantArtist: String, wantDur: Double): Boolean {
        val candidateTitle = c.title ?: return false
        val wantedTitle = normalizedLyricsKey(wantTitle)
        val foundTitle = normalizedLyricsKey(candidateTitle)
        if (wantedTitle.isEmpty() || foundTitle.isEmpty()) return false
        if (foundTitle != wantedTitle &&
            !foundTitle.contains(wantedTitle) &&
            !wantedTitle.contains(foundTitle)
        ) {
            return false
        }

        if (versionMarkers(wantTitle) != versionMarkers(candidateTitle)) return false

        val candidateArtist = c.artist
        if (candidateArtist != null) {
            val wantedArtist = normalizedLyricsKey(wantArtist)
            val foundArtist = normalizedLyricsKey(candidateArtist)
            if (wantedArtist.isNotEmpty() &&
                foundArtist.isNotEmpty() &&
                !foundArtist.contains(wantedArtist) &&
                !wantedArtist.contains(foundArtist)
            ) {
                return false
            }
        }

        if (wantDur > 0.0) {
            val candidateDuration = c.durationSec
            if (candidateDuration != null && abs(candidateDuration - wantDur) > 6.0) return false
        }

        return true
    }

    fun <T> best(
        items: List<T>,
        toCandidate: (T) -> Candidate,
        wantTitle: String,
        wantArtist: String,
        wantDur: Double,
    ): T? {
        val wantedTitle = normalizedLyricsKey(wantTitle)
        var chosen: T? = null
        var chosenCandidate: Candidate? = null
        for (item in items) {
            val candidate = toCandidate(item)
            if (!isMatching(candidate, wantTitle, wantArtist, wantDur)) continue
            val currentBest = chosenCandidate
            if (currentBest == null || isStrictlyBetterCandidate(candidate, currentBest, wantedTitle, wantDur)) {
                chosen = item
                chosenCandidate = candidate
            }
        }
        return chosen
    }

    private fun isStrictlyBetterCandidate(
        candidate: Candidate,
        current: Candidate,
        wantedTitle: String,
        wantDur: Double,
    ): Boolean {
        val candidateExact = candidate.title?.let(::normalizedLyricsKey) == wantedTitle
        val currentExact = current.title?.let(::normalizedLyricsKey) == wantedTitle
        if (candidateExact != currentExact) return candidateExact

        if (wantDur > 0.0) {
            val candidateDistance = candidate.durationSec?.let { abs(it - wantDur) } ?: Double.MAX_VALUE
            val currentDistance = current.durationSec?.let { abs(it - wantDur) } ?: Double.MAX_VALUE
            if (candidateDistance != currentDistance) return candidateDistance < currentDistance
        }

        return false
    }

    private fun normalizedLyricsKey(value: String): String =
        value.lowercase().filter { it.isLetterOrDigit() }

    // --- URL safety ---

    fun isPublicHttps(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        if (uri.scheme != "https") return false
        val host = uri.host?.lowercase() ?: return false
        if (host.isEmpty()) return false
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local")) return false
        if (host.startsWith("[") || host.contains(':')) return false
        if (IPV4_REGEX.matches(host)) return false
        return true
    }

    // --- Parsers ---

    fun parseSimpMusic(json: String, dur: Double): LyricsPayload? {
        val root = parseObject(json) ?: return null
        val tracks = (root["data"] as? JsonArray)?.filterIsInstance<JsonObject>() ?: return null
        val durSecs = if (dur.isFinite()) dur.roundToLong() else 0L
        val matching = tracks.filter { track ->
            if (durSecs <= 0L) {
                true
            } else {
                val seconds = jsonSeconds(track)
                seconds != null && abs(seconds - durSecs) <= 10.0
            }
        }
        val track = matching.minByOrNull { item ->
            jsonSeconds(item)?.let { seconds -> abs(seconds - durSecs) } ?: Double.MAX_VALUE
        } ?: return null

        val richSync = strField(track, "richSyncLyrics")
        val synced = strField(track, "syncedLyrics")
        val plain = strField(track, "plainLyrics") ?: strField(track, "lyrics")
        if (richSync == null && synced == null && plain == null) return null
        return LyricsPayload(
            source = "SimpMusic",
            syncedLyrics = synced,
            plainLyrics = plain,
            richSyncJson = richSync,
        )
    }

    fun parseBini(json: String, q: LyricsQuery): Pair<LyricsPayload?, String?> {
        val root = parseObject(json) ?: return null to null
        val results = (root["results"] as? JsonArray)?.filterIsInstance<JsonObject>() ?: return null to null
        val result = best(results, ::candidateOf, q.title, q.artist, q.durationSec) ?: return null to null
        val isrc = strField(result, "isrc")?.trim()?.takeIf { it.isNotEmpty() }
        val inlineTtml = strField(result, "ttml")?.takeIf(::looksLikeTtml)
        if (inlineTtml != null) {
            return LyricsPayload(source = "BiniLyrics", isrc = isrc, ttml = inlineTtml) to null
        }
        val lyricsUrl = strField(result, "lyricsUrl")?.takeIf(::isPublicHttps)
        return null to lyricsUrl
    }

    fun parseLrcRed(json: String, q: LyricsQuery): String? {
        val root = parseElement(json) ?: return null
        val items = when (root) {
            is JsonObject -> (root["hits"] as? JsonArray)?.filterIsInstance<JsonObject>() ?: return null
            is JsonArray -> root.filterIsInstance<JsonObject>()
            else -> return null
        }
        val hit = best(items, ::candidateOf, q.title, q.artist, q.durationSec) ?: return null
        return strField(hit, "isrc")
    }

    fun parseBetter(json: String): LyricsPayload? {
        val root = parseObject(json) ?: return null
        val ttml = strField(root, "ttml")
        val synced = strField(root, "syncedLyrics") ?: strField(root, "karaoke")
        val plain = strField(root, "lyrics")
        if (ttml == null && synced == null && plain == null) return null
        return LyricsPayload(
            source = "BetterLyrics",
            ttml = ttml,
            syncedLyrics = synced,
            plainLyrics = plain,
        )
    }

    fun parseLyricsPlus(json: String): LyricsPayload? {
        val root = parseObject(json) ?: return null
        val ttml = strField(root, "ttml")
        val synced = strField(root, "syncedLyrics")
        val plain = strField(root, "lyrics")
        if (ttml == null && synced == null && plain == null) return null
        return LyricsPayload(
            source = "LyricsPlus",
            ttml = ttml,
            syncedLyrics = synced,
            plainLyrics = plain,
        )
    }

    fun parseUnison(json: String): LyricsPayload? {
        val root = parseObject(json) ?: return null
        val obj = root["data"] as? JsonObject ?: root
        val synced = strField(obj, "syncedLyrics")?.takeIf { it.isNotBlank() }
        if (synced != null) return LyricsPayload(source = "Unison", syncedLyrics = synced)
        val text = strField(obj, "lyrics")?.takeIf { it.isNotBlank() } ?: return null
        val format = (strField(obj, "format") ?: "").lowercase()
        if (format == "ttml" || looksLikeTtml(text)) {
            return LyricsPayload(source = "Unison", ttml = text)
        }
        val timed = format == "lrc" || text.trimStart().startsWith("[0")
        return if (timed) {
            LyricsPayload(source = "Unison", syncedLyrics = text)
        } else {
            LyricsPayload(source = "Unison", plainLyrics = text)
        }
    }

    fun pickLrclib(json: String, q: LyricsQuery): LyricsPayload? {
        val root = parseElement(json) ?: return null
        return when (root) {
            is JsonObject -> lrclibPayload(root)
            is JsonArray -> {
                val items = root.filterIsInstance<JsonObject>()
                val withSynced = items.filter { item ->
                    strField(item, "syncedLyrics")?.isNotBlank() == true
                }
                val chosen = best(withSynced, ::candidateOf, q.title, q.artist, q.durationSec)
                    ?: best(items, ::candidateOf, q.title, q.artist, q.durationSec)
                chosen?.let(::lrclibPayload)
            }
            else -> null
        }
    }

    fun youtubeLyricsBrowseId(nextJson: String): String? {
        val root = parseElement(nextJson) ?: return null
        val tabs = root.at(
            "contents",
            "singleColumnMusicWatchNextResultsRenderer",
            "tabbedRenderer",
            "watchNextTabbedResultsRenderer",
            "tabs",
        ) as? JsonArray ?: return null
        for (tab in tabs) {
            val renderer = tab.at("tabRenderer") as? JsonObject ?: continue
            if ((renderer["unselectable"] as? JsonPrimitive)?.contentOrNull == "true") continue
            val browseId = renderer.at("endpoint", "browseEndpoint", "browseId").asString() ?: continue
            if (browseId.startsWith("MPLY")) return browseId
        }
        return null
    }

    fun youtubeLyricsText(browseJson: String): String? {
        val root = parseElement(browseJson) ?: return null
        val contents = root.at("contents", "sectionListRenderer", "contents") as? JsonArray ?: return null
        val shelf = contents.firstNotNullOfOrNull { item ->
            item.at("musicDescriptionShelfRenderer") as? JsonObject
        } ?: return null
        val runs = shelf.at("description", "runs") as? JsonArray ?: return null
        val text = runs.joinToString("") { run -> run.at("text").asString().orEmpty() }.trim()
        return text.takeIf { it.isNotEmpty() }
    }

    // --- Fetch ---

    suspend fun fetch(
        q: LyricsQuery,
        order: List<String> = DEFAULT_ORDER,
        deadlineMs: Long = 6000,
    ): FetchOutcome = withContext(Dispatchers.Default) {
        val requested = if (order.isEmpty()) DEFAULT_ORDER else order.filter { it in DEFAULT_ORDER }
        var answered = false
        var found: LyricsPayload? = null
        withTimeoutOrNull(deadlineMs) {
            coroutineScope {
                val jobs = requested.map { name -> async { runProvider(name, q) } }
                for (job in jobs) {
                    val outcome: ProviderOutcome
                    try {
                        outcome = job.await()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        continue
                    }
                    answered = answered || outcome.answered
                    val payload = outcome.payload
                    if (payload != null) {
                        found = payload
                        break
                    }
                }
                jobs.forEach { it.cancel() }
            }
        }
        FetchOutcome(found, answered)
    }

    private suspend fun runProvider(name: String, q: LyricsQuery): ProviderOutcome = try {
        when (name) {
            "SimpMusic" -> simpmusic(q)
            "BiniLyrics" -> binilyrics(q)
            "lrc.red" -> lrcRed(q)
            "BetterLyrics" -> betterLyrics(q)
            "LyricsPlus" -> lyricsPlus(q)
            "Unison" -> unison(q)
            "LRCLIB" -> lrclib(q)
            "YouTube Music" -> youtubeMusic(q)
            else -> ProviderOutcome.NONE
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        ProviderOutcome.NONE
    }

    private suspend fun simpmusic(q: LyricsQuery): ProviderOutcome {
        val videoId = q.videoId?.trim()?.takeIf { it.isNotEmpty() } ?: return ProviderOutcome.NONE
        val res = request("https://api-lyrics.simpmusic.org/v1/$videoId") ?: return ProviderOutcome.NONE
        val replied = answered(res.code)
        if (res.code !in 200..299) return ProviderOutcome(null, replied)
        return ProviderOutcome(parseSimpMusic(res.body, q.durationSec), replied)
    }

    private suspend fun binilyrics(q: LyricsQuery): ProviderOutcome {
        val params = mutableListOf("track=${enc(q.title)}", "artist=${enc(q.artist)}")
        val dur = durString(q)
        if (dur.isNotEmpty()) params += "duration=$dur"
        val album = q.album.orEmpty()
        if (album.isNotEmpty()) params += "album=${enc(album)}"
        val res = request("https://lyrics-api.binimum.org/?" + params.joinToString("&"))
            ?: return ProviderOutcome.NONE
        val replied = answered(res.code)
        if (res.code !in 200..299) return ProviderOutcome(null, replied)

        val (inline, lyricsUrl) = parseBini(res.body, q)
        if (inline != null) return ProviderOutcome(inline, replied)
        if (lyricsUrl != null) {
            val page = request(lyricsUrl) ?: return ProviderOutcome(null, replied)
            val reached = replied || answered(page.code)
            if (page.code in 200..299 && looksLikeTtml(page.body)) {
                return ProviderOutcome(
                    LyricsPayload(source = "BiniLyrics", ttml = page.body),
                    reached,
                )
            }
            return ProviderOutcome(null, reached)
        }
        return ProviderOutcome(null, replied)
    }

    private suspend fun lrcRed(q: LyricsQuery): ProviderOutcome {
        val searchUrl = "https://lrc.red/search.json?q=${enc(q.title)}%20${enc(q.artist)}"
        val res = request(searchUrl) ?: return ProviderOutcome.NONE
        val replied = answered(res.code)
        if (res.code !in 200..299) return ProviderOutcome(null, replied)
        val isrc = parseLrcRed(res.body, q) ?: return ProviderOutcome(null, replied)
        val page = request("https://lrc.red/s/$isrc.ttml") ?: return ProviderOutcome(null, replied)
        val reached = replied || answered(page.code)
        if (page.code in 200..299 && looksLikeTtml(page.body)) {
            return ProviderOutcome(
                LyricsPayload(source = "lrc.red", isrc = isrc, ttml = page.body),
                reached,
            )
        }
        return ProviderOutcome(null, reached)
    }

    private suspend fun betterLyrics(q: LyricsQuery): ProviderOutcome {
        val params = mutableListOf("s=${enc(q.title)}", "a=${enc(q.artist)}")
        val dur = durString(q)
        if (dur.isNotEmpty()) params += "d=$dur"
        val album = q.album.orEmpty()
        if (album.isNotEmpty()) params += "al=${enc(album)}"
        val res = request("https://lyrics-api.boidu.dev/getLyrics?" + params.joinToString("&"))
            ?: return ProviderOutcome.NONE
        val replied = answered(res.code)
        if (res.code !in 200..299) return ProviderOutcome(null, replied)
        return ProviderOutcome(parseBetter(res.body), replied)
    }

    private suspend fun lyricsPlus(q: LyricsQuery): ProviderOutcome = coroutineScope {
        val remembered = lastLyricsPlusMirror
        val mirrors = buildList {
            if (remembered != null) add(remembered)
            for (mirror in LYRICS_PLUS_MIRRORS) {
                if (mirror !in this) add(mirror)
            }
        }
        val channel = Channel<Pair<String, ProviderOutcome>>(Channel.UNLIMITED)
        val jobs = mirrors.map { mirror ->
            launch {
                channel.send(mirror to lyricsPlusMirror(mirror, q))
            }
        }
        var replied = false
        var chosenMirror: String? = null
        var chosen: LyricsPayload? = null
        for (i in 0 until mirrors.size) {
            val (mirror, outcome) = channel.receive()
            replied = replied || outcome.answered
            if (outcome.payload != null) {
                chosenMirror = mirror
                chosen = outcome.payload
                break
            }
        }
        if (chosenMirror != null) lastLyricsPlusMirror = chosenMirror
        jobs.forEach { it.cancel() }
        ProviderOutcome(chosen, replied)
    }

    private suspend fun lyricsPlusMirror(mirror: String, q: LyricsQuery): ProviderOutcome {
        val params = mutableListOf("title=${enc(q.title)}", "artist=${enc(q.artist)}")
        val dur = durString(q)
        if (dur.isNotEmpty()) params += "duration=$dur"
        val album = q.album.orEmpty()
        if (album.isNotEmpty()) params += "album=${enc(album)}"
        val res = request("$mirror/v2/lyrics/get?" + params.joinToString("&"))
            ?: return ProviderOutcome.NONE
        val replied = answered(res.code)
        if (res.code !in 200..299) return ProviderOutcome(null, replied)
        return ProviderOutcome(parseLyricsPlus(res.body), replied)
    }

    private suspend fun unison(q: LyricsQuery): ProviderOutcome {
        val params = mutableListOf("song=${enc(q.title)}", "artist=${enc(q.artist)}")
        val dur = durString(q)
        if (dur.isNotEmpty()) params += "duration=$dur"
        val res = request("https://unison.boidu.dev/lyrics?" + params.joinToString("&"))
            ?: return ProviderOutcome.NONE
        val replied = answered(res.code)
        if (res.code !in 200..299) return ProviderOutcome(null, replied)
        return ProviderOutcome(parseUnison(res.body), replied)
    }

    private suspend fun lrclib(q: LyricsQuery): ProviderOutcome {
        var replied = false
        val durSecs = durSeconds(q)
        val album = q.album.orEmpty()
        if (album.isNotEmpty() && durSecs > 0) {
            val getUrl = "https://lrclib.net/api/get" +
                "?track_name=${enc(q.title)}" +
                "&artist_name=${enc(q.artist)}" +
                "&album_name=${enc(album)}" +
                "&duration=$durSecs"
            val res = request(getUrl)
            if (res != null) {
                replied = answered(res.code)
                if (res.code in 200..299) {
                    val payload = pickLrclib(res.body, q)
                    if (payload != null) return ProviderOutcome(payload, replied)
                }
            }
        }
        val searchUrl = "https://lrclib.net/api/search" +
            "?track_name=${enc(q.title)}" +
            "&artist_name=${enc(q.artist)}"
        val res = request(searchUrl) ?: return ProviderOutcome(null, replied)
        replied = replied || answered(res.code)
        if (res.code !in 200..299) return ProviderOutcome(null, replied)
        return ProviderOutcome(pickLrclib(res.body, q), replied)
    }

    private suspend fun youtubeMusic(q: LyricsQuery): ProviderOutcome {
        val videoId = q.videoId?.trim()?.takeIf { it.isNotEmpty() } ?: return ProviderOutcome.NONE
        val next = try {
            Ytm.post("next", buildJsonObject { put("videoId", videoId) }, cookie = null, authUser = null)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return ProviderOutcome.NONE
        }
        val browseId = youtubeLyricsBrowseId(next) ?: return ProviderOutcome(null, true)
        val browse = try {
            Ytm.post("browse", buildJsonObject { put("browseId", browseId) }, cookie = null, authUser = null)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return ProviderOutcome(null, true)
        }
        val text = youtubeLyricsText(browse)
        val payload = text?.let { LyricsPayload(source = "YouTube Music", plainLyrics = it) }
        return ProviderOutcome(payload, true)
    }

    // --- Helpers ---

    private suspend fun request(url: String): HttpResult? = try {
        get(url)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private fun answered(code: Int): Boolean = code in 200..299 || code == 404

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun durSeconds(q: LyricsQuery): Long =
        if (q.durationSec.isFinite()) q.durationSec.roundToLong() else 0L

    private fun durString(q: LyricsQuery): String {
        val seconds = durSeconds(q)
        return if (seconds > 0) seconds.toString() else ""
    }

    private fun looksLikeTtml(body: String): Boolean = body.contains("<tt") || body.contains("<p")

    private fun parseElement(json: String): JsonElement? =
        runCatching { Json.parseToJsonElement(json) }.getOrNull()

    private fun parseObject(json: String): JsonObject? = parseElement(json) as? JsonObject

    private fun strField(obj: JsonObject, key: String): String? {
        val primitive = obj[key] as? JsonPrimitive ?: return null
        return if (primitive.isString) primitive.content else null
    }

    private fun JsonElement?.asString(): String? {
        val primitive = this as? JsonPrimitive ?: return null
        return if (primitive.isString) primitive.content else null
    }

    private fun jsonSeconds(element: JsonElement?): Double? {
        val obj = element as? JsonObject ?: return null
        val field = obj["duration"] ?: obj["durationSeconds"] ?: return null
        val primitive = field as? JsonPrimitive ?: return null
        val content = primitive.contentOrNull ?: return null
        return content.toDoubleOrNull()
    }

    private fun firstString(obj: JsonObject, vararg keys: String): String? {
        for (key in keys) {
            val value = obj[key]
            if (value is JsonPrimitive && value.isString) return value.content
        }
        return null
    }

    private fun candidateOf(element: JsonElement): Candidate {
        val obj = element as? JsonObject ?: return Candidate(null, null, null)
        return Candidate(
            title = firstString(obj, "track_name", "title", "trackName"),
            artist = firstString(obj, "artist_name", "artist", "artistName"),
            durationSec = jsonSeconds(obj),
        )
    }

    private fun lrclibPayload(obj: JsonObject): LyricsPayload? {
        val instrumental = obj["instrumental"] as? JsonPrimitive
        if (instrumental?.contentOrNull == "true") {
            return LyricsPayload(source = "LRCLIB", instrumental = true)
        }
        val synced = strField(obj, "syncedLyrics")?.takeIf { it.isNotBlank() }
        val plain = strField(obj, "plainLyrics")?.takeIf { it.isNotBlank() }
        if (synced == null && plain == null) return null
        return LyricsPayload(source = "LRCLIB", syncedLyrics = synced, plainLyrics = plain)
    }

    private fun JsonElement?.at(vararg path: Any): JsonElement? {
        var current = this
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
}
