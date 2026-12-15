package com.playx.player.data

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.File

data class StatusMediaItem(
    val id: String,
    val name: String,
    val uri: Uri,
    val sourceLabel: String,
    val isVideo: Boolean,
    val sizeBytes: Long,
    val modifiedMs: Long,
    val alreadySaved: Boolean = false
)

data class HiddenMediaItem(
    val path: String,
    val name: String,
    val folderPath: String,
    val reason: String,
    val sizeBytes: Long,
    val modifiedMs: Long
)

data class HiddenAndStatusSnapshot(
    val statuses: List<StatusMediaItem> = emptyList(),
    val hiddenVideos: List<HiddenMediaItem> = emptyList(),
    val needsStatusSafGrant: Boolean = false
)

object StatusSaverRepository {

    private val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "mov", "avi", "m4v", "3gp", "ts")
    private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "gif")

    private fun isVideoName(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() in VIDEO_EXTS

    private fun isImageName(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() in IMAGE_EXTS

    fun defaultCandidateStatusDirs(storageRoot: File = Environment.getExternalStorageDirectory()): List<Pair<String, File>> {
        val rels = listOf(
            "WhatsApp" to "WhatsApp/Media/.Statuses",
            "WhatsApp" to "Android/media/com.whatsapp/WhatsApp/Media/.Statuses",
            "WhatsApp Business" to "WhatsApp Business/Media/.Statuses",
            "WhatsApp Business" to "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Statuses",
            "Local Statuses" to "Movies/.Statuses",
            "Local Statuses" to "Download/.Statuses"
        )
        return rels.map { (label, rel) -> label to File(storageRoot, rel) }
    }

    fun scanAll(
        context: Context,
        persistedTreeUris: Set<String> = emptySet(),
        storageRoot: File = Environment.getExternalStorageDirectory()
    ): HiddenAndStatusSnapshot {
        val savedNames = collectSavedStatusNames(context)
        val statuses = mutableListOf<StatusMediaItem>()
        val seenIds = hashSetOf<String>()

        // 1. Direct filesystem `.Statuses`
        defaultCandidateStatusDirs(storageRoot).forEach { (label, dir) ->
            if (dir.isDirectory && dir.canRead()) {
                dir.listFiles()?.forEach { file ->
                    if (!file.isFile) return@forEach
                    val isVid = isVideoName(file.name)
                    val isImg = !isVid && isImageName(file.name)
                    if (!isVid && !isImg) return@forEach
                    val id = file.absolutePath
                    if (!seenIds.add(id)) return@forEach
                    statuses += StatusMediaItem(
                        id = id,
                        name = file.name,
                        uri = Uri.fromFile(file),
                        sourceLabel = label,
                        isVideo = isVid,
                        sizeBytes = file.length(),
                        modifiedMs = file.lastModified(),
                        alreadySaved = file.name in savedNames
                    )
                }
            }
        }

        // 2. SAF persisted status trees (Android 11+ scoped Android/media access)
        persistedTreeUris.forEach { uriStr ->
            runCatching {
                val treeUri = Uri.parse(uriStr)
                val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
                val label = treeDocId.substringAfterLast('/').ifBlank { "Status Folder" }
                val projection = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                )
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    while (cursor.moveToNext()) {
                        val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                        val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: "" else ""
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx) ?: continue else continue
                        val isVid = isVideoName(name)
                        val isImg = !isVid && isImageName(name)
                        if (!isVid && !isImg) continue
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        val id = docUri.toString()
                        if (!seenIds.add(id)) continue
                        statuses += StatusMediaItem(
                            id = id,
                            name = name,
                            uri = docUri,
                            sourceLabel = label,
                            isVideo = isVid,
                            sizeBytes = if (sizeIdx >= 0) cursor.getLong(sizeIdx).coerceAtLeast(0L) else 0L,
                            modifiedMs = if (modIdx >= 0) cursor.getLong(modIdx).coerceAtLeast(0L) else 0L,
                            alreadySaved = name in savedNames
                        )
                    }
                }
            }
        }

        val hidden = scanHiddenVideos(storageRoot)
        val needsGrant = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            persistedTreeUris.isEmpty() &&
            statuses.isEmpty()

        return HiddenAndStatusSnapshot(
            statuses = statuses.sortedByDescending { it.modifiedMs },
            hiddenVideos = hidden,
            needsStatusSafGrant = needsGrant
        )
    }

    fun scanHiddenVideos(root: File, maxDepth: Int = 5): List<HiddenMediaItem> {
        val out = mutableListOf<HiddenMediaItem>()
        val seen = hashSetOf<String>()
        if (root.isDirectory) {
            walkHidden(root, 0, maxDepth, false, null, seen, out)
        }
        return out.sortedByDescending { it.modifiedMs }
    }

    private fun walkHidden(
        dir: File,
        depth: Int,
        maxDepth: Int,
        parentHidden: Boolean,
        parentReason: String?,
        seen: HashSet<String>,
        out: MutableList<HiddenMediaItem>
    ) {
        if (depth > maxDepth || out.size >= 400) return
        val canon = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
        if (!seen.add(canon)) return
        val dirName = dir.name
        if (dirName == "Android" && depth == 1) return

        val children = dir.listFiles() ?: return
        val hasNomedia = children.any { it.name == ".nomedia" }
        val isDotDir = dirName.startsWith('.') && dirName != "." && dirName != ".."
        val reason = when {
            dirName.equals(".Statuses", ignoreCase = true) -> ".Statuses folder"
            hasNomedia -> ".nomedia folder"
            isDotDir -> "Dot-folder"
            else -> parentReason
        }
        val inHiddenCtx = parentHidden || reason != null

        for (child in children) {
            if (out.size >= 400) break
            if (child.isDirectory) {
                walkHidden(child, depth + 1, maxDepth, inHiddenCtx, reason, seen, out)
            } else if (child.isFile && isVideoName(child.name)) {
                val fileHidden = child.name.startsWith('.') || child.isHidden
                if (inHiddenCtx || fileHidden) {
                    out += HiddenMediaItem(
                        path = child.absolutePath,
                        name = child.nameWithoutExtension.ifBlank { child.name },
                        folderPath = dir.absolutePath,
                        reason = reason ?: "Hidden file",
                        sizeBytes = child.length(),
                        modifiedMs = child.lastModified()
                    )
                }
            }
        }
    }

    fun saveStatusItem(context: Context, item: StatusMediaItem): Result<String> = runCatching {
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (item.isVideo) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val relDir = if (item.isVideo) {
                "${Environment.DIRECTORY_MOVIES}/GX-Statuses"
            } else {
                "${Environment.DIRECTORY_PICTURES}/GX-Statuses"
            }
            val mime = mimeTypeForStatus(item.name, item.isVideo)
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, item.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val dstUri = resolver.insert(collection, values) ?: error("Could not allocate MediaStore item")
            resolver.openInputStream(item.uri)?.use { input ->
                resolver.openOutputStream(dstUri)?.use { output -> input.copyTo(output) }
            } ?: error("Cannot read status stream")
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(dstUri, values, null, null)
            return@runCatching dstUri.toString()
        }

        val dir = File(
            Environment.getExternalStoragePublicDirectory(
                if (item.isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
            ),
            "GX-Statuses"
        )
        dir.mkdirs()
        val dst = File(dir, item.name)
        resolver.openInputStream(item.uri)?.use { input ->
            dst.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Cannot read status stream")
        MediaScannerConnection.scanFile(context, arrayOf(dst.absolutePath), null, null)
        dst.absolutePath
    }

    fun saveStatusToDirectory(sourceFile: File, targetDir: File): Result<File> = runCatching {
        require(sourceFile.isFile) { "Status file missing" }
        targetDir.mkdirs()
        val dst = RecycleBinRepository.collisionSafeFile(File(targetDir, sourceFile.name))
        sourceFile.copyTo(dst, overwrite = false)
        dst
    }

    fun unhideFolder(folderPath: String): Boolean {
        val dir = File(folderPath)
        val nomedia = File(dir, ".nomedia")
        return nomedia.exists() && nomedia.delete()
    }

    fun buildWhatsAppStatusesInitialUri(): Uri {
        val docId = "primary:Android/media/com.whatsapp/WhatsApp/Media/.Statuses"
        return DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", docId)
    }

    private fun mimeTypeForStatus(name: String, isVideo: Boolean): String {
        return when (name.substringAfterLast('.', "").lowercase()) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "jpg", "jpeg" -> "image/jpeg"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            "3gp" -> "video/3gpp"
            "ts" -> "video/mp2t"
            "avi" -> "video/x-msvideo"
            "m4v", "mp4" -> "video/mp4"
            else -> if (isVideo) "video/mp4" else "image/jpeg"
        }
    }

    private fun collectSavedStatusNames(context: Context): Set<String> {
        val names = hashSetOf<String>()
        runCatching {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "GX-Statuses")
            dir.listFiles()?.forEach { names += it.name }
        }
        runCatching {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "GX-Statuses")
            dir.listFiles()?.forEach { names += it.name }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val projection = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME)
            val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
            val args = arrayOf("%GX-Statuses%")
            for (uri in listOf(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            )) {
                runCatching {
                    context.contentResolver.query(uri, projection, selection, args, null)?.use { cursor ->
                        val idx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                        while (cursor.moveToNext()) {
                            if (idx >= 0) {
                                cursor.getString(idx)?.let { names += it }
                            }
                        }
                    }
                }
            }
        }
        return names
    }
}
