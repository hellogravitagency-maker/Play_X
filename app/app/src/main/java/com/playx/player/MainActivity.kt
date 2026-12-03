package com.playx.player

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.playx.player.data.MediaRepository
import com.playx.player.data.SettingsRepository
import com.playx.player.model.AppThemeMode
import com.playx.player.model.LibraryDisplayMode
import com.playx.player.model.LibraryViewMode
import com.playx.player.model.SortOrder
import com.playx.player.model.VideoItem
import com.playx.player.ui.components.GravitMotion
import com.playx.player.ui.components.MediaPropertiesSheet
import com.playx.player.ui.components.rememberReduceMotion
import com.playx.player.ui.screens.LibraryScreen
import com.playx.player.ui.screens.SettingsScreen
import com.playx.player.ui.theme.GravitIsDark
import com.playx.player.ui.theme.PlayXTheme
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var settingsRepository: SettingsRepository
    private lateinit var mediaRepository: MediaRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        settingsRepository = SettingsRepository(applicationContext)
        mediaRepository = MediaRepository(applicationContext, settingsRepository)

        val bootSettings = settingsRepository.settings.value
        val preloadCacheDeferred: Deferred<List<VideoItem>> = lifecycleScope.async(Dispatchers.IO) {
            mediaRepository.loadCachedSnapshot(bootSettings.sortOrder, bootSettings.sortReversed)
        }
        val preloadFastDeferred: Deferred<List<VideoItem>> = lifecycleScope.async(Dispatchers.IO) {
            mediaRepository.loadLibraryFast(bootSettings.sortOrder, bootSettings.showHiddenFiles, bootSettings.sortReversed)
        }

        val requiredPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

        setContent {
            val settings by settingsRepository.settings.collectAsState()
            PlayXTheme(
                themeMode = settings.themeMode,
                reduceMotionOverride = settings.reduceMotion
            ) {
                val isDark = GravitIsDark
                var appliedBarDark by remember { mutableStateOf(true) }
                LaunchedEffect(isDark) {
                    if (isDark != appliedBarDark) {
                        appliedBarDark = isDark
                        val style = if (isDark) {
                            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                        } else {
                            SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                        }
                        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                    }
                }
                val scope = rememberCoroutineScope()
                val reduceMotion = rememberReduceMotion()

                var hasPermission by remember {
                    mutableStateOf(
                        ContextCompat.checkSelfPermission(this, requiredPermission) == PackageManager.PERMISSION_GRANTED
                    )
                }
                var videos by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
                var isLoading by remember { mutableStateOf(true) }
                var verifiedCustomFolders by remember { mutableStateOf<Set<String>>(emptySet()) }
                var refreshJob by remember { mutableStateOf<Job?>(null) }
                var bootPreloadConsumed by remember { mutableStateOf(false) }
                var showSettingsScreen by remember { mutableStateOf(false) }
                var inspectedVideo by remember { mutableStateOf<VideoItem?>(null) }

                fun refreshLibrary(
                    order: SortOrder = settings.sortOrder,
                    showHidden: Boolean = settings.showHiddenFiles,
                    reversed: Boolean = settings.sortReversed
                ) {
                    refreshJob?.cancel()
                    val useBootPreload = !bootPreloadConsumed &&
                        order == bootSettings.sortOrder &&
                        showHidden == bootSettings.showHiddenFiles &&
                        reversed == bootSettings.sortReversed
                    bootPreloadConsumed = true
                    refreshJob = scope.launch {
                        if (videos.isEmpty()) {
                            val cached = if (useBootPreload) {
                                preloadCacheDeferred.await()
                            } else {
                                mediaRepository.loadCachedSnapshot(order, reversed)
                            }
                            if (cached.isNotEmpty()) {
                                videos = cached
                                isLoading = false
                            } else {
                                isLoading = true
                            }
                        }
                        val fast = if (useBootPreload) {
                            preloadFastDeferred.await()
                        } else {
                            mediaRepository.loadLibraryFast(order, showHidden, reversed)
                        }
                        if (fast != videos || isLoading) {
                            videos = fast
                        }
                        isLoading = false

                        val supplemented = mediaRepository.loadLibrarySupplement(fast, order, showHidden, reversed)
                        if (supplemented != null && supplemented != videos) {
                            videos = supplemented
                        }
                    }
                }

                val deleteRequestLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.StartIntentSenderForResult()
                ) { result ->
                    if (result.resultCode == RESULT_OK) {
                        Toast.makeText(this, "Video deleted", Toast.LENGTH_SHORT).show()
                        refreshLibrary()
                    }
                }

                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted ->
                    hasPermission = granted
                    refreshLibrary()
                }

                val filePickerLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) {
                        runCatching {
                            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        val rawName = uri.lastPathSegment ?: "Local Video"
                        val title = rawName.substringAfterLast('/').substringAfterLast(':').ifBlank { "Local Video" }
                        startActivity(PlayerActivity.createIntent(this, uri, title))
                    }
                }

                LaunchedEffect(settings.customFolders) {
                    verifiedCustomFolders = mediaRepository.filterExistingCustomFolders(settings.customFolders)
                }

                LaunchedEffect(settings.showHiddenFiles, settings.sortOrder, settings.sortReversed) {
                    refreshLibrary(settings.sortOrder, settings.showHiddenFiles, settings.sortReversed)
                }

                val folders = remember(videos, settings.sortOrder, settings.sortReversed, verifiedCustomFolders) {
                    mediaRepository.groupIntoFolders(
                        videos = videos,
                        sortOrder = settings.sortOrder,
                        sortReversed = settings.sortReversed,
                        customFolders = verifiedCustomFolders,
                        verifyCustomFolders = false
                    )
                }
                val volumes = remember(videos) {
                    mediaRepository.groupIntoVolumes(videos)
                }

                BackHandler(enabled = showSettingsScreen) {
                    showSettingsScreen = false
                }

                AnimatedContent(
                    targetState = showSettingsScreen,
                    transitionSpec = {
                        if (reduceMotion) {
                            fadeIn(snap()) togetherWith fadeOut(snap())
                        } else if (targetState) {
                            (slideInHorizontally(GravitMotion.majorSpring()) { it / 4 } + fadeIn(GravitMotion.uiSpring())) togetherWith
                                (slideOutHorizontally(GravitMotion.majorSpring()) { -it / 6 } + fadeOut(GravitMotion.uiSpring()))
                        } else {
                            (slideInHorizontally(GravitMotion.majorSpring()) { -it / 6 } + fadeIn(GravitMotion.uiSpring())) togetherWith
                                (slideOutHorizontally(GravitMotion.majorSpring()) { it / 4 } + fadeOut(GravitMotion.uiSpring()))
                        }
                    },
                    label = "mainScreenNav"
                ) { inSettings ->
                    if (inSettings) {
                        SettingsScreen(
                            settings = settings,
                            volumes = volumes,
                            totalVideos = videos.size,
                            onBack = { showSettingsScreen = false },
                            onRefreshLibrary = { refreshLibrary() },
                            onClearRecentStreams = { settingsRepository.clearRecentStreams() },
                            onToggleGestureFlag = { settingsRepository.toggleGestureFlag(it) },
                            onUpdateSettings = { settingsRepository.updateSettings(it) }
                        )
                    } else {
                        LibraryScreen(
                            videos = videos,
                            folders = folders,
                            volumes = volumes,
                            hasStoragePermission = hasPermission,
                            sortOrder = settings.sortOrder,
                            sortReversed = settings.sortReversed,
                            foldersFirst = settings.foldersFirst,
                            isLoading = isLoading,
                            viewMode = settings.libraryViewMode,
                            displayMode = settings.displayMode,
                            favoriteUris = settings.favoriteUris,
                            recentStreams = settings.recentStreams,
                            httpUserAgent = settings.httpUserAgent,
                            isDarkTheme = isDark,
                            onToggleTheme = {
                                val next = if (isDark) AppThemeMode.WHITE else AppThemeMode.DARK
                                settingsRepository.updateSettings { it.copy(themeMode = next) }
                            },
                            onRequestPermission = { permissionLauncher.launch(requiredPermission) },
                            onRefresh = { refreshLibrary() },
                            onChangeSort = { order ->
                                settingsRepository.updateSettings { it.copy(sortOrder = order) }
                            },
                            onToggleSortDirection = {
                                settingsRepository.updateSettings { it.copy(sortReversed = !it.sortReversed) }
                            },
                            onToggleFoldersFirst = {
                                settingsRepository.updateSettings { it.copy(foldersFirst = !it.foldersFirst) }
                            },
                            onExplorerChildren = { dirPath ->
                                mediaRepository.explorerChildren(videos, dirPath, settings.sortOrder, settings.sortReversed, settings.customFolders)
                            },
                            onChangeViewMode = { mode: LibraryViewMode ->
                                settingsRepository.updateSettings { it.copy(libraryViewMode = mode) }
                            },
                            onChangeDisplayMode = { mode: LibraryDisplayMode ->
                                settingsRepository.updateSettings { it.copy(displayMode = mode) }
                            },
                            onCreateFolder = { parentPath, folderName ->
                                mediaRepository.createLibraryFolder(parentPath, folderName).onSuccess { created ->
                                    settingsRepository.addCustomFolder(created.absolutePath)
                                    Toast.makeText(this@MainActivity, "Created \"${created.name}\"", Toast.LENGTH_SHORT).show()
                                    refreshLibrary()
                                }.onFailure { err ->
                                    Toast.makeText(this@MainActivity, err.localizedMessage ?: "Failed to create folder", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onToggleFavorite = { item ->
                                settingsRepository.toggleFavorite(item.uri.toString())
                            },
                            onUpdateHttpUserAgent = { ua ->
                                settingsRepository.updateSettings { it.copy(httpUserAgent = ua) }
                            },
                            onShareVideo = { item ->
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "video/*"
                                    putExtra(Intent.EXTRA_STREAM, item.uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                startActivity(Intent.createChooser(shareIntent, "Share ${item.title}"))
                            },
                            onDeleteVideo = { item ->
                                runCatching {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                        val pi = MediaStore.createDeleteRequest(contentResolver, listOf(item.uri))
                                        deleteRequestLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                                    } else {
                                        contentResolver.delete(item.uri, null, null)
                                        refreshLibrary()
                                    }
                                }.onFailure {
                                    Toast.makeText(this@MainActivity, "Cannot delete: ${it.localizedMessage}", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onShowVideoInfo = { inspectedVideo = it },
                            onPlayVideo = { item ->
                                val uris = ArrayList(videos.map { it.uri.toString() })
                                val titles = ArrayList(videos.map { it.title })
                                val idx = videos.indexOfFirst { it.uri == item.uri }.coerceAtLeast(0)
                                startActivity(
                                    PlayerActivity.createIntent(
                                        context = this@MainActivity,
                                        uri = item.uri,
                                        title = item.title,
                                        subtitleUri = item.subtitleUri,
                                        playlistUris = uris,
                                        playlistTitles = titles,
                                        startIndex = idx
                                    )
                                )
                            },
                            onOpenSystemFile = { filePickerLauncher.launch(arrayOf("video/*")) },
                            onOpenStreamUrl = { url ->
                                settingsRepository.addRecentStream(url)
                                val uri = Uri.parse(url)
                                val title = uri.lastPathSegment?.takeIf { it.isNotBlank() } ?: "Network Stream"
                                startActivity(PlayerActivity.createIntent(this@MainActivity, uri, title))
                            },
                            onOpenTunerSettings = { showSettingsScreen = true }
                        )
                    }
                }

                inspectedVideo?.let { item ->
                    MediaPropertiesSheet(
                        title = item.title,
                        sourceUri = item.uri.toString(),
                        resolution = if (item.width > 0 && item.height > 0) "${item.width} × ${item.height} (${item.resolutionLabel})" else item.resolutionLabel,
                        durationMs = item.durationMs,
                        decoderLabel = settings.defaultDecoderMode.label,
                        audioTrackCount = 1,
                        subtitleTrackCount = if (item.subtitleUri != null) 1 else 0,
                        mimeType = item.mimeType,
                        sizeBytes = item.sizeBytes,
                        onDismiss = { inspectedVideo = null }
                    )
                }
            }
        }
    }
}
