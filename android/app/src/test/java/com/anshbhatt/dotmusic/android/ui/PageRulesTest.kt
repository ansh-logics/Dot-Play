package com.anshbhatt.dotmusic.android.ui

import com.anshbhatt.dotmusic.android.data.HistoryShelf
import com.anshbhatt.dotmusic.android.data.ItemKind
import com.anshbhatt.dotmusic.android.data.MusicItem
import com.anshbhatt.dotmusic.android.data.PlaylistPage
import com.anshbhatt.dotmusic.android.data.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageRulesTest {
    private fun song(id: String, seconds: Long = 200) = Song(id, "https://demo/$id", "Song $id", "Someone", seconds, null)
    private fun page(
        kind: String? = "Album",
        author: String = "Ida Morrow",
        year: String? = "2024",
        count: String = "",
        tracks: List<Song> = emptyList(),
        more: String? = null,
    ) = PlaylistPage("PL1", "Paper Suns", author, count, "", "", kind, year, null, tracks, more)

    @Test fun `long times get short`() {
        assertEquals("5 hr 51 min", shortTime("5 hours, 51 minutes"))
        assertEquals("1 hr 1 min", shortTime("1 hour, 1 minute"))
        assertEquals("14+ hr", shortTime("14+ hours"))
        assertEquals("1,024 songs", shortTime("1,024 songs"))
        assertEquals("52 min", shortTime("52 minutes"))
    }

    @Test fun `lengths in words`() {
        assertEquals("1 min", listTime(20))
        assertEquals("52 min", listTime(52 * 60))
        assertEquals("1 hr", listTime(3600))
        assertEquals("5 hr 51 min", listTime(5 * 3600 + 51 * 60 + 12))
    }

    @Test fun `facts come from the page first`() {
        val facts = pageHead(page(count = "12 songs • 41 minutes", tracks = List(12) { song("$it") })).facts
        assertEquals("2024 · 12 songs · 41 min", facts)
    }

    @Test fun `facts are counted when the page says nothing`() {
        assertEquals("2024 · 12 songs · 40 min", pageHead(page(tracks = List(12) { song("$it") })).facts)
        assertEquals("1 song · 3 min", pageHead(page(year = null, tracks = listOf(song("a")))).facts)
    }

    @Test fun `a length is only worked out when every song is there and says its own`() {
        assertEquals("2024 · 2+ songs", pageHead(page(tracks = listOf(song("a"), song("b")), more = "next")).facts)
        assertEquals("2024 · 2 songs", pageHead(page(tracks = listOf(song("a"), song("b", 0)))).facts)
        assertEquals("2024 · 50 songs", pageHead(page(count = "50 songs", tracks = listOf(song("a", 0)))).facts)
    }

    @Test fun `a page without an author still has two lines`() {
        val head = pageHead(page(kind = null, author = " ", year = null, count = "14 songs"))
        assertEquals("Playlist", head.by)
        assertEquals("14 songs", head.about)
        val album = pageHead(page(count = "12 songs"))
        assertEquals("Ida Morrow", album.by)
        assertEquals("Album · 2024 · 12 songs", album.about)
    }

    @Test fun `a card tells who and what before the page is there`() {
        val album = pageHead(PagePreview("Paper Suns", "art", "Album • Ida Morrow • 2021"))
        assertEquals("Ida Morrow", album.by)
        assertEquals("Album · 2021", album.about)
        val playlist = pageHead(PagePreview("Late Drive", "art", "Playlist • 14 songs"))
        assertEquals("", playlist.author)
        assertEquals("14 songs", playlist.facts)
        assertEquals("Playlist", pageHead(null as PagePreview?).kind)
        assertEquals("", pageHead(null as PagePreview?).title)
    }

    @Test fun `cards do not repeat what their shelf says`() {
        assertEquals("20 songs", cardFacts("Playlist • 20 songs", ItemKind.PLAYLIST))
        assertEquals("", cardFacts("Artist", ItemKind.ARTIST))
        assertEquals("Single · 2024", cardFacts("Single • 2024", ItemKind.ALBUM))
        assertEquals("Ida Morrow · 2024", cardFacts("Album • Ida Morrow • 2024", ItemKind.ALBUM))
    }

    @Test fun `failures are told in words that help`() {
        val offline = "Check your internet connection and try again."
        assertEquals(offline, failureText("Unable to resolve host \"music.youtube.com\": No address associated with hostname"))
        assertEquals(offline, failureText("timeout"))
        assertEquals("Something went wrong on the way. Try again in a moment.", failureText("HTTP 500"))
        assertEquals("Something went wrong on the way. Try again in a moment.", failureText(""))
        assertEquals("Couldn't load playlist.", failureText("Couldn't load playlist."))
        assertEquals("Sign in to see your library.", failureText("Sign in to see your library"))
    }

    @Test fun `a song keeps its key when it is moved, also when it is in the list twice`() {
        val a = song("a")
        val b = song("b")
        assertEquals(listOf("a#1", "b#1", "a#2"), songKeys(listOf(a, b, a)))
        assertEquals(songKeys(listOf(a, b)).toSet(), songKeys(listOf(b, a)).toSet())
    }

    @Test fun `history is grouped by day`() {
        fun item(id: String) = MusicItem(ItemKind.SONG, id, id, "", "")
        val days = historyDays(
            listOf(
                HistoryShelf("Today", listOf(item("a"), item("b"))),
                HistoryShelf("Yesterday", emptyList()),
                HistoryShelf("today ", listOf(item("b"), item("c"))),
                HistoryShelf("Last week", listOf(item("d"))),
            ),
        )
        assertEquals(listOf("Today", "Last week"), days.map { it.title })
        assertEquals(listOf("a", "b", "c"), days[0].items.map { it.id })
    }

    @Test fun `how far a header has gone`() {
        assertEquals(0f, scrolledPast(0, 0, 0f, 200f), 0f)
        assertEquals(0.5f, scrolledPast(0, 100, 0f, 200f), 0f)
        assertEquals(1f, scrolledPast(0, 500, 0f, 200f), 0f)
        assertEquals(1f, scrolledPast(3, 0, 0f, 200f), 0f)
        assertEquals(0f, scrolledPast(0, 100, 150f, 200f), 0f)
    }

    // A letter is half as wide as it is high, which is about right for a bold font.
    private val halfEm: (String) -> Float = { it.length * 50f }
    private fun poster(title: String, width: Float = 380f) = titlePlan(title, width, 32f, 60f, 60f, { listOf(posterLines(it)) }, halfEm)
    private fun cover(title: String) = titlePlan(title, 380f, 24f, 34f, 29f, { listOf(1, 2, 3) }, halfEm)

    @Test fun `a poster title fills the width in balanced lines`() {
        assertEquals(TitlePlan("Paper\nSuns", 60f, false), poster("Paper Suns"))
        assertEquals("Kabhi\nKhushi\nKabhie Gham", poster("Kabhi  Khushi Kabhie Gham").text)
    }

    @Test fun `a title that would get too small runs on instead of being cut`() {
        val long = "The Longest Summer We Never Quite Remembered Live at the Harbour Hall with Friends and Strangers"
        val plan = poster(long)
        assertTrue(plan.wraps)
        assertEquals(long, plan.text)
        val word = poster("Donaudampfschifffahrtsgesellschaft")
        assertTrue(word.wraps)
        assertEquals("Donaudampfschifffahrtsgesellschaft", word.text)
    }

    @Test fun `a title under a cover stays on one line while it is large enough`() {
        assertEquals(TitlePlan("Late Drive", 34f, false), cover("Late Drive"))
        assertEquals("Kabhi Khushi\nKabhie Gham (2001)", cover("Kabhi Khushi Kabhie Gham (2001)").text)
    }

    @Test fun `no title ever loses a word`() {
        val titles = listOf("One", "A few words here", "नादान परिंदे", "a b c d e f g h i j k l m n o p q r s t u v w x y z", "Saiyaara (From \"Saiyaara\") [Original Motion Picture Soundtrack]")
        for (title in titles) {
            for (plan in listOf(poster(title), cover(title))) {
                assertEquals(title, plan.text.replace("\n", " "))
            }
        }
        assertEquals("", poster("   ").text)
    }

    @Test fun `scripts with signs above and below get taller lines`() {
        assertEquals(1f, titleLeading("Late Drive 2026"), 0f)
        assertTrue(titleLeading("Édith") > 1f)
        assertTrue(titleLeading("नादान परिंदे") > 1.3f)
        assertTrue(titleLeading("夜を泳ぐ") > 1.1f)
        assertTrue(titleTightens("Low Harbour, 1998"))
        assertFalse(titleTightens("नादान परिंदे"))
    }

    @Test fun `artists' photos are cut to size by the image host`() {
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w1080-h1188-p-l90-rj",
            cropped("https://lh3.googleusercontent.com/abc=w2880-h1200-p-l90-rj", 1080, 1188),
        )
        assertEquals("https://i.ytimg.com/vi/x/hq720.jpg", cropped("https://i.ytimg.com/vi/x/hq720.jpg", 10, 10))
        assertNull(cropped(" ", 10, 10))
    }

    @Test fun `cards beside each other get the same room for their names`() {
        assertEquals(listOf(1, 1, 2, 2, 1), nameLines(listOf("Loud", "Old Tapes", "Loud", "Songs for the long way home", "Loud"), 2, 18))
        assertEquals(emptyList<Int>(), nameLines(emptyList(), 2, 18))
    }

    @Test fun `the library remembers its layout`() {
        assertEquals(LibraryLayout.LIST, LibraryLayoutPref.from("LIST"))
        assertEquals(LibraryLayout.GRID, LibraryLayoutPref.from(null))
        assertEquals(LibraryLayout.GRID, LibraryLayoutPref.from("SOMETHING_NEW"))
    }

    @Test fun `facts wrap after a dot`() {
        assertEquals("2026\u00A0· 14\u00A0songs\u00A0· 52\u00A0min", wrapAfterDots("2026 · 14 songs · 52 min"))
        assertEquals("2026\u00A0\u00A0·  14\u00A0songs", wrapAfterDots("2026  ·  14 songs"))
        assertEquals("1\u00A0hr 4\u00A0min", wrapAfterDots("1 hr 4 min"))
        // Names may break anywhere.
        assertEquals("Marlowe Finch\u00A0· 2026", wrapAfterDots("Marlowe Finch · 2026"))
    }

    @Test fun `a chip comes into view with a bit of its neighbour`() {
        // In view already: nothing moves.
        assertEquals(30, scrollToShow(100..200, beside = 40, scrolled = 30, room = 300))
        // Half hidden at the end, and at the start.
        assertEquals(140, scrollToShow(300..400, beside = 40, scrolled = 0, room = 300))
        assertEquals(60, scrollToShow(100..200, beside = 40, scrolled = 150, room = 300))
        // The first one brings the row back to its start.
        assertEquals(0, scrollToShow(16..120, beside = 40, scrolled = 150, room = 300))
    }
}
