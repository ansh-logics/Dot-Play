package com.anshbhatt.dotmusic.android.data.lyrics

import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.ceil
import kotlin.math.round
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.ErrorHandler
import org.xml.sax.InputSource
import org.xml.sax.SAXParseException

data class LyricWord(
    val start: Double,
    val end: Double,
    val text: String,
    val background: Boolean = false,
)

data class LyricLine(
    val start: Double,
    val end: Double,
    val text: String,
    val words: List<LyricWord> = emptyList(),
    val agent: String? = null,
)

enum class SyncType { NONE, LINE, WORD }

data class Lyrics(
    val lines: List<LyricLine>,
    val syncType: SyncType,
    val source: String? = null,
)

@Serializable
data class LyricsPayload(
    val source: String,
    val isrc: String? = null,
    val ttml: String? = null,
    val syncedLyrics: String? = null,
    val plainLyrics: String? = null,
    val richSyncJson: String? = null,
    val instrumental: Boolean = false,
)

enum class RowKind { LINE, INTERLUDE }

data class LyricRow(
    val kind: RowKind,
    val start: Double,
    val end: Double,
    val line: LyricLine? = null,
)

object LyricsParse {
    private const val TTML_NS = "http://www.w3.org/ns/ttml"
    private const val TTML_METADATA_NS = "http://www.w3.org/ns/ttml#metadata"
    private const val INTRO_MIN_GAP = 3.0
    private const val BREAK_MIN_GAP = 4.0

    private val hexEntityRegex = Regex("""&#x([0-9a-fA-F]+);""")
    private val decEntityRegex = Regex("""&#(\d+);""")
    private val nbspRegex = Regex("""&nbsp;""", RegexOption.IGNORE_CASE)
    private val ampRegex = Regex("""&amp;""", RegexOption.IGNORE_CASE)
    private val ltRegex = Regex("""&lt;""", RegexOption.IGNORE_CASE)
    private val gtRegex = Regex("""&gt;""", RegexOption.IGNORE_CASE)
    private val quotRegex = Regex("""&quot;""", RegexOption.IGNORE_CASE)
    private val aposRegex = Regex("""&apos;""", RegexOption.IGNORE_CASE)

    private val lrcOffsetRegex = Regex("""^\[offset:([+-]?\d+)]""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private val lrcTimestampRegex = Regex("""\[(\d{1,3}):(\d{2}(?:[.:]\d+)?)]""")
    private val lrcWordRegex = Regex("""<(\d{1,3}):(\d{2}(?:[.:]\d+)?)>([^<]+)""")
    private val htmlTagRegex = Regex("""<[^>]+>""")
    private val whitespaceRegex = Regex("""\s+""")
    private val anyWhitespaceRegex = Regex("""\s""")
    private val instrumentalMarkerRegex = Regex("""^[\s♪♫♩♬]*$""")

    private val silentErrorHandler = object : ErrorHandler {
        override fun warning(exception: SAXParseException) {}
        override fun error(exception: SAXParseException) {}
        override fun fatalError(exception: SAXParseException) = throw exception
    }

    private fun decodeText(value: String): String {
        var out = hexEntityRegex.replace(value) { m ->
            val cp = m.groupValues[1].toIntOrNull(16)
            if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else m.value
        }
        out = decEntityRegex.replace(out) { m ->
            val cp = m.groupValues[1].toIntOrNull(10)
            if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else m.value
        }
        out = nbspRegex.replace(out, " ")
        out = ampRegex.replace(out, "&")
        out = ltRegex.replace(out, "<")
        out = gtRegex.replace(out, ">")
        out = quotRegex.replace(out, "\"")
        out = aposRegex.replace(out, "'")
        return out
    }

    fun parseLrc(text: String): List<LyricLine> {
        if (text.isEmpty()) return emptyList()
        val offset = (lrcOffsetRegex.find(text)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0) / 1000.0
        val result = mutableListOf<LyricLine>()

        for (rawLine in text.split("\n")) {
            val trimmed = decodeText(rawLine.trim())
            if (trimmed.isEmpty()) continue
            val timestamps = lrcTimestampRegex.findAll(trimmed).toList()
            if (timestamps.isEmpty()) continue

            val lastTimestamp = timestamps.last()
            val rest = trimmed.substring(lastTimestamp.range.last + 1).trim()
            val words = mutableListOf<LyricWord>()
            var cleanText = rest

            if (rest.contains('<')) {
                for (wordMatch in lrcWordRegex.findAll(rest)) {
                    val wMin = wordMatch.groupValues[1].toInt()
                    val wSec = wordMatch.groupValues[2].replace(':', '.').toDouble()
                    val wStart = wMin * 60.0 + wSec + offset
                    val wText = wordMatch.groupValues[3]
                    words.add(LyricWord(start = wStart, end = wStart + 0.8, text = wText))
                }
                cleanText = htmlTagRegex.replace(rest, "").trim()
            }

            if (words.size > 1) {
                for (i in 0 until words.size - 1) {
                    words[i] = words[i].copy(end = maxOf(words[i].start, words[i + 1].start))
                }
            }

            val lineText = cleanText.ifEmpty { "♪" }
            for (timestamp in timestamps) {
                val minutes = timestamp.groupValues[1].toInt()
                val seconds = timestamp.groupValues[2].replace(':', '.').toDouble()
                val lineStart = minutes * 60.0 + seconds + offset
                result.add(
                    LyricLine(
                        start = lineStart,
                        end = lineStart + 3.5,
                        text = lineText,
                        words = words.toList(),
                    ),
                )
            }
        }

        result.sortBy { it.start }
        for (i in 0 until result.size - 1) {
            result[i] = result[i].copy(end = minOf(result[i].start + 8.0, result[i + 1].start))
        }
        return result
    }

    fun parsePlain(text: String): List<LyricLine> {
        if (text.isEmpty()) return emptyList()
        return text.split("\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { LyricLine(start = 0.0, end = 0.0, text = it) }
    }

    private fun parseTtmlTime(timeStr: String): Double {
        val s = timeStr.trim()
        if (s.isEmpty()) return 0.0
        if (s.endsWith("ms")) {
            return s.dropLast(2).toDoubleOrNull()?.div(1000.0) ?: 0.0
        }
        if (s.endsWith("s")) {
            return s.dropLast(1).toDoubleOrNull() ?: 0.0
        }
        val parts = s.split(":")
        return when (parts.size) {
            3 -> {
                val hours = parts[0].toDoubleOrNull() ?: 0.0
                val minutes = parts[1].toDoubleOrNull() ?: 0.0
                val seconds = parts[2].toDoubleOrNull() ?: 0.0
                hours * 3600.0 + minutes * 60.0 + seconds
            }
            2 -> {
                val minutes = parts[0].toDoubleOrNull() ?: 0.0
                val seconds = parts[1].toDoubleOrNull() ?: 0.0
                minutes * 60.0 + seconds
            }
            else -> s.toDoubleOrNull() ?: 0.0
        }
    }

    private class WordSink {
        val words = mutableListOf<LyricWord>()
        var pending: String = ""
    }

    private fun joinWordText(sink: WordSink, raw: String): String {
        if (sink.words.isEmpty()) return raw.trimStart()
        if (raw.startsWith(" ")) return raw
        return sink.pending + raw
    }

    private fun sinkText(sink: WordSink): String =
        sink.words.joinToString("") { it.text }.trim()

    private fun isBackgroundSpan(el: Element): Boolean {
        val role = el.getAttributeNS(TTML_METADATA_NS, "role").ifEmpty { el.getAttribute("ttm:role") }
        return role == "x-bg"
    }

    private fun hasChildSpan(el: Element): Boolean =
        el.getElementsByTagNameNS("*", "span").length > 0

    private fun walkTtml(
        node: Element,
        sink: WordSink,
        bg: WordSink?,
        allWords: MutableList<LyricWord>,
        isBg: Boolean,
        begin: String,
        end: String,
    ) {
        val children = node.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            when (child.nodeType) {
                Node.TEXT_NODE, Node.CDATA_SECTION_NODE -> {
                    if (anyWhitespaceRegex.containsMatchIn(child.textContent ?: "")) {
                        sink.pending = " "
                    }
                }
                Node.ELEMENT_NODE -> {
                    val el = child as Element
                    val name = el.localName ?: el.tagName
                    if (name != "span") {
                        sink.pending = " "
                        continue
                    }
                    val spanBegin = el.getAttribute("begin").ifEmpty { begin }
                    val spanEnd = el.getAttribute("end").ifEmpty { end }
                    if (bg != null && isBackgroundSpan(el)) {
                        walkTtml(el, bg, null, allWords, true, spanBegin, spanEnd)
                        continue
                    }
                    if (hasChildSpan(el)) {
                        walkTtml(el, sink, bg, allWords, isBg, spanBegin, spanEnd)
                        continue
                    }
                    val raw = whitespaceRegex.replace(decodeText(el.textContent ?: ""), " ")
                    if (raw.trim().isEmpty()) {
                        sink.pending = " "
                        continue
                    }
                    val word = LyricWord(
                        start = parseTtmlTime(spanBegin),
                        end = parseTtmlTime(spanEnd),
                        text = joinWordText(sink, raw),
                        background = isBg,
                    )
                    sink.words.add(word)
                    allWords.add(word)
                    sink.pending = ""
                }
            }
        }
    }

    fun parseTtml(text: String): List<LyricLine> {
        if (text.isBlank()) return emptyList()
        return try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                try {
                    setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                } catch (_: Exception) {
                }
            }
            val builder = factory.newDocumentBuilder().apply {
                setErrorHandler(silentErrorHandler)
            }
            val doc = builder.parse(InputSource(StringReader(text)))
            val pNodes = doc.getElementsByTagNameNS(TTML_NS, "p").let {
                if (it.length > 0) it else doc.getElementsByTagName("p")
            }

            val lines = mutableListOf<LyricLine>()
            for (i in 0 until pNodes.length) {
                val p = pNodes.item(i) as? Element ?: continue
                val beginAttr = p.getAttribute("begin").ifEmpty { "0" }
                val endAttr = p.getAttribute("end").ifEmpty { "0" }
                val lead = WordSink()
                val bg = WordSink()
                val allWords = mutableListOf<LyricWord>()
                walkTtml(p, lead, bg, allWords, false, beginAttr, endAttr)

                val untimedText = whitespaceRegex.replace(decodeText(p.textContent ?: ""), " ").trim()
                val lineText = when {
                    lead.words.isNotEmpty() -> sinkText(lead)
                    bg.words.isNotEmpty() -> sinkText(bg)
                    else -> untimedText
                }
                if (lineText.isEmpty()) continue

                val startTime = parseTtmlTime(beginAttr)
                val endTime = parseTtmlTime(endAttr)
                val lastEnd = allWords.maxOfOrNull { it.end } ?: 0.0
                val finalEnd = when {
                    endTime > startTime -> endTime
                    lastEnd > startTime -> lastEnd
                    else -> startTime + 3.5
                }
                val agent = p.getAttributeNS(TTML_METADATA_NS, "agent")
                    .ifEmpty { p.getAttribute("ttm:agent") }
                    .ifEmpty { null }

                lines.add(
                    LyricLine(
                        start = startTime,
                        end = finalEnd,
                        text = lineText,
                        words = allWords,
                        agent = agent,
                    ),
                )
            }
            lines.sortBy { it.start }
            lines
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun JsonObject.num(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull

    fun parseRichSync(json: String): List<LyricLine> {
        if (json.isBlank()) return emptyList()
        return try {
            val array = Json.parseToJsonElement(json) as? JsonArray ?: return parseLrc(json)
            val lines = mutableListOf<LyricLine>()
            for (element in array) {
                val item = element as? JsonObject ?: continue
                val text = item.str("text") ?: item.str("line") ?: ""
                if (text.isBlank()) continue

                var start = item.num("startTime") ?: item.num("start") ?: 0.0
                var end = item.num("endTime") ?: item.num("end") ?: 0.0
                if (start > 1000.0) start /= 1000.0
                if (end > 1000.0) end /= 1000.0

                val wordsArray = item["words"] as? JsonArray
                val words = if (wordsArray != null && wordsArray.isNotEmpty()) {
                    wordsArray.mapNotNull { wEl ->
                        val wObj = wEl as? JsonObject ?: return@mapNotNull null
                        var wStart = wObj.num("startTime") ?: wObj.num("start") ?: start
                        var wEnd = wObj.num("endTime") ?: wObj.num("end") ?: end
                        if (wStart > 1000.0) wStart /= 1000.0
                        if (wEnd > 1000.0) wEnd /= 1000.0
                        val wText = wObj.str("text") ?: wObj.str("word") ?: ""
                        LyricWord(start = wStart, end = wEnd, text = wText)
                    }
                } else {
                    emptyList()
                }

                lines.add(
                    LyricLine(
                        start = start,
                        end = if (end > start) end else start + 3.5,
                        text = text.trim(),
                        words = words,
                    ),
                )
            }
            lines.sortBy { it.start }
            lines
        } catch (_: Exception) {
            parseLrc(json)
        }
    }

    fun hasRealTiming(lines: List<LyricLine>): Boolean {
        if (lines.size < 2) return lines.size == 1 && lines[0].start > 0.0
        val starts = lines.map { it.start }
        val distinct = starts.map { round(it * 10.0).toLong() }.toSet().size
        val span = starts.max() - starts.min()
        return distinct >= maxOf(2, ceil(lines.size * 0.5).toInt()) &&
            span >= minOf(10, lines.size).toDouble()
    }

    fun timingFitsSong(lines: List<LyricLine>, durationSec: Double): Boolean {
        if (durationSec.isNaN() || durationSec < 30.0 || lines.isEmpty()) return true
        val first = lines.first().start
        val last = lines.last().start
        return last <= durationSec + 5.0 && first <= durationSec * 0.6
    }

    fun process(payload: LyricsPayload?, durationSec: Double): Lyrics {
        if (payload == null) return Lyrics(emptyList(), SyncType.NONE)
        val raw = processRaw(payload)
        if (raw.syncType == SyncType.NONE) return raw
        if (hasRealTiming(raw.lines) && timingFitsSong(raw.lines, durationSec)) return raw

        val fromSource = payload.plainLyrics?.let { parsePlain(it) }.orEmpty()
        val plainLines = fromSource.ifEmpty {
            raw.lines.map { LyricLine(start = 0.0, end = 0.0, text = it.text) }
        }
        return Lyrics(lines = plainLines, syncType = SyncType.NONE, source = raw.source)
    }

    private fun processRaw(payload: LyricsPayload): Lyrics {
        if (!payload.ttml.isNullOrEmpty()) {
            val lines = parseTtml(payload.ttml)
            if (lines.isNotEmpty()) {
                val hasWordTiming = lines.any { it.words.isNotEmpty() }
                return Lyrics(
                    lines = lines,
                    syncType = if (hasWordTiming) SyncType.WORD else SyncType.LINE,
                    source = payload.source,
                )
            }
        }

        if (!payload.richSyncJson.isNullOrEmpty()) {
            val lines = parseRichSync(payload.richSyncJson)
            if (lines.isNotEmpty()) {
                val hasWordTiming = lines.any { it.words.isNotEmpty() }
                return Lyrics(
                    lines = lines,
                    syncType = if (hasWordTiming) SyncType.WORD else SyncType.LINE,
                    source = payload.source,
                )
            }
        }

        if (!payload.syncedLyrics.isNullOrEmpty()) {
            val lines = parseLrc(payload.syncedLyrics)
            if (lines.isNotEmpty()) {
                val hasWordTiming = lines.any { it.words.isNotEmpty() }
                return Lyrics(
                    lines = lines,
                    syncType = if (hasWordTiming) SyncType.WORD else SyncType.LINE,
                    source = payload.source,
                )
            }
        }

        if (!payload.plainLyrics.isNullOrEmpty()) {
            return Lyrics(
                lines = parsePlain(payload.plainLyrics),
                syncType = SyncType.NONE,
                source = payload.source,
            )
        }

        if (payload.instrumental) {
            return Lyrics(
                lines = listOf(LyricLine(start = 0.0, end = 9999.0, text = "♪ Instrumental Track")),
                syncType = SyncType.NONE,
                source = "instrumental",
            )
        }

        return Lyrics(emptyList(), SyncType.NONE)
    }

    private fun isInstrumentalMarker(line: LyricLine): Boolean =
        instrumentalMarkerRegex.matches(line.text)

    private fun lineEnd(line: LyricLine): Double {
        val timedWords = line.words.filter { it.end > it.start }
        return if (timedWords.isNotEmpty()) timedWords.maxOf { it.end } else line.end
    }

    fun buildRows(lyrics: Lyrics): List<LyricRow> {
        if (lyrics.syncType == SyncType.NONE) {
            return lyrics.lines.map { LyricRow(kind = RowKind.LINE, start = 0.0, end = 0.0, line = it) }
        }
        val lines = lyrics.lines
        val rows = mutableListOf<LyricRow>()
        val sung = lines.filter { !isInstrumentalMarker(it) }
        val first = sung.firstOrNull()
        if (first != null && first.start >= INTRO_MIN_GAP) {
            rows.add(LyricRow(kind = RowKind.INTERLUDE, start = 0.0, end = first.start))
        }

        for (i in lines.indices) {
            val line = lines[i]
            val next = lines.drop(i + 1).firstOrNull { !isInstrumentalMarker(it) }

            if (isInstrumentalMarker(line)) {
                if (next != null && line.start >= (first?.start ?: 0.0)) {
                    if (rows.lastOrNull()?.kind != RowKind.INTERLUDE) {
                        rows.add(LyricRow(kind = RowKind.INTERLUDE, start = line.start, end = next.start))
                    }
                }
                continue
            }

            rows.add(LyricRow(kind = RowKind.LINE, start = line.start, end = lineEnd(line), line = line))

            val nextRaw = lines.getOrNull(i + 1)
            if (next != null && nextRaw != null && !isInstrumentalMarker(nextRaw)) {
                val end = minOf(lineEnd(line), next.start)
                if (next.start - end >= BREAK_MIN_GAP) {
                    rows.add(LyricRow(kind = RowKind.INTERLUDE, start = end, end = next.start))
                }
            }
        }
        return rows
    }

    fun activeRowIndex(rows: List<LyricRow>, t: Double): Int {
        if (rows.isEmpty() || rows.all { it.kind == RowKind.LINE && it.start == 0.0 && it.end == 0.0 }) {
            return -1
        }
        var idx = -1
        for (i in rows.indices) {
            if (t >= rows[i].start) idx = i else break
        }
        if (idx < 0) return -1
        val row = rows[idx]
        if (row.kind == RowKind.INTERLUDE && t >= row.end) {
            return if (idx > 0) idx - 1 else -1
        }
        return idx
    }
}
