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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Hd
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.HourglassBottom
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.SortByAlpha
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Timelapse
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.outlined.ViewHeadline
import androidx.compose.material.icons.outlined.ViewStream
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.playx.player.BuildConfig
import com.playx.player.jam.friends.FriendEntity
import com.playx.player.model.DeviceStorageVolume
import com.playx.player.model.ExplorerDirectorySnapshot
import com.playx.player.model.ExplorerFileItem
import com.playx.player.model.ExplorerFileKind
import com.playx.player.model.ExplorerSubfolder
import com.playx.player.model.LibraryCategory
import com.playx.player.model.LibraryViewMode
import com.playx.player.model.ProfileAvatarStyle
import com.playx.player.model.SortOrder
import com.playx.player.model.StorageVolumeSummary
import com.playx.player.model.VideoFolder
import com.playx.player.model.VideoItem
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import com.playx.player.data.HiddenAndStatusSnapshot
import com.playx.player.data.HiddenMediaItem
import com.playx.player.data.PrivateVaultEntry
import com.playx.player.data.RecycleBinEntry
import com.playx.player.data.StatusMediaItem
import com.playx.player.download.DownloadMode
import com.playx.player.download.DownloadQuality
import com.playx.player.download.DownloadRequestOptions
import com.playx.player.download.LinkDownloadJob
import com.playx.player.download.LinkDownloadStatus
import com.playx.player.download.MediaAssetKind
import com.playx.player.download.PlatformKind
import com.playx.player.download.PlaylistLinkDetector
import com.playx.player.download.UrlInspectionResult
import com.playx.player.ui.components.DownloaderFullPageBrowser
import com.playx.player.ui.components.UniversalLinkDownloaderPanel
import com.playx.player.ui.components.StatusSaverPageContent
import com.playx.player.subtitles.TranscriptHit
import com.playx.player.network.DiscoveredServer
import com.playx.player.network.NetworkEntry
import com.playx.player.network.NetworkServerConfig
import com.playx.player.ui.components.AddNetworkServerContent
import com.playx.player.ui.components.AppleSheetDragHandle
import com.playx.player.ui.components.NetworkShareBrowserContent
import com.playx.player.ui.components.NetworkSharesSectionCard
import com.playx.player.ui.components.PrivateFolderContent
import com.playx.player.ui.components.RecycleBinContent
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
import com.playx.player.ui.components.GravitNavBackButton
import com.playx.player.ui.components.GravitPillButton
import com.playx.player.ui.components.GravitProfileAvatar
import com.playx.player.ui.components.GravitSegmentedPill
import com.playx.player.ui.components.GravitSkeletonRow
import com.playx.player.ui.components.GravitStatusBarBlurContainer
import com.playx.player.ui.components.GravitTextField
import com.playx.player.ui.components.rememberStatusBarScrollProgress
import com.playx.player.ui.components.formatTimeMs
import com.playx.player.ui.components.gravitPressScale
import com.playx.player.ui.components.gravitSheetCardFill
import com.playx.player.ui.components.gravitThemedIcon
import com.playx.player.ui.components.gxDpadFocusable
import com.playx.player.ui.components.gxFloatingElevation
import com.playx.player.ui.components.rememberReduceMotion
import com.playx.player.ui.components.rememberReduceTransparency
import com.playx.player.ui.theme.Echo
import com.playx.player.ui.theme.EchoDivider
import com.playx.player.ui.theme.EchoMaterialEdge
import com.playx.player.ui.theme.EchoMaterialKind
import com.playx.player.ui.theme.EchoShapes
import com.playx.player.ui.theme.SquircleShape
import com.playx.player.ui.theme.echoChromeShadow
import com.playx.player.ui.theme.echoMaterial
import com.playx.player.ui.theme.eyebrow
import com.playx.player.ui.theme.tabularFigures
import com.playx.player.ui.theme.GravitAccent
import com.playx.player.ui.theme.GravitBorderSubtle
import com.playx.player.ui.theme.GravitElevated
import com.playx.player.ui.theme.GravitGlass
import com.playx.player.ui.theme.GravitGlassOpaque
import com.playx.player.ui.theme.GravitIsDark
import com.playx.player.ui.theme.GravitMonoStyle
import com.playx.player.ui.theme.GravitPillFill
import com.playx.player.ui.theme.GravitPillText
import com.playx.player.ui.theme.GravitScrim
import com.playx.player.ui.theme.GravitSpecularRim
import com.playx.player.ui.theme.GravitSystemRed
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondaryAccessible
import com.playx.player.ui.theme.GravitTitanium
import com.playx.player.ui.theme.GravitVoid
import com.playx.player.ui.theme.GxTokens
import com.playx.player.ui.theme.GxType
import com.playx.player.ui.theme.LocalGravitColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class LibraryRootTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val isStandalone: Boolean = false
) {
    FOLDERS("Folders", Icons.Rounded.Folder, Icons.Outlined.Folder),
    VIDEOS("Videos", Icons.Rounded.VideoLibrary, Icons.Outlined.VideoLibrary),
    EXPLORE("Explore", Icons.Rounded.Explore, Icons.Outlined.Explore),
    TOGETHER("Together", Icons.Rounded.Group, Icons.Outlined.Group, isStandalone = true),
    DOWNLOADER("Downloader", Icons.Rounded.Download, Icons.Outlined.Download, isStandalone = true),
    STATUS_SAVER("Status Saver", Icons.Rounded.Visibility, Icons.Outlined.Visibility, isStandalone = true),
    NETWORK_STREAM("Network Stream", Icons.Default.Link, Icons.Outlined.Link, isStandalone = true),
    NETWORK_SHARES("Network Shares", Icons.Outlined.Dns, Icons.Outlined.Dns, isStandalone = true),
    PRIVATE_VAULT("Private Vault", Icons.Default.Lock, Icons.Outlined.Lock, isStandalone = true),
    RECYCLE_BIN("Recycle Bin", Icons.Default.Delete, Icons.Outlined.Delete, isStandalone = true),
    STORAGE_EXPLORER("Storage", Icons.Default.FolderOpen, Icons.Outlined.FolderOpen, isStandalone = true)
}

private sealed interface NetworkSharesRoute {
    data object List : NetworkSharesRoute
    data object AddServer : NetworkSharesRoute
    data class Browse(val server: NetworkServerConfig) : NetworkSharesRoute
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    videos: List<VideoItem>,
    folders: List<VideoFolder>,
    volumes: List<StorageVolumeSummary> = emptyList(),
    deviceVolumes: List<DeviceStorageVolume> = emptyList(),
    hasStoragePermission: Boolean,
    hasAllFilesAccess: Boolean = hasStoragePermission,
    initialOpenVideosTab: Boolean = false,
    sortOrder: SortOrder,
    sortReversed: Boolean = false,
    foldersFirst: Boolean = true,
    isLoading: Boolean,
    libraryErrorMessage: String? = null,
    viewMode: LibraryViewMode = LibraryViewMode.LIST,
    favoriteUris: Set<String> = emptySet(),
    lastPlayedUri: String? = null,
    recentStreams: List<String> = emptyList(),
    httpUserAgent: String = "GXPlayer/${BuildConfig.VERSION_NAME} (Android)",
    isDarkTheme: Boolean = true,
    showContinueWatching: Boolean = true,
    showHiddenFiles: Boolean = false,
    profileDisplayName: String = "Android",
    profileAvatarStyle: ProfileAvatarStyle = ProfileAvatarStyle.INITIALS,
    profileColorArgb: Long = 0L,
    availableUpdateVersion: String? = null,
    onOpenAvailableUpdate: () -> Unit = {},
    onToggleTheme: () -> Unit = {},
    onRequestPermission: () -> Unit,
    onRequestAllFilesAccess: () -> Unit = onRequestPermission,
    onRefresh: () -> Unit,
    onChangeSort: (SortOrder) -> Unit,
    onToggleSortDirection: () -> Unit = {},
    onToggleFoldersFirst: () -> Unit = {},
    onExplorerChildren: (String) -> Pair<List<ExplorerSubfolder>, List<VideoItem>> = { emptyList<ExplorerSubfolder>() to emptyList() },
    onBrowseStorageDirectory: (String, Boolean) -> ExplorerDirectorySnapshot = { dirPath, _ ->
        val (subs, vids) = onExplorerChildren(dirPath)
        val fileItems = vids.map { v ->
            ExplorerFileItem(
                path = "${v.folderPath.trimEnd('/')}/${v.displayName}",
                name = v.displayName,
                extension = v.displayName.substringAfterLast('.', "").lowercase(),
                sizeBytes = v.sizeBytes,
                lastModifiedSec = v.dateModifiedSec,
                kind = ExplorerFileKind.VIDEO,
                isHidden = v.displayName.startsWith('.'),
                matchedVideo = v
            )
        }
        ExplorerDirectorySnapshot(
            dirPath = dirPath,
            subfolders = subs,
            files = fileItems,
            isReadable = true,
            totalEntries = subs.size + fileItems.size
        )
    },
    onChangeViewMode: (LibraryViewMode) -> Unit = {},
    onCreateFolder: (String?, String) -> Unit = { _, _ -> },
    onToggleFavorite: (VideoItem) -> Unit = {},
    onUpdateHttpUserAgent: (String) -> Unit = {},
    onShareVideo: (VideoItem) -> Unit = {},
    onDeleteVideo: (VideoItem) -> Unit = {},
    onShowVideoInfo: (VideoItem) -> Unit = {},
    onPlayVideo: (VideoItem) -> Unit,
    onOpenExplorerFile: (ExplorerFileItem, List<VideoItem>) -> Unit = { item, _ ->
        item.matchedVideo?.let(onPlayVideo)
    },
    onShareExplorerFile: (ExplorerFileItem) -> Unit = { item ->
        item.matchedVideo?.let(onShareVideo)
    },
    onDeleteExplorerFile: (ExplorerFileItem) -> Unit = { item ->
        item.matchedVideo?.let(onDeleteVideo)
    },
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
    onStartJamLink: ((String) -> Unit)? = null,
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
    onEnqueueLinkDownloadWithOptions: (DownloadRequestOptions) -> Unit = { opts ->
        onEnqueueLinkDownload(opts.url, opts.titleHint, opts.quality)
    },
    onOpenStreamWithOptions: (url: String, title: String, audioUrl: String?, headers: Map<String, String>, startPosMs: Long) -> Unit = { u, _, _, _, _ ->
        onOpenStreamUrl(u)
    },
    onInspectStreamLink: (suspend (url: String, userAgent: String) -> Result<UrlInspectionResult>)? = null,
    onOpenStreamPlaylist: ((uris: List<String>, titles: List<String>, startIndex: Int) -> Unit)? = null,
    onPlayDownloadedUri: (Uri, String) -> Unit = { _, _ -> },
    onCancelDownloadJob: (String) -> Unit = {},
    onRemoveDownloadJob: (String) -> Unit = {},
    onSearchTranscripts: (String) -> List<TranscriptHit> = { emptyList() },
    onOpenTranscriptHit: (TranscriptHit) -> Unit = {},
    onOpenJamFriends: () -> Unit = {},
    openStorageExplorerTrigger: Int = 0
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

    val bottomTabs = remember { listOf(LibraryRootTab.FOLDERS, LibraryRootTab.VIDEOS, LibraryRootTab.EXPLORE) }
    val pagerState = rememberPagerState(
        initialPage = if (initialOpenVideosTab) 1 else 0,
        pageCount = { bottomTabs.size }
    )
    var activeStandaloneTab by remember { mutableStateOf<LibraryRootTab?>(null) }
    val isTogetherOpen = activeStandaloneTab == LibraryRootTab.TOGETHER
    val selectedRootTab = activeStandaloneTab
        ?: bottomTabs.getOrElse(pagerState.currentPage) { LibraryRootTab.FOLDERS }
    var selectedCategory by remember { mutableStateOf(LibraryCategory.ALL) }
    var selectedVolumeRoot by remember { mutableStateOf<String?>(null) }
    var networkSharesRoute by remember { mutableStateOf<NetworkSharesRoute>(NetworkSharesRoute.List) }
    val networkBrowseStack = remember { mutableStateListOf<Pair<String, String>>() }
    var localNetworkServers by remember { mutableStateOf<List<NetworkServerConfig>>(emptyList()) }
    val effectiveNetworkServers = networkServers ?: localNetworkServers
    var localPrivateUnlocked by remember { mutableStateOf(false) }
    var localPrivateEntries by remember { mutableStateOf<List<PrivateVaultEntry>>(emptyList()) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedFolderPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showSelectionPropertiesSheet by remember { mutableStateOf(false) }
    var downloaderInitialUrl by remember { mutableStateOf("") }
    var downloaderBrowserOpen by remember { mutableStateOf(false) }
    var downloaderBrowserUrl by remember { mutableStateOf("") }
    var explorerVolumeRoot by remember { mutableStateOf("/storage/emulated/0") }
    var explorerVolumeLabel by remember { mutableStateOf("Internal Storage") }
    var explorerCurrentPath by remember { mutableStateOf("/storage/emulated/0") }
    var explorerShowHidden by remember { mutableStateOf(showHiddenFiles) }
    var streamUrlInput by remember(recentStreams) {
        mutableStateOf(
            recentStreams.firstOrNull()
                ?: "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
        )
    }
    var streamUserAgentInput by remember(httpUserAgent) { mutableStateOf(httpUserAgent) }
    var streamResolving by remember { mutableStateOf(false) }
    var streamResolveError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(sharedLinkUrl) {
        val u = sharedLinkUrl?.trim()
        if (!u.isNullOrBlank()) {
            downloaderInitialUrl = u
            downloaderBrowserOpen = false
            activeStandaloneTab = LibraryRootTab.DOWNLOADER
            onInspectDownloadLink(u)
            onConsumeSharedLinkUrl()
        }
    }
    var selectedFolder by remember { mutableStateOf<VideoFolder?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    val searchFocusRequester = remember { FocusRequester() }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showActionsSheet by remember { mutableStateOf(false) }

    val reduceMotion = rememberReduceMotion()
    val foldersListState = rememberLazyListState()
    val videosListState = rememberLazyListState()
    val exploreListState = rememberLazyListState()
    val togetherListState = rememberLazyListState()
    val downloaderListState = rememberLazyListState()
    val statusSaverListState = rememberLazyListState()
    val networkStreamListState = rememberLazyListState()
    val networkSharesListState = rememberLazyListState()
    val privateVaultListState = rememberLazyListState()
    val recycleBinListState = rememberLazyListState()
    val storageExplorerListState = rememberLazyListState()
    val activeListState = when (selectedRootTab) {
        LibraryRootTab.FOLDERS -> foldersListState
        LibraryRootTab.VIDEOS -> videosListState
        LibraryRootTab.EXPLORE -> exploreListState
        LibraryRootTab.TOGETHER -> togetherListState
        LibraryRootTab.DOWNLOADER -> downloaderListState
        LibraryRootTab.STATUS_SAVER -> statusSaverListState
        LibraryRootTab.NETWORK_STREAM -> networkStreamListState
        LibraryRootTab.NETWORK_SHARES -> networkSharesListState
        LibraryRootTab.PRIVATE_VAULT -> privateVaultListState
        LibraryRootTab.RECYCLE_BIN -> recycleBinListState
        LibraryRootTab.STORAGE_EXPLORER -> storageExplorerListState
    }
    val scope = rememberCoroutineScope()
    var showSkeleton by remember { mutableStateOf(false) }

    val lockPrivateVaultIfLeaving: () -> Unit = {
        if (activeStandaloneTab == LibraryRootTab.PRIVATE_VAULT) {
            if (privateVaultEntries != null) onLockPrivateVault() else localPrivateUnlocked = false
        }
    }

    val openStandaloneTab: (LibraryRootTab) -> Unit = { tab ->
        if (activeStandaloneTab == tab) {
            lockPrivateVaultIfLeaving()
            activeStandaloneTab = null
        } else {
            lockPrivateVaultIfLeaving()
            activeStandaloneTab = tab
            selectedFolder = null
            if (showSearch) {
                showSearch = false
                searchQuery = ""
            }
            when (tab) {
                LibraryRootTab.STATUS_SAVER -> onRefreshStatuses()
                LibraryRootTab.DOWNLOADER -> downloaderBrowserOpen = false
                LibraryRootTab.NETWORK_SHARES -> {
                    networkSharesRoute = NetworkSharesRoute.List
                    networkBrowseStack.clear()
                }
                LibraryRootTab.NETWORK_STREAM -> {
                    streamResolveError = null
                }
                else -> {}
            }
            val targetList = when (tab) {
                LibraryRootTab.DOWNLOADER -> downloaderListState
                LibraryRootTab.STATUS_SAVER -> statusSaverListState
                LibraryRootTab.NETWORK_STREAM -> networkStreamListState
                LibraryRootTab.NETWORK_SHARES -> networkSharesListState
                LibraryRootTab.PRIVATE_VAULT -> privateVaultListState
                LibraryRootTab.RECYCLE_BIN -> recycleBinListState
                else -> togetherListState
            }
            if (tab != LibraryRootTab.STORAGE_EXPLORER) {
                scope.launch { targetList.scrollToItem(0) }
            }
        }
    }

    val exitStandaloneOrStepBack: () -> Unit = {
        when (activeStandaloneTab) {
            LibraryRootTab.NETWORK_SHARES -> {
                when (networkSharesRoute) {
                    is NetworkSharesRoute.Browse -> {
                        if (networkBrowseStack.size > 1) {
                            networkBrowseStack.removeAt(networkBrowseStack.lastIndex)
                        } else {
                            networkSharesRoute = NetworkSharesRoute.List
                        }
                    }
                    NetworkSharesRoute.AddServer -> networkSharesRoute = NetworkSharesRoute.List
                    NetworkSharesRoute.List -> {
                        activeStandaloneTab = null
                    }
                }
            }
            LibraryRootTab.STORAGE_EXPLORER -> {
                val cleanRoot = explorerVolumeRoot.trimEnd('/').ifBlank { "/" }
                if (explorerCurrentPath != cleanRoot && explorerCurrentPath.length > cleanRoot.length) {
                    val parent = explorerCurrentPath.substringBeforeLast('/', cleanRoot).ifBlank { cleanRoot }
                    explorerCurrentPath = if (parent.length < cleanRoot.length) cleanRoot else parent
                } else {
                    activeStandaloneTab = null
                }
            }
            else -> {
                lockPrivateVaultIfLeaving()
                downloaderBrowserOpen = false
                activeStandaloneTab = null
            }
        }
    }

    LaunchedEffect(isLoading, videos.isEmpty()) {
        if (isLoading && videos.isEmpty()) {
            delay(140L)
            showSkeleton = true
        } else {
            showSkeleton = false
        }
    }

    LaunchedEffect(pagerState.currentPage, activeStandaloneTab) {
        val currentBottomTab = bottomTabs.getOrElse(pagerState.currentPage) { LibraryRootTab.FOLDERS }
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
            activeStandaloneTab != null ||
            (selectedRootTab == LibraryRootTab.FOLDERS && selectedFolder != null) ||
            (selectedRootTab == LibraryRootTab.VIDEOS && selectedCategory != LibraryCategory.ALL) ||
            selectedRootTab != LibraryRootTab.FOLDERS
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
            activeStandaloneTab != null -> {
                exitStandaloneOrStepBack()
            }
            selectedRootTab == LibraryRootTab.FOLDERS && selectedFolder != null -> selectedFolder = null
            selectedRootTab == LibraryRootTab.VIDEOS && selectedCategory != LibraryCategory.ALL -> {
                selectedCategory = LibraryCategory.ALL
            }
            pagerState.currentPage != 0 -> {
                scope.launch {
                    if (reduceMotion) pagerState.scrollToPage(0) else pagerState.animateScrollToPage(0)
                }
            }
        }
    }

    val categoryFilteredVideos = remember(videos, selectedCategory, favoriteUris, excludedFolderPaths) {
        val visibleBase = if (excludedFolderPaths.isEmpty()) {
            videos
        } else {
            videos.filterNot { v -> excludedFolderPaths.any { ex -> v.folderPath == ex || v.folderPath.startsWith("$ex/") } }
        }
        when (selectedCategory) {
            LibraryCategory.ALL -> visibleBase
            LibraryCategory.WATCHING -> visibleBase.filter { it.resumePositionMs > 1000L }
            LibraryCategory.FAVORITES -> visibleBase.filter { it.uri.toString() in favoriteUris }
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
        val inProgress = visible.filter {
            it.resumePositionMs > 1000L &&
                (it.durationMs <= 0L || it.resumePositionMs * 100L < it.durationMs * 95L)
        }
        if (lastPlayedUri == null) {
            inProgress
        } else {
            val last = inProgress.firstOrNull { it.uri.toString() == lastPlayedUri }
            if (last != null) listOf(last) + inProgress.filterNot { it.uri.toString() == lastPlayedUri } else inProgress
        }
    }

    val effectiveDeviceVolumes = remember(deviceVolumes, volumes, videos, folders) {
        if (deviceVolumes.isNotEmpty()) {
            deviceVolumes
        } else if (volumes.isNotEmpty()) {
            volumes.map { v ->
                DeviceStorageVolume(
                    rootPath = v.rootPath,
                    label = v.label,
                    isInternal = v.rootPath == "/storage/emulated/0",
                    totalBytes = 0L,
                    freeBytes = 0L,
                    usedBytes = v.totalSizeBytes,
                    videoCount = v.videoCount,
                    folderCount = v.folderCount
                )
            }
        } else {
            listOf(
                DeviceStorageVolume(
                    rootPath = "/storage/emulated/0",
                    label = "Internal Storage",
                    isInternal = true,
                    totalBytes = 0L,
                    freeBytes = 0L,
                    usedBytes = videos.sumOf { it.sizeBytes },
                    videoCount = videos.size,
                    folderCount = folders.size
                )
            )
        }
    }

    LaunchedEffect(openStorageExplorerTrigger) {
        if (openStorageExplorerTrigger > 0) {
            val primaryVolume = effectiveDeviceVolumes.firstOrNull { it.isInternal }
                ?: effectiveDeviceVolumes.firstOrNull()
            val root = primaryVolume?.rootPath?.trimEnd('/')?.ifBlank { "/storage/emulated/0" }
                ?: "/storage/emulated/0"
            explorerVolumeRoot = root
            explorerVolumeLabel = primaryVolume?.label ?: "Internal Storage"
            explorerCurrentPath = root
            activeStandaloneTab = LibraryRootTab.STORAGE_EXPLORER
        }
    }

    val favoriteVideos = remember(videos, favoriteUris) {
        videos.filter { it.uri.toString() in favoriteUris }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true }
    ) {
        val screenMaxWidth = maxWidth
        val screenMargin = if (screenMaxWidth >= GxTokens.Size.tabletBreakpoint) {
            GxTokens.Spacing.marginTabletDesktop
        } else {
            GxTokens.Spacing.marginPhone
        }
        val gridColumns = when {
            screenMaxWidth < GxTokens.Size.tabletBreakpoint -> 2
            screenMaxWidth <= GxTokens.Size.desktopBreakpoint -> 3
            else -> 4
        }
        val filteredVideoRows = remember(filteredVideos, viewMode, gridColumns) {
            if (viewMode == LibraryViewMode.GRID) filteredVideos.chunked(gridColumns) else emptyList()
        }
        val isFolderDetail = selectedRootTab == LibraryRootTab.FOLDERS && selectedFolder != null
        val launchNetworkStream: (String, String?) -> Unit = { rawUrl, uaOverride ->
            val fallbackUa = "GXPlayer/${BuildConfig.VERSION_NAME} (Android)"
            val effectiveUa = uaOverride?.trim()?.ifBlank { fallbackUa } ?: httpUserAgent.ifBlank { fallbackUa }
            if (uaOverride != null) {
                onUpdateHttpUserAgent(effectiveUa)
            }
            val normalized = PlaylistLinkDetector.normalizeStreamUrl(rawUrl)
            if (normalized == null) {
                streamResolveError = "Enter a valid stream or video URL (e.g. https://... or host/video.mp4)."
            } else {
                streamResolveError = null
                val scheme = Uri.parse(normalized).scheme?.lowercase(Locale.US)
                val kind = PlaylistLinkDetector.classifyUrl(normalized)
                val isDirectStream = (scheme != "http" && scheme != "https") ||
                    kind == PlatformKind.DIRECT_VIDEO ||
                    kind == PlatformKind.DIRECT_AUDIO ||
                    kind == PlatformKind.HLS_PLAYLIST ||
                    kind == PlatformKind.DASH_MANIFEST
                if (isDirectStream || onInspectStreamLink == null) {
                    onOpenStreamUrl(normalized)
                } else {
                    scope.launch {
                        streamResolving = true
                        val inspected = onInspectStreamLink(normalized, effectiveUa)
                        streamResolving = false
                        inspected.onSuccess { res ->
                            val progressive = res.videoQualities.firstOrNull { !it.requiresMuxing && !it.streamUrl.isNullOrBlank() }
                            val selectedQ = progressive ?: res.videoQualities.firstOrNull { !it.streamUrl.isNullOrBlank() }
                            val resolvedVideoUrl = selectedQ?.streamUrl ?: res.directMediaUrl
                            val resolvedAudioUrl = if (selectedQ?.requiresMuxing == true) {
                                selectedQ.audioStreamUrl ?: res.previewAudioUrl
                            } else {
                                null
                            }
                            val resolvedHeaders = res.httpHeaders + selectedQ?.httpHeaders.orEmpty()
                            when {
                                !resolvedVideoUrl.isNullOrBlank() -> {
                                    onOpenStreamWithOptions(
                                        resolvedVideoUrl,
                                        res.title.ifBlank { "Network Stream" },
                                        resolvedAudioUrl,
                                        resolvedHeaders,
                                        0L
                                    )
                                }
                                res.entries.size > 1 && onOpenStreamPlaylist != null -> {
                                    onOpenStreamPlaylist(
                                        res.entries.map { it.url },
                                        res.entries.map { it.title },
                                        0
                                    )
                                }
                                res.entries.isNotEmpty() -> {
                                    val first = res.entries.first()
                                    onOpenStreamWithOptions(
                                        first.url,
                                        first.title.ifBlank { res.title },
                                        null,
                                        res.httpHeaders,
                                        0L
                                    )
                                }
                                else -> {
                                    streamResolveError = res.note?.takeIf { it.isNotBlank() }
                                        ?: "No direct video stream found for this link. Try Detect Playlist."
                                }
                            }
                        }.onFailure { err ->
                            streamResolveError = err.localizedMessage ?: "Unable to resolve this stream URL."
                        }
                    }
                }
            }
        }
        val selectTab: (LibraryRootTab) -> Unit = { tab ->
            if (tab.isStandalone) {
                openStandaloneTab(tab)
            } else {
                lockPrivateVaultIfLeaving()
                val targetPage = bottomTabs.indexOf(tab).coerceAtLeast(0)
                val alreadyHere = activeStandaloneTab == null && pagerState.currentPage == targetPage
                activeStandaloneTab = null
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

        GravitMeshBackground(color = libraryCanvasBg())

        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (activeStandaloneTab == LibraryRootTab.DOWNLOADER && downloaderBrowserOpen) {
                    return@Scaffold
                }
                val isFilterActive = selectedCategory != LibraryCategory.ALL || selectedVolumeRoot != null
                AnimatedContent(
                    targetState = selectionMode || selectedFolderPaths.isNotEmpty(),
                    transitionSpec = {
                        if (reduceMotion) {
                            fadeIn(snap()) togetherWith fadeOut(snap())
                        } else {
                            fadeIn(GravitMotion.fadeSpec()) togetherWith fadeOut(GravitMotion.fadeSpec())
                        }
                    },
                    label = "bottomDockMode"
                ) { inSelectionMode ->
                    if (inSelectionMode) {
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
                        val quickAction = when {
                            activeStandaloneTab == LibraryRootTab.TOGETHER -> NavBarQuickAction(
                                key = "together_qr",
                                icon = Icons.Default.QrCodeScanner,
                                contentDescription = "Scan watch party QR",
                                highlighted = false,
                                onClick = onScanJamQr
                            )
                            activeStandaloneTab == LibraryRootTab.STATUS_SAVER -> NavBarQuickAction(
                                key = "status_saver_refresh",
                                icon = Icons.Default.Refresh,
                                contentDescription = "Refresh statuses",
                                highlighted = false,
                                onClick = onRefreshStatuses
                            )
                            activeStandaloneTab == LibraryRootTab.DOWNLOADER -> NavBarQuickAction(
                                key = "downloader_stream",
                                icon = Icons.Default.Link,
                                contentDescription = "Play network stream",
                                highlighted = false,
                                onClick = { selectTab(LibraryRootTab.NETWORK_STREAM) }
                            )
                            activeStandaloneTab == LibraryRootTab.NETWORK_STREAM -> NavBarQuickAction(
                                key = "stream_downloader",
                                icon = Icons.Outlined.Download,
                                contentDescription = "Open link downloader",
                                highlighted = false,
                                onClick = { selectTab(LibraryRootTab.DOWNLOADER) }
                            )
                            activeStandaloneTab == LibraryRootTab.NETWORK_SHARES -> NavBarQuickAction(
                                key = "shares_add",
                                icon = Icons.Default.Add,
                                contentDescription = "Add network server",
                                highlighted = false,
                                onClick = { networkSharesRoute = NetworkSharesRoute.AddServer }
                            )
                            activeStandaloneTab == LibraryRootTab.PRIVATE_VAULT -> NavBarQuickAction(
                                key = "vault_lock",
                                icon = Icons.Default.Lock,
                                contentDescription = "Toggle vault lock",
                                highlighted = false,
                                onClick = {
                                    val usingExternal = privateVaultEntries != null
                                    val isUnlockedNow = if (usingExternal) privateVaultUnlocked else localPrivateUnlocked
                                    if (isUnlockedNow) {
                                        if (usingExternal) onLockPrivateVault() else localPrivateUnlocked = false
                                    } else {
                                        if (usingExternal) onUnlockPrivateVault() else localPrivateUnlocked = true
                                    }
                                }
                            )
                            activeStandaloneTab == LibraryRootTab.STORAGE_EXPLORER -> NavBarQuickAction(
                                key = "explorer_system_picker",
                                icon = Icons.Default.FolderOpen,
                                contentDescription = "Open system picker",
                                highlighted = false,
                                onClick = onOpenSystemFile
                            )
                            activeStandaloneTab == LibraryRootTab.RECYCLE_BIN -> NavBarQuickAction(
                                key = "recycle_back_explore",
                                icon = Icons.Outlined.Explore,
                                contentDescription = "Back to Explore",
                                highlighted = false,
                                onClick = { activeStandaloneTab = null }
                            )
                            isFolderDetail -> NavBarQuickAction(
                                key = "folder_filter",
                                icon = Icons.Outlined.Tune,
                                contentDescription = "Filter and sort",
                                highlighted = isFilterActive,
                                onClick = { showFilterSheet = true }
                            )
                            selectedRootTab == LibraryRootTab.FOLDERS -> NavBarQuickAction(
                                key = "folders_new",
                                icon = Icons.Outlined.CreateNewFolder,
                                contentDescription = "New folder",
                                highlighted = false,
                                onClick = { showNewFolderDialog = true }
                            )
                            selectedRootTab == LibraryRootTab.VIDEOS -> NavBarQuickAction(
                                key = "videos_filter",
                                icon = Icons.Outlined.Tune,
                                contentDescription = "Filter and sort",
                                highlighted = isFilterActive,
                                onClick = { showFilterSheet = true }
                            )
                            else -> NavBarQuickAction(
                                key = "explore_stream",
                                icon = Icons.Default.Link,
                                contentDescription = "Play network stream",
                                highlighted = false,
                                onClick = { selectTab(LibraryRootTab.NETWORK_STREAM) }
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = screenMargin, vertical = GxTokens.Spacing.s8),
                            contentAlignment = Alignment.Center
                        ) {
                            GxFloatingBottomNav(
                                tabs = bottomTabs,
                                selectedTab = selectedRootTab,
                                currentPage = pagerState.currentPage,
                                currentPageOffsetFraction = pagerState.currentPageOffsetFraction,
                                isPagerScrolling = pagerState.isScrollInProgress,
                                isTogetherOpen = activeStandaloneTab != null,
                                quickAction = quickAction,
                                reduceMotion = reduceMotion,
                                onSelectTab = selectTab
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            val rawStatusBlur = rememberStatusBarScrollProgress(activeListState)
            val isDownloaderFullBrowser = activeStandaloneTab == LibraryRootTab.DOWNLOADER && downloaderBrowserOpen
            val statusBlurProgress = if (activeStandaloneTab == LibraryRootTab.STORAGE_EXPLORER || isDownloaderFullBrowser) 0f else rawStatusBlur
            GravitStatusBarBlurContainer(
                scrollProgress = statusBlurProgress,
                modifier = Modifier.fillMaxSize()
            ) {
                val topPadding = innerPadding.calculateTopPadding() + GxTokens.Spacing.s4
                val bottomPadding = innerPadding.calculateBottomPadding() + GxTokens.Spacing.s16

                if (activeStandaloneTab != null) {
                    val standaloneTab = activeStandaloneTab!!
                    val navHeaderSubtitleOverride: String? = when (standaloneTab) {
                        LibraryRootTab.NETWORK_SHARES -> when (val route = networkSharesRoute) {
                            NetworkSharesRoute.List -> "SMB, WebDAV & DLNA servers"
                            NetworkSharesRoute.AddServer -> "Add SMB, WebDAV or DLNA server"
                            is NetworkSharesRoute.Browse -> networkBrowseStack.joinToString(" / ") { it.first }
                        }
                        LibraryRootTab.STORAGE_EXPLORER -> {
                            val cleanRoot = explorerVolumeRoot.trimEnd('/').ifBlank { "/" }
                            val cleanCur = explorerCurrentPath.trimEnd('/').ifBlank { cleanRoot }
                            if (cleanCur == cleanRoot) {
                                explorerVolumeLabel
                            } else {
                                "$explorerVolumeLabel · ${cleanCur.substringAfterLast('/')}"
                            }
                        }
                        else -> null
                    }
                    if (standaloneTab == LibraryRootTab.DOWNLOADER && downloaderBrowserOpen) {
                        DownloaderFullPageBrowser(
                            initialUrl = downloaderBrowserUrl.ifBlank { downloaderInitialUrl },
                            httpUserAgent = httpUserAgent,
                            onClose = { downloaderBrowserOpen = false },
                            onDownloadAsset = { asset ->
                                onEnqueueLinkDownloadWithOptions(
                                    DownloadRequestOptions(
                                        url = asset.url,
                                        titleHint = asset.title,
                                        mode = if (asset.kind == MediaAssetKind.AUDIO) DownloadMode.AUDIO_ONLY else DownloadMode.VIDEO,
                                        quality = if (asset.kind == MediaAssetKind.AUDIO) DownloadQuality.AUDIO_ONLY else DownloadQuality.BEST,
                                        assetKind = asset.kind,
                                        httpHeaders = asset.httpHeaders,
                                        thumbnailUrl = asset.thumbnailUrl
                                    )
                                )
                            },
                            onStreamAsset = { u, t, headers ->
                                onOpenStreamWithOptions(u, t, null, headers, 0L)
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (standaloneTab == LibraryRootTab.STORAGE_EXPLORER) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = topPadding, bottom = bottomPadding)
                                .testTag("storage_explorer_page")
                        ) {
                            LibraryTopNavHeader(
                                pageTab = standaloneTab,
                                isFolderDetail = false,
                                selectedFolder = null,
                                foldersCount = filteredFolders.size,
                                videosCount = filteredVideos.size,
                                activeVideosFilterLabel = null,
                                standaloneSubtitleOverride = navHeaderSubtitleOverride,
                                viewMode = viewMode,
                                showSearch = showSearch,
                                screenMargin = screenMargin,
                                reduceMotion = reduceMotion,
                                profileDisplayName = profileDisplayName,
                                profileAvatarStyle = profileAvatarStyle,
                                profileColorArgb = profileColorArgb,
                                onBackFromFolder = {},
                                onLogoClick = { selectTab(LibraryRootTab.FOLDERS) },
                                onToggleSearch = {},
                                onNewFolder = { showNewFolderDialog = true },
                                onToggleViewMode = {},
                                onOpenActions = { showActionsSheet = true },
                                onToggleTogether = { selectTab(LibraryRootTab.TOGETHER) },
                                onBackFromStandalone = exitStandaloneOrStepBack,
                                onOpenSettings = onOpenTunerSettings
                            )
                            StorageExplorerPageContent(
                                rootPath = explorerVolumeRoot,
                                rootLabel = explorerVolumeLabel,
                                currentPath = explorerCurrentPath,
                                showHidden = explorerShowHidden,
                                hasAllFilesAccess = hasAllFilesAccess,
                                videos = videos,
                                screenMargin = screenMargin,
                                onCurrentPathChange = { explorerCurrentPath = it },
                                onToggleHidden = { explorerShowHidden = !explorerShowHidden },
                                onRequestAllFilesAccess = onRequestAllFilesAccess,
                                onBrowseDirectory = onBrowseStorageDirectory,
                                onOpenFile = onOpenExplorerFile,
                                onShareFile = onShareExplorerFile,
                                onDeleteFile = onDeleteExplorerFile,
                                onOpenSystemPicker = onOpenSystemFile,
                                listState = storageExplorerListState,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                            )
                        }
                    } else {
                        val standaloneState = when (standaloneTab) {
                            LibraryRootTab.DOWNLOADER -> downloaderListState
                            LibraryRootTab.STATUS_SAVER -> statusSaverListState
                            LibraryRootTab.NETWORK_STREAM -> networkStreamListState
                            LibraryRootTab.NETWORK_SHARES -> networkSharesListState
                            LibraryRootTab.PRIVATE_VAULT -> privateVaultListState
                            LibraryRootTab.RECYCLE_BIN -> recycleBinListState
                            else -> togetherListState
                        }
                        val pageTestTag = when (standaloneTab) {
                            LibraryRootTab.DOWNLOADER -> "downloader_page"
                            LibraryRootTab.STATUS_SAVER -> "status_saver_page"
                            LibraryRootTab.NETWORK_STREAM -> "network_stream_page"
                            LibraryRootTab.NETWORK_SHARES -> "network_shares_page"
                            LibraryRootTab.PRIVATE_VAULT -> "private_vault_page"
                            LibraryRootTab.RECYCLE_BIN -> "recycle_bin_page"
                            else -> "library_list"
                        }
                        LazyColumn(
                            state = standaloneState,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag(pageTestTag),
                            contentPadding = PaddingValues(top = topPadding, bottom = bottomPadding)
                        ) {
                            item(key = "top_nav") {
                                LibraryTopNavHeader(
                                    pageTab = standaloneTab,
                                    isFolderDetail = false,
                                    selectedFolder = null,
                                    foldersCount = filteredFolders.size,
                                    videosCount = filteredVideos.size,
                                    activeVideosFilterLabel = null,
                                    standaloneSubtitleOverride = navHeaderSubtitleOverride,
                                    viewMode = viewMode,
                                    showSearch = showSearch,
                                    screenMargin = screenMargin,
                                    reduceMotion = reduceMotion,
                                    profileDisplayName = profileDisplayName,
                                    profileAvatarStyle = profileAvatarStyle,
                                    profileColorArgb = profileColorArgb,
                                    onBackFromFolder = {},
                                    onLogoClick = { selectTab(LibraryRootTab.FOLDERS) },
                                    onToggleSearch = {},
                                    onNewFolder = { showNewFolderDialog = true },
                                    onToggleViewMode = {},
                                    onOpenActions = { showActionsSheet = true },
                                    onToggleTogether = {
                                        if (standaloneTab == LibraryRootTab.TOGETHER) {
                                            activeStandaloneTab = null
                                        } else {
                                            selectTab(LibraryRootTab.TOGETHER)
                                        }
                                    },
                                    onBackFromStandalone = exitStandaloneOrStepBack,
                                    onOpenSettings = onOpenTunerSettings
                                )
                            }
                            when (standaloneTab) {
                                LibraryRootTab.DOWNLOADER -> {
                                    item(key = "downloader_page_panel") {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = screenMargin, vertical = GxTokens.Spacing.s8),
                                            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
                                        ) {
                                            UniversalLinkDownloaderPanel(
                                                initialUrl = downloaderInitialUrl,
                                                inlineMode = false,
                                                inspecting = downloaderInspecting,
                                                inspectionResult = downloaderInspection,
                                                inspectionError = downloaderError,
                                                jobs = downloadJobs,
                                                httpUserAgent = httpUserAgent,
                                                onInspectUrl = onInspectDownloadLink,
                                                onDismissInspection = onDismissInspection,
                                                onDownloadWithOptions = onEnqueueLinkDownloadWithOptions,
                                                onStreamWithOptions = onOpenStreamWithOptions,
                                                onPlayDownloadedUri = onPlayDownloadedUri,
                                                onWatchTogether = onStartJamLink,
                                                onCancelJob = onCancelDownloadJob,
                                                onRemoveJob = onRemoveDownloadJob,
                                                onExpandSheet = null,
                                                onOpenFullPageBrowser = { startUrl ->
                                                    downloaderBrowserUrl = startUrl
                                                    downloaderBrowserOpen = true
                                                },
                                                modifier = Modifier.testTag("downloader_page_panel")
                                            )
                                        }
                                    }
                                }
                                LibraryRootTab.STATUS_SAVER -> {
                                    item(key = "status_saver_page_content") {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = screenMargin, vertical = GxTokens.Spacing.s8)
                                        ) {
                                            StatusSaverPageContent(
                                                snapshot = statusSnapshot,
                                                scanning = statusScanning,
                                                onRefresh = onRefreshStatuses,
                                                onGrantStatusFolder = onGrantStatusFolder,
                                                onSaveStatus = onSaveStatus,
                                                onSaveAllStatuses = onSaveAllStatuses,
                                                onPlayStatusVideo = onPlayStatusVideo,
                                                onPlayHiddenVideo = onPlayHiddenVideo,
                                                onUnhideHiddenFolder = onUnhideHiddenFolder,
                                                cardFill = exploreCardFill(),
                                                modifier = Modifier.testTag("status_saver_page_content")
                                            )
                                        }
                                    }
                                }
                                LibraryRootTab.NETWORK_STREAM -> {
                                    item(key = "network_stream_page_content") {
                                        NetworkStreamPageContent(
                                            urlText = streamUrlInput,
                                            uaText = streamUserAgentInput,
                                            recentStreams = recentStreams,
                                            isResolving = streamResolving,
                                            errorMessage = streamResolveError,
                                            screenMargin = screenMargin,
                                            onUrlChange = { next ->
                                                val extracted = PlaylistLinkDetector.extractFirstHttpUrl(next)
                                                streamUrlInput = if (extracted != null && (next.contains('\n') || next.length > extracted.length + 12)) {
                                                    extracted
                                                } else {
                                                    next
                                                }
                                                streamResolveError = null
                                            },
                                            onUaChange = { streamUserAgentInput = it },
                                            onPlayStream = { launchNetworkStream(streamUrlInput, streamUserAgentInput) },
                                            onDetectPlaylist = {
                                                val normalized = PlaylistLinkDetector.normalizeStreamUrl(streamUrlInput)
                                                    ?: streamUrlInput.trim()
                                                if (normalized.isNotBlank()) {
                                                    downloaderInitialUrl = normalized
                                                    activeStandaloneTab = LibraryRootTab.DOWNLOADER
                                                    onInspectDownloadLink(normalized)
                                                }
                                            },
                                            onDownloadLink = {
                                                val normalized = PlaylistLinkDetector.normalizeStreamUrl(streamUrlInput)
                                                    ?: streamUrlInput.trim()
                                                if (normalized.isNotBlank()) {
                                                    downloaderInitialUrl = normalized
                                                    activeStandaloneTab = LibraryRootTab.DOWNLOADER
                                                    onEnqueueLinkDownload(normalized, "", DownloadQuality.BEST)
                                                }
                                            }
                                        )
                                    }
                                }
                                LibraryRootTab.NETWORK_SHARES -> {
                                    item(key = "network_shares_page_content") {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = screenMargin, vertical = GxTokens.Spacing.s8),
                                            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
                                        ) {
                                            when (val route = networkSharesRoute) {
                                                NetworkSharesRoute.List -> {
                                                    NetworkSharesSectionCard(
                                                        servers = effectiveNetworkServers,
                                                        onOpenAddServer = {
                                                            networkSharesRoute = NetworkSharesRoute.AddServer
                                                        },
                                                        onBrowseServer = { srv ->
                                                            networkBrowseStack.clear()
                                                            networkBrowseStack.add(srv.name to "")
                                                            networkSharesRoute = NetworkSharesRoute.Browse(srv)
                                                        },
                                                        onDeleteServer = { id ->
                                                            if (networkServers == null) {
                                                                localNetworkServers = localNetworkServers.filterNot { it.id == id }
                                                            }
                                                            onDeleteNetworkServer(id)
                                                        }
                                                    )
                                                }
                                                NetworkSharesRoute.AddServer -> {
                                                    AddNetworkServerContent(
                                                        onDiscover = onDiscoverNetworkServers,
                                                        onSaveServer = { cfg, password ->
                                                            if (networkServers == null) {
                                                                localNetworkServers = localNetworkServers.filterNot { it.id == cfg.id } + cfg
                                                            }
                                                            onSaveNetworkServer(cfg, password)
                                                            networkSharesRoute = NetworkSharesRoute.List
                                                        },
                                                        cardFill = exploreCardFill()
                                                    )
                                                }
                                                is NetworkSharesRoute.Browse -> {
                                                    NetworkShareBrowserContent(
                                                        server = route.server,
                                                        stack = networkBrowseStack,
                                                        onBrowse = onBrowseNetworkServer,
                                                        onStreamVideo = onPlayNetworkStream,
                                                        rowFill = exploreCardFill()
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                LibraryRootTab.PRIVATE_VAULT -> {
                                    item(key = "private_vault_page_content") {
                                        val usingExternal = privateVaultEntries != null
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = screenMargin, vertical = GxTokens.Spacing.s8)
                                        ) {
                                            PrivateFolderContent(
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
                                                cardFill = exploreCardFill()
                                            )
                                        }
                                    }
                                }
                                LibraryRootTab.RECYCLE_BIN -> {
                                    item(key = "recycle_bin_page_content") {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = screenMargin, vertical = GxTokens.Spacing.s8)
                                        ) {
                                            RecycleBinContent(
                                                entries = recycleBinEntries.orEmpty(),
                                                retentionDays = recycleBinRetentionDays,
                                                onRestoreEntry = onRestoreRecycleEntry,
                                                onDeleteForever = onDeleteRecycleForever,
                                                onEmptyBin = onEmptyRecycleBin,
                                                cardFill = exploreCardFill()
                                            )
                                        }
                                    }
                                }
                                else -> {
                                    togetherTabItems(
                                        jamAvailable = jamAvailable,
                                        jamActive = jamActive,
                                        jamFriends = jamFriends,
                                        screenMargin = screenMargin,
                                        onStartJam = onStartJam,
                                        onStartJamLink = onStartJamLink,
                                        onJoinJam = onJoinJam,
                                        onScanJamQr = onScanJamQr,
                                        onInviteJamFriend = onInviteJamFriend,
                                        onCheckPendingJamInvites = onCheckPendingJamInvites,
                                        onOpenJamFriends = onOpenJamFriends
                                    )
                                }
                            }
                        }
                    }
                } else {
                    HorizontalPager(
                        state = pagerState,
                        userScrollEnabled = !isFolderDetail && !selectionMode,
                        beyondViewportPageCount = 0,
                        modifier = Modifier.fillMaxSize()
                    ) { page ->
                        val pageTab = bottomTabs.getOrElse(page) { LibraryRootTab.FOLDERS }
                        val pageListState = when (pageTab) {
                            LibraryRootTab.FOLDERS -> foldersListState
                            LibraryRootTab.VIDEOS -> videosListState
                            else -> exploreListState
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
                                val activeVideosFilterLabel = when {
                                    selectedCategory != LibraryCategory.ALL -> selectedCategory.label
                                    selectedVolumeRoot != null -> "Filtered"
                                    else -> null
                                }
                                LibraryTopNavHeader(
                                    pageTab = pageTab,
                                    isCurrentTab = isCurrentTab,
                                    isFolderDetail = pageIsFolderDetail,
                                    selectedFolder = if (pageTab == LibraryRootTab.FOLDERS) activeSelectedFolder else null,
                                    foldersCount = filteredFolders.size,
                                    videosCount = filteredVideos.size,
                                    activeVideosFilterLabel = activeVideosFilterLabel,
                                    viewMode = viewMode,
                                    showSearch = showSearch,
                                    screenMargin = screenMargin,
                                    reduceMotion = reduceMotion,
                                    profileDisplayName = profileDisplayName,
                                    profileAvatarStyle = profileAvatarStyle,
                                    profileColorArgb = profileColorArgb,
                                    onBackFromFolder = { selectedFolder = null },
                                    onLogoClick = { selectTab(LibraryRootTab.FOLDERS) },
                                    onToggleSearch = {
                                        if (showSearch) {
                                            showSearch = false
                                            searchQuery = ""
                                        } else {
                                            showSearch = true
                                        }
                                    },
                                    onNewFolder = { showNewFolderDialog = true },
                                    onToggleViewMode = {
                                        val nextMode = if (viewMode == LibraryViewMode.LIST) {
                                            LibraryViewMode.GRID
                                        } else {
                                            LibraryViewMode.LIST
                                        }
                                        onChangeViewMode(nextMode)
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
                                            fillColor = exploreCardFill(),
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
                                LibraryRootTab.FOLDERS -> {
                                    foldersTabItems(
                                        isCurrentTab = isCurrentTab,
                                        selectedFolder = activeSelectedFolder,
                                        selectedCategory = selectedCategory,
                                        selectedVolumeRoot = selectedVolumeRoot,
                                        viewMode = viewMode,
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

                                LibraryRootTab.VIDEOS -> {
                                    videosTabItems(
                                        allVideos = videos,
                                        continueWatching = continueWatching,
                                        showContinueWatching = showContinueWatching,
                                        isCurrentTab = isCurrentTab,
                                        selectedCategory = selectedCategory,
                                        selectedVolumeRoot = selectedVolumeRoot,
                                        viewMode = viewMode,
                                        searchQuery = searchQuery,
                                        isLoading = isLoading,
                                        showSkeleton = showSkeleton,
                                        libraryErrorMessage = libraryErrorMessage,
                                        filteredVideos = filteredVideos,
                                        filteredVideoRows = filteredVideoRows,
                                        favoriteUris = favoriteUris,
                                        screenMargin = screenMargin,
                                        onSelectCategory = { cat ->
                                            selectedCategory = if (selectedCategory == cat && cat != LibraryCategory.ALL) {
                                                LibraryCategory.ALL
                                            } else {
                                                cat
                                            }
                                        },
                                        onOpenFilterSheet = { showFilterSheet = true },
                                        onClearCategoryAndSearch = {
                                            selectedCategory = LibraryCategory.ALL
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
                                    exploreTabItems(
                                        storageVolumes = effectiveDeviceVolumes,
                                        hasAllFilesAccess = hasAllFilesAccess,
                                        favoriteVideos = favoriteVideos,
                                        recentStreams = recentStreams,
                                        effectiveNetworkServersCount = effectiveNetworkServers.size,
                                        downloadJobs = downloadJobs,
                                        recycleBinCount = recycleBinEntries?.size ?: 0,
                                        statusCount = statusSnapshot.statuses.size + statusSnapshot.hiddenVideos.size,
                                        isCurrentTab = isCurrentTab,
                                        homeSearchVideos = homeSearchVideos,
                                        transcriptHits = transcriptHits,
                                        searchQuery = searchQuery,
                                        availableUpdateVersion = availableUpdateVersion,
                                        favoriteUris = favoriteUris,
                                        screenMargin = screenMargin,
                                        maxWidth = screenMaxWidth,
                                        onOpenAvailableUpdate = onOpenAvailableUpdate,
                                        onRequestAllFilesAccess = onRequestAllFilesAccess,
                                        onOpenStorageExplorer = { rootPath, label, targetPath ->
                                            explorerVolumeRoot = rootPath
                                            explorerVolumeLabel = label
                                            explorerCurrentPath = targetPath.trimEnd('/').ifBlank { rootPath.trimEnd('/').ifBlank { "/" } }
                                            selectTab(LibraryRootTab.STORAGE_EXPLORER)
                                        },
                                        onClearSearch = {
                                            showSearch = false
                                            searchQuery = ""
                                        },
                                        onOpenStreamDialog = { selectTab(LibraryRootTab.NETWORK_STREAM) },
                                        onOpenRecentStream = { url ->
                                            streamUrlInput = url
                                            launchNetworkStream(url, null)
                                        },
                                        onOpenDownloader = { selectTab(LibraryRootTab.DOWNLOADER) },
                                        onOpenNetworkShares = { selectTab(LibraryRootTab.NETWORK_SHARES) },
                                        onOpenStatusSaver = { selectTab(LibraryRootTab.STATUS_SAVER) },
                                        onOpenPrivateFolder = {
                                            selectTab(LibraryRootTab.PRIVATE_VAULT)
                                            if (privateVaultEntries != null) {
                                                onUnlockPrivateVault()
                                            }
                                        },
                                        onOpenRecycleBin = { selectTab(LibraryRootTab.RECYCLE_BIN) },
                                        onOpenSystemFile = onOpenSystemFile,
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
            continueWatchingCount = continueWatching.size,
            viewMode = viewMode,
            sortOrder = sortOrder,
            sortReversed = sortReversed,
            foldersFirst = foldersFirst,
            volumes = volumes,
            selectedVolumeRoot = selectedVolumeRoot,
            onSelectCategory = { cat -> selectedCategory = cat },
            onChangeViewMode = onChangeViewMode,
            onChangeSort = onChangeSort,
            onToggleSortDirection = onToggleSortDirection,
            onToggleFoldersFirst = onToggleFoldersFirst,
            onSelectVolumeRoot = { root -> selectedVolumeRoot = root },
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
            onOpenFile = {
                showActionsSheet = false
                onOpenSystemFile()
            },
            onOpenStream = {
                showActionsSheet = false
                openStandaloneTab(LibraryRootTab.NETWORK_STREAM)
            },
            onOpenDownloader = {
                showActionsSheet = false
                openStandaloneTab(LibraryRootTab.DOWNLOADER)
            },
            onOpenStatusSaver = {
                showActionsSheet = false
                openStandaloneTab(LibraryRootTab.STATUS_SAVER)
            },
            onNewFolder = {
                showActionsSheet = false
                showNewFolderDialog = true
            },
            onPlayDemoReel = {
                showActionsSheet = false
                onPlayDemoReel()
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
        GravitMeshBackground(color = libraryCanvasBg())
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
                    .background(exploreCardFill()),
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

private fun LazyListScope.exploreTabItems(
    storageVolumes: List<DeviceStorageVolume>,
    hasAllFilesAccess: Boolean,
    favoriteVideos: List<VideoItem>,
    recentStreams: List<String>,
    effectiveNetworkServersCount: Int,
    downloadJobs: List<LinkDownloadJob> = emptyList(),
    recycleBinCount: Int,
    statusCount: Int,
    isCurrentTab: Boolean = true,
    homeSearchVideos: List<VideoItem>,
    transcriptHits: List<TranscriptHit> = emptyList(),
    searchQuery: String,
    availableUpdateVersion: String?,
    favoriteUris: Set<String>,
    screenMargin: Dp,
    maxWidth: Dp = 411.dp,
    onOpenAvailableUpdate: () -> Unit,
    onRequestAllFilesAccess: () -> Unit,
    onOpenStorageExplorer: (rootPath: String, label: String, targetPath: String) -> Unit,
    onClearSearch: () -> Unit,
    onOpenStreamDialog: () -> Unit,
    onOpenRecentStream: (String) -> Unit,
    onOpenDownloader: () -> Unit,
    onOpenNetworkShares: () -> Unit,
    onOpenStatusSaver: () -> Unit,
    onOpenPrivateFolder: () -> Unit,
    onOpenRecycleBin: () -> Unit,
    onOpenSystemFile: () -> Unit,
    onPlayVideo: (VideoItem) -> Unit,
    onToggleFavorite: (VideoItem) -> Unit,
    onShareVideo: (VideoItem) -> Unit,
    onShowVideoInfo: (VideoItem) -> Unit,
    onMoveToPrivateFolder: (VideoItem) -> Unit = {},
    onOpenTranscriptHit: (TranscriptHit) -> Unit = {},
    onDeleteVideo: (VideoItem) -> Unit
) {
    if (availableUpdateVersion != null && searchQuery.isBlank()) {
        item(key = "explore_update_ready") {
            GravitBentoCard(
                fillColor = exploreCardFill(),
                borderColor = exploreCardBorder(),
                cornerRadius = Echo.radius.r16,
                modifier = Modifier
                    .padding(horizontal = screenMargin, vertical = GxTokens.Spacing.s6)
                    .semantics { role = Role.Button }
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
                                style = GxType.Body.copy(fontWeight = FontWeight.SemiBold),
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
                            style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                            color = GravitPillText
                        )
                    }
                }
            }
            Spacer(Modifier.height(GxTokens.Spacing.s6))
        }
    }

    if (searchQuery.isNotBlank()) {
        if (homeSearchVideos.isEmpty() && transcriptHits.isEmpty()) {
            item(key = "explore_empty_search") {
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
                item(key = "explore_search_hdr") {
                    SectionTitleRow("Results", "${homeSearchVideos.size}", screenMargin)
                    Spacer(Modifier.height(GxTokens.Spacing.s8))
                }
                itemsIndexed(
                    items = homeSearchVideos,
                    key = { _, it -> "explore_s_${it.id}_${it.uri}" },
                    contentType = { _, _ -> "video_row" }
                ) { idx, video ->
                    val rowShape = groupedRowShape(idx, homeSearchVideos.size, Echo.radius.r16)
                    Column(
                        modifier = Modifier
                            .padding(horizontal = screenMargin)
                            .clip(rowShape)
                            .background(exploreCardFill())
                    ) {
                        GravitVideoRow(
                            video = video,
                            isFavorite = video.uri.toString() in favoriteUris,
                            screenMargin = GxTokens.Spacing.s12,
                            endMargin = GxTokens.Spacing.s4,
                            inCard = true,
                            onClick = { onPlayVideo(video) },
                            onToggleFavorite = { onToggleFavorite(video) },
                            onShare = { onShareVideo(video) },
                            onShowInfo = { onShowVideoInfo(video) },
                            onMoveToPrivate = { onMoveToPrivateFolder(video) },
                            onDelete = { onDeleteVideo(video) }
                        )
                        if (idx < homeSearchVideos.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = GxTokens.Spacing.separatorInset, end = GxTokens.Spacing.s14),
                                thickness = GxTokens.Spacing.hairline,
                                color = libraryCardDividerColor()
                            )
                        }
                    }
                }
            }
            if (transcriptHits.isNotEmpty()) {
                item(key = "explore_transcript_hits_hdr") {
                    Spacer(Modifier.height(GxTokens.Spacing.s16))
                    SectionTitleRow("Transcript matches", "${transcriptHits.size}", screenMargin)
                    Spacer(Modifier.height(GxTokens.Spacing.s8))
                }
                itemsIndexed(
                    items = transcriptHits,
                    key = { idx, hit -> "tx_${idx}_${hit.videoUri}_${hit.timestampMs}" }
                ) { idx, hit ->
                    val rowShape = groupedRowShape(idx, transcriptHits.size, Echo.radius.r16)
                    Column(
                        modifier = Modifier
                            .padding(horizontal = screenMargin)
                            .clip(rowShape)
                            .background(exploreCardFill())
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                                .clickable { onOpenTranscriptHit(hit) }
                                .padding(horizontal = GxTokens.Spacing.s14, vertical = GxTokens.Spacing.s10)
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
                                    style = GxType.Caption.merge(GravitMonoStyle),
                                    color = GravitPillText
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = hit.videoTitle,
                                    style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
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
                        if (idx < transcriptHits.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = GxTokens.Spacing.s14),
                                thickness = GxTokens.Spacing.hairline,
                                color = libraryCardDividerColor()
                            )
                        }
                    }
                }
            }
        }
        return
    }

    item(key = "explore_storage_section") {
        Spacer(Modifier.height(GxTokens.Spacing.s4))
        SectionTitleRow(
            title = "Storage",
            meta = if (storageVolumes.size > 1) "${storageVolumes.size} drives" else null,
            screenMargin = screenMargin
        )
        Spacer(Modifier.height(GxTokens.Spacing.s8))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = screenMargin),
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
        ) {
            storageVolumes.forEachIndexed { idx, volume ->
                if (volume.isInternal || idx == 0) {
                    InternalStorageHeroCard(
                        volume = volume,
                        hasAllFilesAccess = hasAllFilesAccess,
                        modifier = if (isCurrentTab && (volume.isInternal || idx == 0)) {
                            Modifier.testTag("explore_internal_storage_card")
                        } else {
                            Modifier
                        },
                        onOpenRoot = { onOpenStorageExplorer(volume.rootPath, volume.label, volume.rootPath) },
                        onOpenSubpath = { subpath -> onOpenStorageExplorer(volume.rootPath, volume.label, subpath) },
                        onRequestAllFilesAccess = onRequestAllFilesAccess
                    )
                } else {
                    SecondaryStorageCard(
                        volume = volume,
                        onOpenRoot = { onOpenStorageExplorer(volume.rootPath, volume.label, volume.rootPath) }
                    )
                }
            }
        }
        Spacer(Modifier.height(GxTokens.Spacing.s14))
    }

    item(key = "explore_quick_grid") {
        val fontScale = LocalDensity.current.fontScale
        val useGridLayout = fontScale < 1.55f && maxWidth >= 340.dp
        val useFourColumnRow = useGridLayout && maxWidth >= GxTokens.Size.desktopBreakpoint

        val activeDownloadCount = downloadJobs.count {
            it.status == LinkDownloadStatus.DOWNLOADING ||
                it.status == LinkDownloadStatus.RESOLVING ||
                it.status == LinkDownloadStatus.PROCESSING ||
                it.status == LinkDownloadStatus.QUEUED
        }
        val downloaderBadge = when {
            activeDownloadCount > 0 -> "$activeDownloadCount active"
            downloadJobs.isNotEmpty() -> downloadJobs.size.toString()
            else -> null
        }

        val quickTools = listOf(
            ExploreQuickTool(
                icon = Icons.Outlined.Download,
                title = "Downloader",
                subtitle = if (activeDownloadCount > 0) "Active queue" else "Links & web queue",
                badgeText = downloaderBadge,
                highlightBadge = activeDownloadCount > 0,
                testTag = "explore_downloader_button",
                onClick = onOpenDownloader
            ),
            ExploreQuickTool(
                icon = Icons.Outlined.Link,
                title = "Network Stream",
                subtitle = "URL, HLS & live",
                testTag = "explore_stream_button",
                onClick = onOpenStreamDialog
            ),
            ExploreQuickTool(
                icon = Icons.Outlined.Dns,
                title = "Network Shares",
                subtitle = "SMB & WebDAV",
                badgeText = effectiveNetworkServersCount.takeIf { it > 0 }?.toString(),
                testTag = "explore_network_shares_button",
                onClick = onOpenNetworkShares
            ),
            ExploreQuickTool(
                icon = Icons.Outlined.FolderOpen,
                title = "Open File",
                subtitle = "Browse device files",
                testTag = "explore_open_file_button",
                onClick = onOpenSystemFile
            )
        )

        SectionTitleRow(
            title = "Open & stream",
            meta = null,
            screenMargin = screenMargin
        )
        Spacer(Modifier.height(GxTokens.Spacing.s8))

        if (useGridLayout) {
            val rows = remember(quickTools, useFourColumnRow) {
                if (useFourColumnRow) listOf(quickTools) else quickTools.chunked(2)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = screenMargin)
                    .let { m -> if (isCurrentTab) m.testTag("explore_discover_card") else m },
                verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
            ) {
                rows.forEach { rowItems ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
                    ) {
                        rowItems.forEach { tool ->
                            ExploreBentoTile(
                                tool = tool,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .let { m -> if (isCurrentTab) m.testTag(tool.testTag) else m }
                            )
                        }
                    }
                }
            }
        } else {
            GravitBentoCard(
                fillColor = exploreCardFill(),
                borderColor = exploreCardBorder(),
                cornerRadius = GxTokens.Radius.card,
                modifier = Modifier
                    .padding(horizontal = screenMargin)
                    .let { m -> if (isCurrentTab) m.testTag("explore_discover_card") else m }
            ) {
                quickTools.forEachIndexed { idx, tool ->
                    ExploreListRow(
                        icon = tool.icon,
                        title = tool.title,
                        subtitle = tool.subtitle,
                        badgeText = if (tool.highlightBadge) tool.badgeText else null,
                        trailingLabel = if (!tool.highlightBadge) tool.badgeText else null,
                        modifier = if (isCurrentTab) Modifier.testTag(tool.testTag) else Modifier,
                        onClick = tool.onClick
                    )
                    if (idx < quickTools.lastIndex) {
                        ExploreInsetDivider()
                    }
                }
            }
        }
        Spacer(Modifier.height(GxTokens.Spacing.s14))
    }

    if (recentStreams.isNotEmpty()) {
        item(key = "explore_recent_streams") {
            SectionTitleRow("Recent streams", "${recentStreams.size}", screenMargin)
            Spacer(Modifier.height(GxTokens.Spacing.s8))
            LazyRow(
                contentPadding = PaddingValues(horizontal = screenMargin),
                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
            ) {
                itemsIndexed(recentStreams.take(8), key = { idx, url -> "rs_${idx}_$url" }) { _, streamUrl ->
                    val label = formatStreamPillLabel(streamUrl)
                    val streamPillsContainerBg = exploreCardFill()
                    Box(
                        modifier = Modifier
                            .defaultMinSize(
                                minWidth = GxTokens.Size.touchTargetAndroid,
                                minHeight = GxTokens.Size.touchTargetAndroid
                            )
                            .semantics {
                                role = Role.Button
                                contentDescription = "Play stream $label"
                            }
                            .gravitPressScale(pressedScale = 0.96f, enableHaptic = true) {
                                onOpenRecentStream(streamUrl)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            modifier = Modifier
                                .height(GxTokens.Spacing.s36)
                                .clip(CircleShape)
                                .background(streamPillsContainerBg)
                                .border(Echo.spacing.hairline, exploreCardBorder(), CircleShape)
                                .padding(horizontal = GxTokens.Spacing.s12),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Link,
                                contentDescription = null,
                                tint = Echo.colors.accent,
                                modifier = Modifier.size(GxTokens.Size.iconSmall)
                            )
                            Text(
                                text = label,
                                style = Echo.type.footnote.copy(fontWeight = FontWeight.Medium),
                                color = Echo.colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 180.dp)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(GxTokens.Spacing.s14))
        }
    }

    item(key = "explore_vault_row") {
        val vaultTools = listOf(
            ExploreQuickTool(
                icon = Icons.Outlined.Lock,
                title = "Private Vault",
                subtitle = "Biometric-locked private folder",
                testTag = "explore_private_folder_button",
                onClick = onOpenPrivateFolder
            ),
            ExploreQuickTool(
                icon = Icons.Outlined.Visibility,
                title = "Status Saver",
                subtitle = "WhatsApp & hidden media",
                badgeText = statusCount.takeIf { it > 0 }?.toString(),
                testTag = "explore_status_saver_button",
                onClick = onOpenStatusSaver
            ),
            ExploreQuickTool(
                icon = Icons.Outlined.Delete,
                title = "Recycle Bin",
                subtitle = if (recycleBinCount > 0) "$recycleBinCount recoverable item(s)" else "Recover recently deleted videos",
                badgeText = recycleBinCount.takeIf { it > 0 }?.toString(),
                testTag = "explore_recycle_bin_button",
                onClick = onOpenRecycleBin
            )
        )

        SectionTitleRow(
            title = "Vault",
            meta = null,
            screenMargin = screenMargin
        )
        Spacer(Modifier.height(GxTokens.Spacing.s8))

        GravitBentoCard(
            fillColor = exploreCardFill(),
            borderColor = exploreCardBorder(),
            cornerRadius = Echo.radius.r16,
            modifier = Modifier.padding(horizontal = screenMargin)
        ) {
            vaultTools.forEachIndexed { idx, tool ->
                ExploreListRow(
                    icon = tool.icon,
                    title = tool.title,
                    subtitle = tool.subtitle,
                    trailingLabel = tool.badgeText,
                    modifier = if (isCurrentTab) Modifier.testTag(tool.testTag) else Modifier,
                    onClick = tool.onClick
                )
                if (idx < vaultTools.lastIndex) {
                    ExploreInsetDivider()
                }
            }
        }
        Spacer(Modifier.height(if (favoriteVideos.isNotEmpty()) GxTokens.Spacing.s16 else GxTokens.Spacing.s12))
    }

    if (favoriteVideos.isNotEmpty()) {
        item(key = "favorites_shelf") {
            SectionTitleRow("Favorites", "${favoriteVideos.size}", screenMargin)
            Spacer(Modifier.height(GxTokens.Spacing.s8))
            if (favoriteVideos.size == 1) {
                ExploreFavoriteSpotlightCard(
                    video = favoriteVideos.first(),
                    modifier = Modifier.padding(horizontal = screenMargin),
                    onClick = { onPlayVideo(favoriteVideos.first()) }
                )
            } else {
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
            Spacer(Modifier.height(GxTokens.Spacing.s12))
        }
    }
}

private data class ExploreQuickTool(
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val badgeText: String? = null,
    val highlightBadge: Boolean = false,
    val testTag: String,
    val onClick: () -> Unit
)

@Composable
private fun libraryCanvasBg(): Color =
    if (GravitIsDark) Color.Black else Echo.colors.bg

@Composable
private fun exploreCardFill(): Color =
    if (GravitIsDark) Echo.colors.surface else Echo.colors.bgGrouped

@Composable
private fun exploreCardBorder(): Color =
    if (GravitIsDark) Color(0x14FFFFFF) else Color.Transparent

@Composable
private fun libraryInnerFill(): Color =
    if (GravitIsDark) Color(0xFF1C1C22) else Color(0xFFE5E5EA)

@Composable
private fun libraryCardDividerColor(): Color =
    if (GravitIsDark) Color(0x14FFFFFF) else Echo.colors.separator.copy(alpha = 0.35f)

private fun formatStreamPillLabel(streamUrl: String): String {
    val tail = streamUrl.substringAfterLast('/').substringBefore('?').trim()
    if (tail.isNotBlank() && tail != streamUrl) return tail
    return streamUrl
        .removePrefix("https://")
        .removePrefix("http://")
        .trimEnd('/')
        .ifBlank { streamUrl }
}

@Composable
private fun ExploreBentoTile(
    tool: ExploreQuickTool,
    modifier: Modifier = Modifier
) {
    val echo = Echo.colors
    GravitBentoCard(
        fillColor = exploreCardFill(),
        borderColor = exploreCardBorder(),
        cornerRadius = Echo.radius.r16,
        modifier = modifier
            .defaultMinSize(minHeight = 64.dp)
            .semantics { role = Role.Button }
            .gravitPressScale(pressedScale = 0.97f, enableHaptic = true, onClick = tool.onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            GravitIconTile(
                icon = tool.icon,
                tint = echo.accent,
                tileSize = 34.dp,
                cornerRadius = 10.dp,
                iconSize = 18.dp
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = tool.title,
                        style = Echo.type.footnote.copy(fontWeight = FontWeight.SemiBold),
                        color = echo.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (!tool.badgeText.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (tool.highlightBadge) echo.accent else echo.accentFill)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tool.badgeText,
                                style = Echo.type.caption2.copy(fontWeight = FontWeight.SemiBold),
                                color = if (tool.highlightBadge) echo.onAccent else echo.accent,
                                maxLines = 1
                            )
                        }
                    }
                }
                Text(
                    text = tool.subtitle,
                    style = Echo.type.caption1,
                    color = echo.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ExploreVaultTile(
    tool: ExploreQuickTool,
    modifier: Modifier = Modifier
) {
    GravitBentoCard(
        fillColor = exploreCardFill(),
        borderColor = exploreCardBorder(),
        cornerRadius = Echo.radius.r16,
        modifier = modifier
            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
            .semantics { role = Role.Button }
            .gravitPressScale(pressedScale = 0.96f, enableHaptic = true, onClick = tool.onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s12)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GravitIconTile(
                    icon = tool.icon,
                    tint = GravitTextPrimary,
                    tileSize = GxTokens.Spacing.s32,
                    cornerRadius = GxTokens.Radius.chip,
                    iconSize = GxTokens.Size.iconMedium
                )
                if (!tool.badgeText.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(GravitElevated)
                            .padding(horizontal = GxTokens.Spacing.s6, vertical = GxTokens.Spacing.s2),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tool.badgeText,
                            style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold).merge(GravitMonoStyle),
                            color = GravitTextPrimary,
                            maxLines = 1
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(GxTokens.Spacing.s8))
            Text(
                text = tool.title,
                style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                color = GravitTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(GxTokens.Spacing.s2))
            Text(
                text = tool.subtitle,
                style = GxType.Caption,
                color = GravitTextSecondaryAccessible,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ExploreFavoriteSpotlightCard(
    video: VideoItem,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val hasProgress = video.durationMs > 0L && video.resumePositionMs > 1000L
    val progress = if (hasProgress) {
        (video.resumePositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0.05f, 1f)
    } else 0f
    val watchedPct = if (hasProgress) {
        ((video.resumePositionMs.toFloat() / video.durationMs.toFloat()) * 100f).roundToInt().coerceIn(1, 99)
    } else 0

    GravitBentoCard(
        fillColor = exploreCardFill(),
        borderColor = exploreCardBorder(),
        cornerRadius = Echo.radius.r16,
        modifier = modifier
            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
            .semantics { role = Role.Button }
            .gravitPressScale(pressedScale = 0.985f, enableHaptic = true, onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(GxTokens.Spacing.s12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
        ) {
            Box(
                modifier = Modifier
                    .width(120.dp)
                    .height(68.dp)
                    .clip(RoundedCornerShape(GxTokens.Radius.chip))
            ) {
                AppleVideoThumbnail(
                    uri = video.uri,
                    shape = RoundedCornerShape(GxTokens.Radius.chip),
                    showPlayIconOnEmpty = false,
                    showBorder = false,
                    placeholderColor = libraryInnerFill(),
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, GxTokens.Colors.VideoHud.scrimBottom.copy(alpha = 0.45f))
                            )
                        )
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
                        style = GxType.Caption.merge(GravitMonoStyle),
                        color = GxTokens.Colors.VideoHud.text
                    )
                }
                if (hasProgress) {
                    ExploreThumbProgressBar(
                        progress = progress,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
            val metaLine = buildString {
                append("${video.folderName} · ${video.resolutionLabel} · ${formatSize(video.sizeBytes)}")
                if (hasProgress) {
                    append(" · $watchedPct%")
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
            ) {
                Text(
                    text = video.title,
                    style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                    color = GravitTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = metaLine,
                    style = GxType.Footnote,
                    color = GravitTextSecondaryAccessible,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .size(GxTokens.Spacing.s36)
                    .clip(CircleShape)
                    .background(Echo.colors.accentFill),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = Echo.colors.accent,
                    modifier = Modifier.size(GxTokens.Size.iconMedium)
                )
            }
        }
    }
}

@Composable
private fun ExploreThumbProgressBar(
    progress: Float,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(GxTokens.Size.progressBar)
            .background(Color.Black.copy(alpha = 0.36f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress)
                .fillMaxHeight()
                .background(Echo.colors.accent)
        )
    }
}

@Composable
private fun SecondaryStorageCard(
    volume: DeviceStorageVolume,
    onOpenRoot: () -> Unit,
    modifier: Modifier = Modifier
) {
    GravitBentoCard(
        fillColor = exploreCardFill(),
        borderColor = exploreCardBorder(),
        cornerRadius = Echo.radius.r16,
        modifier = modifier
            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
            .semantics { role = Role.Button }
            .gravitPressScale(pressedScale = 0.985f, enableHaptic = true, onClick = onOpenRoot)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s10),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
            ) {
                GravitIconTile(
                    icon = Icons.Outlined.SdStorage,
                    tint = GravitTextPrimary,
                    tileSize = GxTokens.Size.avatarTopBar,
                    cornerRadius = GxTokens.Radius.chip,
                    iconSize = GxTokens.Size.iconMedium
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = volume.label,
                        style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                        color = GravitTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val metaText = if (volume.totalBytes > 0L) {
                        "${formatFileSize(volume.freeBytes)} free of ${formatFileSize(volume.totalBytes)}"
                    } else {
                        "Browse external storage"
                    }
                    Text(
                        text = metaText,
                        style = GxType.Caption,
                        color = GravitTextSecondaryAccessible,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Browse ${volume.label}",
                tint = GravitTextSecondaryAccessible,
                modifier = Modifier.size(GxTokens.Size.iconMedium)
            )
        }
    }
}

@Composable
private fun InternalStorageHeroCard(
    volume: DeviceStorageVolume,
    hasAllFilesAccess: Boolean,
    modifier: Modifier = Modifier,
    onOpenRoot: () -> Unit,
    onOpenSubpath: (String) -> Unit,
    onRequestAllFilesAccess: () -> Unit
) {
    val usedFraction = if (volume.totalBytes > 0L) {
        (volume.usedBytes.toFloat() / volume.totalBytes.toFloat()).coerceIn(0.03f, 1f)
    } else 0f
    val hasCapacityBar = volume.totalBytes > 0L
    val quickFolders = remember(volume.rootPath, hasAllFilesAccess) {
        val candidates = listOf("Download", "Movies", "DCIM", "Documents", "Music")
        val existing = candidates.mapNotNull { name ->
            val dir = java.io.File(volume.rootPath, name)
            if (dir.exists() && dir.isDirectory) name to dir.absolutePath else null
        }
        if (existing.isNotEmpty()) existing.take(4)
        else if (volume.isInternal) {
            listOf(
                "Download" to "${volume.rootPath.trimEnd('/')}/Download",
                "Movies" to "${volume.rootPath.trimEnd('/')}/Movies",
                "DCIM" to "${volume.rootPath.trimEnd('/')}/DCIM"
            )
        } else {
            emptyList()
        }
    }

    GravitBentoCard(
        fillColor = exploreCardFill(),
        borderColor = exploreCardBorder(),
        cornerRadius = Echo.radius.r16,
        modifier = modifier
            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
            .semantics { role = Role.Button }
            .gravitPressScale(pressedScale = 0.985f, enableHaptic = true, onClick = onOpenRoot)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                    .padding(
                        start = GxTokens.Spacing.s16,
                        end = GxTokens.Spacing.s16,
                        top = GxTokens.Spacing.s14,
                        bottom = if (hasCapacityBar || quickFolders.isNotEmpty()) GxTokens.Spacing.s4 else GxTokens.Spacing.s14
                    ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
                ) {
                    GravitIconTile(
                        icon = if (volume.isInternal) Icons.Outlined.PhoneAndroid else Icons.Outlined.SdStorage,
                        tint = GravitTextPrimary,
                        tileSize = GxTokens.Size.avatarTopBar,
                        cornerRadius = GxTokens.Radius.chip,
                        iconSize = GxTokens.Size.iconMedium
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = volume.label,
                            style = GxType.Body.copy(fontWeight = FontWeight.SemiBold),
                            color = GravitTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (volume.videoCount > 0 || volume.folderCount > 0) {
                                "${volume.videoCount} ${if (volume.videoCount == 1) "video" else "videos"} · ${volume.folderCount} ${if (volume.folderCount == 1) "folder" else "folders"}"
                            } else {
                                "Browse all files & folders"
                            },
                            style = GxType.Footnote,
                            color = GravitTextSecondaryAccessible,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (volume.isInternal && !hasAllFilesAccess) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(
                                minWidth = GxTokens.Size.touchTargetAndroid,
                                minHeight = GxTokens.Size.touchTargetAndroid
                            )
                            .testTag("explore_all_files_badge")
                            .semantics {
                                role = Role.Button
                                contentDescription = "Allow all files access"
                            }
                            .gravitPressScale(pressedScale = 0.95f, enableHaptic = true, onClick = onRequestAllFilesAccess),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Echo.colors.accent)
                                .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s6)
                        ) {
                            Text(
                                text = "Allow all",
                                style = Echo.type.caption1.copy(fontWeight = FontWeight.SemiBold),
                                color = Echo.colors.onAccent
                            )
                        }
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
                    ) {
                        if (hasCapacityBar) {
                            Text(
                                text = "${formatFileSize(volume.freeBytes)} free",
                                style = GxType.Caption.merge(GravitMonoStyle),
                                color = GravitTextSecondaryAccessible,
                                maxLines = 1
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "Browse ${volume.label}",
                            tint = GravitTextSecondaryAccessible,
                            modifier = Modifier.size(GxTokens.Size.iconMedium)
                        )
                    }
                }
            }

            if (hasCapacityBar) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = GxTokens.Spacing.s16,
                            end = GxTokens.Spacing.s16,
                            top = GxTokens.Spacing.s6,
                            bottom = if (quickFolders.isNotEmpty()) GxTokens.Spacing.s4 else GxTokens.Spacing.s14
                        ),
                    verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(libraryInnerFill())
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(usedFraction)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(Echo.colors.accent)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${formatFileSize(volume.usedBytes)} used",
                            style = GxType.Caption.merge(GravitMonoStyle),
                            color = GravitTextSecondaryAccessible
                        )
                        Text(
                            text = "${formatFileSize(volume.totalBytes)} total",
                            style = GxType.Caption.merge(GravitMonoStyle),
                            color = GravitTextSecondaryAccessible
                        )
                    }
                }
            }

            if (quickFolders.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(start = GxTokens.Spacing.s16, end = GxTokens.Spacing.s16, bottom = GxTokens.Spacing.s6),
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    quickFolders.forEach { (name, path) ->
                        Box(
                            modifier = Modifier
                                .defaultMinSize(
                                    minWidth = GxTokens.Size.touchTargetAndroid,
                                    minHeight = GxTokens.Size.touchTargetAndroid
                                )
                                .semantics {
                                    role = Role.Button
                                    contentDescription = "Open $name folder"
                                }
                                .gravitPressScale(pressedScale = 0.96f, enableHaptic = true) {
                                    onOpenSubpath(path)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                modifier = Modifier
                                    .height(GxTokens.Spacing.s32)
                                    .clip(CircleShape)
                                    .background(libraryInnerFill())
                                    .padding(horizontal = GxTokens.Spacing.s12),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Folder,
                                    contentDescription = null,
                                    tint = Echo.colors.accent,
                                    modifier = Modifier.size(GxTokens.Size.iconTiny)
                                )
                                Text(
                                    text = name,
                                    style = GxType.Caption.copy(fontWeight = FontWeight.Medium),
                                    color = GravitTextPrimary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExploreInsetDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = GxTokens.Spacing.s64),
        thickness = Dp.Hairline,
        color = libraryCardDividerColor()
    )
}

@Composable
private fun ExploreListRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    badgeText: String? = null,
    trailingLabel: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
            .semantics { role = Role.Button }
            .gravitPressScale(pressedScale = 0.985f, enableHaptic = true, onClick = onClick)
            .padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s12),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
    ) {
        GravitIconTile(
            icon = icon,
            tint = GravitTextPrimary,
            tileSize = GxTokens.Size.avatarTopBar,
            cornerRadius = GxTokens.Radius.chip,
            iconSize = GxTokens.Size.iconMedium
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = GxType.Body,
                color = GravitTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = GxType.Footnote,
                    color = GravitTextSecondaryAccessible,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!badgeText.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Echo.colors.accentFill)
                    .padding(horizontal = GxTokens.Spacing.s8, vertical = GxTokens.Spacing.s2),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = badgeText,
                    style = Echo.type.caption1.copy(fontWeight = FontWeight.SemiBold),
                    color = Echo.colors.accent,
                    maxLines = 1
                )
            }
        } else if (!trailingLabel.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Echo.colors.accentFill)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = trailingLabel,
                    style = Echo.type.caption1.copy(fontWeight = FontWeight.SemiBold),
                    color = Echo.colors.accent,
                    maxLines = 1
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = GravitTextSecondaryAccessible,
            modifier = Modifier.size(GxTokens.Size.iconMedium)
        )
    }
}

@Composable
private fun NavCircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean = false,
    tag: String? = null,
    isTabRole: Boolean = false,
    onClick: () -> Unit
) {
    val echo = Echo.colors
    Box(
        modifier = Modifier
            .defaultMinSize(
                minWidth = GxTokens.Size.touchTargetAndroid,
                minHeight = GxTokens.Size.touchTargetAndroid
            )
            .clip(CircleShape)
            .let { m -> if (tag != null) m.testTag(tag) else m }
            .gxDpadFocusable(CircleShape)
            .semantics {
                if (isTabRole) {
                    selected = active
                    role = Role.Tab
                } else {
                    role = Role.Button
                }
                this.contentDescription = contentDescription
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(if (active) echo.accentFill else echo.fill)
                .border(
                    Echo.spacing.hairline,
                    if (echo.isDark) Color(0x14FFFFFF) else Color.Transparent,
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = echo.accent,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun LibraryTopNavHeader(
    pageTab: LibraryRootTab,
    isCurrentTab: Boolean = true,
    isFolderDetail: Boolean,
    selectedFolder: VideoFolder?,
    foldersCount: Int,
    videosCount: Int,
    activeVideosFilterLabel: String? = null,
    standaloneSubtitleOverride: String? = null,
    viewMode: LibraryViewMode,
    showSearch: Boolean,
    screenMargin: Dp,
    reduceMotion: Boolean,
    profileDisplayName: String,
    profileAvatarStyle: ProfileAvatarStyle,
    profileColorArgb: Long,
    onBackFromFolder: () -> Unit,
    onLogoClick: () -> Unit,
    onToggleSearch: () -> Unit,
    onNewFolder: () -> Unit,
    onToggleViewMode: () -> Unit,
    onOpenActions: () -> Unit,
    onToggleTogether: () -> Unit,
    onBackFromStandalone: () -> Unit = {},
    onOpenSettings: () -> Unit
) {
    val isDark = GravitIsDark
    val reduceTransparency = rememberReduceTransparency()
    val pillFill = if (reduceTransparency) GravitGlassOpaque else GravitGlass
    val pillBorder = if (isDark) GravitSpecularRim else Color.Black.copy(alpha = 0.08f)
    val isTogetherOpen = pageTab == LibraryRootTab.TOGETHER
    val isStandalonePage = pageTab.isStandalone
    val navSubtitle = standaloneSubtitleOverride ?: when (pageTab) {
        LibraryRootTab.FOLDERS -> "$foldersCount ${if (foldersCount == 1) "folder" else "folders"}"
        LibraryRootTab.VIDEOS -> if (activeVideosFilterLabel != null) {
            "$activeVideosFilterLabel · $videosCount"
        } else {
            "$videosCount ${if (videosCount == 1) "video" else "videos"}"
        }
        LibraryRootTab.EXPLORE -> "Storage & tools"
        LibraryRootTab.TOGETHER -> "Watch party"
        LibraryRootTab.DOWNLOADER -> "Links, qualities & queue"
        LibraryRootTab.STATUS_SAVER -> "WhatsApp & hidden media"
        LibraryRootTab.NETWORK_STREAM -> "Play URLs, HLS & links"
        LibraryRootTab.NETWORK_SHARES -> "SMB, WebDAV & DLNA servers"
        LibraryRootTab.PRIVATE_VAULT -> "Biometric locked storage"
        LibraryRootTab.RECYCLE_BIN -> "Recover deleted videos"
        LibraryRootTab.STORAGE_EXPLORER -> "Files & folders"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .defaultMinSize(minHeight = GxTokens.Size.s54OrDefault)
            .padding(horizontal = screenMargin, vertical = GxTokens.Spacing.s6),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        AnimatedContent(
            targetState = Triple(pageTab, isFolderDetail, selectedFolder?.path),
            transitionSpec = {
                if (reduceMotion) {
                    fadeIn(snap()) togetherWith fadeOut(snap())
                } else {
                    fadeIn(GravitMotion.fadeSpec()) togetherWith fadeOut(GravitMotion.fadeSpec())
                }
            },
            label = "topNavTitleTransition",
            modifier = Modifier.weight(1f)
        ) { (tab, folderDetail, _) ->
            if (tab.isStandalone) {
                val standaloneSubtitle = standaloneSubtitleOverride ?: when (tab) {
                    LibraryRootTab.DOWNLOADER -> "Links, qualities & queue"
                    LibraryRootTab.STATUS_SAVER -> "WhatsApp & hidden media"
                    LibraryRootTab.NETWORK_STREAM -> "Play URLs, HLS & links"
                    LibraryRootTab.NETWORK_SHARES -> "SMB, WebDAV & DLNA servers"
                    LibraryRootTab.PRIVATE_VAULT -> "Biometric locked storage"
                    LibraryRootTab.RECYCLE_BIN -> "Recover deleted videos"
                    LibraryRootTab.STORAGE_EXPLORER -> "Files & folders"
                    else -> "Watch party"
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
                ) {
                    CleanNavBackButton(
                        label = "Back",
                        onClick = onBackFromStandalone
                    )
                    Column(verticalArrangement = Arrangement.Center) {
                        Text(
                            text = tab.label,
                            style = GxType.Headline.copy(fontWeight = FontWeight.Bold),
                            color = GravitTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("nav_page_title")
                        )
                        Text(
                            text = standaloneSubtitle,
                            style = GxType.Caption,
                            color = GravitTextSecondaryAccessible,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else if (folderDetail && selectedFolder != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
                ) {
                    CleanNavBackButton(
                        label = "Folders",
                        onClick = onBackFromFolder
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = selectedFolder.name,
                            style = GxType.Headline.copy(fontWeight = FontWeight.Bold),
                            color = GravitTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${selectedFolder.videos.size} ${if (selectedFolder.videos.size == 1) "video" else "videos"}",
                            style = GxType.Caption,
                            color = GravitTextSecondaryAccessible,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .clip(EchoShapes.art)
                        .clickable(onClick = onLogoClick)
                        .padding(vertical = 2.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = tab.label,
                        style = Echo.type.title1,
                        color = Echo.colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (isCurrentTab) Modifier.testTag("nav_page_title") else Modifier
                    )
                    Text(
                        text = navSubtitle,
                        style = Echo.type.footnote,
                        color = Echo.colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                AnimatedContent(
                    targetState = when {
                        isStandalonePage -> "standalone"
                        isFolderDetail -> "folder_detail"
                        else -> pageTab.name
                    },
                    transitionSpec = {
                        if (reduceMotion) {
                            fadeIn(snap()) togetherWith fadeOut(snap())
                        } else {
                            fadeIn(GravitMotion.fadeSpec()) togetherWith fadeOut(GravitMotion.fadeSpec())
                        }
                    },
                    label = "topNavActionsTransition"
                ) { modeKey ->
                    when (modeKey) {
                        "standalone" -> Spacer(Modifier.width(0.dp))
                        "folder_detail" -> {
                            NavCircleIconButton(
                                icon = Icons.Outlined.Search,
                                contentDescription = "Search folder",
                                active = showSearch,
                                tag = if (isCurrentTab) "nav_search_button" else null,
                                onClick = onToggleSearch
                            )
                        }
                        LibraryRootTab.FOLDERS.name -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                NavCircleIconButton(
                                    icon = Icons.Outlined.Search,
                                    contentDescription = "Search folders",
                                    active = showSearch,
                                    tag = if (isCurrentTab) "nav_search_button" else null,
                                    onClick = onToggleSearch
                                )
                                NavCircleIconButton(
                                    icon = Icons.Outlined.CreateNewFolder,
                                    contentDescription = "New folder",
                                    tag = if (isCurrentTab) "nav_new_folder_button" else null,
                                    onClick = onNewFolder
                                )
                            }
                        }
                        LibraryRootTab.VIDEOS.name -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                NavCircleIconButton(
                                    icon = Icons.Outlined.Search,
                                    contentDescription = "Search videos",
                                    active = showSearch,
                                    tag = if (isCurrentTab) "nav_search_button" else null,
                                    onClick = onToggleSearch
                                )
                                NavCircleIconButton(
                                    icon = if (viewMode == LibraryViewMode.LIST) Icons.Outlined.GridView else Icons.Outlined.ViewAgenda,
                                    contentDescription = if (viewMode == LibraryViewMode.LIST) "Switch to grid view" else "Switch to list view",
                                    tag = if (isCurrentTab) "nav_view_mode_toggle" else null,
                                    onClick = onToggleViewMode
                                )
                            }
                        }
                        else -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                NavCircleIconButton(
                                    icon = Icons.Outlined.Search,
                                    contentDescription = "Search library",
                                    active = showSearch,
                                    tag = if (isCurrentTab) "nav_search_button" else null,
                                    onClick = onToggleSearch
                                )
                                NavCircleIconButton(
                                    icon = Icons.Outlined.Add,
                                    contentDescription = "Open media",
                                    tag = if (isCurrentTab) "open_media_button" else null,
                                    onClick = onOpenActions
                                )
                            }
                        }
                    }
                }

                NavCircleIconButton(
                    icon = if (isTogetherOpen) Icons.Rounded.Group else Icons.Outlined.Group,
                    contentDescription = "Together",
                    active = isTogetherOpen,
                    tag = if (isCurrentTab) "tab_together" else null,
                    isTabRole = true,
                    onClick = onToggleTogether
                )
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
    continueWatching: List<VideoItem> = emptyList(),
    showContinueWatching: Boolean = true,
    isCurrentTab: Boolean = true,
    selectedCategory: LibraryCategory,
    selectedVolumeRoot: String?,
    viewMode: LibraryViewMode,
    searchQuery: String,
    isLoading: Boolean,
    showSkeleton: Boolean,
    libraryErrorMessage: String?,
    filteredVideos: List<VideoItem>,
    filteredVideoRows: List<List<VideoItem>>,
    favoriteUris: Set<String>,
    screenMargin: Dp,
    onSelectCategory: (LibraryCategory) -> Unit = {},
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
        val filterActive = selectedCategory != LibraryCategory.ALL || selectedVolumeRoot != null
        val favCount = allVideos.count { it.uri.toString() in favoriteUris }
        val watchingCount = continueWatching.size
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
                    items(LibraryCategory.entries, key = { "lib_cat_${it.name}" }) { cat ->
                        val active = selectedCategory == cat
                        val count = when (cat) {
                            LibraryCategory.ALL -> 0
                            LibraryCategory.WATCHING -> watchingCount
                            LibraryCategory.FAVORITES -> favCount
                        }
                        val chipLabel = if (count > 0) "${cat.label} ($count)" else cat.label
                        val chipBg = if (active) GravitPillFill else exploreCardFill()
                        val chipFg = if (active) GravitPillText else GravitTextPrimary
                        Box(
                            modifier = Modifier
                                .defaultMinSize(
                                    minWidth = GxTokens.Size.touchTargetAndroid,
                                    minHeight = GxTokens.Size.touchTargetAndroid
                                )
                                .let { m -> if (isCurrentTab) m.testTag("library_filter_chip_${cat.name.lowercase()}") else m }
                                .semantics {
                                    this.selected = active
                                    role = Role.Button
                                }
                                .gravitPressScale(pressedScale = 0.96f, enableHaptic = true) {
                                    onSelectCategory(cat)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                modifier = Modifier
                                    .height(GxTokens.Spacing.s32)
                                    .clip(CircleShape)
                                    .background(chipBg)
                                    .border(
                                        Echo.spacing.hairline,
                                        if (active) Color.Transparent else exploreCardBorder(),
                                        CircleShape
                                    )
                                    .padding(horizontal = GxTokens.Spacing.s12),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                            ) {
                                Icon(
                                    imageVector = categoryIcon(cat, active),
                                    contentDescription = null,
                                    tint = chipFg,
                                    modifier = Modifier.size(GxTokens.Size.iconSmall)
                                )
                                Text(
                                    text = chipLabel,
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
                    .semantics {
                        this.selected = filterActive
                        role = Role.Button
                        contentDescription = "Filter and sort"
                    }
                    .gravitPressScale(pressedScale = 0.96f, enableHaptic = true, onClick = onOpenFilterSheet),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(GxTokens.Spacing.s36)
                        .clip(CircleShape)
                        .background(if (filterActive) GravitPillFill else exploreCardFill())
                        .border(
                            Echo.spacing.hairline,
                            if (filterActive) Color.Transparent else exploreCardBorder(),
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = null,
                        tint = if (filterActive) GravitPillText else GravitTextPrimary,
                        modifier = Modifier.size(GxTokens.Size.iconSmall)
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
            val isFiltered = selectedCategory != LibraryCategory.ALL || searchQuery.isNotBlank() || selectedVolumeRoot != null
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

    val showingContinueWatching = showContinueWatching &&
        continueWatching.isNotEmpty() &&
        searchQuery.isBlank() &&
        selectedCategory == LibraryCategory.ALL &&
        selectedVolumeRoot == null
    if (showingContinueWatching) {
        item(key = "videos_continue_watching_shelf") {
            Spacer(Modifier.height(GxTokens.Spacing.s6))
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
            Spacer(Modifier.height(GxTokens.Spacing.s16))
            SectionTitleRow("All videos", "${filteredVideos.size}", screenMargin)
            Spacer(Modifier.height(GxTokens.Spacing.s8))
        }
    }

    lazyVideoCollectionItems(
        keyPrefix = "vid_${selectedCategory.name}",
        videos = filteredVideos,
        gridRows = filteredVideoRows,
        viewMode = viewMode,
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
    selectedVolumeRoot: String?,
    viewMode: LibraryViewMode,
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
            val filterActive = selectedCategory != LibraryCategory.ALL || selectedVolumeRoot != null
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
                                .background(if (selectionMode) GravitPillFill else exploreCardFill())
                                .border(
                                    Echo.spacing.hairline,
                                    if (selectionMode) Color.Transparent else exploreCardBorder(),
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
                            .semantics {
                                this.selected = filterActive
                                role = Role.Button
                                contentDescription = "Filter and sort"
                            }
                            .gravitPressScale(pressedScale = 0.96f, enableHaptic = true, onClick = onOpenFilterSheet),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(GxTokens.Spacing.s36)
                                .clip(CircleShape)
                                .background(if (filterActive) GravitPillFill else exploreCardFill())
                                .border(
                                    Echo.spacing.hairline,
                                    if (filterActive) Color.Transparent else exploreCardBorder(),
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Tune,
                                contentDescription = null,
                                tint = if (filterActive) GravitPillText else GravitTextPrimary,
                                modifier = Modifier.size(GxTokens.Size.iconSmall)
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
            item(key = "folders_list_top_spacer") {
                Spacer(Modifier.height(GxTokens.Spacing.s4))
            }
            itemsIndexed(
                items = filteredFolders,
                key = { _, folder -> "folder_${folder.path}" },
                contentType = { _, _ -> "dir_row" }
            ) { idx, folder ->
                val isFolderSelected = folder.path in selectedFolderPaths
                GravitDirectoryRow(
                    title = folder.name,
                    subtitle = "${folder.videos.size} ${if (folder.videos.size == 1) "video" else "videos"} · ${formatSize(folder.totalSizeBytes)}",
                    hasNew = folder.hasNew,
                    selected = isFolderSelected,
                    selectionMode = selectionMode,
                    showDivider = idx < filteredFolders.lastIndex,
                    screenMargin = screenMargin,
                    onLongPress = { onLongPressFolder(folder) },
                    onClick = { onSelectFolder(folder) }
                )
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
    onStartJamLink: ((String) -> Unit)? = null,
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
                            .clip(EchoShapes.card)
                            .background(exploreCardFill())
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
                            .clip(EchoShapes.card)
                            .background(exploreCardFill())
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

                if (jamAvailable && onStartJamLink != null) {
                    var linkDraft by remember { mutableStateOf("") }
                    val trimmed = linkDraft.trim()
                    val looksValid = trimmed.startsWith("http://") || trimmed.startsWith("https://")
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(EchoShapes.card)
                            .background(exploreCardFill())
                            .padding(GxTokens.Spacing.s12),
                        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                    ) {
                        Text(
                            text = if (jamActive) "Switch room to web link" else "Watch a link together",
                            style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                            color = GravitTextSecondaryAccessible
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GravitTextField(
                                value = linkDraft,
                                onValueChange = { linkDraft = it },
                                placeholder = "Paste YouTube, Instagram, or video URL…",
                                fillColor = libraryInnerFill(),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("together_link_field")
                            )
                        GravitPillButton(
                            text = if (jamActive) "Switch" else "Watch",
                            primary = looksValid,
                            modifier = Modifier
                                .graphicsLayer { alpha = if (looksValid) 1f else 0.45f }
                                .testTag("together_link_watch_button"),
                            onClick = {
                                if (looksValid) {
                                    val target = trimmed
                                    linkDraft = ""
                                    onStartJamLink(target)
                                }
                            }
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
                fillColor = exploreCardFill(),
                borderColor = exploreCardBorder(),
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
                fillColor = exploreCardFill(),
                borderColor = exploreCardBorder(),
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
                fillColor = exploreCardFill(),
                borderColor = exploreCardBorder(),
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
                            color = libraryCardDividerColor()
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
                Column(modifier = Modifier.fillMaxWidth()) {
                    GravitVideoRow(
                        video = video,
                        isFavorite = video.uri.toString() in favoriteUris,
                        screenMargin = screenMargin,
                        endMargin = GxTokens.Spacing.s6,
                        inCard = false,
                        onClick = { onPlayVideo(video) },
                        onToggleFavorite = { onToggleFavorite(video) },
                        onShare = { onShareVideo(video) },
                        onShowInfo = { onShowVideoInfo(video) },
                        onMoveToPrivate = { onMoveToPrivateFolder(video) },
                        onDelete = { onDeleteVideo(video) }
                    )
                    if (idx < videos.lastIndex) {
                        Spacer(Modifier.height(GxTokens.Spacing.s10))
                    }
                }
            }
        }

        LibraryViewMode.GRID -> {
            val spacing = GxTokens.Spacing.s12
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
private fun SectionTitleRow(title: String, meta: String? = null, screenMargin: Dp) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = screenMargin + 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = Echo.type.title3,
            color = Echo.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() }
        )
        if (!meta.isNullOrBlank()) {
            Spacer(Modifier.width(Echo.spacing.s2))
            Text(
                text = meta,
                style = Echo.type.caption1.tabularFigures().copy(fontWeight = FontWeight.SemiBold),
                color = Echo.colors.accent
            )
        }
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
    GravitBentoCard(
        fillColor = exploreCardFill(),
        borderColor = exploreCardBorder(),
        cornerRadius = Echo.radius.r16,
        modifier = Modifier.padding(horizontal = screenMargin)
    ) {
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
                    .background(libraryInnerFill()),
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

private fun sortOrderIcon(order: SortOrder): ImageVector = when (order) {
    SortOrder.TITLE -> Icons.Outlined.SortByAlpha
    SortOrder.DATE -> Icons.Outlined.CalendarToday
    SortOrder.SIZE -> Icons.Outlined.DataUsage
    SortOrder.DURATION -> Icons.Outlined.Timer
}

private fun categoryIcon(cat: LibraryCategory, selected: Boolean): ImageVector = when (cat) {
    LibraryCategory.ALL -> Icons.Outlined.VideoLibrary
    LibraryCategory.WATCHING -> Icons.Outlined.PlayCircle
    LibraryCategory.FAVORITES -> if (selected) Icons.Filled.Star else Icons.Filled.StarBorder
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun LibraryFilterSheet(
    selectedCategory: LibraryCategory,
    continueWatchingCount: Int,
    viewMode: LibraryViewMode,
    sortOrder: SortOrder,
    sortReversed: Boolean,
    foldersFirst: Boolean,
    volumes: List<StorageVolumeSummary>,
    selectedVolumeRoot: String?,
    onSelectCategory: (LibraryCategory) -> Unit,
    onChangeViewMode: (LibraryViewMode) -> Unit,
    onChangeSort: (SortOrder) -> Unit,
    onToggleSortDirection: () -> Unit,
    onToggleFoldersFirst: () -> Unit,
    onSelectVolumeRoot: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    val hasActiveFilter = selectedCategory != LibraryCategory.ALL || selectedVolumeRoot != null
    val (asc, desc) = sortOrder.directionLabels()
    val dirLabel = if (sortReversed) desc else asc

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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
                ) {
                    if (hasActiveFilter) {
                        Row(
                            modifier = Modifier
                                .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                                .clip(CircleShape)
                                .background(GravitElevated)
                                .semantics {
                                    role = Role.Button
                                    contentDescription = "Reset filters"
                                }
                                .clickable {
                                    onSelectCategory(LibraryCategory.ALL)
                                    onSelectVolumeRoot(null)
                                }
                                .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s6),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.RestartAlt,
                                contentDescription = null,
                                tint = GravitTextPrimary,
                                modifier = Modifier.size(GxTokens.Size.iconSmall)
                            )
                            Text(
                                text = "Reset",
                                style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                                color = GravitTextPrimary
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(GxTokens.Size.touchTargetAndroid)
                            .clip(CircleShape)
                            .semantics {
                                role = Role.Button
                                contentDescription = "Close"
                            }
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = null,
                            tint = GravitTextSecondaryAccessible,
                            modifier = Modifier.size(GxTokens.Size.iconStandard)
                        )
                    }
                }
            }

            // Filter (3 clean labeled pills: All, Watching, Favorites)
            Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                Text(
                    "Filter",
                    style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                    color = GravitTextSecondaryAccessible
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8),
                    verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    LibraryCategory.entries.forEach { cat ->
                        val isSelected = selectedCategory == cat
                        val pillLabel = if (cat == LibraryCategory.WATCHING && continueWatchingCount > 0) {
                            "${cat.label} ($continueWatchingCount)"
                        } else {
                            cat.label
                        }
                        SheetFilterPill(
                            label = pillLabel,
                            icon = categoryIcon(cat, isSelected),
                            selected = isSelected,
                            modifier = Modifier.testTag("library_filter_option_${cat.name.lowercase()}"),
                            onClick = { onSelectCategory(cat) }
                        )
                    }
                }
            }

            // Sort (4 clean labeled options + labeled direction toggle)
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
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                            .clip(CircleShape)
                            .background(GravitElevated)
                            .semantics {
                                role = Role.Button
                                contentDescription = "Sort direction: $dirLabel"
                            }
                            .clickable(onClick = onToggleSortDirection)
                            .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s6),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                    ) {
                        Icon(
                            imageVector = if (sortReversed) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                            contentDescription = null,
                            tint = GravitTextPrimary,
                            modifier = Modifier.size(GxTokens.Size.iconSmall)
                        )
                        Text(
                            text = dirLabel,
                            style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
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
                            icon = sortOrderIcon(order),
                            selected = order == sortOrder,
                            modifier = Modifier.testTag("library_sort_option_${order.name.lowercase()}"),
                            onClick = { onChangeSort(order) }
                        )
                    }
                }
            }

            // View (List / Grid segmented pill)
            Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                Text(
                    "View",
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
                    iconsOnly = false,
                    selectedIndex = layoutEntries.indexOfFirst { it.first == viewMode }.coerceAtLeast(0),
                    onSelect = { idx -> onChangeViewMode(layoutEntries[idx].first) }
                )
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
                        SheetFilterPill(
                            label = "All storage",
                            icon = Icons.Outlined.SelectAll,
                            selected = selectedVolumeRoot == null
                        ) {
                            onSelectVolumeRoot(null)
                        }
                        volumes.forEach { vol ->
                            SheetFilterPill(
                                label = "${vol.label} (${vol.videoCount})",
                                icon = Icons.Outlined.Storage,
                                selected = selectedVolumeRoot == vol.rootPath
                            ) {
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Folder,
                            contentDescription = null,
                            tint = Echo.colors.accent,
                            modifier = Modifier.size(GxTokens.Size.iconStandard)
                        )
                        Text("Show folders first", style = GxType.Body, color = GravitTextPrimary)
                    }
                    GravitMonochromeSwitch(checked = foldersFirst, onCheckedChange = { onToggleFoldersFirst() })
                }
            }

            Spacer(Modifier.height(GxTokens.Spacing.s12))
        }
    }
}

@Composable
private fun SheetFilterPill(
    label: String,
    selected: Boolean,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
            .clip(RoundedCornerShape(GxTokens.Radius.chip))
            .background(if (selected) GravitPillFill else GravitElevated)
            .semantics {
                this.selected = selected
                role = Role.Button
            }
            .clickable(onClick = onClick)
            .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) GravitPillText else GravitTextPrimary,
                modifier = Modifier.size(GxTokens.Size.iconSmall)
            )
        }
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
    onOpenFile: () -> Unit,
    onOpenStream: () -> Unit,
    onOpenDownloader: () -> Unit,
    onOpenStatusSaver: () -> Unit,
    onNewFolder: () -> Unit,
    onPlayDemoReel: () -> Unit,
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
                    icon = Icons.Default.Download,
                    title = "Link Downloader",
                    subtitle = "Save videos or audio from YouTube, IG, TikTok & more",
                    onClick = onOpenDownloader
                )
                HorizontalDivider(
                    modifier = Modifier.padding(start = GxTokens.Spacing.separatorInset),
                    thickness = GxTokens.Spacing.hairline,
                    color = GravitBorderSubtle
                )
                GravitActionRow(
                    icon = Icons.Default.Visibility,
                    title = "Status Saver",
                    subtitle = "Save WhatsApp statuses & uncover hidden media",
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
    GravitNavBackButton(
        onClick = onClick,
        contentDescription = label
    )
}

@Composable
private fun GravitContinueCard(video: VideoItem, onClick: () -> Unit) {
    val echo = Echo.colors
    val hasDuration = video.durationMs > 0L
    val progress = if (hasDuration) {
        (video.resumePositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0.05f, 1f)
    } else 0.18f
    val remainingMs = (video.durationMs - video.resumePositionMs).coerceAtLeast(0L)

    GravitBentoCard(
        fillColor = exploreCardFill(),
        borderColor = exploreCardBorder(),
        cornerRadius = Echo.radius.r16,
        modifier = Modifier
            .width(212.dp)
            .semantics { role = Role.Button }
            .gravitPressScale(pressedScale = 0.97f, enableHaptic = true, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(EchoShapes.squircleTop(Echo.radius.r16))
        ) {
            AppleVideoThumbnail(
                uri = video.uri,
                shape = EchoShapes.squircleTop(Echo.radius.r16),
                showPlayIconOnEmpty = true,
                showBorder = false,
                placeholderColor = libraryInnerFill(),
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                GxTokens.Colors.VideoHud.scrimBottom.copy(alpha = 0.55f)
                            )
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(horizontal = 8.dp, vertical = 8.dp)
                    .clip(EchoShapes.badge)
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = if (hasDuration) "${formatTimeMs(remainingMs)} left" else formatTimeMs(video.resumePositionMs),
                    style = Echo.type.caption2.tabularFigures(),
                    color = Color.White
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(GxTokens.Size.progressBar)
                    .background(Color.White.copy(alpha = 0.20f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .fillMaxHeight()
                        .background(echo.accent)
                )
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = video.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = Echo.type.subhead.copy(fontWeight = FontWeight.SemiBold),
                color = echo.textPrimary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${video.folderName} · ${video.resolutionLabel}",
                    style = Echo.type.caption1,
                    color = echo.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (hasDuration) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = formatTimeMs(video.durationMs),
                        style = Echo.type.caption1.tabularFigures(),
                        color = echo.textSecondary,
                        maxLines = 1
                    )
                }
            }
        }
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

    GravitBentoCard(
        fillColor = exploreCardFill(),
        borderColor = exploreCardBorder(),
        cornerRadius = Echo.radius.r16,
        modifier = Modifier
            .width(200.dp)
            .semantics { role = Role.Button }
            .gravitPressScale(pressedScale = 0.97f, enableHaptic = true, onClick = onClick)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(EchoShapes.squircleTop(Echo.radius.r16))
            ) {
                AppleVideoThumbnail(
                    uri = video.uri,
                    shape = EchoShapes.squircleTop(Echo.radius.r16),
                    showPlayIconOnEmpty = false,
                    showBorder = false,
                    placeholderColor = libraryInnerFill(),
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, GxTokens.Colors.VideoHud.scrimBottom.copy(alpha = 0.45f))
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(GxTokens.Spacing.s32)
                        .clip(CircleShape)
                        .background(GxTokens.Colors.VideoHud.glass),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = GxTokens.Colors.VideoHud.text,
                        modifier = Modifier.size(GxTokens.Size.iconMedium)
                    )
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
                        style = GxType.Caption.merge(GravitMonoStyle),
                        color = GxTokens.Colors.VideoHud.text
                    )
                }
                if (hasProgress) {
                    ExploreThumbProgressBar(
                        progress = progress,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s10),
                verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s2)
            ) {
                Text(
                    text = video.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                    color = GravitTextPrimary
                )
                Text(
                    text = "${video.resolutionLabel} · ${formatSize(video.sizeBytes)}",
                    style = GxType.Footnote,
                    color = GravitTextSecondaryAccessible,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun GravitDirectoryRow(
    title: String,
    subtitle: String,
    hasNew: Boolean,
    selected: Boolean = false,
    selectionMode: Boolean = false,
    showDivider: Boolean = true,
    screenMargin: Dp,
    onLongPress: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val echo = Echo.colors
    val iconShape = SquircleShape(12.dp)
    val iconWellSize = 46.dp
    val iconGap = 14.dp
    val wellBg = when {
        selected -> echo.accent
        echo.isDark -> Color(0xFF151519)
        else -> echo.fill
    }
    val wellBorder = when {
        selected -> Color.Transparent
        echo.isDark -> Color(0x16FFFFFF)
        else -> Color.Transparent
    }
    val iconTint = if (selected) echo.onAccent else echo.accent

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (selected) Modifier.background(echo.accentFill) else Modifier
            )
            .gravitPressScale(pressedScale = 0.985f, onLongPress = onLongPress, onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 68.dp)
                .padding(horizontal = screenMargin, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(iconWellSize)
                    .clip(iconShape)
                    .background(wellBg)
                    .border(Echo.spacing.hairline, wellBorder, iconShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (selected) Icons.Default.Check else Icons.Rounded.Folder,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.width(iconGap))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Text(
                        text = title,
                        style = Echo.type.body.copy(fontWeight = FontWeight.Medium),
                        color = if (selected) echo.accent else echo.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (hasNew) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(echo.accent)
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    style = Echo.type.footnote.tabularFigures(),
                    color = echo.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(10.dp))
            if (selectionMode) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (selected) echo.accent else Color.Transparent)
                        .border(
                            width = 1.5.dp,
                            color = if (selected) echo.accent else echo.textTertiary,
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (selected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = echo.onAccent,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            } else {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = echo.textTertiary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        if (showDivider) {
            EchoDivider(leadingInset = screenMargin + iconWellSize + iconGap)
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
    screenMargin: Dp,
    endMargin: Dp = 8.dp,
    inCard: Boolean = false,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShare: () -> Unit,
    onShowInfo: () -> Unit,
    onMoveToPrivate: () -> Unit = {},
    onDelete: () -> Unit
) {
    val echo = Echo.colors
    var menuOpen by remember { mutableStateOf(false) }
    val hasProgress = video.durationMs > 0L && video.resumePositionMs > 1000L
    val progress = if (hasProgress) {
        (video.resumePositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0.04f, 1f)
    } else 0f
    val watchedPct = if (hasProgress) {
        ((video.resumePositionMs.toFloat() / video.durationMs.toFloat()) * 100f).roundToInt().coerceIn(1, 99)
    } else 0
    val remainingMs = (video.durationMs - video.resumePositionMs).coerceAtLeast(0L)

    val rowContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = Echo.spacing.rowMinHeight)
                .testTag("library_video_item")
                .gravitPressScale(pressedScale = 0.985f, enableHaptic = true, onClick = onClick)
                .padding(
                    start = if (inCard) screenMargin else GxTokens.Spacing.s12,
                    end = if (inCard) endMargin else GxTokens.Spacing.s4,
                    top = 10.dp,
                    bottom = 10.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(Echo.spacing.thumbRowW)
                    .height(Echo.spacing.thumbRowH)
                    .clip(EchoShapes.thumb)
            ) {
                AppleVideoThumbnail(
                    uri = video.uri,
                    shape = EchoShapes.thumb,
                    showBorder = false,
                    placeholderColor = libraryInnerFill(),
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(
                            start = 4.dp,
                            end = 4.dp,
                            top = 4.dp,
                            bottom = if (hasProgress) 6.dp else 4.dp
                        )
                        .clip(EchoShapes.badge)
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = if (hasProgress) "${watchedPct}%" else formatTimeMs(video.durationMs),
                        style = Echo.type.caption2.tabularFigures(),
                        color = Color.White
                    )
                }
                if (hasProgress) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(GxTokens.Size.progressBar)
                            .background(Color.White.copy(alpha = 0.20f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .fillMaxHeight()
                                .background(echo.accent)
                        )
                    }
                }
            }
            Spacer(Modifier.width(Echo.spacing.rowArtGap))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = video.title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = Echo.type.callout.copy(fontWeight = FontWeight.Medium),
                    color = echo.textPrimary
                )
                Spacer(Modifier.height(3.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val line = if (hasProgress) {
                        "${formatTimeMs(remainingMs)} left · ${video.resolutionLabel} · ${formatSize(video.sizeBytes)}"
                    } else {
                        "${video.resolutionLabel} · ${formatSize(video.sizeBytes)}"
                    }
                    Text(
                        text = line,
                        style = Echo.type.footnote.tabularFigures(),
                        color = echo.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (video.subtitleUri != null) {
                        Icon(
                            imageVector = Icons.Default.ClosedCaption,
                            contentDescription = "Subtitles available",
                            tint = echo.textSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isFavorite) {
                    Box(
                        modifier = Modifier
                            .size(Echo.spacing.minHitArea)
                            .clip(CircleShape)
                            .gravitPressScale(pressedScale = 0.88f, enableHaptic = true, onClick = onToggleFavorite),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = "Remove favorite",
                            tint = echo.accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Box {
                    Box(
                        modifier = Modifier
                            .size(Echo.spacing.minHitArea)
                            .clip(CircleShape)
                            .clickable { menuOpen = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.MoreHoriz, contentDescription = "More actions", tint = echo.textSecondary, modifier = Modifier.size(20.dp))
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

    if (inCard) {
        rowContent()
    } else {
        GravitBentoCard(
            fillColor = exploreCardFill(),
            borderColor = exploreCardBorder(),
            cornerRadius = Echo.radius.r16,
            modifier = Modifier.padding(horizontal = screenMargin)
        ) {
            rowContent()
        }
    }
}

@Composable
private fun GravitVideoGridCard(
    video: VideoItem,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShare: () -> Unit,
    onShowInfo: () -> Unit,
    onMoveToPrivate: () -> Unit = {},
    onDelete: () -> Unit
) {
    val echo = Echo.colors
    var menuOpen by remember { mutableStateOf(false) }
    val hasProgress = video.durationMs > 0L && video.resumePositionMs > 1000L
    val progress = if (hasProgress) {
        (video.resumePositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0.04f, 1f)
    } else 0f
    val barFill = echo.accent

    GravitBentoCard(
        fillColor = exploreCardFill(),
        borderColor = exploreCardBorder(),
        cornerRadius = Echo.radius.r16,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("library_video_item")
            .gravitPressScale(pressedScale = 0.97f, enableHaptic = true, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(EchoShapes.squircleTop(Echo.radius.r16))
        ) {
            AppleVideoThumbnail(
                uri = video.uri,
                shape = EchoShapes.squircleTop(Echo.radius.r16),
                showBorder = false,
                placeholderColor = libraryInnerFill(),
                iconSize = GxTokens.Size.iconStandard,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                GxTokens.Colors.VideoHud.scrimBottom.copy(alpha = 0.50f)
                            )
                        )
                    )
            )
            if (isFavorite) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .size(GxTokens.Size.touchTargetAndroid)
                        .clip(CircleShape)
                        .clickable(onClick = onToggleFavorite),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(GxTokens.Size.jamAvatar)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.68f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = "Remove favorite",
                            tint = Color.White,
                            modifier = Modifier.size(GxTokens.Size.iconSmall)
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(
                        start = GxTokens.Spacing.s6,
                        end = GxTokens.Spacing.s6,
                        top = GxTokens.Spacing.s6,
                        bottom = if (hasProgress) GxTokens.Spacing.s8 else GxTokens.Spacing.s6
                    )
                    .clip(EchoShapes.badge)
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = GxTokens.Spacing.s6, vertical = GxTokens.Spacing.s2)
            ) {
                Text(
                    text = formatTimeMs(video.durationMs),
                    style = Echo.type.caption2.tabularFigures(),
                    color = Color.White
                )
            }
            if (hasProgress) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(GxTokens.Size.progressBar)
                        .background(Color.White.copy(alpha = 0.20f))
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
                .padding(start = GxTokens.Spacing.s12, end = GxTokens.Spacing.s2, top = GxTokens.Spacing.s8, bottom = GxTokens.Spacing.s10),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = video.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = Echo.type.subhead.copy(fontWeight = FontWeight.SemiBold),
                    color = echo.textPrimary
                )
                Spacer(Modifier.height(GxTokens.Spacing.s2))
                Text(
                    text = if (hasProgress) {
                        "${formatTimeMs(remainingMs)} left · ${video.resolutionLabel}"
                    } else {
                        "${video.resolutionLabel} · ${formatSize(video.sizeBytes)}"
                    },
                    style = Echo.type.caption1.tabularFigures(),
                    color = echo.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box {
                Box(
                    modifier = Modifier
                        .size(GxTokens.Size.touchTargetAndroid)
                        .clip(CircleShape)
                        .clickable { menuOpen = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.MoreHoriz, contentDescription = "More actions", tint = echo.textSecondary, modifier = Modifier.size(20.dp))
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

private data class NavBarQuickAction(
    val key: String,
    val icon: ImageVector,
    val contentDescription: String,
    val highlighted: Boolean,
    val onClick: () -> Unit
)

@Composable
private fun GxFloatingBottomNav(
    tabs: List<LibraryRootTab>,
    selectedTab: LibraryRootTab,
    currentPage: Int,
    currentPageOffsetFraction: Float,
    isPagerScrolling: Boolean,
    isTogetherOpen: Boolean,
    quickAction: NavBarQuickAction,
    reduceMotion: Boolean,
    onSelectTab: (LibraryRootTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = GravitIsDark
    val reduceTransparency = rememberReduceTransparency()
    val haptic = LocalHapticFeedback.current
    val currentTabs by rememberUpdatedState(tabs)
    val currentSelectedTab by rememberUpdatedState(selectedTab)
    val currentOnSelectTab by rememberUpdatedState(onSelectTab)
    val maxIdx = (tabs.size - 1).coerceAtLeast(0)
    val pagerProgress = (currentPage + currentPageOffsetFraction).coerceIn(0f, maxIdx.toFloat())

    var isDragging by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableFloatStateOf(pagerProgress) }
    var lastHapticIdx by remember { mutableIntStateOf(currentPage.coerceIn(0, maxIdx)) }

    val targetPos = if (isDragging) dragPosition else pagerProgress
    val animatedPosition by animateFloatAsState(
        targetValue = targetPos,
        animationSpec = if (reduceMotion || isDragging || isPagerScrolling) snap() else GravitMotion.uiSpring(),
        label = "floatingNavPos"
    )
    val pillAlpha by animateFloatAsState(
        targetValue = if (isTogetherOpen) 0f else 1f,
        animationSpec = if (reduceMotion) snap() else GravitMotion.fadeSpec(),
        label = "floatingNavPillAlpha"
    )
    val dragPillScale by animateFloatAsState(
        targetValue = if (isDragging && !reduceMotion) 1.03f else 1f,
        animationSpec = if (reduceMotion) snap() else GravitMotion.microSpring(),
        label = "floatingNavDragScale"
    )

    val echo = Echo.colors
    val dockShape = EchoShapes.pill
    val isMonoAccent = echo.accent == Color(0xFFF5F5F7) || echo.accent == Color(0xFF1D1D1F)
    val activePillFill = when {
        echo.isDark && isMonoAccent -> Color(0x26FFFFFF)
        echo.isDark -> echo.accent.copy(alpha = 0.20f)
        else -> echo.accentFill
    }
    val activePillBorder = when {
        echo.isDark && isMonoAccent -> Color(0x1EFFFFFF)
        echo.isDark -> echo.accent.copy(alpha = 0.34f)
        else -> Color.Transparent
    }
    val activeContentTint = echo.accent
    val inactiveTint = if (isDark) Color(0xFF8C8C96) else echo.textSecondary
    val dockHeight = GxTokens.Size.floatingDockHeight - GxTokens.Spacing.s4

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s3, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .weight(1f, fill = false)
                .widthIn(max = 316.dp)
                .fillMaxWidth()
                .defaultMinSize(minHeight = dockHeight)
                .echoChromeShadow(dockShape, elevation = 14.dp)
                .echoMaterial(
                    kind = EchoMaterialKind.Chrome,
                    shape = dockShape,
                    edge = EchoMaterialEdge.Full
                )
                .padding(GxTokens.Spacing.s4)
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(GxTokens.Size.floatingDockHeight - GxTokens.Spacing.s10)
                    .pointerInput(tabs.size) {
                        detectHorizontalDragGestures(
                            onDragStart = {
                                isDragging = true
                                val startIdx = currentTabs.indexOf(currentSelectedTab).let {
                                    if (it >= 0) it else currentPage.coerceIn(0, maxIdx)
                                }
                                dragPosition = startIdx.toFloat()
                                lastHapticIdx = startIdx
                            },
                            onDragEnd = {
                                val targetIdx = dragPosition.roundToInt().coerceIn(0, maxIdx)
                                isDragging = false
                                val target = currentTabs.getOrNull(targetIdx)
                                if (target != null && target != currentSelectedTab) {
                                    currentOnSelectTab(target)
                                }
                            },
                            onDragCancel = {
                                isDragging = false
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                val slotWidth = (size.width.toFloat() / currentTabs.size.coerceAtLeast(1)).coerceAtLeast(1f)
                                dragPosition = (dragPosition + dragAmount / slotWidth).coerceIn(0f, maxIdx.toFloat())
                                val snapped = dragPosition.roundToInt().coerceIn(0, maxIdx)
                                if (snapped != lastHapticIdx) {
                                    lastHapticIdx = snapped
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                        )
                    }
            ) {
                val tabWidth = maxWidth / tabs.size.coerceAtLeast(1)

                if (pillAlpha > 0.01f) {
                    Box(
                        modifier = Modifier
                            .offset { IntOffset((tabWidth * animatedPosition).roundToPx(), 0) }
                            .width(tabWidth)
                            .fillMaxHeight()
                            .graphicsLayer {
                                alpha = pillAlpha
                                scaleX = dragPillScale
                                scaleY = dragPillScale
                            }
                            .clip(dockShape)
                            .background(activePillFill)
                            .then(
                                if (activePillBorder != Color.Transparent) {
                                    Modifier.border(Echo.spacing.hairline, activePillBorder, dockShape)
                                } else {
                                    Modifier
                                }
                            )
                    )
                }

                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    tabs.forEachIndexed { idx, tab ->
                        val interactionSource = remember { MutableInteractionSource() }
                        val isPressed by interactionSource.collectIsPressedAsState()
                        val isSelected = !isTogetherOpen && selectedTab == tab
                        val proximity = if (isTogetherOpen) {
                            0f
                        } else {
                            (1f - abs(animatedPosition - idx)).coerceIn(0f, 1f)
                        }
                        val isActiveVisual = !isTogetherOpen && (if (isDragging || isPagerScrolling) {
                            proximity >= 0.5f
                        } else {
                            isSelected
                        })
                        val contentColor = lerp(inactiveTint, activeContentTint, proximity)

                        val pressScale by animateFloatAsState(
                            targetValue = if (isPressed && !reduceMotion) 0.94f else 1f,
                            animationSpec = if (reduceMotion) snap() else GravitMotion.microSpring(),
                            label = "floatingNavPress$idx"
                        )
                        val iconScale by animateFloatAsState(
                            targetValue = if (isActiveVisual && !reduceMotion) 1.06f else 1f,
                            animationSpec = if (reduceMotion) snap() else GravitMotion.microSpring(),
                            label = "floatingNavIconScale$idx"
                        )

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                                .testTag("tab_${tab.name.lowercase()}")
                                .clip(dockShape)
                                .gxDpadFocusable(dockShape)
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
                            Icon(
                                imageVector = if (isActiveVisual) tab.selectedIcon else tab.unselectedIcon,
                                contentDescription = null,
                                tint = contentColor,
                                modifier = Modifier
                                    .size(GxTokens.Size.iconMedium)
                                    .graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                    }
                            )
                            Spacer(Modifier.height(GxTokens.Spacing.s2))
                            Text(
                                text = tab.label,
                                style = GxType.Caption.copy(
                                    fontWeight = if (isActiveVisual) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = contentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        val actionFill = when {
            quickAction.highlighted -> echo.accent
            echo.isDark -> Color(0xFF141418)
            else -> echo.surfaceRaised
        }
        val actionInk = if (quickAction.highlighted) echo.onAccent else echo.textPrimary
        val actionBorder = when {
            quickAction.highlighted -> echo.accent
            echo.isDark -> Color(0x20FFFFFF)
            else -> echo.separator.copy(alpha = 0.45f)
        }
        Box(
            modifier = Modifier
                .size(dockHeight)
                .defaultMinSize(
                    minWidth = GxTokens.Size.touchTargetAndroid,
                    minHeight = GxTokens.Size.touchTargetAndroid
                )
                .echoChromeShadow(CircleShape, elevation = 12.dp)
                .clip(CircleShape)
                .background(actionFill)
                .border(Echo.spacing.hairline, actionBorder, CircleShape)
                .testTag("nav_bottom_action_button")
                .gxDpadFocusable(CircleShape)
                .semantics {
                    role = Role.Button
                    contentDescription = quickAction.contentDescription
                }
                .gravitPressScale(pressedScale = 0.92f, enableHaptic = true, onClick = quickAction.onClick),
            contentAlignment = Alignment.Center
        ) {
            AnimatedContent(
                targetState = quickAction,
                contentKey = { "${it.key}_${it.highlighted}" },
                transitionSpec = {
                    if (reduceMotion) {
                        fadeIn(snap()) togetherWith fadeOut(snap())
                    } else {
                        fadeIn(GravitMotion.fadeSpec()) togetherWith fadeOut(GravitMotion.fadeSpec())
                    }
                },
                label = "bottomQuickActionMorph"
            ) { targetAction ->
                Icon(
                    imageVector = targetAction.icon,
                    contentDescription = null,
                    tint = actionInk,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

private fun formatSize(bytes: Long): String {
    if (bytes <= 0L) return "Stream"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        String.format(Locale.US, "%.1f GB", mb / 1024.0)
    } else {
        String.format(Locale.US, "%.1f MB", mb)
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1.0) return "$bytes B"
    val mb = kb / 1024.0
    if (mb < 1.0) return String.format(Locale.US, "%.0f KB", kb)
    val gb = mb / 1024.0
    return if (gb >= 1.0) {
        String.format(Locale.US, "%.1f GB", gb)
    } else {
        String.format(Locale.US, "%.1f MB", mb)
    }
}

private fun formatExplorerDate(sec: Long): String {
    if (sec <= 0L) return ""
    return runCatching {
        SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(sec * 1000L))
    }.getOrDefault("")
}

private enum class ExplorerKindFilter(val label: String) {
    ALL("All"),
    FOLDERS("Folders"),
    VIDEOS("Videos"),
    AUDIO("Audio"),
    IMAGES("Images"),
    DOCS("Docs & Other")
}

@Composable
private fun NetworkStreamPageContent(
    urlText: String,
    uaText: String,
    recentStreams: List<String>,
    isResolving: Boolean,
    errorMessage: String?,
    screenMargin: Dp,
    onUrlChange: (String) -> Unit,
    onUaChange: (String) -> Unit,
    onPlayStream: () -> Unit,
    onDetectPlaylist: () -> Unit,
    onDownloadLink: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val normalizedPreview = remember(urlText) { PlaylistLinkDetector.normalizeStreamUrl(urlText) }
    val detectedKind = remember(normalizedPreview) { normalizedPreview?.let { PlaylistLinkDetector.classifyUrl(it) } }
    val cardFill = exploreCardFill()
    val ready = normalizedPreview != null && !isResolving

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = screenMargin, vertical = GxTokens.Spacing.s8),
        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
    ) {
        GravitBentoCard(
            fillColor = cardFill,
            borderColor = exploreCardBorder(),
            cornerRadius = Echo.radius.r16
        ) {
            Column(
                modifier = Modifier.padding(GxTokens.Spacing.s14),
                verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Stream URL",
                        style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                        color = GravitTextSecondaryAccessible
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                                .clip(CircleShape)
                                .clickable {
                                    val clip = clipboard.getText()?.text.orEmpty()
                                    if (clip.isNotBlank()) onUrlChange(clip)
                                }
                                .padding(horizontal = GxTokens.Spacing.s10),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentPaste,
                                    contentDescription = "Paste stream URL",
                                    tint = GravitTextPrimary,
                                    modifier = Modifier.size(GxTokens.Size.iconTiny)
                                )
                                Text(
                                    text = "Paste",
                                    style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                                    color = GravitTextPrimary
                                )
                            }
                        }
                        if (urlText.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                                    .clip(CircleShape)
                                    .clickable { onUrlChange("") }
                                    .padding(horizontal = GxTokens.Spacing.s10),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Clear",
                                    style = GxType.Caption.copy(fontWeight = FontWeight.Medium),
                                    color = GravitTextSecondaryAccessible
                                )
                            }
                        }
                    }
                }
                GravitTextField(
                    value = urlText,
                    onValueChange = onUrlChange,
                    placeholder = "https://example.com/video.m3u8",
                    leadingIcon = Icons.Default.Link,
                    fillColor = libraryInnerFill(),
                    modifier = Modifier.testTag("network_stream_url_input")
                )
                if (normalizedPreview != null && detectedKind != null) {
                    val badgeLabel = when {
                        normalizedPreview.startsWith("rtsp://", ignoreCase = true) -> "RTSP stream"
                        normalizedPreview.startsWith("rtmp://", ignoreCase = true) -> "RTMP stream"
                        normalizedPreview.startsWith("udp://", ignoreCase = true) -> "UDP stream"
                        else -> detectedKind.label
                    }
                    Text(
                        text = "Detected: $badgeLabel",
                        style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                        color = GravitTextPrimary
                    )
                } else if (urlText.isNotBlank()) {
                    Text(
                        text = "Enter a valid stream URL (http, https, rtsp, rtmp, or domain/path)",
                        style = GxType.Caption,
                        color = GravitSystemRed
                    )
                }

                if (!errorMessage.isNullOrBlank()) {
                    GravitBentoCard(
                        fillColor = GravitElevated,
                        borderColor = GravitSystemRed.copy(alpha = 0.45f)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(GxTokens.Spacing.s12),
                            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                        ) {
                            Text(
                                text = errorMessage,
                                style = GxType.Footnote,
                                color = GravitSystemRed
                            )
                            GravitPillButton(
                                text = "Open in Downloader",
                                icon = Icons.Outlined.Download,
                                primary = false,
                                onClick = onDetectPlaylist
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isResolving) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                                .clip(CircleShape)
                                .background(GravitPillFill)
                                .padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s10),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(
                                color = GravitPillText,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(GxTokens.Size.iconSmall)
                            )
                            Spacer(Modifier.width(GxTokens.Spacing.s8))
                            Text(
                                text = "Resolving stream…",
                                style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                                color = GravitPillText
                            )
                        }
                    } else {
                        GravitPillButton(
                            text = "Play stream",
                            icon = Icons.Default.PlayArrow,
                            primary = ready,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("network_stream_play_button"),
                            onClick = onPlayStream
                        )
                    }
                }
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
                    recentStreams.take(8).forEach { prevUrl ->
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                                .clip(CircleShape)
                                .background(cardFill)
                                .gravitPressScale(pressedScale = 0.96f, enableHaptic = true) { onUrlChange(prevUrl) }
                                .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s8),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = formatStreamPillLabel(prevUrl),
                                style = GxType.Footnote,
                                color = GravitTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 200.dp)
                            )
                        }
                    }
                }
            }
        }

        GravitBentoCard(
            fillColor = cardFill,
            borderColor = exploreCardBorder(),
            cornerRadius = Echo.radius.r16
        ) {
            Column(
                modifier = Modifier.padding(GxTokens.Spacing.s14),
                verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
            ) {
                Text(
                    "Custom User-Agent",
                    style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                    color = GravitTextSecondaryAccessible
                )
                GravitTextField(
                    value = uaText,
                    onValueChange = onUaChange,
                    placeholder = "GXPlayer/${BuildConfig.VERSION_NAME} (Android)",
                    fillColor = libraryInnerFill(),
                    modifier = Modifier.testTag("network_stream_ua_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
                ) {
                    GravitPillButton(
                        text = "Detect Playlist",
                        icon = Icons.Outlined.Search,
                        primary = false,
                        modifier = Modifier.weight(1f),
                        onClick = { if (urlText.isNotBlank()) onDetectPlaylist() }
                    )
                    GravitPillButton(
                        text = "Download",
                        icon = Icons.Outlined.Download,
                        primary = false,
                        modifier = Modifier.weight(1f),
                        onClick = { if (urlText.isNotBlank()) onDownloadLink() }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StorageExplorerPageContent(
    rootPath: String,
    rootLabel: String,
    currentPath: String,
    showHidden: Boolean,
    hasAllFilesAccess: Boolean,
    videos: List<VideoItem>,
    screenMargin: Dp,
    onCurrentPathChange: (String) -> Unit,
    onToggleHidden: () -> Unit,
    onRequestAllFilesAccess: () -> Unit,
    onBrowseDirectory: (String, Boolean) -> ExplorerDirectorySnapshot,
    onOpenFile: (ExplorerFileItem, List<VideoItem>) -> Unit,
    onShareFile: (ExplorerFileItem) -> Unit,
    onDeleteFile: (ExplorerFileItem) -> Unit,
    onOpenSystemPicker: () -> Unit,
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    val cleanRoot = remember(rootPath) { rootPath.trimEnd('/').ifBlank { "/" } }
    val normalizedCurrentPath = remember(currentPath, cleanRoot) { currentPath.trimEnd('/').ifBlank { cleanRoot } }
    var filterQuery by remember { mutableStateOf("") }
    var kindFilter by remember { mutableStateOf(ExplorerKindFilter.ALL) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var inspectedFile by remember { mutableStateOf<ExplorerFileItem?>(null) }
    val cardFill = exploreCardFill()

    val snapshot by produceState(
        initialValue = ExplorerDirectorySnapshot(
            dirPath = normalizedCurrentPath,
            subfolders = emptyList(),
            files = emptyList(),
            isReadable = true,
            totalEntries = 0
        ),
        normalizedCurrentPath,
        showHidden,
        hasAllFilesAccess,
        videos,
        refreshTick
    ) {
        value = withContext(Dispatchers.IO) {
            onBrowseDirectory(normalizedCurrentPath, showHidden)
        }
    }

    val filteredSubfolders = remember(snapshot.subfolders, filterQuery, kindFilter) {
        if (kindFilter != ExplorerKindFilter.ALL && kindFilter != ExplorerKindFilter.FOLDERS) {
            emptyList()
        } else if (filterQuery.isBlank()) {
            snapshot.subfolders
        } else {
            snapshot.subfolders.filter { it.name.contains(filterQuery, ignoreCase = true) }
        }
    }

    val filteredFiles = remember(snapshot.files, filterQuery, kindFilter) {
        val byKind = when (kindFilter) {
            ExplorerKindFilter.ALL -> snapshot.files
            ExplorerKindFilter.FOLDERS -> emptyList()
            ExplorerKindFilter.VIDEOS -> snapshot.files.filter { it.kind == ExplorerFileKind.VIDEO }
            ExplorerKindFilter.AUDIO -> snapshot.files.filter { it.kind == ExplorerFileKind.AUDIO }
            ExplorerKindFilter.IMAGES -> snapshot.files.filter { it.kind == ExplorerFileKind.IMAGE }
            ExplorerKindFilter.DOCS -> snapshot.files.filter {
                it.kind == ExplorerFileKind.DOCUMENT ||
                    it.kind == ExplorerFileKind.SUBTITLE ||
                    it.kind == ExplorerFileKind.ARCHIVE ||
                    it.kind == ExplorerFileKind.APK ||
                    it.kind == ExplorerFileKind.OTHER
            }
        }
        if (filterQuery.isBlank()) {
            byKind
        } else {
            byKind.filter { it.name.contains(filterQuery, ignoreCase = true) }
        }
    }

    val folderVideos = remember(snapshot.files) {
        snapshot.files.mapNotNull { it.matchedVideo }
    }

    val breadcrumbs = remember(normalizedCurrentPath, cleanRoot, rootLabel) {
        val list = mutableListOf(rootLabel to cleanRoot)
        if (normalizedCurrentPath.startsWith(cleanRoot) && normalizedCurrentPath.length > cleanRoot.length) {
            val rel = normalizedCurrentPath.removePrefix(cleanRoot).trim('/')
            var acc = cleanRoot
            rel.split('/').filter { it.isNotEmpty() }.forEach { seg ->
                acc = "$acc/$seg"
                list += seg to acc
            }
        } else if (normalizedCurrentPath != cleanRoot) {
            list += normalizedCurrentPath.substringAfterLast('/').ifBlank { normalizedCurrentPath } to normalizedCurrentPath
        }
        list
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = screenMargin)
            .testTag("internal_storage_explorer_sheet"),
        contentPadding = PaddingValues(bottom = GxTokens.Spacing.s16),
        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
    ) {
        item(key = "explorer_toolbar") {
            // Summary + Quick toolbar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${snapshot.subfolders.size} folders · ${snapshot.files.size} files",
                    style = GxType.Footnote.copy(fontWeight = FontWeight.Medium),
                    color = GravitTextSecondaryAccessible,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                ) {
                    Box(
                        modifier = Modifier
                            .size(GxTokens.Size.touchTargetAndroid)
                            .clip(CircleShape)
                            .background(if (showHidden) GravitPillFill else cardFill)
                            .semantics {
                                role = Role.Button
                                contentDescription = if (showHidden) "Hide dotfiles" else "Show hidden files"
                            }
                            .clickable(onClick = onToggleHidden),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (showHidden) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                            contentDescription = "Toggle hidden files",
                            tint = if (showHidden) GravitPillText else GravitTextPrimary,
                            modifier = Modifier.size(GxTokens.Size.iconMedium)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(GxTokens.Size.touchTargetAndroid)
                            .clip(CircleShape)
                            .background(cardFill)
                            .semantics {
                                role = Role.Button
                                contentDescription = "System picker"
                            }
                            .clickable(onClick = onOpenSystemPicker),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.FolderOpen,
                            contentDescription = "System file picker",
                            tint = GravitTextPrimary,
                            modifier = Modifier.size(GxTokens.Size.iconMedium)
                        )
                    }
                }
            }
        }

        if (!hasAllFilesAccess) {
            item(key = "explorer_permission_banner") {
                GravitBentoCard(
                    fillColor = cardFill,
                    borderColor = exploreCardBorder(),
                    cornerRadius = Echo.radius.r16
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = GxTokens.Spacing.s14, vertical = GxTokens.Spacing.s10),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "All files access is off",
                                style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                                color = GravitTextPrimary
                            )
                            Text(
                                text = "Allow full storage access to open docs, archives, subtitles & hidden folders.",
                                style = GxType.Caption,
                                color = GravitTextSecondaryAccessible
                            )
                        }
                        Spacer(Modifier.width(GxTokens.Spacing.s10))
                        GravitPillButton(
                            text = "Allow",
                            primary = true,
                            onClick = onRequestAllFilesAccess
                        )
                    }
                }
            }
        }

        item(key = "explorer_breadcrumbs") {
            // Breadcrumbs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
            ) {
                breadcrumbs.forEachIndexed { idx, (label, path) ->
                    val isLast = idx == breadcrumbs.lastIndex
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                            .clickable(enabled = !isLast) {
                                onCurrentPathChange(path)
                                filterQuery = ""
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (isLast) GravitPillFill else cardFill)
                                .padding(horizontal = GxTokens.Spacing.s10, vertical = GxTokens.Spacing.s4)
                        ) {
                            Text(
                                text = label,
                                style = GxType.Caption.copy(fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Medium),
                                color = if (isLast) GravitPillText else GravitTextPrimary,
                                maxLines = 1
                            )
                        }
                    }
                    if (!isLast) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = GravitTextSecondaryAccessible,
                            modifier = Modifier.size(GxTokens.Size.iconSmall)
                        )
                    }
                }
            }
        }

        item(key = "explorer_search_and_kinds") {
            Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                GravitTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    placeholder = "Filter files in ${breadcrumbs.lastOrNull()?.first ?: "folder"}",
                    leadingIcon = Icons.Outlined.Search,
                    fillColor = cardFill
                )

                // Kind filter chips
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6),
                    verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
                ) {
                    ExplorerKindFilter.entries.forEach { kind ->
                        val selected = kindFilter == kind
                        val kindIcon = when (kind) {
                            ExplorerKindFilter.ALL -> Icons.Outlined.SelectAll
                            ExplorerKindFilter.FOLDERS -> Icons.Outlined.Folder
                            ExplorerKindFilter.VIDEOS -> Icons.Outlined.VideoLibrary
                            ExplorerKindFilter.AUDIO -> Icons.Default.AudioFile
                            ExplorerKindFilter.IMAGES -> Icons.Default.Image
                            ExplorerKindFilter.DOCS -> Icons.Default.Description
                        }
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                                .clickable { kindFilter = kind },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) GravitPillFill else cardFill)
                                    .padding(horizontal = GxTokens.Spacing.s10, vertical = GxTokens.Spacing.s6),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
                            ) {
                                Icon(
                                    imageVector = kindIcon,
                                    contentDescription = null,
                                    tint = if (selected) GravitPillText else GravitTextPrimary,
                                    modifier = Modifier.size(GxTokens.Size.iconSmall)
                                )
                                Text(
                                    text = kind.label,
                                    style = GxType.Caption.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                                    color = if (selected) GravitPillText else GravitTextPrimary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        // Directory contents
        if (filteredSubfolders.isEmpty() && filteredFiles.isEmpty()) {
                item(key = "explorer_empty") {
                    GravitBentoCard(
                        fillColor = cardFill,
                        borderColor = exploreCardBorder(),
                        cornerRadius = Echo.radius.r16
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(GxTokens.Spacing.s24),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Folder,
                                contentDescription = null,
                                tint = Echo.colors.accent,
                                modifier = Modifier.size(GxTokens.Size.iconStandard)
                            )
                            Text(
                                text = if (filterQuery.isNotBlank()) {
                                    "No items matched \"$filterQuery\"."
                                } else if (!snapshot.isReadable && !hasAllFilesAccess) {
                                    "Allow All Files Access to browse non-media items here."
                                } else {
                                    "This folder is empty."
                                },
                                style = GxType.Subhead,
                                color = GravitTextSecondaryAccessible,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                if (filteredSubfolders.isNotEmpty()) {
                    itemsIndexed(
                        items = filteredSubfolders,
                        key = { _, sub -> "exp_dir_${sub.path}" }
                    ) { _, sub ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(EchoShapes.card)
                                .background(cardFill)
                        ) {
                            val subMeta = buildString {
                                append("${sub.childCount} ${if (sub.childCount == 1) "item" else "items"}")
                                if (sub.videoCount > 0) {
                                    append(" · ${sub.videoCount} ${if (sub.videoCount == 1) "video" else "videos"}")
                                }
                                if (sub.isHidden) append(" · Hidden")
                            }
                            GravitDirectoryRow(
                                title = sub.name,
                                subtitle = subMeta,
                                hasNew = sub.hasNew,
                                screenMargin = GxTokens.Spacing.s14,
                                onClick = {
                                    onCurrentPathChange(sub.path)
                                    filterQuery = ""
                                }
                            )
                        }
                    }
                    if (filteredFiles.isNotEmpty()) {
                        item(key = "exp_spacer") {
                            Spacer(Modifier.height(GxTokens.Spacing.s4))
                        }
                    }
                }

                if (filteredFiles.isNotEmpty()) {
                    itemsIndexed(
                        items = filteredFiles,
                        key = { _, file -> "exp_file_${file.path}" }
                    ) { idx, file ->
                        val shape = groupedRowShape(idx, filteredFiles.size, Echo.radius.r16)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(shape)
                                .background(cardFill)
                        ) {
                            ExplorerFileRow(
                                item = file,
                                onClick = { onOpenFile(file, folderVideos) },
                                onShare = { onShareFile(file) },
                                onInspect = { inspectedFile = file },
                                onDelete = {
                                    onDeleteFile(file)
                                    refreshTick++
                                }
                            )
                            if (idx < filteredFiles.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = GxTokens.Spacing.s14),
                                    thickness = GxTokens.Spacing.hairline,
                                    color = libraryCardDividerColor()
                                )
                            }
                        }
                    }
                }
        }
    }

    inspectedFile?.let { target ->
        ExplorerFilePropertiesSheet(
            item = target,
            onOpen = {
                inspectedFile = null
                onOpenFile(target, folderVideos)
            },
            onShare = {
                inspectedFile = null
                onShareFile(target)
            },
            onDelete = {
                inspectedFile = null
                onDeleteFile(target)
                refreshTick++
            },
            onDismiss = { inspectedFile = null }
        )
    }
}

@Composable
private fun ExplorerFileRow(
    item: ExplorerFileItem,
    onClick: () -> Unit,
    onShare: () -> Unit,
    onInspect: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val icon = when (item.kind) {
        ExplorerFileKind.VIDEO -> Icons.Default.Movie
        ExplorerFileKind.AUDIO -> Icons.Default.AudioFile
        ExplorerFileKind.IMAGE -> Icons.Default.Image
        ExplorerFileKind.SUBTITLE -> Icons.Default.ClosedCaption
        ExplorerFileKind.DOCUMENT -> Icons.Default.Description
        ExplorerFileKind.ARCHIVE -> Icons.Default.FolderZip
        ExplorerFileKind.APK -> Icons.Default.Android
        ExplorerFileKind.OTHER -> Icons.AutoMirrored.Filled.InsertDriveFile
    }
    val dateStr = remember(item.lastModifiedSec) { formatExplorerDate(item.lastModifiedSec) }
    val subtitle = buildString {
        append(item.extension.uppercase().ifBlank { item.kind.label })
        append(" · ")
        append(formatFileSize(item.sizeBytes))
        if (dateStr.isNotEmpty()) {
            append(" · ")
            append(dateStr)
        }
        val dur = item.matchedVideo?.durationMs ?: 0L
        if (dur > 0L) {
            append(" · ")
            append(formatTimeMs(dur))
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
            .gravitPressScale(pressedScale = 0.985f, enableHaptic = true, onClick = onClick)
            .padding(start = GxTokens.Spacing.s14, end = GxTokens.Spacing.s6, top = GxTokens.Spacing.s10, bottom = GxTokens.Spacing.s10),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GravitIconTile(
            icon = icon,
            tint = GravitTextPrimary,
            tileSize = GxTokens.Size.avatarTopBar,
            cornerRadius = GxTokens.Radius.chip,
            iconSize = GxTokens.Size.iconMedium
        )
        Spacer(Modifier.width(GxTokens.Spacing.s12))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.name,
                style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                color = GravitTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(GxTokens.Spacing.s2))
            Text(
                text = subtitle,
                style = GxType.Caption,
                color = GravitTextSecondaryAccessible,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box {
            Box(
                modifier = Modifier
                    .size(GxTokens.Size.touchTargetAndroid)
                    .clip(CircleShape)
                    .semantics {
                        role = Role.Button
                        contentDescription = "File actions"
                    }
                    .clickable { menuOpen = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.MoreHoriz,
                    contentDescription = "File options",
                    tint = GravitTextSecondaryAccessible,
                    modifier = Modifier.size(GxTokens.Size.iconStandard)
                )
            }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                shape = RoundedCornerShape(GxTokens.Radius.card),
                containerColor = GravitGlassOpaque
            ) {
                DropdownMenuItem(
                    leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(GxTokens.Size.iconMedium)) },
                    text = { Text(if (item.kind == ExplorerFileKind.VIDEO || item.kind == ExplorerFileKind.AUDIO) "Play" else "Open", style = GxType.Subhead, color = GravitTextPrimary) },
                    onClick = { menuOpen = false; onClick() }
                )
                DropdownMenuItem(
                    leadingIcon = { Icon(Icons.Default.Info, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(GxTokens.Size.iconMedium)) },
                    text = { Text("Properties", style = GxType.Subhead, color = GravitTextPrimary) },
                    onClick = { menuOpen = false; onInspect() }
                )
                DropdownMenuItem(
                    leadingIcon = { Icon(Icons.Default.Share, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(GxTokens.Size.iconMedium)) },
                    text = { Text("Share", style = GxType.Subhead, color = GravitTextPrimary) },
                    onClick = { menuOpen = false; onShare() }
                )
                DropdownMenuItem(
                    leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = GravitTextSecondaryAccessible, modifier = Modifier.size(GxTokens.Size.iconMedium)) },
                    text = { Text("Delete", style = GxType.Subhead, color = GravitTextPrimary) },
                    onClick = { menuOpen = false; onDelete() }
                )
            }
        }
    }
}

@Composable
private fun ExplorerFilePropertiesSheet(
    item: ExplorerFileItem,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val textPreview = remember(item.path, item.kind, item.sizeBytes) {
        if ((item.kind == ExplorerFileKind.SUBTITLE || item.kind == ExplorerFileKind.DOCUMENT) &&
            item.extension.lowercase() in setOf("txt", "srt", "vtt", "ass", "ssa", "md", "json", "xml", "csv", "log", "ini", "conf") &&
            item.sizeBytes in 1L..32_768L
        ) {
            runCatching { java.io.File(item.path).readText(Charsets.UTF_8).take(2000) }.getOrNull()
        } else null
    }

    GravitModalSheet(
        onDismiss = onDismiss,
        title = item.name,
        subtitle = "${item.kind.label} · ${formatFileSize(item.sizeBytes)}"
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)) {
            GravitBentoCard(fillColor = gravitSheetCardFill()) {
                Column(
                    modifier = Modifier.padding(GxTokens.Spacing.s14),
                    verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                ) {
                    Text(
                        text = "Path: ${item.path}",
                        style = GxType.Caption,
                        color = GravitTextSecondaryAccessible
                    )
                    Text(
                        text = "Type: ${item.kind.label}${if (item.extension.isNotBlank()) " (.${item.extension})" else ""}",
                        style = GxType.Footnote,
                        color = GravitTextPrimary
                    )
                    Text(
                        text = "Size: ${formatFileSize(item.sizeBytes)} (${item.sizeBytes} bytes)",
                        style = GxType.Footnote,
                        color = GravitTextPrimary
                    )
                    val dateStr = formatExplorerDate(item.lastModifiedSec)
                    if (dateStr.isNotEmpty()) {
                        Text(
                            text = "Modified: $dateStr",
                            style = GxType.Footnote,
                            color = GravitTextPrimary
                        )
                    }
                }
            }
            if (!textPreview.isNullOrBlank()) {
                GravitBentoCard(fillColor = gravitSheetCardFill()) {
                    Text(
                        text = textPreview,
                        style = GxType.Caption,
                        color = GravitTextSecondaryAccessible,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(GxTokens.Spacing.s14),
                        maxLines = 10,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
            ) {
                GravitPillButton(
                    text = "Share",
                    icon = Icons.Default.Share,
                    primary = false,
                    modifier = Modifier.weight(1f),
                    onClick = onShare
                )
                GravitPillButton(
                    text = if (item.kind == ExplorerFileKind.VIDEO || item.kind == ExplorerFileKind.AUDIO) "Play" else "Open",
                    icon = Icons.Default.PlayArrow,
                    primary = true,
                    modifier = Modifier.weight(1f),
                    onClick = onOpen
                )
            }
            GravitPillButton(
                text = "Delete",
                icon = Icons.Default.Delete,
                primary = false,
                modifier = Modifier.fillMaxWidth(),
                onClick = onDelete
            )
        }
    }
}
