package com.playx.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import com.playx.player.jam.domain.JamParticipant
import com.playx.player.jam.domain.JamSessionState
import com.playx.player.jam.ui.JamPlayerOverlayHud
import com.playx.player.model.AppThemeMode
import com.playx.player.model.SmartPlaylist
import com.playx.player.model.VideoChapter
import com.playx.player.ui.components.GravitBentoCard
import com.playx.player.ui.components.GravitGlassSurface
import com.playx.player.ui.components.GravitMonochromeSwitch
import com.playx.player.ui.components.GravitPillButton
import com.playx.player.ui.components.GravitProfileAvatar
import com.playx.player.ui.components.GravitSegmentedPill
import com.playx.player.ui.components.GravitSlider
import com.playx.player.ui.components.GravitTextField
import com.playx.player.ui.theme.GravitBorderSubtle
import com.playx.player.ui.theme.GravitIsDark
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondaryAccessible
import com.playx.player.ui.theme.GxTokens
import com.playx.player.ui.theme.GxType
import com.playx.player.ui.theme.PlayXTheme

class GalleryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var isDark by remember { mutableStateOf(false) }
            var doubleFontScale by remember { mutableStateOf(false) }
            var isRtl by remember { mutableStateOf(false) }

            val baseDensity = LocalDensity.current
            val effectiveDensity = remember(baseDensity, doubleFontScale) {
                Density(baseDensity.density, fontScale = if (doubleFontScale) 2.0f else baseDensity.fontScale)
            }
            val layoutDirection = if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

            CompositionLocalProvider(
                LocalDensity provides effectiveDensity,
                LocalLayoutDirection provides layoutDirection
            ) {
                PlayXTheme(themeMode = if (isDark) AppThemeMode.DARK else AppThemeMode.WHITE) {
                    GxDesignGalleryScreen(
                        showConfigToolbar = true,
                        isDark = isDark,
                        doubleFontScale = doubleFontScale,
                        isRtl = isRtl,
                        onToggleDark = { isDark = !isDark },
                        onToggleFontScale = { doubleFontScale = !doubleFontScale },
                        onToggleRtl = { isRtl = !isRtl }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GxDesignGalleryScreen(
    showConfigToolbar: Boolean = false,
    isDark: Boolean = GravitIsDark,
    doubleFontScale: Boolean = false,
    isRtl: Boolean = false,
    onToggleDark: () -> Unit = {},
    onToggleFontScale: () -> Unit = {},
    onToggleRtl: () -> Unit = {}
) {
    val backgroundColor = if (GravitIsDark) GxTokens.Colors.Dark.background else GxTokens.Colors.Light.background
    val surfaceColor = if (GravitIsDark) GxTokens.Colors.Dark.surface else GxTokens.Colors.Light.surface
    var selectedSegment by remember { mutableIntStateOf(0) }
    var switchChecked by remember { mutableStateOf(true) }
    var sliderValue by remember { mutableFloatStateOf(0.62f) }
    var textInput by remember { mutableStateOf("Blade Runner 2049") }

    Scaffold(
        containerColor = backgroundColor,
        modifier = Modifier.fillMaxSize().testTag("gallery_root")
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(GxTokens.Spacing.marginPhone),
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s24)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                    Text(
                        text = "GX Component Gallery",
                        style = GxType.LargeTitle,
                        color = GravitTextPrimary,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = "Tokens, typography, surfaces, and controls",
                        style = GxType.Footnote,
                        color = GravitTextSecondaryAccessible
                    )
                    if (showConfigToolbar) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8),
                            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                        ) {
                            GravitPillButton(
                                text = if (isDark) "Dark" else "Light",
                                primary = isDark,
                                onClick = onToggleDark
                            )
                            GravitPillButton(
                                text = if (doubleFontScale) "200% font" else "100% font",
                                primary = doubleFontScale,
                                onClick = onToggleFontScale
                            )
                            GravitPillButton(
                                text = if (isRtl) "RTL" else "LTR",
                                primary = isRtl,
                                onClick = onToggleRtl
                            )
                        }
                    }
                }
            }

            // Colors
            item {
                GalleryCard(title = "Colors", surfaceColor = surfaceColor) {
                    val palette = listOf(
                        "Background" to backgroundColor,
                        "Surface" to surfaceColor,
                        "Label" to GravitTextPrimary,
                        "Blue" to (if (GravitIsDark) GxTokens.Colors.Dark.blue else GxTokens.Colors.Light.blue),
                        "Green" to (if (GravitIsDark) GxTokens.Colors.Dark.green else GxTokens.Colors.Light.green),
                        "Orange" to (if (GravitIsDark) GxTokens.Colors.Dark.orange else GxTokens.Colors.Light.orange),
                        "Red" to (if (GravitIsDark) GxTokens.Colors.Dark.red else GxTokens.Colors.Light.red),
                        "Video HUD" to GxTokens.Colors.VideoHud.solidFallback
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12),
                        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
                    ) {
                        palette.forEach { (name, col) ->
                            GallerySwatch(label = name, color = col)
                        }
                    }
                }
            }

            // Typography
            item {
                GalleryCard(title = "Typography", surfaceColor = surfaceColor) {
                    Text("Large Title 34/40", style = GxType.LargeTitle, color = GravitTextPrimary)
                    Text("Title 22/28 Semibold", style = GxType.Title, color = GravitTextPrimary)
                    Text("Headline 17/22 Semibold", style = GxType.Headline, color = GravitTextPrimary)
                    Text("Body 17/22 Regular", style = GxType.Body, color = GravitTextPrimary)
                    Text("Subhead 15/20 Regular", style = GxType.Subhead, color = GravitTextPrimary)
                    Text("Footnote 13/18 Regular", style = GxType.Footnote, color = GravitTextSecondaryAccessible)
                    Text("Caption 11/13 Medium", style = GxType.Caption, color = GravitTextSecondaryAccessible)
                }
            }

            // Controls & Inputs
            item {
                GalleryCard(title = "Controls & Inputs", surfaceColor = surfaceColor) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8),
                        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                    ) {
                        GravitPillButton(text = "Start watch party", icon = Icons.Default.PlayArrow, onClick = {})
                        GravitPillButton(text = "Open settings", icon = Icons.Default.Settings, primary = false, onClick = {})
                    }
                    GravitSegmentedPill(
                        tabs = listOf("Folders", "Videos"),
                        selectedIndex = selectedSegment,
                        onSelect = { selectedSegment = it }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Reduce transparency", style = GxType.Body, color = GravitTextPrimary)
                        GravitMonochromeSwitch(checked = switchChecked, onCheckedChange = { switchChecked = it })
                    }
                    GravitSlider(value = sliderValue, onValueChange = { sliderValue = it })
                    GravitTextField(
                        value = textInput,
                        onValueChange = { textInput = it },
                        placeholder = "Search library"
                    )
                }
            }

            // Surfaces, HUD & Avatars
            item {
                GalleryCard(title = "Surfaces & Jam", surfaceColor = surfaceColor) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
                    ) {
                        GravitProfileAvatar(displayName = "Aria", size = GxTokens.Spacing.s48)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Watch together card", style = GxType.Headline, color = GravitTextPrimary)
                            Text("Radius 12 · 48 dp touch target", style = GxType.Footnote, color = GravitTextSecondaryAccessible)
                        }
                    }
                    GravitGlassSurface(
                        shape = RoundedCornerShape(GxTokens.Radius.sheet),
                        fillColor = GxTokens.Colors.VideoHud.glass,
                        borderColor = GxTokens.Colors.VideoHud.border
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(GxTokens.Spacing.s16),
                            contentAlignment = Alignment.CenterEnd
                        ) {
                            JamPlayerOverlayHud(
                                sessionState = JamSessionState(
                                    active = true,
                                    clockSynced = true,
                                    participants = listOf(
                                        JamParticipant(id = "1", displayName = "Aria", avatarColor = 0, isHost = true, driftMs = 12L),
                                        JamParticipant(id = "2", displayName = "Milo", avatarColor = 0, isHost = false, driftMs = 140L),
                                        JamParticipant(id = "3", displayName = "Nora", avatarColor = 0, isHost = false, isBuffering = true)
                                    )
                                ),
                                unreadChatCount = 2,
                                showHudChip = true,
                                onOpenSecuritySheet = {},
                                onOpenChat = {},
                                onSendReaction = {},
                                onSaveFriend = {},
                                onIgnoreFriend = {},
                                onForceResync = {}
                            )
                        }
                    }
                    GravitBentoCard(cornerRadius = GxTokens.Radius.card) {
                        Column(modifier = Modifier.padding(GxTokens.Spacing.s12)) {
                            Text("Card preview", style = GxType.Headline, color = GravitTextPrimary)
                            Spacer(Modifier.height(GxTokens.Spacing.s8))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(GxTokens.Spacing.s4)
                                    .clip(CircleShape)
                                    .background(GravitBorderSubtle)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.65f)
                                        .height(GxTokens.Spacing.s4)
                                        .clip(CircleShape)
                                        .background(if (GravitIsDark) GxTokens.Colors.Dark.blue else GxTokens.Colors.Light.blue)
                                )
                            }
                        }
                    }
                }
            }

            // Continue on another device card (Phase 7)
            item {
                GalleryCard(title = "Continue on another device", surfaceColor = surfaceColor) {
                    var syncEnabled by remember { mutableStateOf(false) }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Continue on another device", style = GxType.Body, color = GravitTextPrimary)
                            Text(
                                "End-to-end encrypted by file fingerprint",
                                style = GxType.Footnote,
                                color = GravitTextSecondaryAccessible
                            )
                        }
                        GravitMonochromeSwitch(
                            checked = syncEnabled,
                            onCheckedChange = { syncEnabled = it }
                        )
                    }
                }
            }

            // HDR output preview (Phase 7)
            item {
                GalleryCard(title = "HDR output", surfaceColor = surfaceColor) {
                    var selectedIdx by remember { mutableIntStateOf(0) }
                    com.playx.player.ui.components.GravitSegmentedPill(
                        tabs = listOf("Auto", "Passthrough", "Tone-map SDR"),
                        selectedIndex = selectedIdx,
                        onSelect = { selectedIdx = it }
                    )
                }
            }

            // Transcript search preview (Phase 7)
            item {
                GalleryCard(title = "Transcript search", surfaceColor = surfaceColor) {
                    var txQuery by remember { mutableStateOf("quantum") }
                    Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                        com.playx.player.ui.components.GravitTextField(
                            value = txQuery,
                            onValueChange = { txQuery = it },
                            placeholder = "Search spoken dialogue..."
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            com.playx.player.ui.components.GravitBadgePill(
                                text = "01:23",
                                backgroundColor = GravitTextPrimary,
                                contentColor = surfaceColor
                            )
                            Text(
                                text = "Quantum mechanics changed everything.",
                                style = GxType.Footnote,
                                color = GravitTextSecondaryAccessible
                            )
                        }
                    }
                }
            }

            // Private folder preview (Phase 7)
            item {
                GalleryCard(title = "Private folder", surfaceColor = surfaceColor) {
                    var pvLocked by remember { mutableStateOf(true) }
                    com.playx.player.ui.components.PrivateFolderPreviewCard(
                        locked = pvLocked,
                        itemCount = 3,
                        onUnlockOrLockClick = { pvLocked = !pvLocked }
                    )
                }
            }

            // Network shares card (Phase 7)
            item {
                GalleryCard(title = "Network shares", surfaceColor = surfaceColor) {
                    com.playx.player.ui.components.NetworkSharesSectionCard(
                        servers = listOf(
                            com.playx.player.network.NetworkServerConfig(
                                id = "demo_smb",
                                name = "Studio NAS",
                                protocol = com.playx.player.network.NetworkProtocol.SMB,
                                host = "192.168.1.40",
                                port = 445,
                                share = "Movies"
                            )
                        ),
                        onOpenAddServer = {},
                        onBrowseServer = {},
                        onDeleteServer = {}
                    )
                }
            }

            // Home-screen widget preview (Phase 7)
            item {
                GalleryCard(title = "Home-screen widget", surfaceColor = surfaceColor) {
                    com.playx.player.widget.ContinueWatchingWidgetPreviewCard(
                        items = listOf(
                            com.playx.player.widget.ContinueWidgetItem("file:///movies/a.mkv", "Blade Runner 2049", 2_400_000L, 9_800_000L, 3L),
                            com.playx.player.widget.ContinueWidgetItem("file:///movies/b.mp4", "Dune: Part Two", 1_120_000L, 9_960_000L, 2L),
                            com.playx.player.widget.ContinueWidgetItem("file:///movies/c.mkv", "Arrival", 900_000L, 7_000_000L, 1L)
                        )
                    )
                }
            }

            // Smart playlists (Phase 7)
            item {
                GalleryCard(title = "Smart playlists", surfaceColor = surfaceColor) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8),
                        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                    ) {
                        SmartPlaylist.entries.forEachIndexed { idx, sp ->
                            GravitPillButton(
                                text = "${sp.label} · ${sp.description}",
                                primary = idx == 0,
                                onClick = {}
                            )
                        }
                    }
                }
            }

            // Chapters & Skip intro (Phase 7)
            item {
                GalleryCard(title = "Chapters & Skip intro", surfaceColor = surfaceColor) {
                    val sampleChapters = listOf(
                        VideoChapter(0L, 90_000L, "Opening"),
                        VideoChapter(90_000L, 600_000L, "Act I")
                    )
                    com.playx.player.ui.screens.SkipIntroGlassPill(onSkip = {})
                    sampleChapters.forEachIndexed { idx, ch ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(GxTokens.Radius.card))
                                .background(backgroundColor)
                                .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s8),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${idx + 1}. ${ch.title}",
                                style = GxType.Subhead,
                                color = GravitTextPrimary
                            )
                            Text(
                                text = "${ch.startMs / 1000}s",
                                style = GxType.Footnote,
                                color = GravitTextSecondaryAccessible
                            )
                        }
                    }
                }
            }

            // Offline AI subtitles (Phase 7)
            item {
                GalleryCard(title = "Offline AI subtitles (whisper.cpp)", surfaceColor = surfaceColor) {
                    var selectedModel by remember { mutableStateOf(com.playx.player.model.WhisperModelOption.TINY) }
                    var translateEn by remember { mutableStateOf(false) }
                    Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                        com.playx.player.model.WhisperModelOption.entries.forEach { m ->
                            GravitPillButton(
                                text = m.pickerLabel,
                                primary = selectedModel == m,
                                onClick = { selectedModel = m }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Translate to English", style = GxType.Subhead, color = GravitTextPrimary)
                        GravitMonochromeSwitch(checked = translateEn, onCheckedChange = { translateEn = it })
                    }
                    GravitPillButton(
                        text = "Download (${selectedModel.sizeLabel}) & Generate",
                        primary = true,
                        onClick = {}
                    )
                }
            }

            // Chromecast casting (Phase 7)
            item {
                GalleryCard(title = "Chromecast casting", surfaceColor = surfaceColor) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Living Room TV", style = GxType.Headline, color = GravitTextPrimary)
                            Text("Local HTTP range stream · 206 Partial Content", style = GxType.Footnote, color = GravitTextSecondaryAccessible)
                        }
                        GravitPillButton(text = "Disconnect", primary = false, onClick = {})
                    }
                }
            }

            // Android TV 10-foot UI (Phase 7)
            item {
                GalleryCard(title = "Android TV (10-foot UI · 1.5x type)", surfaceColor = surfaceColor) {
                    com.playx.player.ui.theme.PlayXTheme(
                        themeMode = if (isDark) com.playx.player.model.AppThemeMode.DARK else com.playx.player.model.AppThemeMode.WHITE,
                        tvModeOverride = true
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                            Text(
                                text = "Headline 1.5x (25.5 sp)",
                                style = GxType.Headline,
                                color = GravitTextPrimary
                            )
                            Text(
                                text = "Body 1.5x (25.5 sp) · D-pad focus & Leanback launcher",
                                style = GxType.Footnote,
                                color = GravitTextSecondaryAccessible
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GalleryCard(
    title: String,
    surfaceColor: Color,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
        Text(
            text = title,
            style = GxType.Headline,
            color = GravitTextPrimary,
            modifier = Modifier.semantics { heading() }
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(GxTokens.Radius.card))
                .background(surfaceColor)
                .padding(GxTokens.Spacing.s16),
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
        ) {
            content()
        }
    }
}

@Composable
private fun GallerySwatch(label: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
    ) {
        Box(
            modifier = Modifier
                .size(GxTokens.Spacing.s24)
                .clip(CircleShape)
                .background(color)
                .border(Dp.Hairline, GravitBorderSubtle, CircleShape)
        )
        Text(text = label, style = GxType.Footnote, color = GravitTextPrimary)
    }
}
