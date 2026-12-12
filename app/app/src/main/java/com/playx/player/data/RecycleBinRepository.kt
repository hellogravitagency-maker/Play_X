package com.playx.player.data

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.playx.player.model.VideoItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class RecycleBinEntry(
    val id: String,
    val title: String,
    val fileName: String,
    val originalPath: String,
    val originalParent: String,
    val mimeType: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val deletedAtMs: Long,
    val batchLabel: String? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("fileName", fileName)
        put("originalPath", originalPath)
        put("originalParent", originalParent)
        put("mimeType", mimeType)
        put("sizeBytes", sizeBytes)
        put("durationMs", durationMs)
        put("deletedAtMs", deletedAtMs)
        if (!batchLabel.isNullOrBlank()) put("batchLabel", batchLabel)
    }

    companion object {
        fun fromJson(obj: JSONObject): RecycleBinEntry? {
            val id = obj.optString("id").trim()
            val fileName = obj.optString("fileName").trim()
            if (id.isEmpty() || fileName.isEmpty()) return null
            return RecycleBinEntry(
                id = id,
                title = obj.optString("title").ifBlank { fileName },
                fileName = fileName,
                originalPath = obj.optString("originalPath", ""),
                originalParent = obj.optString("originalParent", ""),
                mimeType = obj.optString("mimeType", "video/mp4"),
                sizeBytes = obj.optLong("sizeBytes", 0L).coerceAtLeast(0L),
                durationMs = obj.optLong("durationMs", 0L).coerceAtLeast(0L),
                deletedAtMs = obj.optLong("deletedAtMs", 0L).coerceAtLeast(0L),
                batchLabel = obj.optString("batchLabel").takeIf { it.isNotBlank() }
            )
        }
    }
}

data class MoveToRecycleBinResult(
    val entry: RecycleBinEntry,
    val sourceDeletedDirectly: Boolean
)

/**
 * App-managed Recycle Bin (`filesDir/gx_recycle_bin`) with `.nomedia` isolation,
 * one-tap Restore back to library/MediaStore, Delete Forever, and 30-day auto-purge.
 */
object RecycleBinRepository {

    fun binRoot(context: Context): File =
        ensureBinLayout(File(context.applicationContext.filesDir, "gx_recycle_bin"))

    fun ensureBinLayout(root: File): File {
        root.mkdirs()
        File(root, "media").mkdirs()
        val nomedia = File(root, ".nomedia")
        if (!nomedia.exists()) runCatching { nomedia.createNewFile() }
        val mediaNomedia = File(root, "media/.nomedia")
        if (!mediaNomedia.exists()) runCatching { mediaNomedia.createNewFile() }
        return root
    }

    fun storedMediaFile(root: File, entry: RecycleBinEntry): File =
        File(File(root, "media"), "${entry.id}_${entry.fileName}")

    private fun indexFile(root: File): File = File(root, "index.json")

    fun loadEntries(root: File): List<RecycleBinEntry> {
        val f = indexFile(root)
        if (!f.isFile) return emptyList()
        return runCatching {
            val arr = JSONArray(f.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    RecycleBinEntry.fromJson(obj)?.let(::add)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveEntries(root: File, entries: List<RecycleBinEntry>) {
        ensureBinLayout(root)
        val arr = JSONArray().apply {
            entries.forEach { put(it.toJson()) }
        }
        indexFile(root).writeText(arr.toString())
    }

    fun moveFileToBin(
        root: File,
        sourceFile: File,
        title: String = sourceFile.nameWithoutExtension,
        mimeType: String = "video/mp4",
        durationMs: Long = 0L,
        batchLabel: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): Result<RecycleBinEntry> = runCatching {
        require(sourceFile.isFile) { "Source file does not exist" }
        ensureBinLayout(root)
        val id = "rb_${nowMs}_${UUID.randomUUID().toString().take(8)}"
        val entry = RecycleBinEntry(
            id = id,
            title = title.ifBlank { sourceFile.nameWithoutExtension },
            fileName = sourceFile.name,
            originalPath = sourceFile.absolutePath,
            originalParent = sourceFile.parentFile?.absolutePath ?: "",
            mimeType = mimeType.ifBlank { "video/mp4" },
            sizeBytes = sourceFile.length().coerceAtLeast(0L),
            durationMs = durationMs.coerceAtLeast(0L),
            deletedAtMs = nowMs,
            batchLabel = batchLabel
        )
        val dst = storedMediaFile(root, entry)
        if (!sourceFile.renameTo(dst)) {
            sourceFile.inputStream().use { input ->
                dst.outputStream().use { output -> input.copyTo(output) }
            }
            if (!sourceFile.delete()) {
                dst.delete()
                error("Could not remove original file after copying to Recycle Bin")
            }
        }
        val next = listOf(entry) + loadEntries(root)
        saveEntries(root, next)
        entry
    }

    fun moveVideoToBin(
        context: Context,
        item: VideoItem,
        batchLabel: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): Result<MoveToRecycleBinResult> = runCatching {
        val root = binRoot(context)
        val uri = item.uri
        val fileName = item.displayName.ifBlank { "${item.title}.mp4" }
        val originalPath = if (uri.scheme == "file" && uri.path != null) {
            uri.path!!
        } else {
            val folder = item.folderPath.trimEnd('/')
            if (folder.isNotEmpty()) "$folder/$fileName" else fileName
        }

        // Fast path if file is directly accessible on disk.
        if (uri.scheme == "file" && uri.path != null) {
            val f = File(uri.path!!)
            if (f.isFile) {
                val entry = moveFileToBin(
                    root = root,
                    sourceFile = f,
                    title = item.title,
                    mimeType = item.mimeType,
                    durationMs = item.durationMs,
                    batchLabel = batchLabel,
                    nowMs = nowMs
                ).getOrThrow()
                return@runCatching MoveToRecycleBinResult(entry, sourceDeletedDirectly = true)
            }
        }

        // Content URI path: copy into Recycle Bin, then remove source if possible.
        ensureBinLayout(root)
        val id = "rb_${nowMs}_${UUID.randomUUID().toString().take(8)}"
        val entry = RecycleBinEntry(
            id = id,
            title = item.title.ifBlank { fileName.substringBeforeLast('.') },
            fileName = fileName,
            originalPath = originalPath,
            originalParent = item.folderPath,
            mimeType = item.mimeType.ifBlank { "video/mp4" },
            sizeBytes = item.sizeBytes.coerceAtLeast(0L),
            durationMs = item.durationMs.coerceAtLeast(0L),
            deletedAtMs = nowMs,
            batchLabel = batchLabel
        )
        val dst = storedMediaFile(root, entry)
        context.contentResolver.openInputStream(uri)?.use { input ->
            dst.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Unable to read media stream for Recycle Bin")

        val deletedDirectly = runCatching {
            if (originalPath.startsWith("/") && File(originalPath).isFile && File(originalPath).delete()) {
                true
            } else {
                context.contentResolver.delete(uri, null, null) > 0
            }
        }.getOrDefault(false)

        val next = listOf(entry) + loadEntries(root)
        saveEntries(root, next)
        MoveToRecycleBinResult(entry, sourceDeletedDirectly = deletedDirectly)
    }

    fun collisionSafeFile(target: File): File {
        if (!target.exists()) return target
        val parent = target.parentFile ?: File(".")
        val stem = target.nameWithoutExtension.ifBlank { "video" }
        val ext = target.extension
        for (i in 1..999) {
            val candidateName = if (ext.isEmpty()) "$stem (restored $i)" else "$stem (restored $i).$ext"
            val cand = File(parent, candidateName)
            if (!cand.exists()) return cand
        }
        return target
    }

    fun restoreToDirectory(root: File, entryId: String, fallbackDir: File? = null): Result<File> = runCatching {
        val entries = loadEntries(root).toMutableList()
        val idx = entries.indexOfFirst { it.id == entryId }
        require(idx >= 0) { "Recycle Bin entry not found" }
        val entry = entries.removeAt(idx)
        val stored = storedMediaFile(root, entry)
        require(stored.isFile) { "Trashed file is missing" }

        val targetBase = when {
            entry.originalPath.startsWith("/") -> File(entry.originalPath)
            fallbackDir != null -> File(fallbackDir, entry.fileName)
            else -> File(root, entry.fileName)
        }
        targetBase.parentFile?.mkdirs()
        val target = collisionSafeFile(targetBase)
        if (!stored.renameTo(target)) {
            stored.inputStream().use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            stored.delete()
        }
        saveEntries(root, entries)
        target
    }

    fun restoreEntry(context: Context, entryId: String): Result<String> = runCatching {
        val root = binRoot(context)
        val entries = loadEntries(root).toMutableList()
        val idx = entries.indexOfFirst { it.id == entryId }
        require(idx >= 0) { "Recycle Bin entry not found" }
        val entry = entries[idx]
        val stored = storedMediaFile(root, entry)
        require(stored.isFile) { "Trashed file is missing" }

        // First try restoring directly to original path if writable.
        if (entry.originalPath.startsWith("/")) {
            val orig = File(entry.originalPath)
            val directOk = runCatching {
                orig.parentFile?.mkdirs()
                val dst = collisionSafeFile(orig)
                stored.inputStream().use { input ->
                    dst.outputStream().use { output -> input.copyTo(output) }
                }
                stored.delete()
                MediaScannerConnection.scanFile(context, arrayOf(dst.absolutePath), arrayOf(entry.mimeType), null)
                dst.absolutePath
            }.getOrNull()
            if (directOk != null) {
                entries.removeAt(idx)
                saveEntries(root, entries)
                return@runCatching directOk
            }
        }

        // Scoped storage fallback via MediaStore into Movies/GX-Restored.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, entry.fileName)
                put(MediaStore.Video.Media.MIME_TYPE, entry.mimeType.ifBlank { "video/mp4" })
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/GX-Restored")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val inserted = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create MediaStore entry for restore")
            resolver.openOutputStream(inserted)?.use { out ->
                stored.inputStream().use { it.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(inserted, values, null, null)
            stored.delete()
            entries.removeAt(idx)
            saveEntries(root, entries)
            return@runCatching inserted.toString()
        }

        val moviesDir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
        val restored = restoreToDirectory(root, entryId, moviesDir).getOrThrow()
        MediaScannerConnection.scanFile(context, arrayOf(restored.absolutePath), arrayOf(entry.mimeType), null)
        restored.absolutePath
    }

    fun deleteForever(root: File, entryId: String) {
        val entries = loadEntries(root).toMutableList()
        val idx = entries.indexOfFirst { it.id == entryId }
        if (idx < 0) return
        val entry = entries.removeAt(idx)
        storedMediaFile(root, entry).delete()
        saveEntries(root, entries)
    }

    fun emptyBin(root: File): Int {
        val entries = loadEntries(root)
        entries.forEach { storedMediaFile(root, it).delete() }
        saveEntries(root, emptyList())
        return entries.size
    }

    fun purgeExpired(root: File, retentionDays: Int, nowMs: Long = System.currentTimeMillis()): Int {
        if (retentionDays <= 0) return 0
        val maxAgeMs = retentionDays.toLong() * 86_400_000L
        val entries = loadEntries(root)
        if (entries.isEmpty()) return 0
        val kept = mutableListOf<RecycleBinEntry>()
        var purged = 0
        for (entry in entries) {
            if (nowMs - entry.deletedAtMs >= maxAgeMs) {
                storedMediaFile(root, entry).delete()
                purged++
            } else {
                kept.add(entry)
            }
        }
        if (purged > 0) saveEntries(root, kept)
        return purged
    }

    fun totalSizeBytes(entries: List<RecycleBinEntry>): Long = entries.sumOf { it.sizeBytes }
}
