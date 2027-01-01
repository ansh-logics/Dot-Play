package com.anshbhatt.dotmusic.android.local

import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Words that are written inside a music file: [timed] line by line with their times, or [plain]. */
internal data class WordsInFile(val timed: String?, val plain: String?)

/**
 * Reads the words out of a music file. MP3 keeps them in an ID3 tag, M4A in a box of its own,
 * FLAC, Ogg and Opus in their comments. Only the places where words can be are read, never the
 * music or the cover.
 */
internal object FileLyrics {
    private const val MOST = 16 * 1024 * 1024
    private val time = Regex("(?m)^\\s*\\[\\d{1,3}:\\d{2}")

    fun read(channel: SeekableByteChannel): WordsInFile? {
        val file = InChannel(channel)
        val found = mutableListOf<String>()
        var start = 0L
        if (file.at(0, 3)?.latin() == "ID3") start = id3(file, found)
        val head = file.at(start, 8) ?: return pick(found)
        when {
            head.latin(0, 4) == "fLaC" -> flac(file, start + 4, found)
            head.latin(0, 4) == "OggS" -> ogg(file, start, found)
            head.latin(4, 4) == "ftyp" -> mp4(file, 0, file.size, listOf("moov", "udta", "meta", "ilst", "\u00A9lyr", "data"), found)
        }
        return pick(found)
    }

    private fun pick(found: List<String>): WordsInFile? {
        val texts = found.map { it.replace("\u0000", "").replace("\r\n", "\n").replace('\r', '\n').trim() }.filter { it.isNotEmpty() }
        val (timed, plain) = texts.partition(time::containsMatchIn)
        if (texts.isEmpty()) return null
        return WordsInFile(timed.maxByOrNull { it.length }, plain.maxByOrNull { it.length })
    }

    // --- ID3 ---

    /** Reads the tag at the start of the file and says where it ends. */
    private fun id3(file: Source, found: MutableList<String>): Long {
        val head = file.at(0, 10) ?: return 0
        val version = head[3].toInt()
        val flags = head[5].toInt()
        val size = head.sevenBit(6)
        val end = 10L + size + if (flags and 0x10 != 0) 10 else 0
        if (version !in 2..4) return end
        var source = file
        var at = 10L
        var stop = 10L + size
        if (flags and 0x80 != 0 && version < 4) {
            // The whole tag was made safe for old players: a zero after every 0xFF.
            val whole = file.at(10, size.coerceAtMost(MOST)) ?: return end
            source = InMemory(whole.undone())
            at = 0
            stop = source.size
        }
        if (flags and 0x40 != 0) {
            val more = source.at(at, 4) ?: return end
            at += when (version) {
                2 -> return end // Compressed in a way nobody uses.
                3 -> 4L + more.int32(0)
                else -> more.sevenBit(0).toLong()
            }
        }
        val headSize = if (version == 2) 6 else 10
        while (at + headSize < stop) {
            val frame = source.at(at, headSize) ?: break
            if (frame[0].toInt() == 0) break
            val id = frame.latin(0, if (version == 2) 3 else 4)
            val length = when {
                version == 2 -> frame.int24(3)
                // Some programs write the plain number where the newest version wants seven bits a byte.
                version == 4 && (4..7).all { frame[it] >= 0 } -> frame.sevenBit(4)
                else -> frame.int32(4)
            }
            if (length < 0) break
            val body = at + headSize
            if (id in wordFrames && length in 1..MOST) {
                source.at(body, length)?.let { open(it, version, if (version == 2) 0 else frame[9].toInt()) }?.let { frameWords(id, it, found) }
            }
            at = body + length
        }
        return end
    }

    private val wordFrames = setOf("USLT", "ULT", "SYLT", "SLT", "TXXX", "TXX")

    /** What is in a frame, without its extra marks; null when it is packed or locked. */
    private fun open(data: ByteArray, version: Int, flags: Int): ByteArray? {
        var from = 0
        when (version) {
            3 -> {
                if (flags and 0xC0 != 0) return null
                if (flags and 0x20 != 0) from += 1
            }
            4 -> {
                if (flags and 0x0C != 0) return null
                if (flags and 0x40 != 0) from += 1
                if (flags and 0x01 != 0) from += 4
            }
        }
        val rest = if (from == 0) data else data.copyOfRange(from.coerceAtMost(data.size), data.size)
        return if (version == 4 && flags and 0x02 != 0) rest.undone() else rest
    }

    private fun frameWords(id: String, data: ByteArray, found: MutableList<String>) {
        if (data.isEmpty()) return
        val code = data[0].toInt()
        when (id) {
            "USLT", "ULT" -> {
                val text = data.afterText(4, code)
                if (text < data.size) found += data.text(text, data.size, code)
            }
            "TXXX", "TXX" -> {
                val value = data.afterText(1, code)
                if (value > data.size) return
                val name = data.text(1, value, code).trim('\u0000', ' ')
                if (isWords(name)) found += data.text(value, data.size, code)
            }
            "SYLT", "SLT" -> {
                // Counted in frames instead of milliseconds: rare, and useless without decoding.
                if (data.size < 7 || data[4].toInt() != 2) return
                val parts = mutableListOf<Pair<Int, String>>()
                var at = data.afterText(6, code)
                while (at < data.size) {
                    val next = data.afterText(at, code)
                    if (next + 4 > data.size) break
                    parts += data.int32(next) to data.text(at, next, code).trimEnd('\u0000')
                    at = next + 4
                }
                lines(parts)?.let { found += it }
            }
        }
    }

    /** Timed pieces as lines with a time each. A piece can be one word: then a line break says where a line begins. */
    private fun lines(parts: List<Pair<Int, String>>): String? {
        if (parts.isEmpty()) return null
        val byWord = parts.drop(1).any { '\n' in it.second }
        val lines = mutableListOf<Pair<Int, StringBuilder>>()
        var fresh = true
        for ((at, piece) in parts) {
            if (!byWord || fresh || piece.startsWith("\n")) lines += at to StringBuilder()
            lines.last().second.append(piece.trim('\n'))
            fresh = piece.length > 1 && piece.endsWith("\n")
        }
        return lines.joinToString("\n") { (at, text) ->
            "[%02d:%02d.%03d]%s".format(java.util.Locale.ROOT, at / 60_000, at / 1000 % 60, at % 1000, text.toString().trim())
        }
    }

    // --- Comments: FLAC, Ogg, Opus ---

    private val commentNames = setOf("SYNCEDLYRICS", "LYRICS", "UNSYNCEDLYRICS", "UNSYNCED LYRICS", "SYNCED LYRICS", "USLT")

    /** Files that went through a converter often have them under "USLT" or "lyrics-eng" instead. */
    private fun isWords(name: String): Boolean = name.uppercase().let { it in commentNames || it.startsWith("LYRICS-") }

    private fun flac(file: Source, start: Long, found: MutableList<String>) {
        var at = start
        while (true) {
            val head = file.at(at, 4) ?: return
            val length = head.int24(1)
            if (head[0].toInt() and 0x7F == 4) {
                if (length <= MOST) file.at(at + 4, length)?.let { comments(it, 0, found) }
                return
            }
            if (head[0] < 0) return
            at += 4L + length
        }
    }

    /** The comments are the second packet of an Ogg file. It can run over many pages. */
    private fun ogg(file: Source, start: Long, found: MutableList<String>) {
        var at = start
        var packet = 0
        val second = java.io.ByteArrayOutputStream()
        while (second.size() <= MOST) {
            val head = file.at(at, 27) ?: return
            if (head.latin(0, 4) != "OggS") return
            val laces = file.at(at + 27, head[26].toInt() and 0xFF) ?: return
            var body = at + 27 + laces.size
            for (lace in laces) {
                val length = lace.toInt() and 0xFF
                if (packet == 1) second.write(file.at(body, length) ?: return)
                body += length
                if (length < 255) {
                    if (packet == 1) {
                        val data = second.toByteArray()
                        when {
                            data.size > 7 && data.latin(1, 6) == "vorbis" -> comments(data, 7, found)
                            data.size > 8 && data.latin(0, 8) == "OpusTags" -> comments(data, 8, found)
                        }
                        return
                    }
                    packet++
                }
            }
            at = body
        }
    }

    private fun comments(data: ByteArray, start: Int, found: MutableList<String>) {
        var at = start
        fun number(): Int? = if (at + 4 <= data.size) data.int32Little(at).also { at += 4 } else null
        // Not in one step: "at +=" would take the place from before the number was read.
        val maker = number() ?: return
        if (maker < 0 || maker > data.size - at) return
        at += maker
        repeat(number() ?: return) {
            val length = number() ?: return
            if (length < 0 || length > data.size - at) return
            val split = (at until (at + length).coerceAtMost(at + 32)).firstOrNull { data[it] == '='.code.toByte() }
            if (split != null && isWords(data.latin(at, split - at))) {
                found += String(data, split + 1, at + length - split - 1, Charsets.UTF_8)
            }
            at += length
        }
    }

    // --- MP4 ---

    /** Goes down the boxes named in [path]; the last one holds the words. */
    private fun mp4(file: Source, from: Long, to: Long, path: List<String>, found: MutableList<String>) {
        var at = from
        while (at + 8 <= to) {
            val head = file.at(at, 8) ?: return
            var headSize = 8L
            var size = head.int32(0).toLong() and 0xFFFFFFFFL
            if (size == 1L) {
                size = file.at(at + 8, 8)?.let { ByteBuffer.wrap(it).long } ?: return
                headSize = 16
            } else if (size == 0L) {
                size = to - at
            }
            if (size < headSize || at + size > to) return
            if (head.latin(4, 4) == path.first()) {
                var inside = at + headSize
                val end = at + size
                if (path.size == 1) {
                    // Eight bytes say what kind of text it is and for which country.
                    val length = end - inside - 8
                    if (length in 1..MOST) {
                        val kind = file.at(inside, 4)?.int32(0)
                        file.at(inside + 8, length.toInt())?.let { found += String(it, if (kind == 2) Charsets.UTF_16BE else Charsets.UTF_8) }
                    }
                } else {
                    // This box begins with a version in most files, but not in those from QuickTime.
                    if (path.first() == "meta" && file.at(inside + 4, 4)?.latin() != "hdlr") inside += 4
                    mp4(file, inside, end, path.drop(1), found)
                }
                return
            }
            at += size
        }
    }

    // --- Bytes ---

    private interface Source {
        val size: Long

        /** These bytes, or null if the file ends before them. */
        fun at(position: Long, count: Int): ByteArray?
    }

    private class InChannel(private val channel: SeekableByteChannel) : Source {
        override val size: Long = channel.size()

        override fun at(position: Long, count: Int): ByteArray? {
            if (position < 0 || count < 0 || position + count > size) return null
            val into = ByteBuffer.allocate(count)
            channel.position(position)
            while (into.hasRemaining()) if (channel.read(into) < 0) return null
            return into.array()
        }
    }

    private class InMemory(private val data: ByteArray) : Source {
        override val size: Long = data.size.toLong()

        override fun at(position: Long, count: Int): ByteArray? =
            if (position < 0 || count < 0 || position + count > size) null else data.copyOfRange(position.toInt(), position.toInt() + count)
    }

    private fun ByteArray.latin(from: Int = 0, count: Int = size): String = String(this, from, count, Charsets.ISO_8859_1)

    private fun ByteArray.int24(at: Int): Int = (this[at].toInt() and 0xFF shl 16) or (this[at + 1].toInt() and 0xFF shl 8) or (this[at + 2].toInt() and 0xFF)

    private fun ByteArray.int32(at: Int): Int = ByteBuffer.wrap(this, at, 4).int

    private fun ByteArray.int32Little(at: Int): Int = Integer.reverseBytes(int32(at))

    private fun ByteArray.sevenBit(at: Int): Int =
        (this[at].toInt() and 0x7F shl 21) or (this[at + 1].toInt() and 0x7F shl 14) or (this[at + 2].toInt() and 0x7F shl 7) or (this[at + 3].toInt() and 0x7F)

    /** Takes out the zeros that were put in after every 0xFF. */
    private fun ByteArray.undone(): ByteArray {
        val out = ByteArray(size)
        var to = 0
        var from = 0
        while (from < size) {
            out[to++] = this[from]
            from += if (this[from] == 0xFF.toByte() && from + 1 < size && this[from + 1].toInt() == 0) 2 else 1
        }
        return out.copyOf(to)
    }

    /** Where the text that begins at [from] is over, its closing zero included. */
    private fun ByteArray.afterText(from: Int, code: Int): Int {
        val wide = code == 1 || code == 2
        var at = from
        while (at < size) {
            if (wide) {
                if (at + 1 >= size) return size
                if (this[at].toInt() == 0 && this[at + 1].toInt() == 0) return at + 2
                at += 2
            } else {
                if (this[at].toInt() == 0) return at + 1
                at++
            }
        }
        return size
    }

    private fun ByteArray.text(from: Int, to: Int, code: Int): String {
        if (from >= to) return ""
        return when (code) {
            1 -> String(this, from, to - from, Charsets.UTF_16)
            2 -> String(this, from, to - from, Charsets.UTF_16BE)
            3 -> String(this, from, to - from, Charsets.UTF_8)
            // Called Latin letters, but many programs write UTF-8 here all the same.
            else -> decoded(from, to, Charsets.UTF_8) ?: String(this, from, to - from, Charsets.ISO_8859_1)
        }.replace("\uFEFF", "")
    }

    private fun ByteArray.decoded(from: Int, to: Int, charset: Charset): String? = runCatching {
        charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(this, from, to - from)).toString()
    }.getOrNull()
}
