package com.anshbhatt.dotmusic.android.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LikesTest {

    private val realCall = HomeFeed.call

    @After
    fun restore() {
        HomeFeed.call = realCall
    }

    @Test
    fun parseStatusFindsNestedLikeButton() {
        val json = """
            {"contents":{"singleColumnMusicWatchNextResultsRenderer":{"tabbedRenderer":{
              "watchNextTabbedResultsRenderer":{"tabs":[{"tabRenderer":{"content":{
                "musicQueueRenderer":{"header":{"musicQueueHeaderRenderer":{"buttons":[
                  {"likeButtonRenderer":{"target":{"videoId":"v1"},"likeStatus":"LIKE"}}
                ]}}}
              }}}]}
            }}}}
        """.trimIndent()

        assertEquals(LikeStatus.LIKE, Likes.parseStatus(json, "v1"))
    }

    @Test
    fun parseStatusIgnoresOtherVideo() {
        val json = """
            {"items":[
              {"likeButtonRenderer":{"target":{"videoId":"v2"},"likeStatus":"LIKE"}},
              {"likeButtonRenderer":{"target":{"videoId":"v1"},"likeStatus":"DISLIKE"}}
            ]}
        """.trimIndent()

        assertEquals(LikeStatus.DISLIKE, Likes.parseStatus(json, "v1"))
    }

    @Test
    fun parseStatusMissingTargetAccepted() {
        val json = """{"likeButtonRenderer":{"likeStatus":"LIKE"}}"""
        assertEquals(LikeStatus.LIKE, Likes.parseStatus(json, "v1"))
    }

    @Test
    fun unknownStatusIsIndifferent() {
        val unknownJson = """{"likeButtonRenderer":{"target":{"videoId":"v1"},"likeStatus":"WHATEVER"}}"""
        assertEquals(LikeStatus.INDIFFERENT, Likes.parseStatus(unknownJson, "v1"))
        assertEquals(LikeStatus.INDIFFERENT, Likes.parseStatus("{}", "v1"))
    }

    @Test
    fun fetchSignedOutMakesNoRequest() = runBlocking {
        var called = false
        HomeFeed.call = { _, _, _ ->
            called = true
            "{}"
        }

        val status = Likes.fetch("v1", null, null)

        assertEquals(LikeStatus.INDIFFERENT, status)
        assertFalse(called)
    }

    @Test
    fun rateUsesTheRightEndpoint() = runBlocking {
        val calls = mutableListOf<Pair<String, String>>()
        HomeFeed.call = { url, _, body ->
            calls.add(url to body)
            "{}"
        }

        val cookie = "SAPISID=abc; SID=xyz"
        Likes.rate("v1", LikeStatus.LIKE, cookie, null)
        Likes.rate("v1", LikeStatus.INDIFFERENT, cookie, null)
        Likes.rate("v1", LikeStatus.DISLIKE, cookie, null)

        assertEquals(3, calls.size)
        assertTrue(calls[0].first.endsWith("/like/like"))
        assertTrue(calls[1].first.endsWith("/like/removelike"))
        assertTrue(calls[2].first.endsWith("/like/dislike"))
        calls.forEach { (_, body) ->
            assertTrue(body.contains(""""target":{"videoId":"v1"}"""))
        }
    }

    @Test
    fun rateSignedOutThrows() = runBlocking {
        var thrown: IllegalStateException? = null
        try {
            Likes.rate("v1", LikeStatus.LIKE, null, null)
        } catch (e: IllegalStateException) {
            thrown = e
        }
        assertEquals("Sign in to like songs", thrown?.message)
    }

    @Test
    fun ensureLoadsOnce() = runBlocking {
        var fetches = 0
        val store = LikeStore(
            fetch = {
                fetches++
                LikeStatus.LIKE
            },
            rate = { _, _ -> },
        )

        store.ensure("v1")
        store.ensure("v1")

        assertEquals(1, fetches)
        assertEquals(LikeStatus.LIKE, store.statuses.value["v1"])
    }

    @Test
    fun setIsOptimisticAndKeepsOnSuccess() = runBlocking {
        var ratedWith: LikeStatus? = null
        val store = LikeStore(
            fetch = { LikeStatus.INDIFFERENT },
            rate = { _, status -> ratedWith = status },
        )

        store.set("v1", LikeStatus.LIKE)

        assertEquals(LikeStatus.LIKE, store.statuses.value["v1"])
        assertEquals(LikeStatus.LIKE, ratedWith)
    }

    @Test
    fun setRollsBackOnFailure() = runBlocking {
        val store = LikeStore(
            fetch = { LikeStatus.DISLIKE },
            rate = { _, _ -> throw RuntimeException("boom") },
        )

        store.ensure("v1")
        var failedWithPrevious = false
        try {
            store.set("v1", LikeStatus.LIKE)
        } catch (_: RuntimeException) {
            failedWithPrevious = true
        }
        assertTrue(failedWithPrevious)
        assertEquals(LikeStatus.DISLIKE, store.statuses.value["v1"])

        var failedWithoutPrevious = false
        try {
            store.set("v2", LikeStatus.LIKE)
        } catch (_: RuntimeException) {
            failedWithoutPrevious = true
        }
        assertTrue(failedWithoutPrevious)
        assertFalse(store.statuses.value.containsKey("v2"))
    }

    @Test
    fun newerClickIsNotRolledBack() = runBlocking {
        val firstStarted = CompletableDeferred<Unit>()
        val firstGate = CompletableDeferred<Unit>()
        val store = LikeStore(
            fetch = { LikeStatus.INDIFFERENT },
            rate = { _, status ->
                if (status == LikeStatus.LIKE) {
                    firstStarted.complete(Unit)
                    firstGate.await()
                    throw RuntimeException("boom")
                }
            },
        )

        var firstFailed = false
        val firstJob = launch {
            try {
                store.set("v1", LikeStatus.LIKE)
            } catch (_: RuntimeException) {
                firstFailed = true
            }
        }
        firstStarted.await()

        store.set("v1", LikeStatus.INDIFFERENT)
        firstGate.complete(Unit)
        firstJob.join()

        assertTrue(firstFailed)
        assertEquals(LikeStatus.INDIFFERENT, store.statuses.value["v1"])
    }

    @Test
    fun clickDuringLoadWins() = runBlocking {
        val fetchStarted = CompletableDeferred<Unit>()
        val fetchGate = CompletableDeferred<LikeStatus>()
        val store = LikeStore(
            fetch = {
                fetchStarted.complete(Unit)
                fetchGate.await()
            },
            rate = { _, _ -> },
        )

        val loadJob = launch { store.ensure("v1") }
        fetchStarted.await()

        store.set("v1", LikeStatus.LIKE)
        fetchGate.complete(LikeStatus.INDIFFERENT)
        loadJob.join()

        assertEquals(LikeStatus.LIKE, store.statuses.value["v1"])
    }

    @Test
    fun clearDropsLateAnswers() = runBlocking {
        val fetchStarted = CompletableDeferred<Unit>()
        val fetchGate = CompletableDeferred<LikeStatus>()
        val store = LikeStore(
            fetch = {
                fetchStarted.complete(Unit)
                fetchGate.await()
            },
            rate = { _, _ -> },
        )

        val loadJob = launch { store.ensure("v1") }
        fetchStarted.await()

        store.clear()
        fetchGate.complete(LikeStatus.LIKE)
        loadJob.join()

        assertFalse(store.statuses.value.containsKey("v1"))
    }
}
