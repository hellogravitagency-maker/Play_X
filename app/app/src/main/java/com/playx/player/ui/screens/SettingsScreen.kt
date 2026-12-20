package com.playx.player.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.playx.player.BuildConfig
import com.playx.player.data.AppStorageStats
import com.playx.player.data.StorageOptimizer
import com.playx.player.jam.crypto.JamCrypto
import com.playx.player.jam.crypto.JamIdentityStore
import com.playx.player.model.AppThemeMode
import com.playx.player.model.DecoderMode
import com.playx.player.model.GestureFlags
import com.playx.player.model.HdrMode
import com.playx.player.model.LibraryViewMode
import com.playx.player.model.LockTarget
import com.playx.player.model.LoopMode
import com.playx.player.model.PlayerSettings
import com.playx.player.model.ProfileAvatarStyle
import com.playx.player.model.ReverbPreset
import com.playx.player.model.StereoMode
import com.playx.player.model.StorageVolumeSummary
import com.playx.player.model.SubtitleAlignment
import com.playx.player.model.WhisperModelOption
import com.playx.player.ui.components.AppUpdateDialog
import com.playx.player.ui.components.GravitBrandBadge
import com.playx.player.ui.components.GravitIconTile
import com.playx.player.ui.components.GravitMonochromeSwitch
import com.playx.player.ui.components.GravitMotion
import com.playx.player.ui.components.GravitNavBackButton
import com.playx.player.ui.components.GravitProfileAvatar
import com.playx.player.ui.components.GravitSlider
import com.playx.player.ui.components.GravitStatusBarBlurContainer
import com.playx.player.ui.components.GravitTextField
import com.playx.player.ui.components.gravitPressScale
import com.playx.player.ui.components.gxDpadFocusable
import com.playx.player.ui.components.rememberReduceMotion
import com.playx.player.ui.components.rememberReduceTransparency
import com.playx.player.ui.components.rememberStatusBarScrollProgress
import com.playx.player.ui.theme.Echo
import com.playx.player.ui.theme.EchoEmptyState
import com.playx.player.ui.theme.EchoSearchField
import com.playx.player.ui.theme.EchoShapes
import com.playx.player.ui.theme.SquircleShape
import com.playx.player.ui.theme.eyebrow
import com.playx.player.ui.theme.GravitAccent
import com.playx.player.ui.theme.GravitBorderSubtle
import com.playx.player.ui.theme.GravitGlass
import com.playx.player.ui.theme.GravitGlassOpaque
import com.playx.player.ui.theme.GravitIsDark
import com.playx.player.ui.theme.GravitMonoStyle
import com.playx.player.ui.theme.GravitPillFill
import com.playx.player.ui.theme.GravitPillText
import com.playx.player.ui.theme.GravitProfileColors
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondaryAccessible
import com.playx.player.ui.theme.GravitTitanium
import com.playx.player.ui.theme.GravitVoid
import com.playx.player.ui.theme.GxTokens
import com.playx.player.ui.theme.GxType
import com.playx.player.update.AppUpdateManager
import com.playx.player.update.UpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

private enum class SettingsDetailRoute(val title: String, val shortLabel: String) {
    PROFILE_EDIT("Edit profile", "Profile"),
    APPEARANCE("Appearance", "Theme"),
    PLAYBACK("Playback & video", "Playback"),
    GESTURES("Gestures", "Gestures"),
    EQUALIZER("Audio & equalizer", "Audio"),
    SUBTITLES("Subtitles & AI", "Subtitles"),
    TOGETHER("Watch Together", "Together"),
    FOLDERS_STORAGE("Folders & storage", "Storage"),
    ABOUT_LEGAL("About & legal", "Legal")
}

private val EQ_PRESETS: List<Pair<String, List<Short>>> = listOf(
    "Flat" to listOf(0, 0, 0, 0, 0),
    "Rock" to listOf(500, 300, -100, 300, 500),
    "Pop" to listOf(-150, 250, 450, 200, -150),
    "Classical" to listOf(400, 200, -100, 250, 400),
    "Jazz" to listOf(300, 100, 200, 350, 200),
    "Bass Boost" to listOf(800, 500, 100, -100, -150),
    "Vocal Boost" to listOf(-250, -100, 450, 600, 200)
)

@Composable
fun SettingsScreen(
    settings: PlayerSettings,
    volumes: List<StorageVolumeSummary>,
    totalVideos: Int,
    onBack: () -> Unit,
    onRefreshLibrary: () -> Unit,
    onClearRecentStreams: () -> Unit,
    onAddCustomFolder: (String) -> Unit = {},
    onRemoveCustomFolder: (String) -> Unit = {},
    onToggleGestureFlag: (Int) -> Unit,
    onUpdateSettings: ((PlayerSettings) -> PlayerSettings) -> Unit,
    availableUpdate: UpdateInfo? = null,
    onUpdateFound: (UpdateInfo?) -> Unit = {},
    onOpenPrivateFolder: (() -> Unit)? = null,
    onOpenRecycleBin: (() -> Unit)? = null,
    recycleBinCount: Int = 0,
    jamFriendId: String = ""
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val reduceMotion = rememberReduceMotion()
    val isDark = GravitIsDark
    val backgroundColor = Echo.colors.bgGrouped
    val surfaceColor = Echo.colors.surface

    var activeRoute by remember { mutableStateOf<SettingsDetailRoute?>(null) }
    var settingsSearchQuery by remember { mutableStateOf("") }
    var uaInput by remember(settings.httpUserAgent) { mutableStateOf(settings.httpUserAgent) }
    var jamNameInput by remember(settings.jamDisplayName) { mutableStateOf(settings.jamDisplayName) }
    var profileBioInput by remember(settings.profileBio) { mutableStateOf(settings.profileBio) }

    val installedName = remember { AppUpdateManager.getInstalledVersionName(context) }
    val installedCode = remember { AppUpdateManager.getInstalledVersionCode(context) }
    var checkingOta by remember { mutableStateOf(false) }
    var otaStatus by remember(availableUpdate, installedName) {
        mutableStateOf(
            if (availableUpdate != null) "Update available: v${availableUpdate.versionName}"
            else "Up to date (v$installedName)"
        )
    }
    var otaUpdate by remember { mutableStateOf<UpdateInfo?>(null) }
    var showCurrentUpdate by remember { mutableStateOf(false) }

    val resolvedFriendId by produceState(initialValue = jamFriendId, key1 = jamFriendId) {
        if (jamFriendId.isNotBlank()) {
            value = jamFriendId
        } else if (JamCrypto.isAvailable) {
            value = withContext(Dispatchers.IO) {
                runCatching { JamIdentityStore(context).getPublicIdentity().friendId }.getOrDefault("")
            }
        }
    }

    BackHandler(enabled = activeRoute != null) {
        activeRoute = null
    }

    val listState = rememberLazyListState()
    val settingsStatusBlur = rememberStatusBarScrollProgress(listState)
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    Scaffold(
        containerColor = backgroundColor,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        modifier = Modifier.fillMaxSize()
    ) { innerPadding ->
        GravitStatusBarBlurContainer(
            scrollProgress = if (activeRoute == null) settingsStatusBlur else 0f,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
        ) {
            BoxWithConstraints(
                modifier = Modifier.fillMaxSize()
            ) {
            val horizontalMargin = if (maxWidth.value >= 600f) GxTokens.Spacing.s24 else GxTokens.Spacing.marginPhone

            Column(modifier = Modifier.fillMaxSize()) {
                val isDarkTheme = GravitIsDark
                val reduceTransparency = rememberReduceTransparency()
                val navPillFill = if (isDarkTheme) Echo.colors.surfaceRaised else if (reduceTransparency) GravitGlassOpaque else GravitGlass

                if (activeRoute != null) {
                    val currentRoute = activeRoute!!
                    val routeSubtitle = when (currentRoute) {
                        SettingsDetailRoute.PROFILE_EDIT -> "Profile & avatar"
                        SettingsDetailRoute.APPEARANCE -> "${settings.themeMode.label} theme"
                        SettingsDetailRoute.PLAYBACK -> "Decoder: ${settings.defaultDecoderMode.label}"
                        SettingsDetailRoute.GESTURES -> "Touch & speed"
                        SettingsDetailRoute.EQUALIZER -> if (settings.eqEnabled) "EQ: ${settings.eqPresetName}" else "EQ: Off"
                        SettingsDetailRoute.SUBTITLES -> "Whisper: ${settings.whisperModel.label}"
                        SettingsDetailRoute.TOGETHER -> if (settings.jamHostStreamEnabled) "Host streaming on" else "Sync only"
                        SettingsDetailRoute.FOLDERS_STORAGE -> "$totalVideos videos · ${volumes.size} ${if (volumes.size == 1) "volume" else "volumes"}"
                        SettingsDetailRoute.ABOUT_LEGAL -> "v$installedName · © 2026 Gravit"
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(top = GxTokens.Spacing.s4, bottom = GxTokens.Spacing.s6),
                        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                                .padding(horizontal = horizontalMargin),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
                            ) {
                                GravitNavBackButton(
                                    onClick = { activeRoute = null },
                                    contentDescription = "Back to Settings",
                                    modifier = Modifier.testTag("settings_back_button")
                                )

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = currentRoute.title,
                                        style = GxType.Headline.copy(fontWeight = FontWeight.Bold),
                                        color = GravitTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = routeSubtitle,
                                        style = GxType.Caption,
                                        color = GravitTextSecondaryAccessible,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Spacer(Modifier.width(GxTokens.Spacing.s8))

                            AnimatedContent(
                                targetState = currentRoute,
                                transitionSpec = {
                                    if (reduceMotion) fadeIn(snap()) togetherWith fadeOut(snap())
                                    else fadeIn(GravitMotion.fadeSpec()) togetherWith fadeOut(GravitMotion.fadeSpec())
                                },
                                label = "settingsDetailNavAction"
                            ) { route ->
                                when (route) {
                                    SettingsDetailRoute.APPEARANCE -> {
                                        Box(
                                            modifier = Modifier
                                                .defaultMinSize(
                                                    minWidth = GxTokens.Size.touchTargetAndroid,
                                                    minHeight = GxTokens.Size.touchTargetAndroid
                                                )
                                                .clip(CircleShape)
                                                .gxDpadFocusable(CircleShape)
                                                .semantics {
                                                    role = Role.Button
                                                    contentDescription = "Toggle theme"
                                                }
                                                .gravitPressScale(pressedScale = 0.94f, enableHaptic = true) {
                                                    val next = if (isDarkTheme) AppThemeMode.WHITE else AppThemeMode.DARK
                                                    onUpdateSettings { it.copy(themeMode = next) }
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(CircleShape)
                                                    .background(Echo.colors.accentFill),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = if (isDarkTheme) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                                                    contentDescription = null,
                                                    tint = Echo.colors.accent,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                    SettingsDetailRoute.PLAYBACK -> {
                                        Box(
                                            modifier = Modifier
                                                .defaultMinSize(
                                                    minWidth = GxTokens.Size.touchTargetAndroid,
                                                    minHeight = GxTokens.Size.touchTargetAndroid
                                                )
                                                .semantics {
                                                    role = Role.Button
                                                    contentDescription = "Cycle decoder"
                                                }
                                                .gravitPressScale(pressedScale = 0.94f, enableHaptic = true) {
                                                    val modes = DecoderMode.entries
                                                    val next = modes[(modes.indexOf(settings.defaultDecoderMode) + 1) % modes.size]
                                                    onUpdateSettings { it.copy(defaultDecoderMode = next) }
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .height(34.dp)
                                                    .clip(CircleShape)
                                                    .background(Echo.colors.accentFill)
                                                    .padding(horizontal = 12.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = settings.defaultDecoderMode.label,
                                                    style = Echo.type.caption1.copy(fontWeight = FontWeight.SemiBold),
                                                    color = Echo.colors.accent
                                                )
                                            }
                                        }
                                    }
                                    SettingsDetailRoute.EQUALIZER -> {
                                        Box(
                                            modifier = Modifier
                                                .defaultMinSize(
                                                    minWidth = GxTokens.Size.touchTargetAndroid,
                                                    minHeight = GxTokens.Size.touchTargetAndroid
                                                )
                                                .semantics {
                                                    role = Role.Button
                                                    contentDescription = "Toggle equalizer"
                                                }
                                                .gravitPressScale(pressedScale = 0.94f, enableHaptic = true) {
                                                    onUpdateSettings { it.copy(eqEnabled = !it.eqEnabled) }
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .height(34.dp)
                                                    .clip(CircleShape)
                                                    .background(if (settings.eqEnabled) Echo.colors.accent else Echo.colors.fill)
                                                    .padding(horizontal = 12.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = if (settings.eqEnabled) "EQ On" else "EQ Off",
                                                    style = Echo.type.caption1.copy(fontWeight = FontWeight.SemiBold),
                                                    color = if (settings.eqEnabled) Echo.colors.onAccent else Echo.colors.textPrimary
                                                )
                                            }
                                        }
                                    }
                                    SettingsDetailRoute.FOLDERS_STORAGE -> {
                                        Box(
                                            modifier = Modifier
                                                .defaultMinSize(
                                                    minWidth = GxTokens.Size.touchTargetAndroid,
                                                    minHeight = GxTokens.Size.touchTargetAndroid
                                                )
                                                .clip(CircleShape)
                                                .gxDpadFocusable(CircleShape)
                                                .semantics {
                                                    role = Role.Button
                                                    contentDescription = "Refresh library"
                                                }
                                                .gravitPressScale(pressedScale = 0.94f, enableHaptic = true, onClick = onRefreshLibrary),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(CircleShape)
                                                    .background(Echo.colors.accentFill),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Refresh,
                                                    contentDescription = null,
                                                    tint = Echo.colors.accent,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                    else -> {
                                        Box(
                                            modifier = Modifier
                                                .size(GxTokens.Size.avatarTopBar)
                                                .clip(CircleShape)
                                                .background(navPillFill),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            GravitBrandBadge(size = GxTokens.Spacing.s24)
                                        }
                                    }
                                }
                            }
                        }

                        LazyRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_subroute_strip"),
                            contentPadding = PaddingValues(horizontal = horizontalMargin),
                            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                        ) {
                            items(SettingsDetailRoute.entries, key = { it.name }) { itemRoute ->
                                val selected = itemRoute == currentRoute
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                                        .semantics {
                                            this.selected = selected
                                            role = Role.Tab
                                        }
                                        .gravitPressScale(pressedScale = 0.96f, enableHaptic = true) {
                                            activeRoute = itemRoute
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .height(GxTokens.Spacing.s32)
                                            .clip(CircleShape)
                                            .background(if (selected) Echo.colors.accent else Echo.colors.fill)
                                            .padding(horizontal = GxTokens.Spacing.s12),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = itemRoute.shortLabel,
                                            style = Echo.type.caption1.copy(
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                            ),
                                            color = if (selected) Echo.colors.onAccent else Echo.colors.textSecondary,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                AnimatedContent(
                    targetState = activeRoute,
                    transitionSpec = {
                        if (reduceMotion) {
                            fadeIn(snap()) togetherWith fadeOut(snap())
                        } else if (targetState != null) {
                            (slideInHorizontally(GravitMotion.majorSpring()) { it / 4 } + fadeIn(GravitMotion.uiSpring())) togetherWith
                                (slideOutHorizontally(GravitMotion.majorSpring()) { -it / 6 } + fadeOut(GravitMotion.uiSpring()))
                        } else {
                            (slideInHorizontally(GravitMotion.majorSpring()) { -it / 6 } + fadeIn(GravitMotion.uiSpring())) togetherWith
                                (slideOutHorizontally(GravitMotion.majorSpring()) { it / 4 } + fadeOut(GravitMotion.uiSpring()))
                        }
                    },
                    label = "settingsRoute",
                    modifier = Modifier.weight(1f)
                ) { route ->
                    if (route == null) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("settings_list"),
                            contentPadding = PaddingValues(
                                start = horizontalMargin,
                                end = horizontalMargin,
                                top = statusBarTop + GxTokens.Spacing.s4,
                                bottom = GxTokens.Spacing.s32
                            ),
                            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s20)
                        ) {
                            item(key = "settings_top_nav") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    GravitNavBackButton(
                                        onClick = onBack,
                                        contentDescription = "Back",
                                        modifier = Modifier.testTag("settings_back_button")
                                    )

                                    Box(
                                        modifier = Modifier
                                            .defaultMinSize(
                                                minWidth = GxTokens.Size.touchTargetAndroid,
                                                minHeight = GxTokens.Size.touchTargetAndroid
                                            )
                                            .clip(CircleShape)
                                            .gxDpadFocusable(CircleShape)
                                            .testTag("settings_nav_theme_toggle")
                                            .semantics {
                                                role = Role.Button
                                                contentDescription = if (isDarkTheme) "Switch to white theme" else "Switch to dark theme"
                                            }
                                            .clickable {
                                                val next = if (isDarkTheme) AppThemeMode.WHITE else AppThemeMode.DARK
                                                onUpdateSettings { it.copy(themeMode = next) }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(CircleShape)
                                                .background(Echo.colors.accentFill),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = if (isDarkTheme) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                                                contentDescription = null,
                                                tint = Echo.colors.accent,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            item(key = "large_title") {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(Echo.spacing.s3)
                                ) {
                                    Text(
                                        text = "Settings",
                                        style = Echo.type.largeTitle,
                                        color = Echo.colors.textPrimary,
                                        modifier = Modifier.semantics { heading() }
                                    )
                                    EchoSearchField(
                                        query = settingsSearchQuery,
                                        onQueryChange = { settingsSearchQuery = it },
                                        placeholder = "Search settings"
                                    )
                                }
                            }

                            val queryTrimmed = settingsSearchQuery.trim().lowercase(Locale.ROOT)
                            fun matchesFilter(vararg terms: String): Boolean {
                                if (queryTrimmed.isEmpty()) return true
                                return terms.any { it.lowercase(Locale.ROOT).contains(queryTrimmed) }
                            }

                            val speedLabel = if (settings.longPressFastSpeed == 2.0f || settings.longPressFastSpeed == 3.0f) {
                                "${settings.longPressFastSpeed.toInt()}×"
                            } else {
                                "${settings.longPressFastSpeed}×"
                            }

                            val showProfile = matchesFilter(settings.jamDisplayName, settings.profileBio, "profile", "account", "avatar", "badge", "accent", "edit")
                            val showAppearance = matchesFilter("Appearance", "theme", "dark", "white", "library view", settings.themeMode.label)
                            val showPlayback = matchesFilter("Playback", "video", "decoder", "skip", "speed", settings.defaultDecoderMode.label)
                            val showGestures = matchesFilter("Gestures", "swipe", "pinch", "drag", "tap", "double tap")
                            val showEqualizer = matchesFilter("Audio", "equalizer", "EQ", settings.stereoMode.label, settings.eqPresetName)
                            val showSubtitles = matchesFilter("Subtitles", "AI", "Whisper", settings.whisperModel.pickerLabel)

                            val showContinueWatching = matchesFilter("Continue watching", "Videos", "resume")
                            val showContinueOther = matchesFilter("Continue on another device", "sync", "mailbox", "handoff")
                            val showHdr = matchesFilter("HDR", "output", "tone-map", "SDR", "display")

                            val showTogether = matchesFilter("Watch Together", "jam", "relay", "P2P", "party")
                            val showFriendId = resolvedFriendId.isNotBlank() && matchesFilter("Friend ID", resolvedFriendId, "copy", "identity")
                            val showPrivateFolder = onOpenPrivateFolder != null && matchesFilter("Private folder", "vault", "biometric", "lock")
                            val showRecycleBin = onOpenRecycleBin != null && matchesFilter("Recycle Bin", "deleted", "recover", "trash")
                            val showStorage = matchesFilter("Folders & storage", "custom folders", "videos", "storage")
                            val showRestoreExcluded = settings.excludedFolderPaths.isNotEmpty() && matchesFilter("Restore excluded folders", "hidden", "excluded")

                            val showUpdate = matchesFilter("Software update", "Install update", "version", installedName)
                            val showAbout = matchesFilter("Copyright", "terms", "privacy", "legal", "about", "GX Player")

                            val hasAnyMatch = showProfile || showAppearance || showPlayback || showGestures ||
                                showEqualizer || showSubtitles || showContinueWatching || showContinueOther ||
                                showHdr || showTogether || showFriendId || showPrivateFolder || showRecycleBin ||
                                showStorage || showRestoreExcluded || showUpdate || showAbout

                            // 1. Profile Cell (Echo style)
                            if (showProfile) {
                                item(key = "section_profile") {
                                    SettingsSection(title = null, surfaceColor = surfaceColor) {
                                        SettingsProfileSummaryRow(
                                            settings = settings,
                                            onClick = { activeRoute = SettingsDetailRoute.PROFILE_EDIT }
                                        )
                                    }
                                }
                            }

                            // 2. Playback & appearance
                            if (showAppearance || showPlayback || showGestures || showEqualizer || showSubtitles) {
                                item(key = "section_preferences") {
                                    SettingsSection(title = "Playback & appearance", surfaceColor = surfaceColor) {
                                        var anyBefore = false
                                        if (showAppearance) {
                                            SettingsNavigationRow(
                                                title = "Appearance",
                                                description = "${settings.themeMode.label} · ${settings.libraryViewMode.label} · ${GravitProfileColors.swatchLabel(settings.accentColorArgb)}",
                                                leadingIcon = Icons.Outlined.Palette,
                                                onClick = { activeRoute = SettingsDetailRoute.APPEARANCE }
                                            )
                                            anyBefore = true
                                        }
                                        if (showPlayback) {
                                            if (anyBefore) SettingsInsetDivider()
                                            SettingsNavigationRow(
                                                title = "Playback & video",
                                                description = "${settings.defaultDecoderMode.label} · ${settings.doubleTapSeekSeconds}s skip · $speedLabel hold",
                                                leadingIcon = Icons.Outlined.PlayCircleOutline,
                                                onClick = { activeRoute = SettingsDetailRoute.PLAYBACK }
                                            )
                                            anyBefore = true
                                        }
                                        if (showGestures) {
                                            if (anyBefore) SettingsInsetDivider()
                                            SettingsNavigationRow(
                                                title = "Gestures",
                                                description = "Speed swipe, subtitle pinch, drag & tap",
                                                valueLabel = enabledGestureCountText(settings.gestureFlags),
                                                leadingIcon = Icons.Outlined.TouchApp,
                                                testTag = "settings_playback_gestures_row",
                                                onClick = { activeRoute = SettingsDetailRoute.GESTURES }
                                            )
                                            anyBefore = true
                                        }
                                        if (showEqualizer) {
                                            if (anyBefore) SettingsInsetDivider()
                                            SettingsNavigationRow(
                                                title = "Audio & equalizer",
                                                description = "${settings.stereoMode.label} · ${if (settings.eqEnabled) settings.eqPresetName else "EQ off"}",
                                                leadingIcon = Icons.Outlined.GraphicEq,
                                                testTag = "settings_equalizer_row",
                                                onClick = { activeRoute = SettingsDetailRoute.EQUALIZER }
                                            )
                                            anyBefore = true
                                        }
                                        if (showSubtitles) {
                                            if (anyBefore) SettingsInsetDivider()
                                            SettingsNavigationRow(
                                                title = "Subtitles & AI",
                                                description = "${settings.subtitleStyle.textSizeSp.roundToInt()} sp · ${settings.whisperModel.pickerLabel}",
                                                leadingIcon = Icons.Outlined.ClosedCaption,
                                                onClick = { activeRoute = SettingsDetailRoute.SUBTITLES }
                                            )
                                        }
                                    }
                                }
                            }

                            // 3. Sync & display
                            if (showContinueWatching || showContinueOther || showHdr) {
                                item(key = "section_sync_hdr") {
                                    SettingsSection(title = "Sync & display", surfaceColor = surfaceColor) {
                                        var anyBefore = false
                                        if (showContinueWatching) {
                                            SettingsToggleRow(
                                                title = "Continue watching in Videos",
                                                description = "Show the Continue watching video cards on the Videos tab",
                                                leadingIcon = Icons.Outlined.VideoLibrary,
                                                checked = settings.showContinueWatching,
                                                testTag = "settings_continue_watching_toggle",
                                                onCheckedChange = { c -> onUpdateSettings { it.copy(showContinueWatching = c) } }
                                            )
                                            anyBefore = true
                                        }
                                        if (showContinueOther) {
                                            if (anyBefore) SettingsInsetDivider()
                                            SettingsToggleRow(
                                                title = "Continue on another device",
                                                description = "Sync resume positions via encrypted mailbox",
                                                leadingIcon = Icons.Outlined.Sync,
                                                checked = settings.continueOnOtherDeviceEnabled,
                                                testTag = "settings_continue_other_device_toggle",
                                                onCheckedChange = { c -> onUpdateSettings { it.copy(continueOnOtherDeviceEnabled = c) } }
                                            )
                                            anyBefore = true
                                        }
                                        if (showHdr) {
                                            if (anyBefore) SettingsInsetDivider()
                                            SettingsPickerRow(
                                                title = "HDR output",
                                                description = "Pass HDR through on HDR displays or tone-map to SDR",
                                                options = HdrMode.entries,
                                                selected = settings.hdrMode,
                                                labelOf = { it.label },
                                                testTag = "settings_hdr_mode_row",
                                                onSelect = { mode -> onUpdateSettings { it.copy(hdrMode = mode) } }
                                            )
                                        }
                                    }
                                }
                            }

                            // 4. Watch Together & storage
                            if (showTogether || showFriendId || showPrivateFolder || showRecycleBin || showStorage || showRestoreExcluded) {
                                item(key = "section_together_storage") {
                                    SettingsSection(title = "Watch Together & storage", surfaceColor = surfaceColor) {
                                        var anyBefore = false
                                        if (showTogether) {
                                            SettingsNavigationRow(
                                                title = "Watch Together",
                                                description = if (settings.jamRelayOnly) "Relay only (IP hidden)" else "Direct LAN/P2P · Sync & reactions",
                                                leadingIcon = Icons.Outlined.Group,
                                                onClick = { activeRoute = SettingsDetailRoute.TOGETHER }
                                            )
                                            anyBefore = true
                                        }
                                        if (showFriendId) {
                                            if (anyBefore) SettingsInsetDivider()
                                            SettingsActionRow(
                                                title = "Friend ID",
                                                description = resolvedFriendId,
                                                leadingIcon = Icons.Outlined.Person,
                                                trailingIcon = Icons.Default.ContentCopy,
                                                trailingLabel = "Copy friend ID",
                                                onClick = {
                                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                    cm.setPrimaryClip(ClipData.newPlainText("Friend ID", resolvedFriendId))
                                                    Toast.makeText(context, "Friend ID copied", Toast.LENGTH_SHORT).show()
                                                }
                                            )
                                            anyBefore = true
                                        }
                                        if (showPrivateFolder) {
                                            if (anyBefore) SettingsInsetDivider()
                                            SettingsActionRow(
                                                title = "Private folder",
                                                description = "Biometric-locked vault with encrypted thumbnails",
                                                leadingIcon = Icons.Outlined.Lock,
                                                trailingIcon = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                                trailingLabel = "Open",
                                                modifier = Modifier.testTag("settings_private_folder_row"),
                                                onClick = onOpenPrivateFolder!!
                                            )
                                            anyBefore = true
                                        }
                                        if (showRecycleBin) {
                                            if (anyBefore) SettingsInsetDivider()
                                            SettingsActionRow(
                                                title = "Recycle Bin",
                                                description = if (recycleBinCount > 0) "$recycleBinCount recoverable item(s)" else "Empty · ${settings.recycleBinRetentionDays}-day recovery",
                                                leadingIcon = Icons.Outlined.DeleteOutline,
                                                trailingIcon = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                                trailingLabel = "Open",
                                                modifier = Modifier.testTag("settings_recycle_bin_row"),
                                                onClick = onOpenRecycleBin!!
                                            )
                                            anyBefore = true
                                        }
                                        if (showStorage) {
                                            if (anyBefore) SettingsInsetDivider()
                                            SettingsNavigationRow(
                                                title = "Folders & storage",
                                                description = "$totalVideos videos indexed · ${settings.customFolders.size} custom folders",
                                                leadingIcon = Icons.Outlined.FolderOpen,
                                                testTag = "settings_storage_row",
                                                onClick = { activeRoute = SettingsDetailRoute.FOLDERS_STORAGE }
                                            )
                                            anyBefore = true
                                        }
                                        if (showRestoreExcluded) {
                                            if (anyBefore) SettingsInsetDivider()
                                            SettingsActionRow(
                                                title = "Restore excluded folders",
                                                description = "${settings.excludedFolderPaths.size} hidden folder(s) excluded from library",
                                                leadingIcon = Icons.Outlined.FolderOpen,
                                                trailingLabel = "Restore all",
                                                onClick = {
                                                    onUpdateSettings { s -> s.copy(excludedFolderPaths = emptySet()) }
                                                    onRefreshLibrary()
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            // 5. About & updates
                            if (showUpdate || showAbout) {
                                item(key = "section_about_legal") {
                                    SettingsSection(title = "About & updates", surfaceColor = surfaceColor) {
                                        if (showUpdate) {
                                            SettingsActionRow(
                                                title = if (availableUpdate != null) "Install update" else "Software update",
                                                description = otaStatus,
                                                leadingIcon = Icons.Outlined.SystemUpdate,
                                                trailingIcon = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                                trailingLabel = "Software update v$installedName",
                                                onClick = {
                                                    if (availableUpdate != null) {
                                                        otaUpdate = availableUpdate
                                                    } else if (!checkingOta) {
                                                        checkingOta = true
                                                        otaStatus = "Checking for updates..."
                                                        scope.launch {
                                                            val result = AppUpdateManager.checkForUpdates(
                                                                context = context,
                                                                currentVersion = installedName,
                                                                forceCheck = true
                                                            )
                                                            checkingOta = false
                                                            result.onSuccess { found ->
                                                                onUpdateFound(found)
                                                                if (found != null) {
                                                                    otaStatus = "Update available: v${found.versionName}"
                                                                    otaUpdate = found
                                                                } else {
                                                                    otaStatus = "Up to date (v$installedName)"
                                                                    showCurrentUpdate = true
                                                                }
                                                            }.onFailure { err ->
                                                                val msg = AppUpdateManager.describeCheckError(err)
                                                                otaStatus = msg
                                                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                                            }
                                                        }
                                                    }
                                                }
                                            )
                                            if (showAbout) SettingsInsetDivider()
                                        }
                                        if (showAbout) {
                                            SettingsNavigationRow(
                                                title = "Copyright, terms & privacy",
                                                description = "GX Player v$installedName · Copyright © 2026 Gravit",
                                                leadingIcon = Icons.Outlined.Info,
                                                testTag = "settings_about_legal_row",
                                                onClick = { activeRoute = SettingsDetailRoute.ABOUT_LEGAL }
                                            )
                                        }
                                    }
                                }
                            }

                            if (!hasAnyMatch) {
                                item(key = "settings_search_empty") {
                                    EchoEmptyState(
                                        icon = Icons.Outlined.Search,
                                        title = "No matching settings",
                                        subtitle = "Try searching for playback, gestures, HDR, or storage.",
                                        actionLabel = "Clear search",
                                        onAction = { settingsSearchQuery = "" }
                                    )
                                }
                            } else if (queryTrimmed.isEmpty()) {
                                item(key = "settings_footer") {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = Echo.spacing.s2, bottom = Echo.spacing.s4),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(Echo.spacing.s2)
                                    ) {
                                        GravitBrandBadge(size = 36.dp)
                                        Text(
                                            text = "GX Player · v$installedName ($installedCode)",
                                            style = Echo.type.footnote,
                                            color = Echo.colors.textSecondary,
                                            textAlign = TextAlign.Center
                                        )
                                        Text(
                                            text = "Echo Calm · Copyright © 2026 Gravit",
                                            style = Echo.type.caption1,
                                            color = Echo.colors.textTertiary,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        SettingsSubpageContent(
                            route = route,
                            settings = settings,
                            volumes = volumes,
                            totalVideos = totalVideos,
                            surfaceColor = surfaceColor,
                            horizontalMargin = horizontalMargin,
                            uaInput = uaInput,
                            jamNameInput = jamNameInput,
                            profileBioInput = profileBioInput,
                            onUaChange = { next ->
                                uaInput = next
                                val fallbackUa = "GXPlayer/${BuildConfig.VERSION_NAME} (Android)"
                                onUpdateSettings { cur -> cur.copy(httpUserAgent = next.ifBlank { fallbackUa }) }
                            },
                            onJamNameChange = { next ->
                                val clean = next.take(24)
                                jamNameInput = clean
                                onUpdateSettings { cur -> cur.copy(jamDisplayName = clean.trim().ifBlank { "Android" }) }
                            },
                            onProfileBioChange = { next ->
                                val clean = next.take(40)
                                profileBioInput = clean
                                onUpdateSettings { cur -> cur.copy(profileBio = clean.trim()) }
                            },
                            onToggleGestureFlag = onToggleGestureFlag,
                            onUpdateSettings = onUpdateSettings,
                            onRefreshLibrary = onRefreshLibrary,
                            onClearRecentStreams = onClearRecentStreams,
                            onAddCustomFolder = onAddCustomFolder,
                            onRemoveCustomFolder = onRemoveCustomFolder
                        )
                    }
                }
            }
        }
        }
    }

    otaUpdate?.let { found ->
        AppUpdateDialog(
            update = found,
            onPostpone = { AppUpdateManager.markVersionDismissed(context, found) },
            onDismiss = { otaUpdate = null }
        )
    }
    if (showCurrentUpdate) {
        AppUpdateDialog(
            update = remember(installedName, installedCode) { AppUpdateManager.getBundledCurrentRelease(context) },
            isCurrentRelease = true,
            onDismiss = { showCurrentUpdate = false }
        )
    }
}

@Composable
private fun SettingsSubpageContent(
    route: SettingsDetailRoute,
    settings: PlayerSettings,
    volumes: List<StorageVolumeSummary>,
    totalVideos: Int,
    surfaceColor: Color,
    horizontalMargin: Dp,
    uaInput: String,
    jamNameInput: String,
    profileBioInput: String,
    onUaChange: (String) -> Unit,
    onJamNameChange: (String) -> Unit,
    onProfileBioChange: (String) -> Unit,
    onToggleGestureFlag: (Int) -> Unit,
    onUpdateSettings: ((PlayerSettings) -> PlayerSettings) -> Unit,
    onRefreshLibrary: () -> Unit,
    onClearRecentStreams: () -> Unit,
    onAddCustomFolder: (String) -> Unit,
    onRemoveCustomFolder: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = horizontalMargin,
            end = horizontalMargin,
            top = GxTokens.Spacing.s8,
            bottom = GxTokens.Spacing.s32
        ),
        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s24)
    ) {
        item(key = "subpage_title") {
            Text(
                text = route.title,
                style = GxType.LargeTitle,
                color = GravitTextPrimary,
                modifier = Modifier.semantics { heading() }
            )
        }

        when (route) {
            SettingsDetailRoute.PROFILE_EDIT -> {
                item {
                    SettingsSection(title = "Identity", surfaceColor = surfaceColor) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(GxTokens.Spacing.s16),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
                        ) {
                            val ringCol = if (settings.accentColorArgb != 0L && settings.accentColorArgb != settings.profileColorArgb) {
                                Color(settings.accentColorArgb)
                            } else null
                            GravitProfileAvatar(
                                displayName = settings.jamDisplayName,
                                avatarStyle = settings.profileAvatarStyle,
                                colorArgb = settings.profileColorArgb,
                                size = GxTokens.Spacing.s48,
                                ringColor = ringCol
                            )
                            val fieldFill = if (GravitIsDark) Echo.colors.fill else GxTokens.Colors.Light.background
                            GravitTextField(
                                value = jamNameInput,
                                onValueChange = onJamNameChange,
                                placeholder = "Display name",
                                fillColor = fieldFill,
                                modifier = Modifier.fillMaxWidth()
                            )
                            GravitTextField(
                                value = profileBioInput,
                                onValueChange = onProfileBioChange,
                                placeholder = "Short status note",
                                fillColor = fieldFill,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        SettingsInsetDivider()
                        SettingsPickerRow(
                            title = "Avatar badge",
                            description = "Symbol displayed inside your avatar",
                            options = ProfileAvatarStyle.entries,
                            selected = settings.profileAvatarStyle,
                            labelOf = { it.label },
                            onSelect = { st -> onUpdateSettings { it.copy(profileAvatarStyle = st) } }
                        )
                        SettingsInsetDivider()
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(GxTokens.Spacing.s16),
                            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
                        ) {
                            Text("Avatar color", style = GxType.Body, color = GravitTextPrimary)
                            ProfileColorSwatchRow(
                                selectedArgb = settings.profileColorArgb,
                                onSelect = { argb -> onUpdateSettings { it.copy(profileColorArgb = argb) } }
                            )
                        }
                        SettingsInsetDivider()
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(GxTokens.Spacing.s16),
                            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("App accent", style = GxType.Body, color = GravitTextPrimary)
                                if (settings.profileColorArgb != settings.accentColorArgb) {
                                    Text(
                                        text = "Match avatar",
                                        style = GxType.Footnote,
                                        color = GravitAccent,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable { onUpdateSettings { it.copy(accentColorArgb = it.profileColorArgb) } }
                                            .padding(horizontal = GxTokens.Spacing.s8, vertical = GxTokens.Spacing.s4)
                                    )
                                }
                            }
                            ProfileColorSwatchRow(
                                selectedArgb = settings.accentColorArgb,
                                onSelect = { argb -> onUpdateSettings { it.copy(accentColorArgb = argb) } }
                            )
                        }
                    }
                }
            }

            SettingsDetailRoute.APPEARANCE -> {
                item {
                    SettingsSection(title = "App color", surfaceColor = surfaceColor) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(GxTokens.Spacing.s16),
                            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "Accent color",
                                        style = Echo.type.callout.copy(fontWeight = FontWeight.Medium),
                                        color = Echo.colors.textPrimary
                                    )
                                    Text(
                                        text = "Active: ${GravitProfileColors.swatchLabel(settings.accentColorArgb)}",
                                        style = Echo.type.footnote,
                                        color = Echo.colors.textSecondary
                                    )
                                }
                                if (settings.accentColorArgb != 0L) {
                                    Text(
                                        text = "Reset",
                                        style = Echo.type.subhead.copy(fontWeight = FontWeight.SemiBold),
                                        color = Echo.colors.accent,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable { onUpdateSettings { it.copy(accentColorArgb = 0L) } }
                                            .padding(horizontal = GxTokens.Spacing.s8, vertical = GxTokens.Spacing.s4)
                                    )
                                }
                            }
                            ProfileColorSwatchRow(
                                selectedArgb = settings.accentColorArgb,
                                onSelect = { argb -> onUpdateSettings { it.copy(accentColorArgb = argb) } }
                            )
                        }
                    }
                }
                item {
                    SettingsSection(title = "Theme & layout", surfaceColor = surfaceColor) {
                        SettingsPickerRow(
                            title = "Theme",
                            description = "Choose light, dark, or system appearance",
                            options = AppThemeMode.entries,
                            selected = settings.themeMode,
                            labelOf = { it.label },
                            onSelect = { mode -> onUpdateSettings { it.copy(themeMode = mode) } }
                        )
                        SettingsInsetDivider()
                        SettingsPickerRow(
                            title = "Library layout",
                            description = "Choose list or responsive thumbnail grid",
                            options = LibraryViewMode.entries,
                            selected = settings.libraryViewMode,
                            labelOf = { it.label },
                            onSelect = { view -> onUpdateSettings { it.copy(libraryViewMode = view) } }
                        )
                        SettingsInsetDivider()
                        SettingsToggleRow(
                            title = "Show folders first",
                            description = "Keep folders pinned above files in Library",
                            checked = settings.foldersFirst,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(foldersFirst = c) } }
                        )
                        SettingsInsetDivider()
                        SettingsToggleRow(
                            title = "Show hidden media",
                            description = "Include dot-prefixed folders and files",
                            checked = settings.showHiddenFiles,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(showHiddenFiles = c) } }
                        )
                    }
                }
                item {
                    SettingsSection(title = "Visuals & accessibility", surfaceColor = surfaceColor) {
                        SettingsToggleRow(
                            title = "Ambient lighting",
                            description = "Extend subtle edge glow around video frames",
                            checked = settings.ambientGlowEnabled,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(ambientGlowEnabled = c) } }
                        )
                        SettingsInsetDivider()
                        SettingsToggleRow(
                            title = "Eye comfort filter",
                            description = "Warm overlay for late-night viewing",
                            checked = settings.nightModeEnabled,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(nightModeEnabled = c) } }
                        )
                        if (settings.nightModeEnabled) {
                            SettingsSliderBlock(
                                label = "Warmth level",
                                valueLabel = "${(settings.nightModeStrength * 100f).roundToInt()}%",
                                value = settings.nightModeStrength,
                                range = 0.05f..0.75f,
                                onValueChange = { v -> onUpdateSettings { it.copy(nightModeStrength = v) } }
                            )
                        }
                        SettingsInsetDivider()
                        SettingsToggleRow(
                            title = "Reduce motion",
                            description = "Use instant fades instead of spring motion",
                            checked = settings.reduceMotion,
                            testTag = "settings_reduce_motion_toggle",
                            onCheckedChange = { c -> onUpdateSettings { it.copy(reduceMotion = c) } }
                        )
                        SettingsInsetDivider()
                        SettingsToggleRow(
                            title = "Reduce transparency",
                            description = "Use solid surfaces instead of glass blur",
                            checked = settings.reduceTransparency,
                            testTag = "settings_reduce_transparency_toggle",
                            onCheckedChange = { c -> onUpdateSettings { it.copy(reduceTransparency = c) } }
                        )
                    }
                }
            }

            SettingsDetailRoute.PLAYBACK -> {
                item {
                    SettingsSection(title = "Engine & controls", surfaceColor = surfaceColor) {
                        SettingsPickerRow(
                            title = "Decoder",
                            description = settings.defaultDecoderMode.description,
                            options = DecoderMode.entries,
                            selected = settings.defaultDecoderMode,
                            labelOf = { it.label },
                            onSelect = { m -> onUpdateSettings { it.copy(defaultDecoderMode = m) } }
                        )
                        SettingsInsetDivider()
                        SettingsPickerRow(
                            title = "Double-tap skip",
                            description = "Seconds to jump backward or forward",
                            options = listOf(5, 10, 15, 30),
                            selected = settings.doubleTapSeekSeconds,
                            labelOf = { "${it}s" },
                            onSelect = { sec -> onUpdateSettings { it.copy(doubleTapSeekSeconds = sec) } }
                        )
                        SettingsInsetDivider()
                        SettingsPickerRow(
                            title = "Hold-to-speed rate",
                            description = "Playback speed while holding the screen",
                            options = listOf(1.5f, 2.0f, 3.0f),
                            selected = settings.longPressFastSpeed,
                            labelOf = { if (it == 2.0f || it == 3.0f) "${it.toInt()}×" else "${it}×" },
                            onSelect = { sp -> onUpdateSettings { it.copy(longPressFastSpeed = sp) } }
                        )
                        SettingsInsetDivider()
                        SettingsPickerRow(
                            title = "Controls auto-hide",
                            description = "Delay before player controls fade away",
                            options = listOf(2000, 3000, 5000, 8000),
                            selected = settings.autoHideDelayMs,
                            labelOf = { "${it / 1000}s" },
                            onSelect = { ms -> onUpdateSettings { it.copy(autoHideDelayMs = ms) } }
                        )
                        SettingsInsetDivider()
                        SettingsPickerRow(
                            title = "Repeat mode",
                            description = "Default repeat behavior for queues",
                            options = LoopMode.entries,
                            selected = settings.loopMode,
                            labelOf = { it.label },
                            onSelect = { m -> onUpdateSettings { it.copy(loopMode = m) } }
                        )
                        SettingsInsetDivider()
                        SettingsPickerRow(
                            title = "Lock button behavior",
                            description = "Choose what the player lock button locks",
                            options = listOf(LockTarget.TOUCH, LockTarget.ROTATION, LockTarget.BOTH),
                            selected = settings.lockTarget,
                            labelOf = {
                                when (it) {
                                    LockTarget.TOUCH -> "Touch"
                                    LockTarget.ROTATION -> "Rotation"
                                    else -> "Both"
                                }
                            },
                            onSelect = { t -> onUpdateSettings { it.copy(lockTarget = t) } }
                        )
                    }
                }
                item {
                    SettingsSection(title = "Behavior & network", surfaceColor = surfaceColor) {
                        SettingsToggleRow(
                            title = "Resume playback",
                            description = "Continue from where you stopped last time",
                            checked = settings.resumeEnabled,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(resumeEnabled = c) } }
                        )
                        SettingsInsetDivider()
                        SettingsToggleRow(
                            title = "Continue on another device",
                            description = "Sync resume positions via encrypted mailbox by file fingerprint",
                            checked = settings.continueOnOtherDeviceEnabled,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(continueOnOtherDeviceEnabled = c) } }
                        )
                        SettingsInsetDivider()
                        SettingsToggleRow(
                            title = "Show time remaining",
                            description = "Display remaining duration on the player bar",
                            checked = settings.showRemainingTime,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(showRemainingTime = c) } }
                        )
                        SettingsInsetDivider()
                        SettingsToggleRow(
                            title = "Shuffle queue",
                            description = "Randomize upcoming videos in folder queues",
                            checked = settings.shuffleEnabled,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(shuffleEnabled = c) } }
                        )
                        SettingsInsetDivider()
                        SettingsToggleRow(
                            title = "Auto-rotate to video",
                            description = "Match screen orientation to landscape clips",
                            checked = settings.autoRotateToVideo,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(autoRotateToVideo = c) } }
                        )
                        SettingsInsetDivider()
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s12),
                            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                        ) {
                            Text("Network User-Agent", style = GxType.Body, color = GravitTextPrimary)
                            Text(
                                "Header sent for HTTP streams and network shares",
                                style = GxType.Footnote,
                                color = GravitTextSecondaryAccessible,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            GravitTextField(
                                value = uaInput,
                                onValueChange = onUaChange,
                                placeholder = "GXPlayer/${BuildConfig.VERSION_NAME} (Android)",
                                fillColor = if (GravitIsDark) Echo.colors.fill else GxTokens.Colors.Light.background,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            SettingsDetailRoute.GESTURES -> {
                item {
                    SettingsSection(title = "Optional gestures", surfaceColor = surfaceColor) {
                        SettingsToggleRow(
                            title = "Two-finger speed swipe",
                            description = "Swipe vertically with two fingers to adjust speed",
                            checked = (settings.gestureFlags and GestureFlags.PLAYBACK_SPEED) != 0,
                            testTag = "gesture_two_finger_speed_toggle",
                            onCheckedChange = { onToggleGestureFlag(GestureFlags.PLAYBACK_SPEED) }
                        )
                        SettingsInsetDivider()
                        SettingsToggleRow(
                            title = "Subtitle pinch",
                            description = "Pinch two fingers to resize subtitles while playing",
                            checked = (settings.gestureFlags and GestureFlags.SUBTITLE_ZOOM) != 0,
                            testTag = "gesture_subtitle_pinch_toggle",
                            onCheckedChange = { onToggleGestureFlag(GestureFlags.SUBTITLE_ZOOM) }
                        )
                    }
                }
                item {
                    val otherGestures = listOf(
                        Triple(GestureFlags.SEEK, "Horizontal seek", "Drag horizontally across video to scrub"),
                        Triple(GestureFlags.VOLUME, "Right-side volume", "Swipe up or down on right half"),
                        Triple(GestureFlags.BRIGHTNESS, "Left-side brightness", "Swipe up or down on left half"),
                        Triple(GestureFlags.DOUBLE_TAP_FF_RW, "Double-tap skip", "Double-tap left or right edge to jump"),
                        Triple(GestureFlags.DOUBLE_TAP_PLAY_PAUSE, "Double-tap play or pause", "Double-tap center to pause or resume"),
                        Triple(GestureFlags.LONG_PRESS_FAST_SPEED, "Long-press speed", "Hold screen to play at fast speed"),
                        Triple(GestureFlags.ZOOM, "Pinch to zoom", "Resize video crop with two fingers"),
                        Triple(GestureFlags.PAN, "Pan while zoomed", "Drag frame while zoomed in"),
                        Triple(GestureFlags.DOUBLE_TAP_ZOOM, "Double-tap fit/crop", "Cycle fit and crop by double-tapping"),
                        Triple(GestureFlags.SUBTITLE_UP_DOWN, "Drag subtitle height", "Move subtitles up or down vertically")
                    )
                    SettingsSection(title = "Standard gestures", surfaceColor = surfaceColor) {
                        otherGestures.forEachIndexed { idx, (flag, title, desc) ->
                            SettingsToggleRow(
                                title = title,
                                description = desc,
                                checked = (settings.gestureFlags and flag) != 0,
                                onCheckedChange = { onToggleGestureFlag(flag) }
                            )
                            if (idx < otherGestures.lastIndex) SettingsInsetDivider()
                        }
                        SettingsInsetDivider()
                        SettingsActionRow(
                            title = "Restore default gestures",
                            description = "Reset optional gestures to off and keep standard controls",
                            onClick = { onUpdateSettings { it.copy(gestureFlags = GestureFlags.DEFAULT) } }
                        )
                    }
                }
            }

            SettingsDetailRoute.EQUALIZER -> {
                item {
                    SettingsSection(title = "Output & channels", surfaceColor = surfaceColor) {
                        SettingsToggleRow(
                            title = "Software volume boost",
                            description = "Amplify quiet audio tracks up to 200%",
                            checked = settings.audioBoostEnabled,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(audioBoostEnabled = c) } }
                        )
                        if (settings.audioBoostEnabled) {
                            SettingsSliderBlock(
                                label = "Boost limit",
                                valueLabel = "${settings.softwareBoostPercent}%",
                                value = settings.softwareBoostPercent.toFloat(),
                                range = 100f..200f,
                                onValueChange = { v ->
                                    onUpdateSettings { it.copy(softwareBoostPercent = v.roundToInt().coerceIn(100, 200)) }
                                }
                            )
                        }
                        SettingsInsetDivider()
                        SettingsPickerRow(
                            title = "Stereo channels",
                            description = "Choose stereo, mono mixdown, or swapped channels",
                            options = StereoMode.entries,
                            selected = settings.stereoMode,
                            labelOf = { it.label },
                            onSelect = { m -> onUpdateSettings { it.copy(stereoMode = m) } }
                        )
                    }
                }
                item {
                    val bandsHz = listOf("60 Hz", "230 Hz", "910 Hz", "3.6 kHz", "14 kHz")
                    SettingsSection(title = "Equalizer", surfaceColor = surfaceColor) {
                        SettingsToggleRow(
                            title = "Enable equalizer",
                            description = "Shape playback frequencies across 5 bands",
                            checked = settings.eqEnabled,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(eqEnabled = c) } }
                        )
                        SettingsInsetDivider()
                        SettingsPickerRow(
                            title = "Preset",
                            description = "Quick tonal balance profile",
                            options = EQ_PRESETS.map { it.first },
                            selected = settings.eqPresetName,
                            labelOf = { it },
                            onSelect = { presetName ->
                                val levels: List<Short> = EQ_PRESETS.firstOrNull { it.first == presetName }?.second
                                    ?: listOf(0, 0, 0, 0, 0)
                                onUpdateSettings { it.copy(eqEnabled = true, eqPresetName = presetName, eqBandLevelsMb = levels) }
                            }
                        )
                        bandsHz.forEachIndexed { idx, band ->
                            SettingsInsetDivider()
                            val currentMb = settings.eqBandLevelsMb.getOrElse(idx) { 0 }.toFloat()
                            SettingsSliderBlock(
                                label = band,
                                valueLabel = "${(currentMb / 100f).roundToInt()} dB",
                                value = currentMb,
                                range = -1500f..1500f,
                                onValueChange = { v ->
                                    val updated = settings.eqBandLevelsMb.toMutableList()
                                    while (updated.size <= idx) updated.add(0)
                                    updated[idx] = v.roundToInt().coerceIn(-1500, 1500).toShort()
                                    onUpdateSettings {
                                        it.copy(eqEnabled = true, eqPresetName = "Custom", eqBandLevelsMb = updated)
                                    }
                                }
                            )
                        }
                    }
                }
                item {
                    SettingsSection(title = "Spatial & dynamics", surfaceColor = surfaceColor) {
                        SettingsSliderBlock(
                            label = "Bass boost",
                            valueLabel = "${settings.bassBoostStrength / 10}%",
                            value = settings.bassBoostStrength.toFloat(),
                            range = 0f..1000f,
                            onValueChange = { v -> onUpdateSettings { it.copy(bassBoostStrength = v.roundToInt().coerceIn(0, 1000)) } }
                        )
                        SettingsInsetDivider()
                        SettingsSliderBlock(
                            label = "Virtualizer",
                            valueLabel = "${settings.virtualizerStrength / 10}%",
                            value = settings.virtualizerStrength.toFloat(),
                            range = 0f..1000f,
                            onValueChange = { v -> onUpdateSettings { it.copy(virtualizerStrength = v.roundToInt().coerceIn(0, 1000)) } }
                        )
                        SettingsInsetDivider()
                        SettingsPickerRow(
                            title = "Reverb",
                            description = "Room acoustic simulation",
                            options = ReverbPreset.entries,
                            selected = settings.reverbPreset,
                            labelOf = { it.label },
                            onSelect = { preset -> onUpdateSettings { it.copy(reverbPreset = preset) } }
                        )
                    }
                }
            }

            SettingsDetailRoute.SUBTITLES -> {
                val sub = settings.subtitleStyle
                item {
                    SettingsSection(title = "Appearance", surfaceColor = surfaceColor) {
                        SettingsSliderBlock(
                            label = "Text size",
                            valueLabel = "${sub.textSizeSp.roundToInt()} sp",
                            value = sub.textSizeSp,
                            range = 12f..36f,
                            onValueChange = { v ->
                                onUpdateSettings { it.copy(subtitleStyle = sub.copy(textSizeSp = v)) }
                            }
                        )
                        SettingsInsetDivider()
                        SettingsSliderBlock(
                            label = "Subtitle scale",
                            valueLabel = String.format(Locale.US, "%.1f×", sub.scale),
                            value = sub.scale,
                            range = 0.6f..1.8f,
                            onValueChange = { v ->
                                onUpdateSettings { it.copy(subtitleStyle = sub.copy(scale = v)) }
                            }
                        )
                        SettingsInsetDivider()
                        SettingsSliderBlock(
                            label = "Bottom margin",
                            valueLabel = "${sub.bottomPaddingDp.roundToInt()} dp",
                            value = sub.bottomPaddingDp,
                            range = 12f..120f,
                            onValueChange = { v ->
                                onUpdateSettings { it.copy(subtitleStyle = sub.copy(bottomPaddingDp = v)) }
                            }
                        )
                        SettingsInsetDivider()
                        SettingsPickerRow(
                            title = "Alignment",
                            description = "Horizontal placement for captions",
                            options = SubtitleAlignment.entries,
                            selected = sub.alignment,
                            labelOf = { it.label },
                            onSelect = { a -> onUpdateSettings { it.copy(subtitleStyle = sub.copy(alignment = a)) } }
                        )
                        SettingsInsetDivider()
                        SettingsToggleRow(
                            title = "Outline & shadow",
                            description = "Draw contrast border behind caption text",
                            checked = sub.borderEnabled,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(subtitleStyle = sub.copy(borderEnabled = c)) } }
                        )
                        SettingsInsetDivider()
                        SettingsToggleRow(
                            title = "Caption backdrop",
                            description = "Show a translucent dark pill behind subtitles",
                            checked = sub.backgroundEnabled,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(subtitleStyle = sub.copy(backgroundEnabled = c)) } }
                        )
                        SettingsInsetDivider()
                        SettingsToggleRow(
                            title = "Smooth fade",
                            description = "Gently fade subtitles in and out",
                            checked = sub.fadeOut,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(subtitleStyle = sub.copy(fadeOut = c)) } }
                        )
                        SettingsInsetDivider()
                        SubtitleColorPickerRow(
                            selectedArgb = sub.textColorArgb,
                            onSelect = { argb ->
                                onUpdateSettings { it.copy(subtitleStyle = sub.copy(textColorArgb = argb)) }
                            }
                        )
                    }
                }
                item {
                    SettingsSection(title = "Language & AI captions", surfaceColor = surfaceColor) {
                        SettingsPickerRow(
                            title = "Preferred language",
                            description = "Used locally for embedded subtitle tracks",
                            options = listOf("", "en", "es", "fr", "de", "ja", "ko", "hi", "ar"),
                            selected = settings.preferredSubtitleLanguage,
                            labelOf = { code ->
                                when (code) {
                                    "" -> "Default"
                                    "en" -> "English"
                                    "es" -> "Español"
                                    "fr" -> "Français"
                                    "de" -> "Deutsch"
                                    "ja" -> "日本語"
                                    "ko" -> "한국어"
                                    "hi" -> "हिन्दी"
                                    "ar" -> "العربية"
                                    else -> code.uppercase()
                                }
                            },
                            onSelect = { code -> onUpdateSettings { it.copy(preferredSubtitleLanguage = code) } }
                        )
                        SettingsInsetDivider()
                        SettingsPickerRow(
                            title = "Offline AI subtitle model",
                            description = "Downloaded once on first use · saved next to video or app storage",
                            options = WhisperModelOption.entries,
                            selected = settings.whisperModel,
                            labelOf = { it.pickerLabel },
                            testTag = "settings_whisper_model_row",
                            onSelect = { model -> onUpdateSettings { it.copy(whisperModel = model) } }
                        )
                        SettingsInsetDivider()
                        SettingsToggleRow(
                            title = "Translate AI subtitles to English",
                            description = "Translate speech while transcribing offline via whisper.cpp",
                            checked = settings.whisperTranslateToEnglish,
                            testTag = "settings_whisper_translate_toggle",
                            onCheckedChange = { c ->
                                onUpdateSettings { it.copy(whisperTranslateToEnglish = c) }
                            }
                        )
                    }
                }
            }

            SettingsDetailRoute.TOGETHER -> {
                item {
                    SettingsSection(title = "Privacy & network", surfaceColor = surfaceColor) {
                        SettingsToggleRow(
                            title = "Hide my IP",
                            description = "Route traffic through a server relay instead of peers",
                            checked = settings.jamRelayOnly,
                            testTag = "settings_hide_ip_toggle",
                            onCheckedChange = { c -> onUpdateSettings { it.copy(jamRelayOnly = c) } }
                        )
                        SettingsInsetDivider()
                        SettingsToggleRow(
                            title = "Stream to guests",
                            description = "Let friends watch from you if they lack a local file",
                            checked = settings.jamHostStreamEnabled,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(jamHostStreamEnabled = c) } }
                        )
                        SettingsInsetDivider()
                        SettingsToggleRow(
                            title = "Auto-stream on Wi-Fi",
                            description = "Skip host stream confirmation on Wi-Fi networks",
                            checked = settings.jamAutoStreamOnWifi,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(jamAutoStreamOnWifi = c) } }
                        )
                        SettingsInsetDivider()
                        SettingsToggleRow(
                            title = "Share online presence",
                            description = "Send an encrypted heartbeat every 60 s to friends while open",
                            checked = settings.jamPresenceEnabled,
                            testTag = "settings_presence_toggle",
                            onCheckedChange = { c -> onUpdateSettings { it.copy(jamPresenceEnabled = c) } }
                        )
                    }
                }
                item {
                    SettingsSection(title = "Sync & party HUD", surfaceColor = surfaceColor) {
                        SettingsToggleRow(
                            title = "Tight sync",
                            description = "Use stricter drift correction for local play",
                            checked = settings.jamTightSync,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(jamTightSync = c) } }
                        )
                        SettingsInsetDivider()
                        SettingsToggleRow(
                            title = "Pause on buffer",
                            description = "Wait for buffering participants before resuming",
                            checked = settings.jamPauseOnBuffer,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(jamPauseOnBuffer = c) } }
                        )
                        SettingsInsetDivider()
                        SettingsToggleRow(
                            title = "Host-only control",
                            description = "Restrict play and seek in rooms you start",
                            checked = settings.jamDefaultHostOnly,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(jamDefaultHostOnly = c) } }
                        )
                        SettingsInsetDivider()
                        SettingsToggleRow(
                            title = "Floating reactions",
                            description = "Show quick emoji reactions during watch parties",
                            checked = settings.jamShowReactions,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(jamShowReactions = c) } }
                        )
                        SettingsInsetDivider()
                        SettingsToggleRow(
                            title = "Room badge in player",
                            description = "Display participant avatars at top-right during Jam",
                            checked = settings.jamShowHudChip,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(jamShowHudChip = c) } }
                        )
                    }
                }
            }

            SettingsDetailRoute.FOLDERS_STORAGE -> {
                item {
                    var storageStats by remember { mutableStateOf<AppStorageStats?>(null) }
                    var clearingCache by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit) {
                        storageStats = StorageOptimizer.inspectStorage(context)
                    }
                    SettingsSection(title = "Cache & index", surfaceColor = surfaceColor) {
                        val stats = storageStats
                        SettingsToggleRow(
                            title = "Recycle Bin (30-day recovery)",
                            description = "Move deleted videos to Recycle Bin instead of deleting immediately",
                            checked = settings.recycleBinEnabled,
                            onCheckedChange = { enabled -> onUpdateSettings { s -> s.copy(recycleBinEnabled = enabled) } }
                        )
                        SettingsInsetDivider()
                        SettingsActionRow(
                            title = "Rescan device storage",
                            description = "$totalVideos videos across ${volumes.size} volumes",
                            trailingIcon = Icons.Default.Refresh,
                            trailingLabel = "Rescan",
                            onClick = onRefreshLibrary
                        )
                        SettingsInsetDivider()
                        SettingsActionRow(
                            title = if (clearingCache) "Clearing cache..." else "Clear app cache",
                            description = stats?.let { "${formatStorageBytes(it.totalReclaimableBytes)} reclaimable thumbnails & temp data" }
                                ?: "Calculating cache size...",
                            onClick = {
                                if (!clearingCache) {
                                    clearingCache = true
                                    scope.launch {
                                        storageStats = StorageOptimizer.clearReclaimableCaches(context)
                                        clearingCache = false
                                        Toast.makeText(context, "App cache cleared", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        )
                        if (settings.recentStreams.isNotEmpty()) {
                            SettingsInsetDivider()
                            SettingsActionRow(
                                title = "Clear recent streams",
                                description = "${settings.recentStreams.size} saved stream URLs",
                                onClick = onClearRecentStreams
                            )
                        }
                    }
                }
                item {
                    var customPathInput by remember { mutableStateOf("") }
                    SettingsSection(title = "Custom folders", surfaceColor = surfaceColor) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(GxTokens.Spacing.s16),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                        ) {
                            GravitTextField(
                                value = customPathInput,
                                onValueChange = { customPathInput = it },
                                placeholder = "/storage/emulated/0/Movies",
                                fillColor = if (GravitIsDark) Echo.colors.fill else GxTokens.Colors.Light.background,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    if (customPathInput.isNotBlank()) {
                                        onAddCustomFolder(customPathInput.trim())
                                        customPathInput = ""
                                    }
                                },
                                enabled = customPathInput.isNotBlank(),
                                modifier = Modifier
                                    .defaultMinSize(
                                        minWidth = GxTokens.Size.touchTargetAndroid,
                                        minHeight = GxTokens.Size.touchTargetAndroid
                                    )
                                    .clip(CircleShape)
                                    .background(GravitPillFill)
                                    .alpha(if (customPathInput.isNotBlank()) 1f else 0.4f)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "Add folder", tint = GravitPillText)
                            }
                        }
                        settings.customFolders.sorted().forEach { folderPath ->
                            SettingsInsetDivider()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                                    .padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s8),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = folderPath,
                                    style = GravitMonoStyle,
                                    color = GravitTextSecondaryAccessible,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { onRemoveCustomFolder(folderPath) },
                                    modifier = Modifier.defaultMinSize(
                                        minWidth = GxTokens.Size.touchTargetAndroid,
                                        minHeight = GxTokens.Size.touchTargetAndroid
                                    )
                                ) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Remove custom folder", tint = GravitTextSecondaryAccessible)
                                }
                            }
                        }
                    }
                }
            }
            SettingsDetailRoute.ABOUT_LEGAL -> {
                item {
                    SettingsSection(title = "Copyright & publisher", surfaceColor = surfaceColor) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(GxTokens.Spacing.s16),
                            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                        ) {
                            Text(
                                text = "GX Player v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                                style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                                color = GravitTextPrimary
                            )
                            Text(
                                text = "Copyright © 2026 Gravit. All rights reserved.",
                                style = GxType.Body,
                                color = GravitTextPrimary
                            )
                            Text(
                                text = "All right, title, ownership, and copyright in GX Player, GX Jam, native crates (gx_crypto, gx_jam), UI design tokens, artwork, and official builds belong exclusively to Gravit.",
                                style = GxType.Footnote,
                                color = GravitTextSecondaryAccessible
                            )
                        }
                    }
                }
                item {
                    var selectedLegalTab by remember { mutableStateOf(0) }
                    val legalTabs = listOf("Terms", "Privacy", "Notices")
                    SettingsSection(title = "Terms, policies & notices", surfaceColor = surfaceColor) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(GxTokens.Spacing.s16),
                            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                            ) {
                                legalTabs.forEachIndexed { idx, label ->
                                    val active = selectedLegalTab == idx
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                                            .clip(CircleShape)
                                            .background(if (active) GravitPillFill else if (GravitIsDark) Echo.colors.surfaceRaised else Echo.colors.fill)
                                            .gxDpadFocusable(CircleShape)
                                            .semantics {
                                                role = Role.Tab
                                                selected = active
                                            }
                                            .gravitPressScale(pressedScale = 0.96f, enableHaptic = true) {
                                                selectedLegalTab = idx
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = label,
                                            style = GxType.Caption.copy(fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium),
                                            color = if (active) GravitPillText else GravitTextPrimary,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                            val entries: List<Pair<String, String>> = when (selectedLegalTab) {
                                0 -> listOf(
                                    "1. License & Intellectual Property" to "Copyright © 2026 Gravit. All rights reserved. Gravit grants you a limited, revocable, non-transferable license to use GX Player for lawful personal playback. Do not redistribute modified builds or bypass security checks.",
                                    "2. Lawful User Media & Downloader" to "GX Player is a neutral playback utility. You are solely responsible for holding rights or permission to stream, download, cast, or share any media URL, network share, or status file.",
                                    "3. GX Jam & Private Vault" to "GX Jam signaling rooms expire automatically (10 min rooms, 5 min invites). Private Vault and Recycle Bin are stored locally (Android Keystore / BiometricPrompt) without cloud recovery.",
                                    "4. Disclaimer & Liability" to "Provided \"AS IS\" without warranties to the maximum extent permitted by law. Gravit is not liable for indirect, incidental, or local data-loss damages."
                                )
                                1 -> listOf(
                                    "1. Zero Analytics & Offline Core" to "GX Player contains no ad SDKs or behavioral analytics. Local playback, playlists, EQ, captions, Private Vault, and Recycle Bin run offline on your device.",
                                    "2. GX Jam End-to-End Encryption" to "Sync commands, file fingerprints, subtitles, reactions, and chat use SPAKE2, Noise KK, and XChaCha20-Poly1305 AEAD. Use Hide My IP (Relay Only) to prevent peer IP exposure via TURN.",
                                    "3. Network Requests & Permissions" to "Stream URLs, SMB/WebDAV/DLNA shares, Whisper model fetches, and verified OTA checks connect directly to user-chosen servers or GitHub Releases. Permissions are used solely for playback, storage, biometrics, notifications, and casting."
                                )
                                else -> listOf(
                                    "Gravit Copyright" to "Copyright © 2026 Gravit. All rights reserved.",
                                    "Android & Kotlin Components" to "Includes AndroidX Media3 / ExoPlayer, Jetpack Compose, Kotlinx, ZXing (Apache-2.0), JNA, WebRTC, and SQLCipher (BSD-3-Clause).",
                                    "Rust Native Cryptographic Crates" to "Includes gx_crypto and gx_jam using MIT / Apache-2.0 / MPL-2.0 crates audited via cargo-deny (spake2, snow, chacha20poly1305, ed25519-dalek, x25519-dalek, uniffi)."
                                )
                            }
                            entries.forEachIndexed { idx, (heading, body) ->
                                if (idx > 0) {
                                    SettingsInsetDivider()
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s3)) {
                                    Text(
                                        text = heading,
                                        style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                                        color = GravitTextPrimary
                                    )
                                    Text(
                                        text = body,
                                        style = GxType.Caption,
                                        color = GravitTextSecondaryAccessible
                                    )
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
private fun SettingsSection(
    title: String?,
    surfaceColor: Color,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = EchoShapes.card
    Column(modifier = Modifier.fillMaxWidth()) {
        if (!title.isNullOrBlank()) {
            Text(
                text = title.uppercase(),
                style = Echo.type.caption1.eyebrow(),
                color = Echo.colors.textSecondary,
                modifier = Modifier
                    .padding(horizontal = 4.dp, vertical = 8.dp)
                    .semantics { heading() }
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(surfaceColor)
                .then(
                    if (GravitIsDark) Modifier.border(Echo.spacing.hairline, Color(0x14FFFFFF), shape) else Modifier
                ),
            content = content
        )
    }
}

@Composable
private fun SettingsInsetDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 60.dp),
        thickness = Echo.spacing.hairline,
        color = if (GravitIsDark) Color(0x14FFFFFF) else Echo.colors.separator.copy(alpha = 0.35f)
    )
}

@Composable
private fun SettingsProfileSummaryRow(
    settings: PlayerSettings,
    onClick: () -> Unit
) {
    val ringCol = if (settings.accentColorArgb != 0L && settings.accentColorArgb != settings.profileColorArgb) {
        Color(settings.accentColorArgb)
    } else null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        GravitProfileAvatar(
            displayName = settings.jamDisplayName,
            avatarStyle = settings.profileAvatarStyle,
            colorArgb = settings.profileColorArgb,
            size = 52.dp,
            ringColor = ringCol
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = settings.jamDisplayName,
                style = Echo.type.title3,
                color = Echo.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = settings.profileBio.ifBlank { "Display name, bio & badge color" },
                style = Echo.type.footnote,
                color = Echo.colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = "Edit",
            style = Echo.type.subhead.copy(fontWeight = FontWeight.SemiBold),
            color = Echo.colors.accent
        )
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    description: String? = null,
    leadingIcon: ImageVector? = null,
    checked: Boolean,
    testTag: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    val mod = Modifier
        .fillMaxWidth()
        .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
        .let { if (testTag != null) it.testTag(testTag) else it }
        .gxDpadFocusable(RoundedCornerShape(GxTokens.Radius.card))
        .clickable { onCheckedChange(!checked) }
        .padding(horizontal = 16.dp, vertical = 12.dp)

    Row(
        modifier = mod,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (leadingIcon != null) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(EchoShapes.squircle(8.dp))
                    .background(Echo.colors.accentFill),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = Echo.colors.accent,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = Echo.type.callout.copy(fontWeight = FontWeight.Medium), color = Echo.colors.textPrimary)
            if (!description.isNullOrBlank()) {
                Text(
                    text = description,
                    style = Echo.type.footnote,
                    color = Echo.colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        GravitMonochromeSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SettingsNavigationRow(
    title: String,
    description: String? = null,
    valueLabel: String? = null,
    leadingIcon: ImageVector? = null,
    testTag: String? = null,
    onClick: () -> Unit
) {
    val mod = Modifier
        .fillMaxWidth()
        .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
        .let { if (testTag != null) it.testTag(testTag) else it }
        .gxDpadFocusable(RoundedCornerShape(GxTokens.Radius.card))
        .clickable(onClick = onClick)
        .padding(horizontal = 16.dp, vertical = 12.dp)

    Row(
        modifier = mod,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (leadingIcon != null) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(EchoShapes.squircle(8.dp))
                    .background(Echo.colors.accentFill),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = Echo.colors.accent,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = Echo.type.callout.copy(fontWeight = FontWeight.Medium), color = Echo.colors.textPrimary)
            if (!description.isNullOrBlank()) {
                Text(
                    text = description,
                    style = Echo.type.footnote,
                    color = Echo.colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!valueLabel.isNullOrBlank()) {
            Text(
                text = valueLabel,
                style = Echo.type.subhead,
                color = Echo.colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = Echo.colors.textTertiary
        )
    }
}

@Composable
private fun SettingsActionRow(
    title: String,
    description: String? = null,
    leadingIcon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    trailingLabel: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
            .gxDpadFocusable(RoundedCornerShape(GxTokens.Radius.card))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (leadingIcon != null) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(EchoShapes.squircle(8.dp))
                    .background(Echo.colors.accentFill),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = Echo.colors.accent,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = Echo.type.callout.copy(fontWeight = FontWeight.Medium), color = Echo.colors.textPrimary)
            if (!description.isNullOrBlank()) {
                Text(
                    text = description,
                    style = Echo.type.footnote,
                    color = Echo.colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailingIcon != null) {
            Icon(
                imageVector = trailingIcon,
                contentDescription = trailingLabel,
                tint = if (trailingIcon == Icons.Default.ContentCopy) Echo.colors.accent else Echo.colors.textTertiary
            )
        } else if (!trailingLabel.isNullOrBlank()) {
            Text(
                text = trailingLabel,
                style = Echo.type.subhead.copy(fontWeight = FontWeight.Medium),
                color = Echo.colors.accent
            )
        }
    }
}

@Composable
private fun <T> SettingsPickerRow(
    title: String,
    description: String? = null,
    options: List<T>,
    selected: T,
    labelOf: (T) -> String,
    testTag: String? = null,
    onSelect: (T) -> Unit
) {
    val reduceMotion = rememberReduceMotion()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .let { if (testTag != null) it.testTag(testTag) else it }
            .padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s12),
        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
    ) {
        Text(text = title, style = GxType.Body, color = GravitTextPrimary)
        if (!description.isNullOrBlank()) {
            Text(
                text = description,
                style = GxType.Footnote,
                color = GravitTextSecondaryAccessible,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                val bg by animateColorAsState(
                    targetValue = if (isSelected) Echo.colors.accent else Echo.colors.fill,
                    animationSpec = if (reduceMotion) snap() else GravitMotion.microSpring(),
                    label = "settingsOptionBg"
                )
                val fg by animateColorAsState(
                    targetValue = if (isSelected) Echo.colors.onAccent else Echo.colors.textPrimary,
                    animationSpec = if (reduceMotion) snap() else GravitMotion.microSpring(),
                    label = "settingsOptionFg"
                )
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                        .clip(RoundedCornerShape(GxTokens.Radius.chip))
                        .background(bg)
                        .gravitPressScale(pressedScale = 0.96f, enableHaptic = true) { onSelect(option) }
                        .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s8),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = labelOf(option),
                        style = GxType.Footnote.copy(fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium),
                        color = fg,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsSliderBlock(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s12),
        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = label, style = GxType.Body, color = GravitTextPrimary)
            Text(text = valueLabel, style = GxType.Footnote, color = GravitTextSecondaryAccessible)
        }
        GravitSlider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileColorSwatchRow(
    selectedArgb: Long,
    onSelect: (Long) -> Unit
) {
    val swatches = remember { GravitProfileColors.swatches }
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12),
        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
    ) {
        swatches.forEach { swatch ->
            val argb = swatch.argb
            val label = swatch.label
            val selected = selectedArgb == argb
            val swatchColor = if (argb == 0L) {
                if (Echo.colors.isDark) Color(0xFFF2F2F7) else Color(0xFF1D1D1F)
            } else {
                Color(argb)
            }
            Box(
                modifier = Modifier
                    .size(GxTokens.Size.touchTargetAndroid)
                    .clip(CircleShape)
                    .clickable { onSelect(argb) },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(GxTokens.Spacing.s32)
                        .clip(CircleShape)
                        .background(swatchColor)
                        .border(
                            width = if (selected) 2.5.dp else Dp.Hairline,
                            color = if (selected) Echo.colors.textPrimary else Echo.colors.separator,
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (selected) {
                        val iconTint = com.playx.player.ui.theme.echoContrastOn(swatchColor)
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "$label selected",
                            tint = iconTint,
                            modifier = Modifier.size(GxTokens.Spacing.s16)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubtitleColorPickerRow(
    selectedArgb: Long,
    onSelect: (Long) -> Unit
) {
    val presets = remember {
        listOf(
            "White" to (GxTokens.Colors.VideoHud.text.toArgb().toLong() and 0xFFFFFFFFL),
            "Orange" to (GxTokens.Colors.Light.orange.toArgb().toLong() and 0xFFFFFFFFL),
            "Green" to (GxTokens.Colors.Light.green.toArgb().toLong() and 0xFFFFFFFFL),
            "Blue" to (GxTokens.Colors.Light.blue.toArgb().toLong() and 0xFFFFFFFFL)
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s12),
        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
    ) {
        Text("Caption text color", style = GxType.Body, color = GravitTextPrimary)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12),
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
        ) {
            presets.forEach { (label, argb) ->
                val selected = selectedArgb == argb
                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                        .clip(RoundedCornerShape(GxTokens.Radius.chip))
                        .background(if (selected) GravitPillFill else if (GravitIsDark) Echo.colors.surfaceRaised else GxTokens.Colors.Light.background)
                        .clickable { onSelect(argb) }
                        .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s8),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    val circleBorderColor = GravitBorderSubtle
                    Canvas(modifier = Modifier.size(GxTokens.Spacing.s12)) {
                        drawCircle(color = Color(argb))
                        drawCircle(color = circleBorderColor, style = Stroke(width = 1f))
                    }
                    Text(
                        text = label,
                        style = GxType.Footnote,
                        color = if (selected) GravitPillText else GravitTextPrimary
                    )
                }
            }
        }
    }
}

private fun enabledGestureCountText(flags: Int): String {
    val opt = listOf(GestureFlags.PLAYBACK_SPEED, GestureFlags.SUBTITLE_ZOOM).count { (flags and it) != 0 }
    return if (opt == 0) "Standard" else "Standard + $opt"
}

private fun formatStorageBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}
