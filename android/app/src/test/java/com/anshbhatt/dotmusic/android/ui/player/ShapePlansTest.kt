package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class ShapePlansTest {
    private val drawn = PageRoom(412f, 915f, roof = 44f, floor = 24f)

    /** Phones from low to tall, with the bars they have, and text as people set it. */
    private val phones = listOf(
        PageRoom(360f, 640f, 24f, 0f),
        PageRoom(360f, 640f, 24f, 48f),
        PageRoom(360f, 740f, 32f, 24f),
        PageRoom(393f, 851f, 40f, 24f),
        PageRoom(408f, 907f, 44f, 24f),
        PageRoom(412f, 915f, 44f, 48f),
        PageRoom(448f, 998f, 52f, 24f),
    )
    private val rooms = phones + phones.map { it.copy(text = 1.15f) } + phones.map { it.copy(text = 1.3f) }

    @Test fun onTheDrawnPhoneTheNumbersAreTheDrawings() {
        val l = LoopPlan(drawn)
        assertEquals(810f, l.row, 1f)
        assertEquals(708f, l.words.first, 1f)
        assertEquals(600f, l.line.shut, 1f)
        assertEquals(716f, l.line.open, 1f)
        assertEquals(292f, l.list.first, 3f)
        val h = HorizonPlan(drawn)
        assertEquals(497f, h.top.shut, 1f)
        assertEquals(597f, h.top.open, 1f)
        assertEquals(318f, h.planet.radius, 1f)
        assertEquals(714f, h.words.first, 1f)
        assertEquals(292f, h.list.first, 3f)
        val d = DotsPlan(drawn)
        assertEquals(536f, d.line.shut, 1f)
        assertEquals(642f, d.line.open, 1f)
        assertEquals(250f, d.print.solid.shut, 1f)
        assertEquals(108f, d.print.solid.open, 1f)
        assertEquals(638f, d.words.first, 1f)
        assertEquals(746f, d.buttons, 1f)
        assertEquals(378f, d.list.first, 3f)
        assertEquals(16, d.print.count)
    }

    @Test fun everyPhoneHasRoomForThem() {
        for (room in phones) {
            assertFalse("Loop on $room", LoopPlan(room).tooLow)
            assertFalse("Horizon on $room", HorizonPlan(room).tooLow)
            assertFalse("Dots on $room", DotsPlan(room).tooLow)
        }
        // Half of a split screen has not.
        val half = PageRoom(412f, 450f, 44f, 0f)
        assertTrue(LoopPlan(half).tooLow && HorizonPlan(half).tooLow && DotsPlan(half).tooLow)
    }

    /** From the times down to the buttons: every row of words has its own height. */
    private fun wordsHaveRoom(name: String, words: WordsPlace, times: Float, buttons: Float) {
        val t = words.text
        assertTrue("$name: the small row is under the times", words.small - 12f * t >= times + 3f)
        assertTrue("$name: the title is under the times", words.title - 28f * t >= times + 3f)
        assertTrue("$name: the words are under the small row", words.first - 21f * t >= words.small + 4f)
        assertTrue("$name: the next line is above the buttons", words.next + 7f * t <= buttons)
        assertTrue("$name: the artist is above the buttons", words.artist + 5f * t <= buttons)
    }

    @Test fun nothingLiesOnAnythingElse() {
        for (room in rooms) {
            val l = LoopPlan(room)
            if (!l.tooLow) {
                wordsHaveRoom("Loop on $room", l.words, l.line.shut + UNDER_LINE, l.row - l.step / 2f)
                assertTrue("$room: open, the times are above the buttons", l.line.open + UNDER_LINE + 5f <= l.row - l.step / 2f)
                assertTrue("$room: the lyrics end above the loop", l.list.bottom <= l.line.open - l.loop - l.hole)
                assertTrue("$room: the quiet buttons have room", l.quiet >= 36f && l.quietX(4) + 22f <= l.previousX - l.step / 2f + 1f)
                assertTrue("$room: play is inside the line", l.play + CurveRoom.LINE / 2f + 6f <= l.loop)
            }
            val h = HorizonPlan(room)
            if (!h.tooLow) {
                wordsHaveRoom("Horizon on $room", h.words, h.top.shut + h.planet.ends + UNDER_LINE, h.row.shut - 14f)
                val lowest = h.top.open + maxOf(h.planet.depth, h.planet.playY + h.planet.play)
                assertTrue("$room: open, the buttons are above the row", lowest <= h.row.open - 14f)
                assertTrue("$room: the lyrics end above the planet", h.list.bottom <= h.top.open)
                assertTrue("$room: play and next are apart", hypot(h.planet.stepX, h.planet.stepY - h.planet.playY) >= h.planet.play + h.planet.step / 2f + 8f)
            }
            val d = DotsPlan(room)
            if (!d.tooLow) {
                wordsHaveRoom("Dots on $room", d.words, d.line.shut + UNDER_LINE, d.buttons - d.play + 4f)
                assertTrue("$room: open, the times are above play", d.line.open + UNDER_LINE + 5f <= d.buttons - d.play)
                assertTrue("$room: play is above the row", d.buttons + d.play <= d.row - 12f)
                assertTrue("$room: the print ends above the song", d.print.played.shut <= d.line.shut - 12f)
            }
        }
    }

    @Test fun playAndTheSongAreUnderTheThumbShutAndOpen() {
        for (room in phones) {
            // A thumb is as long on every phone: it reaches this far up from the bottom.
            val reach = room.h - 535f..room.h - 95f
            val l = LoopPlan(room)
            val h = HorizonPlan(room)
            val d = DotsPlan(room)
            for (v in listOf(0f, 1f)) {
                assertTrue("Loop $room", l.line.at(v) - l.loop in reach && l.line.at(v) in reach)
                assertTrue("Horizon $room", h.top.at(v) + h.planet.playY in reach && h.top.at(v) + h.planet.ends in reach)
                assertTrue("Dots $room", d.buttons in reach && d.line.at(v) in reach)
            }
        }
    }

    @Test fun theLoopIsOneUnbrokenLine() {
        val line = loopLine(412f, 600f, 60f, PageRoom.SIDE, 1f)
        val far = (1 until line.size).maxOf { hypot(line.xs[it] - line.xs[it - 1], line.ys[it] - line.ys[it - 1]) }
        assertTrue(far < 9f)
        assertEquals(24.5f, line.pointAt(0f).x, 0.01f)
        assertEquals(387.5f, line.pointAt(1f).x, 0.01f)
        assertEquals(480f, line.ys.min(), 0.1f)
        assertEquals(363f + 2f * PI.toFloat() * 60f, line.length, 1f)
    }

    @Test fun aFingerTakesTheSongRoundTheLoop() {
        val line = loopLine(412f, 600f, 60f, PageRoom.SIDE, 1f)
        var at = line.fractionNear(150f, 600f)
        fun go(x: Float, y: Float) {
            val next = line.follow(Offset(x, y), at, step = 48f, off = 22f)
            assertTrue("back from $at to $next at $x, $y", next >= at - 0.002f)
            assertTrue("a jump from $at to $next at $x, $y", next - at < 0.1f)
            at = next
        }
        for (x in 150..206 step 8) go(x.toFloat(), 604f)
        // A finger never stays exactly on the line.
        for (i in 0..60) {
            val a = (0.5f - 2f * i / 60f) * PI.toFloat()
            val r = 60f + 9f * sin(i.toFloat())
            go(206f + r * cos(a), 540f + r * sin(a))
        }
        for (x in 206..380 step 8) go(x.toFloat(), 596f)
        assertTrue(at > 0.95f)
    }

    @Test fun onAnotherPartOfTheLoopTheSongGoesOverToIt() {
        val line = loopLine(412f, 600f, 60f, PageRoom.SIDE, 1f)
        val start = line.fractionNear(100f, 600f)
        // Straight on past the crossing, without the turn.
        var at = start
        for (x in 100..330 step 10) at = line.follow(Offset(x.toFloat(), 600f), at, step = 48f, off = 22f)
        assertEquals(line.fractionNear(330f, 600f), at, 0.01f)
    }

    @Test fun aTapWhereTheLineCrossesStaysOnTheSongsOwnPart() {
        val line = loopLine(412f, 600f, 60f, PageRoom.SIDE, 1f)
        val before = line.fractionNear(180f, 600f)
        val after = line.fractionNear(232f, 600f)
        assertTrue(line.tapped(Offset(206f, 602f), before, slack = 6f) < 0.4f)
        assertTrue(line.tapped(Offset(206f, 602f), after, slack = 6f) > 0.6f)
        // Elsewhere it is simply the nearest place.
        assertEquals(line.fractionNear(206f, 480f), line.tapped(Offset(206f, 478f), before, slack = 6f), 0.01f)
    }

    @Test fun aBentEdgeMeetsTheHoleWithoutACorner() {
        val turn = LoopHole(loop = 60f, hole = 74f, bend = 18f)
        assertEquals(87.6f, turn.dx, 0.1f)
        assertEquals(17.7f, turn.meets, 0.1f)
        // The two circles touch in one point: their middles are as far apart as both radii.
        assertEquals(74f + 18f, hypot(turn.dx, turn.dy), 0.01f)
    }

    @Test fun thePlanetsLineIsAlwaysAsFarFromItsEdge() {
        for (w in listOf(360f, 412f, 800f)) {
            val p = Planet(w, play = 39f, step = 56f, sky = 31f)
            val line = p.line(top = 500f, dp = 1f)
            for (i in 0 until line.size) assertEquals(p.radius - 16f, hypot(line.xs[i] - w / 2f, line.ys[i] - 500f - p.radius), 0.05f)
            assertEquals(24.5f, line.xs.first(), 0.05f)
            assertEquals(500f + p.ends, line.ys.first(), 0.05f)
        }
    }

    @Test fun theDotsGetSmallerDownToNothing() {
        val print = DotsPlan(drawn).print
        for (v in listOf(0f, 0.5f, 1f)) for (knob in listOf(27f, 206f, 385f)) for (x in listOf(27f, 206f, 385f)) {
            val r = (0..20).map { print.radius(x, print.y(it, v), knob, v) }
            assertTrue(r.zipWithNext().all { (a, b) -> b <= a })
            assertEquals(0f, r.last(), 0f)
        }
        // Where the song has been they reach further down.
        val y = print.y(9, 0f)
        assertTrue(print.radius(60f, y, knob = 200f, v = 0f) > print.radius(340f, y, knob = 200f, v = 0f))
        assertEquals(385f, print.x(15, 0), 0.01f)
    }

    @Test fun driftHasRoomForEverythingOnEveryPhone() {
        for (room in rooms) {
            val p = DriftPlan(room)
            val t = room.text
            val line = p.line - DriftPlan.WAVE - 3f
            assertFalse("$room", p.tooLow)
            assertTrue("$room: the next line is above the song's", p.words.next + 7f * t <= line)
            assertTrue("$room: the artist is above the song's line", p.words.artist + 6f * t <= line)
            assertTrue("$room: the times are under it", p.times - 10f * t >= p.line + DriftPlan.WAVE + 3f)
            assertTrue("$room: play is under the times", p.buttons - p.play >= p.times + 4f)
            assertTrue("$room: the quiet row is under play", p.row - 14f >= p.buttons + p.play)
            assertTrue("$room: all of it is on the screen", p.row + 22f <= room.bottom)
            assertTrue("$room: the lyrics end above the song's line", p.list.bottom <= line)
            assertTrue("$room: the words are pulled up", p.carry > 0f)
        }
        assertTrue(DriftPlan(PageRoom(412f, 450f, 44f, 0f)).tooLow)
    }

    @Test fun driftShowsTheWholeCoverInOneSong() {
        for (room in phones) {
            val p = DriftPlan(room)
            fun left(song: Float) = (p.w - p.side) / 2f + p.aside(song)
            assertEquals("the left side at the start", 0f, left(0f), 0.01f)
            assertEquals("the right side at the end", p.w, left(1f) + p.side, 0.01f)
        }
    }

    @Test fun softSteps() {
        for (f in listOf(::smooth, ::glide)) {
            assertEquals(0f, f(-1f), 0f)
            assertEquals(0f, f(0f), 0f)
            assertEquals(0.5f, f(0.5f), 0.001f)
            assertEquals(1f, f(1f), 0f)
            assertEquals(1f, f(3f), 0f)
        }
        assertTrue(abs(part(3f, 2f, 4f) - 0.5f) < 0.001f)
    }
}
