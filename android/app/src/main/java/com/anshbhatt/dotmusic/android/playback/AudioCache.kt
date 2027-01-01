package com.anshbhatt.dotmusic.android.playback

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/**
 * On-disk audio cache keyed by videoId (outside ResolvingDataSource so cache hits never
 * re-resolve expiring googlevideo URLs).
 */
@UnstableApi
object AudioCache {

    private const val CACHE_DIR_NAME = "audio_cache"
    private const val MAX_CACHE_BYTES = 256L * 1024 * 1024

    @Volatile
    private var cache: SimpleCache? = null

    private val keyFactory = CacheKeyFactory { spec ->
        spec.uri.getQueryParameter("v") ?: spec.key ?: spec.uri.toString()
    }

    fun init(context: Context) {
        if (cache != null) return
        synchronized(this) {
            if (cache != null) return
            val dir = File(context.noBackupFilesDir, CACHE_DIR_NAME)
            val databaseProvider = StandaloneDatabaseProvider(context.applicationContext)
            cache = SimpleCache(dir, LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES), databaseProvider)
        }
    }

    fun playbackFactory(upstream: DataSource.Factory): DataSource.Factory {
        val activeCache = cache ?: return upstream
        val cached = CacheDataSource.Factory()
            .setCache(activeCache)
            .setUpstreamDataSourceFactory(upstream)
            .setCacheKeyFactory(keyFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        return DataSource.Factory {
            BypassLocalDataSource(
                cached.createDataSource(),
                upstream.createDataSource(),
            )
        }
    }

    fun discard(uri: Uri) {
        // Music files on the phone play straight from where they are; the streaming cache never holds them.
        if (uri.scheme == "file" || uri.scheme == "content") return
        val activeCache = cache ?: return
        val key = keyFactory.buildCacheKey(DataSpec(uri))
        runCatching { activeCache.removeResource(key) }
    }

    /** Sends local files straight to the upstream data source and streams through the cache. */
    private class BypassLocalDataSource(
        private val cached: DataSource,
        private val direct: DataSource,
    ) : DataSource {
        private var active: DataSource? = null

        override fun addTransferListener(transferListener: TransferListener) {
            cached.addTransferListener(transferListener)
            direct.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val chosen = if (dataSpec.uri.scheme == "file" || dataSpec.uri.scheme == "content") direct else cached
            active = chosen
            return chosen.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            active?.read(buffer, offset, length) ?: -1

        override fun getUri(): Uri? = active?.uri

        override fun close() {
            try {
                active?.close()
            } finally {
                active = null
            }
        }
    }
}
