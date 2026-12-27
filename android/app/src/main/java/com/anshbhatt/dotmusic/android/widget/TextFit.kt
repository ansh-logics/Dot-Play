package com.anshbhatt.dotmusic.android.widget

/** How a text comes out at one size. [whole] is false when it had to be cut short or a word was broken. */
data class Measured(val height: Float, val whole: Boolean)

/** A text of a stack and the size it got; [lines] is the most it may use. */
data class Fitted(val spec: TextSpec, val size: Float, val lines: Int, val height: Float)

private typealias Measure = (spec: TextSpec, size: Float, lines: Int) -> Measured

/**
 * Finds the sizes for a stack of texts in a space [height] high. The first text matters most: it
 * gets the largest size at which it is whole while each of the others still has a line. If there
 * is no such size the others leave, last one first; only a text that is too long even then is cut.
 */
fun fitStack(specs: List<TextSpec>, height: Float, gap: Float, measure: Measure): List<Fitted> {
    val first = specs.firstOrNull() ?: return emptyList()
    val smallest = first.sizes.last()
    fun least(rest: List<TextSpec>) = rest.map { measure(it, it.sizes.last(), 1).height + gap }.sum()
    fun stack(count: Int, sizes: List<Float>, lines: IntProgression, cut: Boolean): List<Fitted>? {
        val rest = specs.subList(1, count)
        val room = height - least(rest)
        for (size in sizes) for (n in lines) {
            val m = measure(first, size, n)
            if ((cut || m.whole) && m.height <= room) {
                return listOf(Fitted(first, size, n, m.height)) + others(rest, height - m.height, gap, measure)
            }
        }
        return null
    }

    for (count in specs.size downTo 1) {
        stack(count, first.sizes, first.lines..first.lines, cut = false)?.let { return it }
    }
    // Too long for its usual lines at the smallest size: it may have more of them, if they fit.
    if (first.most > first.lines) {
        for (count in specs.size downTo 1) {
            stack(count, listOf(smallest), first.most..first.most, cut = false)?.let { return it }
        }
    }
    if (!first.cut) return emptyList()
    for (count in specs.size downTo 1) {
        stack(count, listOf(smallest), first.most downTo 1, cut = true)?.let { return it }
    }
    return emptyList()
}

/**
 * The texts after the first: each as large as the space left allows, on one line if any of its
 * sizes fits on one, and keeping a line for those after it.
 */
private fun others(specs: List<TextSpec>, height: Float, gap: Float, measure: Measure): List<Fitted> {
    val out = ArrayList<Fitted>()
    var left = height
    specs.forEachIndexed { i, spec ->
        val later = specs.drop(i + 1).map { measure(it, it.sizes.last(), 1).height + gap }.sum()
        val room = left - gap - later
        fun fit(size: Float, lines: Int, cut: Boolean): Fitted? =
            measure(spec, size, lines).takeIf { (cut || it.whole) && it.height <= room }?.let { Fitted(spec, size, lines, it.height) }

        val fitted = (1..spec.lines).firstNotNullOfOrNull { lines -> spec.sizes.firstNotNullOfOrNull { fit(it, lines, cut = false) } }
            ?: if (spec.cut) (spec.lines downTo 1).firstNotNullOfOrNull { fit(spec.sizes.last(), it, cut = true) } else null
        if (fitted != null) {
            out += fitted
            left -= fitted.height + gap
        }
    }
    return out
}
