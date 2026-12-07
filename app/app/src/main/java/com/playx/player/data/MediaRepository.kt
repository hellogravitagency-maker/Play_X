package com.playx.player.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.JsonReader
import android.util.JsonWriter
import com.playx.player.model.ExplorerSubfolder
import com.playx.player.model.SortOrder
import com.playx.player.model.StorageVolumeSummary
import com.playx.player.model.VideoFolder
import com.playx.player.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter

/**
 * Queries local device videos via MediaStore and direct readable storage traversal,
 * groups folders like MX Player, and matches sidecar subtitle files automatically.
 */
class MediaRepository(
    private val context: Context,
    private val settingsRepository: SettingsRepository
) {
    private val subtitleExtensions = listOf("srt", "vtt", "ass", "ssa", "sub", "smi", "sami", "mpl", "txt")
    private val subtitleExtensionSet = subtitleExtensions.toHashSet()
    private val videoExtensions = setOf(
        "mp4", "mkv", "avi", "mov", "webm", "m4v", "3gp", "ts", "m2ts",
        "flv", "wmv", "mpg", "mpeg", "ogv", "rmvb", "divx", "f4v", "vob"
    )
    private val snapshotFile: File
        get() = File(context.cacheDir, "library_cache_v1.json")
    @Volatile
    private var lastSnapshotSignature: Long = 0L

    suspend fun loadCachedSnapshot(
        sortOrder: SortOrder = SortOrder.DATE,
        sortReversed: Boolean = false
    ): List<VideoItem> = withContext(Dispatchers.IO) {
        val file = snapshotFile
        if (!file.exists() || file.length() <= 2L) return@withContext emptyList()
        val resumeMap = settingsRepository.getAllResumePositions()
        val parsed = runCatching {
            val out = ArrayList<VideoItem>(128)
            JsonReader(BufferedReader(InputStreamReader(FileInputStream(file), Charsets.UTF_8), 16 * 1024)).use { reader ->
                reader.beginArray()
                while (reader.hasNext()) {
                    var id = 0L
                    var title = ""
                    var displayName = ""
                    var uriStr = ""
                    var folderName = ""
                    var folderPath = ""
                    var durationMs = 0L
                    var sizeBytes = 0L
                    var width = 0
                    var height = 0
                    var dateModifiedSec = 0L
                    var mimeType = "video/mp4"
                    var subStr = ""
                    var isSample = false
                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "id" -> id = reader.nextLong()
                            "t" -> title = reader.nextString()
                            "dn" -> displayName = reader.nextString()
                            "u" -> uriStr = reader.nextString()
                            "fn" -> folderName = reader.nextString()
                            "fp" -> folderPath = reader.nextString()
                            "dur" -> durationMs = reader.nextLong()
                            "sz" -> sizeBytes = reader.nextLong()
                            "w" -> width = reader.nextInt()
                            "h" -> height = reader.nextInt()
                            "dm" -> dateModifiedSec = reader.nextLong()
                            "mt" -> mimeType = reader.nextString()
                            "sub" -> subStr = reader.nextString()
                            "smp" -> isSample = reader.nextBoolean()
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                    if (uriStr.isNotEmpty()) {
                        out.add(
                            VideoItem(
                                id = id,
                                title = title,
                                displayName = displayName,
                                uri = Uri.parse(uriStr),
                                folderName = folderName,
                                folderPath = folderPath,
                                durationMs = durationMs,
                                sizeBytes = sizeBytes,
                                width = width,
                                height = height,
                                dateModifiedSec = dateModifiedSec,
                                mimeType = mimeType,
                                subtitleUri = if (subStr.isNotEmpty()) Uri.parse(subStr) else null,
                                resumePositionMs = resumeMap[uriStr] ?: 0L,
                                isBuiltInSample = isSample
                            )
                        )
                    }
                }
                reader.endArray()
            }
            out
        }.getOrDefault(emptyList())
        if (parsed.isEmpty()) emptyList() else sortVideos(parsed, sortOrder, sortReversed)
    }

    suspend fun loadLibraryFast(
        sortOrder: SortOrder = SortOrder.DATE,
        showHiddenFiles: Boolean = false,
        sortReversed: Boolean = false
    ): List<VideoItem> = withContext(Dispatchers.IO) {
        val items = ArrayList<VideoItem>(64)
        val seenPaths = HashSet<String>(128)
        val resumeMap = settingsRepository.getAllResumePositions()
        val subtitleCache = HashMap<String, Map<String, Uri>>()

        val demo = DemoVideoGenerator.getExistingDemoMedia(context)
        if (demo != null) {
            addDemoItem(demo, seenPaths, resumeMap, items)
        }

        queryMediaStore(showHiddenFiles, seenPaths, resumeMap, subtitleCache, items)
        val sorted = sortVideos(items, sortOrder, sortReversed)
        saveSnapshotAsyncSafe(sorted)
        sorted
    }

    suspend fun loadLibrarySupplement(
        existingItems: List<VideoItem>,
        sortOrder: SortOrder = SortOrder.DATE,
        showHiddenFiles: Boolean = false,
        sortReversed: Boolean = false
    ): List<VideoItem>? = withContext(Dispatchers.IO) {
        val merged = ArrayList<VideoItem>(existingItems.size + 16)
        merged.addAll(existingItems)
        val seenPaths = HashSet<String>(existingItems.size * 2 + 16)
        for (v in existingItems) {
            if (v.folderPath.isNotEmpty() && v.displayName.isNotEmpty()) {
                seenPaths.add("${v.folderPath.trimEnd('/')}/${v.displayName}")
            }
        }
        val resumeMap = settingsRepository.getAllResumePositions()
        var changed = false

        if (existingItems.none { it.isBuiltInSample }) {
            val demo = DemoVideoGenerator.ensureDemoMediaExists(context)
            if (demo != null && addDemoItem(demo, seenPaths, resumeMap, merged)) {
                changed = true
            }
        }

        val beforeScan = merged.size
        scanStorageRoots(showHiddenFiles, seenPaths, resumeMap, merged)
        if (merged.size != beforeScan) {
            changed = true
        }

        if (!changed) return@withContext null
        val sorted = sortVideos(merged, sortOrder, sortReversed)
        saveSnapshotAsyncSafe(sorted)
        sorted
    }

    suspend fun loadLibrary(
        sortOrder: SortOrder = SortOrder.DATE,
        showHiddenFiles: Boolean = false,
        sortReversed: Boolean = false
    ): List<VideoItem> =
        withContext(Dispatchers.IO) {
            val fast = loadLibraryFast(sortOrder, showHiddenFiles, sortReversed)
            loadLibrarySupplement(fast, sortOrder, showHiddenFiles, sortReversed) ?: fast
        }

    private fun addDemoItem(
        demo: Pair<File, File>,
        seenPaths: MutableSet<String>,
        resumeMap: Map<String, Long>,
        out: MutableList<VideoItem>
    ): Boolean {
        val (videoFile, srtFile) = demo
        val key = normalizePath(videoFile)
        if (!seenPaths.add(key)) return false
        val uri = Uri.fromFile(videoFile)
        val uriStr = uri.toString()
        out.add(
            VideoItem(
                id = -1L,
                title = "GX Player Showcase (720p Demo)",
                displayName = videoFile.name,
                uri = uri,
                folderName = "GX Player Samples",
                folderPath = videoFile.parent ?: "",
                durationMs = 15_000L,
                sizeBytes = videoFile.length(),
                width = 1280,
                height = 720,
                dateModifiedSec = videoFile.lastModified() / 1000L,
                mimeType = "video/mp4",
                subtitleUri = Uri.fromFile(srtFile),
                resumePositionMs = resumeMap[uriStr] ?: 0L,
                isBuiltInSample = true
            )
        )
        return true
    }

    private fun queryMediaStore(
        showHiddenFiles: Boolean,
        seenPaths: MutableSet<String>,
        resumeMap: Map<String, Long>,
        subtitleCache: MutableMap<String, Map<String, Uri>>,
        items: MutableList<VideoItem>
    ) {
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
                        val isDotFile = displayName.startsWith(".") || hasDotSegment(dataPath)
                        if (isDotFile) continue
                    }
                    val folderPath: String
                    val sidecarSub: Uri?
                    if (dataPath != null) {
                        val lastSep = dataPath.lastIndexOf(File.separatorChar)
                        folderPath = if (lastSep > 0) dataPath.substring(0, lastSep) else ""
                        seenPaths.add(dataPath.trimEnd('/'))
                        sidecarSub = findMatchingSubtitleCached(folderPath, displayName, subtitleCache)
                    } else {
                        folderPath = ""
                        sidecarSub = null
                    }
                    val folderName = cursor.getString(bucketCol) ?: "Videos"
                    val uriStr = contentUri.toString()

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
                            resumePositionMs = resumeMap[uriStr] ?: 0L
                        )
                    )
                }
            }
        }
    }

    private fun hasDotSegment(path: String?): Boolean {
        if (path == null) return false
        var start = 0
        val len = path.length
        while (start < len) {
            val sep = path.indexOf(File.separatorChar, start)
            val end = if (sep < 0) len else sep
            if (end > start && path[start] == '.') return true
            start = end + 1
        }
        return false
    }

    fun sortVideos(
        items: List<VideoItem>,
        sortOrder: SortOrder,
        sortReversed: Boolean
    ): List<VideoItem> {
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
        return items.sortedWith(effective)
    }

    private fun computeSnapshotSignature(items: List<VideoItem>, cap: Int): Long {
        var sig = cap.toLong() * 31L
        for (i in 0 until cap) {
            val v = items[i]
            sig = sig * 31L + v.id
            sig = sig * 31L + v.dateModifiedSec
            sig = sig * 31L + v.sizeBytes
            sig = sig * 31L + (v.subtitleUri?.hashCode()?.toLong() ?: 0L)
        }
        return sig
    }

    private fun saveSnapshotAsyncSafe(items: List<VideoItem>) {
        runCatching {
            val cap = items.size.coerceAtMost(2000)
            val sig = computeSnapshotSignature(items, cap)
            if (sig == lastSnapshotSignature && snapshotFile.exists()) return
            val tmp = File(context.cacheDir, "library_cache_v1.json.tmp")
            JsonWriter(BufferedWriter(OutputStreamWriter(FileOutputStream(tmp), Charsets.UTF_8), 16 * 1024)).use { writer ->
                writer.beginArray()
                for (i in 0 until cap) {
                    val v = items[i]
                    writer.beginObject()
                    writer.name("id").value(v.id)
                    writer.name("t").value(v.title)
                    writer.name("dn").value(v.displayName)
                    writer.name("u").value(v.uri.toString())
                    writer.name("fn").value(v.folderName)
                    writer.name("fp").value(v.folderPath)
                    writer.name("dur").value(v.durationMs)
                    writer.name("sz").value(v.sizeBytes)
                    writer.name("w").value(v.width)
                    writer.name("h").value(v.height)
                    writer.name("dm").value(v.dateModifiedSec)
                    writer.name("mt").value(v.mimeType)
                    if (v.subtitleUri != null) writer.name("sub").value(v.subtitleUri.toString())
                    if (v.isBuiltInSample) writer.name("smp").value(true)
                    writer.endObject()
                }
                writer.endArray()
            }
            if (!tmp.renameTo(snapshotFile)) {
                tmp.copyTo(snapshotFile, overwrite = true)
                tmp.delete()
            }
            lastSnapshotSignature = sig
        }
    }

    private fun scanStorageRoots(
        showHiddenFiles: Boolean,
        seenPaths: MutableSet<String>,
        resumeMap: Map<String, Long>,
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
                walkDirectory(root, depth = 6, showHiddenFiles = showHiddenFiles, seenPaths = seenPaths, resumeMap = resumeMap, out = out)
            }
        }
    }

    private fun walkDirectory(
        dir: File,
        depth: Int,
        showHiddenFiles: Boolean,
        seenPaths: MutableSet<String>,
        resumeMap: Map<String, Long>,
        out: MutableList<VideoItem>
    ) {
        if (out.size >= 4000) return
        val children = dir.listFiles() ?: return
        if (!showHiddenFiles && children.any { it.name == ".nomedia" }) return

        var subMap: Map<String, Uri>? = null
        val dirPath = dir.absolutePath
        val dirName = dir.name.ifBlank { "Storage" }

        for (child in children) {
            if (out.size >= 4000) return
            val name = child.name
            if (!showHiddenFiles && name.startsWith(".")) continue
            if (child.isDirectory) {
                val lower = name.lowercase()
                if (lower == "android" && dir.parentFile?.parentFile == null) continue
                if (depth > 0 && lower != "cache" && lower != "thumbnails" && lower != "lost+found") {
                    walkDirectory(child, depth - 1, showHiddenFiles, seenPaths, resumeMap, out)
                }
            } else {
                val dotIdx = name.lastIndexOf('.')
                if (dotIdx <= 0 || dotIdx == name.length - 1) continue
                val ext = name.substring(dotIdx + 1).lowercase()
                if (ext !in videoExtensions || !child.isFile) continue
                val key = normalizePath(child)
                if (seenPaths.add(key)) {
                    if (subMap == null) {
                        subMap = buildSubtitleMap(children)
                    }
                    val uri = Uri.fromFile(child)
                    val base = name.substring(0, dotIdx)
                    out.add(
                        VideoItem(
                            id = key.hashCode().toLong(),
                            title = base.ifBlank { name },
                            displayName = name,
                            uri = uri,
                            folderName = dirName,
                            folderPath = dirPath,
                            durationMs = 0L,
                            sizeBytes = child.length().coerceAtLeast(0L),
                            width = 0,
                            height = 0,
                            dateModifiedSec = child.lastModified() / 1000L,
                            mimeType = "video/*",
                            subtitleUri = subMap[base],
                            resumePositionMs = resumeMap[uri.toString()] ?: 0L
                        )
                    )
                }
            }
        }
    }

    private fun normalizePath(file: File): String = file.absolutePath.trimEnd('/')

    suspend fun filterExistingCustomFolders(rawFolders: Set<String>): Set<String> = withContext(Dispatchers.IO) {
        if (rawFolders.isEmpty()) return@withContext emptySet()
        rawFolders.mapNotNull { raw ->
            val dir = File(raw)
            if (dir.exists() && dir.isDirectory) dir.absolutePath else null
        }.toSet()
    }

    fun groupIntoFolders(
        videos: List<VideoItem>,
        sortOrder: SortOrder = SortOrder.DATE,
        sortReversed: Boolean = false,
        customFolders: Set<String> = emptySet(),
        verifyCustomFolders: Boolean = true
    ): List<VideoFolder> {
        val grouped = LinkedHashMap<String, MutableList<VideoItem>>()
        videos.forEach { v ->
            val key = v.folderPath.ifBlank { v.folderName }
            grouped.getOrPut(key) { mutableListOf() }.add(v)
        }
        customFolders.forEach { raw ->
            if (!verifyCustomFolders) {
                grouped.putIfAbsent(raw, mutableListOf())
            } else {
                val dir = File(raw)
                if (dir.exists() && dir.isDirectory) {
                    grouped.putIfAbsent(dir.absolutePath, mutableListOf())
                }
            }
        }
        val nowSec = System.currentTimeMillis() / 1000L
        val folders = grouped.map { (key, list) ->
            val first = list.firstOrNull()
            var totalDur = 0L
            var totalSize = 0L
            var latestMod = 0L
            var hasNew = false
            for (v in list) {
                totalDur += v.durationMs
                totalSize += v.sizeBytes
                if (v.dateModifiedSec > latestMod) latestMod = v.dateModifiedSec
                if (!hasNew && v.resumePositionMs <= 1000L && (nowSec - v.dateModifiedSec) in 0L..(7L * 86_400L)) {
                    hasNew = true
                }
            }
            VideoFolder(
                name = first?.folderName ?: File(key).name.ifBlank { key },
                path = first?.folderPath ?: key,
                videos = list,
                totalDurationMs = totalDur,
                totalSizeBytes = totalSize,
                latestModifiedSec = latestMod,
                hasNew = hasNew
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

    private fun findMatchingSubtitleCached(
        folderPath: String,
        videoDisplayName: String,
        cache: MutableMap<String, Map<String, Uri>>
    ): Uri? {
        if (folderPath.isEmpty()) return null
        val subMap = cache.getOrPut(folderPath) {
            val dir = File(folderPath)
            val children = dir.listFiles() ?: return@getOrPut emptyMap()
            buildSubtitleMap(children)
        }
        if (subMap.isEmpty()) return null
        val dotIdx = videoDisplayName.lastIndexOf('.')
        val base = if (dotIdx > 0) videoDisplayName.substring(0, dotIdx) else videoDisplayName
        return subMap[base]
    }

    private fun buildSubtitleMap(children: Array<File>): Map<String, Uri> {
        var bestByBase: HashMap<String, Pair<Int, File>>? = null
        for (file in children) {
            if (!file.isFile) continue
            val name = file.name
            val dotIdx = name.lastIndexOf('.')
            if (dotIdx <= 0 || dotIdx == name.length - 1) continue
            val ext = name.substring(dotIdx + 1).lowercase()
            if (ext !in subtitleExtensionSet) continue
            val priority = subtitleExtensions.indexOf(ext)
            val base = name.substring(0, dotIdx)
            val map = bestByBase ?: HashMap<String, Pair<Int, File>>().also { bestByBase = it }
            val prev = map[base]
            if (prev == null || priority < prev.first) {
                map[base] = priority to file
            }
        }
        val map = bestByBase ?: return emptyMap()
        val result = HashMap<String, Uri>(map.size)
        for ((base, pair) in map) {
            result[base] = Uri.fromFile(pair.second)
        }
        return result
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
