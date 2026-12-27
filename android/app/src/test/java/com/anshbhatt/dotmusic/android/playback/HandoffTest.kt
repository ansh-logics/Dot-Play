package com.anshbhatt.dotmusic.android.playback

import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.data.link.RemoteNowPlaying
import com.anshbhatt.dotmusic.android.data.link.RemoteQueueItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HandoffTest {

    @Test
    fun deviceNames() {
        assertEquals("This phone", Handoff.deviceName(Device.Phone))
        assertEquals("Your Mac", Handoff.deviceName(Device.Computer("mac")))
        assertEquals("Your PC", Handoff.deviceName(Device.Computer("pc")))
        assertEquals("Your computer", Handoff.deviceName(Device.Computer(null)))
        assertEquals("Your computer", Handoff.deviceName(Device.Computer("linux")))
    }

    @Test
    fun nowPlayingBecomesASong() {
        val np = RemoteNowPlaying(
            "Never Gonna Give You Up",
            "Rick Astley",
            "Whenever You Need Somebody",
            212.4,
            10.0,
            true,
            1.0,
            "https://img.example/art.jpg",
            "dQw4w9WgXcQ",
            0L,
        )
        val song = Handoff.nowPlayingToSong(np)
        assertNotNull(song)
        assertEquals("dQw4w9WgXcQ", song!!.videoId)
        assertEquals("https://music.youtube.com/watch?v=dQw4w9WgXcQ", song.url)
        assertEquals("Never Gonna Give You Up", song.title)
        assertEquals("Rick Astley", song.artist)
        assertEquals(212L, song.durationSec)
        assertEquals("https://img.example/art.jpg", song.thumbnail)

        val nullIdNp = RemoteNowPlaying(
            "Title",
            "Artist",
            "Album",
            100.0,
            0.0,
            false,
            1.0,
            null,
            null,
            0L,
        )
        assertNull(Handoff.nowPlayingToSong(nullIdNp))

        val blankIdNp = RemoteNowPlaying(
            "Title",
            "Artist",
            "Album",
            100.0,
            0.0,
            false,
            1.0,
            null,
            "",
            0L,
        )
        assertNull(Handoff.nowPlayingToSong(blankIdNp))
    }

    @Test
    fun upcomingBecomesSongs() {
        val items = listOf(
            RemoteQueueItem("id111111111", "First", "Artist A", "https://img.example/1.jpg"),
            RemoteQueueItem("", "Missing", "Artist B", "https://img.example/2.jpg"),
            RemoteQueueItem("id333333333", "Third", "Artist C", "https://img.example/3.jpg"),
        )
        val songs = Handoff.upcomingToSongs(items)
        assertEquals(2, songs.size)

        assertEquals("id111111111", songs[0].videoId)
        assertEquals("First", songs[0].title)
        assertEquals("Artist A", songs[0].artist)
        assertEquals(0L, songs[0].durationSec)
        assertEquals("https://img.example/1.jpg", songs[0].thumbnail)

        assertEquals("id333333333", songs[1].videoId)
        assertEquals("Third", songs[1].title)
        assertEquals("Artist C", songs[1].artist)
        assertEquals(0L, songs[1].durationSec)
        assertEquals("https://img.example/3.jpg", songs[1].thumbnail)
    }

    @Test
    fun songBecomesARemoteTrack() {
        val song = Song(
            "dQw4w9WgXcQ",
            "https://music.youtube.com/watch?v=dQw4w9WgXcQ",
            "Never Gonna Give You Up",
            "Rick Astley",
            212L,
            "https://img.example/thumb.jpg",
        )
        val remote = Handoff.toRemoteTrack(song)
        assertEquals("dQw4w9WgXcQ", remote.videoId)
        assertEquals("Never Gonna Give You Up", remote.title)
        assertEquals("Rick Astley", remote.artist)
        assertEquals("https://img.example/thumb.jpg", remote.thumbnailUrl)
        assertEquals(212.0, remote.duration!!, 0.0)
    }

    @Test
    fun queuePlanTakesTheRestCapped() {
        val songs = (0 until 40).map { i ->
            val id = "vid_%07d".format(i)
            Song(id, "https://music.youtube.com/watch?v=$id", "Song $i", "Artist $i", 180L, null)
        }

        val plan = Handoff.queuePlan(songs, 3)
        assertNotNull(plan)
        assertEquals(songs[3], plan!!.first)
        assertEquals(Handoff.QUEUE_CAP, plan.second.size)
        assertEquals(songs.subList(4, 29), plan.second)

        val lastPlan = Handoff.queuePlan(songs, 39)
        assertNotNull(lastPlan)
        assertEquals(songs[39], lastPlan!!.first)
        assertTrue(lastPlan.second.isEmpty())

        assertNull(Handoff.queuePlan(songs, 40))
        assertNull(Handoff.queuePlan(songs, -1))

        val withDupes = listOf(
            song("id0"),
            song("id1"),
            song("id2"),
            song("id3"),
            song("id4"),
            song("id3"),
            song("id4"),
            song("id7"),
        )
        val dedupPlan = Handoff.queuePlan(withDupes, 3)
        assertNotNull(dedupPlan)
        assertEquals(withDupes[3], dedupPlan!!.first)
        assertEquals(listOf(withDupes[4], withDupes[7]), dedupPlan.second)
    }

    @Test
    fun remoteVideoIdCheck() {
        assertTrue(Handoff.isRemoteVideoId("dQw4w9WgXcQ"))
        assertFalse(Handoff.isRemoteVideoId("short"))
        assertFalse(Handoff.isRemoteVideoId("dQw4w9WgXc!"))
    }

    private fun song(id: String) = Song(
        id,
        "https://music.youtube.com/watch?v=$id",
        "Title $id",
        "Artist $id",
        120L,
        null,
    )
}
