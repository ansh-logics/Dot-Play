package com.anshbhatt.dotmusic.android.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** The upright S-Curve: one long line, with everything else on one side of it. */
class FlowPlanTest {
    private val phones = listOf(
        PageRoom(360f, 640f, 24f, 0f),
        PageRoom(360f, 640f, 24f, 48f),
        PageRoom(360f, 740f, 32f, 24f),
        PageRoom(384f, 832f, 36f, 24f),
        PageRoom(393f, 851f, 40f, 24f),
        PageRoom(408f, 907f, 44f, 24f),
        PageRoom(412f, 915f, 44f, 48f),
        PageRoom(448f, 998f, 52f, 24f),
    )
    private val plans = (phones + phones.map { it.copy(text = 1.15f) } + phones.map { it.copy(text = 1.3f) }).map { it to FlowPlan(it) }.filter { !it.second.tooLow }
    private val steps = (0..20).map { it / 20f }

    @Test fun onTheDrawnPhoneTheNumbersAreTheDrawings() {
        val p = FlowPlan(PageRoom(412f, 915f, roof = 44f, floor = 24f))
        assertEquals(862f, p.row, 1f)
        assertEquals(775f, p.words.first, 1f)
        assertEquals(738f, p.words.small, 1f)
        assertEquals(145f, p.left, 1f)
        assertEquals(345f, p.playX.shut, 1f)
        assertEquals(395f, p.playY.shut, 2f)
        assertEquals(367f, p.nextX.shut, 1f)
        assertEquals(485f, p.nextY.shut, 3f)
        assertEquals(234f, p.playX.open, 1f)
        assertEquals(776f, p.playY.open, 1f)
        assertEquals(712f, p.title, 1f)
        assertEquals(322f, p.list.first, 1f)
        val shut = p.curve(0f)
        assertEquals(listOf(97, 201, 85, 239), shut.r.map { Math.round(it) })
        assertEquals(listOf(145, 395, 605, 926), shut.y.map { Math.round(it) })
        val open = p.curve(1f)
        assertEquals(listOf(100, 230, 121, 259), open.r.map { Math.round(it) })
        assertEquals(62f, p.quietX(0).shut, 2f)
        assertEquals(92f, p.quietX(0).open, 2f)
        assertEquals(378f, p.quietX(4).shut, 1f)
    }

    @Test fun everyPhoneHasRoomForItButHalfAScreenHasNot() {
        for (room in phones) assertFalse("$room", FlowPlan(room).tooLow)
        assertTrue(FlowPlan(PageRoom(412f, 450f, 44f, 0f)).tooLow)
        assertTrue(FlowPlan(PageRoom(320f, 480f, 24f, 0f)).tooLow)
    }

    @Test fun theLineIsUnbrokenAndKeepsItsDistanceToTheCover() {
        for ((room, p) in plans) for (v in steps) {
            val c = p.curve(v)
            assertTrue("$room at $v: ${c.r.toList()}", c.r.all { it > 1f })
            // Neighbours touch: from one middle to the next it is both radii.
            for (i in 0..2) assertEquals("$room at $v", c.r[i] + c.r[i + 1], hypot(c.x[i + 1] - c.x[i], c.y[i + 1] - c.y[i]), 0.05f)
            val line = c.points(1f)
            for (i in 1 until line.size) {
                val step = hypot(line.xs[i] - line.xs[i - 1], line.ys[i] - line.ys[i - 1])
                assertEquals("$room at $v: a step of the line", c.length / (line.size - 1), step, 0.1f)
            }
            // The way over to the cover is straight across the line.
            for (f in listOf(0.1f, 0.35f, 0.6f, 0.9f)) {
                val a = c.pointAt(f - 0.002f)
                val b = c.pointAt(f + 0.002f)
                val out = c.coverAt(f)
                assertEquals(0f, ((b.x - a.x) * out.x + (b.y - a.y) * out.y) / hypot(b.x - a.x, b.y - a.y), 0.02f)
            }
        }
    }

    @Test fun theLineStaysOnThePageAndEndsAtItsFoot() {
        for ((room, p) in plans) for (v in steps) {
            val line = p.curve(v).points(1f)
            assertTrue("$room at $v", line.xs.max() <= room.w - PageRoom.SIDE - PageRoom.CAP + 0.5f)
            assertTrue("$room at $v: ${line.xs.min()}", line.xs.min() >= 8f)
            assertTrue("$room at $v: ends at ${line.ys.last()}", line.ys.max() <= room.bottom - 5f && line.ys.last() >= room.bottom - 90f)
        }
    }

    @Test fun theCoverReachesTheScreensSidesAtTheTopAndTheFoot() {
        for ((room, p) in plans) {
            val shut = p.curve(0f)
            assertTrue("$room", shut.x[0] + shut.r[0] >= room.w)
            // Down at the foot of the shut page the edge is outside the screen.
            val low = room.h - shut.y[3]
            val foot = shut.x[3] - kotlin.math.sqrt((shut.r[3] * shut.r[3] - low * low).coerceAtLeast(0f))
            assertTrue("$room: the edge ends at $foot", foot <= 0.6f)
        }
    }

    /** How far a round button is from the middle of the line. */
    private fun FlowPlan.fromLine(x: Float, y: Float, radius: Float, v: Float) = curve(v).points(1f).distanceTo(x, y) - radius

    @Test fun theButtonsKeepClearOfTheLineOfEachOtherAndOfTheSides() {
        for ((room, p) in plans) for (v in listOf(0f, 1f)) {
            val swollen = 6f
            assertTrue("$room at $v: play", p.fromLine(p.playX.at(v), p.playY.at(v), p.pool, v) >= swollen)
            for ((x, y) in listOf(p.previousX to p.previousY, p.nextX to p.nextY)) {
                assertTrue("$room at $v: ${p.fromLine(x.at(v), y.at(v), p.pond, v)}", p.fromLine(x.at(v), y.at(v), p.pond, v) >= swollen)
                assertTrue("$room at $v", x.at(v) + p.pond <= room.w - 8f)
                val apart = hypot(x.at(v) - p.playX.at(v), y.at(v) - p.playY.at(v))
                assertTrue("$room at $v: play and its neighbour are $apart apart", apart >= p.play + 22f)
            }
            assertTrue("$room at $v", p.playX.at(v) + p.pool <= room.w - 20f)
        }
    }

    @Test fun onTheirWayDownTheButtonsKeepClearOfTheLineAndSoDoTheQuietOnes() {
        for ((room, p) in plans) for (v in steps) {
            val line = p.curve(p.lead(v)).points(1f)
            for ((name, x, y) in listOf(Triple("play", p.playX, p.playY), Triple("previous", p.previousX, p.previousY), Triple("next", p.nextX, p.nextY))) {
                val gap = line.distanceTo(x.at(v), y.at(v)) - if (name == "play") p.pool else p.pond
                assertTrue("$room at $v: $name is ${gap}dp from the line", gap >= 4.5f)
            }
            val first = p.quietX(0).at(p.lead(v)) - p.curve(p.lead(v)).xAt(p.row)
            assertTrue("$room at $v: the heart is ${first}dp from the line", first >= 22f)
        }
    }

    @Test fun theWordsHaveTheirOwnRows() {
        for ((room, p) in plans) {
            val t = room.text
            val w = p.words
            assertTrue("$room: ${p.width}", p.width >= 200f)
            assertTrue("$room: the words are under the small row", w.first - 21f * t >= w.small + 4f)
            assertTrue("$room: the next line is above the quiet buttons", w.next + 7f * t <= p.row - 11f)
            assertTrue("$room: the artist is above the quiet buttons", w.artist + 5f * t <= p.row - 12f)
            // Nothing written is on the line.
            for (y in listOf(w.small, w.small - 12f * t, w.title, w.title - 26f * t, w.first - 21f * t, w.artist, w.next)) {
                assertTrue("$room: a row at $y", p.curve(0f).xAt(y) + 8f <= p.left)
            }
            // Under the buttons, over the words, the line comes by.
            assertTrue("$room", p.curve(0f).let { it.y[2] + it.line(2) } <= w.small - 11f * t - 3f)
        }
    }

    @Test fun onTheDrawnPhoneTheLyricsAreAsWideAsInTheDrawing() {
        val p = FlowPlan(PageRoom(412f, 915f, roof = 44f, floor = 24f))
        assertEquals(239f, p.rowWidth, 2f)
        assertEquals(p.curve(1f).xAt(313f) + 20f, p.rowX(322f, 1f), 0.5f)
    }

    @Test fun openTheLyricsAreBesideTheLineAndTheirRowsAreAsWideAsTheyMayBe() {
        for ((room, p) in plans) {
            assertTrue("$room: ${p.rowWidth}", p.rowWidth >= 180f)
            for (i in 0..30) {
                val y = p.list.top + p.list.height * i / 30f
                // Rows that are fading out at the top may go a little past the page's side.
                if (y >= p.list.top + 24f) assertTrue("$room at $y", p.rowX(y, 1f) + p.rowWidth <= room.w - if (y >= p.list.top + 50f) PageRoom.SIDE - 0.5f else 0f)
                // The letters of the row, from its feet up to its head; at the very top of the list they have faded out.
                for (up in listOf(0f, 10f, 20f)) if (y - up >= p.list.top + 12f) assertTrue("$room at $y", p.rowX(y, 1f) >= p.curve(1f).xAt(y - up) + 13.5f)
            }
            assertTrue("$room: the lyrics end over the title", p.list.bottom <= p.title - 12f * room.text)
            assertTrue("$room: the title is over the buttons", p.title + 5f <= p.playY.open - p.pool)
            assertTrue("$room: the buttons are over the quiet ones", p.playY.open + p.pool <= p.row - 14f)
            // The line being sung starts under the title's place and goes with it.
            assertEquals("$room", p.left, p.rowX(p.words.first, 0f), 0.01f)
        }
    }

    @Test fun theRoundButtonsAtTheTopAreOnTheCover() {
        for ((room, p) in plans) for (v in steps) {
            val c = p.curve(v)
            val x = room.w - PageRoom.SIDE - 22f
            val y = room.roof + PageRoom.PAGE_TOP + 22f
            // Either the cover still has the whole width there, or the button is well inside its first circle.
            val inside = c.r[0] - hypot(x - c.x[0], y - c.y[0]) - 22f
            assertTrue("$room at $v: ${inside}dp inside", y + 22f <= c.y[0] || inside >= 3f)
        }
    }

    @Test fun playAndTheSongAreUnderTheThumbShutAndOpen() {
        for ((room, p) in plans) {
            if (room.text > 1f) continue
            assertTrue("$room", p.playY.shut in room.h - 545f..room.h - 95f)
            assertTrue("$room", p.playY.open in room.h - 535f..room.h - 80f)
        }
    }

    @Test fun thePiecesOfTheLineAreTheLine() {
        val p = FlowPlan(phones.last())
        for (v in listOf(0f, 0.4f, 1f)) {
            val c = p.curve(v)
            var long = 0f
            var end = c.pointAt(0.2f)
            c.pieces(c.length * 0.2f, c.length * 0.9f) { i, angle, sweep ->
                long += abs(sweep) * c.line(i)
                // Each piece starts where the one before ended.
                assertEquals(end.x, c.x[i] + c.line(i) * cos(angle), 0.05f)
                assertEquals(end.y, c.y[i] + c.line(i) * sin(angle), 0.05f)
                end = androidx.compose.ui.geometry.Offset(c.x[i] + c.line(i) * cos(angle + sweep), c.y[i] + c.line(i) * sin(angle + sweep))
            }
            assertEquals(c.length * 0.7f, long, 0.05f)
            assertEquals(c.pointAt(0.9f).x, end.x, 0.05f)
            assertEquals(c.pointAt(0.9f).y, end.y, 0.05f)
        }
    }
}
