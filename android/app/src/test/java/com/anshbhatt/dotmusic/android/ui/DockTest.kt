package com.anshbhatt.dotmusic.android.ui

import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.playback.QueueSession
import com.anshbhatt.dotmusic.android.playback.QueuedSong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DockTest {
    private fun song(id: String) = Song(id, "", "Title $id", "Artist $id", 200, null)
    private val a = song("a")
    private val b = song("b")
    private val c = song("c")
    private val d = song("d")

    // What fits

    @Test
    fun titleAndButtonsFitOnEveryPhone() {
        for (width in 320..480) for (scale in listOf(1f, 1.15f, 1.3f)) {
            val fit = dockFit(width.toFloat(), scale)
            assertTrue("$width dp at $scale: room for ${fit.text} dp of title", fit.text >= 54f)
            assertTrue("round buttons can be hit at $width dp", fit.circle >= 48f)
            if (fit.previous) assertTrue("a title beside three buttons at $width dp", fit.text >= 74f * scale)
        }
    }

    @Test
    fun allThreeButtonsOnOrdinaryPhones() {
        assertTrue(dockFit(411f, 1f).previous)
        assertTrue(dockFit(393f, 1f).previous)
        assertTrue(dockFit(384f, 1f).previous)
    }

    @Test
    fun previousGoesFirstWhenItGetsTight() {
        assertFalse(dockFit(320f, 1f).previous)
        assertTrue("its room goes to the title", dockFit(320f, 1f).text > 54f)
    }

    @Test
    fun aWideScreenDoesNotPullTheBarApart() = assertEquals(dockFit(600f, 1f), dockFit(1000f, 1f))

    // What lies beside the song

    @Test
    fun neighboursComeFromTheQueue() {
        val q = dockQueue(QueueSession(listOf(a, b), c, listOf(QueuedSong(d))), own = true, more = false)
        assertEquals(DockQueue(c, before = b, after = d), q)
    }

    @Test
    fun nothingPlaysNothingShows() = assertNull(dockQueue(QueueSession(), own = true, more = true))

    @Test
    fun theFirstAndLastSongHaveNothingBesideThem() {
        val q = dockQueue(QueueSession(current = a), own = true, more = false)!!
        assertFalse(q.canGoBack)
        assertFalse(q.canGoOn)
    }

    @Test
    fun aComputerCanGoWhereThePhoneCannotSee() {
        val q = dockQueue(QueueSession(current = a), own = false, more = false)!!
        assertTrue(q.canGoBack && q.canGoOn)
        assertNull(q.before)
    }

    @Test
    fun autoplayGoesOnPastTheLastSong() = assertTrue(dockQueue(QueueSession(current = a), own = true, more = true)!!.canGoOn)

    // Letting go

    private fun land(travel: Float, velocity: Float = 0f, back: Boolean = true, on: Boolean = true) =
        swipeLanding(travel, velocity, reach = 50f, flick = 400f, canGoBack = back, canGoOn = on)

    @Test
    fun farEnoughLands() {
        assertEquals(1, land(-50f))
        assertEquals(-1, land(50f))
    }

    @Test
    fun tooShortSpringsBack() {
        assertEquals(0, land(-49f))
        assertEquals(0, land(49f))
        assertEquals(0, land(0f, velocity = -2000f))
    }

    @Test
    fun aFlickNeedsLessWay() {
        assertEquals(1, land(-12f, velocity = -900f))
        assertEquals(-1, land(12f, velocity = 900f))
        assertEquals("but some", 0, land(-6f, velocity = -900f))
    }

    @Test
    fun flickedBackIsTakenBack() {
        assertEquals(0, land(-80f, velocity = 900f))
        assertEquals(0, land(80f, velocity = -900f))
    }

    @Test
    fun nowhereToGoNeverLands() {
        assertEquals(0, land(-80f, on = false))
        assertEquals(0, land(80f, back = false))
        assertEquals(-1, land(80f, on = false))
    }

    // The strip

    private val queue = DockQueue(b, before = a, after = c)
    private fun SongStrip.sides() = items.associate { it.key to it.side }

    @Test
    fun threeSongsSideBySide() = assertEquals(mapOf("a" to -1, "b" to 0, "c" to 1), SongStrip(queue).sides())

    @Test
    fun aSwipedToSongKeepsItsPlaceOnScreen() {
        val strip = SongStrip(queue)
        strip.drag(-0.4f)
        val seen = strip.pull + 1f
        strip.land(side = 1)
        assertEquals("c was at 0.6 and still is", seen, strip.pull, 0.001f)
        assertEquals("the old song leaves on the other side, what follows isn't known yet", mapOf("b" to -1, "c" to 0, "after" to 1), strip.sides())
    }

    @Test
    fun thePlayerCatchingUpMovesNothing() {
        val strip = SongStrip(queue)
        strip.drag(-0.6f)
        strip.land(side = 1)
        assertFalse("still the old song", strip.follow(queue))
        assertFalse("now the new one", strip.follow(DockQueue(c, before = b, after = d)))
        assertNull(strip.ahead)
        assertEquals(mapOf("b" to -1, "c" to 0, "d" to 1), strip.sides())
    }

    @Test
    fun theNextSongComesFromTheRightAndTheOneBeforeFromTheLeft() {
        val on = SongStrip(queue)
        assertTrue(on.follow(DockQueue(c, before = b)))
        assertEquals(1f, on.pull, 0.001f)
        val back = SongStrip(queue)
        assertTrue(back.follow(DockQueue(a, after = b)))
        assertEquals(-1f, back.pull, 0.001f)
    }

    @Test
    fun aSwipeThePlayerDoesNotFollowIsUndone() {
        val strip = SongStrip(queue)
        strip.drag(-0.6f)
        strip.land(side = 1)
        strip.giveUp(queue)
        assertEquals("b" to 0, strip.sides().entries.first { it.value == 0 }.toPair())
        assertNull(strip.ahead)
    }

    @Test
    fun aSideWithNothingOnItHardlyGives() {
        val strip = SongStrip(DockQueue(a))
        repeat(20) { strip.drag(-0.3f) }
        assertEquals(-0.2f, strip.pull, 0.001f)
        assertEquals(0, strip.landing(travel = 200f, velocity = -3000f, reach = 50f, flick = 400f))
    }

    @Test
    fun theSameSongTwiceInARowIsTwoItems() {
        val strip = SongStrip(DockQueue(a, before = a, after = a))
        assertEquals(3, strip.items.map { it.key }.toSet().size)
    }

    @Test
    fun theRingRunsBackAsASongLeaves() {
        val strip = SongStrip(queue)
        assertEquals(0.5f, strip.ring(0.5f), 0.001f)
        strip.drag(-0.5f)
        assertEquals(0.25f, strip.ring(0.5f), 0.001f)
        strip.land(side = 1)
        assertEquals("no jump at the moment it lands", 0.25f, strip.ring(0.5f), 0.001f)
    }

    // The fan

    @Test
    fun fanCirclesNeverTouch() {
        val radius = FanMath.radius(item = 64f, gap = 9f)
        val between = 2f * radius * kotlin.math.sin(Math.toRadians(15.0)).toFloat()
        assertEquals(73f, between, 0.01f)
    }
}
