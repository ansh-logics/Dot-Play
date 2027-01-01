package com.anshbhatt.dotmusic.android.local

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ContentDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.anshbhatt.dotmusic.android.data.innertube.StreamResolver
import java.io.FileNotFoundException

/**
 * Plays songs that are files on this phone straight from the file: no internet, and no second
 * copy in the cache. Everything else goes on to [others].
 */
@OptIn(UnstableApi::class)
class PhoneAudio private constructor(private val files: DataSource, private val others: DataSource) : DataSource {
    private var current: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        files.addTransferListener(transferListener)
        others.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val number = dataSpec.uri.takeIf { it.isHierarchical }?.let { PhoneId.songNumber(it.getQueryParameter("v")) }
        if (number == null) {
            current = others
            return others.open(dataSpec)
        }
        current = files
        return try {
            files.open(dataSpec.withUri(Uri.parse(PhoneId.address(number))))
        } catch (e: ContentDataSource.ContentDataSourceException) {
            // Trying again won't bring it back.
            if (e.cause is FileNotFoundException) throw StreamResolver.PermanentlyUnplayableException("This file is no longer on your phone.")
            throw e
        } catch (_: SecurityException) {
            throw StreamResolver.PermanentlyUnplayableException("dot(.)music may no longer read the music on this phone.")
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = checkNotNull(current).read(buffer, offset, length)

    override fun getUri(): Uri? = current?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders ?: emptyMap()

    override fun close() {
        try {
            current?.close()
        } finally {
            current = null
        }
    }

    class Factory(context: Context, private val others: DataSource.Factory) : DataSource.Factory {
        private val app = context.applicationContext

        override fun createDataSource(): DataSource = PhoneAudio(ContentDataSource(app), others.createDataSource())
    }
}
