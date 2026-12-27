package com.anshbhatt.dotmusic.android.data

import android.net.Uri
import com.anshbhatt.dotmusic.android.data.innertube.StreamResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfoItem

data class Song(
    val videoId: String,
    val url: String,
    val title: String,
    val artist: String,
    val durationSec: Long,
    val thumbnail: String?,
)

object MusicRepository {

    suspend fun search(query: String): List<Song> = withContext(Dispatchers.IO) {
        StreamResolver.ensureNewPipeInitialized()
        val yt = ServiceList.YouTube
        val extractor = yt.getSearchExtractor(
            query,
            listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS),
            "",
        )
        extractor.fetchPage()
        extractor.initialPage.items
            .filterIsInstance<StreamInfoItem>()
            .mapNotNull { item ->
                val videoId = extractVideoId(item.url) ?: return@mapNotNull null
                Song(
                    videoId = videoId,
                    url = item.url,
                    title = item.name,
                    artist = item.uploaderName ?: "",
                    durationSec = item.duration,
                    thumbnail = item.thumbnails.maxByOrNull { it.height }?.url,
                )
            }
    }

    private fun extractVideoId(url: String): String? {
        val parsed = runCatching { Uri.parse(url) }.getOrNull() ?: return null
        parsed.getQueryParameter("v")?.takeIf { it.isNotBlank() }?.let { return it }
        if (parsed.host?.contains("youtu.be") == true) {
            return parsed.lastPathSegment?.takeIf { it.isNotBlank() }
        }
        return null
    }
}
