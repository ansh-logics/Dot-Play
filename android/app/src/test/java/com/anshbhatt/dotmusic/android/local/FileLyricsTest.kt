package com.anshbhatt.dotmusic.android.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption

class FileLyricsTest {
    @get:Rule val folder = TemporaryFolder()

    private val plain = "Every window is a sunrise\nif you turn the room around"
    private val timed = "[00:12.00]Every window is a sunrise\n[00:17.20]if you turn the room around"

    private fun words(vararg parts: ByteArray): WordsInFile? {
        val file = folder.newFile()
        file.writeBytes(join(*parts))
        return FileChannel.open(file.toPath(), StandardOpenOption.READ).use(FileLyrics::read)
    }

    private fun join(vararg parts: ByteArray): ByteArray = ByteArrayOutputStream().apply { parts.forEach(::write) }.toByteArray()
    private fun big(n: Int): ByteArray = ByteBuffer.allocate(4).putInt(n).array()
    private fun little(n: Int): ByteArray = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(n).array()
    private fun seven(n: Int): ByteArray = byteArrayOf((n shr 21 and 0x7F).toByte(), (n shr 14 and 0x7F).toByte(), (n shr 7 and 0x7F).toByte(), (n and 0x7F).toByte())
    private fun bytes(vararg n: Int): ByteArray = ByteArray(n.size) { n[it].toByte() }
    private val music = ByteArray(400) { 0x55 }

    // --- ID3 ---

    private fun frame(id: String, body: ByteArray, version: Int = 3, flags: Int = 0) =
        join(id.toByteArray(), if (version == 4) seven(body.size) else big(body.size), bytes(0, flags), body)

    private fun tag(version: Int, vararg frames: ByteArray, flags: Int = 0): ByteArray {
        val body = join(*frames, ByteArray(64))
        return join("ID3".toByteArray(), bytes(version, 0, flags), seven(body.size), body)
    }

    private fun words(text: String) = join(bytes(3), "eng".toByteArray(), bytes(0), text.toByteArray())

    @Test fun wordsInAnMp3() {
        val cover = frame("APIC", ByteArray(5000) { 7 })
        assertEquals(WordsInFile(null, plain), words(tag(3, cover, frame("USLT", words(plain))), music))
        assertEquals(WordsInFile(timed, null), words(tag(4, cover, frame("USLT", words(timed), 4)), music))
        assertNull(words(tag(3, cover), music))
        assertNull(words(music))
    }

    @Test fun wordsUnderOtherNames() {
        fun named(name: String) = frame("TXXX", join(bytes(0), name.toByteArray(), bytes(0), timed.toByteArray()))
        for (name in listOf("USLT", "lyrics-eng", "LYRICS", "SyncedLyrics")) assertEquals(name, timed, words(tag(3, named(name)), music)?.timed)
        assertNull(words(tag(3, named("comment")), music))
    }

    @Test fun wordsInOtherAlphabets() {
        val text = "पेपर सूरज"
        val wide = join(bytes(1), "hin".toByteArray(), bytes(0xFF, 0xFE, 0, 0), bytes(0xFF, 0xFE), text.toByteArray(Charsets.UTF_16LE))
        assertEquals(text, words(tag(3, frame("USLT", wide)), music)?.plain)
        // Marked as Latin letters although it isn't.
        val wrong = join(bytes(0), "hin".toByteArray(), bytes(0), text.toByteArray())
        assertEquals(text, words(tag(3, frame("USLT", wrong)), music)?.plain)
        val latin = join(bytes(0), "deu".toByteArray(), bytes(0), "Grüße".toByteArray(Charsets.ISO_8859_1))
        assertEquals("Grüße", words(tag(3, frame("USLT", latin)), music)?.plain)
    }

    @Test fun linesWithTimesOfTheirOwn() {
        val lines = join(
            bytes(3), "eng".toByteArray(), bytes(2, 1, 0),
            "One".toByteArray(), bytes(0), big(1_500),
            "Two".toByteArray(), bytes(0), big(62_040),
        )
        assertEquals("[00:01.500]One\n[01:02.040]Two", words(tag(3, frame("SYLT", lines)), music)?.timed)
        val byWord = join(
            bytes(3), "eng".toByteArray(), bytes(2, 1, 0),
            "Paper".toByteArray(), bytes(0), big(1_000),
            " suns".toByteArray(), bytes(0), big(1_400),
            "\nabove".toByteArray(), bytes(0), big(3_000),
        )
        assertEquals("[00:01.000]Paper suns\n[00:03.000]above", words(tag(3, frame("SYLT", byWord)), music)?.timed)
    }

    @Test fun wordsInATagMadeSafe() {
        val body = join(frame("USLT", join(bytes(1), "eng".toByteArray(), bytes(0xFF, 0xFE, 0, 0, 0xFF, 0xFE), plain.toByteArray(Charsets.UTF_16LE))))
        val safe = ByteArrayOutputStream()
        body.forEach { safe.write(it.toInt()); if (it == 0xFF.toByte()) safe.write(0) }
        assertEquals(plain, words(tag(3, safe.toByteArray(), flags = 0x80), music)?.plain)
    }

    @Test fun aBrokenTagSaysNothing() {
        assertNull(words("ID3".toByteArray(), bytes(3, 0, 0, 0x7F, 0x7F, 0x7F, 0x7F), frame("USLT", ByteArray(3))))
        assertNull(words("ID3".toByteArray()))
        assertNull(words(ByteArray(0)))
        assertNull(words(tag(3, join("USLT".toByteArray(), big(Int.MAX_VALUE), bytes(0, 0))), music))
        assertNull(words("fLaC".toByteArray(), bytes(4, 0xFF, 0xFF, 0xFF)))
        assertNull(words("OggS".toByteArray(), ByteArray(23)))
        assertNull(words(big(16), "ftypM4A ".toByteArray(), big(0), big(5), "moov".toByteArray()))
    }

    // --- Comments ---

    private fun comments(vararg said: String): ByteArray {
        val maker = "someone".toByteArray()
        return join(little(maker.size), maker, little(said.size), *said.map { it.toByteArray() }.flatMap { listOf(little(it.size), it) }.toTypedArray())
    }

    @Test fun wordsInAFlac() {
        val body = comments("TITLE=Paper Suns", "Lyrics=$plain", "SYNCEDLYRICS=$timed")
        val picture = ByteArray(70_000)
        val file = arrayOf(
            "fLaC".toByteArray(), bytes(0, 0, 0, 34), ByteArray(34),
            bytes(6, picture.size shr 16, picture.size shr 8, picture.size), picture,
            bytes(0x84, body.size shr 16, body.size shr 8, body.size), body, music,
        )
        assertEquals(WordsInFile(timed, plain), words(*file))
        assertEquals(WordsInFile(timed, plain), words(tag(3), *file))
    }

    private fun page(body: ByteArray, laces: ByteArray) =
        join("OggS".toByteArray(), bytes(0, 0), ByteArray(20), bytes(laces.size), laces, body)

    @Test fun wordsInAnOpusOverManyPages() {
        val head = "OpusHead".toByteArray() + ByteArray(11)
        // Long enough to need more than one page.
        val body = join("OpusTags".toByteArray(), comments("METADATA_BLOCK_PICTURE=" + "A".repeat(90_000), "LYRICS=$timed"))
        val pages = mutableListOf(page(head, bytes(head.size)))
        var at = 0
        while (at < body.size) {
            val laces = ByteArrayOutputStream()
            val from = at
            while (laces.size() < 255 && at <= body.size) {
                val lace = minOf(255, body.size - at)
                laces.write(lace)
                at += lace
                if (lace < 255) break
            }
            pages += page(body.copyOfRange(from, at), laces.toByteArray())
        }
        assertEquals(timed, words(*pages.toTypedArray(), music)?.timed)
        val vorbis = join(bytes(3), "vorbis".toByteArray(), comments("UNSYNCEDLYRICS=$plain"))
        assertEquals(plain, words(page(ByteArray(30), bytes(30)), page(vorbis, bytes(*IntArray(vorbis.size / 255) { 255 }, vorbis.size % 255)))?.plain)
    }

    // --- MP4 ---

    private fun box(name: String, vararg inside: ByteArray): ByteArray = join(*inside).let { join(big(it.size + 8), name.toByteArray(Charsets.ISO_8859_1), it) }

    @Test fun wordsInAnM4a() {
        val list = box("ilst", box("\u00A9nam", box("data", big(1), big(0), "Paper Suns".toByteArray())), box("\u00A9lyr", box("data", big(1), big(0), timed.toByteArray())))
        val start = box("ftyp", "M4A ".toByteArray(), big(0))
        val handler = box("hdlr", ByteArray(25))
        // The words come after the music, as in files that weren't made for the web.
        assertEquals(timed, words(start, box("mdat", music), box("moov", box("mvhd", ByteArray(100)), box("udta", box("meta", big(0), handler, list))))?.timed)
        assertEquals(timed, words(start, box("moov", box("udta", box("meta", handler, list))), box("mdat", music))?.timed)
        assertNull(words(start, box("moov", box("mvhd", ByteArray(100))), box("mdat", music)))
    }
}
