package com.anshbhatt.dotmusic.android.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneLibraryTest {
    private var next = 0L

    private fun file(
        title: String,
        artist: String = "",
        album: String = "Music",
        albumNumber: Long = 1,
        albumArtist: String = "",
        track: Int = 0,
        year: Int = 0,
        ms: Long = 200_000,
        added: Long = 0,
        fileName: String = "$title.mp3",
        folder: String = "Music/",
    ) = PhoneFile(++next, title, artist, album, albumNumber, albumArtist, track, year, ms, added, fileName, folder)

    private fun read(fileName: String, title: String = fileName.substringBeforeLast('.'), artist: String = "<unknown>") =
        PhoneTags.read(file(title, artist, fileName = fileName)).let { it.title to it.artist }

    @Test fun idsAreTheirOwn() {
        assertEquals(42L, PhoneId.songNumber("phone:42"))
        assertFalse(PhoneId.isSong("dQw4w9WgXcQ"))
        assertFalse(PhoneId.isSong("phone-album:42"))
        assertFalse(PhoneId.isSong(PhoneId.EVERYTHING))
        assertFalse(PhoneId.isSong(null))
        assertTrue(PhoneId.isAlbum(PhoneId.album(7)))
        assertEquals("Low Harbour", PhoneId.artistName(PhoneId.artist(" Low Harbour ")))
        assertEquals(42L, PhoneId.addressNumber(PhoneId.address(42)))
        assertNull(PhoneId.addressNumber("https://lh3.googleusercontent.com/42"))
    }

    @Test fun aFileNameTellsWhatTheFileDoesNot() {
        assertEquals("Night Swim" to "Low Harbour", read("03 - Low Harbour - Night Swim.mp3"))
        assertEquals("Night Swim" to "Low Harbour", read("Low_Harbour_-_Night_Swim.m4a"))
        assertEquals("Night Swim" to "", read("03. Night Swim.flac"))
        assertEquals("Night Swim" to "", read("03 Night Swim.flac"))
        assertEquals("99 Luftballons" to "", read("99 Luftballons.mp3"))
        assertEquals("007 Theme" to "", read("007 Theme.mp3"))
        assertEquals("24-7 Love" to "", read("24-7 Love.mp3"))
        // The artist is known, so the name is not cut at the line.
        assertEquals("Night Swim" to "Low Harbour", read("Low Harbour - Night Swim.mp3", artist = "Low Harbour"))
        // A real title is left alone, whatever the file is called.
        assertEquals("1999 - Live" to "Low Harbour", read("track.mp3", title = "1999 - Live", artist = "Low Harbour"))
        assertEquals("One, Two" to "Low Harbour, Oona Vale", read("x.mp3", title = "One, Two", artist = "Low Harbour; Oona Vale"))
    }

    @Test fun voiceMessagesAreNotMusic() {
        val library = PhoneLibrary(
            listOf(
                file("Song", folder = "Music/"),
                file("Short", ms = 9_000),
                file("AUD-20260101-WA0001", folder = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Audio/"),
                file("Sent song", artist = "Low Harbour", folder = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Audio/"),
                file("Call with mum", folder = "Recordings/Call Recordings/"),
                file("Length unknown", artist = "Low Harbour", ms = 0),
            ),
        )
        assertEquals(listOf("Length unknown", "Sent song", "Song"), library.songs.map { it.title })
    }

    @Test fun songsStandInOrder() {
        val library = PhoneLibrary(listOf(file("éclair", added = 3), file("The Dock", added = 9), file("Zoo", added = 1), file("apple", added = 5), file("22", added = 7)))
        assertEquals(listOf("apple", "The Dock", "éclair", "Zoo", "22"), library.songs.map { it.title })
        assertEquals(listOf("The Dock", "22", "apple", "éclair", "Zoo"), library.newest.map { it.title })
        val song = library.songs.first()
        assertEquals("phone:4", song.videoId)
        assertEquals(PhoneId.address(4), song.thumbnail)
        assertEquals(200L, song.durationSec)
    }

    @Test fun albumsKeepTheirOrder() {
        val library = PhoneLibrary(
            listOf(
                file("Two", "Low Harbour", "Blue Hour", 5, track = 2, year = 2024),
                file("Second disc", "Low Harbour", "Blue Hour", 5, track = 2001, year = 2024),
                file("One", "Low Harbour feat. Oona Vale", "Blue Hour", 5, track = 1, year = 2024),
                file("Loose", "Ida Morrow", "Download", 6, folder = "Download/"),
                file("Looser", "Pier Eleven", "Download", 6, folder = "Download/"),
            ),
        )
        assertEquals(listOf("Blue Hour"), library.albums.map { it.title })
        assertEquals("Low Harbour • 2024", library.albums.single().subtitle)
        val page = library.albumPage(library.albums.single().id)!!
        assertEquals(listOf("One", "Two", "Second disc"), page.tracks.map { it.title })
        assertEquals("Low Harbour", page.author)
        assertNull(library.albumPage(PhoneId.album(6)))
    }

    @Test fun manyArtistsMakeACompilation() {
        val library = PhoneLibrary(
            listOf(
                file("A", "Low Harbour", "Hits", 5, track = 1),
                file("B", "Oona Vale", "Hits", 5, track = 2),
                file("C", "Pier Eleven", "Named", 6, albumArtist = "Ida Morrow"),
            ),
        )
        assertEquals(listOf("Various artists", "Ida Morrow"), library.albums.map { it.subtitle })
    }

    @Test fun everyoneOnASongHasAPage() {
        val library = PhoneLibrary(
            listOf(
                file("One", "Low Harbour & Oona Vale", "Blue Hour", 5, track = 1, year = 2024),
                file("Two", "low harbour", "Salt", 6, track = 1, year = 2026),
                file("Three", "Pier Eleven", "Orbits", 7, track = 1),
            ),
        )
        assertEquals(listOf("Low Harbour", "Oona Vale", "Pier Eleven"), library.artists.map { it.title })
        val page = library.artistPage(PhoneId.artist("LOW HARBOUR"))!!
        assertEquals("2 songs · 2 albums", page.subscribers)
        assertEquals(listOf("Salt", "Blue Hour"), page.albums.map { it.title })
        assertNull(library.artistPage(PhoneId.artist("Nobody")))
    }

    @Test fun findsWithoutAccents() {
        val library = PhoneLibrary(listOf(file("Déjà Vu", "Oona Vale", "Salt", 2), file("Vu", "Ida Morrow", "Deja", 3), file("Other", "Pier Eleven")))
        assertEquals(listOf("Déjà Vu", "Vu"), library.find("deja vu").map { it.title })
        assertEquals(listOf("Vu", "Déjà Vu"), library.find("vu").map { it.title })
        assertEquals(3, library.find("  ").size)
        assertEquals(emptyList<String>(), library.find("nothing").map { it.title })
    }

    @Test fun afterASongComesMoreOfTheSame() {
        val files = listOf(
            file("Seed", "Low Harbour", "Blue Hour", 5, track = 1),
            file("Far", "Pier Eleven", "Orbits", 7),
            file("Same album", "Guest", "Blue Hour", 5, track = 2),
            file("Same artist", "Low Harbour & Oona Vale", "Salt", 6),
        )
        val library = PhoneLibrary(files)
        val seed = library.song("phone:1")!!
        val more = library.more(seed, emptySet(), 10, shuffle = { it }).map { it.title }
        assertEquals(setOf("Same album", "Same artist"), more.take(2).toSet())
        assertEquals("Far", more.last())
        assertEquals(listOf("Far"), library.more(seed, setOf("phone:3", "phone:4"), 10).map { it.title })
        assertEquals(1, library.more(seed, emptySet(), 1).size)
    }
}
