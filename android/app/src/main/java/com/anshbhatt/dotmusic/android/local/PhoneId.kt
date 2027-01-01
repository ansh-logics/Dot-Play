package com.anshbhatt.dotmusic.android.local

/**
 * What songs, albums and artists that are files on this phone go by in the rest of the app. The
 * number is the one the phone's own list of media gives a file. YouTube's ids have no colon, so
 * the two never meet.
 */
object PhoneId {
    /** The page with everything on it. */
    const val EVERYTHING = "phone-all:"

    private const val SONG = "phone:"
    private const val ALBUM = "phone-album:"
    private const val ARTIST = "phone-artist:"
    private const val FILES = "content://media/external/audio/media/"

    fun song(number: Long): String = SONG + number

    fun album(number: Long): String = ALBUM + number

    fun artist(name: String): String = ARTIST + name.trim()

    fun isSong(videoId: String?): Boolean = songNumber(videoId) != null

    fun songNumber(videoId: String?): Long? =
        videoId?.takeIf { it.startsWith(SONG) }?.substring(SONG.length)?.toLongOrNull()

    fun albumNumber(pageId: String?): Long? =
        pageId?.takeIf { it.startsWith(ALBUM) }?.substring(ALBUM.length)?.toLongOrNull()

    fun isAlbum(pageId: String?): Boolean = albumNumber(pageId) != null

    fun artistName(pageId: String?): String? = pageId?.takeIf { it.startsWith(ARTIST) }?.substring(ARTIST.length)

    fun isArtist(pageId: String?): Boolean = artistName(pageId) != null

    /** The file's address. It stands for the song and, since the cover is in the file, for the cover. */
    fun address(number: Long): String = FILES + number

    fun addressNumber(address: String?): Long? =
        address?.takeIf { it.startsWith(FILES) }?.substring(FILES.length)?.toLongOrNull()
}
