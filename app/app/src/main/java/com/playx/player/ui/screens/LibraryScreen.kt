package com.playx.player.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TableRows
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.playx.player.BuildConfig
import com.playx.player.model.ExplorerSubfolder
import com.playx.player.model.LibraryCategory
import com.playx.player.model.LibraryDisplayMode
import com.playx.player.model.LibraryViewMode
import com.playx.player.model.SortOrder
import com.playx.player.model.StorageVolumeSummary
import com.playx.player.model.VideoFolder
import com.playx.player.model.VideoItem
import com.playx.player.ui.components.AppleSheetDragHandle
import com.playx.player.ui.components.AppleVideoThumbnail
import com.playx.player.ui.components.GravitBentoCard
import com.playx.player.ui.components.GravitBrandBadge
import com.playx.player.ui.components.GravitIconTile
import com.playx.player.ui.components.GravitMeshBackground
import com.playx.player.ui.components.GravitMonochromeSwitch
import com.playx.player.ui.components.GravitMotion
import com.playx.player.ui.components.GravitPillButton
import com.playx.player.ui.components.GravitSegmentedPill
import com.playx.player.ui.components.GravitSkeletonRow
import com.playx.player.ui.components.formatTimeMs
import com.playx.player.ui.components.gravitPressScale
import com.playx.player.ui.components.gravitThemedIcon
import com.playx.player.ui.components.rememberReduceMotion
import com.playx.player.ui.theme.GravitBorder
import com.playx.player.ui.theme.GravitBorderSubtle
import com.playx.player.ui.theme.GravitElevated
import com.playx.player.ui.theme.GravitElevatedHigh
import com.playx.player.ui.theme.GravitGlass
import com.playx.player.ui.theme.GravitGlassOpaque
import com.playx.player.ui.theme.GravitIsDark
import com.playx.player.ui.theme.GravitMonoStyle
import com.playx.player.ui.theme.GravitPillFill
import com.playx.player.ui.theme.GravitPillText
import com.playx.player.ui.theme.GravitScrim
import com.playx.player.ui.theme.GravitTextMuted
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondary
import com.playx.player.ui.theme.GravitTitanium
import com.playx.player.ui.theme.GravitTrackNeutral
import com.playx.player.ui.theme.GravitVoid
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class LibraryTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    FOLDERS("Folders", Icons.Rounded.Folder, Icons.Outlined.Folder),
    VIDEOS("Videos", Icons.Rounded.VideoLibrary, Icons.Outlined.VideoLibrary),
    EXPLORER("Explore", Icons.Rounded.Explore, Icons.Outlined.Explore)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    videos: List<VideoItem>,
    folders: List<VideoFolder>,
    volumes: List<StorageVolumeSummary> = emptyList(),
    hasStoragePermission: Boolean,
    sortOrder: SortOrder,
    sortReversed: Boolean = false,
    foldersFirst: Boolean = true,
    isLoading: Boolean,
    viewMode: LibraryViewMode = LibraryViewMode.LIST,
    displayMode: LibraryDisplayMode = LibraryDisplayMode.STANDARD,
    favoriteUris: Set<String> = emptySet(),
    lastPlayedUri: String? = null,
    recentStreams: List<String> = emptyList(),
    httpUserAgent: String = "GXPlayer/${BuildConfig.VERSION_NAME} (Android)",
    isDarkTheme: Boolean = true,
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
    onStartJam: () -> Unit = {},
    onJoinJam: () -> Unit = {},
    onOpenJamFriends: () -> Unit = {}
) {
    var selectedTab by remember { mutableStateOf(LibraryTab.FOLDERS) }
    var selectedCategory by remember { mutableStateOf(LibraryCategory.ALL) }
    var explorerPath by remember { mutableStateOf<String?>(null) }
    var selectedVolumeRoot by remember { mutableStateOf<String?>(null) }
    var selectedFolder by remember { mutableStateOf<VideoFolder?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var showViewArrangeSheet by remember { mutableStateOf(false) }
    var showStreamDialog by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showJamSheet by remember { mutableStateOf(false) }
    var showActionsSheet by remember { mutableStateOf(false) }
    val reduceMotion = rememberReduceMotion()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val nowSec = remember(videos) { System.currentTimeMillis() / 1000L }
    var showSkeleton by remember { mutableStateOf(false) }

    LaunchedEffect(isLoading, videos.isEmpty()) {
        if (isLoading && videos.isEmpty()) {
            delay(140L)
            showSkeleton = true
        } else {
            showSkeleton = false
        }
    }

    BackHandler(
        enabled = showSearch || selectedFolder != null || (selectedTab == LibraryTab.EXPLORER && explorerPath != null) || selectedCategory != LibraryCategory.ALL
    ) {
        when {
            showSearch -> {
                showSearch = false
                searchQuery = ""
            }
            selectedFolder != null -> selectedFolder = null
            selectedTab == LibraryTab.EXPLORER && explorerPath != null -> {
                val cur = explorerPath!!.trimEnd('/')
                val isVolRoot = volumes.any { it.rootPath.trimEnd('/') == cur }
                explorerPath = if (isVolRoot) null else cur.substringBeforeLast('/', "").ifBlank { null }
            }
            selectedCategory != LibraryCategory.ALL -> selectedCategory = LibraryCategory.ALL
        }
    }

    val categoryFilteredVideos = remember(videos, selectedCategory, favoriteUris, nowSec) {
        when (selectedCategory) {
            LibraryCategory.ALL -> videos
            LibraryCategory.WATCHING -> videos.filter { it.resumePositionMs > 1000L }
            LibraryCategory.RECENT -> videos.sortedByDescending { it.dateModifiedSec }.take(24)
            LibraryCategory.FAVORITES -> videos.filter { it.uri.toString() in favoriteUris }
            LibraryCategory.UHD_HD -> videos.filter { it.height >= 720 || it.width >= 1280 }
            LibraryCategory.SUBTITLED -> videos.filter { it.subtitleUri != null }
            LibraryCategory.LONG_FORM -> videos.filter { it.durationMs >= 10 * 60_000L }
        }
    }

    val filteredFolders = remember(folders, searchQuery, selectedVolumeRoot) {
        val byVol = if (selectedVolumeRoot == null) folders else folders.filter {
            it.path.startsWith(selectedVolumeRoot!!)
        }
        if (searchQuery.isBlank()) byVol
        else byVol.filter { f ->
            f.name.contains(searchQuery, ignoreCase = true) ||
                f.path.contains(searchQuery, ignoreCase = true) ||
                f.videos.any { it.title.contains(searchQuery, ignoreCase = true) }
        }
    }

    val filteredVideos = remember(categoryFilteredVideos, searchQuery, selectedFolder, selectedVolumeRoot) {
        val base = when {
            selectedFolder != null -> selectedFolder!!.videos
            selectedVolumeRoot != null -> categoryFilteredVideos.filter { it.folderPath.startsWith(selectedVolumeRoot!!) }
            else -> categoryFilteredVideos
        }
        if (searchQuery.isBlank()) base
        else base.filter {
            it.title.contains(searchQuery, ignoreCase = true) ||
                it.folderName.contains(searchQuery, ignoreCase = true)
        }
    }

    val explorerContents = remember(explorerPath, videos, sortOrder, sortReversed, searchQuery) {
        val p = explorerPath
        if (p == null) null
        else {
            val (subs, direct) = onExplorerChildren(p)
            val sFiltered = if (searchQuery.isBlank()) subs else subs.filter { it.name.contains(searchQuery, ignoreCase = true) }
            val vFiltered = if (searchQuery.isBlank()) direct else direct.filter { it.title.contains(searchQuery, ignoreCase = true) }
            sFiltered to vFiltered
        }
    }

    val continueWatching = remember(videos, lastPlayedUri) {
        val inProgress = videos.filter { it.resumePositionMs > 1000L }
        if (lastPlayedUri == null) inProgress
        else {
            val last = inProgress.firstOrNull { it.uri.toString() == lastPlayedUri }
            if (last != null) listOf(last) + inProgress.filterNot { it.uri.toString() == lastPlayedUri } else inProgress
        }
    }

    val recentlyAdded = remember(videos) {
        videos.sortedByDescending { it.dateModifiedSec }.take(10)
    }

    val filteredVideosTotalSize = remember(filteredVideos) {
        filteredVideos.sumOf { it.sizeBytes }
    }
    val filteredVideoGridPairs = remember(filteredVideos, viewMode) {
        if (viewMode == LibraryViewMode.GRID) filteredVideos.chunked(2) else emptyList()
    }
    val filteredVideoFlexGroups = remember(filteredVideos, viewMode) {
        if (viewMode == LibraryViewMode.FLEX) filteredVideos.chunked(3) else emptyList()
    }
    val explorerDirectVideos = explorerContents?.second
    val explorerGridPairs = remember(explorerDirectVideos, viewMode) {
        if (viewMode == LibraryViewMode.GRID && explorerDirectVideos != null) explorerDirectVideos.chunked(2) else emptyList()
    }
    val explorerFlexGroups = remember(explorerDirectVideos, viewMode) {
        if (viewMode == LibraryViewMode.FLEX && explorerDirectVideos != null) explorerDirectVideos.chunked(3) else emptyList()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        GravitMeshBackground()
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GravitVoid)
                        .statusBarsPadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .padding(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (selectedFolder != null) {
                            CleanNavBackButton(
                                label = "Folders",
                                onClick = { selectedFolder = null }
                            )
                        } else if (explorerPath != null && selectedTab == LibraryTab.EXPLORER) {
                            val cur = explorerPath!!.trimEnd('/')
                            val isVolRoot = volumes.any { it.rootPath.trimEnd('/') == cur }
                            CleanNavBackButton(
                                label = if (isVolRoot) "Explore" else "Up",
                                onClick = {
                                    explorerPath = if (isVolRoot) null else cur.substringBeforeLast('/', "").ifBlank { null }
                                }
                            )
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                                modifier = Modifier.gravitPressScale(pressedScale = 0.95f, enableHaptic = true) {
                                    selectedFolder = null
                                    explorerPath = null
                                    selectedCategory = LibraryCategory.ALL
                                    scope.launch { listState.animateScrollToItem(0) }
                                }
                            ) {
                                GravitBrandBadge(size = 26.dp)
                                Text(
                                    text = "GX Player",
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = (-0.4).sp,
                                    color = GravitTextPrimary
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CleanHeaderIconButton(
                                icon = if (showSearch) Icons.Default.Close else gravitThemedIcon(Icons.Rounded.Search, Icons.Outlined.Search),
                                contentDescription = if (showSearch) "Close Search" else "Search",
                                active = showSearch,
                                animateMorph = true,
                                onClick = {
                                    showSearch = !showSearch
                                    if (!showSearch) searchQuery = ""
                                }
                            )
                            CleanHeaderIconButton(
                                icon = gravitThemedIcon(Icons.Rounded.Add, Icons.Outlined.Add, forceFilled = showActionsSheet),
                                contentDescription = "Open or Create",
                                active = showActionsSheet,
                                onClick = { showActionsSheet = true }
                            )
                            if (jamAvailable) {
                                CleanHeaderIconButton(
                                    icon = gravitThemedIcon(Icons.Rounded.Group, Icons.Outlined.Group, forceFilled = showJamSheet),
                                    contentDescription = "Watch Together",
                                    active = showJamSheet,
                                    onClick = { showJamSheet = true }
                                )
                            }
                            CleanHeaderIconButton(
                                icon = gravitThemedIcon(Icons.Rounded.Settings, Icons.Outlined.Settings),
                                contentDescription = "Settings",
                                onClick = onOpenTunerSettings
                            )
                        }
                    }
                    if (listState.canScrollBackward) {
                        HorizontalDivider(thickness = 0.5.dp, color = GravitBorderSubtle)
                    }
                }
            }
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        top = innerPadding.calculateTopPadding() + 4.dp,
                        bottom = innerPadding.calculateBottomPadding() + 112.dp
                    )
                ) {
                    val showCategoryRow = selectedFolder == null && selectedTab == LibraryTab.VIDEOS

                    // Page Header (Title + Meta + View/Arrange + Optional Play All)
                    item(key = "context_header") {
                        val folderWord = if (filteredFolders.size == 1) "folder" else "folders"
                        val videoWord = if (videos.size == 1) "video" else "videos"
                        val vidFilteredWord = if (filteredVideos.size == 1) "video" else "videos"
                        val contextTitle = when {
                            selectedFolder != null -> selectedFolder!!.name
                            selectedTab == LibraryTab.EXPLORER && explorerPath != null -> {
                                explorerPath!!.trimEnd('/').substringAfterLast('/').ifBlank { "Storage" }
                            }
                            selectedTab == LibraryTab.EXPLORER -> "Explore"
                            selectedTab == LibraryTab.VIDEOS -> "Videos"
                            else -> "Folders"
                        }
                        val contextMeta = when {
                            selectedFolder != null -> "${selectedFolder!!.videos.size} ${if (selectedFolder!!.videos.size == 1) "video" else "videos"} · ${formatSize(selectedFolder!!.totalSizeBytes)}"
                            selectedTab == LibraryTab.EXPLORER && explorerPath != null -> explorerPath!!
                            selectedTab == LibraryTab.EXPLORER -> "${volumes.size} ${if (volumes.size == 1) "location" else "locations"} · ${videos.size} $videoWord"
                            selectedTab == LibraryTab.VIDEOS -> if (selectedCategory == LibraryCategory.ALL) {
                                "${filteredVideos.size} $vidFilteredWord · ${formatSize(filteredVideosTotalSize)}"
                            } else {
                                "${selectedCategory.label} · ${filteredVideos.size} $vidFilteredWord"
                            }
                            else -> "${filteredFolders.size} $folderWord · ${videos.size} $videoWord"
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = contextTitle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 26.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = (-0.6).sp,
                                    color = GravitTextPrimary
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = contextMeta,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = GravitMonoStyle,
                                    fontSize = 12.5.sp,
                                    color = GravitTextSecondary
                                )
                            }

                            val folderVideosToPlay = when {
                                selectedFolder != null -> selectedFolder!!.videos
                                selectedTab == LibraryTab.EXPLORER && explorerPath != null -> explorerContents?.second.orEmpty()
                                else -> emptyList()
                            }
                            if (folderVideosToPlay.isNotEmpty()) {
                                Spacer(Modifier.width(8.dp))
                                Row(
                                    modifier = Modifier
                                        .height(34.dp)
                                        .clip(CircleShape)
                                        .background(GravitPillFill)
                                        .gravitPressScale(pressedScale = 0.94f, enableHaptic = true) {
                                            onPlayFolder(folderVideosToPlay)
                                        }
                                        .padding(horizontal = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null, tint = GravitPillText, modifier = Modifier.size(15.dp))
                                    Text("Play", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = GravitPillText)
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            val filterActive = selectedVolumeRoot != null || selectedFolder != null
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(if (showViewArrangeSheet || filterActive) GravitPillFill else GravitTitanium)
                                    .gravitPressScale(pressedScale = 0.90f, enableHaptic = true) {
                                        showViewArrangeSheet = true
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = "View & Arrange",
                                    tint = if (showViewArrangeSheet || filterActive) GravitPillText else GravitTextPrimary,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }

                    // Category Filter Strip on Videos Tab
                    if (showCategoryRow) {
                        item(key = "videos_categories") {
                            LazyRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp, bottom = 10.dp),
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                                items(orderedCategories, key = { it.name }) { cat ->
                                    val catSel = selectedCategory == cat
                                    val catIcon = when (cat) {
                                        LibraryCategory.ALL -> gravitThemedIcon(Icons.Rounded.VideoLibrary, Icons.Outlined.VideoLibrary, catSel)
                                        LibraryCategory.WATCHING -> gravitThemedIcon(Icons.Rounded.PlayArrow, Icons.Outlined.PlayArrow, catSel)
                                        LibraryCategory.RECENT -> gravitThemedIcon(Icons.Rounded.LocalFireDepartment, Icons.Outlined.LocalFireDepartment, catSel)
                                        LibraryCategory.FAVORITES -> gravitThemedIcon(Icons.Rounded.Star, Icons.Outlined.StarBorder, catSel)
                                        LibraryCategory.UHD_HD -> gravitThemedIcon(Icons.Rounded.HighQuality, Icons.Outlined.HighQuality, catSel)
                                        LibraryCategory.SUBTITLED -> gravitThemedIcon(Icons.Rounded.ClosedCaption, Icons.Outlined.ClosedCaption, catSel)
                                        LibraryCategory.LONG_FORM -> gravitThemedIcon(Icons.Rounded.Schedule, Icons.Outlined.Schedule, catSel)
                                    }
                                    GravitFilterChip(
                                        label = if (cat == LibraryCategory.WATCHING && continueWatching.isNotEmpty()) {
                                            "${cat.label} (${continueWatching.size})"
                                        } else cat.label,
                                        selected = catSel,
                                        icon = catIcon
                                    ) {
                                        selectedCategory = cat
                                    }
                                }
                            }
                        }
                    }

                    // Explorer Breadcrumbs when navigating subdirectories
                    if (selectedTab == LibraryTab.EXPLORER && explorerPath != null && selectedFolder == null) {
                        item(key = "explorer_breadcrumbs") {
                            val cur = explorerPath!!.trimEnd('/')
                            val matchingVol = volumes.firstOrNull { cur.startsWith(it.rootPath.trimEnd('/')) }
                            val rootPath = matchingVol?.rootPath?.trimEnd('/') ?: ""
                            val rel = if (rootPath.isNotEmpty() && cur.startsWith(rootPath)) {
                                cur.removePrefix(rootPath).trim('/')
                            } else {
                                cur.trim('/')
                            }
                            val segments = rel.split('/').filter { it.isNotBlank() }
                            val crumbs = buildList {
                                add("Explore" to null)
                                if (matchingVol != null) {
                                    add(matchingVol.label to matchingVol.rootPath)
                                }
                                var acc = rootPath
                                segments.forEach { seg ->
                                    acc = if (acc.isEmpty()) "/$seg" else "$acc/$seg"
                                    add(seg to acc)
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 20.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                crumbs.forEachIndexed { idx, (label, path) ->
                                    val isCurrent = idx == crumbs.lastIndex
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(if (isCurrent) GravitPillFill else GravitTitanium)
                                            .clickable { explorerPath = path }
                                            .padding(horizontal = 11.dp, vertical = 5.dp)
                                    ) {
                                        Text(
                                            text = label,
                                            fontSize = 12.sp,
                                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (isCurrent) GravitPillText else GravitTextSecondary,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Expandable Search Bar
                    item(key = "search_bar") {
                        AnimatedVisibility(
                            visible = showSearch,
                            enter = if (reduceMotion) fadeIn(snap()) else expandVertically(GravitMotion.uiSpring()) + fadeIn(GravitMotion.uiSpring()),
                            exit = if (reduceMotion) fadeOut(snap()) else shrinkVertically(GravitMotion.uiSpring()) + fadeOut(GravitMotion.uiSpring())
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Search videos or folders", color = GravitTextMuted, fontSize = 14.sp) },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = GravitTextSecondary, modifier = Modifier.size(18.dp)) },
                                trailingIcon = if (searchQuery.isNotEmpty()) {
                                    {
                                        Box(
                                            modifier = Modifier
                                                .size(24.dp)
                                                .clip(CircleShape)
                                                .background(GravitElevated)
                                                .clickable { searchQuery = "" },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = "Clear search",
                                                tint = GravitTextSecondary,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                } else null,
                                singleLine = true,
                                shape = CircleShape,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = GravitTitanium,
                                    unfocusedContainerColor = GravitTitanium,
                                    focusedBorderColor = GravitBorder,
                                    unfocusedBorderColor = Color.Transparent,
                                    focusedTextColor = GravitTextPrimary,
                                    unfocusedTextColor = GravitTextPrimary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 8.dp)
                            )
                        }
                    }

                    // Slim Live OTA Update Strip
                    if (availableUpdateVersion != null && selectedFolder == null && explorerPath == null && searchQuery.isBlank()) {
                        item(key = "home_update_ready") {
                            GravitBentoCard(
                                cornerRadius = 16.dp,
                                modifier = Modifier
                                    .padding(horizontal = 20.dp, vertical = 5.dp)
                                    .gravitPressScale(pressedScale = 0.985f, enableHaptic = true, onClick = onOpenAvailableUpdate)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        GravitIconTile(
                                            icon = Icons.Outlined.SystemUpdate,
                                            tint = GravitTextPrimary,
                                            tileSize = 34.dp,
                                            cornerRadius = 10.dp,
                                            iconSize = 18.dp
                                        )
                                        Column {
                                            Text(
                                                text = "Update available",
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = GravitTextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "GX Player v$availableUpdateVersion",
                                                style = GravitMonoStyle,
                                                fontSize = 12.sp,
                                                color = GravitTextSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(GravitPillFill)
                                            .padding(horizontal = 14.dp, vertical = 7.dp)
                                    ) {
                                        Text(
                                            text = "Update",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = GravitPillText
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                    }

                    // Clean Storage Permission Banner
                    if (!hasStoragePermission) {
                        item(key = "permission_banner") {
                            GravitBentoCard(
                                cornerRadius = 16.dp,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "Allow video access",
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 14.5.sp,
                                            color = GravitTextPrimary
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            "Scan local folders and subtitles.",
                                            fontSize = 12.5.sp,
                                            color = GravitTextSecondary
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    GravitPillButton(
                                        text = "Allow",
                                        primary = true,
                                        modifier = Modifier.height(36.dp),
                                        onClick = onRequestPermission
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }

                    val atExplorerHome = selectedTab == LibraryTab.EXPLORER && explorerPath == null && selectedFolder == null && searchQuery.isBlank()
                    val atVideosHome = selectedTab == LibraryTab.VIDEOS && selectedFolder == null && searchQuery.isBlank() && selectedCategory == LibraryCategory.ALL

                    // Continue Watching Shelf (Videos Home — only when in-progress items exist)
                    if (continueWatching.isNotEmpty() && atVideosHome) {
                        item(key = "continue_watching_shelf") {
                            Spacer(Modifier.height(10.dp))
                            SectionTitleRow("Continue Watching", "${continueWatching.size}")
                            Spacer(Modifier.height(10.dp))
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(continueWatching, key = { "cw_${it.id}_${it.uri}" }) { video ->
                                    GravitContinueCard(video = video, onClick = { onPlayVideo(video) })
                                }
                            }
                            Spacer(Modifier.height(18.dp))
                        }
                    }

                    // Loading Skeleton State
                    if (showSkeleton && isLoading && videos.isEmpty()) {
                        item(key = "skeleton_loader") {
                            Column(
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                repeat(4) { GravitSkeletonRow() }
                            }
                        }
                    }

                    // Main Workspace Content (Folders / Videos / Explore)
                    val curExplorerPath = explorerPath
                    if (selectedTab == LibraryTab.EXPLORER && selectedFolder == null) {
                        val contents = if (curExplorerPath == null) null else explorerContents
                        if (curExplorerPath == null || contents == null) {
                            if (searchQuery.isNotBlank()) {
                                if (filteredVideos.isEmpty() && !isLoading) {
                                    item(key = "exp_empty_search") {
                                        GravitEmptyStateCard(
                                            title = "No matches",
                                            subtitle = "No videos matched \"$searchQuery\"."
                                        )
                                    }
                                } else {
                                    lazyVideoCollectionItems(
                                        keyPrefix = "exp_search",
                                        videos = filteredVideos,
                                        gridPairs = filteredVideoGridPairs,
                                        flexGroups = filteredVideoFlexGroups,
                                        viewMode = viewMode,
                                        displayMode = displayMode,
                                        favoriteUris = favoriteUris,
                                        onPlayVideo = onPlayVideo,
                                        onToggleFavorite = onToggleFavorite,
                                        onShareVideo = onShareVideo,
                                        onShowVideoInfo = onShowVideoInfo,
                                        onDeleteVideo = onDeleteVideo
                                    )
                                }
                            } else {
                                if (volumes.isNotEmpty()) {
                                    item(key = "exp_storage_hdr") {
                                        Spacer(Modifier.height(10.dp))
                                        SectionTitleRow("Storage", "${volumes.size}")
                                        Spacer(Modifier.height(8.dp))
                                    }
                                    itemsIndexed(
                                        items = volumes,
                                        key = { _, vol -> "vol_${vol.rootPath}" },
                                        contentType = { _, _ -> "drive_card" }
                                    ) { idx, vol ->
                                        val share = if (videos.isNotEmpty()) {
                                            (vol.videoCount.toFloat() / videos.size.toFloat()).coerceIn(0.04f, 1f)
                                        } else 0f
                                        Box(modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = if (idx < volumes.lastIndex) 8.dp else 0.dp)) {
                                            GravitDriveCard(
                                                tag = if (vol.rootPath.contains("emulated", ignoreCase = true)) "Internal" else "External",
                                                title = vol.label,
                                                meta = "${vol.folderCount} ${if (vol.folderCount == 1) "folder" else "folders"} · ${vol.videoCount} ${if (vol.videoCount == 1) "video" else "videos"} · ${formatSize(vol.totalSizeBytes)}",
                                                share = share,
                                                hasNew = vol.hasNew,
                                                onClick = { explorerPath = vol.rootPath }
                                            )
                                        }
                                    }
                                    item(key = "exp_storage_sp") { Spacer(Modifier.height(20.dp)) }
                                }

                                item(key = "exp_open_media") {
                                    Column {
                                        SectionTitleRow("Open Media", "Files & streams")
                                        Spacer(Modifier.height(8.dp))
                                        GravitBentoCard(modifier = Modifier.padding(horizontal = 20.dp)) {
                                            GravitActionRow(
                                                icon = Icons.Default.FolderOpen,
                                                title = "Open Local File",
                                                subtitle = "Browse device storage or SD card",
                                                onClick = onOpenSystemFile
                                            )
                                            HorizontalDivider(
                                                modifier = Modifier.padding(start = 66.dp),
                                                thickness = 0.5.dp,
                                                color = GravitBorderSubtle
                                            )
                                            GravitActionRow(
                                                icon = Icons.Default.Link,
                                                title = "Network Stream",
                                                subtitle = if (recentStreams.isNotEmpty()) "${recentStreams.size} recent stream(s)" else "Play MP4, HLS, or DASH URL",
                                                onClick = { showStreamDialog = true }
                                            )
                                        }
                                    }
                                }

                                if (recentlyAdded.isNotEmpty() && atExplorerHome) {
                                    item(key = "exp_recent_shelf") {
                                        Spacer(Modifier.height(22.dp))
                                        SectionTitleRow("Recently Added", "${recentlyAdded.size}")
                                        Spacer(Modifier.height(10.dp))
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 20.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            items(recentlyAdded, key = { "rec_${it.id}_${it.uri}" }) { video ->
                                                GravitCompactReelCard(
                                                    video = video,
                                                    onClick = { onPlayVideo(video) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            val (subfolders, directVideos) = contents
                            if (subfolders.isEmpty() && directVideos.isEmpty()) {
                                item(key = "exp_empty_dir") {
                                    GravitEmptyStateCard(
                                        title = "Nothing here",
                                        subtitle = "No matching videos or subfolders in this directory."
                                    )
                                }
                            }
                            if (foldersFirst && subfolders.isNotEmpty()) {
                                item(key = "exp_sub_top_hdr") {
                                    Spacer(Modifier.height(8.dp))
                                    SectionTitleRow("Folders", "${subfolders.size}")
                                    Spacer(Modifier.height(8.dp))
                                }
                                itemsIndexed(
                                    items = subfolders,
                                    key = { _, sf -> "exp_sub_${sf.path}" },
                                    contentType = { _, _ -> "dir_row" }
                                ) { idx, sf ->
                                    BentoListRowContainer(index = idx, count = subfolders.size) {
                                        GravitDirectoryRow(
                                            title = sf.name,
                                            subtitle = "${sf.videoCount} ${if (sf.videoCount == 1) "video" else "videos"} · ${formatSize(sf.totalSizeBytes)}",
                                            hasNew = sf.hasNew,
                                            onClick = { explorerPath = sf.path }
                                        )
                                        if (idx < subfolders.lastIndex) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(start = 66.dp),
                                                thickness = 0.5.dp,
                                                color = GravitBorderSubtle
                                            )
                                        }
                                    }
                                }
                                item(key = "exp_sub_top_sp") { Spacer(Modifier.height(18.dp)) }
                            }
                            if (directVideos.isNotEmpty()) {
                                item(key = "exp_vid_hdr") {
                                    SectionTitleRow("Videos", "${directVideos.size}")
                                    Spacer(Modifier.height(8.dp))
                                }
                                lazyVideoCollectionItems(
                                    keyPrefix = "exp_vid",
                                    videos = directVideos,
                                    gridPairs = explorerGridPairs,
                                    flexGroups = explorerFlexGroups,
                                    viewMode = viewMode,
                                    displayMode = displayMode,
                                    favoriteUris = favoriteUris,
                                    onPlayVideo = onPlayVideo,
                                    onToggleFavorite = onToggleFavorite,
                                    onShareVideo = onShareVideo,
                                    onShowVideoInfo = onShowVideoInfo,
                                    onDeleteVideo = onDeleteVideo
                                )
                                item(key = "exp_vid_sp") { Spacer(Modifier.height(16.dp)) }
                            }
                            if (!foldersFirst && subfolders.isNotEmpty()) {
                                item(key = "exp_sub_bot_hdr") {
                                    SectionTitleRow("Folders", "${subfolders.size}")
                                    Spacer(Modifier.height(8.dp))
                                }
                                itemsIndexed(
                                    items = subfolders,
                                    key = { _, sf -> "exp_sub_b_${sf.path}" },
                                    contentType = { _, _ -> "dir_row" }
                                ) { idx, sf ->
                                    BentoListRowContainer(index = idx, count = subfolders.size) {
                                        GravitDirectoryRow(
                                            title = sf.name,
                                            subtitle = "${sf.videoCount} ${if (sf.videoCount == 1) "video" else "videos"} · ${formatSize(sf.totalSizeBytes)}",
                                            hasNew = sf.hasNew,
                                            onClick = { explorerPath = sf.path }
                                        )
                                        if (idx < subfolders.lastIndex) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(start = 66.dp),
                                                thickness = 0.5.dp,
                                                color = GravitBorderSubtle
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else if (selectedTab == LibraryTab.FOLDERS && selectedFolder == null) {
                        if (filteredFolders.isEmpty() && !isLoading) {
                            item(key = "folders_empty") {
                                Spacer(Modifier.height(10.dp))
                                GravitEmptyStateCard(
                                    title = "No folders found",
                                    subtitle = "Open a local file or allow media access to browse folders."
                                )
                            }
                        } else if (filteredFolders.isNotEmpty()) {
                            item(key = "folders_top_sp") { Spacer(Modifier.height(8.dp)) }
                            itemsIndexed(
                                items = filteredFolders,
                                key = { _, folder -> "folder_${folder.path}" },
                                contentType = { _, _ -> "dir_row" }
                            ) { idx, folder ->
                                BentoListRowContainer(index = idx, count = filteredFolders.size) {
                                    GravitDirectoryRow(
                                        title = folder.name,
                                        subtitle = "${folder.videos.size} ${if (folder.videos.size == 1) "video" else "videos"} · ${formatSize(folder.totalSizeBytes)}",
                                        hasNew = folder.hasNew,
                                        onClick = { selectedFolder = folder }
                                    )
                                    if (idx < filteredFolders.lastIndex) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(start = 66.dp),
                                            thickness = 0.5.dp,
                                            color = GravitBorderSubtle
                                        )
                                    }
                                }
                            }
                        }
                    } else if (filteredVideos.isEmpty() && !isLoading) {
                        item(key = "videos_empty") {
                            Spacer(Modifier.height(10.dp))
                            GravitEmptyStateCard(
                                title = when {
                                    selectedCategory == LibraryCategory.FAVORITES -> "No favorites yet"
                                    selectedCategory == LibraryCategory.WATCHING -> "Nothing in progress"
                                    else -> "No matching videos"
                                },
                                subtitle = when {
                                    selectedCategory == LibraryCategory.FAVORITES -> "Star any video from the list or menu to keep it pinned here."
                                    selectedCategory == LibraryCategory.WATCHING -> "Videos you start watching will appear here with saved progress."
                                    else -> "Try clearing your search, switching filters, or opening a video file."
                                }
                            )
                        }
                    } else if (filteredVideos.isNotEmpty()) {
                        if (selectedTab == LibraryTab.VIDEOS && selectedFolder == null) {
                            item(key = "videos_hdr") {
                                val sectionTitle = if (selectedCategory == LibraryCategory.ALL) "All Videos" else selectedCategory.label
                                SectionTitleRow(
                                    title = sectionTitle,
                                    meta = "${filteredVideos.size} · ${formatSize(filteredVideosTotalSize)}"
                                )
                                Spacer(Modifier.height(8.dp))
                            }
                        } else if (selectedFolder != null) {
                            item(key = "folder_videos_sp") { Spacer(Modifier.height(8.dp)) }
                        }
                        lazyVideoCollectionItems(
                            keyPrefix = when {
                                selectedFolder != null -> "fld_${selectedFolder!!.path}"
                                else -> "lib_${selectedCategory.name}"
                            },
                            videos = filteredVideos,
                            gridPairs = filteredVideoGridPairs,
                            flexGroups = filteredVideoFlexGroups,
                            viewMode = viewMode,
                            displayMode = displayMode,
                            favoriteUris = favoriteUris,
                            onPlayVideo = onPlayVideo,
                            onToggleFavorite = onToggleFavorite,
                            onShareVideo = onShareVideo,
                            onShowVideoInfo = onShowVideoInfo,
                            onDeleteVideo = onDeleteVideo
                        )
                    }
                }

                // Soft Bottom Scrim Behind Floating 3-Tab Dock
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(104.dp)
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                0.55f to GravitVoid.copy(alpha = 0.52f),
                                1.0f to GravitVoid.copy(alpha = 0.92f)
                            )
                        )
                )

                // Clean 3-Tab Floating Navigation Dock (Folders · Videos · Explore)
                GravitFloatingBottomNav(
                    selectedTab = selectedTab,
                    reduceMotion = reduceMotion,
                    onSelectTab = { tab ->
                        if (selectedTab == tab) {
                            if (tab == LibraryTab.EXPLORER) explorerPath = null
                            if (tab == LibraryTab.FOLDERS) selectedFolder = null
                            scope.launch { listState.animateScrollToItem(0) }
                        } else {
                            selectedTab = tab
                            selectedFolder = null
                            if (tab != LibraryTab.EXPLORER) explorerPath = null
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 14.dp)
                )
            }
        }
    }

    if (showViewArrangeSheet) {
        ViewAndArrangeSheet(
            viewMode = viewMode,
            displayMode = displayMode,
            sortOrder = sortOrder,
            sortReversed = sortReversed,
            foldersFirst = foldersFirst,
            folders = folders,
            volumes = volumes,
            selectedFolder = selectedFolder,
            selectedVolumeRoot = selectedVolumeRoot,
            onChangeViewMode = onChangeViewMode,
            onChangeDisplayMode = onChangeDisplayMode,
            onChangeSort = onChangeSort,
            onToggleSortDirection = onToggleSortDirection,
            onToggleFoldersFirst = onToggleFoldersFirst,
            onSelectFolder = { selectedFolder = it },
            onSelectVolumeRoot = { selectedVolumeRoot = it },
            onNewFolder = {
                showViewArrangeSheet = false
                showNewFolderDialog = true
            },
            onRefresh = {
                onRefresh()
                showViewArrangeSheet = false
            },
            onDismiss = { showViewArrangeSheet = false }
        )
    }

    if (showStreamDialog) {
        var urlText by remember {
            mutableStateOf(recentStreams.firstOrNull() ?: "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4")
        }
        var uaText by remember { mutableStateOf(httpUserAgent) }
        AlertDialog(
            onDismissRequest = { showStreamDialog = false },
            containerColor = GravitGlassOpaque,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Network Stream", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column {
                    Text(
                        "Enter an MP4, MKV, HLS (.m3u8), or DASH (.mpd) link.",
                        fontSize = 13.5.sp,
                        color = GravitTextSecondary
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = urlText,
                        onValueChange = { urlText = it },
                        label = { Text("Stream URL", fontSize = 12.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = uaText,
                        onValueChange = { uaText = it },
                        label = { Text("User-Agent", fontSize = 12.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (recentStreams.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text("Recent", fontSize = 12.sp, color = GravitTextSecondary, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            recentStreams.take(5).forEach { prevUrl ->
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(GravitElevated)
                                        .clickable { urlText = prevUrl }
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        prevUrl.substringAfterLast('/').ifBlank { prevUrl },
                                        fontSize = 12.sp,
                                        color = GravitTextPrimary,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (urlText.isNotBlank()) {
                            val fallbackUa = "GXPlayer/${BuildConfig.VERSION_NAME} (Android)"
                            onUpdateHttpUserAgent(uaText.trim().ifBlank { fallbackUa })
                            onOpenStreamUrl(urlText.trim())
                            showStreamDialog = false
                        }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = GravitPillFill, contentColor = GravitPillText)
                ) {
                    Text("Play", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showStreamDialog = false }) {
                    Text("Cancel", color = GravitTextSecondary)
                }
            }
        )
    }

    if (showNewFolderDialog) {
        var folderNameText by remember { mutableStateOf("") }
        val targetParent = explorerPath
        val parentLabel = targetParent?.trimEnd('/')?.substringAfterLast('/')?.ifBlank { "Device Storage" } ?: "App Movies Library"
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            containerColor = GravitGlassOpaque,
            shape = RoundedCornerShape(24.dp),
            title = { Text("New Folder", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column {
                    Text(
                        "Create inside $parentLabel",
                        fontSize = 13.sp,
                        color = GravitTextSecondary
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = folderNameText,
                        onValueChange = { folderNameText = it },
                        placeholder = { Text("Folder name", color = GravitTextMuted) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = folderNameText.trim()
                        if (trimmed.isNotEmpty()) {
                            onCreateFolder(targetParent, trimmed)
                            showNewFolderDialog = false
                        }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = GravitPillFill, contentColor = GravitPillText)
                ) {
                    Text("Create", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) {
                    Text("Cancel", color = GravitTextSecondary)
                }
            }
        )
    }

    if (showJamSheet && jamAvailable) {
        JamLauncherSheet(
            onStartJam = {
                showJamSheet = false
                onStartJam()
            },
            onJoinJam = {
                showJamSheet = false
                onJoinJam()
            },
            onOpenFriends = {
                showJamSheet = false
                onOpenJamFriends()
            },
            onDismiss = { showJamSheet = false }
        )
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
                showJamSheet = true
            },
            onToggleTheme = {
                showActionsSheet = false
                onToggleTheme()
            },
            onDismiss = { showActionsSheet = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ViewAndArrangeSheet(
    viewMode: LibraryViewMode,
    displayMode: LibraryDisplayMode,
    sortOrder: SortOrder,
    sortReversed: Boolean,
    foldersFirst: Boolean,
    folders: List<VideoFolder>,
    volumes: List<StorageVolumeSummary>,
    selectedFolder: VideoFolder?,
    selectedVolumeRoot: String?,
    onChangeViewMode: (LibraryViewMode) -> Unit,
    onChangeDisplayMode: (LibraryDisplayMode) -> Unit,
    onChangeSort: (SortOrder) -> Unit,
    onToggleSortDirection: () -> Unit,
    onToggleFoldersFirst: () -> Unit,
    onSelectFolder: (VideoFolder?) -> Unit,
    onSelectVolumeRoot: (String?) -> Unit,
    onNewFolder: () -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = GravitGlassOpaque,
        contentColor = GravitTextPrimary,
        scrimColor = GravitScrim,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        contentWindowInsets = { WindowInsets.safeDrawing },
        dragHandle = { AppleSheetDragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("View & Arrange", style = MaterialTheme.typography.headlineSmall, color = GravitTextPrimary)
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(GravitElevated)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = GravitTextSecondary, modifier = Modifier.size(16.dp))
                }
            }

            // Layout
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Layout", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = GravitTextSecondary)
                val layoutEntries = listOf(
                    LibraryViewMode.LIST to "List",
                    LibraryViewMode.DETAILS to "Details",
                    LibraryViewMode.GRID to "Grid",
                    LibraryViewMode.FLEX to "Flex"
                )
                val layoutIcons = listOf(
                    Icons.Default.ViewAgenda,
                    Icons.Default.TableRows,
                    Icons.Default.GridView,
                    Icons.Default.Dashboard
                )
                GravitSegmentedPill(
                    tabs = layoutEntries.map { it.second },
                    icons = layoutIcons,
                    selectedIndex = layoutEntries.indexOfFirst { it.first == viewMode }.coerceAtLeast(0),
                    onSelect = { idx -> onChangeViewMode(layoutEntries[idx].first) }
                )
            }

            // Density
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Density", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = GravitTextSecondary)
                val densityEntries = LibraryDisplayMode.entries
                GravitSegmentedPill(
                    tabs = densityEntries.map { it.label },
                    selectedIndex = densityEntries.indexOf(displayMode).coerceAtLeast(0),
                    onSelect = { idx -> onChangeDisplayMode(densityEntries[idx]) }
                )
            }

            // Sort
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Sort By", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = GravitTextSecondary)
                    val (asc, desc) = sortOrder.directionLabels()
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(GravitElevated)
                            .clickable(onClick = onToggleSortDirection)
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.SwapVert, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(14.dp))
                        Text(
                            text = if (sortReversed) desc else asc,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = GravitTextPrimary
                        )
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SortOrder.entries.forEach { order ->
                        val active = order == sortOrder
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (active) GravitPillFill else GravitElevated)
                                .clickable { onChangeSort(order) }
                                .padding(horizontal = 13.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = order.label,
                                fontSize = 12.5.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (active) GravitPillText else GravitTextPrimary
                            )
                        }
                    }
                }
            }

            // Optional Folder & Storage filters
            if (folders.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Folder", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = GravitTextSecondary)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val allActive = selectedFolder == null
                        SheetFilterPill("All", allActive) {
                            onSelectFolder(null)
                            onDismiss()
                        }
                        folders.take(8).forEach { folder ->
                            SheetFilterPill("${folder.name} (${folder.videos.size})", selectedFolder?.path == folder.path) {
                                onSelectFolder(folder)
                                onDismiss()
                            }
                        }
                    }
                }
            }

            if (volumes.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Storage", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = GravitTextSecondary)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SheetFilterPill("All", selectedVolumeRoot == null) {
                            onSelectVolumeRoot(null)
                            onDismiss()
                        }
                        volumes.forEach { vol ->
                            SheetFilterPill("${vol.label} (${vol.videoCount})", selectedVolumeRoot == vol.rootPath) {
                                onSelectVolumeRoot(vol.rootPath)
                                onDismiss()
                            }
                        }
                    }
                }
            }

            // Options & Actions
            GravitBentoCard(fillColor = if (GravitIsDark) GravitTitanium else GravitVoid) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleFoldersFirst() }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Show folders first", fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = GravitTextPrimary)
                    GravitMonochromeSwitch(checked = foldersFirst, onCheckedChange = { onToggleFoldersFirst() })
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GravitPillButton(
                    text = "New Folder",
                    icon = Icons.Default.CreateNewFolder,
                    primary = false,
                    onClick = onNewFolder,
                    modifier = Modifier.weight(1f)
                )
                GravitPillButton(
                    text = "Refresh",
                    icon = Icons.Default.Refresh,
                    primary = true,
                    onClick = onRefresh,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(10.dp))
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
            .clip(CircleShape)
            .background(if (selected) GravitPillFill else GravitElevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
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
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        contentWindowInsets = { WindowInsets.safeDrawing },
        dragHandle = { AppleSheetDragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Quick Actions", style = MaterialTheme.typography.headlineSmall, color = GravitTextPrimary)
            GravitBentoCard(fillColor = if (GravitIsDark) GravitTitanium else GravitVoid) {
                GravitActionRow(
                    icon = Icons.Default.FolderOpen,
                    title = "Open Local File",
                    subtitle = "Browse device storage or SD card",
                    onClick = onOpenFile
                )
                HorizontalDivider(modifier = Modifier.padding(start = 66.dp), thickness = 0.5.dp, color = GravitBorderSubtle)
                GravitActionRow(
                    icon = Icons.Default.Link,
                    title = "Network Stream",
                    subtitle = "Play an MP4, HLS, or DASH URL",
                    onClick = onOpenStream
                )
                HorizontalDivider(modifier = Modifier.padding(start = 66.dp), thickness = 0.5.dp, color = GravitBorderSubtle)
                GravitActionRow(
                    icon = Icons.Default.CreateNewFolder,
                    title = "New Folder",
                    subtitle = "Create a folder in your library",
                    onClick = onNewFolder
                )
                HorizontalDivider(modifier = Modifier.padding(start = 66.dp), thickness = 0.5.dp, color = GravitBorderSubtle)
                GravitActionRow(
                    icon = Icons.Default.AutoAwesome,
                    title = "Demo Reel",
                    subtitle = "Play built-in 720p Reference Studio Reel",
                    onClick = onPlayDemoReel
                )
                if (jamAvailable) {
                    HorizontalDivider(modifier = Modifier.padding(start = 66.dp), thickness = 0.5.dp, color = GravitBorderSubtle)
                    GravitActionRow(
                        icon = Icons.Outlined.Group,
                        title = "Watch Together",
                        subtitle = "Start, join, or manage encrypted Jam rooms",
                        onClick = onOpenJam
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(start = 66.dp), thickness = 0.5.dp, color = GravitBorderSubtle)
                GravitActionRow(
                    icon = if (isDarkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                    title = if (isDarkTheme) "Switch to White Theme" else "Switch to Black Theme",
                    subtitle = "Change light or dark appearance",
                    onClick = onToggleTheme
                )
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun GravitActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .gravitPressScale(pressedScale = 0.985f, enableHaptic = true, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GravitIconTile(
            icon = icon,
            tint = GravitTextPrimary,
            tileSize = 38.dp,
            cornerRadius = 10.dp,
            iconSize = 19.dp
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = GravitTextPrimary)
            Text(subtitle, fontSize = 12.sp, color = GravitTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = GravitTextMuted, modifier = Modifier.size(19.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JamLauncherSheet(
    onStartJam: () -> Unit,
    onJoinJam: () -> Unit,
    onOpenFriends: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = GravitGlassOpaque,
        contentColor = GravitTextPrimary,
        scrimColor = GravitScrim,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        contentWindowInsets = { WindowInsets.safeDrawing },
        dragHandle = { AppleSheetDragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Watch Together", style = MaterialTheme.typography.headlineSmall, color = GravitTextPrimary)
            Text(
                text = "Sync local video playback with end-to-end encryption.",
                fontSize = 13.sp,
                color = GravitTextSecondary
            )
            GravitBentoCard(fillColor = if (GravitIsDark) GravitTitanium else GravitVoid) {
                GravitActionRow(
                    icon = Icons.Default.PlayArrow,
                    title = "Start Session",
                    subtitle = "Host a synced room from a local video",
                    onClick = onStartJam
                )
                HorizontalDivider(modifier = Modifier.padding(start = 66.dp), thickness = 0.5.dp, color = GravitBorderSubtle)
                GravitActionRow(
                    icon = Icons.Default.Link,
                    title = "Join with Code or QR",
                    subtitle = "Enter a 12-character invite code",
                    onClick = onJoinJam
                )
                HorizontalDivider(modifier = Modifier.padding(start = 66.dp), thickness = 0.5.dp, color = GravitBorderSubtle)
                GravitActionRow(
                    icon = Icons.Outlined.Group,
                    title = "Friends",
                    subtitle = "Verified peers & encrypted invites",
                    onClick = onOpenFriends
                )
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

private val BentoShapeSingle = RoundedCornerShape(18.dp)
private val BentoShapeTop = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
private val BentoShapeBottom = RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp)

@Composable
private fun BentoListRowContainer(
    index: Int,
    count: Int,
    content: @Composable () -> Unit
) {
    val shape: Shape = when {
        count <= 1 -> BentoShapeSingle
        index == 0 -> BentoShapeTop
        index == count - 1 -> BentoShapeBottom
        else -> RectangleShape
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .clip(shape)
            .background(GravitTitanium)
    ) {
        content()
    }
}

private fun LazyListScope.lazyVideoCollectionItems(
    keyPrefix: String,
    videos: List<VideoItem>,
    gridPairs: List<List<VideoItem>>,
    flexGroups: List<List<VideoItem>>,
    viewMode: LibraryViewMode,
    displayMode: LibraryDisplayMode,
    favoriteUris: Set<String>,
    onPlayVideo: (VideoItem) -> Unit,
    onToggleFavorite: (VideoItem) -> Unit,
    onShareVideo: (VideoItem) -> Unit,
    onShowVideoInfo: (VideoItem) -> Unit,
    onDeleteVideo: (VideoItem) -> Unit
) {
    when (viewMode) {
        LibraryViewMode.LIST -> {
            itemsIndexed(
                items = videos,
                key = { _, it -> "${keyPrefix}_l_${it.id}_${it.uri}" },
                contentType = { _, _ -> "video_list" }
            ) { idx, video ->
                BentoListRowContainer(index = idx, count = videos.size) {
                    GravitVideoRow(
                        video = video,
                        isFavorite = video.uri.toString() in favoriteUris,
                        displayMode = displayMode,
                        onClick = { onPlayVideo(video) },
                        onToggleFavorite = { onToggleFavorite(video) },
                        onShare = { onShareVideo(video) },
                        onShowInfo = { onShowVideoInfo(video) },
                        onDelete = { onDeleteVideo(video) }
                    )
                    if (idx < videos.lastIndex) {
                        val thumbOffset = if (displayMode == LibraryDisplayMode.COMPACT) 104.dp else 118.dp
                        HorizontalDivider(
                            modifier = Modifier.padding(start = thumbOffset),
                            thickness = 0.5.dp,
                            color = GravitBorderSubtle
                        )
                    }
                }
            }
        }

        LibraryViewMode.DETAILS -> {
            val spacing = if (displayMode == LibraryDisplayMode.COMPACT) 8.dp else 10.dp
            items(
                items = videos,
                key = { "${keyPrefix}_d_${it.id}_${it.uri}" },
                contentType = { "video_details" }
            ) { video ->
                Box(modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = spacing)) {
                    GravitVideoDetailsCard(
                        video = video,
                        isFavorite = video.uri.toString() in favoriteUris,
                        displayMode = displayMode,
                        onClick = { onPlayVideo(video) },
                        onToggleFavorite = { onToggleFavorite(video) },
                        onShare = { onShareVideo(video) },
                        onShowInfo = { onShowVideoInfo(video) },
                        onDelete = { onDeleteVideo(video) }
                    )
                }
            }
        }

        LibraryViewMode.GRID -> {
            val spacing = if (displayMode == LibraryDisplayMode.COMPACT) 10.dp else 12.dp
            itemsIndexed(
                items = gridPairs,
                key = { _, pair -> "${keyPrefix}_g_${pair[0].id}_${pair[0].uri}" },
                contentType = { _, _ -> "video_grid_row" }
            ) { _, pair ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, bottom = spacing),
                    horizontalArrangement = Arrangement.spacedBy(spacing)
                ) {
                    pair.forEach { video ->
                        Box(modifier = Modifier.weight(1f)) {
                            GravitVideoGridCard(
                                video = video,
                                isFavorite = video.uri.toString() in favoriteUris,
                                displayMode = displayMode,
                                onClick = { onPlayVideo(video) },
                                onToggleFavorite = { onToggleFavorite(video) },
                                onShare = { onShareVideo(video) },
                                onShowInfo = { onShowVideoInfo(video) },
                                onDelete = { onDeleteVideo(video) }
                            )
                        }
                    }
                    if (pair.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        LibraryViewMode.FLEX -> {
            val spacing = if (displayMode == LibraryDisplayMode.COMPACT) 10.dp else 12.dp
            itemsIndexed(
                items = flexGroups,
                key = { _, group -> "${keyPrefix}_f_${group[0].id}_${group[0].uri}" },
                contentType = { _, _ -> "video_flex_group" }
            ) { groupIdx, group ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, bottom = spacing),
                    verticalArrangement = Arrangement.spacedBy(spacing)
                ) {
                    val hero = group[0]
                    GravitVideoFlexHeroCard(
                        video = hero,
                        isFavorite = hero.uri.toString() in favoriteUris,
                        displayMode = displayMode,
                        onClick = { onPlayVideo(hero) },
                        onToggleFavorite = { onToggleFavorite(hero) },
                        onShare = { onShareVideo(hero) },
                        onShowInfo = { onShowVideoInfo(hero) },
                        onDelete = { onDeleteVideo(hero) }
                    )
                    if (group.size > 1) {
                        val leftWeight = if (groupIdx % 2 == 0) 1.25f else 1f
                        val rightWeight = if (groupIdx % 2 == 0) 1f else 1.25f
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(spacing)
                        ) {
                            Box(modifier = Modifier.weight(leftWeight)) {
                                val first = group[1]
                                GravitVideoGridCard(
                                    video = first,
                                    isFavorite = first.uri.toString() in favoriteUris,
                                    displayMode = displayMode,
                                    onClick = { onPlayVideo(first) },
                                    onToggleFavorite = { onToggleFavorite(first) },
                                    onShare = { onShareVideo(first) },
                                    onShowInfo = { onShowVideoInfo(first) },
                                    onDelete = { onDeleteVideo(first) }
                                )
                            }
                            if (group.size > 2) {
                                Box(modifier = Modifier.weight(rightWeight)) {
                                    val second = group[2]
                                    GravitVideoGridCard(
                                        video = second,
                                        isFavorite = second.uri.toString() in favoriteUris,
                                        displayMode = displayMode,
                                        onClick = { onPlayVideo(second) },
                                        onToggleFavorite = { onToggleFavorite(second) },
                                        onShare = { onShareVideo(second) },
                                        onShowInfo = { onShowVideoInfo(second) },
                                        onDelete = { onDeleteVideo(second) }
                                    )
                                }
                            } else {
                                Spacer(Modifier.weight(rightWeight))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitleRow(title: String, meta: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = GravitTextPrimary
        )
        Text(
            text = meta,
            style = GravitMonoStyle,
            fontSize = 12.sp,
            color = GravitTextMuted
        )
    }
}

@Composable
private fun GravitEmptyStateCard(title: String, subtitle: String) {
    GravitBentoCard(modifier = Modifier.padding(horizontal = 20.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(GravitElevated),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.VideoLibrary,
                    contentDescription = null,
                    tint = GravitTextSecondary,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = GravitTextPrimary)
            Spacer(Modifier.height(4.dp))
            Text(
                subtitle,
                fontSize = 13.sp,
                color = GravitTextSecondary,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun CleanHeaderIconButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean = false,
    animateMorph: Boolean = false,
    onClick: () -> Unit
) {
    val reduceMotion = rememberReduceMotion()
    val activeProgress by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = if (reduceMotion) snap() else GravitMotion.microSpring(),
        label = "cleanNavBtn"
    )
    val bgColor = lerp(Color.Transparent, GravitPillFill, activeProgress)
    val tintColor = lerp(GravitTextPrimary, GravitPillText, activeProgress)
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(bgColor)
            .gravitPressScale(pressedScale = 0.88f, enableHaptic = true, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (animateMorph) {
            AnimatedContent(
                targetState = icon,
                transitionSpec = {
                    if (reduceMotion) {
                        fadeIn(snap()) togetherWith fadeOut(snap())
                    } else {
                        (scaleIn(initialScale = 0.72f, animationSpec = GravitMotion.microSpring()) +
                            fadeIn(GravitMotion.microSpring())) togetherWith
                            (scaleOut(targetScale = 0.72f, animationSpec = GravitMotion.microSpring()) +
                                fadeOut(GravitMotion.microSpring()))
                    }
                },
                label = "cleanIconMorph"
            ) { targetIcon ->
                Icon(
                    imageVector = targetIcon,
                    contentDescription = contentDescription,
                    tint = tintColor,
                    modifier = Modifier.size(20.dp)
                )
            }
        } else {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tintColor,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun CleanNavBackButton(
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .height(36.dp)
            .clip(CircleShape)
            .gravitPressScale(pressedScale = 0.94f, enableHaptic = true, onClick = onClick)
            .padding(end = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = label,
            tint = GravitTextPrimary,
            modifier = Modifier.size(19.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            color = GravitTextPrimary,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun GravitContinueCard(video: VideoItem, onClick: () -> Unit) {
    val progress = if (video.durationMs > 0L) {
        (video.resumePositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0.05f, 1f)
    } else 0.12f
    val remainingMs = (video.durationMs - video.resumePositionMs).coerceAtLeast(0L)

    GravitBentoCard(
        cornerRadius = 15.dp,
        modifier = Modifier
            .width(196.dp)
            .gravitPressScale(pressedScale = 0.97f, enableHaptic = true, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
        ) {
            AppleVideoThumbnail(
                uri = video.uri,
                shape = RoundedCornerShape(topStart = 15.dp, topEnd = 15.dp),
                showPlayIconOnEmpty = false,
                showBorder = false,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.56f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color.Black.copy(alpha = 0.45f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .fillMaxHeight()
                        .background(Color.White)
                )
            }
        }
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                video.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = GravitTextPrimary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "${formatTimeMs(remainingMs)} left",
                style = GravitMonoStyle,
                fontSize = 11.5.sp,
                color = GravitTextSecondary,
                maxLines = 1
            )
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
        cornerRadius = 15.dp,
        modifier = Modifier
            .width(180.dp)
            .gravitPressScale(pressedScale = 0.97f, enableHaptic = true, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
        ) {
            AppleVideoThumbnail(
                uri = video.uri,
                shape = RoundedCornerShape(topStart = 15.dp, topEnd = 15.dp),
                showBorder = false,
                iconSize = 20.dp,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            ) {
                Text(
                    formatTimeMs(video.durationMs),
                    style = GravitMonoStyle,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White
                )
            }
            if (hasProgress) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.Black.copy(alpha = 0.45f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .fillMaxHeight()
                            .background(Color.White)
                    )
                }
            }
        }
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                video.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = GravitTextPrimary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "${video.resolutionLabel} · ${formatSize(video.sizeBytes)}",
                style = GravitMonoStyle,
                fontSize = 11.5.sp,
                color = GravitTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun GravitDriveCard(
    tag: String,
    title: String,
    meta: String,
    share: Float,
    hasNew: Boolean,
    onClick: () -> Unit
) {
    val sharePct = (share * 100f).roundToInt().coerceIn(0, 100)
    GravitBentoCard(
        cornerRadius = 18.dp,
        modifier = Modifier.gravitPressScale(pressedScale = 0.98f, enableHaptic = true, onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GravitIconTile(
                    icon = gravitThemedIcon(Icons.Rounded.Storage, Icons.Outlined.Storage),
                    tint = GravitTextPrimary,
                    tileSize = 40.dp,
                    cornerRadius = 11.dp,
                    iconSize = 19.dp
                )
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Text(
                            text = title,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = GravitTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (hasNew) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(GravitTextPrimary)
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "$tag · $meta",
                        style = GravitMonoStyle,
                        fontSize = 12.sp,
                        color = GravitTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = GravitTextMuted,
                    modifier = Modifier.size(19.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(GravitTrackNeutral)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(share.coerceIn(0.04f, 1f))
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(GravitPillFill)
                    )
                }
                Text(
                    text = "${sharePct}%",
                    style = GravitMonoStyle,
                    fontSize = 11.sp,
                    color = GravitTextMuted
                )
            }
        }
    }
}

@Composable
private fun GravitFilterChip(
    label: String,
    selected: Boolean,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
    val reduceMotion = rememberReduceMotion()
    val selProgress by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = if (reduceMotion) snap() else GravitMotion.microSpring(),
        label = "filterProgress"
    )
    val bgColor = lerp(GravitTitanium, GravitPillFill, selProgress)
    val textColor = lerp(GravitTextSecondary, GravitPillText, selProgress)
    Row(
        modifier = Modifier
            .height(33.dp)
            .clip(CircleShape)
            .background(bgColor)
            .gravitPressScale(pressedScale = 0.95f, enableHaptic = true, onClick = onClick)
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = textColor,
                modifier = Modifier.size(14.dp)
            )
        }
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = textColor
        )
    }
}

@Composable
private fun GravitDirectoryRow(
    title: String,
    subtitle: String,
    hasNew: Boolean,
    isVolume: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .gravitPressScale(pressedScale = 0.985f, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GravitIconTile(
            icon = if (isVolume) {
                gravitThemedIcon(Icons.Rounded.Storage, Icons.Outlined.Storage)
            } else {
                gravitThemedIcon(Icons.Rounded.Folder, Icons.Outlined.Folder)
            },
            tint = GravitTextPrimary,
            tileSize = 38.dp,
            cornerRadius = 10.dp,
            iconSize = 19.dp
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Text(
                    title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = GravitTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (hasNew) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(GravitTextPrimary)
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                style = GravitMonoStyle,
                fontSize = 12.5.sp,
                color = GravitTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = GravitTextMuted, modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun GravitVideoRow(
    video: VideoItem,
    isFavorite: Boolean,
    displayMode: LibraryDisplayMode = LibraryDisplayMode.STANDARD,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShare: () -> Unit,
    onShowInfo: () -> Unit,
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

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .gravitPressScale(pressedScale = 0.985f, enableHaptic = true, onClick = onClick)
            .padding(
                start = 14.dp,
                end = 8.dp,
                top = if (compact) 9.dp else 11.dp,
                bottom = if (compact) 9.dp else 11.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(if (compact) 78.dp else 92.dp)
                .height(if (compact) 46.dp else 54.dp)
        ) {
            AppleVideoThumbnail(
                uri = video.uri,
                shape = RoundedCornerShape(10.dp),
                showBorder = false,
                modifier = Modifier.fillMaxSize()
            )
            if (!clean) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 4.dp, vertical = 1.5.dp)
                ) {
                    Text(
                        text = if (hasProgress) "${watchedPct}%" else formatTimeMs(video.durationMs),
                        style = GravitMonoStyle,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White
                    )
                }
            }
            if (hasProgress && !clean) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(2.5.dp)
                        .background(Color.Black.copy(alpha = 0.45f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .fillMaxHeight()
                            .background(Color.White)
                    )
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                video.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = if (compact) 14.sp else 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = GravitTextPrimary
            )
            if (!clean) {
                Spacer(Modifier.height(3.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    val line = if (hasProgress) {
                        "${formatTimeMs(remainingMs)} left · ${video.resolutionLabel} · ${formatSize(video.sizeBytes)}"
                    } else {
                        "${video.resolutionLabel} · ${formatSize(video.sizeBytes)} · ${formatShortDate(video.dateModifiedSec)}"
                    }
                    Text(
                        text = line,
                        style = GravitMonoStyle,
                        fontSize = 12.sp,
                        color = GravitTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (video.subtitleUri != null) {
                        Icon(
                            Icons.Default.ClosedCaption,
                            contentDescription = "Subtitles available",
                            tint = GravitTextMuted,
                            modifier = Modifier.size(13.5.dp)
                        )
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (isFavorite) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .gravitPressScale(pressedScale = 0.88f, enableHaptic = true, onClick = onToggleFavorite),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = "Favorite",
                        tint = GravitTextPrimary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            Box {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable { menuOpen = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.MoreHoriz, contentDescription = "More actions", tint = GravitTextSecondary, modifier = Modifier.size(18.dp))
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
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val compact = displayMode == LibraryDisplayMode.COMPACT
    val clean = displayMode == LibraryDisplayMode.CLEAN
    val hasProgress = video.durationMs > 0L && video.resumePositionMs > 1000L
    val progress = if (hasProgress) {
        (video.resumePositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0.04f, 1f)
    } else 0f

    GravitBentoCard(
        cornerRadius = 16.dp,
        modifier = Modifier.gravitPressScale(pressedScale = 0.97f, enableHaptic = true, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compact) 94.dp else 108.dp)
        ) {
            AppleVideoThumbnail(
                uri = video.uri,
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                showBorder = false,
                iconSize = 24.dp,
                modifier = Modifier.fillMaxSize()
            )
            if (!clean) {
                if (isFavorite) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(7.dp)
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.62f))
                            .gravitPressScale(pressedScale = 0.88f, enableHaptic = true, onClick = onToggleFavorite),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = "Favorite",
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(7.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(formatTimeMs(video.durationMs), style = GravitMonoStyle, fontSize = 10.sp, color = Color.White)
                }
            }
            if (hasProgress && !clean) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.Black.copy(alpha = 0.45f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .fillMaxHeight()
                            .background(Color.White)
                    )
                }
            }
        }
        val remainingMs = (video.durationMs - video.resumePositionMs).coerceAtLeast(0L)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = if (compact) 7.dp else 9.dp, bottom = if (compact) 8.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(video.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = GravitTextPrimary)
                if (!clean) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (hasProgress) {
                            "${formatTimeMs(remainingMs)} left · ${video.resolutionLabel}"
                        } else {
                            "${video.resolutionLabel} · ${formatSize(video.sizeBytes)}"
                        },
                        style = GravitMonoStyle,
                        fontSize = 11.sp,
                        color = GravitTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable { menuOpen = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.MoreHoriz, contentDescription = "More actions", tint = GravitTextSecondary, modifier = Modifier.size(17.dp))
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
                    onDelete = onDelete
                )
            }
        }
    }
}

@Composable
private fun GravitVideoDetailsCard(
    video: VideoItem,
    isFavorite: Boolean,
    displayMode: LibraryDisplayMode = LibraryDisplayMode.STANDARD,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShare: () -> Unit,
    onShowInfo: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val compact = displayMode == LibraryDisplayMode.COMPACT
    val clean = displayMode == LibraryDisplayMode.CLEAN
    val hasProgress = video.durationMs > 0L && video.resumePositionMs > 1000L
    val progress = if (hasProgress) {
        (video.resumePositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0.04f, 1f)
    } else 0f
    val dimsLabel = if (video.width > 0 && video.height > 0) "${video.width}×${video.height}" else video.resolutionLabel
    val formatLabel = formatVideoFormat(video.mimeType, video.displayName)
    val dateLabel = formatShortDate(video.dateModifiedSec)

    GravitBentoCard(
        cornerRadius = 16.dp,
        modifier = Modifier
            .fillMaxWidth()
            .gravitPressScale(pressedScale = 0.985f, enableHaptic = true, onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = if (compact) 10.dp else 12.dp,
                    end = if (compact) 8.dp else 10.dp,
                    top = if (compact) 10.dp else 12.dp,
                    bottom = if (compact) 10.dp else 12.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(if (compact) 94.dp else 108.dp)
                    .height(if (compact) 58.dp else 66.dp)
            ) {
                AppleVideoThumbnail(
                    uri = video.uri,
                    shape = RoundedCornerShape(10.dp),
                    showBorder = false,
                    modifier = Modifier.fillMaxSize()
                )
                if (!clean) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(5.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color.Black.copy(alpha = 0.72f))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text(formatTimeMs(video.durationMs), style = GravitMonoStyle, fontSize = 9.5.sp, color = Color.White)
                    }
                }
                if (hasProgress && !clean) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(3.dp)
                            .background(Color.Black.copy(alpha = 0.45f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .fillMaxHeight()
                                .background(Color.White)
                        )
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            val watchedPct = if (hasProgress) {
                ((video.resumePositionMs.toFloat() / video.durationMs.toFloat()) * 100f).roundToInt().coerceIn(1, 99)
            } else 0
            val remainingMs = (video.durationMs - video.resumePositionMs).coerceAtLeast(0L)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = video.title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = GravitTextPrimary,
                    lineHeight = 18.sp
                )
                if (!clean) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = if (hasProgress) {
                            "${formatTimeMs(video.resumePositionMs)} / ${formatTimeMs(video.durationMs)} (${watchedPct}%) · ${formatTimeMs(remainingMs)} left"
                        } else {
                            "${video.folderName} · $formatLabel · $dateLabel"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = GravitMonoStyle,
                        fontSize = 11.5.sp,
                        color = GravitTextSecondary
                    )
                    Spacer(Modifier.height(5.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = dimsLabel,
                            style = GravitMonoStyle,
                            fontSize = 11.sp,
                            color = GravitTextPrimary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(GravitElevated)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                        Text(
                            text = formatSize(video.sizeBytes),
                            style = GravitMonoStyle,
                            fontSize = 11.sp,
                            color = GravitTextSecondary
                        )
                        if (video.subtitleUri != null) {
                            Icon(
                                Icons.Default.ClosedCaption,
                                contentDescription = "Subtitles available",
                                tint = GravitTextSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .gravitPressScale(pressedScale = 0.88f, enableHaptic = true, onClick = onToggleFavorite),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = "Favorite",
                        tint = if (isFavorite) GravitTextPrimary else GravitTextMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Box {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable { menuOpen = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.MoreHoriz, contentDescription = "More actions", tint = GravitTextSecondary, modifier = Modifier.size(18.dp))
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
                        onDelete = onDelete
                    )
                }
            }
        }
    }
}

@Composable
private fun GravitVideoFlexHeroCard(
    video: VideoItem,
    isFavorite: Boolean,
    displayMode: LibraryDisplayMode = LibraryDisplayMode.STANDARD,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShare: () -> Unit,
    onShowInfo: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val compact = displayMode == LibraryDisplayMode.COMPACT
    val clean = displayMode == LibraryDisplayMode.CLEAN
    val hasProgress = video.durationMs > 0L && video.resumePositionMs > 1000L
    val progress = if (hasProgress) {
        (video.resumePositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0.04f, 1f)
    } else 0f

    GravitBentoCard(
        cornerRadius = 18.dp,
        modifier = Modifier
            .fillMaxWidth()
            .gravitPressScale(pressedScale = 0.98f, enableHaptic = true, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compact) 152.dp else 176.dp)
        ) {
            AppleVideoThumbnail(
                uri = video.uri,
                shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                iconSize = 28.dp,
                showBorder = false,
                targetWidth = 480,
                targetHeight = 270,
                modifier = Modifier.fillMaxSize()
            )
            if (!clean) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.74f))
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text(formatTimeMs(video.durationMs), style = GravitMonoStyle, fontSize = 10.5.sp, color = Color.White)
                }
            }
            if (hasProgress && !clean) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.Black.copy(alpha = 0.45f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .fillMaxHeight()
                            .background(Color.White)
                    )
                }
            }
        }
        val remainingMs = (video.durationMs - video.resumePositionMs).coerceAtLeast(0L)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    video.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = GravitTextPrimary
                )
                if (!clean) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (hasProgress) {
                            "${formatTimeMs(remainingMs)} left · ${video.resolutionLabel} · ${video.folderName}"
                        } else {
                            "${video.resolutionLabel} · ${formatSize(video.sizeBytes)} · ${video.folderName}"
                        },
                        style = GravitMonoStyle,
                        fontSize = 11.5.sp,
                        color = GravitTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable { menuOpen = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.MoreHoriz, contentDescription = "More actions", tint = GravitTextSecondary, modifier = Modifier.size(18.dp))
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
    onDelete: () -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(16.dp),
        containerColor = GravitGlassOpaque,
        modifier = Modifier.border(0.6.dp, GravitBorderSubtle, RoundedCornerShape(16.dp))
    ) {
        DropdownMenuItem(
            leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(18.dp)) },
            text = { Text("Play", color = GravitTextPrimary) },
            onClick = { onDismiss(); onPlay() }
        )
        DropdownMenuItem(
            leadingIcon = {
                Icon(
                    if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                    contentDescription = null,
                    tint = GravitTextPrimary,
                    modifier = Modifier.size(18.dp)
                )
            },
            text = { Text(if (isFavorite) "Remove Favorite" else "Add to Favorites", color = GravitTextPrimary) },
            onClick = { onDismiss(); onToggleFavorite() }
        )
        DropdownMenuItem(
            leadingIcon = { Icon(Icons.Default.Info, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(18.dp)) },
            text = { Text("Properties", color = GravitTextPrimary) },
            onClick = { onDismiss(); onShowInfo() }
        )
        DropdownMenuItem(
            leadingIcon = { Icon(Icons.Default.Share, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(18.dp)) },
            text = { Text("Share", color = GravitTextPrimary) },
            onClick = { onDismiss(); onShare() }
        )
        if (!isBuiltInSample) {
            DropdownMenuItem(
                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = GravitTextSecondary, modifier = Modifier.size(18.dp)) },
                text = { Text("Delete", color = GravitTextPrimary) },
                onClick = { onDismiss(); onDelete() }
            )
        }
    }
}

@Composable
private fun GravitFloatingBottomNav(
    selectedTab: LibraryTab,
    reduceMotion: Boolean,
    onSelectTab: (LibraryTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val tabs = LibraryTab.entries
    val isDark = GravitIsDark
    val haptic = LocalHapticFeedback.current
    val currentTab by rememberUpdatedState(selectedTab)
    val currentOnSelectTab by rememberUpdatedState(onSelectTab)

    var isDragging by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableFloatStateOf(selectedTab.ordinal.toFloat()) }
    var lastHapticIdx by remember { mutableIntStateOf(selectedTab.ordinal) }

    val targetPos = if (isDragging) dragPosition else selectedTab.ordinal.toFloat()
    val animatedPosition by animateFloatAsState(
        targetValue = targetPos,
        animationSpec = if (reduceMotion || isDragging) snap() else GravitMotion.uiSpring(),
        label = "bottomNavPos"
    )
    val dragPillScale by animateFloatAsState(
        targetValue = if (isDragging && !reduceMotion) 1.035f else 1f,
        animationSpec = if (reduceMotion) snap() else GravitMotion.microSpring(),
        label = "bottomNavDragScale"
    )

    val trayFill = GravitGlass
    val activePillFill = if (isDark) GravitElevatedHigh else GravitElevated
    val dockShadowElevation = if (isDark) 18.dp else 10.dp
    val dockAmbientColor = Color.Black.copy(alpha = if (isDark) 0.42f else 0.08f)
    val dockSpotColor = Color.Black.copy(alpha = if (isDark) 0.60f else 0.12f)

    Box(
        modifier = modifier
            .widthIn(max = 286.dp)
            .fillMaxWidth()
            .height(54.dp)
            .shadow(
                elevation = dockShadowElevation,
                shape = CircleShape,
                ambientColor = dockAmbientColor,
                spotColor = dockSpotColor
            )
            .clip(CircleShape)
            .background(trayFill)
            .border(0.6.dp, GravitBorderSubtle, CircleShape)
            .padding(4.dp)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(tabs.size) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            isDragging = true
                            dragPosition = currentTab.ordinal.toFloat()
                            lastHapticIdx = currentTab.ordinal
                        },
                        onDragEnd = {
                            val targetIdx = dragPosition.roundToInt().coerceIn(0, tabs.lastIndex)
                            isDragging = false
                            val target = tabs[targetIdx]
                            if (target != currentTab) {
                                currentOnSelectTab(target)
                            }
                        },
                        onDragCancel = {
                            isDragging = false
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val step = if (size.width > 0) size.width.toFloat() / tabs.size else 1f
                            dragPosition = (dragPosition + dragAmount / step).coerceIn(0f, (tabs.size - 1).toFloat())
                            val hoveredIdx = dragPosition.roundToInt().coerceIn(0, tabs.lastIndex)
                            if (hoveredIdx != lastHapticIdx) {
                                lastHapticIdx = hoveredIdx
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    )
                }
        ) {
            val tabWidth = maxWidth / tabs.size

            Box(
                modifier = Modifier
                    .offset { IntOffset((tabWidth * animatedPosition).roundToPx(), 0) }
                    .width(tabWidth)
                    .fillMaxHeight()
                    .graphicsLayer {
                        scaleX = dragPillScale
                        scaleY = dragPillScale
                    }
                    .clip(CircleShape)
                    .background(activePillFill)
            )

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEachIndexed { idx, tab ->
                    val interactionSource = remember { MutableInteractionSource() }
                    val isPressed by interactionSource.collectIsPressedAsState()
                    val isSelected = selectedTab == tab
                    val isActiveVisual = if (isDragging) {
                        idx == animatedPosition.roundToInt().coerceIn(0, tabs.lastIndex)
                    } else {
                        isSelected
                    }
                    val proximity = (1f - abs(animatedPosition - idx)).coerceIn(0f, 1f)
                    val contentColor = lerp(GravitTextSecondary, GravitTextPrimary, proximity)

                    val pressScale by animateFloatAsState(
                        targetValue = if (isPressed && !reduceMotion) 0.94f else 1f,
                        animationSpec = if (reduceMotion) snap() else GravitMotion.microSpring(),
                        label = "bottomNavPress$idx"
                    )
                    val iconScale by animateFloatAsState(
                        targetValue = if (isActiveVisual && !reduceMotion) 1.05f else 1f,
                        animationSpec = if (reduceMotion) snap() else GravitMotion.microSpring(),
                        label = "bottomNavIconScale$idx"
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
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
                        AnimatedContent(
                            targetState = isActiveVisual,
                            transitionSpec = {
                                if (reduceMotion) {
                                    fadeIn(snap()) togetherWith fadeOut(snap())
                                } else {
                                    (scaleIn(initialScale = 0.82f, animationSpec = GravitMotion.microSpring()) +
                                        fadeIn(GravitMotion.microSpring())) togetherWith
                                        (scaleOut(targetScale = 0.82f, animationSpec = GravitMotion.microSpring()) +
                                            fadeOut(GravitMotion.microSpring()))
                                }
                            },
                            label = "bottomNavIconMorph$idx"
                        ) { active ->
                            Icon(
                                imageVector = if (active) tab.selectedIcon else tab.unselectedIcon,
                                contentDescription = tab.label,
                                tint = contentColor,
                                modifier = Modifier
                                    .size(19.dp)
                                    .graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                    }
                            )
                        }
                        Spacer(Modifier.height(1.5.dp))
                        Text(
                            text = tab.label,
                            fontSize = 11.sp,
                            fontWeight = if (isActiveVisual) FontWeight.SemiBold else FontWeight.Medium,
                            letterSpacing = (-0.1).sp,
                            color = contentColor,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

private fun formatVideoFormat(mimeType: String, displayName: String): String {
    val ext = displayName.substringAfterLast('.', "").uppercase(Locale.US)
    if (ext.isNotBlank() && ext.length <= 5 && ext != displayName.uppercase(Locale.US)) return ext
    return mimeType.substringAfterLast('/').uppercase(Locale.US).ifBlank { "MP4" }
}

private val ShortDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d", Locale.US).withZone(ZoneId.systemDefault())

private fun formatShortDate(epochSec: Long): String {
    if (epochSec <= 0L) return "Recent"
    return ShortDateFormatter.format(Instant.ofEpochSecond(epochSec))
}

private fun formatSize(bytes: Long): String {
    if (bytes <= 0L) return "Stream"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) String.format(Locale.US, "%.1f GB", mb / 1024.0) else String.format(Locale.US, "%.1f MB", mb)
}
