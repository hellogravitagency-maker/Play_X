package com.playx.player.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.playx.player.model.ExplorerSubfolder
import com.playx.player.model.SortOrder
import com.playx.player.model.StorageVolumeSummary
import com.playx.player.model.VideoFolder
import com.playx.player.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Queries local device videos via MediaStore and direct readable storage traversal,
 * groups folders like MX Player, and matches sidecar subtitle files automatically.
 */
class MediaRepository(
    private val context: Context,
    private val settingsRepository: SettingsRepository
) {
    private val subtitleExtensions = listOf("srt", "vtt", "ass", "ssa", "sub", "smi", "sami", "mpl", "txt")
    private val videoExtensions = setOf(
        "mp4", "mkv", "avi", "mov", "webm", "m4v", "3gp", "ts", "m2ts",
        "flv", "wmv", "mpg", "mpeg", "ogv", "rmvb", "divx", "f4v", "vob"
    )

    suspend fun loadLibrary(
        sortOrder: SortOrder = SortOrder.DATE,
        showHiddenFiles: Boolean = false,
        sortReversed: Boolean = false
    ): List<VideoItem> =
        withContext(Dispatchers.IO) {
            val items = mutableListOf<VideoItem>()
            val seenPaths = HashSet<String>()

            // Include offline showcase video generated in app filesDir
            val demo = DemoVideoGenerator.ensureDemoMediaExists(context)
            if (demo != null) {
                val (videoFile, srtFile) = demo
                seenPaths.add(canonicalKey(videoFile))
                val uri = Uri.fromFile(videoFile)
                items.add(
                    VideoItem(
                        id = -1L,
                        title = "PlayX Showcase (720p Demo)",
                        displayName = videoFile.name,
                        uri = uri,
                        folderName = "PlayX Samples",
                        folderPath = videoFile.parent ?: "",
                        durationMs = 15_000L,
                        sizeBytes = videoFile.length(),
                        width = 1280,
                        height = 720,
                        dateModifiedSec = videoFile.lastModified() / 1000L,
                        mimeType = "video/mp4",
                        subtitleUri = Uri.fromFile(srtFile),
                        resumePositionMs = settingsRepository.getResumePosition(uri.toString()),
                        isBuiltInSample = true
                    )
                )
            }

            // Query device MediaStore videos
            val projection = arrayOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.TITLE,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.WIDTH,
                MediaStore.Video.Media.HEIGHT,
                MediaStore.Video.Media.DATE_MODIFIED,
                MediaStore.Video.Media.MIME_TYPE,
                MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
                MediaStore.Video.Media.DATA
            )

            runCatching {
                context.contentResolver.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    null,
                    null,
                    "${MediaStore.Video.Media.DATE_MODIFIED} DESC"
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.TITLE)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                    val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                    val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                    val wCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                    val hCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
                    val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)
                    val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
                    val bucketCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                    val dataCol = cursor.getColumnIndex(MediaStore.Video.Media.DATA)

                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val contentUri = ContentUris.withAppendedId(
                            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                            id
                        )
                        val dataPath = if (dataCol >= 0) cursor.getString(dataCol) else null
                        val displayName = cursor.getString(nameCol) ?: "video.mp4"
                        if (!showHiddenFiles) {
                            val isDotFile = displayName.startsWith(".") ||
                                (dataPath?.split(File.separatorChar)?.any { it.startsWith(".") } == true)
                            if (isDotFile) continue
                        }
                        if (dataPath != null) {
                            seenPaths.add(canonicalKey(File(dataPath)))
                        }
                        val folderPath = dataPath?.let { File(it).parent } ?: ""
                        val folderName = cursor.getString(bucketCol) ?: "Videos"
                        val sidecarSub = dataPath?.let { findMatchingSubtitle(it) }

                        items.add(
                            VideoItem(
                                id = id,
                                title = cursor.getString(titleCol) ?: displayName,
                                displayName = displayName,
                                uri = contentUri,
                                folderName = folderName,
                                folderPath = folderPath,
                                durationMs = cursor.getLong(durCol).coerceAtLeast(0L),
                                sizeBytes = cursor.getLong(sizeCol).coerceAtLeast(0L),
                                width = cursor.getInt(wCol),
                                height = cursor.getInt(hCol),
                                dateModifiedSec = cursor.getLong(dateCol),
                                mimeType = cursor.getString(mimeCol) ?: "video/*",
                                subtitleUri = sidecarSub,
                                resumePositionMs = settingsRepository.getResumePosition(contentUri.toString())
                            )
                        )
                    }
                }
            }

            // Supplement MediaStore with direct filesystem traversal for unindexed folders & SD roots
            scanStorageRoots(showHiddenFiles, seenPaths, items)

            val folderCounts = if (sortOrder == SortOrder.COUNT) {
                items.groupingBy { it.folderPath.ifBlank { it.folderName } }.eachCount()
            } else {
                emptyMap()
            }
            val comparator = when (sortOrder) {
                SortOrder.TITLE -> Comparator<VideoItem> { a, b -> naturalCompare(a.title, b.title) }
                SortOrder.DATE -> Comparator { a, b -> b.dateModifiedSec.compareTo(a.dateModifiedSec) }
                SortOrder.DURATION -> Comparator { a, b -> b.durationMs.compareTo(a.durationMs) }
                SortOrder.SIZE -> Comparator { a, b -> b.sizeBytes.compareTo(a.sizeBytes) }
                SortOrder.TYPE -> Comparator { a, b ->
                    val extA = a.displayName.substringAfterLast('.', "").lowercase()
                    val extB = b.displayName.substringAfterLast('.', "").lowercase()
                    extA.compareTo(extB).takeIf { it != 0 } ?: naturalCompare(a.title, b.title)
                }
                SortOrder.RESOLUTION -> Comparator { a, b ->
                    val pxA = a.width.toLong() * a.height.toLong()
                    val pxB = b.width.toLong() * b.height.toLong()
                    pxB.compareTo(pxA).takeIf { it != 0 } ?: b.sizeBytes.compareTo(a.sizeBytes)
                }
                SortOrder.DRIVE_PATH -> Comparator { a, b ->
                    naturalCompare("${a.folderPath}/${a.displayName}", "${b.folderPath}/${b.displayName}")
                }
                SortOrder.COUNT -> Comparator { a, b ->
                    val ca = folderCounts[a.folderPath.ifBlank { a.folderName }] ?: 0
                    val cb = folderCounts[b.folderPath.ifBlank { b.folderName }] ?: 0
                    cb.compareTo(ca).takeIf { it != 0 } ?: naturalCompare(a.title, b.title)
                }
            }
            val effective = if (sortReversed) comparator.reversed() else comparator
            items.sortedWith(effective)
        }

    private fun scanStorageRoots(
        showHiddenFiles: Boolean,
        seenPaths: MutableSet<String>,
        out: MutableList<VideoItem>
    ) {
        val roots = linkedSetOf<File>()
        @Suppress("DEPRECATION")
        runCatching { Environment.getExternalStorageDirectory() }.getOrNull()?.let { roots.add(it) }
        runCatching { context.getExternalFilesDirs(null) }.getOrNull()?.forEach { extDir ->
            val path = extDir?.absolutePath ?: return@forEach
            val idx = path.indexOf("${File.separator}Android${File.separator}")
            if (idx > 0) roots.add(File(path.substring(0, idx)))
        }
        for (root in roots) {
            if (root.exists() && root.isDirectory && root.canRead()) {
                walkDirectory(root, depth = 6, showHiddenFiles = showHiddenFiles, seenPaths = seenPaths, out = out)
            }
        }
    }

    private fun walkDirectory(
        dir: File,
        depth: Int,
        showHiddenFiles: Boolean,
        seenPaths: MutableSet<String>,
        out: MutableList<VideoItem>
    ) {
        if (out.size >= 4000) return
        val children = dir.listFiles() ?: return
        if (!showHiddenFiles && children.any { it.name == ".nomedia" }) return
        for (child in children) {
            if (out.size >= 4000) return
            val name = child.name
            if (!showHiddenFiles && name.startsWith(".")) continue
            if (child.isDirectory) {
                val lower = name.lowercase()
                if (lower == "android" && dir.parentFile?.parentFile == null) continue
                if (depth > 0 && lower != "cache" && lower != "thumbnails") {
                    walkDirectory(child, depth - 1, showHiddenFiles, seenPaths, out)
                }
            } else if (child.isFile && child.extension.lowercase() in videoExtensions) {
                val key = canonicalKey(child)
                if (seenPaths.add(key)) {
                    val uri = Uri.fromFile(child)
                    val parent = child.parentFile
                    out.add(
                        VideoItem(
                            id = key.hashCode().toLong(),
                            title = child.nameWithoutExtension.ifBlank { name },
                            displayName = name,
                            uri = uri,
                            folderName = parent?.name?.ifBlank { "Storage" } ?: "Storage",
                            folderPath = parent?.absolutePath ?: "",
                            durationMs = 0L,
                            sizeBytes = child.length().coerceAtLeast(0L),
                            width = 0,
                            height = 0,
                            dateModifiedSec = child.lastModified() / 1000L,
                            mimeType = "video/*",
                            subtitleUri = findMatchingSubtitle(child.absolutePath),
                            resumePositionMs = settingsRepository.getResumePosition(uri.toString())
                        )
                    )
                }
            }
        }
    }

    private fun canonicalKey(file: File): String =
        runCatching { file.canonicalPath }.getOrElse { file.absolutePath }

    fun groupIntoFolders(
        videos: List<VideoItem>,
        sortOrder: SortOrder = SortOrder.DATE,
        sortReversed: Boolean = false,
        customFolders: Set<String> = emptySet()
    ): List<VideoFolder> {
        val grouped = LinkedHashMap<String, MutableList<VideoItem>>()
        videos.forEach { v ->
            val key = v.folderPath.ifBlank { v.folderName }
            grouped.getOrPut(key) { mutableListOf() }.add(v)
        }
        customFolders.forEach { raw ->
            val dir = File(raw)
            if (dir.exists() && dir.isDirectory) {
                grouped.putIfAbsent(dir.absolutePath, mutableListOf())
            }
        }
        val folders = grouped.map { (key, list) ->
            val first = list.firstOrNull()
            VideoFolder(
                name = first?.folderName ?: File(key).name.ifBlank { key },
                path = first?.folderPath ?: key,
                videos = list
            )
        }
        val comparator = when (sortOrder) {
            SortOrder.TITLE, SortOrder.TYPE -> Comparator<VideoFolder> { a, b -> naturalCompare(a.name, b.name) }
            SortOrder.DATE -> Comparator { a, b -> b.latestModifiedSec.compareTo(a.latestModifiedSec) }
            SortOrder.DURATION, SortOrder.COUNT -> Comparator { a, b ->
                b.videos.size.compareTo(a.videos.size).takeIf { it != 0 } ?: b.totalSizeBytes.compareTo(a.totalSizeBytes)
            }
            SortOrder.SIZE, SortOrder.RESOLUTION -> Comparator { a, b -> b.totalSizeBytes.compareTo(a.totalSizeBytes) }
            SortOrder.DRIVE_PATH -> Comparator { a, b -> naturalCompare(a.path, b.path) }
        }
        val effective = if (sortReversed) comparator.reversed() else comparator
        return folders.sortedWith(effective)
    }

    fun groupIntoVolumes(videos: List<VideoItem>): List<StorageVolumeSummary> {
        val nowSec = System.currentTimeMillis() / 1000L
        return videos.groupBy { storageVolumeRoot(it.folderPath) }
            .map { (root, list) ->
                val label = when {
                    root == "/storage/emulated/0" -> "Internal Storage"
                    root.startsWith("/storage/") -> "SD Card (${root.removePrefix("/storage/")})"
                    root.contains("/files") -> "App Library"
                    else -> root.ifBlank { "Device Storage" }
                }
                StorageVolumeSummary(
                    rootPath = root,
                    label = label,
                    folderCount = list.mapTo(HashSet()) { it.folderPath }.size,
                    videoCount = list.size,
                    totalSizeBytes = list.sumOf { it.sizeBytes },
                    hasNew = list.any { it.resumePositionMs <= 1000L && (nowSec - it.dateModifiedSec) in 0L..(7L * 86_400L) }
                )
            }
            .sortedBy { it.rootPath }
    }

    fun explorerChildren(
        videos: List<VideoItem>,
        dirPath: String,
        sortOrder: SortOrder,
        sortReversed: Boolean,
        customFolders: Set<String> = emptySet()
    ): Pair<List<ExplorerSubfolder>, List<VideoItem>> {
        val cleanDir = dirPath.trimEnd('/')
        val prefix = "$cleanDir/"
        val nowSec = System.currentTimeMillis() / 1000L
        val directVideos = mutableListOf<VideoItem>()
        val subGroups = LinkedHashMap<String, MutableList<VideoItem>>()

        for (v in videos) {
            val fPath = v.folderPath.trimEnd('/')
            if (fPath == cleanDir) {
                directVideos.add(v)
            } else if (fPath.startsWith(prefix)) {
                val rel = fPath.removePrefix(prefix)
                val childName = rel.substringBefore('/')
                if (childName.isNotEmpty()) {
                    val childPath = "$cleanDir/$childName"
                    subGroups.getOrPut(childPath) { mutableListOf() }.add(v)
                }
            }
        }
        for (cf in customFolders) {
            val fPath = cf.trimEnd('/')
            if (fPath.startsWith(prefix)) {
                val rel = fPath.removePrefix(prefix)
                val childName = rel.substringBefore('/')
                if (childName.isNotEmpty()) {
                    subGroups.putIfAbsent("$cleanDir/$childName", mutableListOf())
                }
            }
        }

        val subfolders = subGroups.map { (path, list) ->
            ExplorerSubfolder(
                path = path,
                name = path.substringAfterLast('/'),
                nestedFolderCount = list.mapTo(HashSet()) { it.folderPath }.size,
                videoCount = list.size,
                totalSizeBytes = list.sumOf { it.sizeBytes },
                latestModifiedSec = list.maxOfOrNull { it.dateModifiedSec } ?: 0L,
                hasNew = list.any { it.resumePositionMs <= 1000L && (nowSec - it.dateModifiedSec) in 0L..(7L * 86_400L) }
            )
        }

        val subComp = when (sortOrder) {
            SortOrder.TITLE, SortOrder.TYPE -> Comparator<ExplorerSubfolder> { a, b -> naturalCompare(a.name, b.name) }
            SortOrder.DATE -> Comparator { a, b -> b.latestModifiedSec.compareTo(a.latestModifiedSec) }
            SortOrder.SIZE, SortOrder.RESOLUTION -> Comparator { a, b -> b.totalSizeBytes.compareTo(a.totalSizeBytes) }
            SortOrder.DURATION, SortOrder.COUNT -> Comparator { a, b ->
                b.videoCount.compareTo(a.videoCount).takeIf { it != 0 } ?: b.totalSizeBytes.compareTo(a.totalSizeBytes)
            }
            SortOrder.DRIVE_PATH -> Comparator { a, b -> naturalCompare(a.path, b.path) }
        }
        val effective = if (sortReversed) subComp.reversed() else subComp
        return subfolders.sortedWith(effective) to directVideos
    }

    fun createLibraryFolder(parentPath: String?, folderName: String): Result<File> = runCatching {
        val cleanName = folderName.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
        require(cleanName.isNotEmpty()) { "Folder name cannot be empty" }
        val baseDir = when {
            !parentPath.isNullOrBlank() && File(parentPath).let { it.isDirectory && it.canWrite() } -> File(parentPath)
            else -> context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
        }
        val target = File(baseDir, cleanName)
        if (!target.exists()) {
            check(target.mkdirs()) { "Unable to create folder here" }
        }
        target
    }

    private fun storageVolumeRoot(folderPath: String): String {
        val clean = folderPath.trimEnd('/')
        if (clean.startsWith("/storage/emulated/0")) return "/storage/emulated/0"
        if (clean.startsWith("/storage/")) {
            val parts = clean.split('/').filter { it.isNotEmpty() }
            if (parts.size >= 2) return "/${parts[0]}/${parts[1]}"
        }
        return clean.ifBlank { "/storage/emulated/0" }
    }

    private fun findMatchingSubtitle(videoPath: String): Uri? {
        val videoFile = File(videoPath)
        val base = videoFile.nameWithoutExtension
        val parent = videoFile.parentFile ?: return null
        for (ext in subtitleExtensions) {
            val candidate = File(parent, "$base.$ext")
            if (candidate.exists() && candidate.canRead()) {
                return Uri.fromFile(candidate)
            }
        }
        return null
    }

    companion object {
        fun naturalCompare(a: String, b: String): Int {
            var i = 0
            var j = 0
            while (i < a.length && j < b.length) {
                val ca = a[i]
                val cb = b[j]
                if (ca.isDigit() && cb.isDigit()) {
                    var iEnd = i
                    while (iEnd < a.length && a[iEnd].isDigit()) iEnd++
                    var jEnd = j
                    while (jEnd < b.length && b[jEnd].isDigit()) jEnd++

                    val na = a.substring(i, iEnd).trimStart('0')
                    val nb = b.substring(j, jEnd).trimStart('0')
                    if (na.length != nb.length) return na.length.compareTo(nb.length)
                    val numCmp = na.compareTo(nb)
                    if (numCmp != 0) return numCmp
                    val rawLenCmp = (iEnd - i).compareTo(jEnd - j)
                    if (rawLenCmp != 0) return rawLenCmp
                    i = iEnd
                    j = jEnd
                } else {
                    val la = ca.lowercaseChar()
                    val lb = cb.lowercaseChar()
                    if (la != lb) return la.compareTo(lb)
                    i++
                    j++
                }
            }
            return (a.length - i).compareTo(b.length - j)
        }
    }
}
