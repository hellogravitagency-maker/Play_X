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
import android.os.IBinder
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import com.playx.player.data.MediaRepository
import com.playx.player.data.SettingsRepository
import com.playx.player.jam.crypto.JamCrypto
import com.playx.player.jam.friends.FriendEntity
import com.playx.player.jam.friends.JamFirebaseMessagingService
import com.playx.player.jam.friends.JamInviteBus
import com.playx.player.jam.net.JamUiPhase
import com.playx.player.jam.ui.JamErrorContent
import com.playx.player.jam.ui.JamFileCheckContent
import com.playx.player.jam.ui.JamFriendsSheetContent
import com.playx.player.jam.ui.JamGuestVideoPickerContent
import com.playx.player.jam.ui.JamHostLobbySheetContent
import com.playx.player.jam.ui.JamIncomingInviteContent
import com.playx.player.jam.ui.JamJoinSheetContent
import com.playx.player.jam.ui.JamModalSheet
import com.playx.player.jam.ui.JamProgressContent
import com.playx.player.jam.ui.extractJamCodeFromDeepLinkOrText
import com.playx.player.model.AppThemeMode
import com.playx.player.model.LibraryDisplayMode
import com.playx.player.model.LibraryViewMode
import com.playx.player.model.SortOrder
import com.playx.player.model.VideoItem
import com.playx.player.player.PlaybackService
import com.playx.player.ui.components.GravitBentoCard
import com.playx.player.ui.components.GravitMotion
import com.playx.player.ui.components.GravitPillButton
import com.playx.player.ui.components.MediaPropertiesSheet
import com.playx.player.ui.components.rememberReduceMotion
import com.playx.player.ui.screens.LibraryScreen
import com.playx.player.ui.screens.SettingsScreen
import com.playx.player.ui.theme.GravitIsDark
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondary
import com.playx.player.ui.theme.PlayXTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var settingsRepository: SettingsRepository
    private lateinit var mediaRepository: MediaRepository
    private var playbackService by mutableStateOf<PlaybackService?>(null)
    private var serviceBound = false
    private var pendingDeepLinkCode by mutableStateOf<String?>(null)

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

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        settingsRepository = SettingsRepository(applicationContext)
        mediaRepository = MediaRepository(applicationContext, settingsRepository)
        handleIncomingIntent(intent)
        JamFirebaseMessagingService.syncCurrentFcmTokenAndRegisterMailbox(applicationContext)

        val bindIntent = Intent(this, PlaybackService::class.java).setAction(PlaybackService.ACTION_LOCAL_BIND)
        startService(Intent(this, PlaybackService::class.java))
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
                var showHostPickerSheet by remember { mutableStateOf(false) }
                var showJoinSheet by remember { mutableStateOf(false) }
                var showFriendsSheet by remember { mutableStateOf(false) }
                var invitingFriend by remember { mutableStateOf<FriendEntity?>(null) }
                val jamAvailable = remember { JamCrypto.isAvailable }
                val jamCoordinator = playbackService?.jamCoordinator
                val jamPhaseState = jamCoordinator?.phase?.collectAsState()
                val jamSessionFlowState = jamCoordinator?.sessionState?.collectAsState()
                val jamPhase = jamPhaseState?.value ?: JamUiPhase.Idle
                val jamSession = jamSessionFlowState?.value
                val pendingFriendInvite by JamInviteBus.pendingInvite.collectAsState()
                val friendsListState = remember(jamCoordinator) {
                    jamCoordinator?.friendRepository?.observeAllFriends()
                }?.collectAsState(initial = emptyList())
                val friendsList = friendsListState?.value ?: emptyList()

                LaunchedEffect(pendingDeepLinkCode) {
                    if (!pendingDeepLinkCode.isNullOrBlank() && jamAvailable) {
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
                        if (jamPhase is JamUiPhase.NeedsVideoSelection || jamPhase is JamUiPhase.FileCheckReady) {
                            coord.selectGuestVideoAndVerify(uri, title)
                        } else {
                            coord.startHosting(
                                "Host",
                                uri,
                                title,
                                relayOnly = settings.jamRelayOnly,
                                hostStreamEnabled = settings.jamHostStreamEnabled
                            )
                        }
                    }
                }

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

                DisposableEffect(this@MainActivity) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME && videos.isNotEmpty()) {
                            val resumeMap = settingsRepository.getAllResumePositions()
                            videos = videos.map { v ->
                                val nextResume = resumeMap[v.uri.toString()] ?: 0L
                                if (v.resumePositionMs == nextResume) v else v.copy(resumePositionMs = nextResume)
                            }
                        }
                    }
                    this@MainActivity.lifecycle.addObserver(observer)
                    onDispose {
                        this@MainActivity.lifecycle.removeObserver(observer)
                    }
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
                            lastPlayedUri = settings.lastPlayedUri,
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
                            onOpenTunerSettings = { showSettingsScreen = true },
                            jamAvailable = jamAvailable,
                            onStartJam = { showHostPickerSheet = true },
                            onJoinJam = { showJoinSheet = true },
                            onOpenJamFriends = {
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
                            onPickVideo = { video ->
                                showHostPickerSheet = false
                                jamCoordinator?.startHosting(
                                    "Host",
                                    video.uri,
                                    video.title,
                                    video.durationMs,
                                    relayOnly = settings.jamRelayOnly,
                                    hostStreamEnabled = settings.jamHostStreamEnabled
                                )
                            },
                            onPickSystemFile = {
                                showHostPickerSheet = false
                                jamSystemFilePicker.launch(arrayOf("video/*"))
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
                            initialRelayOnly = settings.jamRelayOnly,
                            onJoin = { code, name, relayOnly ->
                                showJoinSheet = false
                                pendingDeepLinkCode = null
                                settingsRepository.updateSettings { it.copy(jamRelayOnly = relayOnly) }
                                jamCoordinator?.joinByCode(code, name, relayOnly = relayOnly)
                            },
                            onCancel = {
                                showJoinSheet = false
                                pendingDeepLinkCode = null
                            }
                        )
                    }
                }

                if (showFriendsSheet && jamAvailable) {
                    val repo = jamCoordinator?.friendRepository
                    val myIdentity = remember(repo) { runCatching { repo?.getPublicIdentity() }.getOrNull() }
                    val myVerifyQr = remember(repo) { runCatching { repo?.buildVerificationQrPayload().orEmpty() }.getOrDefault("") }
                    JamModalSheet(
                        title = "Friends",
                        subtitle = "End-to-end encrypted Noise KK Jam invites",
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
                            onClose = { showFriendsSheet = false }
                        )
                    }
                }

                val targetFriend = invitingFriend
                if (targetFriend != null && jamPhase == JamUiPhase.Idle) {
                    JamModalSheet(
                        title = "Invite ${targetFriend.displayName}",
                        subtitle = "Pick a video to start a Noise KK Jam",
                        onDismiss = { invitingFriend = null }
                    ) {
                        JamGuestVideoPickerContent(
                            videos = videos,
                            onPickVideo = { video ->
                                invitingFriend = null
                                jamCoordinator?.inviteFriend(
                                    friend = targetFriend,
                                    displayName = "Host",
                                    videoUri = video.uri,
                                    videoTitle = video.title,
                                    durationHintMs = video.durationMs,
                                    relayOnly = settings.jamRelayOnly,
                                    hostStreamEnabled = settings.jamHostStreamEnabled
                                )
                            },
                            onPickSystemFile = {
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
                                    displayName = "Guest",
                                    relayOnly = settings.jamRelayOnly
                                )
                            },
                            onDecline = {
                                JamFirebaseMessagingService.dismissInviteNotification(this@MainActivity)
                                JamInviteBus.clear(incomingInvite.inviteId)
                            }
                        )
                    }
                }

                when (val jp = jamPhase) {
                    is JamUiPhase.CreatingRoom -> {
                        JamModalSheet(title = "Creating Jam", subtitle = "Allocating private room & hashing video", onDismiss = { jamCoordinator?.leaveOrEndSession() }) {
                            JamProgressContent("Setting up end-to-end encrypted room…") {
                                jamCoordinator?.leaveOrEndSession()
                            }
                        }
                    }
                    is JamUiPhase.Connecting -> {
                        JamModalSheet(title = "Joining Jam", subtitle = "Running SPAKE2 encrypted handshake", onDismiss = { jamCoordinator?.leaveOrEndSession() }) {
                            JamProgressContent("Authenticating code & opening peer channel…") {
                                jamCoordinator?.leaveOrEndSession()
                            }
                        }
                    }
                    is JamUiPhase.HostingLobby -> {
                        JamModalSheet(title = "GX Jam Lobby", subtitle = "Share this code with up to 7 people", onDismiss = { }) {
                            JamHostLobbySheetContent(
                                phase = jp,
                                sessionState = jamSession ?: com.playx.player.jam.domain.JamSessionState(),
                                onStartWatching = {
                                    val pair = jamCoordinator?.enterPlayerInSession()
                                    if (pair != null) {
                                        startActivity(PlayerActivity.createIntent(this@MainActivity, pair.first, pair.second))
                                    }
                                },
                                onEndJam = { jamCoordinator?.leaveOrEndSession() }
                            )
                        }
                    }
                    is JamUiPhase.NeedsVideoSelection -> {
                        val streamMeta = if (settings.jamHostStreamEnabled) jamSession?.remoteStreamMeta else null
                        JamModalSheet(title = "Pick your copy", subtitle = "Choose your local copy of the video to verify sync", onDismiss = { jamCoordinator?.leaveOrEndSession() }) {
                            JamGuestVideoPickerContent(
                                videos = videos,
                                onPickVideo = { v ->
                                    jamCoordinator?.selectGuestVideoAndVerify(v.uri, v.title, v.durationMs)
                                },
                                onPickSystemFile = { jamSystemFilePicker.launch(arrayOf("video/*")) },
                                remoteStreamMeta = streamMeta,
                                onStartHostStream = if (streamMeta != null) {
                                    {
                                        val pair = jamCoordinator?.startModeBStream()
                                        if (pair != null) {
                                            startActivity(PlayerActivity.createIntent(this@MainActivity, pair.first, pair.second))
                                        }
                                    }
                                } else null,
                                onCancel = { jamCoordinator?.leaveOrEndSession() }
                            )
                        }
                    }
                    is JamUiPhase.FileCheckReady -> {
                        JamModalSheet(title = "File Verification", subtitle = "Header/middle/tail SHA-256 fingerprint check", onDismiss = { jamCoordinator?.leaveOrEndSession() }) {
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
                    else -> {}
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
