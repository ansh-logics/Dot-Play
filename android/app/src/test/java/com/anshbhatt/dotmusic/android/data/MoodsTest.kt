package com.anshbhatt.dotmusic.android.data

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoodsTest {

    private val zone: ZoneId = ZoneId.of("Asia/Kolkata")

    /** 2026-12-09T15:00 in Asia/Kolkata. */
    private val now: Long =
        ZonedDateTime.of(2026, 12, 9, 15, 0, 0, 0, zone).toInstant().toEpochMilli()

    private val day: Long = 24L * 60L * 60L * 1000L

    private fun song(id: String, artist: String, title: String = "Song $id") =
        Song(id, "https://music.youtube.com/watch?v=$id", title, artist, 0L, null)

    private fun ids(songs: List<Song>): List<String> = songs.map { it.videoId }

    private fun taste(
        artists: List<Pair<String, Double>> = emptyList(),
        liked: Set<String> = emptySet(),
        avoided: Set<String> = emptySet(),
    ) = TasteProfile(artists.map { TasteArtist(it.first, it.second) }, liked, avoided)

    /** `n` songs, each by its own artist, with ids "<prefix>1", "<prefix>2"… */
    private fun filler(prefix: String, n: Int): List<Song> =
        (1..n).map { i -> song("$prefix$i", "Artist $prefix$i") }

    private fun play(id: String, at: Long, artist: String) = LocalPlay(song(id, artist), at)

    private fun historyItem(id: String, artist: String) =
        MusicItem(ItemKind.SONG, id, "Song $id", artist, "", song(id, artist))

    private fun shelf(title: String, items: List<MusicItem>) = HistoryShelf(title, items)

    // ---- score_mix (moods.rs) ----

    @Test
    fun agreementBeatsOneTopSpot() {
        val a = filler("a", 4) + song("shared", "Shared Artist")
        val b = filler("b", 4) + song("shared", "Shared Artist")
        val mix = Moods.scoreMix(listOf(a, b), taste(), 7L, 50)
        assertEquals("shared", mix[0].videoId)
        assertEquals(9, mix.size)
    }

    @Test
    fun tasteMovesAPlayedArtistUp() {
        val list = listOf(song("x1", "First"), song("x2", "Second"), song("x3", "Loved"))
        val plain = Moods.scoreMix(listOf(list), taste(), 7L, 50)
        assertNotEquals("x3", plain[0].videoId)
        val mix = Moods.scoreMix(listOf(list), taste(listOf("Loved - Topic" to 1.0)), 7L, 50)
        assertEquals("x3", mix[0].videoId)
    }

    @Test
    fun likedSongMovesUpAndAvoidedSongMovesDown() {
        val list = listOf(song("x1", "First"), song("x2", "Second"), song("x3", "Third"))
        val liked = Moods.scoreMix(listOf(list), taste(liked = setOf("x3")), 7L, 50)
        assertEquals("x3", liked[0].videoId)
        val avoided = Moods.scoreMix(listOf(list), taste(avoided = setOf("x1")), 7L, 50)
        assertEquals("x1", avoided[2].videoId)
    }

    @Test
    fun twoSpellingsOfAnArtistKeepTheLargerWeight() {
        val list = listOf(song("x1", "First"), song("x2", "Second"), song("x3", "Loved"))
        val mix = Moods.scoreMix(
            listOf(list),
            taste(listOf("Loved" to 1.0, "Loved - Topic" to 0.01)),
            7L,
            50,
        )
        assertEquals("x3", mix[0].videoId)
    }

    @Test
    fun atMostThreeSongsPerArtist() {
        val same = (1..10).map { i -> song("s$i", "Same Artist") }
        val mix = Moods.scoreMix(listOf(same + filler("o", 5)), taste(), 7L, 50)
        assertEquals(3, mix.count { it.artist == "Same Artist" })
        assertEquals(8, mix.size)
    }

    @Test
    fun anArtistsSongsAreKeptApart() {
        val list = mutableListOf<Song>()
        for (artist in listOf("A", "B", "C")) {
            for (i in 1..3) {
                list += song("$artist$i", artist)
            }
        }
        list += filler("z", 3)
        val mix = Moods.scoreMix(listOf(list), taste(), 7L, 50)
        assertEquals(12, mix.size)
        for ((first, second) in mix.zipWithNext()) {
            assertNotEquals(first.artist, second.artist)
        }
    }

    @Test
    fun sameSeedGivesTheSameMix() {
        val lists = listOf(filler("a", 30), filler("b", 30))
        val one = Moods.scoreMix(lists, taste(), 42L, 50)
        val two = Moods.scoreMix(lists, taste(), 42L, 50)
        assertEquals(ids(one), ids(two))
        assertEquals(50, one.size)
    }

    @Test
    fun anotherUploadOfASongCountsAsTheSameSong() {
        val first = song("v1", "Artist - Topic", "Tum Hi Ho (Official Video)")
        val second = song("v2", "Artist", "Tum Hi Ho")
        val mix = Moods.scoreMix(listOf(listOf(first), listOf(second)), taste(), 7L, 50)
        assertEquals(listOf("v1"), ids(mix))
    }

    @Test
    fun emptyInputGivesAnEmptyMix() {
        assertEquals(emptyList<Song>(), Moods.scoreMix(emptyList(), taste(), 7L, 50))
        val noIds = listOf(song("", "Artist"))
        assertEquals(emptyList<Song>(), Moods.scoreMix(listOf(noIds), taste(), 7L, 50))
    }

    // ---- pick_playlists (moods.rs) ----

    @Test
    fun picksFourFromTheFirstShelfThenOneFromEachLaterShelf() {
        val shelves = listOf(
            listOf("VLa1", "VLa2", "VLa3", "VLa4", "VLa5"),
            listOf("VLb1", "VLb2"),
            listOf("VLc1", "VLa1"),
            listOf("VLd1"),
        )
        assertEquals(
            listOf("VLa1", "VLa2", "VLa3", "VLa4", "VLb1", "VLc1"),
            Moods.pickPlaylists(shelves, 6),
        )
    }

    @Test
    fun fillsUpFromWhatIsLeftAndSkipsArtistChannels() {
        val shelves = listOf(
            listOf("VLa1", "UCartist", "VLa2", "VLa3", "VLa4", "VLa5", "VLa6", "VLa7"),
        )
        assertEquals(
            listOf("VLa1", "VLa2", "VLa3", "VLa4", "VLa5", "VLa6"),
            Moods.pickPlaylists(shelves, 6),
        )
        assertEquals(emptyList<String>(), Moods.pickPlaylists(emptyList(), 6))
    }

    // ---- params_for_title (moods.rs) ----

    @Test
    fun findsAMoodByNameInTheMoodsList() {
        val json = """
            {"contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[
              {"gridRenderer":{"items":[
                {"musicNavigationButtonRenderer":{
                  "buttonText":{"runs":[{"text":"Chill"}]},
                  "clickCommand":{"browseEndpoint":{"browseId":"FEmusic_moods_and_genres_category","params":"chillParams"}}
                }},
                {"musicNavigationButtonRenderer":{
                  "buttonText":{"runs":[{"text":"Workout"}]},
                  "clickCommand":{"browseEndpoint":{"browseId":"FEmusic_moods_and_genres_category","params":"workoutParams"}}
                }}
              ]}}
            ]}}}}]}}}
        """.trimIndent()

        assertEquals("workoutParams", Moods.paramsForTitle(json, "workout"))
        assertNull(Moods.paramsForTitle(json, "Sleep"))
    }

    // ---- localDay (moods.ts) ----

    @Test
    fun localDayIsYearMonthDay() {
        assertEquals("2026-12-09", Moods.localDay(now, zone))
        val early = ZonedDateTime.of(2026, 1, 5, 0, 0, 1, 0, zone).toInstant().toEpochMilli()
        assertEquals("2026-01-05", Moods.localDay(early, zone))
    }

    // ---- taste profile (moods.ts) ----

    @Test
    fun tasteWeighsARecentPlayAboveAnOldOne() {
        val local = listOf(play("a", now, "Recent"), play("b", now - 30 * day, "Old"))
        val profile = Moods.taste(local, emptyList(), emptySet(), now, Moods.AvoidMode.RECENT)
        assertEquals(listOf("Recent", "Old"), profile.artists.map { it.name })
        assertEquals(1.0, profile.artists[0].weight, 0.001)
        assertEquals(0.5, profile.artists[1].weight, 0.001)
    }

    @Test
    fun youtubeHistoryCountsALittleAndUsesTheItemsSubtitleArtist() {
        val local = listOf(play("a", now, "Here"))
        val youtube = listOf(shelf("Last week", listOf(historyItem("c", "Lead & Guest"))))
        val profile = Moods.taste(local, youtube, emptySet(), now, Moods.AvoidMode.RECENT)
        assertEquals(listOf("Here", "Lead"), profile.artists.map { it.name })
        assertEquals(1.0, profile.artists[0].weight, 0.001)
        assertEquals(0.25, profile.artists[1].weight, 0.001)
    }

    @Test
    fun avoidsSongsHeardInTheLastDayOrEveryHeardSongForForYou() {
        val local = listOf(
            play("today", now - day / 2, "A"),
            play("lastweek", now - 7 * day, "B"),
            play("today", now - day / 5, "A"),
        )
        val youtube = listOf(shelf("Last week", listOf(historyItem("yt", "C"))))

        val recent = Moods.taste(local, youtube, setOf("liked1"), now, Moods.AvoidMode.RECENT)
        assertEquals(setOf("liked1"), recent.likedIds)
        assertEquals(setOf("today"), recent.avoidIds)

        val all = Moods.taste(local, youtube, emptySet(), now, Moods.AvoidMode.ALL)
        assertEquals(setOf("today", "lastweek", "yt"), all.avoidIds)
    }

    @Test
    fun tasteIsEmptyForAnEmptyHistory() {
        assertEquals(
            TasteProfile(emptyList(), emptySet(), emptySet()),
            Moods.taste(emptyList(), emptyList(), emptySet(), now, Moods.AvoidMode.RECENT),
        )
        assertEquals(emptyList<String>(), Moods.forYouSeeds(emptyList(), emptyList()))
    }

    // ---- For you seeds (moods.ts) ----

    @Test
    fun forYouSeedsStartFromTheLatestPlaysThenYoutubeHistory() {
        val local = listOf(
            play("new", now, "A"),
            play("mid", now - day, "B"),
            play("old", now - 3 * day, "C"),
        )
        val youtube = listOf(
            shelf(
                "Last week",
                listOf(
                    historyItem("yt1", "D"),
                    historyItem("mid", "B"),
                    historyItem("yt2", "E"),
                    historyItem("yt3", "F"),
                ),
            ),
        )
        assertEquals(listOf("new", "mid", "old", "yt1", "yt2"), Moods.forYouSeeds(local, youtube))
    }

    // ---- the mood list and the hash (moods.ts, moods.rs) ----

    @Test
    fun moodsListMatchesDesktop() {
        assertEquals(
            listOf("for-you", "workout", "chill", "focus", "party", "romance", "sad", "sleep"),
            Moods.MOODS.map { it.id },
        )
        assertEquals("Gym", Moods.MOODS.first { it.id == "workout" }.label)
        assertEquals("ggMPOg1uX1JOQWZFeDByc2Jm", Moods.MOODS.first { it.id == "chill" }.params)
        assertNull(Moods.MOODS.first { it.id == "for-you" }.params)
    }

    @Test
    fun hash64IsStable() {
        assertEquals(Moods.hash64(0L, "a"), Moods.hash64(0L, "a"))
        assertNotEquals(Moods.hash64(0L, "a"), Moods.hash64(1L, "a"))
    }
}
