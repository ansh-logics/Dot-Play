package com.anshbhatt.dotmusic.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockedArtistsTest {

    private val drake = BlockedArtist("Drake", "UCdrake")

    private fun song(title: String, artist: String) =
        Song(title, "https://music.youtube.com/watch?v=$title", title, artist, 0L, null)

    private fun isBlocked(item: Song, list: List<BlockedArtist>) =
        BlockedArtists.isSongBlocked(item, list)

    @Test
    fun artistToBlockFallsBackToTheFirstNameInTheArtistLine() {
        assertEquals(
            BlockedArtist("Drake", ""),
            BlockedArtists.artistToBlock(song("One Dance", "Drake, Wizkid • 3M views")),
        )
    }

    @Test
    fun artistToBlockHasNothingToOfferWithoutAnArtist() {
        assertNull(BlockedArtists.artistToBlock(song("Untitled", "")))
    }

    @Test
    fun isSongBlockedMatchesByNameIgnoringCase() {
        assertTrue(isBlocked(song("Song", "DRAKE"), listOf(BlockedArtist("drake", ""))))
    }

    @Test
    fun isSongBlockedMatchesAnyCreditedName() {
        assertTrue(isBlocked(song("Song", "Future, Drake & 21 Savage"), listOf(drake)))
        assertTrue(isBlocked(song("Song", "Future feat. Drake"), listOf(drake)))
        assertTrue(isBlocked(song("Song", "Future x Drake"), listOf(drake)))
    }

    @Test
    fun isSongBlockedDoesNotMatchALongerNameThatOnlyContainsTheBlockedOne() {
        assertFalse(isBlocked(song("Song", "Nick Drake"), listOf(drake)))
        assertFalse(isBlocked(song("Song", "Drakeo the Ruler"), listOf(drake)))
    }

    @Test
    fun isSongBlockedLetsEverythingThroughWhenNobodyIsBlocked() {
        assertFalse(isBlocked(song("Song", "Drake"), emptyList()))
    }

    @Test
    fun isItemBlockedCountsAnArtistCardAsThatArtist() {
        val card = MusicItem(
            kind = ItemKind.ARTIST,
            id = "UCdrake",
            title = "Someone else",
            subtitle = "Artist",
            thumbnail = "",
            song = null,
        )
        assertTrue(BlockedArtists.isItemBlocked(card, listOf(drake)))
    }

    @Test
    fun withoutDropsBlockedArtistsSongsAndKeepsTheOrderOfTheRest() {
        val list = listOf(song("a", "Adele"), song("b", "Drake"), song("c", "Sade"))
        val kept = BlockedArtists.without(list, listOf(drake)) { item, blocked ->
            BlockedArtists.isSongBlocked(item, blocked)
        }
        assertEquals(listOf("a", "c"), kept.map { it.title })
    }

    @Test
    fun withoutReturnsTheSameListWhenNothingIsDropped() {
        val list = listOf(song("a", "Adele"))
        assertSame(
            list,
            BlockedArtists.without(list, listOf(drake)) { item, blocked ->
                BlockedArtists.isSongBlocked(item, blocked)
            },
        )
        assertSame(
            list,
            BlockedArtists.without(list, emptyList()) { item, blocked ->
                BlockedArtists.isSongBlocked(item, blocked)
            },
        )
    }

    @Test
    fun blockDedupesAndIgnoresABlankName() {
        val once = BlockedArtists.block(emptyList(), drake)
        assertEquals(listOf(drake), once)
        assertEquals(listOf(drake), BlockedArtists.block(once, BlockedArtist("drake", "")))
        assertEquals(emptyList<BlockedArtist>(), BlockedArtists.block(emptyList(), BlockedArtist("  ", "")))
    }

    @Test
    fun unblockRemovesByIdOrByName() {
        assertEquals(
            emptyList<BlockedArtist>(),
            BlockedArtists.unblock(listOf(drake), BlockedArtist("DRAKE", "")),
        )
        assertEquals(
            emptyList<BlockedArtist>(),
            BlockedArtists.unblock(listOf(drake), BlockedArtist("Someone", "UCdrake")),
        )
        val sade = BlockedArtist("Sade", "UCsade")
        assertEquals(listOf(sade), BlockedArtists.unblock(listOf(drake, sade), drake))
    }

    @Test
    fun encodeAndDecodeRoundTrip() {
        val list = listOf(drake, BlockedArtist("Sade", "UCsade"))
        assertEquals(list, BlockedArtists.decode(BlockedArtists.encode(list)))
    }

    @Test
    fun decodeSkipsJunkAndEntriesWithoutAName() {
        assertEquals(emptyList<BlockedArtist>(), BlockedArtists.decode("junk"))
        assertEquals(
            listOf(drake),
            BlockedArtists.decode("""[{"name":"  ","browseId":""},{"name":"Drake","browseId":"UCdrake"}]"""),
        )
    }
}
