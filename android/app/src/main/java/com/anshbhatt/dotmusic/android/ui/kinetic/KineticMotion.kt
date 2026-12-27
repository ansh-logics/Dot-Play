package com.anshbhatt.dotmusic.android.ui.kinetic

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

enum class Entrance {
    cut, slam, punch, rise, snap, soft, drop, zoom, skew, flip, stretch
}

enum class Layout {
    stack, hero, ladder, stair, split, side
}

enum class CameraMove {
    sway, push, pull, rise, dutch
}

enum class Tier {
    hero, main, small
}

data class CardRow(
    val from: Int,
    val to: Int,
    val chars: Double,
    val tier: Tier,
    val heavy: Boolean,
)

data class MotionCard(
    val from: Int,
    val to: Int,
    val start: Double,
    val end: Double,
    val layout: Layout,
    val move: CameraMove,
    val align: Int,
    val shift: Int,
    val tilt: Boolean,
    val hero: Int,
    val ghost: Int,
    val whip: Boolean,
    val rows: List<CardRow>,
)

data class WordMotion(
    val entrance: Entrance,
    val dur: Double,
    val lead: Double,
    val dir: Int,
    val hold: Double,
)

data class MotionTrack(
    val n: Int,
    val start: DoubleArray,
    val gap: DoubleArray,
    val energy: DoubleArray,
    val half: DoubleArray,
    val vel: DoubleArray,
    val nudge: DoubleArray,
    val phase: DoubleArray,
    val accent: DoubleArray,
    val cardOf: IntArray,
    val cards: List<MotionCard>,
    val motion: List<WordMotion>,
    val amount: Double,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MotionTrack) return false
        return n == other.n &&
            start.contentEquals(other.start) &&
            gap.contentEquals(other.gap) &&
            energy.contentEquals(other.energy) &&
            half.contentEquals(other.half) &&
            vel.contentEquals(other.vel) &&
            nudge.contentEquals(other.nudge) &&
            phase.contentEquals(other.phase) &&
            accent.contentEquals(other.accent) &&
            cardOf.contentEquals(other.cardOf) &&
            cards == other.cards &&
            motion == other.motion &&
            amount == other.amount
    }

    override fun hashCode(): Int {
        var result = n
        result = 31 * result + start.contentHashCode()
        result = 31 * result + gap.contentHashCode()
        result = 31 * result + energy.contentHashCode()
        result = 31 * result + half.contentHashCode()
        result = 31 * result + vel.contentHashCode()
        result = 31 * result + nudge.contentHashCode()
        result = 31 * result + phase.contentHashCode()
        result = 31 * result + accent.contentHashCode()
        result = 31 * result + cardOf.contentHashCode()
        result = 31 * result + cards.hashCode()
        result = 31 * result + motion.hashCode()
        result = 31 * result + amount.hashCode()
        return result
    }
}

data class MotionOptions(
    val amount: Double? = null,
    val entrances: List<Entrance>? = null,
    val layouts: List<Layout>? = null,
)

data class CameraPose(
    val x: Double,
    val y: Double,
    val tilt: Double,
    val roll: Double,
    val scale: Double,
)

object KineticMotion {

    /** Tuning values, shared with the tests. All times are seconds. */
    object MOTION {
        const val D_MIN = 0.12
        const val D_MAX = 1.5
        const val SIMUL = 0.03
        const val EMA = 0.35
        const val RATE_LO = 1.0
        const val RATE_HI = 4.0
        const val SWING_WORDS = 4
        const val HALF_LO = 0.5
        const val HALF_HI = 3.2
        const val VEL_EASE = 0.4
        const val RAMP = 0.75
        const val IDLE_HALF = 4.0
        const val AMP_SLOW = 1.0
        const val AMP_FAST = 0.5
        const val SNAP_EXP = 0.75
        const val TILT_DEG = 3.5
        const val PUSH = 0.05
        const val KICK = 0.03
        const val KICK_TAU = 0.09
        const val CUT_HIT = 0.6
        const val PAUSE_BREAK = 0.6
        const val LAND = 0.45
        const val LEAD_MIN = 0.03
        const val LEAD_MAX = 0.12
    }

    private val FILLERS = setOf(
        "the", "a", "an", "and", "or", "but", "i", "to", "of", "in", "on", "at", "it", "is",
        "my", "me", "you", "we", "so", "oh", "la", "na", "yeah", "uh", "im", "i'm",
        "ka", "ki", "ke", "ko", "se", "hai", "ho", "toh", "bhi",
    )

    private val LETTER_RE = Regex("[\\p{L}\\p{N}\\p{M}]")
    private val NON_LETTER_APOS_RE = Regex("[^\\p{L}\\p{N}\\p{M}']")

    private fun clamp(v: Double, lo: Double, hi: Double): Double = minOf(hi, maxOf(lo, v))
    private fun lerp(a: Double, b: Double, u: Double): Double = a + (b - a) * u

    private fun smoothstep(a: Double, b: Double, v: Double): Double {
        val x = clamp((v - a) / (b - a), 0.0, 1.0)
        return x * x * (3.0 - 2.0 * x)
    }

    private fun median(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val mid = sorted.size shr 1
        return if (sorted.size % 2 != 0) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
    }

    /** FNV-1a, so layouts vary without Math.random. */
    fun hash32(i: Int, text: String): UInt {
        var h = 0x811c9dc5u.toInt() xor i
        for (k in 0 until text.length) {
            h = h xor text[k].code
            h *= 0x01000193
        }
        return h.toUInt()
    }

    fun letterCount(text: String): Int = LETTER_RE.findAll(text).count()

    /** Small connecting words that should never be the big word on a card. */
    fun isFiller(text: String): Boolean {
        val bare = text.lowercase().replace(NON_LETTER_APOS_RE, "")
        return letterCount(bare) <= 2 || bare in FILLERS
    }

    private fun isWideCodePoint(cp: Int): Boolean =
        cp in 0x1100..0x11ff ||
            cp in 0x2e80..0xa4cf ||
            cp in 0xac00..0xd7af ||
            cp in 0xf900..0xfaff ||
            cp in 0xfe30..0xfe4f ||
            cp in 0xff00..0xff60 ||
            cp in 0xffe0..0xffe6

    /** Row width in Latin-letter units, so wide scripts are sized to fit too. */
    fun glyphUnits(text: String): Double {
        var units = 0.0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            units += if (isWideCodePoint(cp)) 1.55 else 1.0
            i += Character.charCount(cp)
        }
        return units
    }

    /**
     * Swing half-period for a local word interval: one swing every SWING_WORDS words.
     * A fixed multiple keeps the camera turning on word onsets and makes faster words always sway faster.
     */
    fun swingHalf(interval: Double): Double =
        clamp(MOTION.SWING_WORDS * interval, MOTION.HALF_LO, MOTION.HALF_HI)

    /**
     * Phase covered `tau` seconds into a gap of `g` seconds, entering at speed v0 and leaving at v1.
     * Speed ramps in a straight line; a long gap eases down to the idle drift and back up.
     */
    private fun sweep(v0: Double, v1: Double, g: Double, tau: Double): Double {
        if (!(g > 0.0)) return 0.0
        val s = clamp(tau, 0.0, g)
        if (g <= MOTION.D_MAX) return s * (v0 + ((v1 - v0) * s) / (2.0 * g))
        val r = MOTION.RAMP
        val idle = 1.0 / MOTION.IDLE_HALF
        if (s <= r) return s * (v0 + ((idle - v0) * s) / (2.0 * r))
        var p = (r * (v0 + idle)) / 2.0
        if (s <= g - r) return p + (s - r) * idle
        p += (g - 2.0 * r) * idle
        val q = s - (g - r)
        return p + q * (idle + ((v1 - idle) * q) / (2.0 * r))
    }

    private fun buildRows(
        words: List<KineticWord>,
        from: Int,
        to: Int,
        hero: Int,
        layout: Layout,
    ): List<CardRow> {
        if (layout == Layout.ladder || layout == Layout.stair) {
            val rows = mutableListOf<CardRow>()
            for (i in from..to) {
                val isHero = i == hero
                val filler = isFiller(words[i].text)
                val tier = if (isHero) Tier.hero else if (filler) Tier.small else Tier.main
                val heavy = if (isHero) true else tier == Tier.main && hash32(i, words[i].text) % 2u == 0u
                rows.add(
                    CardRow(
                        from = i,
                        to = i,
                        chars = maxOf(1.0, glyphUnits(words[i].text)),
                        tier = tier,
                        heavy = heavy,
                    ),
                )
            }
            return rows
        }

        val rows = mutableListOf<CardRow>()
        val maxPerRow = if (to - from + 1 <= 4) 2 else 3
        fun len(i: Int): Double = glyphUnits(words[i].text)

        fun close(a: Int, b: Int, chars: Double) {
            var allFiller = true
            for (i in a..b) {
                if (!isFiller(words[i].text)) allFiller = false
            }
            val tier = if (layout == Layout.hero) Tier.small else if (allFiller) Tier.small else Tier.main
            rows.add(
                CardRow(
                    from = a,
                    to = b,
                    chars = maxOf(1.0, chars),
                    tier = tier,
                    heavy = tier == Tier.main && hash32(a, words[a].text) % 2u == 0u,
                ),
            )
        }

        var open = -1
        var chars = 0.0
        for (i in from..to) {
            if (i == hero) {
                if (open >= 0) close(open, i - 1, chars)
                open = -1
                rows.add(CardRow(from = i, to = i, chars = maxOf(1.0, len(i)), tier = Tier.hero, heavy = true))
                continue
            }
            if (open >= 0 && (i - open >= maxPerRow || chars + 1.0 + len(i) > 14.0)) {
                close(open, i - 1, chars)
                open = -1
            }
            if (open < 0) {
                open = i
                chars = len(i)
            } else {
                chars += 1.0 + len(i)
            }
        }
        if (open >= 0) close(open, to, chars)
        return rows
    }

    /** Turns word timings into everything the edit view needs: tempo, camera phase, cards, entrances. */
    fun buildMotionTrack(words: List<KineticWord>, options: MotionOptions = MotionOptions()): MotionTrack {
        val n = words.size
        val start = DoubleArray(n)
        val gap = DoubleArray(n)
        val energy = DoubleArray(n)
        val half = DoubleArray(n)
        val vel = DoubleArray(n + 1)
        val nudge = DoubleArray(n)
        val phase = DoubleArray(n + 1)
        val accent = DoubleArray(n)
        val cardOf = IntArray(n)
        val cards = mutableListOf<MotionCard>()
        val motion = mutableListOf<WordMotion>()
        val rawAmount = options.amount
        val amount = if (rawAmount != null && !rawAmount.isNaN()) clamp(rawAmount, 0.0, 1.0) else 1.0
        if (n == 0) {
            return MotionTrack(n, start, gap, energy, half, vel, nudge, phase, accent, cardOf, cards, motion, amount)
        }

        // a. raw onset gaps
        for (i in 0 until n) {
            start[i] = words[i].start
            gap[i] = if (i + 1 < n) words[i + 1].start - words[i].start else maxOf(words[i].end - words[i].start, 0.3)
        }

        // b. lines that were split evenly carry no real tempo
        val byLine = LinkedHashMap<Int, MutableList<Int>>()
        for (i in 0 until n) {
            byLine.getOrPut(words[i].line) { mutableListOf() }.add(i)
        }
        val synthetic = HashSet<Int>()
        for ((line, idx) in byLine) {
            if (idx.size < 2) continue
            val d0 = words[idx[0]].end - words[idx[0]].start
            var even = true
            var k = 0
            while (k < idx.size && even) {
                val w = words[idx[k]]
                if (abs(w.end - w.start - d0) > 0.001) even = false
                if (k + 1 < idx.size && abs(words[idx[k + 1]].start - w.end) > 0.001) even = false
                k++
            }
            if (even) synthetic.add(line)
        }

        // c + d. valid samples and the held interval
        val valid = BooleanArray(n)
        val d = DoubleArray(n)
        for (i in 0 until n) {
            valid[i] = words[i].line !in synthetic && gap[i] >= MOTION.SIMUL && gap[i] <= MOTION.D_MAX
            d[i] = if (valid[i]) clamp(gap[i], MOTION.D_MIN, MOTION.D_MAX) else if (i > 0) d[i - 1] else 0.5
        }

        // e. energy from a smoothed words-per-second rate
        var rate = 1.0 / d[0]
        for (i in 0 until n) {
            if (i > 0) rate += MOTION.EMA * (1.0 / d[i] - rate)
            energy[i] = smoothstep(MOTION.RATE_LO, MOTION.RATE_HI, rate)
        }

        // f. swing speed from the local word interval (looks ahead so the camera anticipates),
        // eased in log space so the speed never steps
        val idle = 1.0 / MOTION.IDLE_HALF
        var interval = 0.5
        var logVel = 0.0
        val window = mutableListOf<Double>()
        for (i in 0 until n) {
            window.clear()
            for (k in maxOf(0, i - 3)..minOf(n - 1, i + 4)) {
                if (valid[k]) window.add(gap[k])
            }
            if (window.size >= 3) interval = median(window)
            val target = -ln(swingHalf(interval))
            if (i == 0) {
                logVel = target
            } else if (gap[i - 1] >= MOTION.SIMUL) {
                // words sung together share one speed
                logVel += MOTION.VEL_EASE * (target - logVel)
            }
            vel[i] = exp(logVel)
            half[i] = 1.0 / vel[i]
        }
        vel[n] = idle

        // g. cumulative phase: speed ramps between onsets, long gaps drift at the idle rate
        for (i in 0 until n) {
            var adv = sweep(vel[i], vel[i + 1], gap[i], gap[i])
            if (i + 1 < n && words[i + 1].first && gap[i] >= 0.5) {
                // land the next line on a camera reversal when that costs little speed change
                val target = floor((phase[i] + adv - 0.5) + 0.5) + 0.5
                val up = minOf(0.5, 0.4 * adv)
                // the nudge is eased in as a bump of speed; this keeps the camera from backing up
                val slowest = minOf(vel[i], vel[i + 1], if (gap[i] > MOTION.D_MAX) idle else Double.POSITIVE_INFINITY)
                val down = minOf(up, 0.5 * slowest * gap[i])
                nudge[i] = clamp(target - (phase[i] + adv), -down, up)
                adv += nudge[i]
            }
            phase[i + 1] = phase[i] + adv
        }

        // j. accent score
        val songRef = median(words.map { it.end - it.start })
        val lineRef = HashMap<Int, Double>()
        for ((line, idx) in byLine) {
            lineRef[line] = if (idx.size < 3) songRef else median(idx.map { words[it].end - words[it].start })
        }
        for (i in 0 until n) {
            val w = words[i]
            if (isFiller(w.text)) continue
            val dur = w.end - w.start
            val ref = lineRef[w.line] ?: songRef
            var score = 0.0
            if (dur >= 1.6 * ref && dur >= 0.45) score += 0.5
            if (w.first) score += 0.3
            if (w.last) score += 0.2
            if (letterCount(w.text) >= 7) score += 0.15
            if (i > 0 && gap[i - 1] > 1.5) score += 0.3
            accent[i] = score
        }
        fun isAccent(i: Int): Boolean = accent[i] >= 0.5

        // k + l. cards and their rows
        val recentLayouts = mutableListOf<Layout>()
        val recentMoves = mutableListOf<CameraMove>()
        var prevAlign = 1

        fun closeCard(from: Int, to: Int) {
            var hero = -1
            var ghost = from
            for (i in from..to) {
                if (isAccent(i)) {
                    val better =
                        hero < 0 ||
                            accent[i] > accent[hero] ||
                            (accent[i] == accent[hero] && words[i].end - words[i].start > words[hero].end - words[hero].start)
                    if (better) hero = i
                }
                if (letterCount(words[i].text) > letterCount(words[ghost].text)) ghost = i
            }
            val h = hash32(from, words[from].text)
            val count = to - from + 1

            // 1. Candidate layouts
            val candidates = mutableListOf(Layout.stack)
            if (hero >= 0 && count <= 3) candidates.add(Layout.hero)
            if (count in 3..5) {
                candidates.add(Layout.ladder)
                candidates.add(Layout.stair)
            }
            if (count >= 4) candidates.add(Layout.split)
            if (hero >= 0 && count >= 3 && glyphUnits(words[hero].text) <= 10.0) candidates.add(Layout.side)

            val preferred = options.layouts?.takeIf { it.isNotEmpty() }
            val layout: Layout = if (
                hero >= 0 &&
                count <= 2 &&
                Layout.hero !in recentLayouts &&
                (preferred == null || Layout.hero in preferred)
            ) {
                Layout.hero
            } else {
                val pool = candidates.filter { it !in recentLayouts }
                var effective = if (pool.isNotEmpty()) pool else candidates
                if (preferred != null) {
                    // stay inside the mood's layouts, repeating one rather than leaving them
                    val fresh = effective.filter { it in preferred }
                    val any = candidates.filter { it in preferred }
                    if (fresh.isNotEmpty()) effective = fresh
                    else if (any.isNotEmpty()) effective = any
                }
                effective[(h % effective.size.toUInt()).toInt()]
            }
            recentLayouts.add(layout)
            if (recentLayouts.size > 2) recentLayouts.removeAt(0)

            var align = (prevAlign + 1 + (h % 2u).toInt()) % 3
            if (layout == Layout.side && align == 1) {
                align = if ((h shr 7) % 2u != 0u) 0 else 2
            }
            prevAlign = align

            // 3. Camera move selection
            val e = energy[from]
            val moveCandidates = when {
                e < 0.35 -> listOf(CameraMove.push, CameraMove.pull, CameraMove.rise, CameraMove.sway)
                e < 0.7 -> listOf(CameraMove.sway, CameraMove.push, CameraMove.pull, CameraMove.dutch)
                else -> listOf(CameraMove.sway, CameraMove.dutch, CameraMove.pull, CameraMove.push)
            }

            val heroHeld = hero >= 0 && words[hero].end - words[hero].start >= 0.6
            val lastMove = recentMoves.lastOrNull()
            val move: CameraMove = if ((layout == Layout.hero || heroHeld) && lastMove != CameraMove.push) {
                CameraMove.push
            } else {
                val pool = moveCandidates.filter { it != lastMove }
                val effective = if (pool.isNotEmpty()) pool else moveCandidates
                effective[((h shr 9) % effective.size.toUInt()).toInt()]
            }
            recentMoves.add(move)
            if (recentMoves.size > 1) recentMoves.removeAt(0)

            for (i in from..to) cardOf[i] = cards.size
            cards.add(
                MotionCard(
                    from = from,
                    to = to,
                    start = start[from],
                    end = words[to].end,
                    layout = layout,
                    move = move,
                    align = align,
                    shift = ((h shr 3) % 3u).toInt(),
                    tilt = hero >= 0 && (h shr 5) % 4u == 0u,
                    hero = hero,
                    ghost = if (hero >= 0) hero else ghost,
                    whip = energy[from] >= 0.3,
                    rows = buildRows(words, from, to, hero, layout),
                ),
            )
        }

        fun capFor(i: Int): Int = if (energy[i] < 0.35) 3 else if (energy[i] < 0.7) 4 else 6

        var from = 0
        var cap = capFor(0)
        for (i in 1 until n) {
            val size = i - from
            val full = size >= cap && !(size == cap && words[i].last && !isAccent(i))
            if (
                words[i].line != words[i - 1].line ||
                start[i] - words[i - 1].end > MOTION.PAUSE_BREAK ||
                (isAccent(i - 1) && size >= 2) ||
                full
            ) {
                closeCard(from, i - 1)
                from = i
                cap = capFor(i)
            }
        }
        closeCard(from, n - 1)

        // m. how each word arrives
        for (i in 0 until n) {
            val card = cards[cardOf[i]]
            val e = energy[i]
            val dd = d[i]
            val dur = words[i].end - words[i].start
            val prev = if (i > 0) motion[i - 1].entrance else null

            val entrance: Entrance = if (i == card.hero) {
                Entrance.snap
            } else if (e < 0.3) {
                Entrance.soft
            } else {
                val basePool: List<Entrance> =
                    options.entrances?.takeIf { it.isNotEmpty() }
                        ?: if (dd < 0.16 || e > 0.75) {
                            listOf(Entrance.cut, Entrance.stretch, Entrance.zoom)
                        } else if (i == card.from) {
                            listOf(Entrance.slam, Entrance.drop, Entrance.zoom)
                        } else {
                            listOf(
                                Entrance.punch,
                                Entrance.rise,
                                Entrance.slam,
                                Entrance.drop,
                                Entrance.skew,
                                Entrance.flip,
                                Entrance.stretch,
                            )
                        }
                var pool = basePool.filter { it != prev }
                if (pool.isEmpty()) pool = basePool
                pool[(hash32(i, words[i].text) % pool.size.toUInt()).toInt()]
            }

            val time = when (entrance) {
                Entrance.cut -> 0.06
                Entrance.snap -> clamp(0.4 * dd, 0.14, 0.36)
                Entrance.soft -> clamp(0.5 * dd, 0.35, 0.6)
                Entrance.stretch, Entrance.zoom -> clamp(0.3 * dd, 0.07, 0.22)
                else -> clamp(0.35 * dd, 0.09, 0.32)
            }

            // the entrance lands (hits its pose) LAND of the way through, so start it that much early;
            // never more than half the gap since the previous word, so that word is not cut short
            var lead = if (entrance == Entrance.cut) {
                MOTION.LEAD_MIN
            } else {
                clamp(MOTION.LAND * time, MOTION.LEAD_MIN, MOTION.LEAD_MAX)
            }
            if (i > 0) lead = minOf(lead, maxOf(0.0, 0.5 * gap[i - 1]))

            motion.add(
                WordMotion(
                    entrance = entrance,
                    dur = time,
                    lead = lead,
                    // words enter from the side the camera is leaving
                    dir = if (cos(PI * phase[i]) >= 0.0) -1 else 1,
                    hold = if (i == card.hero && dur >= 0.6) minOf(dur, gap[i]) else 0.0,
                ),
            )
        }

        return MotionTrack(n, start, gap, energy, half, vel, nudge, phase, accent, cardOf, cards, motion, amount)
    }

    private data class LocateResult(val i: Int, val u: Double, val phi: Double)

    /** Finds the word playing at t (or -1 before the first) and the camera phase there. */
    private fun locate(track: MotionTrack, t: Double): LocateResult {
        val n = track.n
        val start = track.start
        val gap = track.gap
        val phase = track.phase
        val vel = track.vel
        val nudge = track.nudge
        val idle = 1.0 / MOTION.IDLE_HALF
        if (t < start[0]) {
            // drift at the idle rate, then ramp up to the first word's speed
            val dt = start[0] - t
            val r = minOf(dt, MOTION.RAMP)
            return LocateResult(
                i = -1,
                u = 0.0,
                phi = phase[0] - r * (vel[0] + ((idle - vel[0]) * r) / (2.0 * MOTION.RAMP)) - (dt - r) * idle,
            )
        }
        var lo = 0
        var hi = n - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) shr 1
            if (start[mid] <= t) lo = mid else hi = mid - 1
        }
        val i = lo
        val tau = t - start[i]
        val u = if (gap[i] > 0.0) clamp(tau / gap[i], 0.0, 1.0) else 1.0
        var phi = phase[i] + sweep(vel[i], vel[i + 1], gap[i], tau) + nudge[i] * u * u * (3.0 - 2.0 * u)
        if (i == n - 1) phi += maxOf(0.0, tau - gap[i]) * idle
        return LocateResult(i, u, phi)
    }

    /** Camera phase at song time t: the sway is sin(pi * phase). */
    fun phaseAt(track: MotionTrack, t: Double): Double =
        if (track.n == 0) 0.0 else locate(track, t).phi

    /** The word to show at song time t: like the playing word, but each word arrives `lead` early. -1 before the first. */
    fun leadIndex(track: MotionTrack, t: Double): Int {
        val n = track.n
        val start = track.start
        val motion = track.motion
        if (n == 0) return -1
        var lo = -1
        var hi = n - 1
        // last i with start[i] - lead[i] <= t (that value never decreases with i)
        while (lo < hi) {
            val mid = (lo + hi + 1) shr 1
            if (start[mid] - motion[mid].lead <= t) lo = mid else hi = mid - 1
        }
        return lo
    }

    /**
     * A camera hit taken from the words alone, 0..1: a full hit when a card's hero word lands and a
     * lighter one at each card cut (scaled by how fast the words are coming). Used when no live beat
     * is driving the camera.
     */
    fun wordHit(track: MotionTrack, t: Double): Double {
        val n = track.n
        val start = track.start
        val energy = track.energy
        val cards = track.cards
        val cardOf = track.cardOf
        if (n == 0 || t < start[0]) return 0.0
        val c = cards[cardOf[locate(track, t).i]]
        val cut = MOTION.CUT_HIT * energy[c.from] * exp(-maxOf(0.0, t - c.start) / MOTION.KICK_TAU)
        val hero = if (c.hero >= 0 && t >= start[c.hero]) exp(-(t - start[c.hero]) / MOTION.KICK_TAU) else 0.0
        return maxOf(cut, hero)
    }

    /** Camera pose at song time t. Pure, so pausing and seeking just work. */
    fun cameraAt(track: MotionTrack, t: Double): CameraPose {
        val n = track.n
        val start = track.start
        val energy = track.energy
        val cards = track.cards
        val cardOf = track.cardOf
        if (n == 0) return CameraPose(x = 0.0, y = 0.0, tilt = 0.0, roll = 0.0, scale = 1.0)

        val a = track.amount

        val (i, u, phi) = locate(track, t)
        val e = if (i < 0) energy[0] else lerp(energy[i], energy[minOf(i + 1, n - 1)], u)

        val s = sin(PI * phi)
        var x = sign(s) * abs(s).pow(lerp(1.0, MOTION.SNAP_EXP, e)) * lerp(MOTION.AMP_SLOW, MOTION.AMP_FAST, e)
        val tilt = -x * MOTION.TILT_DEG

        var y = 0.0
        var roll = 0.0
        var scale = 1.0

        if (i >= 0) {
            val c = cards[cardOf[i]]
            val p = clamp((t - c.start) / maxOf(c.end - c.start, 0.4), 0.0, 1.0)
            val ease = p * p * (3.0 - 2.0 * p)
            val kick = if (c.hero >= 0 && t >= start[c.hero]) exp(-(t - start[c.hero]) / MOTION.KICK_TAU) else 0.0

            when (c.move) {
                CameraMove.sway -> {
                    scale = 1.0 + MOTION.PUSH * p + MOTION.KICK * kick
                    y = 0.0
                    roll = 0.0
                }
                // x stays the plain sway in every move, so the camera never jumps sideways at a cut
                CameraMove.push -> {
                    scale = 1.0 + 0.08 * ease + MOTION.KICK * kick
                }
                CameraMove.pull -> {
                    scale = 1.08 - 0.08 * ease + MOTION.KICK * kick
                }
                CameraMove.rise -> {
                    y = 2.0 - 4.0 * ease
                    scale = 1.0 + MOTION.PUSH * p
                }
                CameraMove.dutch -> {
                    roll = (if (c.align == 2) -1 else 1) * 2.5 * ease
                    scale = 1.0 + MOTION.PUSH * p + MOTION.KICK * kick
                }
            }

            if (a >= 0.5 && c.hero >= 0 && t >= start[c.hero] && energy[c.hero] >= 0.75) {
                val dt = t - start[c.hero]
                val sh = exp(-dt / 0.1)
                x += 0.05 * sh * sin(dt * 70.0)
                y += 0.3 * sh * sin(dt * 53.0)
            }
        }

        return CameraPose(
            x = x * a,
            y = y * a,
            tilt = tilt * a,
            roll = roll * a,
            scale = 1.0 + (scale - 1.0) * a,
        )
    }
}
