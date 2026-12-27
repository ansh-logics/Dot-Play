package com.anshbhatt.dotmusic.android.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistEditTest {

    private val realCall = HomeFeed.call

    @After
    fun restore() {
        HomeFeed.call = realCall
    }

    // ---- library.rs ports ----

    @Test
    fun onlyTheGivenFieldsBecomeEditActions() {
        val actions = PlaylistEdit.editActions("  Road trip ", null, Privacy.UNLISTED)
        assertEquals(2, actions.size)
        assertEquals("ACTION_SET_PLAYLIST_NAME", actions[0].jsonObject["action"]?.jsonPrimitive?.content)
        assertEquals("Road trip", actions[0].jsonObject["playlistName"]?.jsonPrimitive?.content)
        assertEquals("ACTION_SET_PLAYLIST_PRIVACY", actions[1].jsonObject["action"]?.jsonPrimitive?.content)
        assertEquals("UNLISTED", actions[1].jsonObject["playlistPrivacy"]?.jsonPrimitive?.content)
    }

    @Test
    fun aDescriptionCanBeClearedButANameCannot() {
        val actions = PlaylistEdit.editActions(null, " ", null)
        assertEquals(1, actions.size)
        assertEquals("ACTION_SET_PLAYLIST_DESCRIPTION", actions[0].jsonObject["action"]?.jsonPrimitive?.content)
        assertEquals("", actions[0].jsonObject["playlistDescription"]?.jsonPrimitive?.content)
        assertThrows(IllegalArgumentException::class.java) {
            PlaylistEdit.editActions("  ", null, null)
        }
    }

    @Test
    fun aMoveNamesTheRowAndTheRowItLandsAbove() {
        val action = PlaylistEdit.moveAction("AAA111", "BBB222")
        assertEquals("ACTION_MOVE_VIDEO_BEFORE", action["action"]?.jsonPrimitive?.content)
        assertEquals("AAA111", action["setVideoId"]?.jsonPrimitive?.content)
        assertEquals("BBB222", action["movedSetVideoIdSuccessor"]?.jsonPrimitive?.content)

        // To the end: no successor at all.
        val toEnd = PlaylistEdit.moveAction("AAA111", null)
        assertFalse(toEnd.containsKey("movedSetVideoIdSuccessor"))
    }

    @Test
    fun aMoveWithoutProperIdsIsRefused() {
        assertThrows(IllegalArgumentException::class.java) { PlaylistEdit.moveAction("", null) }
        assertThrows(IllegalArgumentException::class.java) { PlaylistEdit.moveAction("AAA111", "") }
        assertThrows(IllegalArgumentException::class.java) { PlaylistEdit.moveAction("AAA 111", null) }
        assertThrows(IllegalArgumentException::class.java) { PlaylistEdit.moveAction("AAA111", "AAA111") }
    }

    @Test
    fun nothingToChangeIsRefused() {
        assertThrows(IllegalArgumentException::class.java) {
            PlaylistEdit.editActions(null, null, null)
        }
    }

    // ---- playlistEdit.test.ts ports ----

    @Test
    fun isEditableAcceptsAccountPlaylistsAndRejectsOthers() {
        assertTrue(PlaylistEdit.isEditable("PLabc123"))
        assertTrue(PlaylistEdit.isEditable("VLPLabc123"))

        for (id in listOf(
            "MPREb_x",
            "OLAK5uy_x",
            "RDCLAK5uy_x",
            "RDAMVMx",
            "LM",
            "VLLM",
            "mood:chill",
            "",
        )) {
            assertFalse("Expected $id to not be editable", PlaylistEdit.isEditable(id))
        }
    }

    @Test
    fun ownsMatchesWithOrWithoutVlPrefix() {
        val own = listOf(
            PlaylistOption("PLmine", "Mine", false, null),
            PlaylistOption("VLPLalso", "Also", false, null),
        )
        assertTrue(PlaylistEdit.owns("PLmine", own))
        assertTrue(PlaylistEdit.owns("VLPLmine", own))
        assertTrue(PlaylistEdit.owns("PLalso", own))
        assertFalse(PlaylistEdit.owns("PLtheirs", own))
        assertFalse(PlaylistEdit.owns("PLmine", emptyList()))
    }

    // ---- parsing & status ----

    @Test
    fun parseOptionsReadsPlaylists() {
        val json = """
            {"contents":[{"addToPlaylistRenderer":{"playlists":[
                {"playlistAddToOptionRenderer":{"playlistId":"PL1","title":{"simpleText":"Road"},"containsSelectedVideos":"ALL","privacy":"PRIVATE"}},
                {"playlistAddToOptionRenderer":{"playlistId":"PL2","title":{"runs":[{"text":"Gym"}]},"containsSelectedVideos":"NONE"}},
                {"playlistAddToOptionRenderer":{"title":{"simpleText":"no id"}}}
            ]}}]}
        """.trimIndent()

        val options = PlaylistEdit.parseOptions(json)
        assertEquals(
            listOf(
                PlaylistOption("PL1", "Road", true, Privacy.PRIVATE),
                PlaylistOption("PL2", "Gym", false, null),
            ),
            options,
        )

        assertThrows(IllegalStateException::class.java) {
            PlaylistEdit.parseOptions("{}")
        }
    }

    @Test
    fun checkStatusAcceptsSucceededOrMissing() {
        PlaylistEdit.checkStatus("{}")
        PlaylistEdit.checkStatus("""{"status":"STATUS_SUCCEEDED"}""")
        assertThrows(IllegalStateException::class.java) {
            PlaylistEdit.checkStatus("""{"status":"STATUS_FAILED"}""")
        }
    }

    // ---- network flows ----

    @Test
    fun signedOutThrowsBeforeRequest() {
        var calls = 0
        HomeFeed.call = { _, _, _ ->
            calls++
            "{}"
        }

        val ex = assertThrows(IllegalStateException::class.java) {
            runBlocking {
                PlaylistEdit.setSong("PL1", "v1", true, cookie = null, authUser = null)
            }
        }
        assertEquals("Sign in to edit playlists", ex.message)
        assertEquals(0, calls)
    }

    @Test
    fun setSongSendsTheRightAction() = runBlocking {
        var seenUrl = ""
        var seenBody = ""
        HomeFeed.call = { url, _, body ->
            seenUrl = url
            seenBody = body
            "{}"
        }

        PlaylistEdit.setSong("VLPL1", "v1", add = true, cookie = "SAPISID=a", authUser = "0")
        assertTrue(seenUrl.endsWith("/youtubei/v1/browse/edit_playlist"))
        assertTrue(seenBody.contains(""""playlistId":"PL1""""))
        assertTrue(seenBody.contains("ACTION_ADD_VIDEO"))
        assertTrue(seenBody.contains(""""addedVideoId":"v1""""))

        PlaylistEdit.setSong("VLPL1", "v1", add = false, cookie = "SAPISID=a", authUser = "0")
        assertTrue(seenUrl.endsWith("/youtubei/v1/browse/edit_playlist"))
        assertTrue(seenBody.contains(""""playlistId":"PL1""""))
        assertTrue(seenBody.contains("ACTION_REMOVE_VIDEO_BY_VIDEO_ID"))
        assertTrue(seenBody.contains(""""removedVideoId":"v1""""))
    }

    @Test
    fun createSendsTitlePrivacyAndSongs() = runBlocking {
        val bodies = mutableListOf<String>()
        HomeFeed.call = { _, _, body ->
            bodies += body
            """{"playlistId":"PLnew"}"""
        }

        val createdId = PlaylistEdit.create(" Road trip ", Privacy.UNLISTED, listOf("v1", "v2"), "SAPISID=a", "0")
        assertEquals("PLnew", createdId)
        assertTrue(bodies[0].contains(""""title":"Road trip""""))
        assertTrue(bodies[0].contains(""""privacyStatus":"UNLISTED""""))
        assertTrue(bodies[0].contains(""""videoIds":["v1","v2"]"""))

        PlaylistEdit.create("Empty", Privacy.PRIVATE, emptyList(), "SAPISID=a", "0")
        assertFalse(bodies[1].contains(""""videoIds""""))

        HomeFeed.call = { _, _, _ -> "{}" }
        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                PlaylistEdit.create("Road trip", Privacy.PUBLIC, emptyList(), "SAPISID=a", "0")
            }
        }
        Unit
    }

    @Test
    fun saveAndSubscribeBodies() = runBlocking {
        var seenUrl = ""
        var seenBody = ""
        HomeFeed.call = { url, _, body ->
            seenUrl = url
            seenBody = body
            "{}"
        }

        PlaylistEdit.save("OLAK5uy_x", true, "SAPISID=a", "0")
        assertTrue(seenUrl.endsWith("/like/like"))
        assertTrue(seenBody.contains(""""target":{"playlistId":"OLAK5uy_x"}"""))

        PlaylistEdit.save("OLAK5uy_x", false, "SAPISID=a", "0")
        assertTrue(seenUrl.endsWith("/like/removelike"))
        assertTrue(seenBody.contains(""""target":{"playlistId":"OLAK5uy_x"}"""))

        PlaylistEdit.subscribe("UCx", true, "SAPISID=a", "0")
        assertTrue(seenUrl.endsWith("/subscription/subscribe"))
        assertTrue(seenBody.contains(""""channelIds":["UCx"]"""))

        PlaylistEdit.subscribe("UCx", false, "SAPISID=a", "0")
        assertTrue(seenUrl.endsWith("/subscription/unsubscribe"))
        assertTrue(seenBody.contains(""""channelIds":["UCx"]"""))

        assertThrows(RuntimeException::class.java) {
            runBlocking {
                PlaylistEdit.subscribe("PLx", true, "SAPISID=a", "0")
            }
        }
        Unit
    }

    @Test
    fun deleteAndMove() = runBlocking {
        var seenUrl = ""
        var seenBody = ""
        HomeFeed.call = { url, _, body ->
            seenUrl = url
            seenBody = body
            "{}"
        }

        PlaylistEdit.delete("VLPL1", "SAPISID=a", "0")
        assertTrue(seenUrl.endsWith("/playlist/delete"))
        assertTrue(seenBody.contains(""""playlistId":"PL1""""))

        PlaylistEdit.move("PL1", "s1", "s2", "SAPISID=a", "0")
        assertTrue(seenUrl.endsWith("/browse/edit_playlist"))
        assertTrue(seenBody.contains("ACTION_MOVE_VIDEO_BEFORE"))
        assertTrue(seenBody.contains(""""setVideoId":"s1""""))
        assertTrue(seenBody.contains(""""movedSetVideoIdSuccessor":"s2""""))
    }
}
