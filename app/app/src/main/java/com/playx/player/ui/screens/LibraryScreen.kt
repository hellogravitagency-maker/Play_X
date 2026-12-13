package com.playx.player.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Velocity
import com.playx.player.BuildConfig
import com.playx.player.jam.friends.FriendEntity
import com.playx.player.model.ExplorerSubfolder
import com.playx.player.model.LibraryCategory
import com.playx.player.model.LibraryDisplayMode
import com.playx.player.model.LibraryViewMode
import com.playx.player.model.ProfileAvatarStyle
import com.playx.player.model.SmartPlaylist
import com.playx.player.model.SortOrder
import com.playx.player.model.StorageVolumeSummary
import com.playx.player.model.VideoFolder
import com.playx.player.model.VideoItem
import com.playx.player.model.filterSmartPlaylist
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import com.playx.player.data.HiddenAndStatusSnapshot
import com.playx.player.data.HiddenMediaItem
import com.playx.player.data.PrivateVaultEntry
import com.playx.player.data.RecycleBinEntry
import com.playx.player.data.StatusMediaItem
import com.playx.player.download.DownloadQuality
import com.playx.player.download.LinkDownloadJob
import com.playx.player.download.UrlInspectionResult
import com.playx.player.ui.components.LinkDownloaderSheet
import com.playx.player.ui.components.StatusSaverSheet
import com.playx.player.subtitles.TranscriptHit
import com.playx.player.network.DiscoveredServer
import com.playx.player.network.NetworkEntry
import com.playx.player.network.NetworkServerConfig
import com.playx.player.ui.components.AddNetworkServerSheet
import com.playx.player.ui.components.AppleSheetDragHandle
import com.playx.player.ui.components.NetworkShareBrowserSheet
import com.playx.player.ui.components.NetworkSharesSectionCard
import com.playx.player.ui.components.PrivateFolderSheet
import com.playx.player.ui.components.RecycleBinSheet
import com.playx.player.ui.components.formatTimeMs
import com.playx.player.ui.components.AppleVideoThumbnail
import com.playx.player.ui.components.GravitBentoCard
import com.playx.player.ui.components.GravitBrandBadge
import com.playx.player.ui.components.GravitBrandLockup
import com.playx.player.ui.components.GravitIconTile
import com.playx.player.ui.components.GravitMeshBackground
import com.playx.player.ui.components.GravitModalSheet
import com.playx.player.ui.components.GravitMonochromeSwitch
import com.playx.player.ui.components.GravitMotion
import com.playx.player.ui.components.GravitPillButton
import com.playx.player.ui.components.GravitProfileAvatar
import com.playx.player.ui.components.GravitSegmentedPill
import com.playx.player.ui.components.GravitSkeletonRow
import com.playx.player.ui.components.GravitTextField
import com.playx.player.ui.components.formatTimeMs
import com.playx.player.ui.components.gravitPressScale
import com.playx.player.ui.components.gravitSheetCardFill
import com.playx.player.ui.components.gravitThemedIcon
import com.playx.player.ui.components.gxDpadFocusable
import com.playx.player.ui.components.rememberReduceMotion
import com.playx.player.ui.theme.GravitAccent
import com.playx.player.ui.theme.GravitBorderSubtle
import com.playx.player.ui.theme.GravitElevated
import com.playx.player.ui.theme.GravitGlassOpaque
import com.playx.player.ui.theme.GravitIsDark
import com.playx.player.ui.theme.GravitPillFill
import com.playx.player.ui.theme.GravitPillText
import com.playx.player.ui.theme.GravitScrim
import com.playx.player.ui.theme.GravitSidebar
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondaryAccessible
import com.playx.player.ui.theme.GravitTitanium
import com.playx.player.ui.theme.GravitVoid
import com.playx.player.ui.theme.GxTokens
import com.playx.player.ui.theme.GxType
import com.playx.player.ui.theme.LocalGravitColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class LibraryRootTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    HOME("Home", Icons.Rounded.Home, Icons.Outlined.Home),
    VIDEOS("Videos", Icons.Rounded.VideoLibrary, Icons.Outlined.VideoLibrary),
    FOLDERS("Folders", Icons.Rounded.Folder, Icons.Outlined.Folder),
    TOGETHER("Together", Icons.Rounded.Group, Icons.Outlined.Group)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    videos: List<VideoItem>,
    folders: List<VideoFolder>,
    volumes: List<StorageVolumeSummary> = emptyList(),
    hasStoragePermission: Boolean,
    initialOpenVideosTab: Boolean = false,
    sortOrder: SortOrder,
    sortReversed: Boolean = false,
    foldersFirst: Boolean = true,
    isLoading: Boolean,
    libraryErrorMessage: String? = null,
    viewMode: LibraryViewMode = LibraryViewMode.LIST,
    displayMode: LibraryDisplayMode = LibraryDisplayMode.STANDARD,
    favoriteUris: Set<String> = emptySet(),
    lastPlayedUri: String? = null,
    recentStreams: List<String> = emptyList(),
    httpUserAgent: String = "GXPlayer/${BuildConfig.VERSION_NAME} (Android)",
    isDarkTheme: Boolean = true,
    showContinueWatching: Boolean = true,
    profileDisplayName: String = "Android",
    profileAvatarStyle: ProfileAvatarStyle = ProfileAvatarStyle.INITIALS,
    profileColorArgb: Long = 0L,
    availableUpdateVersion: String? = null,
    onOpenAvailableUpdate: () -> Unit = {},
    onToggleTheme: () -> Unit = {},
    onRequestPermission: () -> Unit,
    onRefresh: () -> Unit,
    onChangeSort: (SortOrder) -> Unit,
    onToggleSortDirection: () -> Unit = {},
    onToggleFoldersFirst: () -> Unit = {},
    onExplorerChildren: (String) -> Pair<List<ExplorerSubfolder>, List<VideoItem>> = { emptyList<ExplorerSubfolder>() to emptyList() },
    onChangeViewMode: (LibraryViewMode) -> Unit = {},
    onChangeDisplayMode: (LibraryDisplayMode) -> Unit = {},
    onCreateFolder: (String?, String) -> Unit = { _, _ -> },
    onToggleFavorite: (VideoItem) -> Unit = {},
    onUpdateHttpUserAgent: (String) -> Unit = {},
    onShareVideo: (VideoItem) -> Unit = {},
    onDeleteVideo: (VideoItem) -> Unit = {},
    onShowVideoInfo: (VideoItem) -> Unit = {},
    onPlayVideo: (VideoItem) -> Unit,
    onPlayFolder: (List<VideoItem>) -> Unit = {},
    onPlayDemoReel: () -> Unit = {},
    onOpenSystemFile: () -> Unit,
    onOpenStreamUrl: (String) -> Unit,
    onOpenTunerSettings: () -> Unit,
    jamAvailable: Boolean = false,
    jamActive: Boolean = false,
    jamIsHost: Boolean = false,
    jamFriends: List<FriendEntity> = emptyList(),
    onStartJam: () -> Unit = {},
    onJoinJam: () -> Unit = {},
    onScanJamQr: () -> Unit = {},
    onInviteJamFriend: (FriendEntity) -> Unit = {},
    onCheckPendingJamInvites: () -> Unit = {},
    onDiscoverNetworkServers: suspend () -> List<DiscoveredServer> = { emptyList() },
    onBrowseNetworkServer: suspend (NetworkServerConfig, String) -> Result<List<NetworkEntry>> = { _, _ -> Result.success(emptyList()) },
    networkServers: List<NetworkServerConfig>? = null,
    onSaveNetworkServer: (NetworkServerConfig, String) -> Unit = { _, _ -> },
    onDeleteNetworkServer: (String) -> Unit = {},
    onPlayNetworkStream: (title: String, streamUrl: String) -> Unit = { _, url -> onOpenStreamUrl(url) },
    onMoveToPrivateFolder: (VideoItem) -> Unit = {},
    privateVaultEntries: List<PrivateVaultEntry>? = null,
    privateVaultUnlocked: Boolean = false,
    privateVaultAuthError: String? = null,
    onUnlockPrivateVault: () -> Unit = {},
    onLockPrivateVault: () -> Unit = {},
    onLoadPrivateThumbnail: (String) -> ByteArray? = { null },
    onPlayPrivateEntry: (PrivateVaultEntry) -> Unit = {},
    onRestorePrivateEntry: (String) -> Unit = {},
    onDeletePrivateEntry: (String) -> Unit = {},
    recycleBinEntries: List<RecycleBinEntry>? = null,
    recycleBinEnabled: Boolean = true,
    recycleBinRetentionDays: Int = 30,
    onMoveToRecycleBin: (VideoItem) -> Unit = {},
    onRestoreRecycleEntry: (String) -> Unit = {},
    onDeleteRecycleForever: (String) -> Unit = {},
    onEmptyRecycleBin: () -> Unit = {},
    excludedFolderPaths: Set<String> = emptySet(),
    onExcludeFolders: (Set<String>) -> Unit = {},
    onToggleHideFolders: (Set<String>) -> Unit = {},
    statusSnapshot: HiddenAndStatusSnapshot = HiddenAndStatusSnapshot(),
    statusScanning: Boolean = false,
    onRefreshStatuses: () -> Unit = {},
    onGrantStatusFolder: () -> Unit = {},
    onSaveStatus: (StatusMediaItem) -> Unit = {},
    onSaveAllStatuses: () -> Unit = {},
    onPlayStatusVideo: (StatusMediaItem) -> Unit = {},
    onPlayHiddenVideo: (HiddenMediaItem) -> Unit = {},
    onUnhideHiddenFolder: (HiddenMediaItem) -> Unit = {},
    sharedLinkUrl: String? = null,
    onConsumeSharedLinkUrl: () -> Unit = {},
    downloaderInspecting: Boolean = false,
    downloaderInspection: UrlInspectionResult? = null,
    downloaderError: String? = null,
    downloadJobs: List<LinkDownloadJob> = emptyList(),
    onInspectDownloadLink: (String) -> Unit = {},
    onDismissInspection: () -> Unit = {},
    onEnqueueLinkDownload: (String, String, DownloadQuality) -> Unit = { _, _, _ -> },
    onPlayDownloadedUri: (Uri, String) -> Unit = { _, _ -> },
    onCancelDownloadJob: (String) -> Unit = {},
    onRemoveDownloadJob: (String) -> Unit = {},
    onSearchTranscripts: (String) -> List<TranscriptHit> = { emptyList() },
    onOpenTranscriptHit: (TranscriptHit) -> Unit = {},
    onOpenJamFriends: () -> Unit = {}
) {
    // Keep unused legacy signature parameter referenced cleanly without breaking callers.
    @Suppress("UNUSED_VARIABLE")
    val _legacyExplorerHook = onExplorerChildren

    if (!hasStoragePermission && !initialOpenVideosTab) {
        FirstRunPermissionScreen(
            onAllowAccess = onRequestPermission
        )
        return
    }

    val bottomTabs = remember { listOf(LibraryRootTab.HOME, LibraryRootTab.VIDEOS, LibraryRootTab.FOLDERS) }
    val pagerState = rememberPagerState(
        initialPage = if (initialOpenVideosTab) 1 else 0,
        pageCount = { bottomTabs.size }
    )
    var isTogetherOpen by remember { mutableStateOf(false) }
    val selectedRootTab = if (isTogetherOpen) {
        LibraryRootTab.TOGETHER
    } else {
        bottomTabs.getOrElse(pagerState.currentPage) { LibraryRootTab.HOME }
    }
    var selectedCategory by remember { mutableStateOf(LibraryCategory.ALL) }
    var selectedSmartPlaylist by remember { mutableStateOf<SmartPlaylist?>(null) }
    var selectedVolumeRoot by remember { mutableStateOf<String?>(null) }
    var showAddNetworkServerSheet by remember { mutableStateOf(false) }
    var browsingNetworkServer by remember { mutableStateOf<NetworkServerConfig?>(null) }
    var localNetworkServers by remember { mutableStateOf<List<NetworkServerConfig>>(emptyList()) }
    val effectiveNetworkServers = networkServers ?: localNetworkServers
    var showPrivateFolderSheet by remember { mutableStateOf(false) }
    var localPrivateUnlocked by remember { mutableStateOf(false) }
    var localPrivateEntries by remember { mutableStateOf<List<PrivateVaultEntry>>(emptyList()) }
    var showRecycleBinSheet by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedFolderPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showSelectionPropertiesSheet by remember { mutableStateOf(false) }
    var showStatusSaverSheet by remember { mutableStateOf(false) }
    var showDownloaderSheet by remember { mutableStateOf(false) }
    var downloaderInitialUrl by remember { mutableStateOf("") }

    LaunchedEffect(sharedLinkUrl) {
        val u = sharedLinkUrl?.trim()
        if (!u.isNullOrBlank()) {
            downloaderInitialUrl = u
            showDownloaderSheet = true
            onInspectDownloadLink(u)
            onConsumeSharedLinkUrl()
        }
    }
    var selectedFolder by remember { mutableStateOf<VideoFolder?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    val searchFocusRequester = remember { FocusRequester() }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showStreamDialog by remember { mutableStateOf(false) }
    var showNetworkSharesSheet by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showActionsSheet by remember { mutableStateOf(false) }

    val reduceMotion = rememberReduceMotion()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val homeListState = rememberLazyListState()
    val videosListState = rememberLazyListState()
    val foldersListState = rememberLazyListState()
    val togetherListState = rememberLazyListState()
    val activeListState = when (selectedRootTab) {
        LibraryRootTab.HOME -> homeListState
        LibraryRootTab.VIDEOS -> videosListState
        LibraryRootTab.FOLDERS -> foldersListState
        LibraryRootTab.TOGETHER -> togetherListState
    }
    val scope = rememberCoroutineScope()
    var showSkeleton by remember { mutableStateOf(false) }

    LaunchedEffect(isLoading, videos.isEmpty()) {
        if (isLoading && videos.isEmpty()) {
            delay(140L)
            showSkeleton = true
        } else {
            showSkeleton = false
        }
    }

    LaunchedEffect(pagerState.currentPage, isTogetherOpen) {
        val currentBottomTab = bottomTabs.getOrElse(pagerState.currentPage) { LibraryRootTab.HOME }
        if (currentBottomTab != LibraryRootTab.FOLDERS) {
            selectedFolder = null
            if (selectionMode || selectedFolderPaths.isNotEmpty()) {
                selectionMode = false
                selectedFolderPaths = emptySet()
            }
        }
    }

    BackHandler(
        enabled = selectionMode ||
            selectedFolderPaths.isNotEmpty() ||
            showSearch ||
            (selectedRootTab == LibraryRootTab.FOLDERS && selectedFolder != null) ||
            (selectedRootTab == LibraryRootTab.VIDEOS && (selectedCategory != LibraryCategory.ALL || selectedSmartPlaylist != null)) ||
            selectedRootTab != LibraryRootTab.HOME
    ) {
        when {
            selectionMode || selectedFolderPaths.isNotEmpty() -> {
                selectionMode = false
                selectedFolderPaths = emptySet()
            }
            showSearch -> {
                showSearch = false
                searchQuery = ""
            }
            selectedRootTab == LibraryRootTab.FOLDERS && selectedFolder != null -> selectedFolder = null
            selectedRootTab == LibraryRootTab.VIDEOS && (selectedCategory != LibraryCategory.ALL || selectedSmartPlaylist != null) -> {
                selectedCategory = LibraryCategory.ALL
                selectedSmartPlaylist = null
            }
            isTogetherOpen -> {
                isTogetherOpen = false
                scope.launch { activeListState.scrollToItem(0) }
            }
            pagerState.currentPage != 0 -> {
                scope.launch {
                    if (reduceMotion) pagerState.scrollToPage(0) else pagerState.animateScrollToPage(0)
                }
            }
        }
    }

    val categoryFilteredVideos = remember(videos, selectedCategory, selectedSmartPlaylist, favoriteUris, excludedFolderPaths) {
        val visibleBase = if (excludedFolderPaths.isEmpty()) {
            videos
        } else {
            videos.filterNot { v -> excludedFolderPaths.any { ex -> v.folderPath == ex || v.folderPath.startsWith("$ex/") } }
        }
        val sp = selectedSmartPlaylist
        if (sp != null) {
            filterSmartPlaylist(visibleBase, sp)
        } else {
            when (selectedCategory) {
                LibraryCategory.ALL -> visibleBase
                LibraryCategory.WATCHING -> visibleBase.filter { it.resumePositionMs > 1000L }
                LibraryCategory.RECENT -> visibleBase.sortedByDescending { it.dateModifiedSec }.take(24)
                LibraryCategory.FAVORITES -> visibleBase.filter { it.uri.toString() in favoriteUris }
                LibraryCategory.UHD_HD -> visibleBase.filter { it.height >= 720 || it.width >= 1280 }
                LibraryCategory.SUBTITLED -> visibleBase.filter { it.subtitleUri != null }
                LibraryCategory.LONG_FORM -> visibleBase.filter { it.durationMs >= 10 * 60_000L }
            }
        }
    }

    val filteredFolders = remember(folders, searchQuery, selectedVolumeRoot, excludedFolderPaths) {
        val visibleFolders = if (excludedFolderPaths.isEmpty()) {
            folders
        } else {
            folders.filterNot { f -> excludedFolderPaths.any { ex -> f.path == ex || f.path.startsWith("$ex/") } }
        }
        val byVol = if (selectedVolumeRoot == null) {
            visibleFolders
        } else {
            visibleFolders.filter { it.path.startsWith(selectedVolumeRoot!!) }
        }
        if (searchQuery.isBlank()) {
            byVol
        } else {
            byVol.filter { f ->
                f.name.contains(searchQuery, ignoreCase = true) ||
                    f.path.contains(searchQuery, ignoreCase = true) ||
                    f.videos.any { it.title.contains(searchQuery, ignoreCase = true) }
            }
        }
    }

    val activeSelectedFolder = remember(selectedFolder, filteredFolders, folders, excludedFolderPaths) {
        selectedFolder?.let { sf ->
            val excluded = excludedFolderPaths.any { ex -> sf.path == ex || sf.path.startsWith("$ex/") }
            if (excluded) null else filteredFolders.find { it.path == sf.path } ?: folders.find { it.path == sf.path } ?: sf
        }
    }
    LaunchedEffect(activeSelectedFolder) {
        if (selectedFolder != null && activeSelectedFolder == null) {
            selectedFolder = null
        }
    }

    val filteredVideos = remember(categoryFilteredVideos, searchQuery, activeSelectedFolder, selectedVolumeRoot) {
        val base = when {
            activeSelectedFolder != null -> activeSelectedFolder.videos
            selectedVolumeRoot != null -> categoryFilteredVideos.filter { it.folderPath.startsWith(selectedVolumeRoot!!) }
            else -> categoryFilteredVideos
        }
        if (searchQuery.isBlank()) {
            base
        } else {
            base.filter {
                it.title.contains(searchQuery, ignoreCase = true) ||
                    it.folderName.contains(searchQuery, ignoreCase = true)
            }
        }
    }

    val homeSearchVideos = remember(videos, searchQuery, excludedFolderPaths) {
        if (searchQuery.isBlank()) emptyList()
        else videos.filter { v ->
            val excluded = excludedFolderPaths.any { ex -> v.folderPath == ex || v.folderPath.startsWith("$ex/") }
            !excluded && (v.title.contains(searchQuery, ignoreCase = true) ||
                v.folderName.contains(searchQuery, ignoreCase = true))
        }
    }
    val transcriptHits = remember(searchQuery, videos) {
        if (searchQuery.isBlank()) emptyList() else onSearchTranscripts(searchQuery)
    }

    val continueWatching = remember(videos, lastPlayedUri, excludedFolderPaths) {
        val visible = if (excludedFolderPaths.isEmpty()) {
            videos
        } else {
            videos.filterNot { v -> excludedFolderPaths.any { ex -> v.folderPath == ex || v.folderPath.startsWith("$ex/") } }
        }
        val inProgress = visible.filter { it.resumePositionMs > 1000L }
        if (lastPlayedUri == null) {
            inProgress
        } else {
            val last = inProgress.firstOrNull { it.uri.toString() == lastPlayedUri }
            if (last != null) listOf(last) + inProgress.filterNot { it.uri.toString() == lastPlayedUri } else inProgress
        }
    }

    val favoriteVideos = remember(videos, favoriteUris) {
        videos.filter { it.uri.toString() in favoriteUris }
    }

    val revealThresholdPx = with(density) { GxTokens.Spacing.s40.toPx() }
    var pullAccumulatedPx by remember { mutableFloatStateOf(0f) }
    val pullSearchConnection = remember(selectedRootTab, showSearch, revealThresholdPx) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val searchSupported = selectedRootTab != LibraryRootTab.TOGETHER
                if (!searchSupported || showSearch) {
                    pullAccumulatedPx = 0f
                    return Offset.Zero
                }
                if (source == NestedScrollSource.UserInput && available.y > 0f) {
                    pullAccumulatedPx += available.y
                    if (pullAccumulatedPx >= revealThresholdPx) {
                        pullAccumulatedPx = 0f
                        showSearch = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                } else if (available.y < 0f) {
                    pullAccumulatedPx = (pullAccumulatedPx + available.y).coerceAtLeast(0f)
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                pullAccumulatedPx = 0f
                return Velocity.Zero
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true }
    ) {
        val screenMargin = if (maxWidth >= GxTokens.Size.tabletBreakpoint) {
            GxTokens.Spacing.marginTabletDesktop
        } else {
            GxTokens.Spacing.marginPhone
        }
        val gridColumns = when {
            maxWidth < GxTokens.Size.tabletBreakpoint -> 2
            maxWidth <= GxTokens.Size.desktopBreakpoint -> 3
            else -> 4
        }
        val filteredVideoRows = remember(filteredVideos, viewMode, gridColumns) {
            if (viewMode == LibraryViewMode.GRID) filteredVideos.chunked(gridColumns) else emptyList()
        }
        val isFolderDetail = selectedRootTab == LibraryRootTab.FOLDERS && selectedFolder != null
        val selectTab: (LibraryRootTab) -> Unit = { tab ->
            when (tab) {
                LibraryRootTab.TOGETHER -> {
                    isTogetherOpen = !isTogetherOpen
                    if (isTogetherOpen) {
                        selectedFolder = null
                        if (showSearch) {
                            showSearch = false
                            searchQuery = ""
                        }
                        scope.launch { togetherListState.scrollToItem(0) }
                    }
                }
                else -> {
                    val targetPage = bottomTabs.indexOf(tab).coerceAtLeast(0)
                    val alreadyHere = !isTogetherOpen && pagerState.currentPage == targetPage
                    isTogetherOpen = false
                    if (alreadyHere) {
                        if (tab == LibraryRootTab.FOLDERS) selectedFolder = null
                        scope.launch { activeListState.animateScrollToItem(0) }
                    } else {
                        if (tab != LibraryRootTab.FOLDERS) {
                            selectedFolder = null
                        }
                        scope.launch {
                            if (reduceMotion) {
                                pagerState.scrollToPage(targetPage)
                            } else {
                                pagerState.animateScrollToPage(targetPage)
                            }
                        }
                    }
                }
            }
        }

        GravitMeshBackground()

        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (selectionMode || selectedFolderPaths.isNotEmpty()) {
                    val selectedFoldersList = filteredFolders.filter { it.path in selectedFolderPaths }
                    val selectedVideosList = selectedFoldersList.flatMap { it.videos }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = screenMargin, vertical = GxTokens.Spacing.s10),
                        contentAlignment = Alignment.Center
                    ) {
                        FolderSelectionActionDock(
                            selectedFolderCount = selectedFoldersList.size,
                            selectedVideoCount = selectedVideosList.size,
                            onSelectAll = {
                                selectedFolderPaths = filteredFolders.map { it.path }.toSet()
                            },
                            onPlaySelected = {
                                if (selectedVideosList.isNotEmpty()) {
                                    selectionMode = false
                                    selectedFolderPaths = emptySet()
                                    onPlayFolder(selectedVideosList)
                                }
                            },
                            onToggleHide = {
                                val targets = selectedFolderPaths
                                selectionMode = false
                                selectedFolderPaths = emptySet()
                                onToggleHideFolders(targets)
                            },
                            onMovePrivate = {
                                selectedVideosList.forEach { onMoveToPrivateFolder(it) }
                                selectionMode = false
                                selectedFolderPaths = emptySet()
                            },
                            onMoveRecycleBin = {
                                selectedVideosList.forEach { item ->
                                    if (recycleBinEnabled) onMoveToRecycleBin(item) else onDeleteVideo(item)
                                }
                                selectionMode = false
                                selectedFolderPaths = emptySet()
                            },
                            onExclude = {
                                val targets = selectedFolderPaths
                                selectionMode = false
                                selectedFolderPaths = emptySet()
                                onExcludeFolders(targets)
                            },
                            onShowProperties = {
                                if (selectedFoldersList.isNotEmpty()) {
                                    showSelectionPropertiesSheet = true
                                }
                            },
                            onDone = {
                                selectionMode = false
                                selectedFolderPaths = emptySet()
                            }
                        )
                    }
                } else {
                    GxDockedBottomNav(
                        tabs = bottomTabs,
                        selectedTab = selectedRootTab,
                        reduceMotion = reduceMotion,
                        onSelectTab = selectTab
                    )
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(pullSearchConnection)
            ) {
                val topPadding = innerPadding.calculateTopPadding() + GxTokens.Spacing.s4
                val bottomPadding = innerPadding.calculateBottomPadding() + GxTokens.Spacing.s16

                if (isTogetherOpen) {
                    LazyColumn(
                        state = togetherListState,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("library_list"),
                        contentPadding = PaddingValues(top = topPadding, bottom = bottomPadding)
                    ) {
                        item(key = "top_nav") {
                            LibraryTopNavHeader(
                                isFolderDetail = false,
                                selectedFolder = null,
                                isTogetherOpen = true,
                                showSearch = showSearch,
                                screenMargin = screenMargin,
                                profileDisplayName = profileDisplayName,
                                profileAvatarStyle = profileAvatarStyle,
                                profileColorArgb = profileColorArgb,
                                onBackFromFolder = {},
                                onPlayFolderVideos = {},
                                onLogoClick = { selectTab(LibraryRootTab.HOME) },
                                onToggleSearch = {},
                                onOpenActions = { showActionsSheet = true },
                                onToggleTogether = { selectTab(LibraryRootTab.TOGETHER) },
                                onOpenSettings = onOpenTunerSettings
                            )
                        }
                        togetherTabItems(
                            jamAvailable = jamAvailable,
                            jamActive = jamActive,
                            jamFriends = jamFriends,
                            screenMargin = screenMargin,
                            onStartJam = onStartJam,
                            onJoinJam = onJoinJam,
                            onScanJamQr = onScanJamQr,
                            onInviteJamFriend = onInviteJamFriend,
                            onCheckPendingJamInvites = onCheckPendingJamInvites,
                            onOpenJamFriends = onOpenJamFriends
                        )
                    }
                } else {
                    HorizontalPager(
                        state = pagerState,
                        userScrollEnabled = !isFolderDetail && !selectionMode,
                        beyondViewportPageCount = 0,
                        modifier = Modifier.fillMaxSize()
                    ) { page ->
                        val pageTab = bottomTabs.getOrElse(page) { LibraryRootTab.HOME }
                        val pageListState = when (pageTab) {
                            LibraryRootTab.HOME -> homeListState
                            LibraryRootTab.VIDEOS -> videosListState
                            else -> foldersListState
                        }
                        val pageIsFolderDetail = pageTab == LibraryRootTab.FOLDERS && selectedFolder != null
                        val isCurrentTab = pagerState.currentPage == page
                        LazyColumn(
                            state = pageListState,
                            modifier = Modifier
                                .fillMaxSize()
                                .let { m -> if (isCurrentTab) m.testTag("library_list") else m },
                            contentPadding = PaddingValues(top = topPadding, bottom = bottomPadding)
                        ) {
                            item(key = "top_nav") {
                                LibraryTopNavHeader(
                                    isCurrentTab = isCurrentTab,
                                    isFolderDetail = pageIsFolderDetail,
                                    selectedFolder = if (pageTab == LibraryRootTab.FOLDERS) activeSelectedFolder else null,
                                    isTogetherOpen = false,
                                    showSearch = showSearch,
                                    screenMargin = screenMargin,
                                    profileDisplayName = profileDisplayName,
                                    profileAvatarStyle = profileAvatarStyle,
                                    profileColorArgb = profileColorArgb,
                                    onBackFromFolder = { selectedFolder = null },
                                    onPlayFolderVideos = { activeSelectedFolder?.let { onPlayFolder(it.videos) } },
                                    onLogoClick = { selectTab(LibraryRootTab.HOME) },
                                    onToggleSearch = {
                                        if (showSearch) {
                                            showSearch = false
                                            searchQuery = ""
                                        } else {
                                            showSearch = true
                                        }
                                    },
                                    onOpenActions = { showActionsSheet = true },
                                    onToggleTogether = { selectTab(LibraryRootTab.TOGETHER) },
                                    onOpenSettings = onOpenTunerSettings
                                )
                            }

                            item(key = "pull_search_bar") {
                                LaunchedEffect(showSearch, isCurrentTab) {
                                    if (showSearch && isCurrentTab) {
                                        delay(80L)
                                        runCatching { searchFocusRequester.requestFocus() }
                                    }
                                }
                                AnimatedVisibility(
                                    visible = showSearch,
                                    enter = if (reduceMotion) fadeIn(snap()) else expandVertically(GravitMotion.uiSpring()) + fadeIn(GravitMotion.uiSpring()),
                                    exit = if (reduceMotion) fadeOut(snap()) else shrinkVertically(GravitMotion.uiSpring()) + fadeOut(GravitMotion.uiSpring())
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = screenMargin, vertical = GxTokens.Spacing.s8),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                                    ) {
                                        GravitTextField(
                                            value = searchQuery,
                                            onValueChange = { searchQuery = it },
                                            placeholder = "Search videos or folders",
                                            leadingIcon = Icons.Outlined.Search,
                                            fillColor = GravitElevated,
                                            modifier = Modifier
                                                .weight(1f)
                                                .let { m -> if (isCurrentTab) m.testTag("library_search_field") else m }
                                                .focusRequester(searchFocusRequester)
                                        )
                                        Box(
                                            modifier = Modifier
                                                .defaultMinSize(
                                                    minWidth = GxTokens.Size.touchTargetAndroid,
                                                    minHeight = GxTokens.Size.touchTargetAndroid
                                                )
                                                .clip(RoundedCornerShape(GxTokens.Radius.chip))
                                                .testTag("library_search_cancel")
                                                .clickable {
                                                    showSearch = false
                                                    searchQuery = ""
                                                }
                                                .padding(horizontal = GxTokens.Spacing.s12),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "Cancel",
                                                style = GxType.Subhead,
                                                color = GravitTextPrimary
                                            )
                                        }
                                    }
                                }
                            }

                            when (pageTab) {
                                LibraryRootTab.HOME -> {
                                    homeTabItems(
                                        videos = videos,
                                        continueWatching = continueWatching,
                                        showContinueWatching = showContinueWatching,
                                        favoriteVideos = favoriteVideos,
                                        homeSearchVideos = homeSearchVideos,
                                        transcriptHits = transcriptHits,
                                        searchQuery = searchQuery,
                                        isLoading = isLoading,
                                        showSkeleton = showSkeleton,
                                        libraryErrorMessage = libraryErrorMessage,
                                        availableUpdateVersion = availableUpdateVersion,
                                        favoriteUris = favoriteUris,
                                        displayMode = displayMode,
                                        screenMargin = screenMargin,
                                        onOpenAvailableUpdate = onOpenAvailableUpdate,
                                        onRetryLibrary = onRefresh,
                                        onClearSearch = {
                                            showSearch = false
                                            searchQuery = ""
                                        },
                                        onAddFolder = { showNewFolderDialog = true },
                                        onBrowseLibrary = { selectTab(LibraryRootTab.VIDEOS) },
                                        onPlayVideo = onPlayVideo,
                                        onToggleFavorite = onToggleFavorite,
                                        onShareVideo = onShareVideo,
                                        onShowVideoInfo = onShowVideoInfo,
                                        onMoveToPrivateFolder = onMoveToPrivateFolder,
                                        onOpenTranscriptHit = onOpenTranscriptHit,
                                        onDeleteVideo = { item ->
                                            if (recycleBinEnabled) onMoveToRecycleBin(item) else onDeleteVideo(item)
                                        }
                                    )
                                }

                                LibraryRootTab.VIDEOS -> {
                                    videosTabItems(
                                        allVideos = videos,
                                        isCurrentTab = isCurrentTab,
                                        selectedCategory = selectedCategory,
                                        selectedSmartPlaylist = selectedSmartPlaylist,
                                        selectedVolumeRoot = selectedVolumeRoot,
                                        viewMode = viewMode,
                                        displayMode = displayMode,
                                        searchQuery = searchQuery,
                                        isLoading = isLoading,
                                        showSkeleton = showSkeleton,
                                        libraryErrorMessage = libraryErrorMessage,
                                        filteredVideos = filteredVideos,
                                        filteredVideoRows = filteredVideoRows,
                                        favoriteUris = favoriteUris,
                                        screenMargin = screenMargin,
                                        onSelectSmartPlaylist = { sp ->
                                            if (selectedSmartPlaylist == sp) {
                                                selectedSmartPlaylist = null
                                            } else {
                                                selectedSmartPlaylist = sp
                                                selectedCategory = LibraryCategory.ALL
                                            }
                                        },
                                        onOpenFilterSheet = { showFilterSheet = true },
                                        onClearCategoryAndSearch = {
                                            selectedCategory = LibraryCategory.ALL
                                            selectedSmartPlaylist = null
                                            selectedVolumeRoot = null
                                            searchQuery = ""
                                            showSearch = false
                                        },
                                        onRetryLibrary = onRefresh,
                                        onPlayVideo = onPlayVideo,
                                        onToggleFavorite = onToggleFavorite,
                                        onShareVideo = onShareVideo,
                                        onShowVideoInfo = onShowVideoInfo,
                                        onDeleteVideo = { item ->
                                            if (recycleBinEnabled) onMoveToRecycleBin(item) else onDeleteVideo(item)
                                        },
                                        onMoveToPrivateFolder = onMoveToPrivateFolder
                                    )
                                }

                                else -> {
                                    foldersTabItems(
                                        isCurrentTab = isCurrentTab,
                                        selectedFolder = activeSelectedFolder,
                                        selectedCategory = selectedCategory,
                                        selectedSmartPlaylist = selectedSmartPlaylist,
                                        selectedVolumeRoot = selectedVolumeRoot,
                                        viewMode = viewMode,
                                        displayMode = displayMode,
                                        searchQuery = searchQuery,
                                        isLoading = isLoading,
                                        showSkeleton = showSkeleton,
                                        libraryErrorMessage = libraryErrorMessage,
                                        filteredFolders = filteredFolders,
                                        filteredVideos = filteredVideos,
                                        filteredVideoRows = filteredVideoRows,
                                        favoriteUris = favoriteUris,
                                        screenMargin = screenMargin,
                                        onOpenFilterSheet = { showFilterSheet = true },
                                        onClearCategoryAndSearch = {
                                            selectedCategory = LibraryCategory.ALL
                                            selectedSmartPlaylist = null
                                            selectedVolumeRoot = null
                                            searchQuery = ""
                                            showSearch = false
                                        },
                                        onAddFolder = { showNewFolderDialog = true },
                                        onRetryLibrary = onRefresh,
                                        onSelectFolder = { folder ->
                                            if (selectionMode) {
                                                selectedFolderPaths = if (folder.path in selectedFolderPaths) {
                                                    selectedFolderPaths - folder.path
                                                } else {
                                                    selectedFolderPaths + folder.path
                                                }
                                            } else {
                                                selectedFolder = folder
                                            }
                                        },
                                        selectionMode = selectionMode,
                                        selectedFolderPaths = selectedFolderPaths,
                                        onToggleSelectionMode = {
                                            if (selectionMode) {
                                                selectionMode = false
                                                selectedFolderPaths = emptySet()
                                            } else {
                                                selectionMode = true
                                            }
                                        },
                                        onLongPressFolder = { folder ->
                                            selectionMode = true
                                            selectedFolderPaths = if (folder.path in selectedFolderPaths) {
                                                selectedFolderPaths - folder.path
                                            } else {
                                                selectedFolderPaths + folder.path
                                            }
                                        },
                                        onPlayVideo = onPlayVideo,
                                        onToggleFavorite = onToggleFavorite,
                                        onShareVideo = onShareVideo,
                                        onShowVideoInfo = onShowVideoInfo,
                                        onDeleteVideo = { item ->
                                            if (recycleBinEnabled) onMoveToRecycleBin(item) else onDeleteVideo(item)
                                        },
                                        onMoveToPrivateFolder = onMoveToPrivateFolder
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFilterSheet) {
        LibraryFilterSheet(
            selectedCategory = selectedCategory,
            selectedSmartPlaylist = selectedSmartPlaylist,
            continueWatchingCount = continueWatching.size,
            viewMode = viewMode,
            displayMode = displayMode,
            sortOrder = sortOrder,
            sortReversed = sortReversed,
            foldersFirst = foldersFirst,
            volumes = volumes,
            selectedVolumeRoot = selectedVolumeRoot,
            onSelectCategory = { cat ->
                selectedSmartPlaylist = null
                selectedCategory = cat
            },
            onSelectSmartPlaylist = { sp ->
                selectedCategory = LibraryCategory.ALL
                selectedSmartPlaylist = sp
                selectedFolder = null
                scope.launch {
                    if (reduceMotion) pagerState.scrollToPage(1) else pagerState.animateScrollToPage(1)
                }
            },
            onChangeViewMode = onChangeViewMode,
            onChangeDisplayMode = onChangeDisplayMode,
            onChangeSort = onChangeSort,
            onToggleSortDirection = onToggleSortDirection,
            onToggleFoldersFirst = onToggleFoldersFirst,
            onSelectVolumeRoot = { root -> selectedVolumeRoot = root },
            onNewFolder = {
                showFilterSheet = false
                showNewFolderDialog = true
            },
            onOpenPrivateFolder = {
                showFilterSheet = false
                showPrivateFolderSheet = true
                if (privateVaultEntries != null) {
                    onUnlockPrivateVault()
                }
            },
            recycleBinCount = recycleBinEntries?.size ?: 0,
            onOpenRecycleBin = {
                showFilterSheet = false
                showRecycleBinSheet = true
            },
            onOpenStatusSaver = {
                showFilterSheet = false
                showStatusSaverSheet = true
                onRefreshStatuses()
            },
            onOpenDownloader = {
                showFilterSheet = false
                showDownloaderSheet = true
            },
            onRefresh = {
                onRefresh()
                showFilterSheet = false
            },
            onDismiss = { showFilterSheet = false }
        )
    }

    if (showSelectionPropertiesSheet) {
        val selectedFoldersList = filteredFolders.filter { it.path in selectedFolderPaths }
        val totalVideos = selectedFoldersList.sumOf { it.videos.size }
        val totalBytes = selectedFoldersList.sumOf { it.totalSizeBytes }
        val totalDurMs = selectedFoldersList.sumOf { it.totalDurationMs }
        GravitModalSheet(
            onDismiss = { showSelectionPropertiesSheet = false },
            title = "Folder properties",
            subtitle = "${selectedFoldersList.size} folder(s) · $totalVideos video(s) · ${formatSize(totalBytes)}"
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)) {
                GravitBentoCard(fillColor = gravitSheetCardFill()) {
                    Column(
                        modifier = Modifier.padding(GxTokens.Spacing.s14),
                        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                    ) {
                        Text(
                            text = "Total duration: ${formatTimeMs(totalDurMs)}",
                            style = GxType.Subhead,
                            color = GravitTextPrimary
                        )
                        selectedFoldersList.take(8).forEach { fld ->
                            Text(
                                text = "${fld.name} (${fld.videos.size}) · ${fld.path}",
                                style = GxType.Caption,
                                color = GravitTextSecondaryAccessible,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                GravitPillButton(
                    text = "Close",
                    primary = true,
                    onClick = { showSelectionPropertiesSheet = false },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    if (showStatusSaverSheet) {
        StatusSaverSheet(
            snapshot = statusSnapshot,
            scanning = statusScanning,
            onRefresh = onRefreshStatuses,
            onGrantStatusFolder = onGrantStatusFolder,
            onSaveStatus = onSaveStatus,
            onSaveAllStatuses = onSaveAllStatuses,
            onPlayStatusVideo = onPlayStatusVideo,
            onPlayHiddenVideo = onPlayHiddenVideo,
            onUnhideHiddenFolder = onUnhideHiddenFolder,
            onDismiss = { showStatusSaverSheet = false }
        )
    }

    if (showDownloaderSheet) {
        LinkDownloaderSheet(
            initialUrl = downloaderInitialUrl,
            inspecting = downloaderInspecting,
            inspectionResult = downloaderInspection,
            inspectionError = downloaderError,
            jobs = downloadJobs,
            onInspectUrl = onInspectDownloadLink,
            onDismissInspection = onDismissInspection,
            onDownloadUrl = onEnqueueLinkDownload,
            onStreamUrl = { url, _ ->
                showDownloaderSheet = false
                onOpenStreamUrl(url)
            },
            onPlayDownloadedUri = { uri, title ->
                showDownloaderSheet = false
                onPlayDownloadedUri(uri, title)
            },
            onCancelJob = onCancelDownloadJob,
            onRemoveJob = onRemoveDownloadJob,
            onDismiss = { showDownloaderSheet = false }
        )
    }

    if (showRecycleBinSheet) {
        RecycleBinSheet(
            entries = recycleBinEntries.orEmpty(),
            retentionDays = recycleBinRetentionDays,
            onRestoreEntry = onRestoreRecycleEntry,
            onDeleteForever = onDeleteRecycleForever,
            onEmptyBin = onEmptyRecycleBin,
            onDismiss = { showRecycleBinSheet = false }
        )
    }

    if (showPrivateFolderSheet) {
        val usingExternal = privateVaultEntries != null
        PrivateFolderSheet(
            unlocked = if (usingExternal) privateVaultUnlocked else localPrivateUnlocked,
            authError = privateVaultAuthError,
            entries = privateVaultEntries ?: localPrivateEntries,
            onAuthenticate = {
                if (usingExternal) onUnlockPrivateVault() else localPrivateUnlocked = true
            },
            onLock = {
                if (usingExternal) onLockPrivateVault() else localPrivateUnlocked = false
            },
            onLoadThumbnailBytes = onLoadPrivateThumbnail,
            onPlayEntry = onPlayPrivateEntry,
            onRestoreEntry = { id ->
                if (usingExternal) onRestorePrivateEntry(id)
                else localPrivateEntries = localPrivateEntries.filterNot { it.id == id }
            },
            onDeleteEntry = { id ->
                if (usingExternal) onDeletePrivateEntry(id)
                else localPrivateEntries = localPrivateEntries.filterNot { it.id == id }
            },
            onDismiss = {
                if (usingExternal) onLockPrivateVault() else localPrivateUnlocked = false
                showPrivateFolderSheet = false
            }
        )
    }

    if (showNetworkSharesSheet) {
        GravitModalSheet(
            onDismiss = { showNetworkSharesSheet = false },
            title = "Network shares",
            subtitle = "SMB v2/v3, WebDAV, and DLNA servers"
        ) {
            NetworkSharesSectionCard(
                servers = effectiveNetworkServers,
                onOpenAddServer = {
                    showNetworkSharesSheet = false
                    showAddNetworkServerSheet = true
                },
                onBrowseServer = { srv ->
                    showNetworkSharesSheet = false
                    browsingNetworkServer = srv
                },
                onDeleteServer = { id ->
                    if (networkServers == null) {
                        localNetworkServers = localNetworkServers.filterNot { it.id == id }
                    }
                    onDeleteNetworkServer(id)
                }
            )
        }
    }

    if (showAddNetworkServerSheet) {
        AddNetworkServerSheet(
            onDiscover = onDiscoverNetworkServers,
            onSaveServer = { cfg, password ->
                if (networkServers == null) {
                    localNetworkServers = localNetworkServers.filterNot { it.id == cfg.id } + cfg
                }
                onSaveNetworkServer(cfg, password)
                showAddNetworkServerSheet = false
                showNetworkSharesSheet = true
            },
            onDismiss = {
                showAddNetworkServerSheet = false
                showNetworkSharesSheet = true
            }
        )
    }

    if (browsingNetworkServer != null) {
        NetworkShareBrowserSheet(
            server = browsingNetworkServer!!,
            onBrowse = onBrowseNetworkServer,
            onStreamVideo = { title, url ->
                browsingNetworkServer = null
                onPlayNetworkStream(title, url)
            },
            onDismiss = { browsingNetworkServer = null }
        )
    }

    if (showStreamDialog) {
        var urlText by remember {
            mutableStateOf(recentStreams.firstOrNull() ?: "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4")
        }
        var uaText by remember { mutableStateOf(httpUserAgent) }
        GravitModalSheet(
            onDismiss = { showStreamDialog = false },
            title = "Network stream",
            subtitle = "Enter an MP4, MKV, HLS, or DASH URL"
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)) {
                GravitBentoCard(fillColor = gravitSheetCardFill()) {
                    Column(
                        modifier = Modifier.padding(GxTokens.Spacing.s14),
                        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
                    ) {
                        Text(
                            "Stream URL",
                            style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                            color = GravitTextSecondaryAccessible
                        )
                        GravitTextField(
                            value = urlText,
                            onValueChange = { urlText = it },
                            placeholder = "https://example.com/video.m3u8",
                            leadingIcon = Icons.Default.Link,
                            fillColor = GravitTitanium
                        )
                        Text(
                            "User-Agent",
                            style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                            color = GravitTextSecondaryAccessible
                        )
                        GravitTextField(
                            value = uaText,
                            onValueChange = { uaText = it },
                            placeholder = "GXPlayer/${BuildConfig.VERSION_NAME} (Android)",
                            fillColor = GravitTitanium
                        )
                    }
                }
                if (recentStreams.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                        Text(
                            "Recent streams",
                            style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                            color = GravitTextSecondaryAccessible
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                        ) {
                            recentStreams.take(5).forEach { prevUrl ->
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                                        .clip(CircleShape)
                                        .background(gravitSheetCardFill())
                                        .gravitPressScale(pressedScale = 0.96f, enableHaptic = true) { urlText = prevUrl }
                                        .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s8),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        prevUrl.substringAfterLast('/').ifBlank { prevUrl },
                                        style = GxType.Footnote,
                                        color = GravitTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
                ) {
                    val ready = urlText.isNotBlank()
                    GravitPillButton(
                        text = "Detect Playlist",
                        primary = false,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (ready) {
                                downloaderInitialUrl = urlText.trim()
                                showStreamDialog = false
                                showDownloaderSheet = true
                                onInspectDownloadLink(urlText.trim())
                            }
                        }
                    )
                    GravitPillButton(
                        text = "Download",
                        primary = false,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (ready) {
                                downloaderInitialUrl = urlText.trim()
                                showStreamDialog = false
                                showDownloaderSheet = true
                                onEnqueueLinkDownload(urlText.trim(), "", DownloadQuality.BEST)
                            }
                        }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
                ) {
                    GravitPillButton(
                        text = "Cancel",
                        primary = false,
                        modifier = Modifier.weight(1f),
                        onClick = { showStreamDialog = false }
                    )
                    val ready = urlText.isNotBlank()
                    GravitPillButton(
                        text = "Play stream",
                        icon = Icons.Default.PlayArrow,
                        primary = ready,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (ready) {
                                val fallbackUa = "GXPlayer/${BuildConfig.VERSION_NAME} (Android)"
                                onUpdateHttpUserAgent(uaText.trim().ifBlank { fallbackUa })
                                onOpenStreamUrl(urlText.trim())
                                showStreamDialog = false
                            }
                        }
                    )
                }
            }
        }
    }

    if (showNewFolderDialog) {
        var folderNameText by remember { mutableStateOf("") }
        GravitModalSheet(
            onDismiss = { showNewFolderDialog = false },
            title = "Add folder",
            subtitle = "Create a folder inside your video library"
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s14)) {
                GravitBentoCard(fillColor = gravitSheetCardFill()) {
                    Column(
                        modifier = Modifier.padding(GxTokens.Spacing.s14),
                        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                    ) {
                        Text(
                            "Folder name",
                            style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                            color = GravitTextSecondaryAccessible
                        )
                        GravitTextField(
                            value = folderNameText,
                            onValueChange = { folderNameText = it },
                            placeholder = "Movies",
                            leadingIcon = Icons.Default.CreateNewFolder,
                            fillColor = GravitTitanium
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
                ) {
                    GravitPillButton(
                        text = "Cancel",
                        primary = false,
                        modifier = Modifier.weight(1f),
                        onClick = { showNewFolderDialog = false }
                    )
                    val canCreate = folderNameText.trim().isNotEmpty()
                    GravitPillButton(
                        text = "Create",
                        primary = canCreate,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val trimmed = folderNameText.trim()
                            if (trimmed.isNotEmpty()) {
                                onCreateFolder(null, trimmed)
                                showNewFolderDialog = false
                            }
                        }
                    )
                }
            }
        }
    }

    if (showActionsSheet) {
        QuickActionsSheet(
            isDarkTheme = isDarkTheme,
            jamAvailable = jamAvailable,
            onOpenFile = {
                showActionsSheet = false
                onOpenSystemFile()
            },
            onOpenStream = {
                showActionsSheet = false
                showStreamDialog = true
            },
            onOpenNetworkShares = {
                showActionsSheet = false
                showNetworkSharesSheet = true
            },
            onOpenDownloader = {
                showActionsSheet = false
                showDownloaderSheet = true
            },
            onOpenStatusSaver = {
                showActionsSheet = false
                showStatusSaverSheet = true
                onRefreshStatuses()
            },
            onNewFolder = {
                showActionsSheet = false
                showNewFolderDialog = true
            },
            onPlayDemoReel = {
                showActionsSheet = false
                onPlayDemoReel()
            },
            onOpenJam = {
                showActionsSheet = false
                isTogetherOpen = true
                selectedFolder = null
                if (showSearch) {
                    showSearch = false
                    searchQuery = ""
                }
                scope.launch { togetherListState.scrollToItem(0) }
            },
            onToggleTheme = {
                showActionsSheet = false
                onToggleTheme()
            },
            onDismiss = { showActionsSheet = false }
        )
    }
}

private val GxTokens.Size.s54OrDefault: Dp
    get() = GxTokens.Spacing.s54

@Composable
private fun FirstRunPermissionScreen(onAllowAccess: () -> Unit) {
    val boxSize = GxTokens.Size.profilePreviewAvatar
    Box(
        modifier = Modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true }
    ) {
        GravitMeshBackground()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = GxTokens.Spacing.marginPhone, vertical = GxTokens.Spacing.s16)
                .align(Alignment.TopCenter),
            contentAlignment = Alignment.CenterStart
        ) {
            GravitBrandLockup(badgeSize = GxTokens.Spacing.s32)
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = GxTokens.Spacing.marginPhone),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(boxSize)
                    .clip(CircleShape)
                    .background(LocalGravitColors.current.surface)
                    .border(GxTokens.Spacing.hairline, GravitBorderSubtle.copy(alpha = 0.25f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.VideoLibrary,
                    contentDescription = null,
                    tint = GravitTextPrimary,
                    modifier = Modifier.size(GxTokens.Size.iconStandard)
                )
            }
            Spacer(Modifier.height(GxTokens.Spacing.s24))
            Text(
                text = "Allow video access",
                style = GxType.Title,
                color = GravitTextPrimary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(GxTokens.Spacing.s8))
            Text(
                text = "GX Player reads videos and subtitles stored on your device.",
                style = GxType.Subhead,
                color = GravitTextSecondaryAccessible,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = GxTokens.Size.sidePanelWidth)
            )
            Spacer(Modifier.height(GxTokens.Spacing.s24))
            GravitPillButton(
                text = "Allow access",
                primary = true,
                onClick = onAllowAccess,
                modifier = Modifier.testTag("allow_access_button")
            )
        }
    }
}

private fun LazyListScope.homeTabItems(
    videos: List<VideoItem>,
    continueWatching: List<VideoItem>,
    showContinueWatching: Boolean,
    favoriteVideos: List<VideoItem>,
    homeSearchVideos: List<VideoItem>,
    transcriptHits: List<TranscriptHit> = emptyList(),
    searchQuery: String,
    isLoading: Boolean,
    showSkeleton: Boolean,
    libraryErrorMessage: String?,
    availableUpdateVersion: String?,
    favoriteUris: Set<String>,
    displayMode: LibraryDisplayMode,
    screenMargin: Dp,
    onOpenAvailableUpdate: () -> Unit,
    onRetryLibrary: () -> Unit,
    onClearSearch: () -> Unit,
    onAddFolder: () -> Unit,
    onBrowseLibrary: () -> Unit,
    onPlayVideo: (VideoItem) -> Unit,
    onToggleFavorite: (VideoItem) -> Unit,
    onShareVideo: (VideoItem) -> Unit,
    onShowVideoInfo: (VideoItem) -> Unit,
    onMoveToPrivateFolder: (VideoItem) -> Unit = {},
    onOpenTranscriptHit: (TranscriptHit) -> Unit = {},
    onDeleteVideo: (VideoItem) -> Unit
) {
    if (availableUpdateVersion != null && searchQuery.isBlank()) {
        item(key = "home_update_ready") {
            GravitBentoCard(
                cornerRadius = GxTokens.Radius.card,
                modifier = Modifier
                    .padding(horizontal = screenMargin, vertical = GxTokens.Spacing.s6)
                    .gravitPressScale(pressedScale = 0.985f, enableHaptic = true, onClick = onOpenAvailableUpdate)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                        .padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s12),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
                    ) {
                        GravitIconTile(
                            icon = Icons.Outlined.SystemUpdate,
                            tint = GravitTextPrimary,
                            tileSize = GxTokens.Size.avatarTopBar,
                            cornerRadius = GxTokens.Radius.chip,
                            iconSize = GxTokens.Size.iconMedium
                        )
                        Column {
                            Text(
                                text = "Update available",
                                style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                                color = GravitTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "GX Player $availableUpdateVersion",
                                style = GxType.Footnote,
                                color = GravitTextSecondaryAccessible,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.width(GxTokens.Spacing.s12))
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(GravitPillFill)
                            .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s6)
                    ) {
                        Text(
                            text = "Update",
                            style = GxType.Caption,
                            color = GravitPillText
                        )
                    }
                }
            }
            Spacer(Modifier.height(GxTokens.Spacing.s8))
        }
    }

    if (libraryErrorMessage != null) {
        item(key = "home_error") {
            GravitStateMessageCard(
                icon = Icons.Outlined.ErrorOutline,
                message = libraryErrorMessage,
                actionLabel = "Try again",
                onAction = onRetryLibrary,
                screenMargin = screenMargin
            )
        }
        return
    }

    if (showSkeleton && isLoading && videos.isEmpty()) {
        item(key = "home_skeleton_loader") {
            Column(
                modifier = Modifier.padding(horizontal = screenMargin, vertical = GxTokens.Spacing.s8),
                verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
            ) {
                repeat(4) { GravitSkeletonRow() }
            }
        }
        return
    }

    if (searchQuery.isNotBlank()) {
        if (homeSearchVideos.isEmpty() && transcriptHits.isEmpty()) {
            item(key = "home_empty_search") {
                GravitStateMessageCard(
                    icon = Icons.Outlined.Search,
                    message = "No videos matched \"$searchQuery\".",
                    actionLabel = "Clear search",
                    onAction = onClearSearch,
                    screenMargin = screenMargin
                )
            }
        } else {
            if (homeSearchVideos.isNotEmpty()) {
                item(key = "home_search_hdr") {
                    SectionTitleRow("Results", "${homeSearchVideos.size}", screenMargin)
                    Spacer(Modifier.height(GxTokens.Spacing.s8))
                }
                itemsIndexed(
                    items = homeSearchVideos,
                    key = { _, it -> "home_s_${it.id}_${it.uri}" },
                    contentType = { _, _ -> "video_row" }
                ) { idx, video ->
                    GravitVideoRow(
                        video = video,
                        isFavorite = video.uri.toString() in favoriteUris,
                        displayMode = displayMode,
                        screenMargin = screenMargin,
                        onClick = { onPlayVideo(video) },
                        onToggleFavorite = { onToggleFavorite(video) },
                        onShare = { onShareVideo(video) },
                        onShowInfo = { onShowVideoInfo(video) },
                        onMoveToPrivate = { onMoveToPrivateFolder(video) },
                        onDelete = { onDeleteVideo(video) }
                    )
                    if (idx < homeSearchVideos.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = GxTokens.Spacing.separatorInset, end = screenMargin),
                            thickness = GxTokens.Spacing.hairline,
                            color = GravitBorderSubtle
                        )
                    }
                }
            }
            if (transcriptHits.isNotEmpty()) {
                item(key = "home_transcript_hits_hdr") {
                    Spacer(Modifier.height(GxTokens.Spacing.s12))
                    SectionTitleRow("Transcript matches", "${transcriptHits.size}", screenMargin)
                    Spacer(Modifier.height(GxTokens.Spacing.s8))
                }
                itemsIndexed(
                    items = transcriptHits,
                    key = { idx, hit -> "tx_${idx}_${hit.videoUri}_${hit.timestampMs}" }
                ) { idx, hit ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                            .clickable { onOpenTranscriptHit(hit) }
                            .padding(horizontal = screenMargin, vertical = GxTokens.Spacing.s8)
                            .then(if (idx == 0) Modifier.testTag("library_transcript_matches") else Modifier),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(GxTokens.Radius.chip))
                                .background(GravitPillFill)
                                .padding(horizontal = GxTokens.Spacing.s8, vertical = GxTokens.Spacing.s4)
                        ) {
                            Text(
                                text = formatTimeMs(hit.timestampMs),
                                style = GxType.Caption,
                                color = GravitPillText
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = hit.videoTitle,
                                style = GxType.Subhead.copy(fontWeight = FontWeight.Medium),
                                color = GravitTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = hit.text,
                                style = GxType.Footnote,
                                color = GravitTextSecondaryAccessible,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
        return
    }

    if (videos.isEmpty() && !isLoading) {
        item(key = "home_empty") {
            Spacer(Modifier.height(GxTokens.Spacing.s16))
            GravitStateMessageCard(
                icon = Icons.Outlined.VideoLibrary,
                message = "No videos are in your library yet.",
                actionLabel = "Add a folder",
                onAction = onAddFolder,
                screenMargin = screenMargin
            )
        }
        return
    }

    val showingContinueWatching = showContinueWatching && continueWatching.isNotEmpty()
    if (showingContinueWatching) {
        item(key = "continue_watching_shelf") {
            Spacer(Modifier.height(GxTokens.Spacing.s8))
            SectionTitleRow("Continue watching", "${continueWatching.size}", screenMargin)
            Spacer(Modifier.height(GxTokens.Spacing.s10))
            LazyRow(
                contentPadding = PaddingValues(horizontal = screenMargin),
                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
            ) {
                items(continueWatching, key = { "cw_${it.id}_${it.uri}" }) { video ->
                    GravitContinueCard(video = video, onClick = { onPlayVideo(video) })
                }
            }
            Spacer(Modifier.height(GxTokens.Spacing.s20))
        }
    }

    if (favoriteVideos.isNotEmpty()) {
        item(key = "favorites_shelf") {
            Spacer(Modifier.height(if (showingContinueWatching) GxTokens.Spacing.s4 else GxTokens.Spacing.s8))
            SectionTitleRow("Favorites", "${favoriteVideos.size}", screenMargin)
            Spacer(Modifier.height(GxTokens.Spacing.s10))
            LazyRow(
                contentPadding = PaddingValues(horizontal = screenMargin),
                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
            ) {
                items(favoriteVideos, key = { "fav_${it.id}_${it.uri}" }) { video ->
                    GravitCompactReelCard(
                        video = video,
                        onClick = { onPlayVideo(video) }
                    )
                }
            }
        }
    }

    if (!showingContinueWatching && favoriteVideos.isEmpty()) {
        item(key = "home_clean_empty") {
            Spacer(Modifier.height(GxTokens.Spacing.s16))
            GravitStateMessageCard(
                icon = Icons.Outlined.VideoLibrary,
                message = "Keep your Home clean — open Library to browse folders and videos, or star favorites to pin them here.",
                actionLabel = "Open Library",
                onAction = onBrowseLibrary,
                screenMargin = screenMargin
            )
        }
    }
}

@Composable
private fun LibraryTopNavHeader(
    isCurrentTab: Boolean = true,
    isFolderDetail: Boolean,
    selectedFolder: VideoFolder?,
    isTogetherOpen: Boolean,
    showSearch: Boolean,
    screenMargin: Dp,
    profileDisplayName: String,
    profileAvatarStyle: ProfileAvatarStyle,
    profileColorArgb: Long,
    onBackFromFolder: () -> Unit,
    onPlayFolderVideos: () -> Unit,
    onLogoClick: () -> Unit,
    onToggleSearch: () -> Unit,
    onOpenActions: () -> Unit,
    onToggleTogether: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .defaultMinSize(minHeight = GxTokens.Size.s54OrDefault)
            .padding(horizontal = screenMargin, vertical = GxTokens.Spacing.s6),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isFolderDetail && selectedFolder != null) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
            ) {
                CleanNavBackButton(
                    label = "Folders",
                    onClick = onBackFromFolder
                )
                Text(
                    text = selectedFolder.name,
                    style = GxType.Headline,
                    color = GravitTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(GxTokens.Radius.card))
                    .clickable(onClick = onLogoClick)
                    .padding(vertical = GxTokens.Spacing.s2),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GravitBrandLockup(
                    subtitle = null,
                    badgeSize = GxTokens.Spacing.s32
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isFolderDetail && selectedFolder != null && selectedFolder.videos.isNotEmpty()) {
                GravitPillButton(
                    text = "Play",
                    icon = Icons.Default.PlayArrow,
                    primary = true,
                    onClick = onPlayFolderVideos
                )
            } else if (!isTogetherOpen) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(
                            minWidth = GxTokens.Size.touchTargetAndroid,
                            minHeight = GxTokens.Size.touchTargetAndroid
                        )
                        .clip(CircleShape)
                        .let { m -> if (isCurrentTab) m.testTag("nav_search_button") else m }
                        .gxDpadFocusable(CircleShape)
                        .clickable(onClick = onToggleSearch),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(GxTokens.Spacing.s36)
                            .clip(CircleShape)
                            .background(if (showSearch) GravitPillFill else LocalGravitColors.current.surface)
                            .border(
                                GxTokens.Spacing.hairline,
                                GravitBorderSubtle.copy(alpha = 0.25f),
                                CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = "Search library",
                            tint = if (showSearch) GravitPillText else GravitTextPrimary,
                            modifier = Modifier.size(GxTokens.Size.iconMedium)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .defaultMinSize(
                            minWidth = GxTokens.Size.touchTargetAndroid,
                            minHeight = GxTokens.Size.touchTargetAndroid
                        )
                        .clip(CircleShape)
                        .let { m -> if (isCurrentTab) m.testTag("open_media_button") else m }
                        .gxDpadFocusable(CircleShape)
                        .clickable(onClick = onOpenActions),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(GxTokens.Spacing.s36)
                            .clip(CircleShape)
                            .background(LocalGravitColors.current.surface)
                            .border(
                                GxTokens.Spacing.hairline,
                                GravitBorderSubtle.copy(alpha = 0.25f),
                                CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = "Open media",
                            tint = GravitTextPrimary,
                            modifier = Modifier.size(GxTokens.Size.iconMedium)
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .defaultMinSize(
                        minWidth = GxTokens.Size.touchTargetAndroid,
                        minHeight = GxTokens.Size.touchTargetAndroid
                    )
                    .clip(CircleShape)
                    .let { m -> if (isCurrentTab) m.testTag("tab_together") else m }
                    .gxDpadFocusable(CircleShape)
                    .semantics {
                        selected = isTogetherOpen
                        role = Role.Tab
                        contentDescription = "Together"
                    }
                    .clickable(onClick = onToggleTogether),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(GxTokens.Spacing.s36)
                        .clip(CircleShape)
                        .background(if (isTogetherOpen) GravitPillFill else LocalGravitColors.current.surface)
                        .border(
                            GxTokens.Spacing.hairline,
                            if (isTogetherOpen) GravitPillFill else GravitBorderSubtle.copy(alpha = 0.25f),
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isTogetherOpen) Icons.Rounded.Group else Icons.Outlined.Group,
                        contentDescription = "Together",
                        tint = if (isTogetherOpen) GravitPillText else GravitTextPrimary,
                        modifier = Modifier.size(GxTokens.Size.iconMedium)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .defaultMinSize(
                        minWidth = GxTokens.Size.touchTargetAndroid,
                        minHeight = GxTokens.Size.touchTargetAndroid
                    )
                    .clip(CircleShape)
                    .let { m -> if (isCurrentTab) m.testTag("profile_settings_button") else m }
                    .gxDpadFocusable(CircleShape)
                    .semantics {
                        role = Role.Button
                        contentDescription = "Settings"
                    }
                    .clickable(onClick = onOpenSettings),
                contentAlignment = Alignment.Center
            ) {
                GravitProfileAvatar(
                    displayName = profileDisplayName,
                    avatarStyle = profileAvatarStyle,
                    colorArgb = profileColorArgb,
                    size = GxTokens.Size.avatarTopBar
                )
            }
        }
    }
}

private fun LazyListScope.videosTabItems(
    allVideos: List<VideoItem> = emptyList(),
    isCurrentTab: Boolean = true,
    selectedCategory: LibraryCategory,
    selectedSmartPlaylist: SmartPlaylist? = null,
    selectedVolumeRoot: String?,
    viewMode: LibraryViewMode,
    displayMode: LibraryDisplayMode,
    searchQuery: String,
    isLoading: Boolean,
    showSkeleton: Boolean,
    libraryErrorMessage: String?,
    filteredVideos: List<VideoItem>,
    filteredVideoRows: List<List<VideoItem>>,
    favoriteUris: Set<String>,
    screenMargin: Dp,
    onSelectSmartPlaylist: (SmartPlaylist) -> Unit = {},
    onOpenFilterSheet: () -> Unit,
    onClearCategoryAndSearch: () -> Unit,
    onRetryLibrary: () -> Unit,
    onPlayVideo: (VideoItem) -> Unit,
    onToggleFavorite: (VideoItem) -> Unit,
    onShareVideo: (VideoItem) -> Unit,
    onShowVideoInfo: (VideoItem) -> Unit,
    onMoveToPrivateFolder: (VideoItem) -> Unit = {},
    onDeleteVideo: (VideoItem) -> Unit
) {
    item(key = "videos_controls") {
        val filterActive = selectedCategory != LibraryCategory.ALL || selectedSmartPlaylist != null || selectedVolumeRoot != null
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = screenMargin, vertical = GxTokens.Spacing.s6),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
        ) {
            if (allVideos.isNotEmpty()) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                ) {
                    items(SmartPlaylist.entries, key = { "lib_sp_${it.name}" }) { sp ->
                        val active = selectedSmartPlaylist == sp
                        val count = filterSmartPlaylist(allVideos, sp).size
                        val chipBg = if (active) GravitPillFill else LocalGravitColors.current.surface
                        val chipFg = if (active) GravitPillText else GravitTextSecondaryAccessible
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                                .let { m -> if (isCurrentTab) m.testTag("smart_playlist_${sp.name.lowercase()}") else m }
                                .gravitPressScale(pressedScale = 0.96f, enableHaptic = true) {
                                    onSelectSmartPlaylist(sp)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                modifier = Modifier
                                    .height(GxTokens.Spacing.s32)
                                    .clip(CircleShape)
                                    .background(chipBg)
                                    .padding(horizontal = GxTokens.Spacing.s10),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${sp.label} · $count",
                                    style = GxType.Caption.copy(
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                                    ),
                                    color = chipFg,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            } else {
                Spacer(Modifier.weight(1f))
            }

            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = GxTokens.Size.touchTargetAndroid, minHeight = GxTokens.Size.touchTargetAndroid)
                    .let { m -> if (isCurrentTab) m.testTag("library_filter_button") else m }
                    .gravitPressScale(pressedScale = 0.96f, enableHaptic = true, onClick = onOpenFilterSheet),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .height(GxTokens.Spacing.s36)
                        .clip(CircleShape)
                        .background(if (filterActive) GravitPillFill else LocalGravitColors.current.surface)
                        .border(
                            GxTokens.Spacing.hairline,
                            GravitBorderSubtle.copy(alpha = 0.25f),
                            CircleShape
                        )
                        .padding(horizontal = GxTokens.Spacing.s12),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = "Filter",
                        tint = if (filterActive) GravitPillText else GravitTextPrimary,
                        modifier = Modifier.size(GxTokens.Size.iconSmall)
                    )
                    Text(
                        text = if (selectedCategory != LibraryCategory.ALL) selectedCategory.label else "Filter",
                        style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                        color = if (filterActive) GravitPillText else GravitTextPrimary,
                        maxLines = 1
                    )
                }
            }
        }
    }

    if (libraryErrorMessage != null) {
        item(key = "videos_error") {
            GravitStateMessageCard(
                icon = Icons.Outlined.ErrorOutline,
                message = libraryErrorMessage,
                actionLabel = "Try again",
                onAction = onRetryLibrary,
                screenMargin = screenMargin
            )
        }
        return
    }

    if (showSkeleton && isLoading && filteredVideos.isEmpty()) {
        item(key = "videos_skeleton_loader") {
            Column(
                modifier = Modifier.padding(horizontal = screenMargin, vertical = GxTokens.Spacing.s8),
                verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
            ) {
                repeat(4) { GravitSkeletonRow() }
            }
        }
        return
    }

    if (filteredVideos.isEmpty() && !isLoading) {
        item(key = "videos_empty") {
            Spacer(Modifier.height(GxTokens.Spacing.s12))
            val isFiltered = selectedCategory != LibraryCategory.ALL || selectedSmartPlaylist != null || searchQuery.isNotBlank() || selectedVolumeRoot != null
            GravitStateMessageCard(
                icon = Icons.Outlined.VideoLibrary,
                message = when {
                    isFiltered -> "No videos matched this filter."
                    else -> "No videos were found in your library."
                },
                actionLabel = if (isFiltered) "Reset filter" else "Scan again",
                onAction = if (isFiltered) onClearCategoryAndSearch else onRetryLibrary,
                screenMargin = screenMargin
            )
        }
        return
    }

    lazyVideoCollectionItems(
        keyPrefix = "vid_${selectedCategory.name}_${selectedSmartPlaylist?.name ?: "all"}",
        videos = filteredVideos,
        gridRows = filteredVideoRows,
        viewMode = viewMode,
        displayMode = displayMode,
        favoriteUris = favoriteUris,
        screenMargin = screenMargin,
        onPlayVideo = onPlayVideo,
        onToggleFavorite = onToggleFavorite,
        onShareVideo = onShareVideo,
        onShowVideoInfo = onShowVideoInfo,
        onMoveToPrivateFolder = onMoveToPrivateFolder,
        onDeleteVideo = onDeleteVideo
    )
}

private fun LazyListScope.foldersTabItems(
    isCurrentTab: Boolean = true,
    selectedFolder: VideoFolder?,
    selectedCategory: LibraryCategory,
    selectedSmartPlaylist: SmartPlaylist? = null,
    selectedVolumeRoot: String?,
    viewMode: LibraryViewMode,
    displayMode: LibraryDisplayMode,
    searchQuery: String,
    isLoading: Boolean,
    showSkeleton: Boolean,
    libraryErrorMessage: String?,
    filteredFolders: List<VideoFolder>,
    filteredVideos: List<VideoItem>,
    filteredVideoRows: List<List<VideoItem>>,
    favoriteUris: Set<String>,
    screenMargin: Dp,
    onOpenFilterSheet: () -> Unit,
    onClearCategoryAndSearch: () -> Unit,
    onAddFolder: () -> Unit,
    onRetryLibrary: () -> Unit,
    onSelectFolder: (VideoFolder) -> Unit,
    selectionMode: Boolean = false,
    selectedFolderPaths: Set<String> = emptySet(),
    onToggleSelectionMode: () -> Unit = {},
    onLongPressFolder: (VideoFolder) -> Unit = {},
    onPlayVideo: (VideoItem) -> Unit,
    onToggleFavorite: (VideoItem) -> Unit,
    onShareVideo: (VideoItem) -> Unit,
    onShowVideoInfo: (VideoItem) -> Unit,
    onMoveToPrivateFolder: (VideoItem) -> Unit = {},
    onDeleteVideo: (VideoItem) -> Unit
) {
    if (selectedFolder == null) {
        item(key = "folders_controls") {
            val filterActive = selectedCategory != LibraryCategory.ALL || selectedSmartPlaylist != null || selectedVolumeRoot != null
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = screenMargin, vertical = GxTokens.Spacing.s6),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${filteredFolders.size} ${if (filteredFolders.size == 1) "folder" else "folders"}",
                    style = GxType.Footnote,
                    color = GravitTextSecondaryAccessible
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = GxTokens.Size.touchTargetAndroid, minHeight = GxTokens.Size.touchTargetAndroid)
                            .let { m -> if (isCurrentTab) m.testTag("library_select_folders_button") else m }
                            .gravitPressScale(pressedScale = 0.96f, enableHaptic = true, onClick = onToggleSelectionMode),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            modifier = Modifier
                                .height(GxTokens.Spacing.s36)
                                .clip(CircleShape)
                                .background(if (selectionMode) GravitPillFill else LocalGravitColors.current.surface)
                                .border(
                                    GxTokens.Spacing.hairline,
                                    GravitBorderSubtle.copy(alpha = 0.25f),
                                    CircleShape
                                )
                                .padding(horizontal = GxTokens.Spacing.s12),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (selectionMode) "Done" else "Select",
                                style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                                color = if (selectionMode) GravitPillText else GravitTextPrimary
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = GxTokens.Size.touchTargetAndroid, minHeight = GxTokens.Size.touchTargetAndroid)
                            .let { m -> if (isCurrentTab) m.testTag("library_filter_button") else m }
                            .gravitPressScale(pressedScale = 0.96f, enableHaptic = true, onClick = onOpenFilterSheet),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            modifier = Modifier
                                .height(GxTokens.Spacing.s36)
                                .clip(CircleShape)
                                .background(if (filterActive) GravitPillFill else LocalGravitColors.current.surface)
                                .border(
                                    GxTokens.Spacing.hairline,
                                    GravitBorderSubtle.copy(alpha = 0.25f),
                                    CircleShape
                                )
                                .padding(horizontal = GxTokens.Spacing.s12),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Tune,
                                contentDescription = "Filter",
                                tint = if (filterActive) GravitPillText else GravitTextPrimary,
                                modifier = Modifier.size(GxTokens.Size.iconSmall)
                            )
                            Text(
                                text = "Filter",
                                style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                                color = if (filterActive) GravitPillText else GravitTextPrimary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }

    if (libraryErrorMessage != null) {
        item(key = "folders_error") {
            GravitStateMessageCard(
                icon = Icons.Outlined.ErrorOutline,
                message = libraryErrorMessage,
                actionLabel = "Try again",
                onAction = onRetryLibrary,
                screenMargin = screenMargin
            )
        }
        return
    }

    if (showSkeleton && isLoading && filteredVideos.isEmpty() && filteredFolders.isEmpty()) {
        item(key = "folders_skeleton_loader") {
            Column(
                modifier = Modifier.padding(horizontal = screenMargin, vertical = GxTokens.Spacing.s8),
                verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
            ) {
                repeat(4) { GravitSkeletonRow() }
            }
        }
        return
    }

    if (selectedFolder == null) {
        if (filteredFolders.isEmpty() && !isLoading) {
            item(key = "folders_empty") {
                Spacer(Modifier.height(GxTokens.Spacing.s12))
                val isFiltered = searchQuery.isNotBlank() || selectedVolumeRoot != null
                GravitStateMessageCard(
                    icon = Icons.Outlined.Folder,
                    message = if (isFiltered) "No folders match your current search or filter." else "No video folders were found on this device.",
                    actionLabel = if (isFiltered) "Reset filter" else "Add a folder",
                    onAction = if (isFiltered) onClearCategoryAndSearch else onAddFolder,
                    screenMargin = screenMargin
                )
            }
        } else {
            itemsIndexed(
                items = filteredFolders,
                key = { _, folder -> "folder_${folder.path}" },
                contentType = { _, _ -> "dir_row" }
            ) { idx, folder ->
                val isFolderSelected = folder.path in selectedFolderPaths
                val rowShape = groupedRowShape(idx, filteredFolders.size, GxTokens.Radius.card)
                Column(
                    modifier = Modifier
                        .padding(horizontal = screenMargin)
                        .clip(rowShape)
                        .background(LocalGravitColors.current.surface)
                ) {
                    GravitDirectoryRow(
                        title = folder.name,
                        subtitle = "${folder.videos.size} ${if (folder.videos.size == 1) "video" else "videos"} · ${formatSize(folder.totalSizeBytes)}",
                        hasNew = folder.hasNew,
                        selected = isFolderSelected,
                        selectionMode = selectionMode,
                        screenMargin = GxTokens.Spacing.s14,
                        onLongPress = { onLongPressFolder(folder) },
                        onClick = { onSelectFolder(folder) }
                    )
                    if (idx < filteredFolders.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = GxTokens.Spacing.s14, end = GxTokens.Spacing.s14),
                            thickness = GxTokens.Spacing.hairline,
                            color = GravitBorderSubtle.copy(alpha = 0.25f)
                        )
                    }
                }
            }
        }
        return
    }

    if (filteredVideos.isEmpty() && !isLoading) {
        item(key = "folder_videos_empty") {
            Spacer(Modifier.height(GxTokens.Spacing.s12))
            val isFiltered = selectedCategory != LibraryCategory.ALL || searchQuery.isNotBlank() || selectedVolumeRoot != null
            GravitStateMessageCard(
                icon = Icons.Outlined.VideoLibrary,
                message = when {
                    isFiltered -> "No videos matched this filter."
                    else -> "No videos were found in this folder."
                },
                actionLabel = if (isFiltered) "Reset filter" else "Scan again",
                onAction = if (isFiltered) onClearCategoryAndSearch else onRetryLibrary,
                screenMargin = screenMargin
            )
        }
        return
    }

    lazyVideoCollectionItems(
        keyPrefix = "fld_${selectedFolder.path}",
        videos = filteredVideos,
        gridRows = filteredVideoRows,
        viewMode = viewMode,
        displayMode = displayMode,
        favoriteUris = favoriteUris,
        screenMargin = screenMargin,
        onPlayVideo = onPlayVideo,
        onToggleFavorite = onToggleFavorite,
        onShareVideo = onShareVideo,
        onShowVideoInfo = onShowVideoInfo,
        onMoveToPrivateFolder = onMoveToPrivateFolder,
        onDeleteVideo = onDeleteVideo
    )
}

private fun LazyListScope.togetherTabItems(
    jamAvailable: Boolean,
    jamActive: Boolean,
    jamFriends: List<FriendEntity>,
    screenMargin: Dp,
    onStartJam: () -> Unit,
    onJoinJam: () -> Unit,
    onScanJamQr: () -> Unit,
    onInviteJamFriend: (FriendEntity) -> Unit,
    onCheckPendingJamInvites: () -> Unit,
    onOpenJamFriends: () -> Unit
) {
    item(key = "together_actions") {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = screenMargin, vertical = GxTokens.Spacing.s12),
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                    .clip(RoundedCornerShape(GxTokens.Radius.card))
                    .background(GravitPillFill)
                    .testTag("together_start_button")
                    .gravitPressScale(pressedScale = 0.98f, enableHaptic = true, onClick = onStartJam)
                    .padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s14),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = GravitPillText,
                        modifier = Modifier.size(GxTokens.Size.iconMedium)
                    )
                    Text(
                        text = if (jamActive) "Manage active watch party" else "Start watch party",
                        style = GxType.Headline,
                        color = GravitPillText
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                        .clip(RoundedCornerShape(GxTokens.Radius.card))
                        .background(LocalGravitColors.current.surface)
                        .border(
                            GxTokens.Spacing.hairline,
                            GravitBorderSubtle.copy(alpha = 0.25f),
                            RoundedCornerShape(GxTokens.Radius.card)
                        )
                        .testTag("together_join_button")
                        .gravitPressScale(pressedScale = 0.98f, enableHaptic = true, onClick = onJoinJam)
                        .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s14),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Link,
                            contentDescription = null,
                            tint = GravitTextPrimary,
                            modifier = Modifier.size(GxTokens.Size.iconMedium)
                        )
                        Text(
                            text = "Join code",
                            style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                            color = GravitTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                        .clip(RoundedCornerShape(GxTokens.Radius.card))
                        .background(LocalGravitColors.current.surface)
                        .border(
                            GxTokens.Spacing.hairline,
                            GravitBorderSubtle.copy(alpha = 0.25f),
                            RoundedCornerShape(GxTokens.Radius.card)
                        )
                        .testTag("together_scan_qr_button")
                        .gravitPressScale(pressedScale = 0.98f, enableHaptic = true, onClick = onScanJamQr)
                        .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s14),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                    ) {
                        Icon(
                            imageVector = Icons.Default.QrCodeScanner,
                            contentDescription = null,
                            tint = GravitTextPrimary,
                            modifier = Modifier.size(GxTokens.Size.iconMedium)
                        )
                        Text(
                            text = "Scan QR",
                            style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                            color = GravitTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    item(key = "together_friends_header") {
        Spacer(Modifier.height(GxTokens.Spacing.s12))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = screenMargin),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Friends",
                style = GxType.Headline,
                color = GravitTextPrimary
            )
            if (jamAvailable) {
                Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(
                                minWidth = GxTokens.Size.touchTargetAndroid,
                                minHeight = GxTokens.Size.touchTargetAndroid
                            )
                            .clip(CircleShape)
                            .clickable(onClick = onCheckPendingJamInvites),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh invites",
                            tint = GravitTextSecondaryAccessible,
                            modifier = Modifier.size(GxTokens.Size.iconMedium)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                            .clip(RoundedCornerShape(GxTokens.Radius.chip))
                            .clickable(onClick = onOpenJamFriends)
                            .padding(horizontal = GxTokens.Spacing.s12),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Manage",
                            style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                            color = GravitTextPrimary
                        )
                    }
                }
            }
        }
    }

    if (!jamAvailable) {
        item(key = "together_unavailable") {
            Spacer(Modifier.height(GxTokens.Spacing.s8))
            GravitBentoCard(
                borderColor = GravitBorderSubtle.copy(alpha = 0.22f),
                modifier = Modifier.padding(horizontal = screenMargin)
            ) {
                Text(
                    text = "Encrypted watch party sync is unavailable on this build.",
                    style = GxType.Footnote,
                    color = GravitTextSecondaryAccessible,
                    modifier = Modifier.padding(GxTokens.Spacing.s16)
                )
            }
        }
    } else if (jamFriends.isEmpty()) {
        item(key = "together_friends_empty") {
            Spacer(Modifier.height(GxTokens.Spacing.s8))
            GravitBentoCard(
                borderColor = GravitBorderSubtle.copy(alpha = 0.22f),
                modifier = Modifier.padding(horizontal = screenMargin)
            ) {
                Text(
                    text = "Friends you save during a watch party appear here.",
                    style = GxType.Footnote,
                    color = GravitTextSecondaryAccessible,
                    modifier = Modifier.padding(GxTokens.Spacing.s16)
                )
            }
        }
    } else {
        item(key = "together_friends_card") {
            Spacer(Modifier.height(GxTokens.Spacing.s8))
            GravitBentoCard(
                borderColor = GravitBorderSubtle.copy(alpha = 0.22f),
                modifier = Modifier.padding(horizontal = screenMargin)
            ) {
                jamFriends.forEachIndexed { idx, friend ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                            .gravitPressScale(pressedScale = 0.985f, onClick = { onInviteJamFriend(friend) })
                            .padding(horizontal = GxTokens.Spacing.s14, vertical = GxTokens.Spacing.s12),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
                    ) {
                        GravitProfileAvatar(
                            displayName = friend.displayName,
                            size = GxTokens.Size.avatarTopBar
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                            ) {
                                Text(
                                    text = friend.displayName,
                                    style = GxType.Body,
                                    color = GravitTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (friend.verified) {
                                    Icon(
                                        imageVector = Icons.Default.VerifiedUser,
                                        contentDescription = "Verified friend",
                                        tint = LocalGravitColors.current.systemGreen,
                                        modifier = Modifier.size(GxTokens.Size.iconSmall)
                                    )
                                }
                            }
                            Text(
                                text = if (friend.blocked) "Blocked" else "Tap to start watching",
                                style = GxType.Footnote,
                                color = GravitTextSecondaryAccessible,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = GravitTextSecondaryAccessible,
                            modifier = Modifier.size(GxTokens.Size.iconMedium)
                        )
                    }
                    if (idx < jamFriends.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = GxTokens.Spacing.separatorInset, end = GxTokens.Spacing.s14),
                            thickness = GxTokens.Spacing.hairline,
                            color = GravitBorderSubtle.copy(alpha = 0.25f)
                        )
                    }
                }
            }
        }
    }
}

private fun groupedRowShape(idx: Int, count: Int, radius: Dp): Shape = when {
    count <= 1 -> RoundedCornerShape(radius)
    idx == 0 -> RoundedCornerShape(topStart = radius, topEnd = radius)
    idx == count - 1 -> RoundedCornerShape(bottomStart = radius, bottomEnd = radius)
    else -> RoundedCornerShape(0.dp)
}

private fun LazyListScope.lazyVideoCollectionItems(
    keyPrefix: String,
    videos: List<VideoItem>,
    gridRows: List<List<VideoItem>>,
    viewMode: LibraryViewMode,
    displayMode: LibraryDisplayMode,
    favoriteUris: Set<String>,
    screenMargin: Dp,
    onPlayVideo: (VideoItem) -> Unit,
    onToggleFavorite: (VideoItem) -> Unit,
    onShareVideo: (VideoItem) -> Unit,
    onShowVideoInfo: (VideoItem) -> Unit,
    onMoveToPrivateFolder: (VideoItem) -> Unit = {},
    onDeleteVideo: (VideoItem) -> Unit
) {
    when (viewMode) {
        LibraryViewMode.LIST -> {
            itemsIndexed(
                items = videos,
                key = { _, it -> "${keyPrefix}_l_${it.id}_${it.uri}" },
                contentType = { _, _ -> "video_row" }
            ) { idx, video ->
                val rowShape = groupedRowShape(idx, videos.size, GxTokens.Radius.card)
                Column(
                    modifier = Modifier
                        .padding(horizontal = screenMargin)
                        .clip(rowShape)
                        .background(LocalGravitColors.current.surface)
                ) {
                    GravitVideoRow(
                        video = video,
                        isFavorite = video.uri.toString() in favoriteUris,
                        displayMode = displayMode,
                        screenMargin = GxTokens.Spacing.s12,
                        endMargin = GxTokens.Spacing.s4,
                        onClick = { onPlayVideo(video) },
                        onToggleFavorite = { onToggleFavorite(video) },
                        onShare = { onShareVideo(video) },
                        onShowInfo = { onShowVideoInfo(video) },
                        onMoveToPrivate = { onMoveToPrivateFolder(video) },
                        onDelete = { onDeleteVideo(video) }
                    )
                    if (idx < videos.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = GxTokens.Spacing.separatorInset, end = GxTokens.Spacing.s14),
                            thickness = GxTokens.Spacing.hairline,
                            color = GravitBorderSubtle.copy(alpha = 0.25f)
                        )
                    }
                }
            }
        }

        LibraryViewMode.GRID -> {
            val spacing = if (displayMode == LibraryDisplayMode.COMPACT) {
                GxTokens.Spacing.s12
            } else {
                GxTokens.Spacing.s16
            }
            itemsIndexed(
                items = gridRows,
                key = { _, row -> "${keyPrefix}_g_${row[0].id}_${row[0].uri}" },
                contentType = { _, _ -> "video_grid_row" }
            ) { _, row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = screenMargin, end = screenMargin, bottom = spacing),
                    horizontalArrangement = Arrangement.spacedBy(spacing)
                ) {
                    val cols = row.size.coerceAtLeast(1)
                    row.forEach { video ->
                        Box(modifier = Modifier.weight(1f)) {
                            GravitVideoGridCard(
                                video = video,
                                isFavorite = video.uri.toString() in favoriteUris,
                                displayMode = displayMode,
                                onClick = { onPlayVideo(video) },
                                onToggleFavorite = { onToggleFavorite(video) },
                                onShare = { onShareVideo(video) },
                                onShowInfo = { onShowVideoInfo(video) },
                                onMoveToPrivate = { onMoveToPrivateFolder(video) },
                                onDelete = { onDeleteVideo(video) }
                            )
                        }
                    }
                    // Preserve column proportions when last row is partial
                    if (gridRows.firstOrNull()?.size != null) {
                        val expectedCols = gridRows.first().size
                        repeat((expectedCols - cols).coerceAtLeast(0)) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitleRow(title: String, meta: String, screenMargin: Dp) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = screenMargin),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = GxType.Headline,
            color = GravitTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(GxTokens.Spacing.s8))
        Text(
            text = meta,
            style = GxType.Footnote,
            color = GravitTextSecondaryAccessible
        )
    }
}

@Composable
private fun GravitStateMessageCard(
    icon: ImageVector,
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    screenMargin: Dp
) {
    GravitBentoCard(modifier = Modifier.padding(horizontal = screenMargin)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GxTokens.Spacing.s24, vertical = GxTokens.Spacing.s32),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s16)
        ) {
            Box(
                modifier = Modifier
                    .size(GxTokens.Size.touchTargetAndroid)
                    .clip(CircleShape)
                    .background(GravitElevated),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = GravitTextSecondaryAccessible,
                    modifier = Modifier.size(GxTokens.Size.iconStandard)
                )
            }
            Text(
                text = message,
                style = GxType.Subhead,
                color = GravitTextSecondaryAccessible,
                textAlign = TextAlign.Center
            )
            GravitPillButton(
                text = actionLabel,
                primary = true,
                onClick = onAction
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun LibraryFilterSheet(
    selectedCategory: LibraryCategory,
    selectedSmartPlaylist: SmartPlaylist? = null,
    continueWatchingCount: Int,
    viewMode: LibraryViewMode,
    displayMode: LibraryDisplayMode,
    sortOrder: SortOrder,
    sortReversed: Boolean,
    foldersFirst: Boolean,
    volumes: List<StorageVolumeSummary>,
    selectedVolumeRoot: String?,
    onSelectCategory: (LibraryCategory) -> Unit,
    onSelectSmartPlaylist: (SmartPlaylist?) -> Unit = {},
    onChangeViewMode: (LibraryViewMode) -> Unit,
    onChangeDisplayMode: (LibraryDisplayMode) -> Unit,
    onChangeSort: (SortOrder) -> Unit,
    onToggleSortDirection: () -> Unit,
    onToggleFoldersFirst: () -> Unit,
    onSelectVolumeRoot: (String?) -> Unit,
    onNewFolder: () -> Unit,
    onOpenPrivateFolder: () -> Unit = {},
    recycleBinCount: Int = 0,
    onOpenRecycleBin: () -> Unit = {},
    onOpenStatusSaver: () -> Unit = {},
    onOpenDownloader: () -> Unit = {},
    onRefresh: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = GravitGlassOpaque,
        contentColor = GravitTextPrimary,
        scrimColor = GravitScrim,
        shape = RoundedCornerShape(topStart = GxTokens.Radius.sheet, topEnd = GxTokens.Radius.sheet),
        dragHandle = { AppleSheetDragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = GxTokens.Spacing.marginPhone, vertical = GxTokens.Spacing.s8)
                .testTag("library_filter_sheet"),
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s16)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Filter and sort", style = GxType.Title, color = GravitTextPrimary)
                Box(
                    modifier = Modifier
                        .size(GxTokens.Size.touchTargetAndroid)
                        .clip(CircleShape)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = GravitTextSecondaryAccessible,
                        modifier = Modifier.size(GxTokens.Size.iconStandard)
                    )
                }
            }

            // Smart playlists section
            Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                Text(
                    "Smart playlists",
                    style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                    color = GravitTextSecondaryAccessible
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8),
                    verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    SmartPlaylist.entries.forEach { sp ->
                        SheetFilterPill(
                            label = sp.label,
                            selected = selectedSmartPlaylist == sp,
                            onClick = {
                                onSelectSmartPlaylist(if (selectedSmartPlaylist == sp) null else sp)
                            }
                        )
                    }
                }
            }

            // Category filter (old categories retained here)
            Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                Text(
                    "Category",
                    style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                    color = GravitTextSecondaryAccessible
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8),
                    verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    val orderedCategories = listOf(
                        LibraryCategory.ALL,
                        LibraryCategory.WATCHING,
                        LibraryCategory.FAVORITES,
                        LibraryCategory.RECENT,
                        LibraryCategory.UHD_HD,
                        LibraryCategory.SUBTITLED,
                        LibraryCategory.LONG_FORM
                    )
                    orderedCategories.forEach { cat ->
                        val label = if (cat == LibraryCategory.WATCHING && continueWatchingCount > 0) {
                            "${cat.label} ($continueWatchingCount)"
                        } else {
                            cat.label
                        }
                        SheetFilterPill(
                            label = label,
                            selected = selectedCategory == cat,
                            onClick = { onSelectCategory(cat) }
                        )
                    }
                }
            }

            // Layout: List & Grid only
            Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                Text(
                    "Layout",
                    style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                    color = GravitTextSecondaryAccessible
                )
                val layoutEntries = listOf(
                    LibraryViewMode.LIST to "List",
                    LibraryViewMode.GRID to "Grid"
                )
                val layoutIcons = listOf(
                    Icons.Default.ViewAgenda,
                    Icons.Default.GridView
                )
                GravitSegmentedPill(
                    tabs = layoutEntries.map { it.second },
                    icons = layoutIcons,
                    selectedIndex = layoutEntries.indexOfFirst { it.first == viewMode }.coerceAtLeast(0),
                    onSelect = { idx -> onChangeViewMode(layoutEntries[idx].first) }
                )
            }

            // Density
            Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                Text(
                    "Density",
                    style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                    color = GravitTextSecondaryAccessible
                )
                val densityEntries = LibraryDisplayMode.entries
                GravitSegmentedPill(
                    tabs = densityEntries.map { it.label },
                    selectedIndex = densityEntries.indexOf(displayMode).coerceAtLeast(0),
                    onSelect = { idx -> onChangeDisplayMode(densityEntries[idx]) }
                )
            }

            // Sort
            Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Sort by",
                        style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                        color = GravitTextSecondaryAccessible
                    )
                    val (asc, desc) = sortOrder.directionLabels()
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                            .clip(CircleShape)
                            .background(GravitElevated)
                            .clickable(onClick = onToggleSortDirection)
                            .padding(horizontal = GxTokens.Spacing.s12),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
                    ) {
                        Icon(Icons.Default.SwapVert, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(GxTokens.Size.iconSmall))
                        Text(
                            text = if (sortReversed) desc else asc,
                            style = GxType.Footnote,
                            color = GravitTextPrimary
                        )
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8),
                    verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    SortOrder.entries.forEach { order ->
                        SheetFilterPill(
                            label = order.label,
                            selected = order == sortOrder,
                            onClick = { onChangeSort(order) }
                        )
                    }
                }
            }

            if (volumes.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                    Text(
                        "Storage",
                        style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                        color = GravitTextSecondaryAccessible
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8),
                        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                    ) {
                        SheetFilterPill("All", selectedVolumeRoot == null) {
                            onSelectVolumeRoot(null)
                        }
                        volumes.forEach { vol ->
                            SheetFilterPill("${vol.label} (${vol.videoCount})", selectedVolumeRoot == vol.rootPath) {
                                onSelectVolumeRoot(vol.rootPath)
                            }
                        }
                    }
                }
            }

            GravitBentoCard(fillColor = gravitSheetCardFill()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                        .clickable { onToggleFoldersFirst() }
                        .padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s12),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Show folders first", style = GxType.Body, color = GravitTextPrimary)
                    GravitMonochromeSwitch(checked = foldersFirst, onCheckedChange = { onToggleFoldersFirst() })
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                Text(
                    "Library & tools",
                    style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                    color = GravitTextSecondaryAccessible
                )
                GravitBentoCard(fillColor = gravitSheetCardFill()) {
                    GravitActionRow(
                        icon = Icons.Default.CreateNewFolder,
                        title = "Add a folder",
                        subtitle = "Create a folder in your library",
                        onClick = onNewFolder
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(start = GxTokens.Spacing.separatorInset),
                        thickness = GxTokens.Spacing.hairline,
                        color = GravitBorderSubtle.copy(alpha = 0.25f)
                    )
                    GravitActionRow(
                        icon = Icons.Default.Lock,
                        title = "Private folder",
                        subtitle = "Biometric-locked vault",
                        modifier = Modifier.testTag("private_folder_entry"),
                        onClick = onOpenPrivateFolder
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(start = GxTokens.Spacing.separatorInset),
                        thickness = GxTokens.Spacing.hairline,
                        color = GravitBorderSubtle.copy(alpha = 0.25f)
                    )
                    GravitActionRow(
                        icon = Icons.Default.Delete,
                        title = if (recycleBinCount > 0) "Recycle Bin ($recycleBinCount)" else "Recycle Bin",
                        subtitle = "Recover recently deleted videos",
                        modifier = Modifier.testTag("recycle_bin_entry"),
                        onClick = onOpenRecycleBin
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(start = GxTokens.Spacing.separatorInset),
                        thickness = GxTokens.Spacing.hairline,
                        color = GravitBorderSubtle.copy(alpha = 0.25f)
                    )
                    GravitActionRow(
                        icon = Icons.Default.Visibility,
                        title = "Status Saver",
                        subtitle = "Hidden .nomedia & WhatsApp statuses",
                        onClick = onOpenStatusSaver
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(start = GxTokens.Spacing.separatorInset),
                        thickness = GxTokens.Spacing.hairline,
                        color = GravitBorderSubtle.copy(alpha = 0.25f)
                    )
                    GravitActionRow(
                        icon = Icons.Default.Download,
                        title = "Link Downloader",
                        subtitle = "Save videos or playlists from a URL",
                        onClick = onOpenDownloader
                    )
                }
            }

            GravitPillButton(
                text = "Refresh library",
                icon = Icons.Default.Refresh,
                primary = true,
                onClick = onRefresh,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(GxTokens.Spacing.s12))
        }
    }
}

@Composable
private fun SheetFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
            .clip(RoundedCornerShape(GxTokens.Radius.chip))
            .background(if (selected) GravitPillFill else GravitElevated)
            .semantics {
                this.selected = selected
                role = Role.Button
            }
            .clickable(onClick = onClick)
            .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s8),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = GxType.Footnote.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
            color = if (selected) GravitPillText else GravitTextPrimary
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickActionsSheet(
    isDarkTheme: Boolean,
    jamAvailable: Boolean,
    onOpenFile: () -> Unit,
    onOpenStream: () -> Unit,
    onOpenNetworkShares: () -> Unit = {},
    onOpenDownloader: () -> Unit = {},
    onOpenStatusSaver: () -> Unit = {},
    onNewFolder: () -> Unit,
    onPlayDemoReel: () -> Unit,
    onOpenJam: () -> Unit,
    onToggleTheme: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = GravitGlassOpaque,
        contentColor = GravitTextPrimary,
        scrimColor = GravitScrim,
        shape = RoundedCornerShape(topStart = GxTokens.Radius.sheet, topEnd = GxTokens.Radius.sheet),
        dragHandle = { AppleSheetDragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = GxTokens.Spacing.marginPhone, vertical = GxTokens.Spacing.s8),
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
        ) {
            Text("Open media", style = GxType.Title, color = GravitTextPrimary)
            GravitBentoCard(fillColor = gravitSheetCardFill()) {
                GravitActionRow(
                    icon = Icons.Default.FolderOpen,
                    title = "Open local file",
                    subtitle = "Browse device storage or SD card",
                    onClick = onOpenFile
                )
                HorizontalDivider(
                    modifier = Modifier.padding(start = GxTokens.Spacing.separatorInset),
                    thickness = GxTokens.Spacing.hairline,
                    color = GravitBorderSubtle
                )
                GravitActionRow(
                    icon = Icons.Default.Link,
                    title = "Play network stream",
                    subtitle = "Open an MP4, HLS, or DASH address",
                    onClick = onOpenStream
                )
                HorizontalDivider(
                    modifier = Modifier.padding(start = GxTokens.Spacing.separatorInset),
                    thickness = GxTokens.Spacing.hairline,
                    color = GravitBorderSubtle
                )
                GravitActionRow(
                    icon = Icons.Outlined.Dns,
                    title = "Network shares",
                    subtitle = "Browse SMB, WebDAV, and DLNA servers",
                    modifier = Modifier.testTag("open_network_shares_button"),
                    onClick = onOpenNetworkShares
                )
                HorizontalDivider(
                    modifier = Modifier.padding(start = GxTokens.Spacing.separatorInset),
                    thickness = GxTokens.Spacing.hairline,
                    color = GravitBorderSubtle
                )
                GravitActionRow(
                    icon = Icons.Default.Download,
                    title = "Link & playlist downloader",
                    subtitle = "Instagram, Pinterest, playlists, or any URL",
                    onClick = onOpenDownloader
                )
                HorizontalDivider(
                    modifier = Modifier.padding(start = GxTokens.Spacing.separatorInset),
                    thickness = GxTokens.Spacing.hairline,
                    color = GravitBorderSubtle
                )
                GravitActionRow(
                    icon = Icons.Default.Visibility,
                    title = "Hidden media & status saver",
                    subtitle = "Uncover .nomedia videos & save WhatsApp statuses",
                    onClick = onOpenStatusSaver
                )
                HorizontalDivider(
                    modifier = Modifier.padding(start = GxTokens.Spacing.separatorInset),
                    thickness = GxTokens.Spacing.hairline,
                    color = GravitBorderSubtle
                )
                GravitActionRow(
                    icon = Icons.Default.CreateNewFolder,
                    title = "Add a folder",
                    subtitle = "Create a folder in your library",
                    onClick = onNewFolder
                )
                HorizontalDivider(
                    modifier = Modifier.padding(start = GxTokens.Spacing.separatorInset),
                    thickness = GxTokens.Spacing.hairline,
                    color = GravitBorderSubtle
                )
                GravitActionRow(
                    icon = Icons.Default.AutoAwesome,
                    title = "Play demo reel",
                    subtitle = "Watch the built-in 720p test video",
                    onClick = onPlayDemoReel
                )
                if (jamAvailable) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = GxTokens.Spacing.separatorInset),
                        thickness = GxTokens.Spacing.hairline,
                        color = GravitBorderSubtle
                    )
                    GravitActionRow(
                        icon = Icons.Outlined.Group,
                        title = "Start or join watch party",
                        subtitle = "Open the Together tab",
                        onClick = onOpenJam
                    )
                }
                HorizontalDivider(
                    modifier = Modifier.padding(start = GxTokens.Spacing.separatorInset),
                    thickness = GxTokens.Spacing.hairline,
                    color = GravitBorderSubtle
                )
                GravitActionRow(
                    icon = if (isDarkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                    title = if (isDarkTheme) "Use light appearance" else "Use dark appearance",
                    subtitle = "Switch appearance theme",
                    onClick = onToggleTheme
                )
            }
            Spacer(Modifier.height(GxTokens.Spacing.s12))
        }
    }
}

@Composable
private fun GravitActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
            .gravitPressScale(pressedScale = 0.985f, enableHaptic = true, onClick = onClick)
            .padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s12),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GravitIconTile(
            icon = icon,
            tint = GravitTextPrimary,
            tileSize = GxTokens.Size.avatarTopBar,
            cornerRadius = GxTokens.Radius.chip,
            iconSize = GxTokens.Size.iconMedium
        )
        Spacer(Modifier.width(GxTokens.Spacing.s14))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = GxType.Body, color = GravitTextPrimary)
            Text(subtitle, style = GxType.Footnote, color = GravitTextSecondaryAccessible, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = GravitTextSecondaryAccessible, modifier = Modifier.size(GxTokens.Size.iconMedium))
    }
}

@Composable
private fun CleanNavBackButton(
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .defaultMinSize(minWidth = GxTokens.Size.touchTargetAndroid, minHeight = GxTokens.Size.touchTargetAndroid)
            .clip(CircleShape)
            .gravitPressScale(pressedScale = 0.94f, enableHaptic = true, onClick = onClick)
            .padding(end = GxTokens.Spacing.s8),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = label,
            tint = GravitTextPrimary,
            modifier = Modifier.size(GxTokens.Size.iconStandard)
        )
        Spacer(Modifier.width(GxTokens.Spacing.s6))
        Text(
            label,
            style = GxType.Headline,
            color = GravitTextPrimary
        )
    }
}

@Composable
private fun GravitContinueCard(video: VideoItem, onClick: () -> Unit) {
    val progress = if (video.durationMs > 0L) {
        (video.resumePositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0.05f, 1f)
    } else 0.12f
    val remainingMs = (video.durationMs - video.resumePositionMs).coerceAtLeast(0L)
    val barFill = if (GravitIsDark) GravitAccent else GxTokens.Colors.VideoHud.text

    Column(
        modifier = Modifier
            .width(176.dp)
            .gravitPressScale(pressedScale = 0.97f, enableHaptic = true, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(GxTokens.Radius.thumbnail))
        ) {
            AppleVideoThumbnail(
                uri = video.uri,
                shape = RoundedCornerShape(GxTokens.Radius.thumbnail),
                showPlayIconOnEmpty = false,
                showBorder = true,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(GxTokens.Spacing.s28)
                    .clip(CircleShape)
                    .background(GxTokens.Colors.VideoHud.glass),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = GxTokens.Colors.VideoHud.text, modifier = Modifier.size(GxTokens.Size.iconSmall))
            }
            // Required 3 dp bottom progress bar
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(GxTokens.Size.progressBar)
                    .background(GxTokens.Colors.VideoHud.trackNeutral)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .fillMaxHeight()
                        .background(barFill)
                )
            }
        }
        Spacer(Modifier.height(GxTokens.Spacing.s6))
        Text(
            text = video.title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
            color = GravitTextPrimary
        )
        Spacer(Modifier.height(GxTokens.Spacing.s2))
        Text(
            text = "${formatTimeMs(remainingMs)} left",
            style = GxType.Caption,
            color = GravitTextSecondaryAccessible,
            maxLines = 1
        )
    }
}

@Composable
private fun GravitCompactReelCard(
    video: VideoItem,
    onClick: () -> Unit
) {
    val hasProgress = video.durationMs > 0L && video.resumePositionMs > 1000L
    val progress = if (hasProgress) {
        (video.resumePositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0.05f, 1f)
    } else 0f
    val barFill = if (GravitIsDark) GravitAccent else GxTokens.Colors.VideoHud.text

    Column(
        modifier = Modifier
            .width(184.dp)
            .gravitPressScale(pressedScale = 0.97f, enableHaptic = true, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(GxTokens.Radius.thumbnail))
        ) {
            AppleVideoThumbnail(
                uri = video.uri,
                shape = RoundedCornerShape(GxTokens.Radius.thumbnail),
                showBorder = true,
                iconSize = GxTokens.Size.iconMedium,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(GxTokens.Spacing.s6)
                    .clip(RoundedCornerShape(GxTokens.Radius.chip))
                    .background(GxTokens.Colors.VideoHud.glass)
                    .padding(horizontal = GxTokens.Spacing.s6, vertical = GxTokens.Spacing.s2)
            ) {
                Text(
                    text = formatTimeMs(video.durationMs),
                    style = GxType.Caption,
                    color = GxTokens.Colors.VideoHud.text
                )
            }
            if (hasProgress) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(GxTokens.Size.progressBar)
                        .background(GxTokens.Colors.VideoHud.trackNeutral)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .fillMaxHeight()
                            .background(barFill)
                    )
                }
            }
        }
        Spacer(Modifier.height(GxTokens.Spacing.s8))
        Text(
            text = video.title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
            color = GravitTextPrimary
        )
        Spacer(Modifier.height(GxTokens.Spacing.s2))
        Text(
            text = "${video.resolutionLabel} · ${formatSize(video.sizeBytes)}",
            style = GxType.Footnote,
            color = GravitTextSecondaryAccessible,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun GravitDirectoryRow(
    title: String,
    subtitle: String,
    hasNew: Boolean,
    selected: Boolean = false,
    selectionMode: Boolean = false,
    screenMargin: Dp,
    onLongPress: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
            .then(
                if (selected) Modifier.background(GravitElevated) else Modifier
            )
            .gravitPressScale(pressedScale = 0.985f, onLongPress = onLongPress, onClick = onClick)
            .padding(horizontal = screenMargin, vertical = GxTokens.Spacing.s12),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GravitIconTile(
            icon = if (selected) Icons.Default.Check else gravitThemedIcon(Icons.Rounded.Folder, Icons.Outlined.Folder),
            tint = if (selected) GravitPillFill else GravitTextPrimary,
            tileSize = GxTokens.Size.avatarTopBar,
            cornerRadius = GxTokens.Radius.card,
            iconSize = GxTokens.Size.iconStandard
        )
        Spacer(Modifier.width(GxTokens.Spacing.s14))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
            ) {
                Text(
                    text = title,
                    style = GxType.Body.copy(fontWeight = FontWeight.SemiBold),
                    color = GravitTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (hasNew) {
                    Box(
                        modifier = Modifier
                            .size(GxTokens.Size.syncDot)
                            .clip(CircleShape)
                            .background(GravitAccent)
                    )
                }
            }
            Spacer(Modifier.height(GxTokens.Spacing.s2))
            Text(
                text = subtitle,
                style = GxType.Footnote,
                color = GravitTextSecondaryAccessible,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (selectionMode && !selected) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .border(1.5.dp, GravitTextSecondaryAccessible, CircleShape)
            )
        } else {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = GravitTextSecondaryAccessible, modifier = Modifier.size(GxTokens.Size.iconMedium))
        }
    }
}

@Composable
private fun FolderSelectionActionDock(
    selectedFolderCount: Int,
    selectedVideoCount: Int,
    onSelectAll: () -> Unit,
    onPlaySelected: () -> Unit,
    onToggleHide: () -> Unit,
    onMovePrivate: () -> Unit,
    onMoveRecycleBin: () -> Unit,
    onExclude: () -> Unit,
    onShowProperties: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    GravitBentoCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("folder_selection_action_dock"),
        fillColor = GravitGlassOpaque
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s10),
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (selectedFolderCount > 0) {
                        "$selectedFolderCount folder(s) · $selectedVideoCount video(s)"
                    } else {
                        "Tap folders to select"
                    },
                    style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                    color = GravitTextPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                    GravitPillButton(text = "All", primary = false, onClick = onSelectAll)
                    GravitPillButton(text = "Done", primary = true, onClick = onDone)
                }
            }
            if (selectedFolderCount > 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    if (selectedVideoCount > 0) {
                        GravitPillButton(text = "Play", primary = true, onClick = onPlaySelected)
                    }
                    GravitPillButton(text = "Hide / Unhide", primary = false, onClick = onToggleHide)
                    if (selectedVideoCount > 0) {
                        GravitPillButton(text = "Private", primary = false, onClick = onMovePrivate)
                        GravitPillButton(text = "Recycle", primary = false, onClick = onMoveRecycleBin)
                    }
                    GravitPillButton(text = "Exclude", primary = false, onClick = onExclude)
                    GravitPillButton(text = "Properties", primary = false, onClick = onShowProperties)
                }
            }
        }
    }
}

@Composable
private fun GravitVideoRow(
    video: VideoItem,
    isFavorite: Boolean,
    displayMode: LibraryDisplayMode = LibraryDisplayMode.STANDARD,
    screenMargin: Dp,
    endMargin: Dp = GxTokens.Spacing.s8,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShare: () -> Unit,
    onShowInfo: () -> Unit,
    onMoveToPrivate: () -> Unit = {},
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val compact = displayMode == LibraryDisplayMode.COMPACT
    val clean = displayMode == LibraryDisplayMode.CLEAN
    val hasProgress = video.durationMs > 0L && video.resumePositionMs > 1000L
    val progress = if (hasProgress) {
        (video.resumePositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0.04f, 1f)
    } else 0f
    val watchedPct = if (hasProgress) {
        ((video.resumePositionMs.toFloat() / video.durationMs.toFloat()) * 100f).roundToInt().coerceIn(1, 99)
    } else 0
    val remainingMs = (video.durationMs - video.resumePositionMs).coerceAtLeast(0L)
    val barFill = if (GravitIsDark) GravitAccent else GxTokens.Colors.VideoHud.text

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
            .testTag("library_video_item")
            .gravitPressScale(pressedScale = 0.985f, enableHaptic = true, onClick = onClick)
            .padding(
                start = screenMargin,
                end = endMargin,
                top = if (compact) GxTokens.Spacing.s8 else GxTokens.Spacing.s12,
                bottom = if (compact) GxTokens.Spacing.s8 else GxTokens.Spacing.s12
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(GxTokens.Size.thumbListWidth)
                .height(GxTokens.Size.thumbListHeight)
        ) {
            AppleVideoThumbnail(
                uri = video.uri,
                shape = RoundedCornerShape(GxTokens.Radius.thumbnail),
                showBorder = true,
                modifier = Modifier.fillMaxSize()
            )
            if (!clean) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(GxTokens.Spacing.s4)
                        .clip(RoundedCornerShape(GxTokens.Radius.chip))
                        .background(GxTokens.Colors.VideoHud.glass)
                        .padding(horizontal = GxTokens.Spacing.s6, vertical = GxTokens.Spacing.s2)
                ) {
                    Text(
                        text = if (hasProgress) "${watchedPct}%" else formatTimeMs(video.durationMs),
                        style = GxType.Caption,
                        color = GxTokens.Colors.VideoHud.text
                    )
                }
            }
            if (hasProgress && !clean) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(GxTokens.Size.progressBar)
                        .background(GxTokens.Colors.VideoHud.trackNeutral)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .fillMaxHeight()
                            .background(barFill)
                    )
                }
            }
        }
        Spacer(Modifier.width(GxTokens.Spacing.s12))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = video.title,
                maxLines = if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis,
                style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                color = GravitTextPrimary
            )
            if (!clean) {
                Spacer(Modifier.height(GxTokens.Spacing.s4))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
                ) {
                    val line = if (hasProgress) {
                        "${formatTimeMs(remainingMs)} left · ${video.resolutionLabel} · ${formatSize(video.sizeBytes)}"
                    } else {
                        "${video.resolutionLabel} · ${formatSize(video.sizeBytes)}"
                    }
                    Text(
                        text = line,
                        style = GxType.Footnote,
                        color = GravitTextSecondaryAccessible,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (video.subtitleUri != null) {
                        Icon(
                            imageVector = Icons.Default.ClosedCaption,
                            contentDescription = "Subtitles available",
                            tint = GravitTextSecondaryAccessible,
                            modifier = Modifier.size(GxTokens.Size.iconSmall)
                        )
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (isFavorite) {
                Box(
                    modifier = Modifier
                        .size(GxTokens.Size.touchTargetAndroid)
                        .clip(CircleShape)
                        .gravitPressScale(pressedScale = 0.88f, enableHaptic = true, onClick = onToggleFavorite),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = "Remove favorite",
                        tint = GravitAccent,
                        modifier = Modifier.size(GxTokens.Size.iconMedium)
                    )
                }
            }
            Box {
                Box(
                    modifier = Modifier
                        .size(GxTokens.Size.touchTargetAndroid)
                        .clip(CircleShape)
                        .clickable { menuOpen = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.MoreHoriz, contentDescription = "More actions", tint = GravitTextSecondaryAccessible, modifier = Modifier.size(GxTokens.Size.iconStandard))
                }
                GravitVideoDropdownMenu(
                    expanded = menuOpen,
                    onDismiss = { menuOpen = false },
                    isFavorite = isFavorite,
                    isBuiltInSample = video.isBuiltInSample,
                    onPlay = onClick,
                    onToggleFavorite = onToggleFavorite,
                    onShowInfo = onShowInfo,
                    onShare = onShare,
                    onMoveToPrivate = onMoveToPrivate,
                    onDelete = onDelete
                )
            }
        }
    }
}

@Composable
private fun GravitVideoGridCard(
    video: VideoItem,
    isFavorite: Boolean,
    displayMode: LibraryDisplayMode = LibraryDisplayMode.STANDARD,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShare: () -> Unit,
    onShowInfo: () -> Unit,
    onMoveToPrivate: () -> Unit = {},
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val clean = displayMode == LibraryDisplayMode.CLEAN
    val hasProgress = video.durationMs > 0L && video.resumePositionMs > 1000L
    val progress = if (hasProgress) {
        (video.resumePositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0.04f, 1f)
    } else 0f
    val barFill = if (GravitIsDark) GravitAccent else GxTokens.Colors.VideoHud.text

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("library_video_item")
            .gravitPressScale(pressedScale = 0.97f, enableHaptic = true, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(GxTokens.Radius.thumbnail))
        ) {
            AppleVideoThumbnail(
                uri = video.uri,
                shape = RoundedCornerShape(GxTokens.Radius.thumbnail),
                showBorder = true,
                iconSize = GxTokens.Size.iconStandard,
                modifier = Modifier.fillMaxSize()
            )
            if (!clean) {
                if (isFavorite) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(GxTokens.Spacing.s4)
                            .size(GxTokens.Size.touchTargetAndroid)
                            .clip(CircleShape)
                            .clickable(onClick = onToggleFavorite),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(GxTokens.Size.jamAvatar)
                                .clip(CircleShape)
                                .background(GxTokens.Colors.VideoHud.glass),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Star,
                                contentDescription = "Remove favorite",
                                tint = GxTokens.Colors.VideoHud.text,
                                modifier = Modifier.size(GxTokens.Size.iconSmall)
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(GxTokens.Spacing.s6)
                        .clip(RoundedCornerShape(GxTokens.Radius.chip))
                        .background(GxTokens.Colors.VideoHud.glass)
                        .padding(horizontal = GxTokens.Spacing.s6, vertical = GxTokens.Spacing.s2)
                ) {
                    Text(
                        text = formatTimeMs(video.durationMs),
                        style = GxType.Caption,
                        color = GxTokens.Colors.VideoHud.text
                    )
                }
            }
            if (hasProgress && !clean) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(GxTokens.Size.progressBar)
                        .background(GxTokens.Colors.VideoHud.trackNeutral)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .fillMaxHeight()
                            .background(barFill)
                    )
                }
            }
        }
        val remainingMs = (video.durationMs - video.resumePositionMs).coerceAtLeast(0L)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = GxTokens.Spacing.s8),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = video.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                    color = GravitTextPrimary
                )
                if (!clean) {
                    Spacer(Modifier.height(GxTokens.Spacing.s2))
                    Text(
                        text = if (hasProgress) {
                            "${formatTimeMs(remainingMs)} left · ${video.resolutionLabel}"
                        } else {
                            "${video.resolutionLabel} · ${formatSize(video.sizeBytes)}"
                        },
                        style = GxType.Footnote,
                        color = GravitTextSecondaryAccessible,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box {
                Box(
                    modifier = Modifier
                        .size(GxTokens.Size.touchTargetAndroid)
                        .clip(CircleShape)
                        .clickable { menuOpen = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.MoreHoriz, contentDescription = "More actions", tint = GravitTextSecondaryAccessible, modifier = Modifier.size(GxTokens.Size.iconStandard))
                }
                GravitVideoDropdownMenu(
                    expanded = menuOpen,
                    onDismiss = { menuOpen = false },
                    isFavorite = isFavorite,
                    isBuiltInSample = video.isBuiltInSample,
                    onPlay = onClick,
                    onToggleFavorite = onToggleFavorite,
                    onShowInfo = onShowInfo,
                    onShare = onShare,
                    onMoveToPrivate = onMoveToPrivate,
                    onDelete = onDelete
                )
            }
        }
    }
}

@Composable
private fun GravitVideoDropdownMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    isFavorite: Boolean,
    isBuiltInSample: Boolean,
    onPlay: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShowInfo: () -> Unit,
    onShare: () -> Unit,
    onMoveToPrivate: () -> Unit = {},
    onDelete: () -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(GxTokens.Radius.card),
        containerColor = GravitGlassOpaque
    ) {
        DropdownMenuItem(
            leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(GxTokens.Size.iconMedium)) },
            text = { Text("Play", style = GxType.Subhead, color = GravitTextPrimary) },
            onClick = { onDismiss(); onPlay() }
        )
        DropdownMenuItem(
            leadingIcon = {
                Icon(
                    if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                    contentDescription = null,
                    tint = GravitTextPrimary,
                    modifier = Modifier.size(GxTokens.Size.iconMedium)
                )
            },
            text = { Text(if (isFavorite) "Remove favorite" else "Add to favorites", style = GxType.Subhead, color = GravitTextPrimary) },
            onClick = { onDismiss(); onToggleFavorite() }
        )
        DropdownMenuItem(
            leadingIcon = { Icon(Icons.Default.Info, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(GxTokens.Size.iconMedium)) },
            text = { Text("Properties", style = GxType.Subhead, color = GravitTextPrimary) },
            onClick = { onDismiss(); onShowInfo() }
        )
        DropdownMenuItem(
            leadingIcon = { Icon(Icons.Default.Share, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(GxTokens.Size.iconMedium)) },
            text = { Text("Share", style = GxType.Subhead, color = GravitTextPrimary) },
            onClick = { onDismiss(); onShare() }
        )
        if (!isBuiltInSample) {
            DropdownMenuItem(
                leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(GxTokens.Size.iconMedium)) },
                text = { Text("Move to Private folder", style = GxType.Subhead, color = GravitTextPrimary) },
                onClick = { onDismiss(); onMoveToPrivate() }
            )
            DropdownMenuItem(
                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = GravitTextSecondaryAccessible, modifier = Modifier.size(GxTokens.Size.iconMedium)) },
                text = { Text("Delete", style = GxType.Subhead, color = GravitTextPrimary) },
                onClick = { onDismiss(); onDelete() }
            )
        }
    }
}

@Composable
private fun GxDockedBottomNav(
    tabs: List<LibraryRootTab>,
    selectedTab: LibraryRootTab,
    reduceMotion: Boolean,
    onSelectTab: (LibraryRootTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = GravitIsDark
    val haptic = LocalHapticFeedback.current
    val barFill = if (isDark) GravitSidebar else GxTokens.Colors.Light.background
    val topLineColor = if (isDark) Color.White.copy(alpha = 0.08f) else GravitBorderSubtle.copy(alpha = 0.25f)
    val activeIndicatorFill = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)
    val activeTint = GravitTextPrimary
    val inactiveTint = GravitTextSecondaryAccessible

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(barFill)
    ) {
        HorizontalDivider(
            thickness = GxTokens.Spacing.hairline,
            color = topLineColor
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(60.dp)
                .padding(horizontal = GxTokens.Spacing.s12),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { idx, tab ->
                val interactionSource = remember { MutableInteractionSource() }
                val isPressed by interactionSource.collectIsPressedAsState()
                val isSelected = selectedTab == tab

                val pressScale by animateFloatAsState(
                    targetValue = if (isPressed && !reduceMotion) 0.94f else 1f,
                    animationSpec = if (reduceMotion) snap() else GravitMotion.microSpring(),
                    label = "dockNavPress$idx"
                )
                val pillAlpha by animateFloatAsState(
                    targetValue = if (isSelected) 1f else 0f,
                    animationSpec = if (reduceMotion) snap() else GravitMotion.fadeSpec(),
                    label = "dockNavPill$idx"
                )
                val contentTint = if (isSelected) activeTint else inactiveTint
                val itemShape = RoundedCornerShape(GxTokens.Radius.card)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                        .testTag("tab_${tab.name.lowercase()}")
                        .clip(itemShape)
                        .gxDpadFocusable(itemShape)
                        .semantics {
                            selected = isSelected
                            role = Role.Tab
                        }
                        .graphicsLayer {
                            scaleX = pressScale
                            scaleY = pressScale
                        }
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectTab(tab)
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(GxTokens.Spacing.s48 + GxTokens.Spacing.s4)
                            .height(GxTokens.Spacing.s28)
                            .clip(CircleShape)
                            .background(activeIndicatorFill.copy(alpha = activeIndicatorFill.alpha * pillAlpha)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
                            contentDescription = null,
                            tint = contentTint,
                            modifier = Modifier.size(GxTokens.Size.iconMedium)
                        )
                    }
                    Spacer(Modifier.height(GxTokens.Spacing.s2))
                    Text(
                        text = tab.label,
                        style = GxType.Caption.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = contentTint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private fun formatSize(bytes: Long): String {
    if (bytes <= 0L) return "Stream"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        String.format(java.util.Locale.US, "%.1f GB", mb / 1024.0)
    } else {
        String.format(java.util.Locale.US, "%.1f MB", mb)
    }
}
