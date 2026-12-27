package com.anshbhatt.dotmusic.android.ui

import com.anshbhatt.dotmusic.android.data.ItemKind
import com.anshbhatt.dotmusic.android.data.MusicItem
import com.anshbhatt.dotmusic.android.data.Shelf
import com.anshbhatt.dotmusic.android.data.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class HomeRulesTest {
    private fun song(id: String) = Song(id, "", id, "", 0, null)
    private fun songs(vararg ids: String) = ids.map(::song)
    private fun many(prefix: String, n: Int) = List(n) { song("$prefix$it") }
    private fun album(id: String) = MusicItem(ItemKind.ALBUM, id, id, "", "")
    private fun ids(list: List<Song>) = list.map { it.videoId }

    @Test fun `the carousel takes the first shelf with plenty of songs near the top`() {
        val albums = Shelf("Albums", emptyList(), listOf(album("x")))
        assertEquals(1, topShelf(listOf(Shelf("Few", many("a", 3)), Shelf("Plenty", many("b", 6)))))
        assertEquals(0, topShelf(listOf(Shelf("Few", many("a", 3)), albums)))
        assertEquals(1, topShelf(listOf(albums, Shelf("One", many("a", 1)))))
        assertEquals("too far down to look for", 0, topShelf(listOf(Shelf("Few", many("a", 3)), albums, albums, albums, Shelf("Plenty", many("b", 9)))))
        assertEquals(-1, topShelf(listOf(albums)))
        assertEquals(-1, topShelf(emptyList()))
    }

    @Test fun `it shows eight at most and none twice`() {
        val shelf = Shelf("Picks", many("a", 3) + many("a", 12))
        assertEquals(List(8) { "a$it" }, ids(topPicks(listOf(shelf), 0, emptyList())))
    }

    @Test fun `a short shelf is filled up from the others, then from what was on last`() {
        val shelves = listOf(Shelf("Short", songs("a", "b", "c")), Shelf("Other", songs("b", "d")))
        assertEquals(listOf("a", "b", "c", "d", "e"), ids(topPicks(shelves, 0, songs("a", "e"))))
        assertEquals(emptyList<String>(), ids(topPicks(listOf(Shelf("Albums", emptyList(), listOf(album("x")))), -1, songs("a"))))
    }

    @Test fun `what the carousel leaves out stays on its shelf`() {
        val shelves = listOf(Shelf("Picks", many("a", 14)), Shelf("Empty", emptyList()), Shelf("More", many("b", 4)))
        val below = shelvesBelow(shelves, 0, topPicks(shelves, 0, emptyList()))
        assertEquals(listOf("Picks", "More"), below.map { it.title })
        assertEquals(List(6) { "a${it + 8}" }, ids(below[0].items))
        assertEquals(6, below[0].all.size)
    }

    @Test fun `a shelf left with a song or two goes, unless it holds something else as well`() {
        val nine = many("a", 9)
        assertEquals(emptyList<Shelf>(), shelvesBelow(listOf(Shelf("Picks", nine)), 0, nine.take(8)))
        val mixed = Shelf("Mixed", nine, nine.map { MusicItem(ItemKind.SONG, it.videoId, it.title, "", "", it) } + album("x"))
        val left = shelvesBelow(listOf(mixed), 0, nine.take(8)).single()
        assertEquals(listOf("a8", "x"), left.everything().map { it.id })
    }

    @Test fun `only shelves of nothing but songs stand in columns`() {
        assertTrue(standsInColumns(Shelf("Songs", many("a", 4))))
        assertFalse(standsInColumns(Shelf("Songs", many("a", 3))))
        val four = many("a", 4)
        assertFalse(standsInColumns(Shelf("Mixed", four, four.map { MusicItem(ItemKind.SONG, it.videoId, it.title, "", "", it) } + album("x"))))
    }

    @Test fun `columns have four songs, or three where that fits better`() {
        assertEquals(4, columnRows(12, 900))
        assertEquals(4, columnRows(8, 900))
        assertEquals("two full columns instead of one and a half", 3, columnRows(6, 900))
        assertEquals(3, columnRows(9, 900))
        assertEquals("a short screen", 3, columnRows(12, 640))
    }

    @Test fun `no jump back tile stands alone`() {
        assertEquals(6, jumpBackSongs(many("a", 12), 2).size)
        assertEquals(4, jumpBackSongs(many("a", 5), 2).size)
        assertEquals(1, jumpBackSongs(many("a", 1), 2).size)
        assertEquals(3, jumpBackSongs(many("a", 4), 3).size)
        assertEquals(2, jumpBackSongs(many("a", 2), 3).size)
        assertEquals(listOf("a", "b"), ids(jumpBackSongs(songs("a", "b", "a"), 2)))
    }

    @Test fun `all titles of a shelf get two lines when one of them needs them`() {
        assertEquals(1, titleLines(listOf("Paper Suns", "Salt"), 168f, 15f))
        assertEquals(2, titleLines(listOf("Paper Suns", "The Longest Summer We Never Quite Remembered"), 168f, 15f))
        assertEquals("larger text", 2, titleLines(listOf("Second Moon Rising"), 148f, 18.2f))
        assertEquals("just too wide", 2, titleLines(listOf("Summertime Sadness"), 148f, 14f))
        assertEquals("wide letters", 2, titleLines(listOf("夜に駆ける青い春のうた"), 148f, 14f))
        assertEquals(1, titleLines(listOf("夜に駆ける"), 148f, 14f))
        assertEquals(1, titleLines(emptyList(), 148f, 14f))
    }

    @Test fun `moods stand two to a row on every phone`() {
        assertEquals(listOf(2, 2, 2, 2, 2), listOf(320, 360, 411, 446, 480).map(::moodColumns))
        assertEquals(5, moodColumns(914))
    }

    @Test fun `the front cover is big but leaves room for the rest`() {
        assertEquals(271f, heroSize(411, 914), 1f)
        assertEquals(192f, heroSize(360, 640), 1f)
        assertEquals(300f, heroSize(900, 1200), 0f)
        assertEquals(180f, heroSize(914, 411), 0f)
    }

    @Test fun `covers leave with the finger and come to rest beside the front one`() {
        val page = 270f
        val rest = neighbourAt(411f, page)
        assertEquals(0f, coverAt(0f, rest, page), 0f)
        assertEquals(rest, coverAt(1f, rest, page), 0.01f)
        assertEquals(-rest, coverAt(-1f, rest, page), 0.01f)
        assertEquals("as far as the finger at first", page * 0.02f, coverAt(0.02f, rest, page), 0.1f)
        assertTrue("its outer side stays on the screen", rest + page * SIDE_SCALE / 2f <= 411f / 2f)
        // Where they change places the two hardly cover each other.
        val apart = coverAt(0.5f, rest, page) - coverAt(-0.5f, rest, page)
        assertTrue("$apart", apart > page * coverScale(0.5f) * 0.8f)
    }

    @Test fun `covers get smaller without a jump`() {
        assertEquals(1f, coverScale(0f), 0f)
        assertEquals(SIDE_SCALE, coverScale(1f), 0.001f)
        var last = coverScale(0f)
        for (i in 1..200) {
            val now = coverScale(i / 100f)
            assertTrue("never larger again", now <= last + 0.0001f)
            assertTrue("no jump", abs(now - last) < 0.01f)
            last = now
        }
        assertEquals(1f, coverAlpha(1f), 0f)
        assertEquals(0f, coverAlpha(2f), 0f)
    }

    @Test fun `the long dot runs with the carousel, also from the last to the first`() {
        assertEquals(1f, dotShare(2, 2f, 8), 0f)
        assertEquals(0.5f, dotShare(2, 2.5f, 8), 0.001f)
        assertEquals(0.5f, dotShare(3, 2.5f, 8), 0.001f)
        assertEquals(0.25f, dotShare(0, 7.25f, 8), 0.001f)
        assertEquals("far along the endless row", 1f, dotShare(3, 4003f, 8), 0.001f)
        assertEquals("they always add up to one", 1f, List(8) { dotShare(it, 7.4f, 8).toDouble() }.sum().toFloat(), 0.001f)
    }

    @Test fun `what Home says without shelves`() {
        assertEquals("Sign in", homeNotice(FeedState.SignedOut)?.button)
        assertEquals("Try again", homeNotice(FeedState.Failed)?.button)
        assertEquals("Nothing here yet", homeNotice(FeedState.Ready(listOf(Shelf("Empty", emptyList()))))?.title)
        assertNull(homeNotice(FeedState.Loading))
        assertNull(homeNotice(FeedState.Ready(listOf(Shelf("Songs", songs("a"))))))
    }
}
