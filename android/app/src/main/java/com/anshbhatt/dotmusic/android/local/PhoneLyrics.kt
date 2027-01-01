package com.anshbhatt.dotmusic.android.local

import android.net.Uri
import com.anshbhatt.dotmusic.android.data.lyrics.LyricsPayload
import java.io.FileInputStream

/** The words that are written in the file of a song on this phone. */
internal object PhoneLyrics {
    fun of(videoId: String?): LyricsPayload? {
        val number = PhoneId.songNumber(videoId) ?: return null
        val context = PhoneStore.app ?: return null
        val words = runCatching {
            context.contentResolver.openFileDescriptor(Uri.parse(PhoneId.address(number)), "r")?.use { file ->
                FileInputStream(file.fileDescriptor).channel.use(FileLyrics::read)
            }
        }.getOrNull() ?: return null
        return LyricsPayload(source = "your file", syncedLyrics = words.timed, plainLyrics = words.plain)
    }
}
