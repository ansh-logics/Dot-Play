package com.anshbhatt.dotmusic.android.ui.kinetic

import com.anshbhatt.dotmusic.android.data.lyrics.LyricLine

/** One sung word on the kinetic timeline. Times are seconds. */
data class KineticWord(
    val text: String,
    val start: Double,
    val end: Double,
    /** Index of the line in the input array. */
    val line: Int,
    /** First / last word of its line. */
    val first: Boolean,
    val last: Boolean,
    /** Set for rows of a whole line (line-synced songs); null for sung words. */
    val unit: String? = null,
)

object KineticWords {

    private val INSTRUMENTAL_RE = Regex("^[\\s♪♫♩♬]*$")
    private val WHITESPACE_RE = Regex("\\s+")
    private val LEADING_SPACE_RE = Regex("^\\s")
    private const val ROW_STAGGER = 0.06 // s between the rows of one line

    /** Splits words into `n` rows whose lengths are as even as possible. */
    private fun balancedRows(tokens: List<String>, n: Int): List<String> {
        val rows = minOf(n, tokens.size)
        fun join(a: Int, b: Int): String = tokens.subList(a, b).joinToString(" ")
        if (rows <= 1) return listOf(join(0, tokens.size))
        var best = emptyList<String>()
        var bestScore = Double.POSITIVE_INFINITY
        // Few words per line, so trying every split is cheap. Score: longest row, then spread.
        fun score(parts: List<String>): Double {
            val lens = parts.map { it.length }
            return lens.max().toDouble() * 1e4 + lens.sumOf { it * it }.toDouble()
        }
        for (i in 1 until tokens.size) {
            if (rows == 2) {
                val parts = listOf(join(0, i), join(i, tokens.size))
                val s = score(parts)
                if (s < bestScore) {
                    best = parts
                    bestScore = s
                }
                continue
            }
            for (j in i + 1 until tokens.size) {
                val parts = listOf(join(0, i), join(i, j), join(j, tokens.size))
                val s = score(parts)
                if (s < bestScore) {
                    best = parts
                    bestScore = s
                }
            }
        }
        return best
    }

    /**
     * Builds whole-line units for songs with only line timing: each line becomes
     * 1-3 balanced rows that arrive together with a small cascade and last the line.
     */
    fun buildLineUnits(lines: List<LyricLine>): List<KineticWord> {
        val result = mutableListOf<KineticWord>()
        for (lineIndex in lines.indices) {
            val line = lines[lineIndex]
            if (line.text.isEmpty() || INSTRUMENTAL_RE.matches(line.text)) continue
            val text = line.text.trim()
            val tokens = text.split(WHITESPACE_RE).filter { it.isNotEmpty() }
            val n = if (text.length <= 18) 1 else if (text.length <= 36) 2 else 3
            val rows = balancedRows(tokens, n)
            val end = if (line.end > line.start) line.end else line.start + 2.0
            rows.forEachIndexed { k, row ->
                result.add(
                    KineticWord(
                        text = row,
                        start = line.start + k * ROW_STAGGER,
                        end = end,
                        line = lineIndex,
                        first = k == 0,
                        last = k == rows.size - 1,
                        unit = "line",
                    ),
                )
            }
        }
        return result
    }

    /**
     * Builds a timeline of sung words from rich lyric lines.
     */
    fun buildKineticWords(lines: List<LyricLine>): List<KineticWord> {
        val result = mutableListOf<KineticWord>()

        for (lineIndex in lines.indices) {
            val line = lines[lineIndex]
            if (line.text.isEmpty() || INSTRUMENTAL_RE.matches(line.text)) {
                continue
            }

            val leadWords = line.words.filter { !it.background }
            if (leadWords.isNotEmpty()) {
                val lineWords = mutableListOf<KineticWord>()
                // Syllable-timed sources mark word breaks with a leading space ("bab" + "y" is one word);
                // sources that never do carry no break information, so their pieces stay separate.
                val marksBreaks = leadWords.drop(1).any { LEADING_SPACE_RE.containsMatchIn(it.text) }
                for (word in leadWords) {
                    val text = word.text.trim()
                    if (text.isEmpty()) continue
                    val start = word.start
                    val end = if (word.end > word.start) word.end else word.start + 0.3
                    val prev = lineWords.lastOrNull()
                    if (marksBreaks && prev != null && !LEADING_SPACE_RE.containsMatchIn(word.text)) {
                        lineWords[lineWords.lastIndex] = prev.copy(
                            text = prev.text + text,
                            end = maxOf(prev.end, end),
                        )
                        continue
                    }
                    lineWords.add(
                        KineticWord(
                            text = text,
                            start = start,
                            end = end,
                            line = lineIndex,
                            first = false,
                            last = false,
                        ),
                    )
                }
                if (lineWords.isNotEmpty()) {
                    lineWords[0] = lineWords[0].copy(first = true)
                    lineWords[lineWords.lastIndex] = lineWords[lineWords.lastIndex].copy(last = true)
                    result.addAll(lineWords)
                }
            } else {
                val tokens = line.text.trim().split(WHITESPACE_RE).filter { it.isNotEmpty() }
                if (tokens.isNotEmpty()) {
                    val rawSpan = line.end - line.start
                    val span = if (rawSpan <= 0.0) 2.0 else rawSpan
                    val n = tokens.size
                    for (i in 0 until n) {
                        result.add(
                            KineticWord(
                                text = tokens[i],
                                start = line.start + (span * i) / n,
                                end = line.start + (span * (i + 1)) / n,
                                line = lineIndex,
                                first = i == 0,
                                last = i == n - 1,
                            ),
                        )
                    }
                }
            }
        }

        return result.sortedBy { it.start }
    }

    /**
     * Finds the index of the active word at time t, or -1 if before the first word.
     */
    fun activeWordIndex(words: List<KineticWord>, t: Double): Int {
        var active = -1
        for (i in words.indices) {
            if (words[i].start <= t) {
                active = i
            } else {
                break
            }
        }
        return active
    }

    /**
     * Computes playback progress through a word from 0 to 1 at time t.
     */
    fun wordProgress(word: KineticWord, t: Double): Double {
        val duration = maxOf(word.end - word.start, 0.05)
        return minOf(1.0, maxOf(0.0, (t - word.start) / duration))
    }
}
