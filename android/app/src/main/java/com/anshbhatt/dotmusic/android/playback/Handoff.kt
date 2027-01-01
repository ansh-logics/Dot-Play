package com.anshbhatt.dotmusic.android.playback

import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.data.link.RemoteNowPlaying
import com.anshbhatt.dotmusic.android.data.link.RemoteQueueItem
import com.anshbhatt.dotmusic.android.data.link.RemoteSearchResult
import com.anshbhatt.dotmusic.android.local.PhoneId

sealed interface Device {
    val id: String

    data object Phone : Device {
        override val id: String = "phone"
    }

    data class Computer(val os: String?) : Device {
        override val id: String = "computer"
    }
}

object Handoff {
    const val QUEUE_CAP = 25

    private val VIDEO_ID_REGEX = Regex("^[\\w-]{11}$")

    fun deviceName(device: Device): String = when (device) {
        Device.Phone -> "This phone"
        is Device.Computer -> when (device.os?.lowercase()) {
            "mac" -> "Your Mac"
            "pc" -> "Your PC"
            else -> "Your computer"
        }
    }

    fun nowPlayingToSong(np: RemoteNowPlaying): Song? {
        val id = np.videoId?.takeIf { it.isNotBlank() } ?: return null
        return Song(
            videoId = id,
            url = "https://music.youtube.com/watch?v=$id",
            title = np.title,
            artist = np.artist,
            durationSec = np.duration.toLong().coerceAtLeast(0L),
            thumbnail = np.artworkUrl,
        )
    }

    fun upcomingToSongs(items: List<RemoteQueueItem>): List<Song> =
        items.mapNotNull { item ->
            if (item.videoId.isBlank()) return@mapNotNull null
            Song(
                videoId = item.videoId,
                url = "https://music.youtube.com/watch?v=${item.videoId}",
                title = item.title,
                artist = item.artist,
                durationSec = 0L,
                thumbnail = item.thumb,
            )
        }

    fun toRemoteTrack(song: Song): RemoteSearchResult =
        RemoteSearchResult(
            videoId = song.videoId,
            title = song.title,
            artist = song.artist,
            thumbnailUrl = song.thumbnail,
            duration = song.durationSec.takeIf { it > 0L }?.toDouble(),
        )

    fun queuePlan(songs: List<Song>, index: Int): Pair<Song, List<Song>>? {
        if (index !in songs.indices) return null
        val first = songs[index]
        val seen = HashSet<String>().apply { add(first.videoId) }
        val rest = ArrayList<Song>(minOf(QUEUE_CAP, songs.size - index - 1))
        for (i in (index + 1) until songs.size) {
            val s = songs[i]
            if (PhoneId.isSong(s.videoId)) continue // A file on this phone can't be played anywhere else.
            if (seen.add(s.videoId)) {
                rest.add(s)
                if (rest.size >= QUEUE_CAP) break
            }
        }
        return first to rest
    }

    fun isRemoteVideoId(videoId: String): Boolean = VIDEO_ID_REGEX.matches(videoId)
}
