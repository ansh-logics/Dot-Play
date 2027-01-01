package com.anshbhatt.dotmusic.android.local

/** One music file, the way the phone's own list of media describes it. */
data class PhoneFile(
    val number: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumNumber: Long,
    val albumArtist: String,
    /** The place on its album; the thousands are the disc. */
    val track: Int,
    val year: Int,
    val durationMs: Long,
    /** When it came to this phone, in seconds. */
    val added: Long,
    val fileName: String,
    /** The folder it is in, such as "Music/Blue Hour/". */
    val folder: String,
)

/** Turns what is written in the files into something to read. */
internal object PhoneTags {
    private const val SHORTEST_MS = 30_000L
    private const val UNKNOWN = "<unknown>"

    /** Folders with voice messages and recordings in them. */
    private val noMusic = listOf("whatsapp", "recordings", "voice recorder", "sound_recorder", "call_rec", "call")

    /** "03 Song", "03.Song", "3. Song", "12 - Song"; but not "99 Luftballons" or "007 Theme". */
    private val leadingNumber = Regex("^(?:0\\d(?!\\d)[.)]?\\s*(?:-\\s*)?|\\d{1,3}[.)]\\s+|\\d{1,3}\\s+-\\s+)(?=\\S)")
    private val extension = Regex("\\.[A-Za-z0-9]{2,5}$")

    /** Long enough to be a song, and not a voice message: those say nothing about an artist. */
    fun isMusic(file: PhoneFile): Boolean {
        // The phone doesn't know how long every file is: then someone has to be named on it.
        if (file.durationMs in 1 until SHORTEST_MS) return false
        if (known(file.artist).isNotEmpty()) return true
        if (file.durationMs <= 0) return false
        val folders = file.folder.lowercase().split('/')
        return folders.none { folder -> noMusic.any { folder == it || folder.startsWith("$it ") } }
    }

    fun known(text: String): String = text.trim().takeUnless { it.equals(UNKNOWN, ignoreCase = true) }.orEmpty()

    /** "One; Two" the way the app writes several artists: "One, Two". */
    fun artists(text: String): String =
        known(text).split(';', '\u0000').map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(", ")

    /** A file with nothing written in it still says something in its name: "03 - Low Harbour - Night Swim.mp3". */
    fun read(file: PhoneFile): PhoneFile {
        val bare = file.fileName.replace(extension, "").replace('_', ' ').trim()
        val artist = artists(file.artist)
        val written = known(file.title)
        // Without a title the phone gives the file's name as one.
        val fromName = written.isEmpty() || written == file.fileName || written.replace('_', ' ').trim() == bare
        var title = if (fromName) bare else written
        var by = artist
        if (fromName) {
            title = title.replace(leadingNumber, "").ifBlank { title }
            if (by.isEmpty()) {
                val parts = title.split(" - ", limit = 2).map { it.trim() }
                if (parts.size == 2 && parts.all { it.isNotEmpty() }) {
                    by = parts[0]
                    title = parts[1]
                }
            } else if (title.startsWith("$by - ", ignoreCase = true)) {
                title = title.substring(by.length + 3).ifBlank { title }
            }
        }
        return file.copy(
            title = title.ifBlank { "Untitled" },
            artist = by,
            album = known(file.album),
            albumArtist = artists(file.albumArtist),
        )
    }
}
