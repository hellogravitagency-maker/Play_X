package com.playx.player.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.playx.player.BuildConfig
import com.playx.player.data.AppStorageStats
import com.playx.player.data.SettingsRepository
import com.playx.player.data.StorageOptimizer
import com.playx.player.jam.crypto.JamCrypto
import com.playx.player.jam.crypto.JamIdentityStore
import com.playx.player.model.AppThemeMode
import com.playx.player.model.DecoderMode
import com.playx.player.model.GestureFlags
import com.playx.player.model.LibraryDisplayMode
import com.playx.player.model.LibraryViewMode
import com.playx.player.model.LockTarget
import com.playx.player.model.LoopMode
import com.playx.player.model.PlayerSettings
import com.playx.player.model.ProfileAvatarStyle
import com.playx.player.model.ReverbPreset
import com.playx.player.model.StereoMode
import com.playx.player.model.StorageVolumeSummary
import com.playx.player.model.SubtitleAlignment
import com.playx.player.ui.components.AppUpdateDialog
import com.playx.player.ui.components.GravitBentoCard
import com.playx.player.ui.components.GravitBrandBadge
import com.playx.player.ui.components.GravitIconTile
import com.playx.player.ui.components.GravitMeshBackground
import com.playx.player.ui.components.GravitMonochromeSwitch
import com.playx.player.ui.components.GravitMotion
import com.playx.player.ui.components.GravitProfileAvatar
import com.playx.player.ui.components.GravitSlider
import com.playx.player.ui.components.GravitTwoToneTitle
import com.playx.player.ui.components.gravitPressScale
import com.playx.player.ui.components.gravitThemedIcon
import com.playx.player.ui.components.profileAvatarIcon
import com.playx.player.ui.components.rememberReduceMotion
import com.playx.player.ui.theme.GravitAccent
import com.playx.player.ui.theme.GravitBorder
import com.playx.player.ui.theme.GravitBorderSubtle
import com.playx.player.ui.theme.GravitElevated
import com.playx.player.ui.theme.GravitIsDark
import com.playx.player.ui.theme.GravitMonoStyle
import com.playx.player.ui.theme.GravitPillFill
import com.playx.player.ui.theme.GravitPillText
import com.playx.player.ui.theme.GravitProfileColors
import com.playx.player.ui.theme.GravitTextMuted
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondary
import com.playx.player.ui.theme.GravitTitanium
import com.playx.player.ui.theme.GravitVoid
import com.playx.player.update.AppUpdateManager
import com.playx.player.update.UpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class SettingsPage(val title: String) {
    PROFILE("Profile"),
    APPEARANCE("Appearance"),
    PLAYBACK("Playback & Decoder"),
    AUDIO_SUBS("Audio & Subtitles"),
    GESTURES("Gestures"),
    STORAGE("Library & Storage"),
    PRIVACY("Watch Together"),
    ABOUT("About")
}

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
    onUpdateFound: (UpdateInfo?) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val reduceMotion = rememberReduceMotion()
    val isDark = GravitIsDark

    var activePage by remember { mutableStateOf<SettingsPage?>(null) }
    var uaInput by remember { mutableStateOf(settings.httpUserAgent) }
    var jamNameInput by remember { mutableStateOf(settings.jamDisplayName) }
    var profileBioInput by remember { mutableStateOf(settings.profileBio) }

    LaunchedEffect(activePage) {
        uaInput = settings.httpUserAgent
        jamNameInput = settings.jamDisplayName
        profileBioInput = settings.profileBio
    }

    val installedCode = remember { AppUpdateManager.getInstalledVersionCode(context) }
    val installedName = remember { AppUpdateManager.getInstalledVersionName(context) }
    var checkingOta by remember { mutableStateOf(false) }
    var otaUpdate by remember { mutableStateOf<UpdateInfo?>(null) }
    var showCurrentUpdate by remember { mutableStateOf(false) }
    var otaStatus by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = activePage != null) {
        activePage = null
    }

    Box(modifier = Modifier.fillMaxSize()) {
        GravitMeshBackground()
        Scaffold(containerColor = Color.Transparent) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Clean top navigation bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(CircleShape)
                        .gravitPressScale(pressedScale = 0.95f, enableHaptic = true) {
                            if (activePage != null) activePage = null else onBack()
                        }
                        .padding(end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = GravitTextPrimary,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (activePage != null) "Settings" else "Library",
                        color = GravitTextPrimary,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Row(
                    modifier = Modifier
                        .height(34.dp)
                        .clip(CircleShape)
                        .background(GravitTitanium)
                        .gravitPressScale(pressedScale = 0.95f, enableHaptic = true) {
                            val next = if (isDark) AppThemeMode.WHITE else AppThemeMode.DARK
                            onUpdateSettings { it.copy(themeMode = next) }
                        }
                        .padding(horizontal = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (isDark) Icons.Default.LightMode else Icons.Default.DarkMode,
                        contentDescription = "Switch Theme",
                        tint = GravitTextPrimary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = if (isDark) "White" else "Black",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = GravitTextPrimary
                    )
                }
            }

            AnimatedContent(
                targetState = activePage,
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
                label = "settingsSubpageNav",
                modifier = Modifier.weight(1f)
            ) { page ->
                if (page == null) {
                    SettingsOverviewContent(
                        settings = settings,
                        volumes = volumes,
                        totalVideos = totalVideos,
                        installedName = installedName,
                        installedCode = installedCode,
                        checkingOta = checkingOta,
                        otaStatus = otaStatus,
                        availableUpdate = availableUpdate,
                        onOpenPage = { activePage = it },
                        onShowCurrentUpdate = { showCurrentUpdate = true },
                        onInstallAvailableUpdate = {
                            if (availableUpdate != null) otaUpdate = availableUpdate
                        },
                        onCheckUpdates = {
                            if (!checkingOta) {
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
                                            Toast.makeText(
                                                context,
                                                "You're on the latest version (v$installedName)",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }.onFailure { err ->
                                        val msg = AppUpdateManager.describeCheckError(err)
                                        otaStatus = msg
                                        Toast.makeText(
                                            context,
                                            msg,
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            }
                        }
                    )
                } else {
                    SettingsDetailPage(
                        page = page,
                        settings = settings,
                        volumes = volumes,
                        totalVideos = totalVideos,
                        uaInput = uaInput,
                        jamNameInput = jamNameInput,
                        profileBioInput = profileBioInput,
                        installedName = installedName,
                        installedCode = installedCode,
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
                        onOpenPage = { activePage = it },
                        onRefreshLibrary = onRefreshLibrary,
                        onClearRecentStreams = onClearRecentStreams,
                        onAddCustomFolder = onAddCustomFolder,
                        onRemoveCustomFolder = onRemoveCustomFolder,
                        onToggleGestureFlag = onToggleGestureFlag,
                        onUpdateSettings = onUpdateSettings
                    )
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
private fun SettingsOverviewContent(
    settings: PlayerSettings,
    volumes: List<StorageVolumeSummary>,
    totalVideos: Int,
    installedName: String,
    installedCode: Long,
    checkingOta: Boolean,
    otaStatus: String?,
    availableUpdate: UpdateInfo?,
    onOpenPage: (SettingsPage) -> Unit,
    onShowCurrentUpdate: () -> Unit,
    onInstallAvailableUpdate: () -> Unit,
    onCheckUpdates: () -> Unit
) {
    val activeGesturesCount = remember(settings.gestureFlags) {
        allGestureFlags.count { (settings.gestureFlags and it) != 0 }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item {
            Text(
                text = "Settings",
                fontSize = 28.sp,
                lineHeight = 32.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.6).sp,
                color = GravitTextPrimary
            )
        }

        item {
            val ringCol = if (settings.accentColorArgb != 0L && settings.accentColorArgb != settings.profileColorArgb) {
                Color(settings.accentColorArgb)
            } else null
            GravitBentoCard(
                cornerRadius = 20.dp,
                borderColor = GravitBorderSubtle,
                modifier = Modifier.gravitPressScale(pressedScale = 0.985f, enableHaptic = true) {
                    onOpenPage(SettingsPage.PROFILE)
                }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GravitProfileAvatar(
                        displayName = settings.jamDisplayName,
                        avatarStyle = settings.profileAvatarStyle,
                        colorArgb = settings.profileColorArgb,
                        size = 52.dp,
                        ringColor = ringCol
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = settings.jamDisplayName,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = GravitTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        val accentNote = if (settings.accentColorArgb != 0L) {
                            "${GravitProfileColors.swatchLabel(settings.accentColorArgb)} accent"
                        } else null
                        val subtitle = when {
                            settings.profileBio.isNotBlank() -> settings.profileBio
                            accentNote != null -> "Profile · $accentNote"
                            else -> "Profile · Name, avatar & colors"
                        }
                        Text(
                            text = subtitle,
                            fontSize = 12.5.sp,
                            color = GravitTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (settings.accentColorArgb != 0L) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(Color(settings.accentColorArgb))
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = GravitTextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        item {
            SettingsGroup(title = "Preferences") {
                val accentSub = if (settings.accentColorArgb != 0L) {
                    " · ${GravitProfileColors.swatchLabel(settings.accentColorArgb)}"
                } else ""
                SettingsNavRow(
                    icon = gravitThemedIcon(Icons.Rounded.Palette, Icons.Outlined.Palette),
                    iconTint = GravitTextPrimary,
                    title = "Appearance",
                    subtitle = "${settings.themeMode.label}$accentSub · ${settings.libraryViewMode.label} · ${settings.displayMode.label}",
                    onClick = { onOpenPage(SettingsPage.APPEARANCE) }
                )
                SettingsDivider(indented = true)
                SettingsNavRow(
                    icon = gravitThemedIcon(Icons.Rounded.PlayCircle, Icons.Outlined.PlayCircle),
                    iconTint = GravitTextPrimary,
                    title = "Playback & Decoder",
                    subtitle = "${settings.defaultDecoderMode.label} · ${settings.doubleTapSeekSeconds}s seek · ${String.format(java.util.Locale.US, "%.2gx", settings.longPressFastSpeed)}",
                    onClick = { onOpenPage(SettingsPage.PLAYBACK) }
                )
                SettingsDivider(indented = true)
                SettingsNavRow(
                    icon = gravitThemedIcon(Icons.Rounded.GraphicEq, Icons.Outlined.GraphicEq),
                    iconTint = GravitTextPrimary,
                    title = "Audio & Subtitles",
                    subtitle = "${settings.stereoMode.label} · ${settings.subtitleStyle.textSizeSp.roundToInt()} sp captions",
                    onClick = { onOpenPage(SettingsPage.AUDIO_SUBS) }
                )
                SettingsDivider(indented = true)
                SettingsNavRow(
                    icon = gravitThemedIcon(Icons.Rounded.TouchApp, Icons.Outlined.TouchApp),
                    iconTint = GravitTextPrimary,
                    title = "Gestures",
                    subtitle = "$activeGesturesCount of ${allGestureFlags.size} enabled",
                    onClick = { onOpenPage(SettingsPage.GESTURES) }
                )
            }
        }

        item {
            SettingsGroup(title = "Library & Sync") {
                SettingsNavRow(
                    icon = gravitThemedIcon(Icons.Rounded.FolderOpen, Icons.Outlined.FolderOpen),
                    iconTint = GravitTextPrimary,
                    title = "Library & Storage",
                    subtitle = "$totalVideos ${if (totalVideos == 1) "video" else "videos"} · ${volumes.size} ${if (volumes.size == 1) "location" else "locations"}",
                    onClick = { onOpenPage(SettingsPage.STORAGE) }
                )
                SettingsDivider(indented = true)
                SettingsNavRow(
                    icon = gravitThemedIcon(Icons.Rounded.Lock, Icons.Outlined.Lock),
                    iconTint = GravitTextPrimary,
                    title = "Watch Together",
                    subtitle = if (settings.jamRelayOnly) "Relay only (IP hidden)" else "Direct + Relay",
                    onClick = { onOpenPage(SettingsPage.PRIVACY) }
                )
            }
        }

        item {
            SettingsGroup(title = "App") {
                val updateReady = availableUpdate != null && !checkingOta
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .gravitPressScale(pressedScale = 0.985f, enableHaptic = true) {
                            if (!checkingOta) {
                                if (updateReady) onInstallAvailableUpdate() else onCheckUpdates()
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SettingsRowIcon(gravitThemedIcon(Icons.Rounded.SystemUpdate, Icons.Outlined.SystemUpdate), GravitTextPrimary)
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Software Update",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = GravitTextPrimary
                        )
                        Text(
                            text = availableUpdate?.let { "Update available: v${it.versionName}" } ?: otaStatus ?: "Version $installedName",
                            style = GravitMonoStyle,
                            fontSize = 12.5.sp,
                            color = GravitTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (updateReady) GravitPillFill else GravitElevated)
                            .padding(horizontal = 13.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = when {
                                checkingOta -> "Checking…"
                                updateReady -> "Update"
                                else -> "Check"
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (updateReady) GravitPillText else GravitTextPrimary
                        )
                    }
                }
                SettingsDivider(indented = true)
                SettingsNavRow(
                    icon = Icons.Outlined.Info,
                    iconTint = GravitTextPrimary,
                    title = "About GX Player",
                    subtitle = "v$installedName · Build $installedCode",
                    onClick = { onOpenPage(SettingsPage.ABOUT) }
                )
            }
        }

        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Release Notes",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = GravitTextMuted,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onShowCurrentUpdate)
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsDetailPage(
    page: SettingsPage,
    settings: PlayerSettings,
    volumes: List<StorageVolumeSummary>,
    totalVideos: Int,
    uaInput: String,
    jamNameInput: String,
    profileBioInput: String,
    installedName: String,
    installedCode: Long,
    onUaChange: (String) -> Unit,
    onJamNameChange: (String) -> Unit,
    onProfileBioChange: (String) -> Unit,
    onOpenPage: (SettingsPage) -> Unit,
    onRefreshLibrary: () -> Unit,
    onClearRecentStreams: () -> Unit,
    onAddCustomFolder: (String) -> Unit,
    onRemoveCustomFolder: (String) -> Unit,
    onToggleGestureFlag: (Int) -> Unit,
    onUpdateSettings: ((PlayerSettings) -> PlayerSettings) -> Unit,
    availableUpdate: UpdateInfo? = null,
    onUpdateFound: (UpdateInfo?) -> Unit = {}
) {
    val context = LocalContext.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Text(
                text = page.title,
                fontSize = 26.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.6).sp,
                color = GravitTextPrimary
            )
        }

        when (page) {
            SettingsPage.PROFILE -> {
                item {
                    val friendId by produceState<String?>(initialValue = null) {
                        value = if (JamCrypto.isAvailable) {
                            withContext(Dispatchers.IO) {
                                runCatching { JamIdentityStore(context).getPublicIdentity().friendId }.getOrNull()
                            }
                        } else null
                    }
                    val ringCol = if (settings.accentColorArgb != 0L && settings.accentColorArgb != settings.profileColorArgb) {
                        Color(settings.accentColorArgb)
                    } else null
                    GravitBentoCard(cornerRadius = 20.dp, borderColor = GravitBorderSubtle) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            GravitProfileAvatar(
                                displayName = settings.jamDisplayName,
                                avatarStyle = settings.profileAvatarStyle,
                                colorArgb = settings.profileColorArgb,
                                size = 72.dp,
                                ringColor = ringCol
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = settings.jamDisplayName,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = GravitTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = settings.profileBio.ifBlank { "GX Player · Ready to watch" },
                                fontSize = 13.sp,
                                color = GravitTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!friendId.isNullOrBlank()) {
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(GravitElevated)
                                        .clickable {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("Friend ID", friendId))
                                            Toast.makeText(context, "Friend ID copied", Toast.LENGTH_SHORT).show()
                                        }
                                        .padding(horizontal = 12.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "ID · $friendId",
                                        style = GravitMonoStyle,
                                        fontSize = 11.5.sp,
                                        color = GravitTextSecondary
                                    )
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = "Copy Friend ID",
                                        tint = GravitTextMuted,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    SettingsGroup(title = "Identity") {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            OutlinedTextField(
                                value = jamNameInput,
                                onValueChange = onJamNameChange,
                                label = { Text("Display Name", fontSize = 12.sp) },
                                placeholder = { Text("Android", fontSize = 13.sp, color = GravitTextMuted) },
                                trailingIcon = if (jamNameInput.isNotEmpty()) {
                                    {
                                        Box(
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .background(GravitElevated)
                                                .clickable { onJamNameChange("") },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Default.Close, contentDescription = "Clear name", tint = GravitTextSecondary, modifier = Modifier.size(13.dp))
                                        }
                                    }
                                } else null,
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = GravitAccent,
                                    unfocusedBorderColor = GravitBorderSubtle,
                                    focusedTextColor = GravitTextPrimary,
                                    unfocusedTextColor = GravitTextPrimary
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(
                                value = profileBioInput,
                                onValueChange = onProfileBioChange,
                                label = { Text("Status / Bio", fontSize = 12.sp) },
                                placeholder = { Text("Optional status (e.g. Cinema Mode)", fontSize = 13.sp, color = GravitTextMuted) },
                                trailingIcon = if (profileBioInput.isNotEmpty()) {
                                    {
                                        Box(
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .background(GravitElevated)
                                                .clickable { onProfileBioChange("") },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Default.Close, contentDescription = "Clear status", tint = GravitTextSecondary, modifier = Modifier.size(13.dp))
                                        }
                                    }
                                } else null,
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = GravitAccent,
                                    unfocusedBorderColor = GravitBorderSubtle,
                                    focusedTextColor = GravitTextPrimary,
                                    unfocusedTextColor = GravitTextPrimary
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf("Cinema Mode", "4K HDR", "Watch Party", "Chill").forEach { preset ->
                                    val selected = settings.profileBio == preset
                                    SettingsOptionChip(
                                        label = preset,
                                        selected = selected
                                    ) {
                                        onProfileBioChange(if (selected) "" else preset)
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    SettingsGroup(title = "Avatar & Colors") {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                            Text("Avatar Style", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = GravitTextSecondary)
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ProfileAvatarStyle.entries.forEach { style ->
                                    SettingsOptionChip(
                                        label = style.label,
                                        icon = profileAvatarIcon(style),
                                        selected = settings.profileAvatarStyle == style
                                    ) {
                                        onUpdateSettings { it.copy(profileAvatarStyle = style) }
                                    }
                                }
                            }
                        }
                        SettingsDivider()
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Avatar Color", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = GravitTextSecondary)
                                Text(
                                    text = GravitProfileColors.swatchLabel(settings.profileColorArgb),
                                    style = GravitMonoStyle,
                                    fontSize = 12.sp,
                                    color = GravitTextMuted
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            ProfileColorSwatchRow(
                                selectedArgb = settings.profileColorArgb,
                                onSelect = { argb ->
                                    onUpdateSettings { it.copy(profileColorArgb = argb) }
                                }
                            )
                        }
                        SettingsDivider()
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("App Accent Color", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = GravitTextSecondary)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (settings.profileColorArgb != settings.accentColorArgb) {
                                        Text(
                                            text = "Match Avatar",
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = GravitAccent,
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(GravitElevated)
                                                .clickable {
                                                    onUpdateSettings { it.copy(accentColorArgb = it.profileColorArgb) }
                                                }
                                                .padding(horizontal = 9.dp, vertical = 3.dp)
                                        )
                                    }
                                    Text(
                                        text = GravitProfileColors.swatchLabel(settings.accentColorArgb),
                                        style = GravitMonoStyle,
                                        fontSize = 12.sp,
                                        color = GravitTextMuted
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            ProfileColorSwatchRow(
                                selectedArgb = settings.accentColorArgb,
                                onSelect = { argb ->
                                    onUpdateSettings { it.copy(accentColorArgb = argb) }
                                }
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Monochrome keeps pure black & white like Windows. Pick an accent to tint buttons, switches, and progress.",
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                color = GravitTextMuted
                            )
                        }
                    }
                }

                item {
                    SettingsGroup(title = "Theme") {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AppThemeMode.entries.forEach { mode ->
                                    SettingsOptionChip(
                                        label = mode.label,
                                        selected = settings.themeMode == mode,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        onUpdateSettings { it.copy(themeMode = mode) }
                                    }
                                }
                            }
                        }
                    }
                }

                val isCustomized = settings.jamDisplayName != "Android" ||
                    settings.profileBio.isNotBlank() ||
                    settings.profileAvatarStyle != ProfileAvatarStyle.INITIALS ||
                    settings.profileColorArgb != 0L ||
                    settings.accentColorArgb != 0L
                if (isCustomized) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Reset Profile & Colors",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = GravitTextSecondary,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(GravitTitanium)
                                    .clickable {
                                        onJamNameChange("Android")
                                        onProfileBioChange("")
                                        onUpdateSettings {
                                            it.copy(
                                                jamDisplayName = "Android",
                                                profileBio = "",
                                                profileAvatarStyle = ProfileAvatarStyle.INITIALS,
                                                profileColorArgb = 0L,
                                                accentColorArgb = 0L
                                            )
                                        }
                                        Toast.makeText(context, "Profile reset to default", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(horizontal = 16.dp, vertical = 9.dp)
                            )
                        }
                    }
                }
            }

            SettingsPage.APPEARANCE -> {
                item {
                    SettingsGroup(title = "Theme & Layout") {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                            Text("Theme", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = GravitTextSecondary)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AppThemeMode.entries.forEach { mode ->
                                    SettingsOptionChip(
                                        label = mode.label,
                                        selected = settings.themeMode == mode,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        onUpdateSettings { it.copy(themeMode = mode) }
                                    }
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Accent Color", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = GravitTextSecondary)
                                Text(
                                    text = GravitProfileColors.swatchLabel(settings.accentColorArgb),
                                    style = GravitMonoStyle,
                                    fontSize = 12.sp,
                                    color = GravitTextMuted
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            ProfileColorSwatchRow(
                                selectedArgb = settings.accentColorArgb,
                                onSelect = { argb ->
                                    onUpdateSettings { it.copy(accentColorArgb = argb) }
                                }
                            )
                            Spacer(Modifier.height(14.dp))
                            Text("Library Layout", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = GravitTextSecondary)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LibraryViewMode.entries.forEach { mode ->
                                    SettingsOptionChip(
                                        label = mode.label,
                                        selected = settings.libraryViewMode == mode,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        onUpdateSettings { it.copy(libraryViewMode = mode) }
                                    }
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            Text("Card Density", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = GravitTextSecondary)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LibraryDisplayMode.entries.forEach { dMode ->
                                    SettingsOptionChip(
                                        label = dMode.label,
                                        selected = settings.displayMode == dMode,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        onUpdateSettings { it.copy(displayMode = dMode) }
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                    SettingsGroup(title = "Visual Comfort") {
                        SettingsToggleRow("Ambient Edge Lighting", settings.ambientGlowEnabled) { c ->
                            onUpdateSettings { it.copy(ambientGlowEnabled = c) }
                        }
                        SettingsDivider()
                        SettingsToggleRow("Reduce Motion", settings.reduceMotion) { c ->
                            onUpdateSettings { it.copy(reduceMotion = c) }
                        }
                        SettingsDivider()
                        SettingsToggleRow("Night Eye-Comfort Filter", settings.nightModeEnabled) { c ->
                            onUpdateSettings { it.copy(nightModeEnabled = c) }
                        }
                        if (settings.nightModeEnabled) {
                            SettingsDivider()
                            SettingsSliderRow(
                                title = "Filter Warmth",
                                valueLabel = "${(settings.nightModeStrength * 100).roundToInt()}%",
                                value = settings.nightModeStrength.coerceIn(0.05f, 0.65f),
                                range = 0.05f..0.65f
                            ) { v ->
                                onUpdateSettings { it.copy(nightModeStrength = v.coerceIn(0.05f, 0.65f)) }
                            }
                        }
                    }
                }
            }

            SettingsPage.PLAYBACK -> {
                item {
                    SettingsGroup(title = "Controls & Timing") {
                        SettingsSliderRow(
                            title = "Double-Tap Seek Step",
                            valueLabel = "${settings.doubleTapSeekSeconds} s",
                            value = settings.doubleTapSeekSeconds.toFloat(),
                            range = 1f..60f
                        ) { v ->
                            onUpdateSettings { it.copy(doubleTapSeekSeconds = v.roundToInt().coerceIn(1, 60)) }
                        }
                        SettingsDivider()
                        SettingsSliderRow(
                            title = "Hold-for-Fast Speed",
                            valueLabel = String.format(java.util.Locale.US, "%.2fx", settings.longPressFastSpeed),
                            value = settings.longPressFastSpeed,
                            range = 1.25f..4.0f,
                            steps = 10
                        ) { v ->
                            val snapped = (v * 4f).roundToInt() / 4f
                            onUpdateSettings { it.copy(longPressFastSpeed = snapped) }
                        }
                        SettingsDivider()
                        val autoHideStep = SettingsRepository.stepForAutoHideMs(settings.autoHideDelayMs)
                        SettingsSliderRow(
                            title = "Controls Auto-Hide",
                            valueLabel = String.format(java.util.Locale.US, "%.1f s", settings.autoHideDelayMs / 1000.0),
                            value = autoHideStep.toFloat(),
                            range = 0f..23f,
                            steps = 22
                        ) { v ->
                            val ms = SettingsRepository.autoHideMsForStep(v.roundToInt())
                            onUpdateSettings { it.copy(autoHideDelayMs = ms) }
                        }
                    }
                }
                item {
                    SettingsGroup(title = "Behavior") {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text("Loop Mode", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = GravitTextSecondary)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LoopMode.entries.forEach { mode ->
                                    SettingsOptionChip(
                                        label = mode.label,
                                        selected = settings.loopMode == mode,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        onUpdateSettings { it.copy(loopMode = mode) }
                                    }
                                }
                            }
                        }
                        SettingsDivider()
                        SettingsToggleRow("Resume Playback Position", settings.resumeEnabled) { c ->
                            onUpdateSettings { it.copy(resumeEnabled = c) }
                        }
                        SettingsDivider()
                        SettingsToggleRow("Shuffle Playlist", settings.shuffleEnabled) { c ->
                            onUpdateSettings { it.copy(shuffleEnabled = c) }
                        }
                        SettingsDivider()
                        SettingsToggleRow("Show Remaining Time", settings.showRemainingTime) { c ->
                            onUpdateSettings { it.copy(showRemainingTime = c) }
                        }
                        SettingsDivider()
                        SettingsToggleRow("Finish Video Before Sleep", settings.sleepFinishCurrentVideo) { c ->
                            onUpdateSettings { it.copy(sleepFinishCurrentVideo = c) }
                        }
                        SettingsDivider()
                        SettingsToggleRow("Auto-Rotate to Match Video", settings.autoRotateToVideo) { c ->
                            onUpdateSettings { it.copy(autoRotateToVideo = c) }
                        }
                        SettingsDivider()
                        SettingsToggleRow(
                            "Lock Rotation with Touch Lock",
                            (settings.lockTarget and LockTarget.ROTATION) != 0
                        ) { checked ->
                            onUpdateSettings {
                                val nextTarget = if (checked) it.lockTarget or LockTarget.ROTATION else it.lockTarget and LockTarget.ROTATION.inv()
                                it.copy(lockTarget = nextTarget or LockTarget.TOUCH)
                            }
                        }
                    }
                }
                item {
                    SettingsGroup(title = "Decoder & Network") {
                        DecoderMode.entries.forEachIndexed { idx, mode ->
                            val selected = settings.defaultDecoderMode == mode
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (selected) GravitElevated else Color.Transparent)
                                    .clickable { onUpdateSettings { it.copy(defaultDecoderMode = mode) } }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(mode.label, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = GravitTextPrimary)
                                    Text(mode.description, fontSize = 12.sp, color = GravitTextSecondary)
                                }
                                if (selected) {
                                    Icon(Icons.Default.Check, contentDescription = "Selected", tint = GravitTextPrimary, modifier = Modifier.size(18.dp))
                                }
                            }
                            if (idx < DecoderMode.entries.lastIndex) SettingsDivider()
                        }
                        SettingsDivider()
                        OutlinedTextField(
                            value = uaInput,
                            onValueChange = onUaChange,
                            label = { Text("HTTP User-Agent", fontSize = 12.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = GravitTextPrimary,
                                unfocusedBorderColor = GravitBorderSubtle,
                                focusedTextColor = GravitTextPrimary,
                                unfocusedTextColor = GravitTextPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        )
                    }
                }
            }

            SettingsPage.AUDIO_SUBS -> {
                item {
                    SettingsGroup(title = "Audio") {
                        SettingsToggleRow("Software Volume Boost (up to 200%)", settings.audioBoostEnabled) { c ->
                            onUpdateSettings { it.copy(audioBoostEnabled = c) }
                        }
                        SettingsDivider()
                        SettingsSliderRow(
                            title = "Default Volume / Boost",
                            valueLabel = "${settings.softwareBoostPercent}%",
                            value = settings.softwareBoostPercent.toFloat(),
                            range = 0f..200f
                        ) { v ->
                            onUpdateSettings { it.copy(softwareBoostPercent = v.roundToInt().coerceIn(0, 200)) }
                        }
                        SettingsDivider()
                        SettingsToggleRow("Equalizer Active", settings.eqEnabled) { c ->
                            onUpdateSettings { it.copy(eqEnabled = c) }
                        }
                        SettingsDivider()
                        SettingsSliderRow(
                            title = "Default Bass Boost",
                            valueLabel = "${(settings.bassBoostStrength / 10f).roundToInt()}%",
                            value = settings.bassBoostStrength.toFloat(),
                            range = 0f..1000f
                        ) { v ->
                            onUpdateSettings { it.copy(bassBoostStrength = v.roundToInt().coerceIn(0, 1000)) }
                        }
                        SettingsDivider()
                        SettingsSliderRow(
                            title = "Default Spatial Virtualizer",
                            valueLabel = "${(settings.virtualizerStrength / 10f).roundToInt()}%",
                            value = settings.virtualizerStrength.toFloat(),
                            range = 0f..1000f
                        ) { v ->
                            onUpdateSettings { it.copy(virtualizerStrength = v.roundToInt().coerceIn(0, 1000)) }
                        }
                        SettingsDivider()
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text("Stereo Routing", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = GravitTextSecondary)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StereoMode.entries.forEach { mode ->
                                    SettingsOptionChip(
                                        label = mode.label,
                                        selected = settings.stereoMode == mode,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        onUpdateSettings { it.copy(stereoMode = mode) }
                                    }
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            Text("Default Reverb Room", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = GravitTextSecondary)
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ReverbPreset.entries.forEach { preset ->
                                    SettingsOptionChip(
                                        label = preset.label,
                                        selected = settings.reverbPreset == preset
                                    ) {
                                        onUpdateSettings { it.copy(reverbPreset = preset) }
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                    val sub = settings.subtitleStyle
                    SettingsGroup(title = "Subtitles") {
                        SettingsSliderRow(
                            title = "Text Size",
                            valueLabel = "${sub.textSizeSp.roundToInt()} sp",
                            value = sub.textSizeSp.coerceIn(16f, 60f),
                            range = 16f..60f
                        ) { v ->
                            onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(textSizeSp = v.coerceIn(16f, 60f))) }
                        }
                        SettingsDivider()
                        SettingsSliderRow(
                            title = "Subtitle Scale",
                            valueLabel = String.format(java.util.Locale.US, "%.2fx", sub.scale),
                            value = sub.scale.coerceIn(0.5f, 2.5f),
                            range = 0.5f..2.5f
                        ) { v ->
                            val snapped = (v * 20f).roundToInt() / 20f
                            onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(scale = snapped.coerceIn(0.5f, 2.5f))) }
                        }
                        SettingsDivider()
                        SettingsSliderRow(
                            title = "Bottom Margin",
                            valueLabel = "${sub.bottomPaddingDp.roundToInt()} dp",
                            value = sub.bottomPaddingDp.coerceIn(0f, 300f),
                            range = 0f..300f
                        ) { v ->
                            onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(bottomPaddingDp = v.coerceIn(0f, 300f))) }
                        }
                        SettingsDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Text Color", fontSize = 14.sp, color = GravitTextPrimary)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                listOf(0xFFFFFFFFL, 0xFFE5E5EAL, 0xFFA1A1A6L, 0xFF1D1D1FL).forEach { argb ->
                                    val selected = sub.textColorArgb == argb
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .clip(CircleShape)
                                            .background(Color(argb))
                                            .border(
                                                width = if (selected) 2.5.dp else 1.dp,
                                                color = if (selected) GravitTextPrimary else GravitBorder,
                                                shape = CircleShape
                                            )
                                            .clickable {
                                                onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(textColorArgb = argb)) }
                                            }
                                    )
                                }
                            }
                        }
                        SettingsDivider()
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SubtitleAlignment.entries.forEach { align ->
                                SettingsOptionChip(
                                    label = align.label,
                                    selected = sub.alignment == align,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(alignment = align)) }
                                }
                            }
                        }
                        SettingsDivider()
                        SettingsToggleRow("Background Plate", sub.backgroundEnabled) { c ->
                            onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(backgroundEnabled = c)) }
                        }
                        SettingsDivider()
                        SettingsToggleRow("Text Shadow", sub.borderEnabled) { c ->
                            onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(borderEnabled = c)) }
                        }
                        SettingsDivider()
                        SettingsToggleRow("Smooth Fade-Out", sub.fadeOut) { c ->
                            onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(fadeOut = c)) }
                        }
                    }
                }
            }

            SettingsPage.GESTURES -> {
                val navGestures = listOf(
                    GestureFlags.SEEK to "Horizontal Scrub Seek",
                    GestureFlags.BRIGHTNESS to "Left-Side Brightness",
                    GestureFlags.VOLUME to "Right-Side Volume",
                    GestureFlags.DOUBLE_TAP_FF_RW to "Double-Tap Left/Right Seek",
                    GestureFlags.DOUBLE_TAP_PLAY_PAUSE to "Double-Tap Center Play/Pause"
                )
                val zoomSpeedGestures = listOf(
                    GestureFlags.LONG_PRESS_FAST_SPEED to "Hold Screen for Fast Speed",
                    GestureFlags.PLAYBACK_SPEED to "Two-Finger Vertical Speed",
                    GestureFlags.ZOOM to "Pinch to Zoom",
                    GestureFlags.PAN to "Drag to Pan",
                    GestureFlags.ZOOM_PAN to "Pinch Zoom & Pan Together",
                    GestureFlags.DOUBLE_TAP_ZOOM to "Double-Tap to Zoom"
                )
                val subGestures = listOf(
                    GestureFlags.SUBTITLE_SCROLL to "Swipe Subtitles to Jump Cue",
                    GestureFlags.SUBTITLE_ZOOM to "Pinch Subtitles to Resize",
                    GestureFlags.SUBTITLE_UP_DOWN to "Drag Subtitle Position"
                )

                item {
                    SettingsGroup(title = "Navigation & Touch") {
                        navGestures.forEachIndexed { idx, (flag, label) ->
                            SettingsToggleRow(label, (settings.gestureFlags and flag) != 0) {
                                onToggleGestureFlag(flag)
                            }
                            if (idx < navGestures.lastIndex) SettingsDivider()
                        }
                    }
                }
                item {
                    SettingsGroup(title = "Speed & Zoom") {
                        zoomSpeedGestures.forEachIndexed { idx, (flag, label) ->
                            SettingsToggleRow(label, (settings.gestureFlags and flag) != 0) {
                                onToggleGestureFlag(flag)
                            }
                            if (idx < zoomSpeedGestures.lastIndex) SettingsDivider()
                        }
                    }
                }
                item {
                    SettingsGroup(title = "Subtitles") {
                        subGestures.forEachIndexed { idx, (flag, label) ->
                            SettingsToggleRow(label, (settings.gestureFlags and flag) != 0) {
                                onToggleGestureFlag(flag)
                            }
                            if (idx < subGestures.lastIndex) SettingsDivider()
                        }
                    }
                }
                item {
                    SettingsOptionChip(
                        label = "Restore Default Gestures",
                        selected = settings.gestureFlags == GestureFlags.DEFAULT,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        onUpdateSettings { it.copy(gestureFlags = GestureFlags.DEFAULT) }
                    }
                }
            }

            SettingsPage.STORAGE -> {
                item {
                    SettingsGroup(title = "Browsing") {
                        SettingsToggleRow("Show Folders First", settings.foldersFirst) { c ->
                            onUpdateSettings { it.copy(foldersFirst = c) }
                        }
                        SettingsDivider()
                        SettingsToggleRow("Show Hidden Media", settings.showHiddenFiles) { c ->
                            onUpdateSettings { it.copy(showHiddenFiles = c) }
                        }
                    }
                }
                item {
                    val context = LocalContext.current
                    val scope = rememberCoroutineScope()
                    var storageStats by remember { mutableStateOf<AppStorageStats?>(null) }
                    var clearingCache by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit) {
                        storageStats = StorageOptimizer.inspectStorage(context)
                    }
                    SettingsGroup(title = "App Cache & Storage") {
                        val stats = storageStats
                        val rows = listOf(
                            "Video Thumbnails" to (stats?.let { formatStorageBytes(it.thumbnailCacheBytes) } ?: "Calculating..."),
                            "Library Snapshot" to (stats?.let { formatStorageBytes(it.libraryIndexBytes) } ?: "Calculating..."),
                            "Update & Temp Files" to (stats?.let { formatStorageBytes(it.updateCacheBytes + it.tempMediaBytes) } ?: "Calculating..."),
                            "Total Cache" to (stats?.let { formatStorageBytes(it.totalReclaimableBytes) } ?: "Calculating...")
                        )
                        rows.forEachIndexed { idx, (label, value) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 11.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(label, fontSize = 13.5.sp, color = GravitTextPrimary)
                                Text(value, style = GravitMonoStyle, fontSize = 12.sp, color = GravitTextSecondary)
                            }
                            if (idx < rows.lastIndex) SettingsDivider()
                        }
                        SettingsDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Clear App Cache", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = GravitTextPrimary)
                                Text("Frees thumbnail & update cache without touching videos", fontSize = 11.5.sp, color = GravitTextSecondary)
                            }
                            Spacer(Modifier.width(10.dp))
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(GravitTitanium)
                                    .border(0.75.dp, GravitBorder, CircleShape)
                                    .clickable(enabled = !clearingCache) {
                                        clearingCache = true
                                        scope.launch {
                                            storageStats = StorageOptimizer.clearReclaimableCaches(context)
                                            clearingCache = false
                                            Toast.makeText(context, "App cache cleared", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = if (clearingCache) "Clearing..." else "Clear",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = GravitTextPrimary
                                )
                            }
                        }
                    }
                }
                item {
                    var customPathInput by remember { mutableStateOf("") }
                    SettingsGroup(title = "Custom Folders (${settings.customFolders.size})") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = customPathInput,
                                onValueChange = { customPathInput = it },
                                placeholder = { Text("/storage/emulated/0/Movies", fontSize = 12.sp, color = GravitTextMuted) },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = GravitTextPrimary,
                                    unfocusedBorderColor = GravitBorderSubtle,
                                    focusedTextColor = GravitTextPrimary,
                                    unfocusedTextColor = GravitTextPrimary
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(GravitPillFill)
                                    .clickable(enabled = customPathInput.isNotBlank()) {
                                        onAddCustomFolder(customPathInput.trim())
                                        customPathInput = ""
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "Add Folder", tint = GravitPillText, modifier = Modifier.size(18.dp))
                            }
                        }
                        settings.customFolders.sorted().forEach { folderPath ->
                            SettingsDivider()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = folderPath,
                                    style = GravitMonoStyle,
                                    fontSize = 11.5.sp,
                                    color = GravitTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 10.dp)
                                )
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "Remove Custom Folder",
                                    tint = GravitTextMuted,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clickable { onRemoveCustomFolder(folderPath) }
                                )
                            }
                        }
                    }
                }
                item {
                    SettingsGroup(title = "$totalVideos Videos Indexed") {
                        volumes.forEach { vol ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                    Text(vol.label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = GravitTextPrimary)
                                    Text(vol.rootPath, style = GravitMonoStyle, fontSize = 11.sp, color = GravitTextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Text("${vol.videoCount} videos", style = GravitMotion.TabularStyle, fontSize = 12.5.sp, color = GravitTextSecondary)
                            }
                            SettingsDivider()
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Recent Streams", fontSize = 14.sp, color = GravitTextPrimary)
                                Text("${settings.recentStreams.size} saved", fontSize = 12.sp, color = GravitTextSecondary)
                            }
                            if (settings.recentStreams.isNotEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(GravitTitanium)
                                        .border(0.75.dp, GravitBorder, CircleShape)
                                        .clickable(onClick = onClearRecentStreams)
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text("Clear", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = GravitTextPrimary)
                                }
                            }
                        }
                    }
                }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(CircleShape)
                            .background(GravitPillFill)
                            .gravitPressScale(pressedScale = 0.97f, enableHaptic = true, onClick = onRefreshLibrary),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, tint = GravitPillText, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Rescan Device Storage", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = GravitPillText)
                    }
                }
            }

            SettingsPage.PRIVACY -> {
                item {
                    SettingsGroup(title = "Identity") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenPage(SettingsPage.PROFILE) }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GravitProfileAvatar(
                                displayName = settings.jamDisplayName,
                                avatarStyle = settings.profileAvatarStyle,
                                colorArgb = settings.profileColorArgb,
                                size = 40.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = settings.jamDisplayName,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = GravitTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = settings.profileBio.ifBlank { "Customize avatar & colors in Profile" },
                                    fontSize = 12.sp,
                                    color = GravitTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "Edit",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = GravitPillText,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(GravitPillFill)
                                    .padding(horizontal = 11.dp, vertical = 5.dp)
                            )
                        }
                        SettingsDivider()
                        OutlinedTextField(
                            value = jamNameInput,
                            onValueChange = onJamNameChange,
                            label = { Text("Encrypted Display Name", fontSize = 12.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = GravitTextPrimary,
                                unfocusedBorderColor = GravitBorderSubtle,
                                focusedTextColor = GravitTextPrimary,
                                unfocusedTextColor = GravitTextPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        )
                    }
                }
                item {
                    SettingsGroup(title = "GX Jam Networking") {
                        SettingsToggleRow("Hide My IP (Relay Only)", settings.jamRelayOnly) { checked ->
                            onUpdateSettings { it.copy(jamRelayOnly = checked) }
                        }
                        Text(
                            text = "Routes Watch Together traffic through relay servers so peers cannot see your IP address.",
                            fontSize = 12.sp,
                            color = GravitTextSecondary,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                        )
                        SettingsDivider()
                        SettingsToggleRow("Stream Video Directly to Guests (4K / Original)", settings.jamHostStreamEnabled) { checked ->
                            onUpdateSettings { it.copy(jamHostStreamEnabled = checked) }
                        }
                        Text(
                            text = "Streams encrypted video chunks directly to invited devices so guests watch immediately without downloading.",
                            fontSize = 12.sp,
                            color = GravitTextSecondary,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                        )
                        SettingsDivider()
                        SettingsToggleRow("Auto-stream on Wi-Fi", settings.jamAutoStreamOnWifi) { checked ->
                            onUpdateSettings { it.copy(jamAutoStreamOnWifi = checked) }
                        }
                        Text(
                            text = "Skip the data-size prompt when joining a host stream over Wi-Fi.",
                            fontSize = 12.sp,
                            color = GravitTextSecondary,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                        )
                    }
                }
                item {
                    SettingsGroup(title = "Room Controls & Overlays") {
                        SettingsToggleRow("Host-Only Control by Default", settings.jamDefaultHostOnly) { checked ->
                            onUpdateSettings { it.copy(jamDefaultHostOnly = checked) }
                        }
                        SettingsDivider()
                        SettingsToggleRow("Show Floating Reactions in Player", settings.jamShowReactions) { checked ->
                            onUpdateSettings { it.copy(jamShowReactions = checked) }
                        }
                        SettingsDivider()
                        SettingsToggleRow("Show Live Jam HUD Badge in Player", settings.jamShowHudChip) { checked ->
                            onUpdateSettings { it.copy(jamShowHudChip = checked) }
                        }
                    }
                }
            }

            SettingsPage.ABOUT -> {
                item {
                    SettingsGroup(title = "GX Player") {
                        val rows = listOf(
                            "Version" to "v$installedName (Build $installedCode)",
                            "Media Engine" to "AndroidX Media3 ExoPlayer 1.5",
                            "Audio DSP" to "5-Band EQ · Bass · Reverb · 200% Gain",
                            "Subtitles" to "SRT, VTT, ASS/SSA, SUB, SMI, MPL2, TMPlayer"
                        )
                        rows.forEachIndexed { idx, (k, v) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    k,
                                    fontSize = 13.5.sp,
                                    color = GravitTextSecondary,
                                    modifier = Modifier.width(108.dp)
                                )
                                Text(
                                    v,
                                    style = GravitMonoStyle,
                                    fontSize = 12.sp,
                                    color = GravitTextPrimary,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(start = 12.dp)
                                )
                            }
                            if (idx < rows.lastIndex) SettingsDivider()
                        }
                    }
                }
            }
        }
    }
}

private val allGestureFlags = listOf(
    GestureFlags.SEEK,
    GestureFlags.BRIGHTNESS,
    GestureFlags.VOLUME,
    GestureFlags.DOUBLE_TAP_FF_RW,
    GestureFlags.DOUBLE_TAP_PLAY_PAUSE,
    GestureFlags.LONG_PRESS_FAST_SPEED,
    GestureFlags.PLAYBACK_SPEED,
    GestureFlags.ZOOM,
    GestureFlags.PAN,
    GestureFlags.ZOOM_PAN,
    GestureFlags.DOUBLE_TAP_ZOOM,
    GestureFlags.SUBTITLE_SCROLL,
    GestureFlags.SUBTITLE_ZOOM,
    GestureFlags.SUBTITLE_UP_DOWN
)

@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable () -> Unit
) {
    Column {
        Text(
            text = title,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = GravitTextSecondary,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
        )
        GravitBentoCard(borderColor = GravitBorderSubtle) {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileColorSwatchRow(
    selectedArgb: Long,
    onSelect: (Long) -> Unit
) {
    val isDark = GravitIsDark
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        GravitProfileColors.swatches.forEach { swatch ->
            val selected = selectedArgb == swatch.argb
            val isMono = swatch.argb == 0L
            val swatchFill = if (isMono) {
                if (isDark) Color(0xFFFFFFFF) else Color(0xFF111114)
            } else {
                Color(swatch.argb)
            }
            val checkTint = GravitProfileColors.contrastInk(swatchFill)

            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .then(
                        if (selected) {
                            Modifier
                                .border(2.dp, GravitTextPrimary, CircleShape)
                                .padding(3.dp)
                        } else {
                            Modifier
                        }
                    )
                    .clip(CircleShape)
                    .background(swatchFill)
                    .then(
                        if (!selected) {
                            Modifier.border(0.75.dp, GravitBorder, CircleShape)
                        } else {
                            Modifier
                        }
                    )
                    .gravitPressScale(pressedScale = 0.90f, enableHaptic = true) {
                        onSelect(swatch.argb)
                    },
                contentAlignment = Alignment.Center
            ) {
                if (isMono && !selected) {
                    Canvas(modifier = Modifier.size(16.dp)) {
                        drawArc(
                            color = if (isDark) Color(0xFF000000) else Color(0xFFFFFFFF),
                            startAngle = 90f,
                            sweepAngle = 180f,
                            useCenter = true
                        )
                        drawCircle(
                            color = if (isDark) Color(0xFF000000) else Color(0xFFFFFFFF),
                            style = Stroke(width = 1.2.dp.toPx())
                        )
                    }
                } else if (selected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = swatch.label,
                        tint = checkTint,
                        modifier = Modifier.size(if (selected) 14.dp else 16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsRowIcon(icon: ImageVector, tint: Color = GravitTextPrimary) {
    GravitIconTile(
        icon = icon,
        tint = tint,
        tileSize = 36.dp,
        cornerRadius = 10.dp,
        iconSize = 18.dp
    )
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    iconTint: Color = GravitTextPrimary,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .gravitPressScale(pressedScale = 0.985f, enableHaptic = true, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SettingsRowIcon(icon, iconTint)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = GravitTextPrimary
            )
            Text(
                text = subtitle,
                style = GravitMonoStyle,
                fontSize = 12.5.sp,
                color = GravitTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = GravitTextMuted,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun SettingsDivider(indented: Boolean = false) {
    HorizontalDivider(
        thickness = 0.5.dp,
        color = GravitBorderSubtle,
        modifier = Modifier.padding(start = if (indented) 66.dp else 16.dp, end = 16.dp)
    )
}

@Composable
private fun SettingsToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 14.5.sp, color = GravitTextPrimary, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        GravitMonochromeSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SettingsSliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, fontSize = 14.5.sp, color = GravitTextPrimary)
            Text(valueLabel, style = GravitMotion.TabularStyle, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = GravitTextPrimary)
        }
        GravitSlider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps
        )
    }
}

@Composable
private fun SettingsOptionChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
    val reduceMotion = rememberReduceMotion()
    val bgColor by animateColorAsState(
        targetValue = if (selected) GravitPillFill else GravitElevated,
        animationSpec = if (reduceMotion) snap() else GravitMotion.microSpring(),
        label = "settingsChipBg"
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) GravitPillText else GravitTextPrimary,
        animationSpec = if (reduceMotion) snap() else GravitMotion.microSpring(),
        label = "settingsChipText"
    )
    Row(
        modifier = modifier
            .height(36.dp)
            .clip(CircleShape)
            .background(bgColor)
            .gravitPressScale(pressedScale = 0.96f, enableHaptic = true, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = textColor,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun formatStorageBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(java.util.Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(java.util.Locale.US, "%.1f MB", mb)
    return String.format(java.util.Locale.US, "%.2f GB", mb / 1024.0)
}
