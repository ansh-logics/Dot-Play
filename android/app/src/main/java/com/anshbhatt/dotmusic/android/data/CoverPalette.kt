package com.anshbhatt.dotmusic.android.data

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class Hsl(val h: Float, val s: Float, val l: Float) {
    fun toArgb(alpha: Float = 1f): Int {
        val hn = ((h % 360f) + 360f) % 360f
        val sn = s.coerceIn(0f, 1f)
        val ln = l.coerceIn(0f, 1f)
        val c = (1f - abs(2f * ln - 1f)) * sn
        val x = c * (1f - abs((hn / 60f) % 2f - 1f))
        val m = ln - c / 2f
        val (r1, g1, b1) = when {
            hn < 60f -> Triple(c, x, 0f)
            hn < 120f -> Triple(x, c, 0f)
            hn < 180f -> Triple(0f, c, x)
            hn < 240f -> Triple(0f, x, c)
            hn < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt() and 0xFF
        val r = ((r1 + m).coerceIn(0f, 1f) * 255f).roundToInt() and 0xFF
        val g = ((g1 + m).coerceIn(0f, 1f) * 255f).roundToInt() and 0xFF
        val b = ((b1 + m).coerceIn(0f, 1f) * 255f).roundToInt() and 0xFF
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }
}

data class Cluster(val hsl: Hsl, val size: Int)

data class CoverPalette(val colors: List<Hsl>, val base: Hsl)

object CoverPaletteMath {

    private const val K = 5
    private const val KMEANS_ITERATIONS = 8
    private val SLOT_TARGET_LIGHTNESS = floatArrayOf(0.44f, 0.40f, 0.36f, 0.32f)

    fun rgbToHsl(r: Int, g: Int, b: Int): Hsl =
        rgbToHslFloat(r.toFloat(), g.toFloat(), b.toFloat())

    fun choosePalette(clusters: List<Cluster>): CoverPalette {
        if (clusters.isEmpty()) {
            return CoverPalette(
                colors = List(4) { i -> Hsl(0f, 0f, SLOT_TARGET_LIGHTNESS[i]) },
                base = Hsl(0f, 0f, 0.09f),
            )
        }

        val isGrey = clusters.all { it.hsl.s < 0.12f }
        if (isGrey) {
            val bySize = clusters.sortedByDescending { it.size }
            val pick0 = bySize[0]
            val pick1 = bySize.getOrElse(1) { pick0 }
            val pick2 = bySize.getOrElse(2) { pick1 }
            val pick3 = bySize.getOrElse(3) { bySize.lastOrNull() ?: pick2 }
            val picks = listOf(pick0, pick1, pick2, pick3)
            return CoverPalette(
                colors = List(4) { i -> tuneColor(picks[i].hsl, SLOT_TARGET_LIGHTNESS[i]) },
                base = Hsl(normHue(pick0.hsl.h), minOf(pick0.hsl.s, 0.15f), 0.09f),
            )
        }

        val scored = clusters
            .map { c ->
                val (h, s, l) = c.hsl
                var score = s.pow(1.5f) * sqrt(c.size.toFloat())
                val isSkinOrBrown = h >= 10f && h <= 45f && s < 0.6f && l >= 0.25f && l <= 0.75f
                val isExtremeL = l < 0.12f || l > 0.9f
                if (isSkinOrBrown || isExtremeL) {
                    score *= 0.45f
                }
                c to score
            }
            .sortedByDescending { it.second }
            .map { it.first }

        val picks = mutableListOf<Cluster>()
        for (c in scored) {
            if (picks.size >= 4) break
            val tooClose = c.hsl.s >= 0.12f && picks.any { p ->
                p.hsl.s >= 0.12f && hueDistance(c.hsl.h, p.hsl.h) <= 28f
            }
            if (!tooClose) {
                picks.add(c)
            }
        }

        if (picks.size < 4 && picks.isNotEmpty()) {
            val p0 = picks[0]
            val fillCandidates = mutableListOf(
                Cluster(Hsl(normHue(p0.hsl.h + 24f), p0.hsl.s, p0.hsl.l), p0.size)
            )
            if (picks.size > 1) {
                val p1 = picks[1]
                fillCandidates.add(Cluster(Hsl(normHue(p1.hsl.h + 18f), p1.hsl.s, p1.hsl.l), p1.size))
                fillCandidates.add(Cluster(Hsl(normHue(p0.hsl.h - 24f), p0.hsl.s, p0.hsl.l), p0.size))
            } else {
                fillCandidates.add(Cluster(Hsl(normHue(p0.hsl.h - 24f), p0.hsl.s, p0.hsl.l), p0.size))
                fillCandidates.add(Cluster(Hsl(normHue(fillCandidates[0].hsl.h + 18f), p0.hsl.s, p0.hsl.l), p0.size))
            }
            for (f in fillCandidates) {
                if (picks.size >= 4) break
                picks.add(f)
            }
        }

        while (picks.size < 4) {
            picks.add(picks.lastOrNull() ?: clusters[0])
        }

        val pick0 = picks[0]
        val baseS = pick0.hsl.s.coerceIn(0.35f, 0.6f)
        return CoverPalette(
            colors = List(4) { i -> tuneColor(picks[i].hsl, SLOT_TARGET_LIGHTNESS[i]) },
            base = Hsl(normHue(pick0.hsl.h), baseS, 0.09f),
        )
    }

    fun fromPixels(argb: IntArray): CoverPalette? {
        val all = ArrayList<Int>(argb.size)
        val usable = ArrayList<Int>(argb.size)
        for (px in argb) {
            val a = (px ushr 24) and 0xFF
            if (a < 200) continue
            all.add(px)
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            val l = rgbToHsl(r, g, b).l
            if (l > 0.07f && l < 0.95f) {
                usable.add(px)
            }
        }
        val pixels = if (usable.size >= all.size * 0.25f) usable else all
        if (pixels.size < K) return null

        val clusters = kmeans(pixels).map { (r, g, b, size) ->
            Cluster(rgbToHslFloat(r, g, b), size)
        }
        return choosePalette(clusters)
    }

    private fun normHue(h: Float): Float = ((h % 360f) + 360f) % 360f

    private fun tuneColor(hsl: Hsl, slotTarget: Float): Hsl {
        val tunedS = if (hsl.s >= 0.15f) hsl.s.coerceIn(0.5f, 0.85f) else hsl.s
        val tunedL = hsl.l.coerceIn(0.3f, slotTarget)
        return Hsl(normHue(hsl.h), tunedS, tunedL)
    }

    private fun hueDistance(h1: Float, h2: Float): Float {
        val diff = abs(h1 - h2) % 360f
        return if (diff > 180f) 360f - diff else diff
    }

    private fun rgbToHslFloat(r: Float, g: Float, b: Float): Hsl {
        val rf = r / 255f
        val gf = g / 255f
        val bf = b / 255f
        val max = maxOf(rf, gf, bf)
        val min = minOf(rf, gf, bf)
        val l = (max + min) / 2f
        if (max == min) return Hsl(0f, 0f, l)
        val d = max - min
        val s = if (l > 0.5f) d / (2f - max - min) else d / (max + min)
        val h = when (max) {
            rf -> (gf - bf) / d + (if (gf < bf) 6f else 0f)
            gf -> (bf - rf) / d + 2f
            else -> (rf - gf) / d + 4f
        }
        return Hsl(h * 60f, s, l)
    }

    private data class CenterCluster(val r: Float, val g: Float, val b: Float, val size: Int)

    private fun kmeans(pixels: List<Int>): List<CenterCluster> {
        val n = pixels.size
        val pr = FloatArray(n)
        val pg = FloatArray(n)
        val pb = FloatArray(n)
        for (i in 0 until n) {
            val px = pixels[i]
            pr[i] = ((px ushr 16) and 0xFF).toFloat()
            pg[i] = ((px ushr 8) and 0xFF).toFloat()
            pb[i] = (px and 0xFF).toFloat()
        }

        val cr = FloatArray(K)
        val cg = FloatArray(K)
        val cb = FloatArray(K)
        for (i in 0 until K) {
            val idx = ((i + 0.5) * (n.toDouble() / K)).toInt()
            cr[i] = pr[idx]
            cg[i] = pg[idx]
            cb[i] = pb[idx]
        }

        val assignment = IntArray(n)
        val sumR = FloatArray(K)
        val sumG = FloatArray(K)
        val sumB = FloatArray(K)
        val counts = IntArray(K)

        for (iter in 0 until KMEANS_ITERATIONS) {
            for (p in 0 until n) {
                val r = pr[p]
                val g = pg[p]
                val b = pb[p]
                var best = 0
                var bestD = Float.POSITIVE_INFINITY
                for (i in 0 until K) {
                    val dr = r - cr[i]
                    val dg = g - cg[i]
                    val db = b - cb[i]
                    val d = dr * dr + dg * dg + db * db
                    if (d < bestD) {
                        bestD = d
                        best = i
                    }
                }
                assignment[p] = best
            }

            sumR.fill(0f)
            sumG.fill(0f)
            sumB.fill(0f)
            counts.fill(0)
            for (p in 0 until n) {
                val c = assignment[p]
                sumR[c] += pr[p]
                sumG[c] += pg[p]
                sumB[c] += pb[p]
                counts[c]++
            }
            for (i in 0 until K) {
                val cnt = counts[i]
                if (cnt > 0) {
                    cr[i] = sumR[i] / cnt
                    cg[i] = sumG[i] / cnt
                    cb[i] = sumB[i] / cnt
                }
            }
        }

        counts.fill(0)
        for (p in 0 until n) {
            counts[assignment[p]]++
        }

        return (0 until K)
            .filter { counts[it] > 0 }
            .map { CenterCluster(cr[it], cg[it], cb[it], counts[it]) }
            .sortedByDescending { it.size }
    }
}
