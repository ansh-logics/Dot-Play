package com.anshbhatt.dotmusic.android.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.os.SystemClock
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.anshbhatt.dotmusic.android.data.Radio
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.data.lyrics.LyricRow
import com.anshbhatt.dotmusic.android.data.lyrics.LyricsParse
import com.anshbhatt.dotmusic.android.data.lyrics.LyricsQuery
import com.anshbhatt.dotmusic.android.data.lyrics.LyricsStore
import com.anshbhatt.dotmusic.android.ui.thumb
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Something that has to be loaded for the song that is on: its cover, its words. Waiting for it
 * can be given up without giving up the loading. Main thread only.
 */
internal class ForSong<T : Any>(private val scope: CoroutineScope, private val load: suspend (Song) -> T?) {
    private var song: Song? = null
    private var job: Job? = null
    private var triedAt = 0L

    /** Null while it loads, and when there is none. */
    var value: T? = null
        private set

    val loading: Boolean get() = job?.isActive == true

    /** Starts loading for [next] unless that has been done. What couldn't be loaded is tried again after a while. */
    fun want(next: Song?) {
        val now = SystemClock.elapsedRealtime()
        if (next == song && (value != null || loading || now - triedAt < TRY_AGAIN_MS)) return
        job?.cancel()
        value = null
        song = next
        triedAt = now
        job = next?.let {
            scope.launch {
                value = try {
                    load(it)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    /** Waits until it is there or can't be had, but no longer than [ms]. */
    suspend fun await(ms: Long) {
        withTimeoutOrNull(ms) { job?.join() }
    }

    private companion object {
        const val TRY_AGAIN_MS = 30_000L
    }
}

/**
 * A song's cover. The last one is kept in a file of our own: a widget has to be drawn again after
 * a restart too, without a connection and with the image cache emptied.
 */
internal suspend fun loadCover(context: Context, song: Song): WidgetArt? = withContext(Dispatchers.IO) {
    // The size the player asks for, so it is nearly always on the phone already.
    val url = thumb(song.thumbnail, 800) ?: return@withContext null
    val file = File(File(context.filesDir, "widgets"), "${Integer.toHexString(url.hashCode())}.jpg")
    val kept = if (file.isFile) BitmapFactory.decodeFile(file.path) else null
    val cover = kept ?: fetchCover(context, url)?.also { keep(it, file) }
    cover?.let(::WidgetArt)
}

private suspend fun fetchCover(context: Context, url: String): Bitmap? {
    val request = ImageRequest.Builder(context)
        .data(url)
        .size(COVER_PX)
        .allowHardware(false)
        .memoryCachePolicy(CachePolicy.DISABLED)
        .build()
    return (context.imageLoader.execute(request).drawable as? BitmapDrawable)?.bitmap
}

private fun keep(cover: Bitmap, file: File) {
    try {
        val dir = file.parentFile ?: return
        dir.mkdirs()
        // Written next to it first: a picture cut off half way must never be read.
        val part = File.createTempFile("cover", ".part", dir)
        part.outputStream().use { cover.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        dir.listFiles()?.filter { it != part }?.forEach { it.delete() }
        part.renameTo(file)
    } catch (_: IOException) {
        // Then it is loaded again next time.
    }
}

private const val COVER_PX = 720

/** A song's words with their times; null when there are none, or only without times. */
internal suspend fun loadWords(song: Song): List<LyricRow>? {
    val length = song.durationSec.toDouble()
    val query = LyricsQuery(song.videoId, Radio.cleanTitle(song.title), Radio.primaryArtist(song.artist), null, length)
    val payload = LyricsStore.lyricsFor(query) ?: return null
    return withContext(Dispatchers.Default) {
        LyricsParse.buildRows(LyricsParse.process(payload, length)).takeIf { singingAt(it, 0.0) != null }
    }
}

/** The state with the words of its moment; as it is when there are none. */
internal fun WidgetState.singing(rows: List<LyricRow>?): WidgetState = if (rows == null) this else copy(singing = singingAt(rows, wordSeconds))

/**
 * Where in its words the song is, with the shift its listener chose in the player. A little ahead:
 * it takes a moment until a picture is on the screen.
 */
internal val WidgetState.wordSeconds: Double
    get() {
        val shift = song?.let { LyricsStore.offsetFor(LyricsStore.cacheKey(it.videoId, it.title, it.artist)) } ?: 0.0
        return (positionMs + 150L) / 1000.0 + shift
    }
