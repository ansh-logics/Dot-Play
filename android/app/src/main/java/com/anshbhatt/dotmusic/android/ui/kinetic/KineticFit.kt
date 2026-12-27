package com.anshbhatt.dotmusic.android.ui.kinetic

/** One card row as measured at font size 1: its width and height at size s are unit * s. */
data class FitRow(val unitWidth: Float, val unitHeight: Float, val tier: Tier, val heavy: Boolean)

/** Font sizes that make a kinetic card fit a box, whatever its shape. */
object KineticFit {
    /** Tier caps as a share of the box's short side. */
    const val CAP_HERO = 0.42f
    const val CAP_MAIN = 0.26f
    const val CAP_SMALL = 0.13f
    /** The hero word swells to this scale, so it is fitted that much narrower. */
    const val HERO_SCALE = 1.15f

    /** Font size (same unit as the box) for each row: capped by tier, fitted to the width, then all shrunk together to fit the height. */
    fun sizes(rows: List<FitRow>, boxW: Float, boxH: Float, gap: Float): List<Float> {
        if (rows.isEmpty()) return emptyList()
        val short = minOf(boxW, boxH)
        val first = rows.map { r ->
            val cap = short * when (r.tier) { Tier.hero -> CAP_HERO; Tier.main -> CAP_MAIN; Tier.small -> CAP_SMALL }
            val scale = if (r.tier == Tier.hero) HERO_SCALE else 1f
            val fit = if (r.unitWidth > 0f) boxW / (r.unitWidth * scale) else cap
            val s = minOf(cap, fit)
            if (r.heavy) s * 0.9f else s
        }
        val gaps = gap * (rows.size - 1)
        val heights = rows.zip(first).sumOf { (r, s) -> (r.unitHeight * s).toDouble() }.toFloat()
        if (heights + gaps <= boxH || heights <= 0f) return first
        val k = ((boxH - gaps) / heights).coerceAtLeast(0.05f)
        return first.map { it * k }
    }

    /** Limits a camera shift so content of size [content] stays inside [box]; 0 when it has no room. */
    fun clampShift(shift: Float, content: Float, box: Float): Float {
        val free = ((box - content) / 2f).coerceAtLeast(0f)
        return shift.coerceIn(-free, free)
    }
}
