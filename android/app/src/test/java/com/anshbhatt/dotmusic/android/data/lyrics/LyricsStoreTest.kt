package com.anshbhatt.dotmusic.android.data.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsStoreTest {

    @Test
    fun clampOffsetRoundsToTenthsAndStaysWithinFiveSeconds() {
        assertEquals(0.3, LyricsStore.clampOffset(0.1 + 0.2), 1e-9)
        assertEquals(5.0, LyricsStore.clampOffset(9.0), 1e-9)
        assertEquals(-5.0, LyricsStore.clampOffset(-9.0), 1e-9)
        assertEquals(0.0, LyricsStore.clampOffset(Double.NaN), 1e-9)
    }

    @Test
    fun setOffsetToZeroRemovesTheSong() {
        val updated = LyricsStore.setOffset(mapOf("a" to 0.5), "a", 0.0)
        assertEquals(emptyMap<String, Double>(), updated)

        val kept = LyricsStore.setOffset(mapOf("a" to 0.5, "b" to 0.3), "a", 0.0)
        assertEquals(mapOf("b" to 0.3), kept)
    }

    @Test
    fun keepsOnlyNewestFiveHundredSongs() {
        var offsets: Map<String, Double> = emptyMap()
        for (i in 0 until 501) {
            offsets = LyricsStore.setOffset(offsets, "song$i", 0.1)
        }
        val keys = offsets.keys.toList()
        assertEquals(500, keys.size)
        assertEquals("song1", keys.first())
        assertEquals("song500", keys.last())
    }

    @Test
    fun decodeOffsetsIgnoresJunkAndClampsStoredValues() {
        val decoded = LyricsStore.decodeOffsets("""{"a":0.4,"b":"x","c":0,"d":99}""")
        assertEquals(mapOf("a" to 0.4, "d" to 5.0), decoded)
        assertEquals(emptyMap<String, Double>(), LyricsStore.decodeOffsets("not json"))
        assertEquals(emptyMap<String, Double>(), LyricsStore.decodeOffsets(null))
    }

    @Test
    fun formatsOffsetsWithSign() {
        assertEquals("+0.3 s", LyricsStore.formatOffset(0.3))
        assertEquals("\u22121.3 s", LyricsStore.formatOffset(-1.26))
        assertEquals("0.0 s", LyricsStore.formatOffset(0.0))
    }

    @Test
    fun cacheEntryRoundTrip() {
        val payload = LyricsPayload(
            source = "LRCLIB",
            isrc = "USABC1234567",
            ttml = "<tt/>",
            syncedLyrics = "[00:01.00]hi",
            plainLyrics = "hi",
            richSyncJson = "[{\"startTime\":1}]",
            instrumental = true,
        )
        val hit = CacheEntry(fetchedAt = 1_700_000_000_000L, payload = payload)
        val decodedHit = LyricsStore.decodeEntry(LyricsStore.encodeEntry(hit))
        assertNotNull(decodedHit)
        assertEquals(hit, decodedHit)

        val miss = CacheEntry(fetchedAt = 1_700_000_000_000L, payload = null)
        val decodedMiss = LyricsStore.decodeEntry(LyricsStore.encodeEntry(miss))
        assertNotNull(decodedMiss)
        assertEquals(miss, decodedMiss)
        assertNull(decodedMiss!!.payload)

        assertNull(LyricsStore.decodeEntry("garbage"))
        assertNull(LyricsStore.decodeEntry(null))
    }

    @Test
    fun missExpiresAfterThreeDays() {
        val now = 1_700_000_000_000L
        val day = 24L * 3600 * 1000
        assertTrue(LyricsStore.isUsable(CacheEntry(now - 2 * day, null), now))
        assertFalse(LyricsStore.isUsable(CacheEntry(now - 4 * day, null), now))
        val oldHit = CacheEntry(now - 100 * day, LyricsPayload(source = "LRCLIB"))
        assertTrue(LyricsStore.isUsable(oldHit, now))
    }

    @Test
    fun cacheKeyUsesVideoIdOrHash() {
        assertEquals("dQw4w9WgXcQ", LyricsStore.cacheKey("dQw4w9WgXcQ", "T", "A"))
        val hashed = LyricsStore.cacheKey(null, "Song", "Artist")
        assertTrue(hashed.startsWith("q-"))
        assertEquals(hashed, LyricsStore.cacheKey("bad id!", "song", "ARTIST"))
    }
}
