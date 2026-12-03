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
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TableRows
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.playx.player.jam.ui.HomeJamSectionCard
import com.playx.player.model.ExplorerSubfolder
import com.playx.player.model.LibraryCategory
import com.playx.player.model.LibraryDisplayMode
import com.playx.player.model.LibraryViewMode
import com.playx.player.model.SortOrder
import com.playx.player.model.StorageVolumeSummary
import com.playx.player.model.VideoFolder
import com.playx.player.model.VideoItem
import com.playx.player.ui.components.AppleVideoThumbnail
import com.playx.player.ui.components.GravitBentoCard
import com.playx.player.ui.components.GravitMotion
import com.playx.player.ui.components.GravitPillButton
import com.playx.player.ui.components.GravitSkeletonRow
import com.playx.player.ui.components.formatTimeMs
import com.playx.player.ui.components.gravitPressScale
import com.playx.player.ui.components.rememberReduceMotion
import com.playx.player.ui.theme.GravitBorder
import com.playx.player.ui.theme.GravitBorderSubtle
import com.playx.player.ui.theme.GravitDestructive
import com.playx.player.ui.theme.GravitElevated
import com.playx.player.ui.theme.GravitEmber
import com.playx.player.ui.theme.GravitIceBlue
import com.playx.player.ui.theme.GravitIsDark
import com.playx.player.ui.theme.GravitMonoStyle
import com.playx.player.ui.theme.GravitPillFill
import com.playx.player.ui.theme.GravitPillText
import com.playx.player.ui.theme.GravitTextMuted
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondary
import com.playx.player.ui.theme.GravitTitanium
import com.playx.player.ui.theme.GravitTrackNeutral
import com.playx.player.ui.theme.GravitVoid
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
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
    EXPLORER("Explorer", Icons.Rounded.Explore, Icons.Outlined.Explore)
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
    httpUserAgent: String = "GXPlayer/2.0 (Android)",
    isDarkTheme: Boolean = true,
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
    var showSortMenu by remember { mutableStateOf(false) }
    var showStreamDialog by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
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
        val base = selectedFolder?.videos ?: if (selectedVolumeRoot == null) categoryFilteredVideos else categoryFilteredVideos.filter {
            it.folderPath.startsWith(selectedVolumeRoot!!)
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

    val continueTarget = remember(videos, continueWatching, lastPlayedUri) {
        val lastInProgress = lastPlayedUri?.let { u -> continueWatching.firstOrNull { it.uri.toString() == u } }
        lastInProgress
            ?: continueWatching.firstOrNull()
            ?: lastPlayedUri?.let { u -> videos.firstOrNull { it.uri.toString() == u } }
            ?: videos.firstOrNull()
    }

    Scaffold(
        containerColor = GravitVoid,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(GravitVoid.copy(alpha = 0.92f))
                    .statusBarsPadding()
                    .height(54.dp)
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (selectedFolder != null) {
                    GravitNavBackChip(
                        label = if (selectedTab == LibraryTab.FOLDERS) "Folders" else selectedFolder!!.name,
                        onClick = { selectedFolder = null }
                    )
                } else if (explorerPath != null && selectedTab == LibraryTab.EXPLORER) {
                    val cur = explorerPath!!.trimEnd('/')
                    val isVolRoot = volumes.any { it.rootPath.trimEnd('/') == cur }
                    GravitNavBackChip(
                        label = if (isVolRoot) "Library" else "Back",
                        onClick = {
                            explorerPath = if (isVolRoot) null else cur.substringBeforeLast('/', "").ifBlank { null }
                        }
                    )
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                        modifier = Modifier.gravitPressScale(pressedScale = 0.94f, enableHaptic = true) {
                            selectedTab = LibraryTab.FOLDERS
                            selectedFolder = null
                            explorerPath = null
                            selectedCategory = LibraryCategory.ALL
                            scope.launch { listState.animateScrollToItem(0) }
                        }
                    ) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(GravitPillFill),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "GX Player Home",
                                tint = GravitPillText,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            text = "GX Player",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.5).sp,
                            color = GravitTextPrimary
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Clean Apple-style Source Icon Pair: Open File & Stream URL
                    Row(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(CircleShape)
                            .background(GravitTitanium)
                            .padding(horizontal = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GravitNavIconButton(
                            icon = Icons.Default.FolderOpen,
                            contentDescription = "Open File",
                            active = false,
                            size = 30.dp,
                            onClick = onOpenSystemFile
                        )
                        Box(
                            modifier = Modifier
                                .width(0.75.dp)
                                .height(14.dp)
                                .background(GravitBorderSubtle)
                        )
                        GravitNavIconButton(
                            icon = Icons.Default.Link,
                            contentDescription = "Stream URL",
                            active = showStreamDialog,
                            size = 30.dp,
                            onClick = { showStreamDialog = true }
                        )
                    }

                    GravitNavIconButton(
                        icon = if (showSearch) Icons.Default.Close else Icons.Default.Search,
                        contentDescription = if (showSearch) "Close Search" else "Search",
                        active = showSearch,
                        size = 34.dp,
                        animateMorph = true,
                        onClick = {
                            showSearch = !showSearch
                            if (!showSearch) searchQuery = ""
                        }
                    )

                    val themeAngle by animateFloatAsState(
                        targetValue = if (isDarkTheme) 0f else 360f,
                        animationSpec = if (reduceMotion) snap() else GravitMotion.uiSpring(),
                        label = "themeIconSpin"
                    )
                    GravitNavIconButton(
                        icon = if (isDarkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                        contentDescription = if (isDarkTheme) "Switch to White Theme" else "Switch to Dark Theme",
                        active = false,
                        size = 34.dp,
                        animateMorph = true,
                        iconModifier = Modifier.graphicsLayer { rotationZ = themeAngle },
                        onClick = onToggleTheme
                    )

                    GravitNavIconButton(
                        icon = Icons.Default.Settings,
                        contentDescription = "Settings",
                        size = 34.dp,
                        onClick = onOpenTunerSettings
                    )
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
                    bottom = innerPadding.calculateBottomPadding() + 148.dp
                )
            ) {
                val showCategoryRow = selectedFolder == null && (selectedTab == LibraryTab.VIDEOS || (selectedTab == LibraryTab.EXPLORER && explorerPath == null))

                // 1. Single Unified Filter / Path Bar + Clean Compact View & Arrange Popover
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = if (showCategoryRow) 0.dp else 20.dp, end = 20.dp, top = 4.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (showCategoryRow) {
                            Box(modifier = Modifier.weight(1f)) {
                                LazyRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(LibraryCategory.entries, key = { it.name }) { cat ->
                                        GravitFilterChip(
                                            label = if (cat == LibraryCategory.WATCHING && continueWatching.isNotEmpty()) {
                                                "${cat.label} (${continueWatching.size})"
                                            } else cat.label,
                                            selected = selectedCategory == cat
                                        ) {
                                            selectedCategory = cat
                                        }
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .width(22.dp)
                                        .height(36.dp)
                                        .background(
                                            Brush.horizontalGradient(
                                                colors = listOf(Color.Transparent, GravitVoid)
                                            )
                                        )
                                )
                            }
                        } else {
                            val folderWord = if (folders.size == 1) "folder" else "folders"
                            val videoWord = if (videos.size == 1) "video" else "videos"
                            val contextLabel = when {
                                selectedFolder != null -> "${selectedFolder!!.name} · ${selectedFolder!!.videos.size} clips"
                                selectedTab == LibraryTab.EXPLORER && explorerPath != null -> explorerPath!!
                                else -> "${filteredFolders.size} $folderWord · ${videos.size} $videoWord"
                            }
                            Text(
                                text = contextLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 13.sp,
                                color = GravitTextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Spacer(Modifier.width(8.dp))
                        if (selectedTab == LibraryTab.FOLDERS && selectedFolder == null) {
                            Box(
                                modifier = Modifier
                                    .height(34.dp)
                                    .clip(CircleShape)
                                    .background(GravitElevated)
                                    .border(0.6.dp, GravitBorderSubtle, CircleShape)
                                    .gravitPressScale(pressedScale = 0.92f, enableHaptic = true) {
                                        showNewFolderDialog = true
                                    }
                                    .padding(horizontal = 11.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CreateNewFolder,
                                        contentDescription = "New Folder",
                                        tint = GravitTextPrimary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = "New Folder",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = GravitTextPrimary
                                    )
                                }
                            }
                            Spacer(Modifier.width(6.dp))
                        }
                        Box {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(if (showSortMenu || selectedVolumeRoot != null || selectedFolder != null) GravitPillFill else GravitElevated)
                                    .border(0.6.dp, GravitBorderSubtle, CircleShape)
                                    .gravitPressScale(pressedScale = 0.90f, enableHaptic = true) {
                                        showSortMenu = true
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = "View & Arrange",
                                    tint = if (showSortMenu || selectedVolumeRoot != null || selectedFolder != null) GravitPillText else GravitTextPrimary,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                            DropdownMenu(
                                expanded = showSortMenu,
                                onDismissRequest = { showSortMenu = false },
                                shape = RoundedCornerShape(20.dp),
                                containerColor = GravitElevated,
                                modifier = Modifier.width(304.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(11.dp)
                                ) {
                                    // 1. View Mode (Density / Detail level)
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = "VIEW MODE",
                                            style = GravitMonoStyle,
                                            fontSize = 10.sp,
                                            color = GravitTextMuted
                                        )
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(CircleShape)
                                                .background(GravitTitanium)
                                                .padding(3.dp),
                                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            LibraryDisplayMode.entries.forEach { dMode ->
                                                val selected = displayMode == dMode
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clip(CircleShape)
                                                        .background(if (selected) GravitPillFill else Color.Transparent)
                                                        .clickable { onChangeDisplayMode(dMode) }
                                                        .padding(vertical = 6.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = dMode.label,
                                                        fontSize = 11.5.sp,
                                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                        color = if (selected) GravitPillText else GravitTextPrimary,
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // 2. Layout Selector (List · Details · Grid · Flex)
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = "LAYOUT",
                                            style = GravitMonoStyle,
                                            fontSize = 10.sp,
                                            color = GravitTextMuted
                                        )
                                        val modes = listOf(
                                            Triple(LibraryViewMode.LIST, Icons.Default.ViewAgenda, "List"),
                                            Triple(LibraryViewMode.DETAILS, Icons.Default.TableRows, "Details"),
                                            Triple(LibraryViewMode.GRID, Icons.Default.GridView, "Grid"),
                                            Triple(LibraryViewMode.FLEX, Icons.Default.Dashboard, "Flex")
                                        )
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(CircleShape)
                                                .background(GravitTitanium)
                                                .padding(3.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            modes.forEach { (mode, icon, label) ->
                                                val selected = viewMode == mode
                                                Row(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clip(CircleShape)
                                                        .background(if (selected) GravitPillFill else Color.Transparent)
                                                        .clickable {
                                                            onChangeViewMode(mode)
                                                            showSortMenu = false
                                                        }
                                                        .padding(vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.Center
                                                ) {
                                                    Icon(
                                                        imageVector = icon,
                                                        contentDescription = label,
                                                        tint = if (selected) GravitPillText else GravitTextPrimary,
                                                        modifier = Modifier.size(13.dp)
                                                    )
                                                    Spacer(Modifier.width(3.dp))
                                                    Text(
                                                        text = label,
                                                        fontSize = 11.sp,
                                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                        color = if (selected) GravitPillText else GravitTextPrimary,
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    HorizontalDivider(thickness = 0.5.dp, color = GravitBorderSubtle)

                                    // 3. Sort Grid + Direction Flip Pill
                                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "SORT",
                                                style = GravitMonoStyle,
                                                fontSize = 10.sp,
                                                color = GravitTextMuted
                                            )
                                            val (asc, desc) = sortOrder.directionLabels()
                                            Row(
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(GravitTitanium)
                                                    .border(0.6.dp, GravitBorderSubtle, CircleShape)
                                                    .clickable { onToggleSortDirection() }
                                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.SwapVert,
                                                    contentDescription = null,
                                                    tint = GravitTextPrimary,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                                Text(
                                                    text = if (sortReversed) desc else asc,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = GravitTextPrimary
                                                )
                                            }
                                        }
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            SortOrder.entries.forEach { order ->
                                                val active = order == sortOrder
                                                Box(
                                                    modifier = Modifier
                                                        .clip(CircleShape)
                                                        .background(if (active) GravitPillFill else GravitTitanium)
                                                        .clickable { onChangeSort(order) }
                                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                                ) {
                                                    Text(
                                                        text = order.label,
                                                        fontSize = 11.5.sp,
                                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                                        color = if (active) GravitPillText else GravitTextPrimary
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // 4. Optional Folder Scope (when multiple folders exist)
                                    if (folders.size > 1) {
                                        HorizontalDivider(thickness = 0.5.dp, color = GravitBorderSubtle)
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = "FOLDER FILTER",
                                                style = GravitMonoStyle,
                                                fontSize = 10.sp,
                                                color = GravitTextMuted
                                            )
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                val allActive = selectedFolder == null
                                                Box(
                                                    modifier = Modifier
                                                        .clip(CircleShape)
                                                        .background(if (allActive) GravitPillFill else GravitTitanium)
                                                        .clickable {
                                                            selectedFolder = null
                                                            showSortMenu = false
                                                        }
                                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                                ) {
                                                    Text(
                                                        text = "All",
                                                        fontSize = 11.5.sp,
                                                        fontWeight = if (allActive) FontWeight.SemiBold else FontWeight.Medium,
                                                        color = if (allActive) GravitPillText else GravitTextPrimary
                                                    )
                                                }
                                                folders.take(8).forEach { folder ->
                                                    val fSelected = selectedFolder?.path == folder.path
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(CircleShape)
                                                            .background(if (fSelected) GravitPillFill else GravitTitanium)
                                                            .clickable {
                                                                selectedFolder = folder
                                                                showSortMenu = false
                                                            }
                                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                                    ) {
                                                        Text(
                                                            text = "${folder.name} (${folder.videos.size})",
                                                            fontSize = 11.5.sp,
                                                            fontWeight = if (fSelected) FontWeight.SemiBold else FontWeight.Medium,
                                                            color = if (fSelected) GravitPillText else GravitTextPrimary
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    // 5. Storage Scope (when multiple volumes exist)
                                    if (volumes.size > 1) {
                                        HorizontalDivider(thickness = 0.5.dp, color = GravitBorderSubtle)
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = "STORAGE",
                                                style = GravitMonoStyle,
                                                fontSize = 10.sp,
                                                color = GravitTextMuted
                                            )
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                val allActive = selectedVolumeRoot == null
                                                Box(
                                                    modifier = Modifier
                                                        .clip(CircleShape)
                                                        .background(if (allActive) GravitPillFill else GravitTitanium)
                                                        .clickable {
                                                            selectedVolumeRoot = null
                                                            showSortMenu = false
                                                        }
                                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                                ) {
                                                    Text(
                                                        text = "All",
                                                        fontSize = 11.5.sp,
                                                        fontWeight = if (allActive) FontWeight.SemiBold else FontWeight.Medium,
                                                        color = if (allActive) GravitPillText else GravitTextPrimary
                                                    )
                                                }
                                                volumes.forEach { vol ->
                                                    val volSelected = selectedVolumeRoot == vol.rootPath
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(CircleShape)
                                                            .background(if (volSelected) GravitPillFill else GravitTitanium)
                                                            .clickable {
                                                                selectedVolumeRoot = vol.rootPath
                                                                showSortMenu = false
                                                            }
                                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                                    ) {
                                                        Text(
                                                            text = "${vol.label} (${vol.videoCount})",
                                                            fontSize = 11.5.sp,
                                                            fontWeight = if (volSelected) FontWeight.SemiBold else FontWeight.Medium,
                                                            color = if (volSelected) GravitPillText else GravitTextPrimary
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    HorizontalDivider(thickness = 0.5.dp, color = GravitBorderSubtle)

                                    // 6. Folders First · + New Folder · Refresh
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(if (foldersFirst) GravitPillFill else GravitTitanium)
                                                .clickable { onToggleFoldersFirst() }
                                                .padding(horizontal = 9.dp, vertical = 6.dp)
                                        ) {
                                            Text(
                                                text = if (foldersFirst) "✓ Folders" else "Folders",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = if (foldersFirst) GravitPillText else GravitTextPrimary
                                            )
                                        }
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(CircleShape)
                                                .background(GravitTitanium)
                                                .border(0.6.dp, GravitBorderSubtle, CircleShape)
                                                .clickable {
                                                    showSortMenu = false
                                                    showNewFolderDialog = true
                                                }
                                                .padding(horizontal = 9.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.CreateNewFolder,
                                                contentDescription = null,
                                                tint = GravitTextPrimary,
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                text = "New Folder",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = GravitTextPrimary,
                                                maxLines = 1
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(GravitTitanium)
                                                .border(0.6.dp, GravitBorderSubtle, CircleShape)
                                                .clickable {
                                                    onRefresh()
                                                    showSortMenu = false
                                                }
                                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                        ) {
                                            Text(
                                                text = "Refresh",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = GravitTextPrimary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Expandable Search Bar
                item {
                    AnimatedVisibility(
                        visible = showSearch,
                        enter = if (reduceMotion) fadeIn(snap()) else expandVertically(GravitMotion.uiSpring()) + fadeIn(GravitMotion.uiSpring()),
                        exit = if (reduceMotion) fadeOut(snap()) else shrinkVertically(GravitMotion.uiSpring()) + fadeOut(GravitMotion.uiSpring())
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search videos, folders, or paths", color = GravitTextMuted) },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = GravitTextSecondary, modifier = Modifier.size(18.dp)) },
                            singleLine = true,
                            shape = CircleShape,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = GravitTitanium,
                                unfocusedContainerColor = GravitTitanium,
                                focusedBorderColor = GravitIceBlue,
                                unfocusedBorderColor = GravitBorderSubtle,
                                focusedTextColor = GravitTextPrimary,
                                unfocusedTextColor = GravitTextPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 10.dp)
                        )
                    }
                }

                // Storage Permission Banner
                if (!hasStoragePermission) {
                    item {
                        GravitBentoCard(
                            borderColor = GravitBorder,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Media Access Required", fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp, color = GravitTextPrimary)
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        "Grant video storage permission to index local folders.",
                                        fontSize = 12.5.sp,
                                        color = GravitTextSecondary
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                GravitPillButton(text = "Allow", primary = true, onClick = onRequestPermission)
                            }
                        }
                    }
                }

                val atExplorerHome = selectedTab == LibraryTab.EXPLORER && explorerPath == null && selectedFolder == null && searchQuery.isBlank() && selectedCategory == LibraryCategory.ALL
                val atVideosHome = selectedTab == LibraryTab.VIDEOS && selectedFolder == null && searchQuery.isBlank() && selectedCategory == LibraryCategory.ALL

                // Clean Library Telemetry Summary Strip (on Videos tab or inside folder)
                if (videos.isNotEmpty() && (selectedTab == LibraryTab.VIDEOS || selectedFolder != null)) {
                    item {
                        val totalSizeBytes = remember(filteredVideos) { filteredVideos.sumOf { it.sizeBytes } }
                        val inProgressCount = remember(filteredVideos) { filteredVideos.count { it.resumePositionMs > 1000L } }
                        val totalDurationMs = remember(filteredVideos) { filteredVideos.sumOf { it.durationMs } }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val countWord = if (filteredVideos.size == 1) "VIDEO" else "VIDEOS"
                            val summary = buildString {
                                append("${filteredVideos.size} $countWord")
                                if (inProgressCount > 0) append(" · $inProgressCount IN PROGRESS")
                                if (totalDurationMs > 0L) append(" · ${formatTimeMs(totalDurationMs)}")
                            }
                            Text(
                                text = summary,
                                style = GravitMonoStyle,
                                fontSize = 10.5.sp,
                                color = GravitTextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = formatSize(totalSizeBytes),
                                style = GravitMonoStyle,
                                fontSize = 10.5.sp,
                                color = GravitTextSecondary
                            )
                        }
                    }
                } else {
                    item { Spacer(Modifier.height(6.dp)) }
                }

                // Continue Watching Carousel (Explorer Home or Videos Home)
                if (continueWatching.isNotEmpty() && (atExplorerHome || atVideosHome)) {
                    item {
                        Spacer(Modifier.height(8.dp))
                        SectionTitleRow("Continue Watching", "${continueWatching.size} in progress", accentDot = true)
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

                // Recently Added Shelf (Explorer Home · All)
                if (recentlyAdded.isNotEmpty() && atExplorerHome) {
                    item {
                        SectionTitleRow("Recently Added", "Latest media")
                        Spacer(Modifier.height(10.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(recentlyAdded, key = { "rec_${it.id}_${it.uri}" }) { video ->
                                GravitCompactReelCard(
                                    video = video,
                                    isFavorite = video.uri.toString() in favoriteUris,
                                    onClick = { onPlayVideo(video) },
                                    onToggleFavorite = { onToggleFavorite(video) }
                                )
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                    }
                }

                // Loading Skeleton State (debounced so instant cached opens don't flicker)
                if (showSkeleton && isLoading && videos.isEmpty()) {
                    item {
                        Column(
                            modifier = Modifier.padding(horizontal = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            repeat(4) { GravitSkeletonRow() }
                        }
                    }
                }

                // GX Jam Home Entry Card (hidden if native crypto unavailable)
                if (jamAvailable && selectedFolder == null && explorerPath == null && searchQuery.isBlank() && selectedCategory == LibraryCategory.ALL) {
                    item {
                        HomeJamSectionCard(
                            onStartJam = onStartJam,
                            onJoinJam = onJoinJam,
                            onOpenFriends = onOpenJamFriends,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                }

                // Main Workspace Content (Explorer / Folders / Videos)
                item {
                    val navKey = Triple(selectedTab, explorerPath, selectedFolder?.path to selectedCategory)
                    AnimatedContent(
                        targetState = navKey,
                        transitionSpec = {
                            if (reduceMotion) {
                                fadeIn(snap()) togetherWith fadeOut(snap())
                            } else {
                                val tabChanged = targetState.first != initialState.first
                                val forward = if (tabChanged) {
                                    targetState.first.ordinal > initialState.first.ordinal
                                } else {
                                    (targetState.second != null && initialState.second == null) ||
                                        (targetState.third.first != null && initialState.third.first == null) ||
                                        ((targetState.second?.length ?: 0) > (initialState.second?.length ?: 0))
                                }
                                val slideDir = if (forward) 1 else -1
                                (slideInHorizontally(GravitMotion.uiSpring()) { it / 6 * slideDir } + fadeIn(GravitMotion.uiSpring())) togetherWith
                                    (slideOutHorizontally(GravitMotion.uiSpring()) { -it / 6 * slideDir } + fadeOut(GravitMotion.uiSpring()))
                            }
                        },
                        label = "libraryNav"
                    ) { (tab, curExplorerPath, folderAndCat) ->
                        val activeCat = folderAndCat.second
                        Column(modifier = Modifier.fillMaxWidth()) {
                            if (tab == LibraryTab.EXPLORER && selectedFolder == null && curExplorerPath == null && activeCat != LibraryCategory.ALL) {
                                Spacer(Modifier.height(8.dp))
                                if (filteredVideos.isEmpty() && !isLoading) {
                                    GravitEmptyStateCard(
                                        title = when (activeCat) {
                                            LibraryCategory.FAVORITES -> "No Favorites Yet"
                                            LibraryCategory.WATCHING -> "Nothing In Progress"
                                            else -> "No ${activeCat.label} Videos"
                                        },
                                        subtitle = when (activeCat) {
                                            LibraryCategory.FAVORITES -> "Star any video from the library or menu to keep it pinned here."
                                            LibraryCategory.WATCHING -> "Videos you start watching will appear here with your saved progress."
                                            else -> "Try switching filters or opening a video file."
                                        }
                                    )
                                } else {
                                    VideoCollection(
                                        videos = filteredVideos,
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
                            } else if (tab == LibraryTab.EXPLORER && selectedFolder == null) {
                                val contents = if (curExplorerPath == null) null else explorerContents
                                if (curExplorerPath == null || contents == null) {
                                    if (volumes.isNotEmpty()) {
                                        SectionTitleRow("Storage Locations", "${volumes.size} ${if (volumes.size == 1) "volume" else "volumes"}")
                                        Spacer(Modifier.height(8.dp))
                                        GravitBentoCard(modifier = Modifier.padding(horizontal = 20.dp)) {
                                            volumes.forEachIndexed { idx, vol ->
                                                GravitDirectoryRow(
                                                    title = vol.label,
                                                    subtitle = "${vol.folderCount} ${if (vol.folderCount == 1) "folder" else "folders"}  ·  ${vol.videoCount} ${if (vol.videoCount == 1) "video" else "videos"}  ·  ${formatSize(vol.totalSizeBytes)}",
                                                    hasNew = vol.hasNew,
                                                    onClick = {
                                                        selectedCategory = LibraryCategory.ALL
                                                        explorerPath = vol.rootPath
                                                    }
                                                )
                                                if (idx < volumes.lastIndex) {
                                                    HorizontalDivider(
                                                        modifier = Modifier.padding(start = 74.dp),
                                                        thickness = 0.5.dp,
                                                        color = GravitBorderSubtle
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    val (subfolders, directVideos) = contents
                                    if (subfolders.isEmpty() && directVideos.isEmpty()) {
                                        GravitEmptyStateCard(
                                            title = "Nothing Here",
                                            subtitle = "No matching videos or subfolders in this directory."
                                        )
                                    }
                                    if (foldersFirst && subfolders.isNotEmpty()) {
                                        SectionTitleRow("Folders", "${subfolders.size}")
                                        Spacer(Modifier.height(6.dp))
                                        GravitBentoCard(modifier = Modifier.padding(horizontal = 20.dp)) {
                                            subfolders.forEachIndexed { idx, sf ->
                                                GravitDirectoryRow(
                                                    title = sf.name,
                                                    subtitle = "${sf.videoCount} ${if (sf.videoCount == 1) "video" else "videos"}  ·  ${formatSize(sf.totalSizeBytes)}",
                                                    hasNew = sf.hasNew,
                                                    onClick = { explorerPath = sf.path }
                                                )
                                                if (idx < subfolders.lastIndex) {
                                                    HorizontalDivider(
                                                        modifier = Modifier.padding(start = 74.dp),
                                                        thickness = 0.5.dp,
                                                        color = GravitBorderSubtle
                                                    )
                                                }
                                            }
                                        }
                                        Spacer(Modifier.height(14.dp))
                                    }
                                    if (directVideos.isNotEmpty()) {
                                        SectionTitleRow("Videos", "${directVideos.size}")
                                        Spacer(Modifier.height(6.dp))
                                        VideoCollection(
                                            videos = directVideos,
                                            viewMode = viewMode,
                                            displayMode = displayMode,
                                            favoriteUris = favoriteUris,
                                            onPlayVideo = onPlayVideo,
                                            onToggleFavorite = onToggleFavorite,
                                            onShareVideo = onShareVideo,
                                            onShowVideoInfo = onShowVideoInfo,
                                            onDeleteVideo = onDeleteVideo
                                        )
                                        Spacer(Modifier.height(14.dp))
                                    }
                                    if (!foldersFirst && subfolders.isNotEmpty()) {
                                        SectionTitleRow("Folders", "${subfolders.size}")
                                        Spacer(Modifier.height(6.dp))
                                        GravitBentoCard(modifier = Modifier.padding(horizontal = 20.dp)) {
                                            subfolders.forEachIndexed { idx, sf ->
                                                GravitDirectoryRow(
                                                    title = sf.name,
                                                    subtitle = "${sf.videoCount} ${if (sf.videoCount == 1) "video" else "videos"}  ·  ${formatSize(sf.totalSizeBytes)}",
                                                    hasNew = sf.hasNew,
                                                    onClick = { explorerPath = sf.path }
                                                )
                                                if (idx < subfolders.lastIndex) {
                                                    HorizontalDivider(
                                                        modifier = Modifier.padding(start = 74.dp),
                                                        thickness = 0.5.dp,
                                                        color = GravitBorderSubtle
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            } else if (tab == LibraryTab.FOLDERS && selectedFolder == null) {
                                if (filteredFolders.isEmpty() && !isLoading) {
                                    GravitEmptyStateCard(
                                        title = "No Folders Found",
                                        subtitle = "Open a local file or allow media access to browse folders."
                                    )
                                } else if (filteredFolders.isNotEmpty()) {
                                    GravitBentoCard(modifier = Modifier.padding(horizontal = 20.dp)) {
                                        filteredFolders.forEachIndexed { index, folder ->
                                            GravitDirectoryRow(
                                                title = folder.name,
                                                subtitle = "${folder.videos.size} ${if (folder.videos.size == 1) "video" else "videos"}  ·  ${formatSize(folder.totalSizeBytes)}",
                                                hasNew = folder.hasNew,
                                                onClick = { selectedFolder = folder }
                                            )
                                            if (index < filteredFolders.lastIndex) {
                                                HorizontalDivider(
                                                    modifier = Modifier.padding(start = 74.dp),
                                                    thickness = 0.5.dp,
                                                    color = GravitBorderSubtle
                                                )
                                            }
                                        }
                                    }
                                }
                            } else if (filteredVideos.isEmpty() && !isLoading) {
                                GravitEmptyStateCard(
                                    title = when (selectedCategory) {
                                        LibraryCategory.FAVORITES -> "No Favorites Yet"
                                        LibraryCategory.WATCHING -> "Nothing In Progress"
                                        else -> "No Matching Videos"
                                    },
                                    subtitle = when (selectedCategory) {
                                        LibraryCategory.FAVORITES -> "Star any video from the library or menu to keep it pinned here."
                                        LibraryCategory.WATCHING -> "Videos you start watching will appear here with your saved progress."
                                        else -> "Try clearing your search, switching categories, or opening a video file."
                                    }
                                )
                            } else if (filteredVideos.isNotEmpty()) {
                                VideoCollection(
                                    videos = filteredVideos,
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
                    }
                }
            }

            // Soft multi-stop bottom fade scrim behind floating nav dock for crisp legibility
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(124.dp)
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            0.42f to GravitVoid.copy(alpha = 0.48f),
                            0.78f to GravitVoid.copy(alpha = 0.88f),
                            1.0f to GravitVoid.copy(alpha = 0.98f)
                        )
                    )
            )

            // Simple Compact Floating Continue / Play Button above Floating Nav
            AnimatedVisibility(
                visible = continueTarget != null && !showSortMenu,
                enter = if (reduceMotion) fadeIn(snap()) else scaleIn(initialScale = 0.86f, animationSpec = GravitMotion.microSpring()) + fadeIn(GravitMotion.uiSpring()),
                exit = if (reduceMotion) fadeOut(snap()) else scaleOut(targetScale = 0.86f, animationSpec = GravitMotion.microSpring()) + fadeOut(GravitMotion.uiSpring()),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 20.dp, bottom = 86.dp)
            ) {
                continueTarget?.let { target ->
                    GravitFloatingContinueFab(
                        video = target,
                        onClick = { onPlayVideo(target) }
                    )
                }
            }

            // Floating Bottom Navigation Dock (Folders · Videos · Explorer)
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
                    .padding(horizontal = 24.dp, vertical = 12.dp)
            )
        }
    }

    if (showStreamDialog) {
        var urlText by remember {
            mutableStateOf(recentStreams.firstOrNull() ?: "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4")
        }
        var uaText by remember { mutableStateOf(httpUserAgent) }
        AlertDialog(
            onDismissRequest = { showStreamDialog = false },
            containerColor = GravitTitanium,
            shape = RoundedCornerShape(26.dp),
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
                                        color = GravitIceBlue,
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
                            onUpdateHttpUserAgent(uaText.trim().ifBlank { "GXPlayer/2.0 (Android)" })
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
            containerColor = GravitTitanium,
            shape = RoundedCornerShape(26.dp),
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
}

@Composable
private fun VideoCollection(
    videos: List<VideoItem>,
    viewMode: LibraryViewMode,
    displayMode: LibraryDisplayMode,
    favoriteUris: Set<String>,
    onPlayVideo: (VideoItem) -> Unit,
    onToggleFavorite: (VideoItem) -> Unit,
    onShareVideo: (VideoItem) -> Unit,
    onShowVideoInfo: (VideoItem) -> Unit,
    onDeleteVideo: (VideoItem) -> Unit
) {
    val reduceMotion = rememberReduceMotion()
    AnimatedContent(
        targetState = viewMode to displayMode,
        transitionSpec = {
            if (reduceMotion) {
                fadeIn(snap()) togetherWith fadeOut(snap())
            } else {
                fadeIn(GravitMotion.uiSpring()) togetherWith fadeOut(GravitMotion.uiSpring())
            }
        },
        label = "videoCollectionViewMode"
    ) { (mode, density) ->
        when (mode) {
            LibraryViewMode.LIST -> {
                GravitBentoCard(modifier = Modifier.padding(horizontal = 20.dp)) {
                    videos.forEachIndexed { index, video ->
                        GravitVideoRow(
                            video = video,
                            isFavorite = video.uri.toString() in favoriteUris,
                            displayMode = density,
                            onClick = { onPlayVideo(video) },
                            onToggleFavorite = { onToggleFavorite(video) },
                            onShare = { onShareVideo(video) },
                            onShowInfo = { onShowVideoInfo(video) },
                            onDelete = { onDeleteVideo(video) }
                        )
                        if (index < videos.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = if (density == LibraryDisplayMode.COMPACT) 94.dp else 114.dp),
                                thickness = 0.5.dp,
                                color = GravitBorderSubtle
                            )
                        }
                    }
                }
            }

            LibraryViewMode.DETAILS -> {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(if (density == LibraryDisplayMode.COMPACT) 7.dp else 10.dp)
                ) {
                    videos.forEach { video ->
                        GravitVideoDetailsCard(
                            video = video,
                            isFavorite = video.uri.toString() in favoriteUris,
                            displayMode = density,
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
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(if (density == LibraryDisplayMode.COMPACT) 9.dp else 12.dp)
                ) {
                    videos.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(if (density == LibraryDisplayMode.COMPACT) 9.dp else 12.dp)
                        ) {
                            pair.forEach { video ->
                                Box(modifier = Modifier.weight(1f)) {
                                    GravitVideoGridCard(
                                        video = video,
                                        isFavorite = video.uri.toString() in favoriteUris,
                                        displayMode = density,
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
            }

            LibraryViewMode.FLEX -> {
                // Editorial Flex Flow: alternating 16:9 showcase hero card + asymmetric weighted pairs
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(if (density == LibraryDisplayMode.COMPACT) 9.dp else 12.dp)
                ) {
                    videos.chunked(3).forEachIndexed { groupIdx, group ->
                        val hero = group.first()
                        GravitVideoFlexHeroCard(
                            video = hero,
                            isFavorite = hero.uri.toString() in favoriteUris,
                            displayMode = density,
                            onClick = { onPlayVideo(hero) },
                            onToggleFavorite = { onToggleFavorite(hero) },
                            onShare = { onShareVideo(hero) },
                            onShowInfo = { onShowVideoInfo(hero) },
                            onDelete = { onDeleteVideo(hero) }
                        )
                        val pair = group.drop(1)
                        if (pair.isNotEmpty()) {
                            val leftWeight = if (groupIdx % 2 == 0) 1.28f else 1f
                            val rightWeight = if (groupIdx % 2 == 0) 1f else 1.28f
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(if (density == LibraryDisplayMode.COMPACT) 9.dp else 12.dp)
                            ) {
                                Box(modifier = Modifier.weight(leftWeight)) {
                                    val first = pair[0]
                                    GravitVideoGridCard(
                                        video = first,
                                        isFavorite = first.uri.toString() in favoriteUris,
                                        displayMode = density,
                                        onClick = { onPlayVideo(first) },
                                        onToggleFavorite = { onToggleFavorite(first) },
                                        onShare = { onShareVideo(first) },
                                        onShowInfo = { onShowVideoInfo(first) },
                                        onDelete = { onDeleteVideo(first) }
                                    )
                                }
                                if (pair.size > 1) {
                                    Box(modifier = Modifier.weight(rightWeight)) {
                                        val second = pair[1]
                                        GravitVideoGridCard(
                                            video = second,
                                            isFavorite = second.uri.toString() in favoriteUris,
                                            displayMode = density,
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
}

@Composable
private fun SectionTitleRow(title: String, meta: String, accentDot: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(meta, style = GravitMonoStyle, fontSize = 11.5.sp, color = GravitTextMuted)
    }
}

@Composable
private fun GravitEmptyStateCard(title: String, subtitle: String) {
    GravitBentoCard(modifier = Modifier.padding(horizontal = 20.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = GravitTextPrimary)
            Spacer(Modifier.height(4.dp))
            Text(subtitle, fontSize = 13.sp, color = GravitTextSecondary)
        }
    }
}

@Composable
private fun GravitNavIconButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean = false,
    size: androidx.compose.ui.unit.Dp = 36.dp,
    iconSize: androidx.compose.ui.unit.Dp = 18.dp,
    animateMorph: Boolean = false,
    iconModifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val reduceMotion = rememberReduceMotion()
    val activeProgress by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = if (reduceMotion) snap() else GravitMotion.microSpring(),
        label = "navBtnProgress"
    )
    val bgColor = lerp(Color.Transparent, GravitPillFill, activeProgress)
    val tintColor = lerp(GravitTextPrimary, GravitPillText, activeProgress)
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(bgColor)
            .gravitPressScale(pressedScale = 0.89f, enableHaptic = true, onClick = onClick),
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
                label = "navIconMorph"
            ) { targetIcon ->
                Icon(
                    imageVector = targetIcon,
                    contentDescription = contentDescription,
                    tint = tintColor,
                    modifier = iconModifier.size(iconSize)
                )
            }
        } else {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tintColor,
                modifier = iconModifier.size(iconSize)
            )
        }
    }
}

@Composable
private fun GravitNavBackChip(
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(CircleShape)
            .background(GravitElevated)
            .border(0.6.dp, GravitBorder, CircleShape)
            .gravitPressScale(pressedScale = 0.94f, enableHaptic = true, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = label, tint = GravitTextPrimary, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(5.dp))
        Text(label, color = GravitTextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun GravitVideoProgressBar(
    progress: Float,
    rounded: Boolean = true,
    modifier: Modifier = Modifier
) {
    val shape = if (rounded) CircleShape else RoundedCornerShape(0.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(3.dp)
            .clip(shape)
            .background(GravitTrackNeutral)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .fillMaxHeight()
                .clip(shape)
                .background(GravitTextPrimary)
        )
    }
}

@Composable
private fun GravitContinueCard(video: VideoItem, onClick: () -> Unit) {
    val progress = if (video.durationMs > 0L) {
        (video.resumePositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0.03f, 1f)
    } else 0.12f

    GravitBentoCard(
        cornerRadius = 18.dp,
        modifier = Modifier
            .width(224.dp)
            .gravitPressScale(pressedScale = 0.96f, enableHaptic = true, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(118.dp)
        ) {
            AppleVideoThumbnail(
                uri = video.uri,
                shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                showPlayIconOnEmpty = false,
                showBorder = false,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.68f))
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Text(video.resolutionLabel, style = GravitMonoStyle, fontSize = 10.sp, color = Color.White)
            }
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.92f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.Black, modifier = Modifier.size(22.dp))
            }
        }
        GravitVideoProgressBar(progress = progress, rounded = false)
        val watchedPct = if (video.durationMs > 0L) {
            ((video.resumePositionMs.toFloat() / video.durationMs.toFloat()) * 100f).roundToInt().coerceIn(1, 99)
        } else 0
        val remainingMs = (video.durationMs - video.resumePositionMs).coerceAtLeast(0L)
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                video.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = GravitTextPrimary
            )
            Spacer(Modifier.height(3.dp))
            Text(
                "${formatTimeMs(video.resumePositionMs)} / ${formatTimeMs(video.durationMs)} · ${watchedPct}% seen",
                style = GravitMotion.TabularStyle,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = GravitTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(1.dp))
            Text(
                "${formatTimeMs(remainingMs)} left · ${video.folderName}",
                style = GravitMonoStyle,
                fontSize = 10.5.sp,
                color = GravitTextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun GravitCompactReelCard(
    video: VideoItem,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val hasProgress = video.durationMs > 0L && video.resumePositionMs > 1000L
    val progress = if (hasProgress) {
        (video.resumePositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0.04f, 1f)
    } else 0f

    GravitBentoCard(
        cornerRadius = 16.dp,
        modifier = Modifier
            .width(176.dp)
            .gravitPressScale(pressedScale = 0.96f, enableHaptic = true, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(96.dp)
        ) {
            AppleVideoThumbnail(
                uri = video.uri,
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                showBorder = false,
                iconSize = 22.dp,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.6f))
                    .gravitPressScale(pressedScale = 0.85f, enableHaptic = true, onClick = onToggleFavorite),
                contentAlignment = Alignment.Center
            ) {
                val reduceMotion = rememberReduceMotion()
                AnimatedContent(
                    targetState = isFavorite,
                    transitionSpec = {
                        if (reduceMotion) {
                            fadeIn(snap()) togetherWith fadeOut(snap())
                        } else {
                            (scaleIn(initialScale = 0.65f, animationSpec = GravitMotion.microSpring()) +
                                fadeIn(GravitMotion.microSpring())) togetherWith
                                (scaleOut(targetScale = 0.65f, animationSpec = GravitMotion.microSpring()) +
                                    fadeOut(GravitMotion.microSpring()))
                        }
                    },
                    label = "favStarMorph"
                ) { starred ->
                    Icon(
                        imageVector = if (starred) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = if (starred) "Remove favorite" else "Favorite",
                        tint = Color.White,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(formatTimeMs(video.durationMs), style = GravitMotion.TabularStyle, fontSize = 10.5.sp, color = Color.White)
            }
        }
        if (hasProgress) {
            GravitVideoProgressBar(progress = progress, rounded = false)
        }
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)) {
            Text(
                video.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = GravitTextPrimary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "${video.resolutionLabel} · ${formatSize(video.sizeBytes)}",
                style = GravitMonoStyle,
                fontSize = 11.sp,
                color = GravitTextMuted
            )
        }
    }
}

@Composable
private fun GravitFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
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
            .height(34.dp)
            .clip(CircleShape)
            .background(bgColor)
            .gravitPressScale(pressedScale = 0.95f, enableHaptic = true, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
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
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .gravitPressScale(pressedScale = 0.985f, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(GravitElevated),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Folder, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = GravitTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, fontSize = 12.5.sp, color = GravitTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = GravitTextMuted, modifier = Modifier.size(20.dp))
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
    val formatLabel = formatVideoFormat(video.mimeType, video.displayName)
    val dateLabel = formatShortDate(video.dateModifiedSec)
    val dimsLabel = if (video.width > 0 && video.height > 0) "${video.width}×${video.height}" else video.resolutionLabel

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .gravitPressScale(pressedScale = 0.985f, enableHaptic = true, onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 14.dp,
                    end = 6.dp,
                    top = if (compact) 8.dp else 11.dp,
                    bottom = if (hasProgress) 6.dp else if (compact) 8.dp else 11.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(if (compact) 76.dp else 98.dp)
                    .height(if (compact) 48.dp else 60.dp)
            ) {
                AppleVideoThumbnail(
                    uri = video.uri,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxSize()
                )
                if (!clean) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.Black.copy(alpha = 0.76f))
                            .padding(horizontal = 4.dp, vertical = 1.5.dp)
                    ) {
                        Text(
                            text = if (hasProgress) "${watchedPct}%" else formatTimeMs(video.durationMs),
                            style = GravitMotion.TabularStyle,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                    }
                }
            }
            Spacer(Modifier.width(if (compact) 11.dp else 14.dp))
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
                    Spacer(Modifier.height(if (compact) 2.dp else 3.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (hasProgress) {
                            Text(
                                text = "${formatTimeMs(video.resumePositionMs)} / ${formatTimeMs(video.durationMs)}",
                                style = GravitMotion.TabularStyle,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = GravitTextPrimary
                            )
                            Text("·", fontSize = 12.sp, color = GravitTextMuted)
                            Text(
                                text = "${formatTimeMs(remainingMs)} left",
                                style = GravitMotion.TabularStyle,
                                fontSize = 11.5.sp,
                                color = GravitTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Text(
                                text = formatTimeMs(video.durationMs),
                                style = GravitMotion.TabularStyle,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = GravitTextSecondary
                            )
                            Text("·", fontSize = 12.sp, color = GravitTextMuted)
                            Text(
                                text = dateLabel,
                                fontSize = 11.5.sp,
                                color = GravitTextMuted
                            )
                        }
                        if (video.subtitleUri != null) {
                            Icon(
                                Icons.Default.ClosedCaption,
                                contentDescription = "Subtitles available",
                                tint = GravitTextPrimary,
                                modifier = Modifier.size(13.5.dp)
                            )
                        }
                        if (isFavorite) {
                            Icon(
                                Icons.Default.Star,
                                contentDescription = "Favorite",
                                tint = GravitTextPrimary,
                                modifier = Modifier.size(12.5.dp)
                            )
                        }
                    }
                    if (!compact) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "$dimsLabel · $formatLabel · ${formatSize(video.sizeBytes)} · ${video.folderName}",
                            style = GravitMonoStyle,
                            fontSize = 10.8.sp,
                            color = GravitTextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Box {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickable { menuOpen = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.MoreHoriz, contentDescription = "More actions", tint = GravitTextSecondary, modifier = Modifier.size(20.dp))
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    containerColor = GravitElevated
                ) {
                    DropdownMenuItem(text = { Text("Play", color = GravitTextPrimary) }, onClick = { menuOpen = false; onClick() })
                    DropdownMenuItem(
                        text = { Text(if (isFavorite) "Remove Favorite" else "Add to Favorites", color = GravitEmber) },
                        onClick = { menuOpen = false; onToggleFavorite() }
                    )
                    DropdownMenuItem(text = { Text("Properties", color = GravitTextPrimary) }, onClick = { menuOpen = false; onShowInfo() })
                    DropdownMenuItem(text = { Text("Share", color = GravitTextPrimary) }, onClick = { menuOpen = false; onShare() })
                    if (!video.isBuiltInSample) {
                        DropdownMenuItem(text = { Text("Delete", color = GravitDestructive) }, onClick = { menuOpen = false; onDelete() })
                    }
                }
            }
        }
        if (hasProgress) {
            GravitVideoProgressBar(
                progress = progress,
                modifier = Modifier.padding(
                    start = 14.dp,
                    end = 14.dp,
                    bottom = if (compact) 8.dp else 10.dp
                )
            )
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
    val reduceMotion = rememberReduceMotion()
    val compact = displayMode == LibraryDisplayMode.COMPACT
    val clean = displayMode == LibraryDisplayMode.CLEAN
    val progress = if (video.durationMs > 0L && video.resumePositionMs > 1000L) {
        (video.resumePositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0.04f, 1f)
    } else 0f

    GravitBentoCard(
        cornerRadius = 18.dp,
        modifier = Modifier.gravitPressScale(pressedScale = 0.96f, enableHaptic = true, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compact) 90.dp else 102.dp)
        ) {
            AppleVideoThumbnail(
                uri = video.uri,
                shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                iconSize = 24.dp,
                modifier = Modifier.fillMaxSize()
            )
            if (!clean) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.6f))
                        .gravitPressScale(pressedScale = 0.88f, enableHaptic = true, onClick = onToggleFavorite),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedContent(
                        targetState = isFavorite,
                        transitionSpec = {
                            if (reduceMotion) {
                                fadeIn(snap()) togetherWith fadeOut(snap())
                            } else {
                                (scaleIn(initialScale = 0.65f, animationSpec = GravitMotion.microSpring()) +
                                    fadeIn(GravitMotion.microSpring())) togetherWith
                                    (scaleOut(targetScale = 0.65f, animationSpec = GravitMotion.microSpring()) +
                                        fadeOut(GravitMotion.microSpring()))
                            }
                        },
                        label = "gridCardFavStar"
                    ) { starred ->
                        Icon(
                            imageVector = if (starred) Icons.Default.Star else Icons.Default.StarBorder,
                            contentDescription = "Favorite",
                            tint = Color.White,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(7.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.74f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(formatTimeMs(video.durationMs), style = GravitMotion.TabularStyle, fontSize = 10.5.sp, color = Color.White)
                }
            }
        }
        val hasProgress = video.durationMs > 0L && video.resumePositionMs > 1000L
        if (hasProgress) {
            GravitVideoProgressBar(progress = progress, rounded = false)
        }
        val watchedPct = if (hasProgress) {
            ((video.resumePositionMs.toFloat() / video.durationMs.toFloat()) * 100f).roundToInt().coerceIn(1, 99)
        } else 0
        val remainingMs = (video.durationMs - video.resumePositionMs).coerceAtLeast(0L)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 11.dp, end = 2.dp, top = if (compact) 6.dp else 8.dp, bottom = if (compact) 7.dp else 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(video.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = GravitTextPrimary)
                if (!clean) {
                    Spacer(Modifier.height(2.dp))
                    if (hasProgress) {
                        Text(
                            "${formatTimeMs(video.resumePositionMs)} / ${formatTimeMs(video.durationMs)} · ${watchedPct}%",
                            style = GravitMotion.TabularStyle,
                            fontSize = 10.8.sp,
                            fontWeight = FontWeight.Medium,
                            color = GravitTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${formatTimeMs(remainingMs)} left · ${video.resolutionLabel} · ${formatSize(video.sizeBytes)}",
                            style = GravitMonoStyle,
                            fontSize = 10.sp,
                            color = GravitTextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            "${video.resolutionLabel} · ${formatSize(video.sizeBytes)} · ${video.folderName}",
                            style = GravitMonoStyle,
                            fontSize = 10.5.sp,
                            color = GravitTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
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
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    containerColor = GravitElevated
                ) {
                    DropdownMenuItem(
                        text = { Text(if (isFavorite) "Remove Favorite" else "Add to Favorites", color = GravitEmber) },
                        onClick = { menuOpen = false; onToggleFavorite() }
                    )
                    DropdownMenuItem(text = { Text("Properties", color = GravitTextPrimary) }, onClick = { menuOpen = false; onShowInfo() })
                    DropdownMenuItem(text = { Text("Share", color = GravitTextPrimary) }, onClick = { menuOpen = false; onShare() })
                    if (!video.isBuiltInSample) {
                        DropdownMenuItem(text = { Text("Delete", color = GravitDestructive) }, onClick = { menuOpen = false; onDelete() })
                    }
                }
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
    val reduceMotion = rememberReduceMotion()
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
        cornerRadius = 18.dp,
        modifier = Modifier
            .fillMaxWidth()
            .gravitPressScale(pressedScale = 0.985f, enableHaptic = true, onClick = onClick)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = if (compact) 10.dp else 12.dp,
                        end = if (compact) 10.dp else 12.dp,
                        top = if (compact) 10.dp else 12.dp,
                        bottom = if (hasProgress) 8.dp else if (compact) 10.dp else 12.dp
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
                        shape = RoundedCornerShape(12.dp),
                        showBorder = false,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (!clean) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(5.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(Color.Black.copy(alpha = 0.72f))
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Text(video.resolutionLabel, style = GravitMonoStyle, fontSize = 9.5.sp, color = Color.White)
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(5.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(Color.Black.copy(alpha = 0.72f))
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Text(formatTimeMs(video.durationMs), style = GravitMotion.TabularStyle, fontSize = 9.5.sp, color = Color.White)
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
                Spacer(Modifier.height(3.dp))
                Text(
                    text = if (hasProgress) {
                        "${formatTimeMs(video.resumePositionMs)} / ${formatTimeMs(video.durationMs)} (${watchedPct}%) · ${formatTimeMs(remainingMs)} left"
                    } else {
                        "${formatTimeMs(video.durationMs)} · ${video.folderName} · $formatLabel · $dateLabel"
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 11.5.sp,
                    fontWeight = if (hasProgress) FontWeight.Medium else FontWeight.Normal,
                    color = if (hasProgress) GravitTextPrimary else GravitTextSecondary
                )
                if (hasProgress) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${video.folderName} · $formatLabel · $dateLabel",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 11.sp,
                        color = GravitTextMuted
                    )
                }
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
                            tint = GravitTextPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .gravitPressScale(pressedScale = 0.88f, enableHaptic = true, onClick = onToggleFavorite),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedContent(
                        targetState = isFavorite,
                        transitionSpec = {
                            if (reduceMotion) {
                                fadeIn(snap()) togetherWith fadeOut(snap())
                            } else {
                                (scaleIn(initialScale = 0.65f, animationSpec = GravitMotion.microSpring()) +
                                    fadeIn(GravitMotion.microSpring())) togetherWith
                                    (scaleOut(targetScale = 0.65f, animationSpec = GravitMotion.microSpring()) +
                                        fadeOut(GravitMotion.microSpring()))
                            }
                        },
                        label = "detailsFavStar"
                    ) { starred ->
                        Icon(
                            imageVector = if (starred) Icons.Default.Star else Icons.Default.StarBorder,
                            contentDescription = "Favorite",
                            tint = if (starred) GravitTextPrimary else GravitTextMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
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
            if (hasProgress) {
                GravitVideoProgressBar(
                    progress = progress,
                    modifier = Modifier.padding(
                        start = if (compact) 10.dp else 12.dp,
                        end = if (compact) 10.dp else 12.dp,
                        bottom = if (compact) 9.dp else 11.dp
                    )
                )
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
    val reduceMotion = rememberReduceMotion()
    val compact = displayMode == LibraryDisplayMode.COMPACT
    val clean = displayMode == LibraryDisplayMode.CLEAN
    val progress = if (video.durationMs > 0L && video.resumePositionMs > 1000L) {
        (video.resumePositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0.04f, 1f)
    } else 0f

    GravitBentoCard(
        cornerRadius = 20.dp,
        modifier = Modifier
            .fillMaxWidth()
            .gravitPressScale(pressedScale = 0.975f, enableHaptic = true, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compact) 148.dp else 174.dp)
        ) {
            AppleVideoThumbnail(
                uri = video.uri,
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                iconSize = 28.dp,
                showBorder = false,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Black.copy(alpha = 0.25f), Color.Transparent, Color.Black.copy(alpha = 0.78f))
                        )
                    )
            )
            if (!clean) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.68f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(video.resolutionLabel, style = GravitMonoStyle, fontSize = 10.5.sp, color = Color.White)
                    }
                    if (video.subtitleUri != null) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.68f))
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Text("CC", style = GravitMonoStyle, fontSize = 10.5.sp, color = Color.White)
                        }
                    }
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.62f))
                    .gravitPressScale(pressedScale = 0.88f, enableHaptic = true, onClick = onToggleFavorite),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = isFavorite,
                    transitionSpec = {
                        if (reduceMotion) fadeIn(snap()) togetherWith fadeOut(snap())
                        else (scaleIn(initialScale = 0.65f, animationSpec = GravitMotion.microSpring()) + fadeIn(GravitMotion.microSpring())) togetherWith
                            (scaleOut(targetScale = 0.65f, animationSpec = GravitMotion.microSpring()) + fadeOut(GravitMotion.microSpring()))
                    },
                    label = "flexHeroFav"
                ) { starred ->
                    Icon(
                        imageVector = if (starred) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = "Favorite",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.92f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.Black, modifier = Modifier.size(24.dp))
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.74f))
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Text(formatTimeMs(video.durationMs), style = GravitMotion.TabularStyle, fontSize = 11.sp, color = Color.White)
            }
        }
        val hasProgress = video.durationMs > 0L && video.resumePositionMs > 1000L
        if (hasProgress) {
            GravitVideoProgressBar(progress = progress, rounded = false)
        }
        val watchedPct = if (hasProgress) {
            ((video.resumePositionMs.toFloat() / video.durationMs.toFloat()) * 100f).roundToInt().coerceIn(1, 99)
        } else 0
        val remainingMs = (video.durationMs - video.resumePositionMs).coerceAtLeast(0L)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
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
                Spacer(Modifier.height(2.dp))
                Text(
                    if (hasProgress) {
                        "${formatTimeMs(video.resumePositionMs)} / ${formatTimeMs(video.durationMs)} (${watchedPct}%) · ${formatTimeMs(remainingMs)} left · ${video.folderName}"
                    } else {
                        "${video.folderName} · ${formatSize(video.sizeBytes)} · ${formatVideoFormat(video.mimeType, video.displayName)}"
                    },
                    style = GravitMonoStyle,
                    fontSize = 11.sp,
                    color = if (hasProgress) GravitTextPrimary else GravitTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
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
        containerColor = GravitElevated
    ) {
        DropdownMenuItem(text = { Text("Play", color = GravitTextPrimary) }, onClick = { onDismiss(); onPlay() })
        DropdownMenuItem(
            text = { Text(if (isFavorite) "Remove Favorite" else "Add to Favorites", color = GravitTextPrimary) },
            onClick = { onDismiss(); onToggleFavorite() }
        )
        DropdownMenuItem(text = { Text("Properties", color = GravitTextPrimary) }, onClick = { onDismiss(); onShowInfo() })
        DropdownMenuItem(text = { Text("Share", color = GravitTextPrimary) }, onClick = { onDismiss(); onShare() })
        if (!isBuiltInSample) {
            DropdownMenuItem(text = { Text("Delete", color = GravitDestructive) }, onClick = { onDismiss(); onDelete() })
        }
    }
}

@Composable
private fun GravitFloatingContinueFab(
    video: VideoItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = GravitIsDark
    val hasProgress = video.durationMs > 0L && video.resumePositionMs > 1000L
    val progress = if (hasProgress) {
        (video.resumePositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0.03f, 0.99f)
    } else 0f

    val containerColor = GravitPillFill
    val contentColor = GravitPillText
    val trackRingColor = contentColor.copy(alpha = 0.18f)

    Box(
        modifier = modifier
            .size(52.dp)
            .shadow(
                elevation = if (isDark) 16.dp else 10.dp,
                shape = CircleShape,
                ambientColor = Color.Black.copy(alpha = if (isDark) 0.45f else 0.12f),
                spotColor = Color.Black.copy(alpha = if (isDark) 0.65f else 0.18f)
            )
            .clip(CircleShape)
            .background(containerColor)
            .border(0.75.dp, GravitBorder, CircleShape)
            .gravitPressScale(pressedScale = 0.92f, enableHaptic = true, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (hasProgress) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(5.dp)
            ) {
                val stroke = 2.2.dp.toPx()
                drawCircle(
                    color = trackRingColor,
                    style = Stroke(width = stroke)
                )
                drawArc(
                    color = contentColor,
                    startAngle = -90f,
                    sweepAngle = 360f * progress,
                    useCenter = false,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
            }
        }
        Icon(
            imageVector = Icons.Default.PlayArrow,
            contentDescription = if (hasProgress) "Continue ${video.title}" else "Play ${video.title}",
            tint = contentColor,
            modifier = Modifier.size(22.dp)
        )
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
    var lastHapticIdx by remember { mutableStateOf(selectedTab.ordinal) }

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

    val trayFill = if (isDark) Color(0xEB151518) else Color(0xF5F1F1F5)
    val trayRimBrush = if (isDark) {
        Brush.verticalGradient(listOf(Color(0x42FFFFFF), Color(0x1CFFFFFF), Color(0x0AFFFFFF)))
    } else {
        Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFD5D5DC)))
    }
    val activePillFill = if (isDark) Color(0xFF28282D) else Color(0xFFFFFFFF)
    val activePillRimBrush = if (isDark) {
        Brush.verticalGradient(listOf(Color(0x36FFFFFF), Color(0x10FFFFFF)))
    } else {
        Brush.verticalGradient(listOf(Color(0xFFE6E6EC), Color(0xFFD8D8E0)))
    }
    val dockShadowElevation = if (isDark) 22.dp else 14.dp
    val dockAmbientColor = Color.Black.copy(alpha = if (isDark) 0.48f else 0.08f)
    val dockSpotColor = Color.Black.copy(alpha = if (isDark) 0.72f else 0.14f)

    Box(
        modifier = modifier
            .widthIn(max = 336.dp)
            .fillMaxWidth()
            .height(62.dp)
            .shadow(
                elevation = dockShadowElevation,
                shape = CircleShape,
                ambientColor = dockAmbientColor,
                spotColor = dockSpotColor
            )
            .clip(CircleShape)
            .background(trayFill)
            .border(width = 0.85.dp, brush = trayRimBrush, shape = CircleShape)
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

            // Gliding Elevated Pill-in-Tray Indicator
            Box(
                modifier = Modifier
                    .offset(x = tabWidth * animatedPosition)
                    .width(tabWidth)
                    .fillMaxHeight()
                    .graphicsLayer {
                        scaleX = dragPillScale
                        scaleY = dragPillScale
                    }
                    .shadow(
                        elevation = if (isDark) 6.dp else 4.dp,
                        shape = CircleShape,
                        ambientColor = Color.Black.copy(alpha = if (isDark) 0.28f else 0.06f),
                        spotColor = Color.Black.copy(alpha = if (isDark) 0.42f else 0.10f)
                    )
                    .clip(CircleShape)
                    .background(activePillFill)
                    .border(width = 0.75.dp, brush = activePillRimBrush, shape = CircleShape)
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
                        targetValue = if (isActiveVisual && !reduceMotion) 1.06f else 1f,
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
                                    .size(20.dp)
                                    .graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                    }
                            )
                        }
                        Spacer(Modifier.height(2.dp))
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

private fun formatShortDate(epochSec: Long): String {
    if (epochSec <= 0L) return "Recent"
    return SimpleDateFormat("MMM d", Locale.US).format(Date(epochSec * 1000L))
}

private fun formatSize(bytes: Long): String {
    if (bytes <= 0L) return "Stream"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) String.format("%.1f GB", mb / 1024.0) else String.format("%.1f MB", mb)
}
