package com.anshbhatt.dotmusic.android.playback

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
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
        return CacheDataSource.Factory()
            .setCache(activeCache)
            .setUpstreamDataSourceFactory(upstream)
            .setCacheKeyFactory(keyFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    fun discard(uri: Uri) {
        val activeCache = cache ?: return
        val key = keyFactory.buildCacheKey(DataSpec(uri))
        runCatching { activeCache.removeResource(key) }
    }
}
