package com.anshbhatt.dotmusic.android.ui

import com.anshbhatt.dotmusic.android.data.ItemKind
import com.anshbhatt.dotmusic.android.data.MusicItem
import com.anshbhatt.dotmusic.android.data.SearchFilter
import com.anshbhatt.dotmusic.android.data.SearchResults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRulesTest {
    private fun item(kind: ItemKind, id: String) = MusicItem(kind, id, id, "", "")
    private val songs = List(9) { item(ItemKind.SONG, "s$it") }
    private fun body(text: String = "paper", typing: Boolean = false, results: LoadState<SearchResults>? = null, filter: SearchFilter = SearchFilter.ALL, recents: Boolean = false) =
        searchBody(text, typing, results, filter, recents)

    @Test fun `an empty field shows earlier searches or a hint, whatever was found before`() {
        val found = LoadState.Ready(SearchResults(songs = songs))
        assertEquals(SearchBody.HINT, body(text = " ", results = found))
        assertEquals(SearchBody.RECENT, body(text = "", results = found, recents = true, typing = true))
    }

    @Test fun `while typing it suggests, then shows what was found`() {
        val found = LoadState.Ready(SearchResults(songs = songs))
        assertEquals(SearchBody.SUGGEST, body())
        assertEquals(SearchBody.SUGGEST, body(typing = true, results = found))
        assertEquals(SearchBody.LOADING, body(results = LoadState.Loading))
        assertEquals(SearchBody.FAILED, body(results = LoadState.Failed("")))
        assertEquals(SearchBody.RESULTS, body(results = found))
        assertEquals(SearchBody.RESULTS, body(results = found, filter = SearchFilter.SONGS))
        assertEquals("songs, but no albums", SearchBody.EMPTY, body(results = found, filter = SearchFilter.ALBUMS))
        assertEquals(SearchBody.EMPTY, body(results = LoadState.Ready(SearchResults())))
        assertTrue(SearchBody.EMPTY.searched)
        assertFalse(SearchBody.SUGGEST.searched)
    }

    @Test fun `what is typed comes first and nothing twice`() {
        val lines = searchLines(" Paper ", listOf("paper suns", "low harbour", "paper"), listOf("paper suns", "paper planes"))
        assertEquals(listOf("Paper", "paper suns", "paper planes"), lines.map { it.text })
        assertEquals(listOf(false, true, false), lines.map { it.recent })
    }

    @Test fun `the best result isn't among the others again`() {
        val res = SearchResults(songs = songs, artists = listOf(item(ItemKind.ARTIST, "a")), videos = listOf(item(ItemKind.SONG, "s0"), item(ItemKind.SONG, "v")))
        assertEquals("s0", res.best()?.id)
        val groups = res.groups()
        assertEquals(listOf("Songs", "Artists", "Videos"), groups.map { it.title })
        assertEquals(listOf("s1", "s2", "s3", "s4", "s5"), groups[0].items.map { it.id })
        assertEquals(listOf("v"), groups[2].items.map { it.id })
        assertEquals("the service's own first choice wins", "a", res.copy(top = item(ItemKind.ARTIST, "a")).best()?.id)
    }

    @Test fun `what a result is isn't said twice`() {
        fun about(kind: ItemKind, subtitle: String) = MusicItem(kind, "x", "x", subtitle, "").about()
        assertEquals("1.2M subscribers", about(ItemKind.ARTIST, "Artist • 1.2M subscribers"))
        assertEquals("", about(ItemKind.ARTIST, "Artist"))
        assertEquals("2021", about(ItemKind.ALBUM, "Album • 2021"))
        assertEquals("Ida Morrow", about(ItemKind.SONG, "Ida Morrow"))
    }

    @Test fun `nothing found says for what, and offers the way out of a filter`() {
        assertEquals("There are no albums for “xy”.", nothingFound("xy", SearchFilter.ALBUMS).body)
        assertEquals("Search everything", nothingFound("xy", SearchFilter.ALBUMS).button)
        assertEquals("", nothingFound("xy", SearchFilter.ALL).button)
    }
}
