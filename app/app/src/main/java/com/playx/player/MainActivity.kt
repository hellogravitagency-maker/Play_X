package com.playx.player

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.FragmentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import com.playx.player.data.DemoVideoGenerator
import com.playx.player.data.MediaRepository
import com.playx.player.data.PlaylistHolder
import com.playx.player.data.HiddenAndStatusSnapshot
import com.playx.player.data.PrivateFolderVault
import com.playx.player.data.PrivateVaultEntry
import com.playx.player.data.RecycleBinRepository
import com.playx.player.data.StatusSaverRepository
import com.playx.player.download.DownloadRequestOptions
import com.playx.player.download.LinkDownloadManager
import com.playx.player.download.PlaylistLinkDetector
import com.playx.player.download.UrlInspectionResult
import com.playx.player.ui.components.RecycleBinSheet
import com.playx.player.data.SettingsRepository
import com.playx.player.data.StorageOptimizer
import com.playx.player.subtitles.TranscriptSearchIndex
import com.playx.player.ui.components.PrivateFolderSheet
import com.playx.player.network.NetworkCredentialStore
import com.playx.player.network.NetworkDiscoveryClient
import com.playx.player.network.NetworkServerRepository
import com.playx.player.network.NetworkShareClients
import com.playx.player.jam.crypto.JamCrypto
import com.playx.player.jam.domain.JamControlMode
import com.playx.player.jam.friends.FriendEntity
import com.playx.player.jam.friends.JamFirebaseMessagingService
import com.playx.player.jam.friends.JamInviteBus
import com.playx.player.jam.net.JamUiPhase
import com.playx.player.jam.ui.JamEndOfJamSummaryContent
import com.playx.player.jam.ui.JamErrorContent
import com.playx.player.jam.ui.JamFileCheckContent
import com.playx.player.jam.ui.JamFriendsSheetContent
import com.playx.player.jam.ui.JamGuestVideoPickerContent
import com.playx.player.jam.ui.JamHostLobbySheetContent
import com.playx.player.jam.ui.JamIncomingInviteContent
import com.playx.player.jam.ui.JamJoiningPreviewContent
import com.playx.player.jam.ui.JamJoinSheetContent
import com.playx.player.jam.ui.JamModalSheet
import com.playx.player.jam.ui.JamProgressContent
import com.playx.player.jam.ui.JamQrScannerBox
import com.playx.player.jam.ui.JamSecurityDetailsContent
import com.playx.player.jam.ui.JamTranscodingProgressContent
import com.playx.player.jam.ui.extractJamCodeFromDeepLinkOrText
import com.playx.player.model.AppThemeMode
import com.playx.player.model.DeviceStorageVolume
import com.playx.player.model.ExplorerFileItem
import com.playx.player.model.ExplorerFileKind
import com.playx.player.model.LibraryViewMode
import com.playx.player.model.SortOrder
import com.playx.player.model.VideoItem
import com.playx.player.player.PlaybackService
import com.playx.player.util.PerfTrace
import com.playx.player.ui.components.AppUpdateDialog
import com.playx.player.ui.components.GravitBentoCard
import com.playx.player.ui.components.GravitMotion
import com.playx.player.ui.components.GravitPillButton
import com.playx.player.ui.components.MediaPropertiesSheet
import com.playx.player.ui.components.ThumbnailCache
import com.playx.player.ui.components.rememberReduceMotion
import com.playx.player.update.AppUpdateManager
import com.playx.player.update.UpdateInfo
import com.playx.player.update.UpdateNotificationManager
import com.playx.player.ui.screens.LibraryScreen
import com.playx.player.ui.screens.SettingsScreen
import com.playx.player.ui.theme.GravitIsDark
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondary
import com.playx.player.ui.theme.GxTokens
import com.playx.player.ui.theme.PlayXTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : FragmentActivity() {

    private lateinit var settingsRepository: SettingsRepository
    private lateinit var mediaRepository: MediaRepository
    private var playbackService by mutableStateOf<PlaybackService?>(null)
    private var serviceBound = false
    private var pendingDeepLinkCode by mutableStateOf<String?>(null)
    private var pendingSharedLinkUrl by mutableStateOf<String?>(null)
    private var pendingUpdateCheckTrigger by mutableIntStateOf(0)
    private var benchmarkSeedCount by mutableIntStateOf(0)
    private var benchmarkOpenVideosTab by mutableStateOf(false)

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? PlaybackService.LocalBinder ?: return
            playbackService = binder.getService()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            playbackService = null
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (BuildConfig.ENABLE_BENCHMARK_HOOKS && intent != null) {
            val seedCount = intent.getIntExtra(EXTRA_BENCHMARK_SEED_COUNT, 0)
            if (seedCount > 0) {
                benchmarkSeedCount = seedCount.coerceAtMost(1_000)
            }
            if (intent.getBooleanExtra(EXTRA_BENCHMARK_OPEN_VIDEOS_TAB, false)) {
                benchmarkOpenVideosTab = true
            }
            if (intent.hasExtra(com.playx.player.player.PlaybackService.EXTRA_DYNAMIC_SCHEDULING)) {
                com.playx.player.player.PlaybackService.dynamicSchedulingDebugOverride =
                    intent.getBooleanExtra(
                        com.playx.player.player.PlaybackService.EXTRA_DYNAMIC_SCHEDULING,
                        false
                    )
            }
        }
        extractDeepLinkJamCode(intent)?.let { pendingDeepLinkCode = it }
        when (intent?.action) {
            JamFirebaseMessagingService.ACTION_ACCEPT_INVITE -> {
                val inviteId = intent.getStringExtra(JamFirebaseMessagingService.EXTRA_INVITE_ID)
                JamFirebaseMessagingService.dismissInviteNotification(this)
                if (!inviteId.isNullOrBlank() && JamInviteBus.pendingInvite.value == null) {
                    lifecycleScope.launch(Dispatchers.IO) {
                        JamFirebaseMessagingService.fetchDecryptAndNotify(applicationContext, inviteId)
                    }
                }
            }
            JamFirebaseMessagingService.ACTION_DECLINE_INVITE -> {
                val inviteId = intent.getStringExtra(JamFirebaseMessagingService.EXTRA_INVITE_ID)
                JamFirebaseMessagingService.dismissInviteNotification(this)
                JamInviteBus.clear(inviteId)
            }
            UpdateNotificationManager.ACTION_SHOW_UPDATE -> {
                pendingUpdateCheckTrigger++
            }
            Intent.ACTION_SEND -> {
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                val extracted = PlaylistLinkDetector.extractFirstHttpUrl(sharedText)
                if (!extracted.isNullOrBlank()) {
                    pendingSharedLinkUrl = extracted
                }
            }
        }
    }

    private fun extractDeepLinkJamCode(intent: Intent?): String? {
        val data = intent?.data ?: return null
        if (data.scheme != "gxplayer" || data.host != "jam") return null
        val fragment = data.fragment?.takeIf { it.isNotBlank() } ?: return null
        return extractJamCodeFromDeepLinkOrText(fragment).takeIf { it.length == 12 }
    }

    override fun onDestroy() {
        if (serviceBound) {
            unbindService(serviceConnection)
            serviceBound = false
        }
        super.onDestroy()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        ThumbnailCache.trimMemory(level)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        super.onCreate(savedInstanceState)
        settingsRepository = SettingsRepository(applicationContext)
        mediaRepository = MediaRepository(applicationContext, settingsRepository)
        handleIncomingIntent(intent)

        lifecycleScope.launch(Dispatchers.IO) {
            StorageOptimizer.runStartupCleanup(applicationContext)
            delay(600L)
            JamFirebaseMessagingService.syncCurrentFcmTokenAndRegisterMailbox(applicationContext)
        }

        val bindIntent = Intent(this, PlaybackService::class.java).setAction(PlaybackService.ACTION_LOCAL_BIND)
        serviceBound = bindService(bindIntent, serviceConnection, Context.BIND_AUTO_CREATE)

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
                reduceMotionOverride = settings.reduceMotion,
                reduceTransparencyOverride = settings.reduceTransparency,
                accentColorArgb = settings.accentColorArgb
            ) {
                val isDark = GravitIsDark
                LaunchedEffect(isDark) {
                    val style = if (isDark) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    }
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !isDark
                        isAppearanceLightNavigationBars = !isDark
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        window.isStatusBarContrastEnforced = false
                        window.isNavigationBarContrastEnforced = false
                    }
                }
                val scope = rememberCoroutineScope()
                val reduceMotion = rememberReduceMotion()

                var hasPermission by remember {
                    mutableStateOf(
                        ContextCompat.checkSelfPermission(this, requiredPermission) == PackageManager.PERMISSION_GRANTED
                    )
                }
                var hasAllFilesAccess by remember {
                    mutableStateOf(
                        Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
                    )
                }
                var videos by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
                var isLoading by remember { mutableStateOf(true) }
                var libraryErrorMessage by remember { mutableStateOf<String?>(null) }
                var verifiedCustomFolders by remember { mutableStateOf<Set<String>>(emptySet()) }
                var refreshJob by remember { mutableStateOf<Job?>(null) }
                var bootPreloadConsumed by remember { mutableStateOf(false) }
                ReportDrawnWhen { !isLoading }
                var showSettingsScreen by remember { mutableStateOf(false) }
                var networkServers by remember {
                    mutableStateOf(NetworkServerRepository.listServers(applicationContext))
                }
                var privateVaultEntries by remember {
                    mutableStateOf(PrivateFolderVault.listEntries(applicationContext))
                }
                var privateVaultUnlocked by remember { mutableStateOf(false) }
                var privateVaultAuthError by remember { mutableStateOf<String?>(null) }
                var showSettingsPrivateVaultSheet by remember { mutableStateOf(false) }
                var recycleBinEntries by remember {
                    val root = RecycleBinRepository.binRoot(applicationContext)
                    val curSettings = settingsRepository.settings.value
                    if (curSettings.recycleBinEnabled && curSettings.recycleBinRetentionDays > 0) {
                        RecycleBinRepository.purgeExpired(root, curSettings.recycleBinRetentionDays)
                    }
                    mutableStateOf(RecycleBinRepository.loadEntries(root))
                }
                var showSettingsRecycleBinSheet by remember { mutableStateOf(false) }
                var statusSnapshot by remember { mutableStateOf(HiddenAndStatusSnapshot()) }
                var statusScanning by remember { mutableStateOf(false) }
                val linkDownloadManager = remember { LinkDownloadManager(applicationContext) }
                val downloadJobs by linkDownloadManager.jobs.collectAsState()
                var downloaderInspecting by remember { mutableStateOf(false) }
                var downloaderInspection by remember { mutableStateOf<UrlInspectionResult?>(null) }
                var downloaderError by remember { mutableStateOf<String?>(null) }

                fun refreshStatusAndHidden() {
                    if (statusScanning) return
                    statusScanning = true
                    scope.launch(Dispatchers.IO) {
                        val snap = StatusSaverRepository.scanAll(
                            context = applicationContext,
                            persistedTreeUris = settingsRepository.settings.value.statusFolderTreeUris
                        )
                        withContext(Dispatchers.Main) {
                            statusSnapshot = snap
                            statusScanning = false
                        }
                    }
                }

                fun triggerPrivateVaultAuth() {
                    privateVaultAuthError = null
                    PrivateFolderVault.authenticateBiometric(this@MainActivity) { ok, err ->
                        privateVaultUnlocked = ok
                        privateVaultAuthError = err
                        if (ok) {
                            privateVaultEntries = PrivateFolderVault.listEntries(applicationContext)
                        }
                    }
                }
                var inspectedVideo by remember { mutableStateOf<VideoItem?>(null) }
                var showHostPickerSheet by remember { mutableStateOf(false) }
                var showJoinSheet by remember { mutableStateOf(false) }
                var showScanQrSheet by remember { mutableStateOf(false) }
                var showFriendsSheet by remember { mutableStateOf(false) }
                var showActiveSessionSheet by remember { mutableStateOf(false) }
                var invitingFriend by remember { mutableStateOf<FriendEntity?>(null) }
                var pendingSystemFileInviteFriend by remember { mutableStateOf<FriendEntity?>(null) }
                val initialCachedUpdate = remember { AppUpdateManager.getCachedAvailableUpdate(applicationContext) }
                var availableLiveUpdate by remember { mutableStateOf(initialCachedUpdate) }
                var showLiveUpdateDialog by remember {
                    mutableStateOf(
                        initialCachedUpdate != null &&
                            (initialCachedUpdate.isMandatory || !AppUpdateManager.isVersionDismissed(applicationContext, initialCachedUpdate))
                    )
                }
                var hasCheckedUpdateInSession by remember { mutableStateOf(false) }
                val jamAvailable = remember { JamCrypto.isAvailable }
                val jamCoordinator = playbackService?.jamCoordinator
                val jamPhaseState = jamCoordinator?.phase?.collectAsState()
                val jamSessionFlowState = jamCoordinator?.sessionState?.collectAsState()
                val jamPhase = jamPhaseState?.value ?: JamUiPhase.Idle
                val jamSession = jamSessionFlowState?.value
                val pendingFriendInvite by JamInviteBus.pendingInvite.collectAsState()

                var hasAskedJamNotifications by remember { mutableStateOf(false) }
                val jamNotificationPermissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted ->
                    if (!granted) {
                        Toast.makeText(
                            this@MainActivity,
                            "Enable Notifications in App Settings for Jam controls and friend invites.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }

                fun maybeRequestJamNotifications() {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        !hasAskedJamNotifications &&
                        ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        hasAskedJamNotifications = true
                        jamNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }

                LaunchedEffect(pendingDeepLinkCode) {
                    if (!pendingDeepLinkCode.isNullOrBlank() && jamAvailable) {
                        if (jamPhase != JamUiPhase.Idle) {
                            jamCoordinator?.leaveOrEndSession()
                        }
                        showActiveSessionSheet = false
                        showJoinSheet = true
                    }
                }

                val jamSystemFilePicker = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) {
                        runCatching {
                            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        val rawName = uri.lastPathSegment ?: "Local Video"
                        val title = rawName.substringAfterLast('/').substringAfterLast(':').ifBlank { "Local Video" }
                        val coord = jamCoordinator ?: return@rememberLauncherForActivityResult
                        val friendToInvite = pendingSystemFileInviteFriend
                        pendingSystemFileInviteFriend = null
                        val curSession = jamSession
                        if (jamPhase is JamUiPhase.NeedsVideoSelection || jamPhase is JamUiPhase.FileCheckReady) {
                            coord.selectGuestVideoAndVerify(uri, title)
                        } else if (curSession?.active == true && (jamPhase is JamUiPhase.HostingLobby || jamPhase is JamUiPhase.InSession)) {
                            coord.changeVideo(uri, title)
                        } else if (friendToInvite != null) {
                            coord.inviteFriend(
                                friend = friendToInvite,
                                displayName = settings.jamDisplayName,
                                videoUri = uri,
                                videoTitle = title,
                                relayOnly = settings.jamRelayOnly,
                                hostStreamEnabled = settings.jamHostStreamEnabled
                            )
                            if (settings.jamDefaultHostOnly) {
                                coord.setControlMode(JamControlMode.HOST_ONLY)
                            }
                        } else {
                            coord.startHosting(
                                settings.jamDisplayName,
                                uri,
                                title,
                                relayOnly = settings.jamRelayOnly,
                                hostStreamEnabled = settings.jamHostStreamEnabled
                            )
                            if (settings.jamDefaultHostOnly) {
                                coord.setControlMode(JamControlMode.HOST_ONLY)
                            }
                        }
                    }
                }

                fun refreshLibrary(
                    order: SortOrder = settings.sortOrder,
                    showHidden: Boolean = settings.showHiddenFiles,
                    reversed: Boolean = settings.sortReversed
                ) {
                    if (BuildConfig.ENABLE_BENCHMARK_HOOKS && benchmarkSeedCount > 0) return
                    refreshJob?.cancel()
                    val useBootPreload = !bootPreloadConsumed &&
                        order == bootSettings.sortOrder &&
                        showHidden == bootSettings.showHiddenFiles &&
                        reversed == bootSettings.sortReversed
                    bootPreloadConsumed = true
                    refreshJob = scope.launch {
                        libraryErrorMessage = null
                        try {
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
                            val currentVideosSnapshot = videos
                            launch(Dispatchers.IO) {
                                TranscriptSearchIndex.rebuildForVideos(applicationContext, currentVideosSnapshot)
                            }
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                            libraryErrorMessage = "Unable to scan your video folders."
                            isLoading = false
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

                val allFilesAccessLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.StartActivityForResult()
                ) {
                    val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
                    hasAllFilesAccess = granted
                    if (granted) {
                        Toast.makeText(this, "All files access enabled", Toast.LENGTH_SHORT).show()
                    }
                    refreshLibrary()
                }

                fun requestAllFilesAccess() {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                        permissionLauncher.launch(requiredPermission)
                        return
                    }
                    val appIntent = Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    val launched = runCatching {
                        allFilesAccessLauncher.launch(appIntent)
                    }.isSuccess
                    if (!launched) {
                        runCatching {
                            allFilesAccessLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                        }.onFailure {
                            Toast.makeText(
                                this@MainActivity,
                                "Open Android Settings > Apps > GX Player > Permissions to allow all files",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }

                val statusFolderTreeLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocumentTree()
                ) { treeUri ->
                    if (treeUri != null) {
                        runCatching {
                            contentResolver.takePersistableUriPermission(
                                treeUri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                        }
                        settingsRepository.updateSettings { cur ->
                            cur.copy(statusFolderTreeUris = cur.statusFolderTreeUris + treeUri.toString())
                        }
                        refreshStatusAndHidden()
                    }
                }

                var openExplorerFallbackTrigger by remember { mutableIntStateOf(0) }
                val filePickerLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.StartActivityForResult()
                ) { result ->
                    if (result.resultCode == android.app.Activity.RESULT_OK) {
                        val uri = com.playx.player.player.SystemFilePicker.extractUriFromActivityResult(result.data)
                        if (uri != null) {
                            runCatching {
                                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            val title = com.playx.player.player.SystemFilePicker.resolveDisplayTitle(this, uri)
                            if (jamSession?.active == true && jamSession.canChangeVideo) {
                                jamCoordinator?.changeVideo(uri, title)
                                jamCoordinator?.enterPlayerInSession()
                            }
                            runCatching {
                                startActivity(PlayerActivity.createIntent(this, uri, title))
                            }.onFailure { err ->
                                Toast.makeText(
                                    this@MainActivity,
                                    err.localizedMessage ?: "Unable to open selected file",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                }
                fun openSystemFilePicker() {
                    val intents = com.playx.player.player.SystemFilePicker.buildPickerIntents(arrayOf("*/*"))
                    com.playx.player.player.SystemFilePicker.launchWithFallback(
                        intents = intents,
                        launchIntent = { intent -> filePickerLauncher.launch(intent) },
                        onAllUnavailable = {
                            if (hasPermission) {
                                openExplorerFallbackTrigger++
                                Toast.makeText(
                                    this@MainActivity,
                                    "System file picker is unavailable — opened Storage Explorer",
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                Toast.makeText(
                                    this@MainActivity,
                                    "No file picker app found on this device",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    )
                }

                LaunchedEffect(settings.customFolders) {
                    verifiedCustomFolders = mediaRepository.filterExistingCustomFolders(settings.customFolders)
                }

                LaunchedEffect(settings.showHiddenFiles) {
                    refreshLibrary(settings.sortOrder, settings.showHiddenFiles, settings.sortReversed)
                }

                if (BuildConfig.ENABLE_BENCHMARK_HOOKS) {
                    LaunchedEffect(benchmarkSeedCount) {
                        if (benchmarkSeedCount > 0) {
                            val demo = withContext(Dispatchers.IO) {
                                DemoVideoGenerator.ensureDemoMediaExists(applicationContext)
                            }
                            val demoFile = demo?.first
                            if (demoFile != null) {
                                val demoUri = Uri.fromFile(demoFile)
                                val subUri = demo.second.let { Uri.fromFile(it) }
                                val baseSec = System.currentTimeMillis() / 1000L
                                val seeded = List(benchmarkSeedCount) { idx ->
                                    val folderIdx = (idx % 10) + 1
                                    VideoItem(
                                        id = 9_000_000L + idx,
                                        title = "Benchmark Reel %03d".format(idx + 1),
                                        displayName = "Benchmark Reel %03d.mp4".format(idx + 1),
                                        uri = demoUri,
                                        folderName = "Studio %02d".format(folderIdx),
                                        folderPath = "/storage/emulated/0/Movies/Studio %02d".format(folderIdx),
                                        durationMs = 15_000L + (idx % 120) * 1_000L,
                                        sizeBytes = demoFile.length() + idx * 4_096L,
                                        width = 1280,
                                        height = 720,
                                        dateModifiedSec = baseSec - idx,
                                        mimeType = "video/mp4",
                                        subtitleUri = subUri,
                                        resumePositionMs = if (idx % 4 == 0) 4_000L else 0L,
                                        isBuiltInSample = true
                                    )
                                }
                                hasPermission = true
                                videos = seeded
                                isLoading = false
                            }
                        }
                    }
                }

                LaunchedEffect(settings.sortOrder, settings.sortReversed) {
                    if (videos.isNotEmpty()) {
                        val reSorted = withContext(Dispatchers.Default) {
                            mediaRepository.sortVideos(videos, settings.sortOrder, settings.sortReversed)
                        }
                        if (reSorted != videos) {
                            videos = reSorted
                        }
                    }
                }

                LaunchedEffect(pendingUpdateCheckTrigger) {
                    if (pendingUpdateCheckTrigger > 0) {
                        if (availableLiveUpdate != null) {
                            showLiveUpdateDialog = true
                        } else {
                            runCatching {
                                val installedVer = AppUpdateManager.getInstalledVersionName(applicationContext)
                                AppUpdateManager.checkForUpdates(
                                    context = applicationContext,
                                    currentVersion = installedVer,
                                    forceCheck = true
                                ).getOrNull()?.let { update ->
                                    availableLiveUpdate = update
                                    showLiveUpdateDialog = true
                                }
                            }
                        }
                    }
                }

                DisposableEffect(this@MainActivity) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            val permNow = ContextCompat.checkSelfPermission(
                                this@MainActivity,
                                requiredPermission
                            ) == PackageManager.PERMISSION_GRANTED
                            if (permNow != hasPermission) {
                                hasPermission = permNow
                                refreshLibrary()
                            }
                            val allFilesNow = Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
                            if (allFilesNow != hasAllFilesAccess) {
                                hasAllFilesAccess = allFilesNow
                                refreshLibrary()
                            }
                            settingsRepository.syncLastPlayedFromPreferences()
                            if (videos.isNotEmpty()) {
                                val currentVideos = videos
                                scope.launch(Dispatchers.IO) {
                                    val resumeMap = settingsRepository.getAllResumePositions()
                                    var changed = false
                                    val updated = currentVideos.map { v ->
                                        val nextResume = resumeMap[v.uri.toString()] ?: 0L
                                        if (v.resumePositionMs == nextResume) v
                                        else {
                                            changed = true
                                            v.copy(resumePositionMs = nextResume)
                                        }
                                    }
                                    if (changed) {
                                        withContext(Dispatchers.Main) {
                                            if (videos === currentVideos) {
                                                videos = updated
                                            }
                                        }
                                    }
                                }
                            }
                            if (!hasCheckedUpdateInSession) {
                                hasCheckedUpdateInSession = true
                                if (AppUpdateManager.shouldCheckAutomatically(applicationContext)) {
                                    scope.launch {
                                        runCatching {
                                            val installedVer = AppUpdateManager.getInstalledVersionName(applicationContext)
                                            AppUpdateManager.checkForUpdates(
                                                context = applicationContext,
                                                currentVersion = installedVer,
                                                forceCheck = false
                                            ).onSuccess { found ->
                                                availableLiveUpdate = found
                                                if (found != null &&
                                                    (found.isMandatory || !AppUpdateManager.isVersionDismissed(applicationContext, found))
                                                ) {
                                                    showLiveUpdateDialog = true
                                                    UpdateNotificationManager.showUpdateAvailable(
                                                        context = applicationContext,
                                                        versionName = found.versionName,
                                                        releaseNotes = found.releaseTitle
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    this@MainActivity.lifecycle.addObserver(observer)
                    onDispose {
                        this@MainActivity.lifecycle.removeObserver(observer)
                    }
                }

                val folders by produceState(
                    initialValue = emptyList(),
                    videos,
                    settings.sortOrder,
                    settings.sortReversed,
                    verifiedCustomFolders
                ) {
                    value = if (videos.size <= 80) {
                        mediaRepository.groupIntoFolders(
                            videos = videos,
                            sortOrder = settings.sortOrder,
                            sortReversed = settings.sortReversed,
                            customFolders = verifiedCustomFolders,
                            verifyCustomFolders = false
                        )
                    } else {
                        withContext(Dispatchers.Default) {
                            mediaRepository.groupIntoFolders(
                                videos = videos,
                                sortOrder = settings.sortOrder,
                                sortReversed = settings.sortReversed,
                                customFolders = verifiedCustomFolders,
                                verifyCustomFolders = false
                            )
                        }
                    }
                }
                var volumes by remember { mutableStateOf<List<com.playx.player.model.StorageVolumeSummary>>(emptyList()) }
                var deviceVolumes by remember { mutableStateOf<List<DeviceStorageVolume>>(emptyList()) }
                LaunchedEffect(videos, hasAllFilesAccess) {
                    volumes = if (videos.size <= 80) {
                        mediaRepository.groupIntoVolumes(videos)
                    } else {
                        withContext(Dispatchers.Default) {
                            mediaRepository.groupIntoVolumes(videos)
                        }
                    }
                    deviceVolumes = withContext(Dispatchers.IO) {
                        mediaRepository.loadDeviceStorageVolumes(videos)
                    }
                }

                val jamFriendsRepo = jamCoordinator?.friendRepository
                val mainFriendsList by remember(jamFriendsRepo) {
                    jamFriendsRepo?.observeAllFriends() ?: flowOf(emptyList())
                }.collectAsState(initial = emptyList())
                LaunchedEffect(jamCoordinator, settings.jamPresenceEnabled) {
                    jamCoordinator?.setPresenceHeartbeatEnabled(settings.jamPresenceEnabled)
                }
                val onlineFriendsTimestamps by JamInviteBus.onlineFriends.collectAsState()
                var presenceTickMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
                LaunchedEffect(showFriendsSheet) {
                    if (showFriendsSheet) {
                        while (true) {
                            presenceTickMs = System.currentTimeMillis()
                            JamInviteBus.pruneStalePresence(presenceTickMs)
                            withContext(Dispatchers.IO) {
                                JamFirebaseMessagingService.fetchDecryptAndNotify(applicationContext)
                            }
                            delay(15_000L)
                        }
                    }
                }
                val onlineFriendIds = remember(onlineFriendsTimestamps, presenceTickMs) {
                    onlineFriendsTimestamps
                        .filterValues { ts -> com.playx.player.jam.friends.FriendInviteValidator.isPresenceOnline(ts, presenceTickMs) }
                        .keys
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
                        val myJamFriendId = remember(inSettings, jamCoordinator) {
                            runCatching {
                                jamCoordinator?.friendRepository?.getPublicIdentity()?.friendId.orEmpty()
                            }.getOrDefault("")
                        }
                        SettingsScreen(
                            settings = settings,
                            volumes = volumes,
                            totalVideos = videos.size,
                            onBack = { showSettingsScreen = false },
                            onRefreshLibrary = { refreshLibrary() },
                            onClearRecentStreams = { settingsRepository.clearRecentStreams() },
                            onAddCustomFolder = { path ->
                                settingsRepository.addCustomFolder(path)
                                refreshLibrary()
                            },
                            onRemoveCustomFolder = { path ->
                                settingsRepository.removeCustomFolder(path)
                                refreshLibrary()
                            },
                            onToggleGestureFlag = { settingsRepository.toggleGestureFlag(it) },
                            onUpdateSettings = { settingsRepository.updateSettings(it) },
                            availableUpdate = availableLiveUpdate,
                            onUpdateFound = { availableLiveUpdate = it },
                            onOpenPrivateFolder = {
                                showSettingsPrivateVaultSheet = true
                                triggerPrivateVaultAuth()
                            },
                            onOpenRecycleBin = {
                                recycleBinEntries = RecycleBinRepository.loadEntries(RecycleBinRepository.binRoot(applicationContext))
                                showSettingsRecycleBinSheet = true
                            },
                            recycleBinCount = recycleBinEntries.size,
                            jamFriendId = myJamFriendId
                        )
                    } else {
                        LibraryScreen(
                            videos = videos,
                            folders = folders,
                            volumes = volumes,
                            deviceVolumes = deviceVolumes,
                            hasStoragePermission = hasPermission,
                            hasAllFilesAccess = hasAllFilesAccess,
                            initialOpenVideosTab = BuildConfig.ENABLE_BENCHMARK_HOOKS && benchmarkOpenVideosTab,
                            openStorageExplorerTrigger = openExplorerFallbackTrigger,
                            sortOrder = settings.sortOrder,
                            sortReversed = settings.sortReversed,
                            foldersFirst = settings.foldersFirst,
                            isLoading = isLoading,
                            libraryErrorMessage = libraryErrorMessage,
                            viewMode = settings.libraryViewMode,
                            favoriteUris = settings.favoriteUris,
                            lastPlayedUri = settings.lastPlayedUri,
                            recentStreams = settings.recentStreams,
                            httpUserAgent = settings.httpUserAgent,
                            isDarkTheme = isDark,
                            showContinueWatching = settings.showContinueWatching,
                            showHiddenFiles = settings.showHiddenFiles,
                            profileDisplayName = settings.jamDisplayName,
                            profileAvatarStyle = settings.profileAvatarStyle,
                            profileColorArgb = settings.profileColorArgb,
                            availableUpdateVersion = availableLiveUpdate?.versionName,
                            onOpenAvailableUpdate = {
                                if (availableLiveUpdate != null) showLiveUpdateDialog = true
                            },
                            onToggleTheme = {
                                val next = if (isDark) AppThemeMode.WHITE else AppThemeMode.DARK
                                settingsRepository.updateSettings { it.copy(themeMode = next) }
                            },
                            onRequestPermission = { permissionLauncher.launch(requiredPermission) },
                            onRequestAllFilesAccess = { requestAllFilesAccess() },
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
                            onBrowseStorageDirectory = { dirPath, showHidden ->
                                mediaRepository.browseStorageDirectory(
                                    dirPath = dirPath,
                                    videos = videos,
                                    showHiddenFiles = showHidden,
                                    sortOrder = settings.sortOrder,
                                    sortReversed = settings.sortReversed
                                )
                            },
                            onOpenExplorerFile = { item: ExplorerFileItem, folderVideos: List<VideoItem> ->
                                val targetFile = java.io.File(item.path)
                                when (item.kind) {
                                    ExplorerFileKind.VIDEO -> {
                                        val matched = item.matchedVideo
                                        val playUri = matched?.uri ?: Uri.fromFile(targetFile)
                                        val title = matched?.title ?: item.name.substringBeforeLast('.').ifBlank { item.name }
                                        val subUri = matched?.subtitleUri ?: mediaRepository.findMatchingSubtitleForFile(item.path)
                                        val playlistSource = if (folderVideos.isNotEmpty()) folderVideos else listOfNotNull(matched)
                                        val uris = playlistSource.map { it.uri.toString() }
                                        val titles = playlistSource.map { it.title }
                                        val startIdx = uris.indexOf(playUri.toString()).coerceAtLeast(0)
                                        if (uris.isNotEmpty()) {
                                            PlaylistHolder.set(uris, titles, startIdx)
                                        }
                                        if (jamSession?.active == true && jamSession.canChangeVideo) {
                                            jamCoordinator?.changeVideo(playUri, title, matched?.durationMs ?: 0L)
                                            jamCoordinator?.enterPlayerInSession()
                                        }
                                        PerfTrace.beginTapToFirstFrame()
                                        runCatching {
                                            startActivity(
                                                PlayerActivity.createIntent(
                                                    context = this@MainActivity,
                                                    uri = playUri,
                                                    title = title,
                                                    subtitleUri = subUri,
                                                    playlistUris = if (uris.size in 1..100) ArrayList(uris) else null,
                                                    playlistTitles = if (titles.size in 1..100) ArrayList(titles) else null,
                                                    startIndex = startIdx
                                                )
                                            )
                                        }.onFailure { err ->
                                            Toast.makeText(
                                                this@MainActivity,
                                                err.localizedMessage ?: "Unable to open ${item.name}",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                    ExplorerFileKind.AUDIO -> {
                                        val audioUri = Uri.fromFile(targetFile)
                                        val title = item.name.substringBeforeLast('.').ifBlank { item.name }
                                        PerfTrace.beginTapToFirstFrame()
                                        runCatching {
                                            startActivity(
                                                PlayerActivity.createIntent(
                                                    context = this@MainActivity,
                                                    uri = audioUri,
                                                    title = title
                                                )
                                            )
                                        }.onFailure { err ->
                                            Toast.makeText(
                                                this@MainActivity,
                                                err.localizedMessage ?: "Unable to open ${item.name}",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                    else -> {
                                        runCatching {
                                            val contentUri = FileProvider.getUriForFile(
                                                this@MainActivity,
                                                "${BuildConfig.APPLICATION_ID}.fileprovider",
                                                targetFile
                                            )
                                            val mime = mediaRepository.mimeTypeForExplorerFile(item)
                                            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                                setDataAndType(contentUri, mime)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            startActivity(Intent.createChooser(viewIntent, "Open ${item.name}"))
                                        }.onFailure { err ->
                                            Toast.makeText(
                                                this@MainActivity,
                                                err.localizedMessage ?: "No app found to open ${item.name}",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                }
                            },
                            onShareExplorerFile = { item: ExplorerFileItem ->
                                runCatching {
                                    val targetFile = java.io.File(item.path)
                                    val contentUri = item.matchedVideo?.uri?.takeIf { it.scheme == "content" }
                                        ?: FileProvider.getUriForFile(
                                            this@MainActivity,
                                            "${BuildConfig.APPLICATION_ID}.fileprovider",
                                            targetFile
                                        )
                                    val mime = mediaRepository.mimeTypeForExplorerFile(item)
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = mime
                                        putExtra(Intent.EXTRA_STREAM, contentUri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    startActivity(Intent.createChooser(shareIntent, "Share ${item.name}"))
                                }.onFailure { err ->
                                    Toast.makeText(
                                        this@MainActivity,
                                        err.localizedMessage ?: "Cannot share ${item.name}",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            onDeleteExplorerFile = { item: ExplorerFileItem ->
                                val matched = item.matchedVideo
                                if (matched != null && settings.recycleBinEnabled) {
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            RecycleBinRepository.moveVideoToBin(applicationContext, matched)
                                        }
                                        res.onSuccess {
                                            recycleBinEntries = RecycleBinRepository.loadEntries(RecycleBinRepository.binRoot(applicationContext))
                                            Toast.makeText(this@MainActivity, "Moved to Recycle Bin", Toast.LENGTH_SHORT).show()
                                            refreshLibrary()
                                        }.onFailure { err ->
                                            Toast.makeText(this@MainActivity, err.localizedMessage ?: "Failed to move file", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                } else {
                                    val deleted = runCatching { java.io.File(item.path).delete() }.getOrDefault(false)
                                    if (deleted) {
                                        Toast.makeText(this@MainActivity, "Deleted ${item.name}", Toast.LENGTH_SHORT).show()
                                        refreshLibrary()
                                    } else {
                                        Toast.makeText(this@MainActivity, "Grant All Files Access or permission to delete", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            onChangeViewMode = { mode: LibraryViewMode ->
                                settingsRepository.updateSettings { it.copy(libraryViewMode = mode) }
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
                                val uris = videos.map { it.uri.toString() }
                                val titles = videos.map { it.title }
                                val idx = videos.indexOfFirst { it.uri == item.uri }.coerceAtLeast(0)
                                PlaylistHolder.set(uris, titles, idx)
                                if (jamSession?.active == true && jamSession.canChangeVideo) {
                                    jamCoordinator?.changeVideo(item.uri, item.title, item.durationMs)
                                    jamCoordinator?.enterPlayerInSession()
                                }
                                PerfTrace.beginTapToFirstFrame()
                                startActivity(
                                    PlayerActivity.createIntent(
                                        context = this@MainActivity,
                                        uri = item.uri,
                                        title = item.title,
                                        subtitleUri = item.subtitleUri,
                                        playlistUris = if (uris.size <= 100) ArrayList(uris) else null,
                                        playlistTitles = if (titles.size <= 100) ArrayList(titles) else null,
                                        startIndex = idx
                                    )
                                )
                            },
                            onPlayFolder = { folderItems ->
                                val first = folderItems.firstOrNull() ?: return@LibraryScreen
                                val uris = folderItems.map { it.uri.toString() }
                                val titles = folderItems.map { it.title }
                                PlaylistHolder.set(uris, titles, 0)
                                if (jamSession?.active == true && jamSession.canChangeVideo) {
                                    jamCoordinator?.changeVideo(first.uri, first.title, first.durationMs)
                                    jamCoordinator?.enterPlayerInSession()
                                }
                                startActivity(
                                    PlayerActivity.createIntent(
                                        context = this@MainActivity,
                                        uri = first.uri,
                                        title = first.title,
                                        subtitleUri = first.subtitleUri,
                                        playlistUris = if (uris.size <= 100) ArrayList(uris) else null,
                                        playlistTitles = if (titles.size <= 100) ArrayList(titles) else null,
                                        startIndex = 0
                                    )
                                )
                            },
                            onPlayDemoReel = {
                                scope.launch {
                                    val demo = DemoVideoGenerator.ensureDemoMediaExists(applicationContext)
                                    if (demo != null) {
                                        val (videoFile, srtFile) = demo
                                        val demoUri = Uri.fromFile(videoFile)
                                        if (jamSession?.active == true && jamSession.canChangeVideo) {
                                            jamCoordinator?.changeVideo(demoUri, "Reference Studio Reel")
                                            jamCoordinator?.enterPlayerInSession()
                                        }
                                        PerfTrace.beginTapToFirstFrame()
                                        startActivity(
                                            PlayerActivity.createIntent(
                                                context = this@MainActivity,
                                                uri = demoUri,
                                                title = "Reference Studio Reel",
                                                subtitleUri = Uri.fromFile(srtFile)
                                            )
                                        )
                                    } else {
                                        Toast.makeText(this@MainActivity, "Demo Reel unavailable on this device", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            onOpenSystemFile = { openSystemFilePicker() },
                            onOpenStreamUrl = { url ->
                                val normalized = PlaylistLinkDetector.normalizeStreamUrl(url) ?: url.trim()
                                val uri = runCatching { Uri.parse(normalized) }.getOrNull()
                                if (normalized.isBlank() || uri == null || uri.scheme.isNullOrBlank()) {
                                    Toast.makeText(this@MainActivity, "Enter a valid stream URL", Toast.LENGTH_SHORT).show()
                                } else {
                                    settingsRepository.addRecentStream(normalized)
                                    val title = uri.lastPathSegment?.takeIf { it.isNotBlank() } ?: "Network Stream"
                                    if (jamSession?.active == true && jamSession.isHost) {
                                        jamCoordinator?.changeVirtualVideo(title, 0L)
                                        jamCoordinator?.enterPlayerInSession()
                                    }
                                    startActivity(PlayerActivity.createIntent(this@MainActivity, uri, title))
                                }
                            },
                            onOpenTunerSettings = { showSettingsScreen = true },
                            networkServers = networkServers,
                            onSaveNetworkServer = { cfg, password ->
                                if (cfg.username.isNotBlank() || password.isNotEmpty()) {
                                    NetworkCredentialStore.storeCredential(
                                        applicationContext,
                                        cfg.id,
                                        cfg.username,
                                        password
                                    )
                                }
                                networkServers = NetworkServerRepository.saveServer(applicationContext, cfg)
                            },
                            onDeleteNetworkServer = { id ->
                                networkServers = NetworkServerRepository.deleteServer(applicationContext, id)
                            },
                            onDiscoverNetworkServers = {
                                NetworkDiscoveryClient.discoverLanServers(applicationContext)
                            },
                            onBrowseNetworkServer = { srv, pathOrId ->
                                NetworkShareClients.browseServer(applicationContext, srv, pathOrId)
                            },
                            onPlayNetworkStream = { title, streamUrl ->
                                startActivity(PlayerActivity.createIntent(this@MainActivity, Uri.parse(streamUrl), title))
                            },
                            onMoveToPrivateFolder = { item ->
                                lifecycleScope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        PrivateFolderVault.moveUriIntoVault(
                                            context = applicationContext,
                                            uri = item.uri,
                                            title = item.title,
                                            durationMs = item.durationMs
                                        )
                                    }
                                    res.onSuccess { moveRes ->
                                        privateVaultEntries = PrivateFolderVault.listEntries(applicationContext)
                                        if (!moveRes.sourceDeletedDirectly && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && item.uri.scheme == "content") {
                                            runCatching {
                                                val pi = MediaStore.createDeleteRequest(contentResolver, listOf(item.uri))
                                                deleteRequestLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                                            }
                                        }
                                        Toast.makeText(this@MainActivity, "Moved to Private folder", Toast.LENGTH_SHORT).show()
                                        refreshLibrary()
                                    }.onFailure { err ->
                                        Toast.makeText(this@MainActivity, err.localizedMessage ?: "Failed to move file", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            privateVaultEntries = privateVaultEntries,
                            privateVaultUnlocked = privateVaultUnlocked,
                            privateVaultAuthError = privateVaultAuthError,
                            onUnlockPrivateVault = { triggerPrivateVaultAuth() },
                            onLockPrivateVault = {
                                privateVaultUnlocked = false
                                privateVaultAuthError = null
                            },
                            onLoadPrivateThumbnail = { entryId ->
                                PrivateFolderVault.loadDecryptedThumbnail(applicationContext, entryId)
                            },
                            onPlayPrivateEntry = { entry ->
                                val file = PrivateFolderVault.mediaFileFor(PrivateFolderVault.vaultRoot(applicationContext), entry)
                                startActivity(PlayerActivity.createIntent(this@MainActivity, Uri.fromFile(file), entry.title))
                            },
                            onRestorePrivateEntry = { entryId ->
                                PrivateFolderVault.restoreEntryToFolder(applicationContext, entryId)
                                privateVaultEntries = PrivateFolderVault.listEntries(applicationContext)
                                refreshLibrary()
                            },
                            onDeletePrivateEntry = { entryId ->
                                PrivateFolderVault.deleteEntry(applicationContext, entryId)
                                privateVaultEntries = PrivateFolderVault.listEntries(applicationContext)
                            },
                            recycleBinEntries = recycleBinEntries,
                            recycleBinEnabled = settings.recycleBinEnabled,
                            recycleBinRetentionDays = settings.recycleBinRetentionDays,
                            onMoveToRecycleBin = { item ->
                                scope.launch {
                                    val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        RecycleBinRepository.moveVideoToBin(applicationContext, item)
                                    }
                                    res.onSuccess { moveRes ->
                                        recycleBinEntries = RecycleBinRepository.loadEntries(RecycleBinRepository.binRoot(applicationContext))
                                        if (!moveRes.sourceDeletedDirectly && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && item.uri.scheme == "content") {
                                            runCatching {
                                                val pi = MediaStore.createDeleteRequest(contentResolver, listOf(item.uri))
                                                deleteRequestLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                                            }
                                        }
                                        Toast.makeText(this@MainActivity, "Moved to Recycle Bin", Toast.LENGTH_SHORT).show()
                                        refreshLibrary()
                                    }.onFailure { err ->
                                        Toast.makeText(this@MainActivity, err.localizedMessage ?: "Failed to move to Recycle Bin", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            onRestoreRecycleEntry = { entryId ->
                                scope.launch {
                                    val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        RecycleBinRepository.restoreEntry(applicationContext, entryId)
                                    }
                                    recycleBinEntries = RecycleBinRepository.loadEntries(RecycleBinRepository.binRoot(applicationContext))
                                    res.onSuccess {
                                        Toast.makeText(this@MainActivity, "Restored to library", Toast.LENGTH_SHORT).show()
                                        refreshLibrary()
                                    }.onFailure { err ->
                                        Toast.makeText(this@MainActivity, err.localizedMessage ?: "Restore failed", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            onDeleteRecycleForever = { entryId ->
                                scope.launch {
                                    val updated = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        val root = RecycleBinRepository.binRoot(applicationContext)
                                        RecycleBinRepository.deleteForever(root, entryId)
                                        RecycleBinRepository.loadEntries(root)
                                    }
                                    recycleBinEntries = updated
                                }
                            },
                            onEmptyRecycleBin = {
                                scope.launch {
                                    val count = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        RecycleBinRepository.emptyBin(RecycleBinRepository.binRoot(applicationContext))
                                    }
                                    recycleBinEntries = emptyList()
                                    Toast.makeText(this@MainActivity, "Emptied Recycle Bin ($count items)", Toast.LENGTH_SHORT).show()
                                }
                            },
                            excludedFolderPaths = settings.excludedFolderPaths,
                            onExcludeFolders = { folderPaths ->
                                settingsRepository.updateSettings { cur ->
                                    cur.copy(excludedFolderPaths = cur.excludedFolderPaths + folderPaths)
                                }
                                Toast.makeText(this@MainActivity, "Excluded ${folderPaths.size} folder(s)", Toast.LENGTH_SHORT).show()
                            },
                            onToggleHideFolders = { folderPaths ->
                                scope.launch {
                                    val (toggled, hid) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        val dirs = folderPaths.map { java.io.File(it) }.filter { it.isDirectory }
                                        val allHidden = dirs.isNotEmpty() && dirs.all { java.io.File(it, ".nomedia").exists() }
                                        var count = 0
                                        dirs.forEach { dir ->
                                            val marker = java.io.File(dir, ".nomedia")
                                            val ok = if (allHidden) {
                                                marker.exists() && marker.delete()
                                            } else {
                                                marker.exists() || runCatching { marker.createNewFile() }.getOrDefault(false)
                                            }
                                            if (ok) count++
                                        }
                                        count to !allHidden
                                    }
                                    refreshLibrary()
                                    val verb = if (hid) "Hid" else "Unhid"
                                    Toast.makeText(this@MainActivity, "$verb $toggled folder(s)", Toast.LENGTH_SHORT).show()
                                }
                            },
                            statusSnapshot = statusSnapshot,
                            statusScanning = statusScanning,
                            onRefreshStatuses = { refreshStatusAndHidden() },
                            onGrantStatusFolder = {
                                statusFolderTreeLauncher.launch(StatusSaverRepository.buildWhatsAppStatusesInitialUri())
                            },
                            onSaveStatus = { st ->
                                scope.launch(Dispatchers.IO) {
                                    val res = StatusSaverRepository.saveStatusItem(applicationContext, st)
                                    withContext(Dispatchers.Main) {
                                        res.onSuccess {
                                            Toast.makeText(this@MainActivity, "Saved ${st.name}", Toast.LENGTH_SHORT).show()
                                            refreshStatusAndHidden()
                                            refreshLibrary()
                                        }.onFailure { err ->
                                            Toast.makeText(this@MainActivity, err.localizedMessage ?: "Save failed", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            },
                            onSaveAllStatuses = {
                                scope.launch(Dispatchers.IO) {
                                    var savedCount = 0
                                    statusSnapshot.statuses.filterNot { it.alreadySaved }.forEach { st ->
                                        if (StatusSaverRepository.saveStatusItem(applicationContext, st).isSuccess) {
                                            savedCount++
                                        }
                                    }
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(this@MainActivity, "Saved $savedCount status item(s)", Toast.LENGTH_SHORT).show()
                                        refreshStatusAndHidden()
                                        refreshLibrary()
                                    }
                                }
                            },
                            onPlayStatusVideo = { st ->
                                startActivity(PlayerActivity.createIntent(this@MainActivity, st.uri, st.name))
                            },
                            onPlayHiddenVideo = { hidden ->
                                startActivity(PlayerActivity.createIntent(this@MainActivity, Uri.fromFile(java.io.File(hidden.path)), hidden.name))
                            },
                            onUnhideHiddenFolder = { hidden ->
                                if (StatusSaverRepository.unhideFolder(hidden.folderPath)) {
                                    Toast.makeText(this@MainActivity, "Removed .nomedia from folder", Toast.LENGTH_SHORT).show()
                                    refreshStatusAndHidden()
                                    refreshLibrary()
                                } else {
                                    Toast.makeText(this@MainActivity, "Could not unhide folder", Toast.LENGTH_SHORT).show()
                                }
                            },
                            sharedLinkUrl = pendingSharedLinkUrl,
                            onConsumeSharedLinkUrl = { pendingSharedLinkUrl = null },
                            downloaderInspecting = downloaderInspecting,
                            downloaderInspection = downloaderInspection,
                            downloaderError = downloaderError,
                            downloadJobs = downloadJobs,
                            onInspectDownloadLink = { linkUrl ->
                                downloaderInspecting = true
                                downloaderError = null
                                scope.launch {
                                    val res = linkDownloadManager.inspectUrl(linkUrl, settings.httpUserAgent)
                                    downloaderInspecting = false
                                    res.onSuccess {
                                        downloaderInspection = it
                                    }.onFailure { err ->
                                        downloaderError = err.localizedMessage ?: "Inspection failed"
                                    }
                                }
                            },
                            onDismissInspection = { downloaderInspection = null },
                            onEnqueueLinkDownload = { dlUrl, dlTitle, dlQuality ->
                                linkDownloadManager.enqueueDownload(
                                    url = dlUrl,
                                    titleHint = dlTitle,
                                    quality = dlQuality,
                                    userAgent = settings.httpUserAgent,
                                    onCompleted = {
                                        Toast.makeText(this@MainActivity, "Download completed", Toast.LENGTH_SHORT).show()
                                        refreshLibrary()
                                    }
                                )
                            },
                            onEnqueueLinkDownloadWithOptions = { opts: DownloadRequestOptions ->
                                linkDownloadManager.enqueueDownload(
                                    options = opts,
                                    userAgent = settings.httpUserAgent,
                                    onCompleted = {
                                        val label = when {
                                            opts.assetKind == com.playx.player.download.MediaAssetKind.IMAGE -> "Image saved to Pictures/GX-Downloads"
                                            opts.assetKind == com.playx.player.download.MediaAssetKind.FILE -> "File saved to Download/GX-Downloads"
                                            opts.mode == com.playx.player.download.DownloadMode.AUDIO_ONLY -> "Audio saved to Music/GX-Downloads"
                                            else -> "Download completed"
                                        }
                                        Toast.makeText(this@MainActivity, label, Toast.LENGTH_SHORT).show()
                                        refreshLibrary()
                                    }
                                )
                            },
                            onOpenStreamWithOptions = { streamUrl, streamTitle, audioUrl, headers, startPosMs ->
                                settingsRepository.addRecentStream(streamUrl)
                                val uri = Uri.parse(streamUrl)
                                val resolvedTitle = streamTitle.ifBlank {
                                    uri.lastPathSegment?.takeIf { it.isNotBlank() } ?: "Network Stream"
                                }
                                if (jamSession?.active == true && jamSession.isHost) {
                                    jamCoordinator?.changeVirtualVideo(resolvedTitle, 0L)
                                    jamCoordinator?.enterPlayerInSession()
                                }
                                startActivity(
                                    PlayerActivity.createIntent(
                                        context = this@MainActivity,
                                        uri = uri,
                                        title = resolvedTitle,
                                        startPositionMs = startPosMs,
                                        audioUri = audioUrl?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) },
                                        httpHeaders = headers
                                    )
                                )
                            },
                            onInspectStreamLink = { streamUrl, ua ->
                                linkDownloadManager.inspectUrl(streamUrl, ua)
                            },
                            onOpenStreamPlaylist = { uris, titles, startIdx ->
                                val safeIdx = startIdx.coerceIn(0, (uris.size - 1).coerceAtLeast(0))
                                val firstUriStr = uris.getOrNull(safeIdx)
                                if (!firstUriStr.isNullOrBlank()) {
                                    settingsRepository.addRecentStream(firstUriStr)
                                    val uri = Uri.parse(firstUriStr)
                                    val resolvedTitle = titles.getOrNull(safeIdx)?.ifBlank { "Network Stream" } ?: "Network Stream"
                                    PlaylistHolder.set(uris, titles, safeIdx)
                                    if (jamSession?.active == true && jamSession.isHost) {
                                        jamCoordinator?.changeVirtualVideo(resolvedTitle, 0L)
                                        jamCoordinator?.enterPlayerInSession()
                                    }
                                    startActivity(
                                        PlayerActivity.createIntent(
                                            context = this@MainActivity,
                                            uri = uri,
                                            title = resolvedTitle,
                                            playlistUris = if (uris.size <= 100) ArrayList(uris) else null,
                                            playlistTitles = if (titles.size <= 100) ArrayList(titles) else null,
                                            startIndex = safeIdx
                                        )
                                    )
                                }
                            },
                            onPlayDownloadedUri = { uri, title ->
                                val mime = contentResolver.getType(uri).orEmpty()
                                if (mime.isBlank() || mime.startsWith("video/") || mime.startsWith("audio/")) {
                                    startActivity(PlayerActivity.createIntent(this@MainActivity, uri, title))
                                } else {
                                    val viewIntent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                        setDataAndType(uri, mime)
                                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    runCatching { startActivity(viewIntent) }.onFailure {
                                        Toast.makeText(this@MainActivity, "Saved: $title", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            onCancelDownloadJob = { id -> linkDownloadManager.cancelJob(id) },
                            onRemoveDownloadJob = { id -> linkDownloadManager.removeJob(id) },
                            onSearchTranscripts = { q ->
                                TranscriptSearchIndex.searchIndex(applicationContext, q)
                            },
                            onOpenTranscriptHit = { hit ->
                                startActivity(
                                    PlayerActivity.createIntent(
                                        context = this@MainActivity,
                                        uri = Uri.parse(hit.videoUri),
                                        title = hit.videoTitle,
                                        startPositionMs = hit.timestampMs
                                    )
                                )
                            },
                            jamAvailable = jamAvailable,
                            jamActive = jamSession?.active == true,
                            jamIsHost = jamSession?.isHost == true,
                            jamFriends = mainFriendsList,
                            onStartJam = {
                                maybeRequestJamNotifications()
                                if (jamPhase == JamUiPhase.InSession) {
                                    showActiveSessionSheet = true
                                } else {
                                    showHostPickerSheet = true
                                }
                            },
                            onStartJamLink = if (jamAvailable) { rawUrl ->
                                maybeRequestJamNotifications()
                                if (jamPhase == JamUiPhase.InSession) {
                                    jamCoordinator?.changeLinkVideo(rawUrl)
                                } else {
                                    jamCoordinator?.startHostingLink(
                                        displayName = settings.jamDisplayName,
                                        rawUrl = rawUrl,
                                        relayOnly = settings.jamRelayOnly
                                    )
                                    if (settings.jamDefaultHostOnly) {
                                        jamCoordinator?.setControlMode(JamControlMode.HOST_ONLY)
                                    }
                                }
                            } else null,
                            onJoinJam = {
                                maybeRequestJamNotifications()
                                if (jamPhase == JamUiPhase.InSession) {
                                    showActiveSessionSheet = true
                                } else {
                                    showJoinSheet = true
                                }
                            },
                            onScanJamQr = {
                                maybeRequestJamNotifications()
                                if (jamPhase == JamUiPhase.InSession) {
                                    showActiveSessionSheet = true
                                } else {
                                    showScanQrSheet = true
                                }
                            },
                            onInviteJamFriend = { friend ->
                                maybeRequestJamNotifications()
                                invitingFriend = friend
                            },
                            onCheckPendingJamInvites = {
                                scope.launch(Dispatchers.IO) {
                                    JamFirebaseMessagingService.fetchDecryptAndNotify(applicationContext)
                                }
                            },
                            onOpenJamFriends = {
                                maybeRequestJamNotifications()
                                showFriendsSheet = true
                                scope.launch(Dispatchers.IO) {
                                    JamFirebaseMessagingService.fetchDecryptAndNotify(applicationContext)
                                }
                            }
                        )
                    }
                }

                if (showHostPickerSheet && jamPhase == JamUiPhase.Idle) {
                    JamModalSheet(
                        title = "Start a GX Jam",
                        subtitle = "Pick the local video you want to watch together",
                        onDismiss = { showHostPickerSheet = false }
                    ) {
                        JamGuestVideoPickerContent(
                            videos = videos,
                            showLighterCopyOption = true,
                            onPickVideo = { video ->
                                showHostPickerSheet = false
                                jamCoordinator?.startHosting(
                                    settings.jamDisplayName,
                                    video.uri,
                                    video.title,
                                    video.durationMs,
                                    relayOnly = settings.jamRelayOnly,
                                    hostStreamEnabled = settings.jamHostStreamEnabled
                                )
                                if (settings.jamDefaultHostOnly) {
                                    jamCoordinator?.setControlMode(JamControlMode.HOST_ONLY)
                                }
                            },
                            onPickVideoWithOptions = { video, makeLighterCopy ->
                                showHostPickerSheet = false
                                jamCoordinator?.startHostingWithOptionalLighterCopy(
                                    displayName = settings.jamDisplayName,
                                    videoUri = video.uri,
                                    videoTitle = video.title,
                                    durationHintMs = video.durationMs,
                                    relayOnly = settings.jamRelayOnly,
                                    hostStreamEnabled = settings.jamHostStreamEnabled,
                                    makeLighterCopy = makeLighterCopy
                                )
                                if (settings.jamDefaultHostOnly) {
                                    jamCoordinator?.setControlMode(JamControlMode.HOST_ONLY)
                                }
                            },
                            onPickSystemFile = {
                                showHostPickerSheet = false
                                jamSystemFilePicker.launch(arrayOf("video/*"))
                            },
                            onStartWithLink = { rawUrl ->
                                showHostPickerSheet = false
                                jamCoordinator?.startHostingLink(
                                    displayName = settings.jamDisplayName,
                                    rawUrl = rawUrl,
                                    relayOnly = settings.jamRelayOnly
                                )
                                if (settings.jamDefaultHostOnly) {
                                    jamCoordinator?.setControlMode(JamControlMode.HOST_ONLY)
                                }
                            },
                            onCancel = { showHostPickerSheet = false }
                        )
                    }
                }

                if (showJoinSheet && jamPhase == JamUiPhase.Idle) {
                    JamModalSheet(
                        title = "Join GX Jam",
                        subtitle = "Enter the 12-character code or scan the host's QR",
                        onDismiss = {
                            showJoinSheet = false
                            pendingDeepLinkCode = null
                        }
                    ) {
                        JamJoinSheetContent(
                            initialCode = pendingDeepLinkCode.orEmpty(),
                            initialDisplayName = settings.jamDisplayName,
                            initialRelayOnly = settings.jamRelayOnly,
                            onJoin = { code, name, relayOnly ->
                                showJoinSheet = false
                                pendingDeepLinkCode = null
                                val cleanName = name.trim().ifBlank { settings.jamDisplayName }
                                settingsRepository.updateSettings {
                                    it.copy(jamRelayOnly = relayOnly, jamDisplayName = cleanName)
                                }
                                jamCoordinator?.joinByCode(code, cleanName, relayOnly = relayOnly)
                            },
                            onCancel = {
                                showJoinSheet = false
                                pendingDeepLinkCode = null
                            }
                        )
                    }
                }

                if (showScanQrSheet && jamAvailable && jamPhase == JamUiPhase.Idle) {
                    JamModalSheet(
                        title = "Scan QR code",
                        subtitle = "Point the camera at the host's party code",
                        onDismiss = { showScanQrSheet = false }
                    ) {
                        JamQrScannerBox(
                            onCodeScanned = { raw ->
                                val code = extractJamCodeFromDeepLinkOrText(raw)
                                showScanQrSheet = false
                                if (code.length == 12) {
                                    pendingDeepLinkCode = code
                                    showJoinSheet = true
                                } else {
                                    Toast.makeText(
                                        this@MainActivity,
                                        "No valid watch party code found",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            onClose = {
                                showScanQrSheet = false
                                showJoinSheet = true
                            }
                        )
                    }
                }

                if (showFriendsSheet && jamAvailable) {
                    val repo = jamCoordinator?.friendRepository
                    val friendsList = mainFriendsList
                    var myIdentity by remember { mutableStateOf<com.playx.player.jam.crypto.JamPublicIdentity?>(null) }
                    LaunchedEffect(repo) {
                        myIdentity = if (repo == null) null else withContext(Dispatchers.IO) {
                            runCatching { repo.getPublicIdentity() }.getOrNull()
                        }
                    }
                    val myVerifyQr = remember(myIdentity, repo) {
                        if (myIdentity == null || repo == null) "" else runCatching { repo.buildVerificationQrPayload() }.getOrDefault("")
                    }
                    JamModalSheet(
                        title = "Friends",
                        subtitle = "End-to-end encrypted direct Jam invites",
                        onDismiss = { showFriendsSheet = false }
                    ) {
                        JamFriendsSheetContent(
                            myIdentity = myIdentity,
                            myVerifyQrPayload = myVerifyQr,
                            friends = friendsList,
                            safetyNumberProvider = { friend ->
                                runCatching { repo?.computeFormattedSafetyNumber(friend.edPubHex).orEmpty() }.getOrDefault("")
                            },
                            onInviteFriend = { friend ->
                                showFriendsSheet = false
                                invitingFriend = friend
                            },
                            onCheckPendingInvites = {
                                scope.launch(Dispatchers.IO) {
                                    JamFirebaseMessagingService.fetchDecryptAndNotify(applicationContext)
                                }
                            },
                            onVerifyFriendByQr = { friendId, scanned ->
                                val ok = kotlinx.coroutines.runBlocking {
                                    repo?.verifyByQrPayload(friendId, scanned) ?: false
                                }
                                ok
                            },
                            onToggleVerified = { friendId, v ->
                                scope.launch { repo?.setVerified(friendId, v) }
                            },
                            onRenameFriend = { friendId, name ->
                                scope.launch { repo?.renameFriend(friendId, name) }
                            },
                            onToggleBlocked = { friendId, blocked ->
                                scope.launch { repo?.setBlocked(friendId, blocked) }
                            },
                            onRemoveFriend = { friendId ->
                                scope.launch { repo?.removeFriend(friendId) }
                            },
                            watchHistoryProvider = { friendId ->
                                repo?.observeWatchHistory(friendId) ?: flowOf(emptyList())
                            },
                            onWatchAgain = { friend, entry ->
                                showFriendsSheet = false
                                val parsedUri = entry.videoUri.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
                                val matchedVideo = videos.firstOrNull {
                                    (parsedUri != null && it.uri == parsedUri) || it.title == entry.videoTitle
                                }
                                val launchUri = matchedVideo?.uri ?: parsedUri
                                if (launchUri != null && jamPhase == JamUiPhase.Idle) {
                                    jamCoordinator?.inviteFriend(
                                        friend = friend,
                                        displayName = settings.jamDisplayName,
                                        videoUri = launchUri,
                                        videoTitle = matchedVideo?.title ?: entry.videoTitle,
                                        durationHintMs = matchedVideo?.durationMs ?: entry.durationMs,
                                        relayOnly = settings.jamRelayOnly,
                                        hostStreamEnabled = settings.jamHostStreamEnabled
                                    )
                                } else {
                                    invitingFriend = friend
                                }
                            },
                            onClose = { showFriendsSheet = false }
                        )
                    }
                }

                val targetFriend = invitingFriend
                if (targetFriend != null && jamPhase == JamUiPhase.Idle) {
                    JamModalSheet(
                        title = "Invite ${targetFriend.displayName}",
                        subtitle = "Pick a video to start a Watch Party",
                        onDismiss = { invitingFriend = null }
                    ) {
                        JamGuestVideoPickerContent(
                            videos = videos,
                            onPickVideo = { video ->
                                invitingFriend = null
                                jamCoordinator?.inviteFriend(
                                    friend = targetFriend,
                                    displayName = settings.jamDisplayName,
                                    videoUri = video.uri,
                                    videoTitle = video.title,
                                    durationHintMs = video.durationMs,
                                    relayOnly = settings.jamRelayOnly,
                                    hostStreamEnabled = settings.jamHostStreamEnabled
                                )
                                if (settings.jamDefaultHostOnly) {
                                    jamCoordinator?.setControlMode(JamControlMode.HOST_ONLY)
                                }
                            },
                            onPickSystemFile = {
                                pendingSystemFileInviteFriend = targetFriend
                                invitingFriend = null
                                jamSystemFilePicker.launch(arrayOf("video/*"))
                            },
                            onCancel = { invitingFriend = null }
                        )
                    }
                }

                val incomingInvite = pendingFriendInvite
                if (incomingInvite != null && jamPhase == JamUiPhase.Idle) {
                    JamModalSheet(
                        title = "Jam Invite",
                        subtitle = "Verified friend invite",
                        onDismiss = {
                            JamFirebaseMessagingService.dismissInviteNotification(this@MainActivity)
                            JamInviteBus.clear(incomingInvite.inviteId)
                        }
                    ) {
                        JamIncomingInviteContent(
                            invite = incomingInvite,
                            onAccept = {
                                JamFirebaseMessagingService.dismissInviteNotification(this@MainActivity)
                                JamInviteBus.clear(incomingInvite.inviteId)
                                jamCoordinator?.acceptFriendInvite(
                                    invite = incomingInvite,
                                    displayName = settings.jamDisplayName,
                                    relayOnly = settings.jamRelayOnly
                                )
                            },
                            onDecline = {
                                JamFirebaseMessagingService.dismissInviteNotification(this@MainActivity)
                                JamInviteBus.clear(incomingInvite.inviteId)
                                jamCoordinator?.declineFriendInvite(incomingInvite)
                            }
                        )
                    }
                }

                when (val jp = jamPhase) {
                    is JamUiPhase.TranscodingLighterCopy -> {
                        JamModalSheet(
                            title = "Preparing 720p Copy",
                            subtitle = "Transcoding lighter H.264 stream",
                            onDismiss = { jamCoordinator?.cancelLighterCopyTranscode() }
                        ) {
                            JamTranscodingProgressContent(
                                movieTitle = jp.movieTitle,
                                progressPercent = jp.progressPercent,
                                onCancel = { jamCoordinator?.cancelLighterCopyTranscode() }
                            )
                        }
                    }
                    is JamUiPhase.CreatingRoom -> {
                        JamModalSheet(title = "Creating Jam", subtitle = "Allocating private room & hashing video", onDismiss = { jamCoordinator?.leaveOrEndSession() }) {
                            JamProgressContent("Setting up end-to-end encrypted room…") {
                                jamCoordinator?.leaveOrEndSession()
                            }
                        }
                    }
                    is JamUiPhase.Connecting -> {
                        JamModalSheet(title = "Joining Jam", subtitle = "Setting up encrypted connection", onDismiss = { jamCoordinator?.leaveOrEndSession() }) {
                            JamProgressContent("Authenticating code & opening peer channel…") {
                                jamCoordinator?.leaveOrEndSession()
                            }
                        }
                    }
                    is JamUiPhase.HostingLobby -> {
                        JamModalSheet(
                            title = "GX Jam Lobby",
                            subtitle = "Share this code with up to 7 people",
                            badgeText = "HOST",
                            badgeHighlighted = true,
                            onDismiss = { }
                        ) {
                            JamHostLobbySheetContent(
                                phase = jp,
                                sessionState = jamSession ?: com.playx.player.jam.domain.JamSessionState(),
                                onStartWatching = {
                                    val linkTarget = jamCoordinator?.enterPlayerLinkTarget()
                                    if (linkTarget != null) {
                                        startActivity(
                                            PlayerActivity.createIntent(
                                                this@MainActivity,
                                                linkTarget.streamUri,
                                                linkTarget.title,
                                                audioUri = linkTarget.audioUri,
                                                httpHeaders = linkTarget.httpHeaders
                                            )
                                        )
                                    } else {
                                        val pair = jamCoordinator?.enterPlayerInSession()
                                        if (pair != null) {
                                            startActivity(PlayerActivity.createIntent(this@MainActivity, pair.first, pair.second))
                                        }
                                    }
                                },
                                onEndJam = { jamCoordinator?.leaveOrEndSession() },
                                onChangeVideo = { jamSystemFilePicker.launch(arrayOf("video/*")) }
                            )
                        }
                    }
                    is JamUiPhase.JoiningPreview -> {
                        val isWebLink = jp.externalUrl.isNotBlank()
                        val autoLocal = !isWebLink && jp.matchedLocalUri != null
                        val autoStream = !isWebLink && jp.matchedLocalUri == null && jp.streamSupported && !jp.streamLimitReached
                        LaunchedEffect(jp, isWebLink, autoLocal, autoStream) {
                            when {
                                isWebLink -> {
                                    val target = jamCoordinator?.resolveGuestLinkAndEnterSession()
                                    if (target != null) {
                                        startActivity(
                                            PlayerActivity.createIntent(
                                                this@MainActivity,
                                                target.streamUri,
                                                target.title,
                                                audioUri = target.audioUri,
                                                httpHeaders = target.httpHeaders
                                            )
                                        )
                                    }
                                }
                                autoLocal -> {
                                    jamCoordinator?.selectMatchedLocalCopyAndWatch()?.let { pair ->
                                        startActivity(PlayerActivity.createIntent(this@MainActivity, pair.first, pair.second))
                                    }
                                }
                                autoStream -> {
                                    jamCoordinator?.startModeBStream()?.let { pair ->
                                        startActivity(PlayerActivity.createIntent(this@MainActivity, pair.first, pair.second))
                                    }
                                }
                            }
                        }
                        if (isWebLink) {
                            JamModalSheet(
                                title = "Joining ${jp.hostName}'s jam",
                                subtitle = jp.platformLabel.ifBlank { "Web Link" },
                                onDismiss = { jamCoordinator?.leaveOrEndSession() }
                            ) {
                                JamProgressContent("Loading ${jp.movieTitle}…") {
                                    jamCoordinator?.leaveOrEndSession()
                                }
                            }
                        } else if (!autoLocal && !autoStream) {
                            JamModalSheet(
                                title = "Joining ${jp.hostName}'s jam",
                                subtitle = "End-to-end encrypted session",
                                onDismiss = { jamCoordinator?.leaveOrEndSession() }
                            ) {
                                JamJoiningPreviewContent(
                                    preview = jp,
                                    onWatchLocalCopy = {
                                        val pair = jamCoordinator?.selectMatchedLocalCopyAndWatch()
                                        if (pair != null) {
                                            startActivity(PlayerActivity.createIntent(this@MainActivity, pair.first, pair.second))
                                        }
                                    },
                                    onWatchHostStream = { dontAskWifi ->
                                        if (dontAskWifi && !settings.jamAutoStreamOnWifi) {
                                            settingsRepository.updateSettings { it.copy(jamAutoStreamOnWifi = true) }
                                        }
                                        val pair = jamCoordinator?.startModeBStream()
                                        if (pair != null) {
                                            startActivity(PlayerActivity.createIntent(this@MainActivity, pair.first, pair.second))
                                        }
                                    },
                                    onChooseAnotherFile = {
                                        jamCoordinator?.requestManualFilePicker()
                                    },
                                    onCancel = { jamCoordinator?.leaveOrEndSession() }
                                )
                            }
                        }
                    }
                    is JamUiPhase.NeedsVideoSelection -> {
                        val streamMeta = jamSession?.remoteStreamMeta
                        val streamBlockedReason = jamSession?.streamBlockedReason
                        JamModalSheet(title = "Pick your copy", subtitle = "Choose your local copy of the video to verify sync", onDismiss = { jamCoordinator?.leaveOrEndSession() }) {
                            JamGuestVideoPickerContent(
                                videos = videos,
                                onPickVideo = { v ->
                                    jamCoordinator?.selectGuestVideoAndVerify(v.uri, v.title, v.durationMs)
                                },
                                onPickSystemFile = { jamSystemFilePicker.launch(arrayOf("video/*")) },
                                remoteStreamMeta = streamMeta,
                                onStartHostStream = if (streamMeta != null && streamBlockedReason.isNullOrBlank()) {
                                    {
                                        val pair = jamCoordinator?.startModeBStream()
                                        if (pair != null) {
                                            startActivity(PlayerActivity.createIntent(this@MainActivity, pair.first, pair.second))
                                        }
                                    }
                                } else null,
                                streamBlockedReason = streamBlockedReason,
                                onCancel = { jamCoordinator?.leaveOrEndSession() }
                            )
                        }
                    }
                    is JamUiPhase.FileCheckReady -> {
                        JamModalSheet(title = "Video Sync Ready", subtitle = "Playback fingerprint verified", onDismiss = { jamCoordinator?.leaveOrEndSession() }) {
                            JamFileCheckContent(
                                phase = jp,
                                onContinuePlayback = {
                                    val pair = jamCoordinator?.enterPlayerInSession()
                                    if (pair != null) {
                                        startActivity(PlayerActivity.createIntent(this@MainActivity, pair.first, pair.second))
                                    }
                                },
                                onPickAnotherFile = {
                                    jamSystemFilePicker.launch(arrayOf("video/*"))
                                }
                            )
                        }
                    }
                    is JamUiPhase.Error -> {
                        JamModalSheet(title = "GX Jam", subtitle = "Session status", onDismiss = { jamCoordinator?.leaveOrEndSession() }) {
                            JamErrorContent(
                                error = jp,
                                onRetry = {
                                    jamCoordinator?.leaveOrEndSession()
                                    showJoinSheet = true
                                },
                                onDismiss = { jamCoordinator?.leaveOrEndSession() }
                            )
                        }
                    }
                    is JamUiPhase.InSession -> {
                        if (showActiveSessionSheet && jamSession != null) {
                            JamModalSheet(
                                title = "Active GX Jam",
                                subtitle = "A Jam session is currently active",
                                badgeText = if (jamSession.isHost) "HOST" else "SYNCED",
                                badgeHighlighted = jamSession.isHost,
                                onDismiss = { showActiveSessionSheet = false }
                            ) {
                                GravitPillButton(
                                    text = "Resume Player",
                                    onClick = {
                                        showActiveSessionSheet = false
                                        val linkTarget = jamCoordinator?.enterPlayerLinkTarget()
                                        if (linkTarget != null) {
                                            startActivity(
                                                PlayerActivity.createIntent(
                                                    this@MainActivity,
                                                    linkTarget.streamUri,
                                                    linkTarget.title,
                                                    audioUri = linkTarget.audioUri,
                                                    httpHeaders = linkTarget.httpHeaders
                                                )
                                            )
                                        } else {
                                            val pair = jamCoordinator?.enterPlayerInSession()
                                            if (pair != null) {
                                                startActivity(PlayerActivity.createIntent(this@MainActivity, pair.first, pair.second))
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(GxTokens.Spacing.s12))
                                JamSecurityDetailsContent(
                                    state = jamSession,
                                    onToggleControlMode = { mode -> jamCoordinator?.setControlMode(mode) },
                                    onInviteMore = { jamCoordinator?.inviteMore() },
                                    onSaveFriend = { peerId -> jamCoordinator?.requestSaveFriend(peerId) },
                                    onIgnoreFriend = { peerId -> jamCoordinator?.ignoreFriendRequest(peerId) },
                                    onLeaveOrEnd = {
                                        showActiveSessionSheet = false
                                        jamCoordinator?.leaveOrEndSession()
                                    },
                                    onSetPeerControl = { peerId, allowed -> jamCoordinator?.setPeerControl(peerId, allowed) },
                                    onToggleViewerVideoChange = { allowed -> jamCoordinator?.setAllowViewerVideoChange(allowed) },
                                    onChangeVideo = { jamSystemFilePicker.launch(arrayOf("video/*")) },
                                    onForceResync = { jamCoordinator?.forceResync() },
                                    onTogglePauseOnBuffer = { enabled -> jamCoordinator?.setPauseOnBuffer(enabled) },
                                    onKickPeer = { peerId -> jamCoordinator?.kickPeer(peerId) }
                                )
                            }
                        }
                    }
                    else -> {}
                }

                val jamSummary = jamCoordinator?.sessionSummary?.collectAsState()?.value
                if (jamSummary != null) {
                    JamModalSheet(
                        title = "Jam Ended",
                        subtitle = jamSummary.movieTitle,
                        onDismiss = { jamCoordinator?.dismissSessionSummary() }
                    ) {
                        JamEndOfJamSummaryContent(
                            summary = jamSummary,
                            onAcceptFriend = { participant -> jamCoordinator?.acceptFriendFromSummary(participant) },
                            onDone = { jamCoordinator?.dismissSessionSummary() }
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

                if (showSettingsRecycleBinSheet) {
                    RecycleBinSheet(
                        entries = recycleBinEntries,
                        retentionDays = settings.recycleBinRetentionDays,
                        onRestoreEntry = { entryId ->
                            scope.launch {
                                val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    RecycleBinRepository.restoreEntry(applicationContext, entryId)
                                }
                                recycleBinEntries = RecycleBinRepository.loadEntries(RecycleBinRepository.binRoot(applicationContext))
                                res.onSuccess {
                                    Toast.makeText(this@MainActivity, "Restored to library", Toast.LENGTH_SHORT).show()
                                    refreshLibrary()
                                }
                            }
                        },
                        onDeleteForever = { entryId ->
                            scope.launch {
                                val updated = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    val root = RecycleBinRepository.binRoot(applicationContext)
                                    RecycleBinRepository.deleteForever(root, entryId)
                                    RecycleBinRepository.loadEntries(root)
                                }
                                recycleBinEntries = updated
                            }
                        },
                        onEmptyBin = {
                            scope.launch {
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    RecycleBinRepository.emptyBin(RecycleBinRepository.binRoot(applicationContext))
                                }
                                recycleBinEntries = emptyList()
                            }
                        },
                        onDismiss = { showSettingsRecycleBinSheet = false }
                    )
                }

                if (showSettingsPrivateVaultSheet) {
                    PrivateFolderSheet(
                        unlocked = privateVaultUnlocked,
                        authError = privateVaultAuthError,
                        entries = privateVaultEntries,
                        onAuthenticate = { triggerPrivateVaultAuth() },
                        onLock = {
                            privateVaultUnlocked = false
                            privateVaultAuthError = null
                        },
                        onLoadThumbnailBytes = { entryId ->
                            PrivateFolderVault.loadDecryptedThumbnail(applicationContext, entryId)
                        },
                        onPlayEntry = { entry ->
                            showSettingsPrivateVaultSheet = false
                            val file = PrivateFolderVault.mediaFileFor(
                                PrivateFolderVault.vaultRoot(applicationContext),
                                entry
                            )
                            startActivity(
                                PlayerActivity.createIntent(
                                    this@MainActivity,
                                    Uri.fromFile(file),
                                    entry.title
                                )
                            )
                        },
                        onRestoreEntry = { entryId ->
                            PrivateFolderVault.restoreEntryToFolder(applicationContext, entryId)
                            privateVaultEntries = PrivateFolderVault.listEntries(applicationContext)
                            refreshLibrary()
                        },
                        onDeleteEntry = { entryId ->
                            PrivateFolderVault.deleteEntry(applicationContext, entryId)
                            privateVaultEntries = PrivateFolderVault.listEntries(applicationContext)
                        },
                        onDismiss = {
                            privateVaultUnlocked = false
                            privateVaultAuthError = null
                            showSettingsPrivateVaultSheet = false
                        }
                    )
                }

                availableLiveUpdate?.let { update ->
                    if (showLiveUpdateDialog) {
                        AppUpdateDialog(
                            update = update,
                            onPostpone = { AppUpdateManager.markVersionDismissed(applicationContext, update) },
                            onDismiss = { showLiveUpdateDialog = false }
                        )
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_BENCHMARK_SEED_COUNT = "extra_benchmark_seed_count"
        const val EXTRA_BENCHMARK_OPEN_VIDEOS_TAB = "extra_benchmark_open_videos_tab"
    }
}
