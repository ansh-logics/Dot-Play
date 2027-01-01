package com.anshbhatt.dotmusic.android.local

import com.anshbhatt.dotmusic.android.data.ArtistLookup
import com.anshbhatt.dotmusic.android.data.ArtistPage
import com.anshbhatt.dotmusic.android.data.ItemKind
import com.anshbhatt.dotmusic.android.data.MusicItem
import com.anshbhatt.dotmusic.android.data.PlaylistPage
import com.anshbhatt.dotmusic.android.data.Song
import java.text.Collator
import java.text.Normalizer

/**
 * All music on this phone, sorted into songs, albums and artists. It never changes: when a file
 * comes or goes, a new one is made.
 */
class PhoneLibrary(files: List<PhoneFile>) {
    private val files: List<PhoneFile> = files
        .filter(PhoneTags::isMusic)
        .map(PhoneTags::read)
        .let { all ->
            val order = Order(all.flatMap { listOf(it.title, it.artist) })
            all.sortedWith(compareBy<PhoneFile>({ order.at(it.title) }, { order.at(it.artist) }).thenBy { it.number })
        }
    private val byNumber: Map<Long, PhoneFile> = this.files.associateBy { it.number }

    /** From A to Z. */
    val songs: List<Song> = this.files.map(::songOf)
    private val songByNumber: Map<Long, Song> = this.files.indices.associate { this.files[it].number to songs[it] }

    /** The last to arrive first. */
    val newest: List<Song> = this.files.sortedByDescending { it.added }.map { songByNumber.getValue(it.number) }

    private val albumFiles: Map<Long, List<PhoneFile>> = this.files
        .groupBy { it.albumNumber }
        .filterValues(::isAlbum)
        .mapValues { (_, tracks) -> tracks.sortedWith(compareBy({ if (it.track > 0) it.track else Int.MAX_VALUE }, { it.fileName.lowercase() })) }

    /** From A to Z. */
    val albums: List<MusicItem> = albumFiles
        .map { (number, tracks) -> albumItem(number, tracks) }
        .let { all -> Order(all.map { it.title }).let { order -> all.sortedBy { order.at(it.title) } } }

    /** Everyone who is named on a song, by their name in small letters. */
    private val artistFiles: Map<String, Pair<String, List<PhoneFile>>> = LinkedHashMap<String, Pair<String, MutableList<PhoneFile>>>().apply {
        for (file in this@PhoneLibrary.files) {
            for (name in names(file.artist)) getOrPut(name.lowercase()) { written(name) to mutableListOf() }.second += file
        }
    }

    /** From A to Z. */
    val artists: List<MusicItem> = artistFiles
        .map { (_, artist) -> MusicItem(ItemKind.ARTIST, PhoneId.artist(artist.first), artist.first, count(artist.second.size), coverOf(artist.second)) }
        .let { all -> Order(all.map { it.title }).let { order -> all.sortedBy { order.at(it.title) } } }

    val isEmpty: Boolean get() = songs.isEmpty()

    fun file(number: Long): PhoneFile? = byNumber[number]

    fun song(videoId: String?): Song? = PhoneId.songNumber(videoId)?.let(songByNumber::get)

    /** All songs as one list, for the looks that show it as a playlist. */
    fun everything(): PlaylistPage? = if (isEmpty) null else PlaylistPage(
        id = PhoneId.EVERYTHING,
        title = "On this phone",
        author = "",
        countText = count(songs.size),
        description = "",
        thumbnail = newest.first().thumbnail.orEmpty(),
        kind = "Playlist",
        year = null,
        radioId = null,
        tracks = songs,
        continuation = null,
    )

    fun albumPage(id: String): PlaylistPage? {
        val tracks = PhoneId.albumNumber(id)?.let(albumFiles::get) ?: return null
        return PlaylistPage(
            id = id,
            title = tracks.first().album,
            author = albumArtist(tracks),
            countText = count(tracks.size),
            description = "",
            thumbnail = coverOf(tracks),
            kind = "Album",
            year = year(tracks),
            radioId = null,
            tracks = tracks.map { songByNumber.getValue(it.number) },
            continuation = null,
        )
    }

    fun artistPage(id: String): ArtistPage? {
        val (name, theirs) = artistFiles[PhoneId.artistName(id)?.lowercase()] ?: return null
        val numbers = theirs.mapTo(HashSet()) { it.number }
        val on = albumFiles.filterValues { tracks -> tracks.any { it.number in numbers } }
        val records = on
            .map { (number, tracks) -> albumItem(number, tracks) to (tracks.maxOf { it.year }) }
            .sortedByDescending { it.second }
            .map { it.first }
        return ArtistPage(
            id = id,
            name = name,
            thumbnail = coverOf(theirs),
            subscribers = listOfNotNull(
                count(theirs.size),
                if (records.isEmpty()) null else if (records.size == 1) "1 album" else "${records.size} albums",
            ).joinToString(" · "),
            description = "",
            songs = theirs.map { songByNumber.getValue(it.number) },
            songsPlaylistId = null,
            albums = records,
            singles = emptyList(),
            sections = emptyList(),
            radioPlaylistId = null,
            radioVideoId = null,
        )
    }

    /** What someone typed, wherever it is written on a song; songs that begin with it come first. */
    fun find(typed: String, among: List<Song> = songs): List<Song> {
        val asked = plain(typed).split(' ').filter { it.isNotEmpty() }
        if (asked.isEmpty()) return among
        val start = asked.joinToString(" ")
        return among
            .filter { song -> words(song).let { text -> asked.all { it in text } } }
            .sortedByDescending { words(it).startsWith(start) }
    }

    /** What can be found on each song, made once when someone starts to look. */
    private val spelled: Map<String, String> by lazy {
        this.files.associate { PhoneId.song(it.number) to plain("${it.title} ${it.artist} ${it.album}") }
    }

    private fun words(song: Song): String = spelled[song.videoId].orEmpty()

    /**
     * What plays after [seed] when the queue has run out: the rest of its artist and its album
     * first, then anything else. Nothing that is in [heard], so it ends once all has been played.
     */
    fun more(seed: Song, heard: Set<String>, limit: Int, shuffle: (List<PhoneFile>) -> List<PhoneFile> = { it.shuffled() }): List<Song> {
        val from = PhoneId.songNumber(seed.videoId)?.let(byNumber::get)
        val fresh = files.filter { it.number != from?.number && PhoneId.song(it.number) !in heard }
        val by = names(from?.artist ?: seed.artist).mapTo(HashSet()) { it.lowercase() }
        val (near, far) = fresh.partition { file ->
            (from != null && from.albumNumber in albumFiles && file.albumNumber == from.albumNumber) || names(file.artist).any { it.lowercase() in by }
        }
        return (shuffle(near) + shuffle(far)).take(limit).map { songByNumber.getValue(it.number) }
    }

    private fun songOf(file: PhoneFile): Song {
        val address = PhoneId.address(file.number)
        return Song(
            videoId = PhoneId.song(file.number),
            url = address,
            title = file.title,
            artist = file.artist,
            durationSec = Math.round(file.durationMs / 1000.0),
            thumbnail = address,
        )
    }

    private fun albumItem(number: Long, tracks: List<PhoneFile>) = MusicItem(
        kind = ItemKind.ALBUM,
        id = PhoneId.album(number),
        title = tracks.first().album,
        subtitle = listOfNotNull(albumArtist(tracks).ifEmpty { null }, year(tracks)).joinToString(" • ").ifEmpty { count(tracks.size) },
        thumbnail = coverOf(tracks),
    )

    private fun coverOf(files: List<PhoneFile>): String = PhoneId.address(files.first().number)

    private fun count(songs: Int): String = if (songs == 1) "1 song" else "$songs songs"

    private fun year(tracks: List<PhoneFile>): String? = tracks.maxOf { it.year }.takeIf { it > 0 }?.toString()

    /** One name for the whole album: the one written for it, or the one all its songs share. */
    private fun albumArtist(tracks: List<PhoneFile>): String {
        tracks.firstOrNull { it.albumArtist.isNotEmpty() }?.let { return it.albumArtist }
        val names = tracks.map { it.artist }.distinct()
        if (names.size == 1) return names.first()
        val first = names.map { names(it).firstOrNull().orEmpty().lowercase() }.distinct()
        return if (first.size == 1 && first.first().isNotEmpty()) names(names.first()).first() else "Various artists"
    }

    /**
     * Files with no album in them are put together under their folder's name by the phone. That is
     * an album only if something says so: track numbers, an album artist, or one artist for all.
     */
    private fun isAlbum(tracks: List<PhoneFile>): Boolean {
        val album = tracks.first().album
        if (album.isEmpty()) return false
        val folder = tracks.first().folder.trimEnd('/').substringAfterLast('/')
        if (!album.equals(folder, ignoreCase = true)) return true
        if (tracks.any { it.track > 0 || it.albumArtist.isNotEmpty() }) return true
        return tracks.size > 1 && tracks.first().artist.isNotEmpty() && tracks.all { it.artist == tracks.first().artist }
    }

    /** "Marlowe Finch & the Lanterns" names "The Lanterns". */
    private fun written(name: String): String = if (name.startsWith("the ")) "The " + name.substring(4) else name

    private fun names(artist: String): List<String> =
        ArtistLookup.creditParts(artist).filter { it.second }.map { it.first.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }

    /** Sorts names the way a person would: accents and capitals don't count, "The" is skipped, names that begin with a sign or a number come last. */
    private class Order(names: Collection<String>) {
        private val place: Map<String, Int>

        init {
            val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
            val distinct = names.toSet().map { it to bare(it) }
            place = distinct
                .sortedWith(
                    Comparator<Pair<String, String>> { a, b -> rank(a.second).compareTo(rank(b.second)) }
                        .then { a, b -> collator.compare(a.second, b.second) }
                        .thenBy { it.first },
                )
                .withIndex()
                .associate { (index, name) -> name.first to index }
        }

        fun at(name: String): Int = place.getValue(name)

        private fun bare(name: String): String = name.trim().let { if (it.length > 4 && it.startsWith("the ", ignoreCase = true)) it.substring(4) else it }

        private fun rank(name: String): Int = if (name.firstOrNull()?.isLetter() == true) 0 else 1
    }

    companion object {
        val Empty = PhoneLibrary(emptyList())

        private val marks = Regex("\\p{Mn}+")

        /** Without accents and capitals, so that "beyonce" finds "Beyoncé". */
        internal fun plain(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD).replace(marks, "").lowercase().trim()
    }
}
