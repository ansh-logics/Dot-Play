package com.anshbhatt.dotmusic.android.data.lyrics

import android.content.Context
import android.content.SharedPreferences
import com.anshbhatt.dotmusic.android.local.PhoneId
import com.anshbhatt.dotmusic.android.local.PhoneLyrics
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

data class CacheEntry(val fetchedAt: Long, val payload: LyricsPayload?)

object LyricsStore {

    const val MISS_TTL_MS = 3L * 24 * 3600 * 1000
    const val MAX_FILES = 3000

    private const val MAX_OFFSETS = 500
    private const val OFFSET_STEP = 0.1
    private const val MAX_OFFSET = 5.0
    private const val CACHE_DIR_NAME = "lyrics_cache_v3"
    // v2 could hold a wrong match picked when the song length was unknown; drop it.
    private const val OLD_CACHE_DIR_NAME = "lyrics_cache_v2"
    private const val PREFS_NAME = "dot_lyrics"
    private const val KEY_OFFSETS = "offsets"
    private const val PRUNE_EVERY = 50

    /** How long to look for words with times when a song already has some without. */
    private const val PATIENCE_MS = 6_000L

    private val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")

    private val _offsets = MutableStateFlow<Map<String, Double>>(emptyMap())
    val offsets: StateFlow<Map<String, Double>> = _offsets.asStateFlow()
    private val offsetLock = Any()

    @Volatile
    private var cacheDir: File? = null

    @Volatile
    private var prefs: SharedPreferences? = null

    private val writes = AtomicInteger(0)

    // --- Pure functions ---

    fun encodeEntry(e: CacheEntry): String = buildJsonObject {
        put("fetchedAt", e.fetchedAt)
        val payload = e.payload
        if (payload == null) {
            put("payload", JsonNull)
        } else {
            put("payload", buildJsonObject {
                put("source", payload.source)
                payload.isrc?.let { put("isrc", it) }
                payload.ttml?.let { put("ttml", it) }
                payload.syncedLyrics?.let { put("syncedLyrics", it) }
                payload.plainLyrics?.let { put("plainLyrics", it) }
                payload.richSyncJson?.let { put("richSyncJson", it) }
                if (payload.instrumental) put("instrumental", true)
            })
        }
    }.toString()

    fun decodeEntry(json: String?): CacheEntry? {
        if (json == null) return null
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() as? JsonObject ?: return null
        val fetchedAt = (root["fetchedAt"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: return null
        val payload = (root["payload"] as? JsonObject)?.let(::decodePayload)
        return CacheEntry(fetchedAt = fetchedAt, payload = payload)
    }

    private fun decodePayload(obj: JsonObject): LyricsPayload? {
        val source = str(obj, "source") ?: return null
        return LyricsPayload(
            source = source,
            isrc = str(obj, "isrc"),
            ttml = str(obj, "ttml"),
            syncedLyrics = str(obj, "syncedLyrics"),
            plainLyrics = str(obj, "plainLyrics"),
            richSyncJson = str(obj, "richSyncJson"),
            instrumental = (obj["instrumental"] as? JsonPrimitive)?.contentOrNull == "true",
        )
    }

    private fun str(obj: JsonObject, key: String): String? {
        val primitive = obj[key] as? JsonPrimitive ?: return null
        return if (primitive.isString) primitive.content else null
    }

    fun isUsable(e: CacheEntry, now: Long): Boolean =
        e.payload != null || now - e.fetchedAt < MISS_TTL_MS

    fun cacheKey(videoId: String?, title: String, artist: String): String {
        val vid = videoId?.trim()
        if (vid != null && VIDEO_ID_REGEX.matches(vid)) return vid
        val input = title.trim().lowercase() + "\n" + artist.trim().lowercase()
        val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
        return "q-" + digest.joinToString("") { "%02x".format(it) }
    }

    fun clampOffset(v: Double): Double {
        if (!v.isFinite()) return 0.0
        val stepped = Math.round(v / OFFSET_STEP) * OFFSET_STEP
        val clamped = stepped.coerceIn(-MAX_OFFSET, MAX_OFFSET)
        val clean = Math.round(clamped * 10.0) / 10.0
        return if (clean == 0.0) 0.0 else clean
    }

    fun formatOffset(v: Double): String {
        val clamped = clampOffset(v)
        if (clamped == 0.0) return "0.0 s"
        val sign = if (clamped > 0) "+" else "\u2212"
        return sign + String.format(Locale.ROOT, "%.1f", abs(clamped)) + " s"
    }

    fun setOffset(map: Map<String, Double>, key: String, v: Double): Map<String, Double> {
        val next = LinkedHashMap<String, Double>(map)
        next.remove(key)
        val clamped = clampOffset(v)
        if (clamped != 0.0) next[key] = clamped
        if (next.size <= MAX_OFFSETS) return next
        val drop = next.size - MAX_OFFSETS
        val trimmed = LinkedHashMap<String, Double>()
        var skipped = 0
        for ((k, value) in next) {
            if (skipped < drop) {
                skipped++
                continue
            }
            trimmed[k] = value
        }
        return trimmed
    }

    fun encodeOffsets(map: Map<String, Double>): String = buildJsonObject {
        for ((key, value) in map) put(key, value)
    }.toString()

    fun decodeOffsets(json: String?): Map<String, Double> {
        if (json == null) return emptyMap()
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() as? JsonObject
            ?: return emptyMap()
        val out = LinkedHashMap<String, Double>()
        for ((key, element) in root) {
            val primitive = element as? JsonPrimitive ?: continue
            if (primitive.isString) continue
            val value = primitive.contentOrNull?.toDoubleOrNull() ?: continue
            if (!value.isFinite() || value == 0.0) continue
            val clamped = clampOffset(value)
            if (clamped != 0.0) out[key] = clamped
        }
        return out
    }

    // --- Android glue ---

    fun init(context: Context) {
        if (cacheDir != null) return
        synchronized(this) {
            if (cacheDir != null) return
            val app = context.applicationContext ?: context
            cacheDir = File(app.filesDir, CACHE_DIR_NAME)
            runCatching { File(app.filesDir, OLD_CACHE_DIR_NAME).deleteRecursively() }
            val preferences = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = preferences
            _offsets.value = decodeOffsets(preferences.getString(KEY_OFFSETS, null))
        }
    }

    fun offsetFor(key: String): Double = _offsets.value[key] ?: 0.0

    fun changeOffset(key: String, delta: Double) {
        synchronized(offsetLock) {
            val current = _offsets.value
            val updated = setOffset(current, key, (current[key] ?: 0.0) + delta)
            _offsets.value = updated
            prefs?.edit()?.putString(KEY_OFFSETS, encodeOffsets(updated))?.apply()
        }
    }

    suspend fun lyricsFor(q: LyricsQuery): LyricsPayload? =
        if (PhoneId.isSong(q.videoId)) forPhoneSong(q) else fetched(q)

    /**
     * A song on this phone can have its words in its file, so they are there without internet. Words
     * without times are only used when nobody has them with times.
     */
    private suspend fun forPhoneSong(q: LyricsQuery): LyricsPayload? = withContext(Dispatchers.IO) {
        val own = PhoneLyrics.of(q.videoId)
        if (own?.syncedLyrics != null || q.artist.isBlank()) return@withContext own
        val asked: suspend () -> LyricsPayload? = { fetched(q.copy(videoId = null)) }
        if (own == null) return@withContext asked()
        val found = withTimeoutOrNull(PATIENCE_MS) {
            try {
                asked()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        found?.takeIf { it.syncedLyrics != null || it.ttml != null || it.richSyncJson != null } ?: own
    }

    private suspend fun fetched(q: LyricsQuery): LyricsPayload? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val key = cacheKey(q.videoId, q.title, q.artist)
        val dir = cacheDir
        val file = dir?.let { File(it, "$key.json") }

        if (file != null && file.isFile) {
            val cached = runCatching { file.readText() }.getOrNull()?.let(::decodeEntry)
            if (cached != null && isUsable(cached, now)) {
                return@withContext cached.payload
            }
        }

        val outcome = LyricsProviders.fetch(q)
        val payload = outcome.payload
        if (file != null && dir != null && (payload != null || outcome.answered)) {
            writeEntry(dir, file, CacheEntry(fetchedAt = now, payload = payload))
            if (writes.incrementAndGet() % PRUNE_EVERY == 0) prune(dir)
        }
        payload
    }

    private fun writeEntry(dir: File, file: File, entry: CacheEntry) {
        try {
            if (!dir.exists()) dir.mkdirs()
            val encoded = encodeEntry(entry)
            val temp = File.createTempFile(file.name, ".tmp", dir)
            temp.writeText(encoded)
            if (!temp.renameTo(file)) {
                file.writeText(encoded)
                temp.delete()
            }
        } catch (_: Exception) {
            // Cache write failures are not fatal: the fetch result is still returned.
        }
    }

    private fun prune(dir: File) {
        val files = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".json") } ?: return
        if (files.size <= MAX_FILES) return
        val sorted = files.sortedBy { it.lastModified() }
        val excess = sorted.size - MAX_FILES
        for (i in 0 until excess) {
            runCatching { sorted[i].delete() }
        }
    }
}
