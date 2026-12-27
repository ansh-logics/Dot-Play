package com.anshbhatt.dotmusic.android.ui

import com.anshbhatt.dotmusic.android.data.Song
import org.junit.Assert.assertEquals
import org.junit.Test

class SongMenuTest {
    private fun song(artist: String) = Song("abc123", "u", "Night Swim", artist, 200, null)

    @Test
    fun everyCreditedArtistGetsALineUpToThree() {
        assertEquals(listOf("Low Harbour"), artistsToOpen("Low Harbour"))
        assertEquals(listOf("Ida Morrow", "Pier Eleven"), artistsToOpen("Ida Morrow & Pier Eleven"))
        assertEquals(listOf("A", "B", "C"), artistsToOpen("A, B, C, D"))
        assertEquals(emptyList<String>(), artistsToOpen(""))
    }

    @Test
    fun sharedTextNamesTheSongAndLinksToIt() {
        assertEquals("Night Swim by Low Harbour\nhttps://music.youtube.com/watch?v=abc123", shareText(song("Low Harbour")))
        assertEquals("Night Swim\nhttps://music.youtube.com/watch?v=abc123", shareText(song("")))
    }
}
