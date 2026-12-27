package com.anshbhatt.dotmusic.android.data.scrobble

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToLong

@Serializable
data class Listen(
    val artist: String,
    val track: String,
    val album: String? = null,
    val durationSec: Long? = null,
    val startedAt: Long,
    val videoId: String? = null,
) {
    fun isValid(): Boolean = artist.isNotBlank() && track.isNotBlank() && startedAt > 0L
}

@Serializable
data class Pending(
    val listen: Listen,
    val lastfm: Boolean,
)

object Scrobble {
    const val MIN_SONG_S = 30.0
    const val MAX_THRESHOLD_S = 240.0
    const val QUEUE_MAX = 1000
    const val BATCH = 50
    private const val MAX_STEP_S = 2.0

    private val trackTagRegex = Regex(
        """\s*[(\[](official\s*(music\s*)?(video|audio|lyric\s*video|visualizer)?|audio|lyrics?|remastered|hd|4k|extended|clean\s*version|hq|full\s*song)[)\]]""",
        RegexOption.IGNORE_CASE,
    )
    private val trackDashOfficialRegex = Regex(
        """\s*-\s*official\s*(music\s*)?(video|audio).*""",
        RegexOption.IGNORE_CASE,
    )
    private val fromBracketRegex = Regex(
        """\s*[(\[]\s*from\b[^)\]]*[)\]]""",
        RegexOption.IGNORE_CASE,
    )
    private val officialBracketRegex = Regex(
        """\s*[(\[]\s*official\b[^)\]]*\b(video|audio|visualizer)\b[^)\]]*[)\]]""",
        RegexOption.IGNORE_CASE,
    )
    private val multiSpaceRegex = Regex("""\s{2,}""")
    private val artistSplitRegex = Regex("""[•·|/\\]""")
    private val topicSuffixRegex = Regex("""\s*-\s*Topic""", RegexOption.IGNORE_CASE)

    private val jsonFormat = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    internal const val TRACKER_MAX_STEP_S = MAX_STEP_S

    fun threshold(durationSec: Double): Double? {
        if (!(durationSec > 0.0)) return MAX_THRESHOLD_S
        if (durationSec <= MIN_SONG_S) return null
        return min(durationSec / 2.0, MAX_THRESHOLD_S)
    }

    fun cleanTitle(title: String): String {
        if (title.isEmpty()) return ""
        val trackCleaned = title
            .replace(trackTagRegex, "")
            .replace(trackDashOfficialRegex, "")
            .trim()
        val displayCleaned = trackCleaned
            .replace(fromBracketRegex, "")
            .replace(officialBracketRegex, "")
            .replace(multiSpaceRegex, " ")
            .trim()
        return displayCleaned.ifEmpty { title.trim() }
    }

    fun cleanArtist(artist: String): String {
        if (artist.isEmpty()) return ""
        val base = artist
            .split(artistSplitRegex, limit = 2)[0]
            .replace(topicSuffixRegex, "")
            .trim()
        return base.ifEmpty { artist.trim() }
    }

    fun buildListen(
        title: String,
        artist: String,
        durationSec: Double,
        startedAt: Double,
        videoId: String?,
    ): Listen = Listen(
        artist = cleanArtist(artist),
        track = cleanTitle(title),
        album = null,
        durationSec = if (durationSec > 0.0 && durationSec.isFinite()) durationSec.roundToLong() else null,
        startedAt = if (startedAt.isFinite()) floor(startedAt).toLong() else 0L,
        videoId = videoId,
    )

    fun enqueue(queue: List<Pending>, p: Pending): List<Pending> {
        if (!p.lastfm || !p.listen.isValid()) return queue
        val next = queue + p
        return if (next.size > QUEUE_MAX) next.drop(next.size - QUEUE_MAX) else next
    }

    fun batch(queue: List<Pending>): List<Listen> =
        queue.asSequence()
            .filter { it.lastfm }
            .map { it.listen }
            .take(BATCH)
            .toList()

    fun markSent(queue: List<Pending>, sent: List<Listen>): List<Pending> {
        if (sent.isEmpty() || queue.isEmpty()) return queue
        val remaining = queue.toMutableList()
        for (listen in sent) {
            val index = remaining.indexOfFirst { it.listen == listen }
            if (index >= 0) {
                remaining.removeAt(index)
            }
        }
        return remaining
    }

    fun encodeQueue(q: List<Pending>): String = jsonFormat.encodeToString(q)

    fun decodeQueue(json: String?): List<Pending> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            jsonFormat.decodeFromString<List<Pending>>(json)
        } catch (_: Exception) {
            emptyList()
        }
    }
}

class ListenTracker {
    private var last: Double? = null

    var heard: Double = 0.0
        private set

    fun update(position: Double, playing: Boolean): Boolean {
        if (!position.isFinite()) return false
        val prev = last
        last = position
        if (prev == null) return false
        if (position < 1.5 && prev > 10.0) {
            heard = 0.0
            return true
        }
        val step = position - prev
        if (playing && step > 0.0 && step <= Scrobble.TRACKER_MAX_STEP_S) {
            heard += step
        }
        return false
    }

    fun reset() {
        last = null
        heard = 0.0
    }
}
