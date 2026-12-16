package com.playx.player.jam.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.AesCipherDataSink
import androidx.media3.datasource.AesCipherDataSource
import androidx.media3.datasource.DataSink
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import java.security.SecureRandom

/**
 * Session-only encrypted Media3 `SimpleCache` (1 GB LRU) backed by `AesCipherDataSink` /
 * `AesCipherDataSource` using a random per-session key held strictly in memory.
 *
 * The cache directory is deleted when the Jam session ends and purged on startup if a previous
 * session crashed.
 */
@OptIn(UnstableApi::class)
class JamEncryptedCacheManager(context: Context) {
    companion object {
        const val CACHE_DIR_NAME = "jam_stream_cache"
        const val MAX_CACHE_BYTES: Long = 1024L * 1024L * 1024L // 1 GB LRU

        fun cacheDirectory(context: Context): File =
            File(context.applicationContext.cacheDir, CACHE_DIR_NAME)

        fun cleanupStaleCache(context: Context) {
            val dir = cacheDirectory(context)
            if (dir.exists()) {
                runCatching { dir.deleteRecursively() }
            }
        }
    }

    private val appContext = context.applicationContext
    private var simpleCache: SimpleCache? = null
    private var dbProvider: StandaloneDatabaseProvider? = null
    private var sessionKey: ByteArray? = null

    @Synchronized
    fun wrapWithEncryptedCache(upstreamFactory: DataSource.Factory): DataSource.Factory {
        releaseAndWipe()

        val dir = cacheDirectory(appContext).apply { mkdirs() }
        // Media3 SimpleCache/CachedContentIndex enforces a 16-byte (128-bit) AES secretKey.
        val key = ByteArray(16).also { SecureRandom().nextBytes(it) }
        sessionKey = key

        val db = StandaloneDatabaseProvider(appContext)
        dbProvider = db

        val cache = SimpleCache(
            dir,
            LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES),
            db,
            key,
            true,
            false
        )
        simpleCache = cache

        val cacheReadFactory = DataSource.Factory {
            AesCipherDataSource(key, FileDataSource())
        }
        val cacheWriteFactory = DataSink.Factory {
            AesCipherDataSink(
                key,
                CacheDataSink(cache, CacheDataSink.DEFAULT_FRAGMENT_SIZE),
                ByteArray(128 * 1024)
            )
        }

        return CacheDataSource.Factory()
            .setCache(cache)
            .setCacheReadDataSourceFactory(cacheReadFactory)
            .setCacheWriteDataSinkFactory(cacheWriteFactory)
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    @Synchronized
    fun releaseAndWipe() {
        runCatching { simpleCache?.release() }
        simpleCache = null
        runCatching { dbProvider?.close() }
        dbProvider = null
        sessionKey?.fill(0)
        sessionKey = null
        cleanupStaleCache(appContext)
    }
}
