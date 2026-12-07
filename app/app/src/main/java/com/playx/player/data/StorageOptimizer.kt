package com.playx.player.data

import android.content.Context
import com.playx.player.jam.player.JamEncryptedCacheManager
import com.playx.player.jam.player.JamTranscoder
import com.playx.player.ui.components.ThumbnailCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class AppStorageStats(
    val thumbnailCacheBytes: Long = 0L,
    val updateCacheBytes: Long = 0L,
    val libraryIndexBytes: Long = 0L,
    val tempMediaBytes: Long = 0L,
    val totalReclaimableBytes: Long = 0L
)

/**
 * Background disk-cache hygiene and storage accounting for mobile devices.
 */
object StorageOptimizer {
    private const val STALE_APK_AGE_MS = 24L * 60L * 60L * 1000L

    suspend fun runStartupCleanup(context: Context) = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        JamEncryptedCacheManager.cleanupStaleCache(appContext)
        JamTranscoder.cleanupStaleFiles(appContext)
        pruneStaleUpdateApks(appContext)
        ThumbnailCache.pruneDiskCacheIfNeeded(appContext)
    }

    private fun pruneStaleUpdateApks(context: Context) {
        runCatching {
            val updatesDir = File(context.cacheDir, "updates")
            if (!updatesDir.exists()) return
            val now = System.currentTimeMillis()
            updatesDir.listFiles()?.forEach { file ->
                if (file.name.endsWith(".tmp") || (now - file.lastModified()) > STALE_APK_AGE_MS) {
                    file.delete()
                }
            }
        }
    }

    suspend fun inspectStorage(context: Context): AppStorageStats = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val cache = appContext.cacheDir
        val thumbBytes = dirSize(File(cache, ThumbnailCache.DISK_DIR_NAME))
        val updateBytes = dirSize(File(cache, "updates"))
        val indexBytes = File(cache, "library_cache_v1.json").takeIf { it.exists() }?.length() ?: 0L
        val tempBytes = dirSize(File(cache, JamEncryptedCacheManager.CACHE_DIR_NAME)) +
            dirSize(File(cache, JamTranscoder.TRANSCODE_DIR_NAME))
        val total = thumbBytes + updateBytes + indexBytes + tempBytes
        AppStorageStats(
            thumbnailCacheBytes = thumbBytes,
            updateCacheBytes = updateBytes,
            libraryIndexBytes = indexBytes,
            tempMediaBytes = tempBytes,
            totalReclaimableBytes = total
        )
    }

    suspend fun clearReclaimableCaches(context: Context): AppStorageStats = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        ThumbnailCache.clearAll(appContext)
        runCatching { File(appContext.cacheDir, "updates").deleteRecursively() }
        runCatching { File(appContext.cacheDir, "library_cache_v1.json").delete() }
        runCatching { File(appContext.cacheDir, "library_cache_v1.json.tmp").delete() }
        JamEncryptedCacheManager.cleanupStaleCache(appContext)
        JamTranscoder.cleanupStaleFiles(appContext)
        inspectStorage(appContext)
    }

    private fun dirSize(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        var sum = 0L
        val children = file.listFiles() ?: return 0L
        for (child in children) {
            sum += if (child.isDirectory) dirSize(child) else child.length()
        }
        return sum
    }
}
