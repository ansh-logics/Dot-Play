package com.anshbhatt.dotmusic.android.ui.kinetic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.floor

class KineticMotionTest {

    private data class Spec(val text: String, val start: Double, val end: Double, val line: Int)

    private fun mk(specs: List<Spec>): List<KineticWord> =
        specs.mapIndexed { i, spec ->
            KineticWord(
                text = spec.text,
                start = spec.start,
                end = spec.end,
                line = spec.line,
                first = i == 0 || specs[i - 1].line != spec.line,
                last = i == specs.size - 1 || specs[i + 1].line != spec.line,
            )
        }

    private val texts = listOf("river", "stone", "light", "glass", "ember", "night", "cloud", "storm")

    /** Evenly spaced words, eight to a line. */
    private fun steady(
        count: Int,
        spacing: Double,
        dur: Double,
        t0: Double = 1.0,
        line0: Int = 0,
    ): List<Spec> =
        List(count) { i ->
            Spec(
                text = texts[i % texts.size],
                start = t0 + i * spacing,
                end = t0 + i * spacing + dur,
                line = line0 + i / 8,
            )
        }

    private fun fast(): MotionTrack = KineticMotion.buildMotionTrack(mk(steady(40, 0.2, 0.18)))
    private fun slow(): MotionTrack = KineticMotion.buildMotionTrack(mk(steady(40, 0.9, 0.5)))

    /** About 20 s: a fast run, a long gap, a slow run with one held word. */
    private fun mixed(): List<KineticWord> {
        val a = steady(32, 0.2, 0.18, 1.0, 0)
        val b = steady(10, 0.9, 0.5, 10.5, 10).toMutableList()
        b[4] = Spec("forever", b[4].start, b[4].start + 0.85, b[4].line)
        val c = steady(8, 0.35, 0.3, 20.0, 20)
        return mk(a + b + c)
    }

    /** Many short lines at a mid tempo, so cards have several layouts and moves to choose from. */
    private fun lines(count: Int): List<KineticWord> {
        val specs = mutableListOf<Spec>()
        var t = 1.0
        for (l in 0 until count) {
            val len = 3 + (l % 2)
            for (k in 0 until len) {
                specs.add(Spec(texts[(l * 3 + k) % texts.size], t, t + 0.3, l))
                t += 0.35
            }
            t += 0.8
        }
        return mk(specs)
    }

    // --- helpers ---

    @Test
    fun `hash32 is stable and depends on the index`() {
        assertEquals(KineticMotion.hash32(3, "hello"), KineticMotion.hash32(3, "hello"))
        assertNotEquals(KineticMotion.hash32(0, "a"), KineticMotion.hash32(1, "a"))
    }

    @Test
    fun `isFiller spots small connecting words`() {
        for (w in listOf("the", "The,", "I", "ka")) {
            assertTrue(KineticMotion.isFiller(w))
        }
        assertFalse(KineticMotion.isFiller("midnight"))
    }

    @Test
    fun `swingHalf is one swing per four words, within limits`() {
        assertEquals(0.8, KineticMotion.swingHalf(0.2), 0.005)
        assertEquals(2.0, KineticMotion.swingHalf(0.5), 0.005)
        assertEquals(KineticMotion.MOTION.HALF_LO, KineticMotion.swingHalf(0.05), 1e-9)
        assertEquals(KineticMotion.MOTION.HALF_HI, KineticMotion.swingHalf(2.0), 1e-9)
    }

    @Test
    fun `glyphUnits counts wide scripts as wider`() {
        assertEquals(5.0, KineticMotion.glyphUnits("hello"), 1e-9)
        assertEquals(4.65, KineticMotion.glyphUnits("사랑해"), 0.005)
        assertEquals(7.75, KineticMotion.glyphUnits("ありがとう"), 0.005)
        assertEquals(4.55, KineticMotion.glyphUnits("愛 me"), 0.005)
    }

    // --- buildMotionTrack tempo ---

    @Test
    fun `handles empty input`() {
        val track = KineticMotion.buildMotionTrack(emptyList())
        assertEquals(0, track.n)
        val c = KineticMotion.cameraAt(track, 5.0)
        assertEquals(0.0, c.x, 1e-9)
        assertEquals(0.0, c.y, 1e-9)
        assertEquals(0.0, c.tilt, 1e-9)
        assertEquals(0.0, c.roll, 1e-9)
        assertEquals(1.0, c.scale, 1e-9)
    }

    @Test
    fun `maps word speed to swing speed`() {
        val f = fast()
        val s = slow()
        val fh = f.half[f.n - 1]
        val sh = s.half[s.n - 1]
        assertTrue(f.energy[f.n - 1] > 0.9)
        assertEquals(0.8, fh, 5e-6)
        assertTrue(s.energy[s.n - 1] < 0.1)
        assertEquals(KineticMotion.MOTION.HALF_HI, sh, 5e-6)
        assertTrue(fh < sh / 2.0)
    }

    @Test
    fun `sways faster for every step up in word speed`() {
        val halves = listOf(0.9, 0.7, 0.6, 0.5, 0.4, 0.35, 0.3, 0.25, 0.2, 0.15).map { spacing ->
            val track = KineticMotion.buildMotionTrack(mk(steady(40, spacing, spacing * 0.8)))
            track.half[track.n - 1]
        }
        for (k in 1 until halves.size) {
            assertTrue(halves[k] <= halves[k - 1])
        }
        // the common singing range is spread out, not bunched
        assertTrue(halves[2] / halves[8] > 2.5)
        assertTrue(halves.last() >= KineticMotion.MOTION.HALF_LO)
    }

    @Test
    fun `eases into a new tempo instead of stepping`() {
        val a = steady(16, 0.6, 0.5, 1.0, 0)
        val b = steady(32, 0.2, 0.18, 1.0 + 16 * 0.6, 2)
        val c = steady(16, 0.6, 0.5, b[31].start + 0.6, 6)
        val track = KineticMotion.buildMotionTrack(mk(a + b + c))
        assertTrue(track.half[4] > 2 * track.half[40])
        val dt = 1.0 / 120.0
        val end = c[15].end + 3.0
        var prevPhase = KineticMotion.phaseAt(track, 0.0)
        var prevVel = Double.NaN
        var t = dt
        while (t <= end) {
            val p = KineticMotion.phaseAt(track, t)
            val v = (p - prevPhase) / dt
            assertTrue(v > 0.0)
            if (!prevVel.isNaN()) {
                assertTrue(abs(v - prevVel) < 0.05)
            }
            prevPhase = p
            prevVel = v
            t += dt
        }
    }

    @Test
    fun `phase always moves forward`() {
        val track = KineticMotion.buildMotionTrack(mixed())
        assertEquals(track.n + 1, track.phase.size)
        for (i in 0 until track.n) {
            assertTrue(track.phase[i + 1] > track.phase[i])
        }
    }

    @Test
    fun `drifts slowly across a long gap`() {
        val a = steady(8, 0.3, 0.25, 1.0, 0)
        val b = steady(8, 0.3, 0.25, a[7].start + 8.0, 1)
        val track = KineticMotion.buildMotionTrack(mk(a + b))
        val adv = track.phase[8] - track.phase[7]
        val gap = track.gap[7]
        val idle = 1.0 / KineticMotion.MOTION.IDLE_HALF
        // two ramps to and from the idle speed, idle in between
        val plain = (KineticMotion.MOTION.RAMP * (track.vel[7] + idle)) / 2.0 +
            (gap - 2 * KineticMotion.MOTION.RAMP) * idle +
            (KineticMotion.MOTION.RAMP * (idle + track.vel[8])) / 2.0
        assertTrue(abs(adv - plain) <= 0.5 + 1e-9)
        assertTrue(adv < gap * idle + 1.5)
    }

    @Test
    fun `survives words that start together`() {
        // a duet: the second voice doubles some words at the same instant
        val specs = steady(24, 0.3, 0.25, 1.0, 0)
        val doubled = mutableListOf<Spec>()
        specs.forEachIndexed { i, w ->
            doubled.add(w)
            if (i % 3 == 1) doubled.add(Spec(w.text, w.start, w.end + 0.1, w.line))
        }
        val track = KineticMotion.buildMotionTrack(mk(doubled))
        for (i in 0 until track.n) {
            assertTrue(track.phase[i + 1] >= track.phase[i])
            assertTrue(track.half[i].isFinite())
            assertTrue(track.energy[i].isFinite())
        }
        for (w in doubled) {
            for (t in listOf(w.start - 0.001, w.start, w.start + 0.001)) {
                val c = KineticMotion.cameraAt(track, t)
                assertTrue(c.x.isFinite())
                assertTrue(c.scale.isFinite())
                assertTrue(abs(c.x) <= 1.0)
            }
        }
        val dt = 1.0 / 120.0
        var prev = KineticMotion.cameraAt(track, 0.0).x
        var t = dt
        while (t <= 10.0) {
            val x = KineticMotion.cameraAt(track, t).x
            assertTrue(abs(x - prev) < 0.12)
            prev = x
            t += dt
        }
    }

    @Test
    fun `copes with a song that has no usable intervals`() {
        // single-word lines three seconds apart
        val specs = List(8) { i -> Spec(texts[i], 2.0 + i * 3.0, 2.6 + i * 3.0, i) }
        val track = KineticMotion.buildMotionTrack(mk(specs))
        for (i in 0 until track.n) {
            assertTrue(track.half[i] >= KineticMotion.MOTION.HALF_LO)
            assertTrue(track.half[i] <= KineticMotion.MOTION.HALF_HI)
            assertTrue(track.energy[i] >= 0.0)
            assertTrue(track.energy[i] <= 1.0)
            assertTrue(track.phase[i + 1] > track.phase[i])
        }
        assertEquals(8, track.cards.size)
        var t = 0.0
        while (t <= 30.0) {
            val c = KineticMotion.cameraAt(track, t)
            assertTrue(abs(c.x) <= 1.0)
            assertTrue(c.scale >= 1.0)
            assertTrue(c.scale <= 1.111)
            t += 0.05
        }
    }

    @Test
    fun `lands a new line on a camera reversal`() {
        val a = steady(8, 0.3, 0.25, 1.0, 0)
        // a gap whose natural landing is close enough to a reversal to be nudged onto it
        val b = steady(8, 0.3, 0.25, a[7].start + 1.6, 1)
        val track = KineticMotion.buildMotionTrack(mk(a + b))
        val p = track.phase[8]
        assertNotEquals(0.0, track.nudge[7], 0.0)
        assertTrue(abs(p - floor(p) - 0.5) < 1e-9)
        assertEquals(p, KineticMotion.phaseAt(track, b[0].start), 5e-10)
    }

    @Test
    fun `ignores evenly split lines for tempo`() {
        val a = steady(16, 0.3, 0.25, 1.0, 0)
        val t0 = a[15].start + 0.3
        val even = List(6) { i -> Spec(texts[i], t0 + i * 0.6, t0 + (i + 1) * 0.6, 2) }
        val b = steady(16, 0.3, 0.25, t0 + 3.6, 3)
        val track = KineticMotion.buildMotionTrack(mk(a + even + b))
        for (i in 16 until 22) {
            assertEquals(track.half[15], track.half[i], 1e-9)
        }
    }

    // --- cameraAt ---

    @Test
    fun `is continuous and bounded`() {
        val track = KineticMotion.buildMotionTrack(mixed())
        val dt = 1.0 / 120.0
        var prev = KineticMotion.cameraAt(track, 0.0).x
        var t = dt
        while (t <= 24.0) {
            val c = KineticMotion.cameraAt(track, t)
            assertTrue(abs(c.x - prev) < 0.12)
            assertTrue(abs(c.x) <= 1.0)
            assertTrue(c.scale >= 1.0)
            assertTrue(c.scale <= 1.111)
            prev = c.x
            t += dt
        }
    }

    @Test
    fun `is a pure function of time`() {
        val track = KineticMotion.buildMotionTrack(mixed())
        val early = KineticMotion.cameraAt(track, 3.21)
        assertEquals(early, KineticMotion.cameraAt(track, 3.21))
        val late = KineticMotion.cameraAt(track, 15.5)
        assertEquals(early, KineticMotion.cameraAt(track, 3.21))
        assertEquals(late, KineticMotion.cameraAt(track, 15.5))
    }

    @Test
    fun `stays sane outside the lyrics`() {
        val track = KineticMotion.buildMotionTrack(mixed())
        val before = KineticMotion.cameraAt(track, 0.2)
        val after = KineticMotion.cameraAt(track, 90.0)
        assertTrue(before.x.isFinite())
        assertEquals(1.0, before.scale, 1e-9)
        assertTrue(after.x.isFinite())
    }

    @Test
    fun `scales camera motion by amount`() {
        val track1 = KineticMotion.buildMotionTrack(mixed(), MotionOptions(amount = 1.0))
        val track03 = KineticMotion.buildMotionTrack(mixed(), MotionOptions(amount = 0.3))
        assertEquals(1.0, track1.amount, 1e-9)
        assertEquals(0.3, track03.amount, 1e-9)

        var t = 0.0
        while (t <= 24.0) {
            val c1 = KineticMotion.cameraAt(track1, t)
            val c03 = KineticMotion.cameraAt(track03, t)

            assertTrue(abs(c03.x) <= 0.3 * abs(c1.x) + 1e-9)
            assertTrue(c03.scale - 1.0 <= 0.3 * (c1.scale - 1.0) + 1e-9)
            t += 0.1
        }
    }

    // --- cards ---

    @Test
    fun `cover every word, stay in one line, and vary placement`() {
        val words = mixed()
        val track = KineticMotion.buildMotionTrack(words)
        var next = 0
        track.cards.forEachIndexed { ci, card ->
            assertEquals(next, card.from)
            assertTrue(card.to >= card.from)
            assertTrue(card.to - card.from + 1 <= 7)
            for (i in card.from..card.to) {
                assertEquals(words[card.from].line, words[i].line)
                assertEquals(ci, track.cardOf[i])
            }
            if (ci > 0) assertNotEquals(track.cards[ci - 1].align, card.align)
            next = card.to + 1
        }
        assertEquals(track.n, next)
    }

    @Test
    fun `still cover every word when two lines interleave`() {
        // two voices whose words alternate
        val specs = List(16) { i -> Spec(texts[i % 8], 1.0 + i * 0.25, 1.2 + i * 0.25, i % 2) }
        val words = mk(specs)
        val track = KineticMotion.buildMotionTrack(words)
        var next = 0
        track.cards.forEachIndexed { ci, card ->
            assertEquals(next, card.from)
            var rowNext = card.from
            for (row in card.rows) {
                assertEquals(rowNext, row.from)
                rowNext = row.to + 1
            }
            assertEquals(card.to + 1, rowNext)
            for (i in card.from..card.to) {
                assertEquals(ci, track.cardOf[i])
                assertEquals(words[card.from].line, words[i].line)
            }
            next = card.to + 1
        }
        assertEquals(track.n, next)
    }

    @Test
    fun `size wide-script rows so they fit`() {
        val lyric = listOf(
            Spec("사랑해", 1.0, 1.2, 0),
            Spec("너를", 1.25, 1.45, 0),
            Spec("정말", 1.5, 1.7, 0),
            Spec("많이", 1.75, 1.95, 0),
        )
        val hangul = KineticMotion.buildMotionTrack(mk(lyric))
        for (card in hangul.cards) {
            for (row in card.rows) {
                var units = (row.to - row.from).toDouble() // spaces
                for (i in row.from..row.to) units += KineticMotion.glyphUnits(lyric[i].text)
                assertEquals(units, row.chars, 0.005)
            }
        }
        val kana = KineticMotion.buildMotionTrack(mk(listOf(Spec("ありがとうございます", 1.0, 2.0, 0))))
        // ten kana are about ten em wide: the row must count at least 15 Latin units
        assertEquals(15.5, kana.cards[0].rows[0].chars, 0.005)
        for (card in hangul.cards) {
            for (row in card.rows) {
                if (row.tier != Tier.hero && row.to > row.from) {
                    assertTrue(row.chars <= 14.0)
                }
            }
        }
    }

    @Test
    fun `break on a pause inside a line`() {
        val track = KineticMotion.buildMotionTrack(
            mk(
                listOf(
                    Spec("river", 1.0, 1.2, 0),
                    Spec("stone", 1.25, 1.45, 0),
                    Spec("light", 2.3, 2.5, 0),
                    Spec("glass", 2.55, 2.75, 0),
                ),
            ),
        )
        assertNotEquals(track.cardOf[1], track.cardOf[2])
    }

    @Test
    fun `make a held word the hero`() {
        val words = mk(
            listOf(
                Spec("and", 1.0, 1.25, 0),
                Spec("then", 1.3, 1.55, 0),
                Spec("falling", 1.6, 2.8, 0),
                Spec("down", 2.85, 3.1, 0),
                Spec("again", 3.15, 3.4, 0),
            ),
        )
        val track = KineticMotion.buildMotionTrack(words)
        val card = track.cards[track.cardOf[2]]
        assertEquals(2, card.hero)
        val heroRow = card.rows.find { it.from == 2 }
        assertNotNull(heroRow)
        assertEquals(2, heroRow!!.from)
        assertEquals(2, heroRow.to)
        assertEquals(Tier.hero, heroRow.tier)
        assertTrue(heroRow.heavy)
        assertEquals(Entrance.snap, track.motion[2].entrance)
        assertTrue(track.motion[2].hold > 0.0)
        for (c in track.cards) {
            if (c.hero >= 0) assertFalse(KineticMotion.isFiller(words[c.hero].text))
        }
    }

    @Test
    fun `never picks a filler as hero, even when held`() {
        val words = mk(
            listOf(
                Spec("walking", 1.0, 1.25, 0),
                Spec("home", 1.3, 1.55, 0),
                Spec("to", 1.6, 2.8, 0),
                Spec("sleep", 2.85, 3.1, 0),
            ),
        )
        val track = KineticMotion.buildMotionTrack(words)
        for (c in track.cards) {
            assertNotEquals(2, c.hero)
        }
    }

    @Test
    fun `lay out rows by size and filler`() {
        val words = mk(
            listOf(
                Spec("of", 1.0, 1.18, 0),
                Spec("the", 1.2, 1.38, 0),
                Spec("midnight", 1.4, 1.58, 0),
                Spec("city", 1.6, 1.78, 0),
            ),
        )
        val track = KineticMotion.buildMotionTrack(words)
        assertEquals(1, track.cards.size)
        val row0 = track.cards[0].rows[0]
        assertEquals(0, row0.from)
        assertEquals(1, row0.to)
        assertEquals(Tier.small, row0.tier)
        assertFalse(row0.heavy)
        assertEquals(6.0, row0.chars, 1e-9)

        val row1 = track.cards[0].rows[1]
        assertEquals(2, row1.from)
        assertEquals(3, row1.to)
        assertEquals(Tier.main, row1.tier)

        for (card in KineticMotion.buildMotionTrack(mixed()).cards) {
            for (row in card.rows) {
                if (row.tier != Tier.hero) assertTrue(row.to - row.from + 1 <= 3)
            }
        }
    }

    // --- entrances ---

    @Test
    fun `are soft on slow songs`() {
        val track = slow()
        track.motion.forEachIndexed { i, m ->
            if (i != track.cards[track.cardOf[i]].hero) {
                assertEquals(Entrance.soft, m.entrance)
            }
        }
    }

    @Test
    fun `are quick on fast songs and never repeat back to back`() {
        val track = fast()
        val quick = setOf(Entrance.cut, Entrance.stretch, Entrance.zoom)
        track.motion.forEachIndexed { i, m ->
            val card = track.cards[track.cardOf[i]]
            if (i == card.hero) return@forEachIndexed
            assertTrue(m.entrance in quick)
            val prev = if (i > 0) track.motion[i - 1] else null
            if (prev != null && prev.entrance != Entrance.snap && prev.entrance != Entrance.soft) {
                assertNotEquals(prev.entrance, m.entrance)
            }
        }
    }

    @Test
    fun `keep durations in range and are deterministic`() {
        val track = KineticMotion.buildMotionTrack(mixed())
        val range = mapOf(
            Entrance.cut to (0.06 to 0.06),
            Entrance.snap to (0.14 to 0.36),
            Entrance.soft to (0.35 to 0.6),
            Entrance.slam to (0.09 to 0.32),
            Entrance.punch to (0.09 to 0.32),
            Entrance.rise to (0.09 to 0.32),
            Entrance.drop to (0.09 to 0.32),
            Entrance.skew to (0.09 to 0.32),
            Entrance.flip to (0.09 to 0.32),
            Entrance.stretch to (0.07 to 0.22),
            Entrance.zoom to (0.07 to 0.22),
        )
        for (m in track.motion) {
            val (lo, hi) = range.getValue(m.entrance)
            assertTrue(m.dur >= lo)
            assertTrue(m.dur <= hi)
            assertEquals(1, abs(m.dir))
        }
        assertEquals(track, KineticMotion.buildMotionTrack(mixed()))
    }

    @Test
    fun `uses provided entrances for non-hero words with energy at least 0_3`() {
        val allowed = listOf(Entrance.soft, Entrance.rise, Entrance.flip)
        val track = KineticMotion.buildMotionTrack(mixed(), MotionOptions(entrances = allowed))

        var checked = 0
        for (i in 0 until track.n) {
            val card = track.cards[track.cardOf[i]]
            if (i != card.hero && track.energy[i] >= 0.3) {
                assertTrue(track.motion[i].entrance in allowed)
                checked++
            }
        }
        assertTrue(checked > 0)
    }

    // --- variety ---

    @Test
    fun `never uses the same layout on two cards in a row`() {
        val track = KineticMotion.buildMotionTrack(lines(30))
        for (k in 1 until track.cards.size) {
            assertNotEquals(track.cards[k - 1].layout, track.cards[k].layout)
        }
    }

    @Test
    fun `never uses the same camera move on two cards in a row`() {
        val track = KineticMotion.buildMotionTrack(lines(30))
        for (k in 1 until track.cards.size) {
            assertNotEquals(track.cards[k - 1].move, track.cards[k].move)
        }
    }

    @Test
    fun `uses more than two layouts and moves across a song`() {
        val track = KineticMotion.buildMotionTrack(lines(30))
        assertTrue(track.cards.map { it.layout }.toSet().size > 2)
        assertTrue(track.cards.map { it.move }.toSet().size > 2)
    }

    @Test
    fun `puts one word per row in ladder and stair cards`() {
        val track = KineticMotion.buildMotionTrack(lines(30))
        for (c in track.cards) {
            if (c.layout != Layout.ladder && c.layout != Layout.stair) continue
            for (row in c.rows) {
                assertEquals(row.from, row.to)
            }
        }
    }

    @Test
    fun `keeps the camera finite, with no lift or roll before the first word`() {
        val track = KineticMotion.buildMotionTrack(lines(30))
        var t = 0.0
        while (t <= 60.0) {
            val c = KineticMotion.cameraAt(track, t)
            for (v in listOf(c.x, c.y, c.tilt, c.roll, c.scale)) {
                assertTrue(v.isFinite())
            }
            if (t < track.start[0]) {
                assertEquals(0.0, c.y, 1e-9)
                assertEquals(0.0, c.roll, 1e-9)
            }
            t += 0.05
        }
    }

    // --- preferred layouts ---

    @Test
    fun `keeps every card on the only preferred layout`() {
        val track = KineticMotion.buildMotionTrack(mixed(), MotionOptions(layouts = listOf(Layout.stack)))
        assertTrue(track.cards.size > 3)
        for (c in track.cards) {
            assertEquals(Layout.stack, c.layout)
        }
    }

    // --- entrance lead ---

    private fun leadTrack(): MotionTrack =
        KineticMotion.buildMotionTrack(
            mk(
                listOf(
                    Spec("river", 1.0, 1.2, 0),
                    Spec("stone", 1.5, 1.7, 0),
                    Spec("light", 1.65, 1.75, 0),
                    Spec("glass", 1.8, 1.95, 0),
                    Spec("ember", 2.3, 2.5, 0),
                    Spec("night", 4.3, 4.5, 1),
                    Spec("cloud", 4.8, 5.0, 1),
                    Spec("storm", 4.95, 5.05, 1),
                    Spec("after", 5.45, 5.65, 1),
                ),
            ),
        )

    @Test
    fun `gives every word a lead within the tuning range`() {
        val track = leadTrack()
        assertEquals(9, track.n)
        for (m in track.motion) {
            assertTrue(m.lead >= 0.0)
            assertTrue(m.lead <= KineticMotion.MOTION.LEAD_MAX)
        }
    }

    @Test
    fun `never eats more than half of the previous gap`() {
        val track = leadTrack()
        for (i in 1 until track.n) {
            assertTrue(track.motion[i].lead <= 0.5 * track.gap[i - 1] + 1e-9)
        }
    }

    @Test
    fun `keeps start minus lead in word order`() {
        val track = leadTrack()
        for (i in 1 until track.n) {
            assertTrue(track.start[i] - track.motion[i].lead >= track.start[i - 1] - track.motion[i - 1].lead)
        }
    }

    @Test
    fun `reports -1 before the song and the last word after it`() {
        val track = leadTrack()
        assertEquals(-1, KineticMotion.leadIndex(track, track.start[0] - 5.0))
        assertEquals(track.n - 1, KineticMotion.leadIndex(track, track.start[track.n - 1] + 5.0))
    }

    @Test
    fun `shows a word no later than its own lead time or onset`() {
        val track = leadTrack()
        for (i in 0 until track.n) {
            assertTrue(KineticMotion.leadIndex(track, track.start[i] - track.motion[i].lead + 1e-6) >= i)
            assertTrue(KineticMotion.leadIndex(track, track.start[i]) >= i)
        }
    }

    @Test
    fun `never goes backwards as time moves on`() {
        val track = leadTrack()
        var prev = KineticMotion.leadIndex(track, track.start[0] - 2.0)
        var t = track.start[0] - 2.0 + 0.01
        while (t <= track.start[track.n - 1] + 2.0) {
            val i = KineticMotion.leadIndex(track, t)
            assertTrue(i >= prev)
            prev = i
            t += 0.01
        }
    }

    // --- wordHit ---

    private fun hitTrack(): MotionTrack =
        KineticMotion.buildMotionTrack(
            mk(
                listOf(
                    Spec("forever", 1.0, 2.0, 0),
                    Spec("one", 2.3, 2.45, 0),
                    Spec("two", 2.6, 2.75, 0),
                    Spec("three", 2.9, 3.05, 0),
                    Spec("four", 3.2, 3.35, 0),
                    Spec("five", 3.5, 3.65, 0),
                    Spec("six", 3.8, 3.95, 0),
                    Spec("seven", 4.1, 4.25, 0),
                ),
            ),
        )

    @Test
    fun `is zero for an empty track and before the first word`() {
        val track = hitTrack()
        val empty = KineticMotion.buildMotionTrack(mk(emptyList()))
        assertEquals(0.0, KineticMotion.wordHit(empty, 0.0), 1e-9)
        assertEquals(0.0, KineticMotion.wordHit(empty, 5.0), 1e-9)
        assertEquals(0.0, KineticMotion.wordHit(track, track.start[0] - 0.5), 1e-9)
    }

    @Test
    fun `stays within 0 and 1 across a song`() {
        val track = hitTrack()
        var t = 0.0
        while (t <= 6.0) {
            val hit = KineticMotion.wordHit(track, t)
            assertTrue(hit >= 0.0)
            assertTrue(hit <= 1.0)
            t += 0.01
        }
    }

    @Test
    fun `is a full hit when a hero word lands`() {
        val track = hitTrack()
        assertTrue(track.cards.any { it.hero >= 0 })
        for (c in track.cards) {
            if (c.hero < 0) continue
            assertEquals(1.0, KineticMotion.wordHit(track, track.start[c.hero]), 5e-7)
        }
    }

    @Test
    fun `fades well below a hit two seconds after the last word`() {
        val track = hitTrack()
        val t = track.start[track.n - 1] + 2.0
        assertTrue(KineticMotion.wordHit(track, t) < 0.01)
    }
}
