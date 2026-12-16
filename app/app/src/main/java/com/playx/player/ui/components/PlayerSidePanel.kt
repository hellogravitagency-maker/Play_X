package com.playx.player.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.playx.player.data.SettingsRepository
import com.playx.player.model.ABLoopState
import com.playx.player.model.AspectMode
import com.playx.player.model.DecoderMode
import com.playx.player.model.EqualizerPreset
import com.playx.player.model.EqualizerState
import com.playx.player.model.LockTarget
import com.playx.player.model.LoopMode
import com.playx.player.model.PlayerSettings
import com.playx.player.model.ReverbPreset
import com.playx.player.model.StereoMode
import com.playx.player.model.SubtitleAlignment
import com.playx.player.model.SubtitleCue
import com.playx.player.model.TrackOption
import com.playx.player.model.VideoBookmark
import com.playx.player.model.VideoChapter
import com.playx.player.model.WhisperModelOption
import com.playx.player.player.GestureEngine
import com.playx.player.subtitles.AiSubtitleStage
import com.playx.player.subtitles.AiSubtitleState
import com.playx.player.subtitles.WhisperSubtitleGenerator
import com.playx.player.ui.theme.Echo
import com.playx.player.ui.theme.EchoDivider
import com.playx.player.ui.theme.EchoShapes
import com.playx.player.ui.theme.tabularFigures
import com.playx.player.ui.theme.GravitBorderSubtle
import com.playx.player.ui.theme.GravitElevated
import com.playx.player.ui.theme.GravitGlassOpaque
import com.playx.player.ui.theme.GravitIsDark
import com.playx.player.ui.theme.GravitPillFill
import com.playx.player.ui.theme.GravitPillText
import com.playx.player.ui.theme.GravitSidebar
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondaryAccessible
import com.playx.player.ui.theme.GravitTitanium
import com.playx.player.ui.theme.GxTokens
import com.playx.player.ui.theme.GxType
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class PlayerSideTab(val label: String, val icon: ImageVector) {
    PLAYBACK("Playback", Icons.Default.PlayArrow),
    AUDIO("Audio", Icons.Default.Equalizer),
    SUBTITLES("Subtitles", Icons.Default.ClosedCaption),
    QUEUE("Queue", Icons.AutoMirrored.Filled.QueueMusic)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerSideSettingsPanel(
    activeTab: PlayerSideTab?,
    onSelectTab: (PlayerSideTab) -> Unit,
    onDismiss: () -> Unit,
    settings: PlayerSettings,
    playbackSpeed: Float = 1.0f,
    aspectMode: AspectMode = AspectMode.FIT,
    zoomScale: Float = 1.0f,
    decoderMode: DecoderMode,
    abLoop: ABLoopState,
    positionState: State<Long>,
    durationState: State<Long>,
    sleepTimerRemainingSec: Int?,
    activeSleepMinutes: Int?,
    videoRotationDeg: Int,
    mirrorHorizontal: Boolean,
    flipVertical: Boolean,
    videoTrackOff: Boolean,
    backgroundPlayEnabled: Boolean,
    onToggleTheme: () -> Unit = {},
    onChangeSpeed: (Float) -> Unit = {},
    onSelectAspect: (AspectMode) -> Unit = {},
    onChangeZoom: (Float) -> Unit = {},
    onResetZoom: () -> Unit = {},
    onStepFrame: (Int) -> Unit = {},
    onCaptureSnapshot: () -> Unit = {},
    onEnterPip: () -> Unit = {},
    onSelectDecoder: (DecoderMode) -> Unit,
    onSetPointA: (Long) -> Unit,
    onSetPointB: (Long) -> Unit,
    onClearABLoop: () -> Unit,
    onSetSleepTimerMin: (Int?) -> Unit,
    onRotateVideo: () -> Unit,
    onToggleMirror: () -> Unit,
    onToggleFlipVertical: () -> Unit,
    onToggleVideoTrackOff: (Boolean) -> Unit,
    onToggleBackgroundPlay: (Boolean) -> Unit,
    onToggleGestureFlag: (Int) -> Unit,
    onUpdateSettings: ((PlayerSettings) -> PlayerSettings) -> Unit,
    eqState: EqualizerState,
    presets: List<EqualizerPreset>,
    audioTracks: List<TrackOption>,
    stereoMode: StereoMode,
    muted: Boolean,
    externalAudioName: String?,
    onSelectAudioTrack: (TrackOption) -> Unit,
    onPickExternalAudio: () -> Unit,
    onClearExternalAudio: () -> Unit = {},
    onToggleMute: (Boolean) -> Unit,
    onSelectStereoMode: (StereoMode) -> Unit,
    onToggleEq: (Boolean) -> Unit,
    onSelectPreset: (EqualizerPreset) -> Unit,
    onBandLevelChange: (Int, Short) -> Unit,
    onBassBoostChange: (Int) -> Unit,
    onVirtualizerChange: (Int) -> Unit = {},
    onReverbChange: (ReverbPreset) -> Unit,
    onSoftwareBoostChange: (Int) -> Unit,
    hasLoadedSubtitle: Boolean,
    syncOffsetMs: Long,
    subtitleSpeed: Float,
    subtitleCues: List<SubtitleCue>,
    activeCueIndex: Int,
    embeddedSubTracks: List<TrackOption>,
    onSelectEmbeddedSubTrack: (TrackOption) -> Unit,
    onJumpSubtitleCue: (Int) -> Unit = {},
    onSeekToMs: (Long) -> Unit,
    onSubtitleSpeedChange: (Float) -> Unit,
    onPickSubtitleFile: () -> Unit,
    onToggleSubtitleVisible: () -> Unit,
    onSyncOffsetChange: (Long) -> Unit,
    title: String,
    videoResolution: String,
    playlistTitles: List<String>,
    currentIndex: Int,
    bookmarks: List<VideoBookmark>,
    chapters: List<VideoChapter> = emptyList(),
    aiSubtitleState: AiSubtitleState = AiSubtitleState(),
    onStartAiSubtitles: () -> Unit = {},
    onCancelAiSubtitles: () -> Unit = {},
    onSelectPlaylistIndex: (Int) -> Unit,
    onAddBookmark: () -> Unit,
    onSeekToBookmark: (VideoBookmark) -> Unit,
    onDeleteBookmark: (VideoBookmark) -> Unit,
    onDownloadCurrentStream: (() -> Unit)? = null
) {
    val reduceMotion = rememberReduceMotion()
    val reduceTransparency = rememberReduceTransparency()
    val visible = activeTab != null
    val isDark = GravitIsDark
    @Suppress("UNUSED_VARIABLE")
    val _unusedToggleGestureFlag = onToggleGestureFlag

    var advancedExpanded by remember { mutableStateOf(false) }

    BackHandler(enabled = visible) {
        onDismiss()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(GravitMotion.adaptiveFade(reduceMotion)),
            exit = fadeOut(GravitMotion.adaptiveFade(reduceMotion)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.36f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = if (reduceMotion) fadeIn(snap()) else slideInHorizontally(
                animationSpec = GravitMotion.sheetSpring(),
                initialOffsetX = { it / 2 }
            ) + fadeIn(GravitMotion.uiSpring()),
            exit = if (reduceMotion) fadeOut(snap()) else slideOutHorizontally(
                animationSpec = GravitMotion.sheetSpring(),
                targetOffsetX = { it / 2 }
            ) + fadeOut(GravitMotion.uiSpring()),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .statusBarsPadding()
                .navigationBarsPadding()
                .displayCutoutPadding()
                .padding(end = GxTokens.Spacing.s12, top = GxTokens.Spacing.s12, bottom = GxTokens.Spacing.s12)
        ) {
            val currentTab = activeTab ?: PlayerSideTab.PLAYBACK
            val panelShape = EchoShapes.dialog
            val panelFill = Echo.colors.surface

            Column(
                modifier = Modifier
                    .widthIn(min = GxTokens.Size.firstPlayGuideBox, max = GxTokens.Size.sidePanelWidth)
                    .heightIn(max = GxTokens.Size.sheetMaxHeight)
                    .gxFloatingElevation(panelShape)
                    .clip(panelShape)
                    .background(panelFill)
                    .border(Echo.spacing.hairline, Echo.colors.separator.copy(alpha = 0.45f), panelShape)
                    .testTag("player_side_panel")
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s12)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Player Settings",
                        style = GxType.Headline,
                        color = GravitTextPrimary
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(GxTokens.Size.touchTargetAndroid)
                                .clip(CircleShape)
                                .clickable(onClick = onToggleTheme),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isDark) Icons.Default.LightMode else Icons.Default.DarkMode,
                                contentDescription = if (isDark) "Use light theme" else "Use dark theme",
                                tint = GravitTextPrimary,
                                modifier = Modifier.size(GxTokens.Size.iconMedium)
                            )
                        }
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
                                tint = GravitTextPrimary,
                                modifier = Modifier.size(GxTokens.Size.iconMedium)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(GxTokens.Spacing.s8))

                // Clean borderless underline 4-Tab Row (Playback · Audio · Subtitles · Queue)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PlayerSideTab.entries.forEach { entry ->
                        val selected = currentTab == entry
                        val tint = if (selected) Echo.colors.accent else Echo.colors.textSecondary
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = Echo.spacing.minHitArea)
                                .testTag("side_tab_${entry.name.lowercase()}")
                                .gxDpadFocusable(EchoShapes.badge)
                                .semantics {
                                    this.selected = selected
                                    role = Role.Tab
                                }
                                .clickable { onSelectTab(entry) }
                                .padding(top = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = entry.icon,
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = entry.label,
                                style = Echo.type.caption1.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = tint,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.65f)
                                    .height(2.dp)
                                    .clip(EchoShapes.pill)
                                    .background(if (selected) Echo.colors.accent else Color.Transparent)
                            )
                        }
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = Echo.colors.separator)

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(top = GxTokens.Spacing.s12),
                    verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
                ) {
                    when (currentTab) {
                        PlayerSideTab.PLAYBACK -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SideLabel("Playback speed")
                                Text(
                                    text = String.format(Locale.US, "%.2fx", playbackSpeed),
                                    style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                                    color = GravitTextPrimary
                                )
                            }
                            GravitSlider(
                                value = playbackSpeed.coerceIn(GestureEngine.MIN_SPEED, GestureEngine.MAX_SPEED),
                                onValueChange = { raw ->
                                    val snapped = ((raw / GestureEngine.SPEED_STEP).roundToInt() * GestureEngine.SPEED_STEP)
                                        .coerceIn(GestureEngine.MIN_SPEED, GestureEngine.MAX_SPEED)
                                    onChangeSpeed(snapped)
                                },
                                valueRange = GestureEngine.MIN_SPEED..GestureEngine.MAX_SPEED
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)) {
                                SideChip(label = "-0.05", selected = false, modifier = Modifier.weight(1f)) {
                                    onChangeSpeed((playbackSpeed - GestureEngine.SPEED_STEP).coerceAtLeast(GestureEngine.MIN_SPEED))
                                }
                                SideChip(
                                    label = "1.0x",
                                    selected = abs(playbackSpeed - 1.0f) < 0.01f,
                                    modifier = Modifier.weight(1f)
                                ) { onChangeSpeed(1.0f) }
                                SideChip(label = "+0.05", selected = false, modifier = Modifier.weight(1f)) {
                                    onChangeSpeed((playbackSpeed + GestureEngine.SPEED_STEP).coerceAtMost(GestureEngine.MAX_SPEED))
                                }
                            }
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                            ) {
                                listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f).forEach { spd ->
                                    SideChip(
                                        label = "${spd}x",
                                        selected = abs(playbackSpeed - spd) < 0.02f
                                    ) { onChangeSpeed(spd) }
                                }
                            }

                            SideDivider()
                            SideLabel("Repeat")
                            Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)) {
                                LoopMode.entries.forEach { mode ->
                                    SideChip(
                                        label = mode.label,
                                        selected = settings.loopMode == mode,
                                        modifier = Modifier.weight(1f),
                                        onClick = { onUpdateSettings { it.copy(loopMode = mode) } }
                                    )
                                }
                            }

                            SideLabel(
                                "Sleep" + (sleepTimerRemainingSec?.let { " · ${it / 60}:${String.format(Locale.US, "%02d", it % 60)}" } ?: "")
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                            ) {
                                listOf(null to "Off", 15 to "15m", 30 to "30m", 60 to "60m", 90 to "90m").forEach { (mins, lbl) ->
                                    val selected = if (mins == null) sleepTimerRemainingSec == null else activeSleepMinutes == mins
                                    SideChip(
                                        label = lbl,
                                        selected = selected,
                                        onClick = { onSetSleepTimerMin(mins) }
                                    )
                                }
                            }
                            SideToggle("Finish video before sleep", settings.sleepFinishCurrentVideo) { c ->
                                onUpdateSettings { it.copy(sleepFinishCurrentVideo = c) }
                            }

                            SideDivider()
                            SideToggle("Resume playback position", settings.resumeEnabled) { c ->
                                onUpdateSettings { it.copy(resumeEnabled = c) }
                            }
                            SideToggle("Show remaining time", settings.showRemainingTime) { c ->
                                onUpdateSettings { it.copy(showRemainingTime = c) }
                            }
                            if (onDownloadCurrentStream != null) {
                                SideDivider()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = Echo.spacing.minHitArea)
                                        .clickable(onClick = onDownloadCurrentStream)
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Download stream video",
                                        style = Echo.type.subhead.copy(fontWeight = FontWeight.SemiBold),
                                        color = Echo.colors.accent
                                    )
                                }
                            }
                            SideToggle("Shuffle playlist", settings.shuffleEnabled) { c ->
                                onUpdateSettings { it.copy(shuffleEnabled = c) }
                            }
                            SideToggle("Background play", backgroundPlayEnabled, onToggleBackgroundPlay)
                            SideToggle(
                                "Lock rotation with touch",
                                (settings.lockTarget and LockTarget.ROTATION) != 0
                            ) { checked ->
                                onUpdateSettings {
                                    val nextTarget = if (checked) it.lockTarget or LockTarget.ROTATION else it.lockTarget and LockTarget.ROTATION.inv()
                                    it.copy(lockTarget = nextTarget or LockTarget.TOUCH)
                                }
                            }

                            SideDivider()
                            // Playback > Advanced (clean cardless hairline row)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = Echo.spacing.minHitArea)
                                    .testTag("side_panel_advanced_toggle")
                                    .clickable { advancedExpanded = !advancedExpanded }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Advanced",
                                    style = Echo.type.subhead.copy(fontWeight = FontWeight.SemiBold),
                                    color = Echo.colors.textPrimary
                                )
                                Icon(
                                    imageVector = if (advancedExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = if (advancedExpanded) "Collapse advanced options" else "Expand advanced options",
                                    tint = Echo.colors.textSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            AnimatedVisibility(
                                visible = advancedExpanded,
                                enter = if (reduceMotion) fadeIn(snap()) else expandVertically(GravitMotion.uiSpring()) + fadeIn(GravitMotion.uiSpring()),
                                exit = if (reduceMotion) fadeOut(snap()) else shrinkVertically(GravitMotion.uiSpring()) + fadeOut(GravitMotion.uiSpring())
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("playback_advanced_content")
                                        .padding(top = GxTokens.Spacing.s8),
                                    verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
                                ) {
                                    SideLabel("Transform")
                                    Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)) {
                                        SideChip(
                                            label = "Mirror",
                                            selected = mirrorHorizontal,
                                            modifier = Modifier.weight(1f),
                                            onClick = onToggleMirror
                                        )
                                        SideChip(
                                            label = "Flip",
                                            selected = flipVertical,
                                            modifier = Modifier.weight(1f),
                                            onClick = onToggleFlipVertical
                                        )
                                        SideChip(
                                            label = if (videoRotationDeg != 0) "${videoRotationDeg}°" else "Rotate",
                                            selected = videoRotationDeg != 0,
                                            modifier = Modifier.weight(1f),
                                            onClick = onRotateVideo
                                        )
                                    }

                                    SideLabel("A-B loop")
                                    Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)) {
                                        SideChip(
                                            label = abLoop.pointAMs?.let { "A ${formatTimeMs(it)}" } ?: "Set A",
                                            selected = abLoop.pointAMs != null,
                                            modifier = Modifier.weight(1f),
                                            onClick = { onSetPointA(positionState.value) }
                                        )
                                        SideChip(
                                            label = abLoop.pointBMs?.let { "B ${formatTimeMs(it)}" } ?: "Set B",
                                            selected = abLoop.pointBMs != null,
                                            modifier = Modifier.weight(1f),
                                            onClick = { onSetPointB(positionState.value) }
                                        )
                                        if (abLoop.pointAMs != null || abLoop.pointBMs != null) {
                                            SideChip(label = "Clear", selected = false, onClick = onClearABLoop)
                                        }
                                    }

                                    SideLabel("Frame step")
                                    Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)) {
                                        SideChip(label = "-1f", selected = false, modifier = Modifier.weight(1f)) { onStepFrame(-1) }
                                        SideChip(label = "+1f", selected = false, modifier = Modifier.weight(1f)) { onStepFrame(1) }
                                        SideChip(label = "Snap", selected = false, modifier = Modifier.weight(1f)) { onCaptureSnapshot() }
                                        SideChip(label = "PiP", selected = false, modifier = Modifier.weight(1f)) {
                                            onDismiss()
                                            onEnterPip()
                                        }
                                    }

                                    SideLabel("Aspect ratio")
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6),
                                        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                                    ) {
                                        AspectMode.entries.forEach { mode ->
                                            SideChip(
                                                label = mode.label,
                                                selected = aspectMode == mode,
                                                onClick = { onSelectAspect(mode) }
                                            )
                                        }
                                    }
                                    SideSlider(
                                        title = "Zoom",
                                        valueLabel = "${(zoomScale * 100f).roundToInt()}%",
                                        value = zoomScale.coerceIn(GestureEngine.ZOOM_MIN, GestureEngine.ZOOM_MAX),
                                        range = GestureEngine.ZOOM_MIN..GestureEngine.ZOOM_MAX
                                    ) { v ->
                                        onChangeZoom(GestureEngine.clampZoom(v))
                                    }
                                    if (abs(zoomScale - 1f) > 0.02f) {
                                        SideChip(label = "Reset zoom", selected = false, modifier = Modifier.fillMaxWidth()) {
                                            onResetZoom()
                                        }
                                    }

                                    SideLabel("Decoder mode")
                                    Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)) {
                                        DecoderMode.entries.forEach { mode ->
                                            SideChip(
                                                label = mode.label,
                                                selected = decoderMode == mode,
                                                modifier = Modifier.weight(1f),
                                                onClick = { onSelectDecoder(mode) }
                                            )
                                        }
                                    }

                                    SideSlider(
                                        title = "Double-tap skip",
                                        valueLabel = "${settings.doubleTapSeekSeconds} s",
                                        value = settings.doubleTapSeekSeconds.toFloat(),
                                        range = 1f..60f
                                    ) { v ->
                                        onUpdateSettings { it.copy(doubleTapSeekSeconds = v.roundToInt().coerceIn(1, 60)) }
                                    }
                                    SideSlider(
                                        title = "Hold speed",
                                        valueLabel = String.format(Locale.US, "%.2fx", settings.longPressFastSpeed),
                                        value = settings.longPressFastSpeed.coerceIn(1.25f, 4.0f),
                                        range = 1.25f..4.0f
                                    ) { v ->
                                        val snapped = (v * 4f).roundToInt() / 4f
                                        onUpdateSettings { it.copy(longPressFastSpeed = snapped.coerceIn(1.25f, 4.0f)) }
                                    }
                                    val autoStep = SettingsRepository.stepForAutoHideMs(settings.autoHideDelayMs)
                                    SideSlider(
                                        title = "Controls timeout",
                                        valueLabel = String.format(Locale.US, "%.1f s", settings.autoHideDelayMs / 1000.0),
                                        value = autoStep.toFloat(),
                                        range = 0f..23f
                                    ) { v ->
                                        val ms = SettingsRepository.autoHideMsForStep(v.roundToInt())
                                        onUpdateSettings { it.copy(autoHideDelayMs = ms) }
                                    }

                                    SideToggle("Auto-rotate", settings.autoRotateToVideo) { c ->
                                        onUpdateSettings { it.copy(autoRotateToVideo = c) }
                                    }
                                    SideToggle("Ambient edge lighting", settings.ambientGlowEnabled) { c ->
                                        onUpdateSettings { it.copy(ambientGlowEnabled = c) }
                                    }
                                    SideToggle("Eye comfort filter", settings.nightModeEnabled) { c ->
                                        onUpdateSettings { it.copy(nightModeEnabled = c) }
                                    }
                                    if (settings.nightModeEnabled) {
                                        SideSlider(
                                            title = "Warmth",
                                            valueLabel = "${(settings.nightModeStrength * 100).roundToInt()}%",
                                            value = settings.nightModeStrength.coerceIn(0.05f, 0.65f),
                                            range = 0.05f..0.65f
                                        ) { v ->
                                            onUpdateSettings { it.copy(nightModeStrength = v.coerceIn(0.05f, 0.65f)) }
                                        }
                                    }
                                    SideToggle("Audio only", videoTrackOff, onToggleVideoTrackOff)

                                    SideDivider()
                                    SideLabel("Media details")
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Text(
                                            text = title,
                                            style = Echo.type.footnote.copy(fontWeight = FontWeight.SemiBold),
                                            color = Echo.colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        SidePanelVideoDetailsText(
                                            videoResolution = videoResolution,
                                            durationState = durationState,
                                            decoderLabel = decoderMode.label
                                        )
                                        Text(
                                            text = "${audioTracks.size} audio · ${embeddedSubTracks.size} embedded subtitles",
                                            style = Echo.type.caption1,
                                            color = Echo.colors.textSecondary
                                        )
                                    }
                                }
                            }
                        }

                        PlayerSideTab.AUDIO -> {
                            SideToggle("Mute", muted, onToggleMute)
                            SideSlider(
                                title = "Volume and boost",
                                valueLabel = if (eqState.softwareBoostPercent > 100) "${eqState.softwareBoostPercent}% boost" else "${eqState.softwareBoostPercent}%",
                                value = eqState.softwareBoostPercent.toFloat(),
                                range = 0f..200f
                            ) { onSoftwareBoostChange(it.roundToInt()) }

                            SideDivider()
                            SideToggle("5-band equalizer", eqState.enabled, onToggleEq)

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6),
                                verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                            ) {
                                presets.forEach { preset ->
                                    SideChip(
                                        label = preset.name,
                                        selected = eqState.selectedPreset == preset.name,
                                        onClick = { onSelectPreset(preset) }
                                    )
                                }
                            }

                            EqResponseCurve(
                                bandLevelsMb = eqState.bandLevelsMb,
                                minLevelMb = eqState.minBandLevelMb,
                                maxLevelMb = eqState.maxBandLevelMb,
                                enabled = eqState.enabled,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(GxTokens.Spacing.s72)
                            )

                            eqState.bandLevelsMb.forEachIndexed { idx, levelMb ->
                                val freqHz = eqState.centerFreqsHz.getOrElse(idx) { 1000 }
                                val freqLabel = when {
                                    freqHz >= 1000 && freqHz % 1000 == 0 -> "${freqHz / 1000} kHz"
                                    freqHz >= 1000 -> String.format(Locale.US, "%.1f kHz", freqHz / 1000f)
                                    else -> "$freqHz Hz"
                                }
                                SideSlider(
                                    title = freqLabel,
                                    valueLabel = String.format(Locale.US, "%+.1f dB", levelMb / 100f),
                                    value = levelMb.toFloat(),
                                    range = eqState.minBandLevelMb.toFloat()..eqState.maxBandLevelMb.toFloat()
                                ) { v ->
                                    onBandLevelChange(idx, v.roundToInt().toShort())
                                }
                            }

                            SideDivider()
                            SideSlider(
                                title = "Bass boost",
                                valueLabel = "${(eqState.bassBoostStrength / 10f).roundToInt()}%",
                                value = eqState.bassBoostStrength.toFloat(),
                                range = 0f..1000f
                            ) { onBassBoostChange(it.roundToInt()) }

                            SideSlider(
                                title = "Spatial virtualizer",
                                valueLabel = "${(eqState.virtualizerStrength / 10f).roundToInt()}%",
                                value = eqState.virtualizerStrength.toFloat(),
                                range = 0f..1000f
                            ) { onVirtualizerChange(it.roundToInt()) }

                            SideLabel("Stereo routing")
                            Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)) {
                                StereoMode.entries.forEach { mode ->
                                    SideChip(
                                        label = if (mode == StereoMode.REVERSE_STEREO) "Rev L/R" else mode.label,
                                        selected = stereoMode == mode,
                                        modifier = Modifier.weight(1f),
                                        onClick = { onSelectStereoMode(mode) }
                                    )
                                }
                            }

                            SideLabel("Reverb")
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6),
                                verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                            ) {
                                ReverbPreset.entries.forEach { preset ->
                                    SideChip(
                                        label = preset.label,
                                        selected = eqState.reverbPreset == preset,
                                        onClick = { onReverbChange(preset) }
                                    )
                                }
                            }

                            if (audioTracks.isNotEmpty()) {
                                SideDivider()
                                SideLabel("Audio track")
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                                ) {
                                    audioTracks.forEach { track ->
                                        SideChip(label = track.label, selected = track.selected) {
                                            onSelectAudioTrack(track)
                                        }
                                    }
                                }
                            }

                            SideDivider()
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = externalAudioName ?: "External audio",
                                    style = GxType.Footnote,
                                    color = GravitTextSecondaryAccessible,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = GxTokens.Spacing.s8)
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)) {
                                    if (externalAudioName != null) {
                                        SideChip(label = "Clear", selected = false, onClick = onClearExternalAudio)
                                    }
                                    SideChip(label = "Browse", selected = false, onClick = onPickExternalAudio)
                                }
                            }
                        }

                        PlayerSideTab.SUBTITLES -> {
                            val subStyle = settings.subtitleStyle
                            val panelCtx = LocalContext.current
                            val modelCached = remember(settings.whisperModel, aiSubtitleState.stage) {
                                WhisperSubtitleGenerator.isModelDownloaded(panelCtx, settings.whisperModel)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)) {
                                SideChip(
                                    label = "Load file",
                                    selected = true,
                                    modifier = Modifier.weight(1f),
                                    onClick = onPickSubtitleFile
                                )
                                if (hasLoadedSubtitle || embeddedSubTracks.isNotEmpty()) {
                                    SideChip(
                                        label = "Show/hide",
                                        selected = false,
                                        modifier = Modifier.weight(1f),
                                        onClick = onToggleSubtitleVisible
                                    )
                                }
                            }

                            if (embeddedSubTracks.isNotEmpty()) {
                                SideLabel("Embedded tracks")
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                                ) {
                                    embeddedSubTracks.forEach { track ->
                                        SideChip(label = track.label, selected = track.selected) {
                                            onSelectEmbeddedSubTrack(track)
                                        }
                                    }
                                }
                            }

                            if (hasLoadedSubtitle) {
                                SideLabel("Cue jump")
                                Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)) {
                                    SideChip(label = "Prev line", selected = false, modifier = Modifier.weight(1f)) {
                                        onJumpSubtitleCue(-1)
                                    }
                                    SideChip(label = "Next line", selected = false, modifier = Modifier.weight(1f)) {
                                        onJumpSubtitleCue(1)
                                    }
                                }
                            }

                            SideLabel("Sync (${String.format(Locale.US, "%+.1fs", syncOffsetMs / 1000f)})")
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6),
                                verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                            ) {
                                listOf(-500L to "-0.5s", -100L to "-0.1s", 0L to "Reset", 100L to "+0.1s", 500L to "+0.5s").forEach { (delta, lbl) ->
                                    SideChip(
                                        label = lbl,
                                        selected = delta == 0L && syncOffsetMs == 0L,
                                        onClick = { onSyncOffsetChange(if (delta == 0L) 0L else syncOffsetMs + delta) }
                                    )
                                }
                            }

                            SideLabel("Speed (${String.format(Locale.US, "%.1f%%", subtitleSpeed * 100f)})")
                            Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)) {
                                SideChip(label = "-0.1%", selected = false, modifier = Modifier.weight(1f)) {
                                    onSubtitleSpeedChange((subtitleSpeed - 0.001f).coerceIn(0.5f, 2.0f))
                                }
                                SideChip(
                                    label = "100%",
                                    selected = abs(subtitleSpeed - 1.0f) < 0.0005f,
                                    modifier = Modifier.weight(1f)
                                ) { onSubtitleSpeedChange(1.0f) }
                                SideChip(label = "+0.1%", selected = false, modifier = Modifier.weight(1f)) {
                                    onSubtitleSpeedChange((subtitleSpeed + 0.001f).coerceIn(0.5f, 2.0f))
                                }
                            }

                            if (subtitleCues.isNotEmpty()) {
                                SideDivider()
                                var transcriptQuery by remember { mutableStateOf("") }
                                SideLabel("Transcript (${subtitleCues.size} cues)")
                                GravitTextField(
                                    value = transcriptQuery,
                                    onValueChange = { transcriptQuery = it },
                                    placeholder = "Search dialogue...",
                                    leadingIcon = Icons.Default.Search,
                                    fillColor = GravitTitanium,
                                    modifier = Modifier.testTag("transcript_search_input")
                                )
                                val visibleCues = remember(subtitleCues, activeCueIndex, transcriptQuery) {
                                    val q = transcriptQuery.trim().lowercase()
                                    if (q.isNotEmpty()) {
                                        subtitleCues.filter { it.text.lowercase().contains(q) }.take(12)
                                    } else {
                                        val startWindow = if (activeCueIndex >= 0) (activeCueIndex - 3).coerceAtLeast(0) else 0
                                        subtitleCues.drop(startWindow).take(12)
                                    }
                                }
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    if (visibleCues.isEmpty()) {
                                        Text(
                                            text = "No matching subtitle lines.",
                                            style = Echo.type.footnote,
                                            color = Echo.colors.textSecondary,
                                            modifier = Modifier.padding(vertical = 8.dp)
                                        )
                                    }
                                    visibleCues.forEachIndexed { idx, cue ->
                                        val isActive = cue.index == activeCueIndex
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .defaultMinSize(minHeight = Echo.spacing.minHitArea)
                                                .clip(EchoShapes.art)
                                                .background(if (isActive) Echo.colors.accentFill else Color.Transparent)
                                                .testTag("transcript_result_$idx")
                                                .clickable { onSeekToMs(cue.startMs) }
                                                .padding(horizontal = 8.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = formatTimeMs(cue.startMs),
                                                style = Echo.type.caption1.tabularFigures(),
                                                color = if (isActive) Echo.colors.accent else Echo.colors.textSecondary,
                                                modifier = Modifier.width(48.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = cue.text.replace("\n", " "),
                                                style = Echo.type.footnote,
                                                color = if (isActive) Echo.colors.accent else Echo.colors.textPrimary,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        if (idx < visibleCues.lastIndex) {
                                            EchoDivider(leadingInset = 54.dp)
                                        }
                                    }
                                }
                            }

                            SideDivider()
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .testTag("ai_subtitles_card"),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                SideLabel("Offline AI subtitles (whisper.cpp)")
                                Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)) {
                                    WhisperModelOption.entries.forEach { m ->
                                        SideChip(
                                            label = m.pickerLabel,
                                            selected = settings.whisperModel == m,
                                            modifier = Modifier.weight(1f),
                                            onClick = { onUpdateSettings { it.copy(whisperModel = m) } }
                                        )
                                    }
                                }
                                Text(
                                    text = if (modelCached) {
                                        "${settings.whisperModel.label} (${settings.whisperModel.sizeLabel}) ready offline"
                                    } else {
                                        "Downloads ${settings.whisperModel.sizeLabel} on first use · saves .srt"
                                    },
                                    style = GxType.Footnote,
                                    color = GravitTextSecondaryAccessible
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                                        .testTag("ai_subtitles_translate_toggle")
                                        .clickable {
                                            onUpdateSettings {
                                                it.copy(whisperTranslateToEnglish = !it.whisperTranslateToEnglish)
                                            }
                                        },
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Translate to English", style = GxType.Subhead, color = GravitTextPrimary)
                                    GravitMonochromeSwitch(
                                        checked = settings.whisperTranslateToEnglish,
                                        onCheckedChange = { c ->
                                            onUpdateSettings { it.copy(whisperTranslateToEnglish = c) }
                                        }
                                    )
                                }
                                if (aiSubtitleState.isRunning) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(GxTokens.Spacing.s4)
                                            .clip(CircleShape)
                                            .background(GravitBorderSubtle)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(aiSubtitleState.progress.coerceIn(0.02f, 1f))
                                                .height(GxTokens.Spacing.s4)
                                                .clip(CircleShape)
                                                .background(if (GravitIsDark) GxTokens.Colors.Dark.blue else GxTokens.Colors.Light.blue)
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = aiSubtitleState.statusText,
                                            style = GxType.Footnote,
                                            color = GravitTextSecondaryAccessible,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f).padding(end = GxTokens.Spacing.s8)
                                        )
                                        SideChip(
                                            label = "Cancel",
                                            selected = false,
                                            modifier = Modifier.testTag("ai_subtitles_cancel_btn"),
                                            onClick = onCancelAiSubtitles
                                        )
                                    }
                                } else {
                                    SideChip(
                                        label = if (modelCached) {
                                            "Generate AI subtitles"
                                        } else {
                                            "Download (${settings.whisperModel.sizeLabel}) & Generate"
                                        },
                                        selected = true,
                                        modifier = Modifier.fillMaxWidth().testTag("ai_subtitles_generate_btn"),
                                        onClick = onStartAiSubtitles
                                    )
                                    if (aiSubtitleState.statusText.isNotBlank()) {
                                        val statusColor = if (aiSubtitleState.stage == AiSubtitleStage.FAILED) {
                                            if (GravitIsDark) GxTokens.Colors.Dark.red else GxTokens.Colors.Light.red
                                        } else {
                                            GravitTextSecondaryAccessible
                                        }
                                        Text(
                                            text = aiSubtitleState.statusText,
                                            style = GxType.Footnote,
                                            color = statusColor
                                        )
                                    }
                                }
                            }

                            SideDivider()
                            SideSlider(
                                title = "Size",
                                valueLabel = "${subStyle.textSizeSp.roundToInt()} sp",
                                value = subStyle.textSizeSp.coerceIn(16f, 60f),
                                range = 16f..60f
                            ) { size ->
                                onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(textSizeSp = size.coerceIn(16f, 60f))) }
                            }

                            SideSlider(
                                title = "Scale",
                                valueLabel = String.format(Locale.US, "%.2fx", subStyle.scale),
                                value = subStyle.scale.coerceIn(0.5f, 2.5f),
                                range = 0.5f..2.5f
                            ) { sc ->
                                val snapped = (sc * 20f).roundToInt() / 20f
                                onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(scale = snapped.coerceIn(0.5f, 2.5f))) }
                            }

                            SideSlider(
                                title = "Position",
                                valueLabel = "${subStyle.bottomPaddingDp.roundToInt()} dp",
                                value = subStyle.bottomPaddingDp.coerceIn(0f, 300f),
                                range = 0f..300f
                            ) { pad ->
                                onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(bottomPaddingDp = pad.coerceIn(0f, 300f))) }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SideLabel("Text color")
                                Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)) {
                                    listOf(0xFFFFFFFFL, 0xFFE5E5EAL, 0xFFA1A1A6L, 0xFF1D1D1FL).forEach { argb ->
                                        val selected = subStyle.textColorArgb == argb
                                        Box(
                                            modifier = Modifier
                                                .size(GxTokens.Size.touchTargetAndroid)
                                                .clip(CircleShape)
                                                .clickable {
                                                    onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(textColorArgb = argb)) }
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(GxTokens.Size.iconStandard)
                                                    .clip(CircleShape)
                                                    .background(Color(argb))
                                                    .then(
                                                        if (selected) {
                                                            Modifier.border(GxTokens.Spacing.s2, GravitTextPrimary, CircleShape)
                                                        } else {
                                                            Modifier
                                                        }
                                                    )
                                            )
                                        }
                                    }
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)) {
                                SubtitleAlignment.entries.forEach { align ->
                                    SideChip(
                                        label = align.label,
                                        selected = subStyle.alignment == align,
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(alignment = align)) }
                                        }
                                    )
                                }
                            }

                            SideToggle("Soft shadow", subStyle.borderEnabled) { checked ->
                                onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(borderEnabled = checked)) }
                            }
                            SideToggle("Background box", subStyle.backgroundEnabled) { checked ->
                                onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(backgroundEnabled = checked)) }
                            }
                            SideToggle("Smooth fade-out", subStyle.fadeOut) { checked ->
                                onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(fadeOut = checked)) }
                            }
                        }

                        PlayerSideTab.QUEUE -> {
                            if (chapters.isNotEmpty()) {
                                SideLabel("Chapters (${chapters.size})")
                                val curPos = positionState.value
                                chapters.forEachIndexed { idx, ch ->
                                    val isCurrent = curPos >= ch.startMs && (idx == chapters.lastIndex || curPos < chapters[idx + 1].startMs)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .defaultMinSize(minHeight = Echo.spacing.minHitArea)
                                            .clip(EchoShapes.art)
                                            .background(if (isCurrent) Echo.colors.accentFill else Color.Transparent)
                                            .clickable {
                                                onSeekToMs(ch.startMs)
                                                onDismiss()
                                            }
                                            .testTag("side_panel_chapter_$idx")
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = formatTimeMs(ch.startMs),
                                            style = Echo.type.caption1.tabularFigures(),
                                            color = if (isCurrent) Echo.colors.accent else Echo.colors.textSecondary
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = ch.title,
                                            style = Echo.type.footnote.copy(fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal),
                                            color = if (isCurrent) Echo.colors.accent else Echo.colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    if (idx < chapters.lastIndex) {
                                        EchoDivider(leadingInset = 0.dp)
                                    }
                                }
                                SideDivider()
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SideLabel("Bookmarks (${bookmarks.size})")
                                SidePanelBookmarkChip(positionState = positionState, onAddBookmark = onAddBookmark)
                            }
                            if (bookmarks.isEmpty()) {
                                Text(
                                    text = "No bookmarks yet. Tap Mark to save the current position.",
                                    style = Echo.type.footnote,
                                    color = Echo.colors.textSecondary
                                )
                            } else {
                                bookmarks.forEachIndexed { idx, bm ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .defaultMinSize(minHeight = Echo.spacing.minHitArea)
                                            .clickable {
                                                onSeekToBookmark(bm)
                                                onDismiss()
                                            }
                                            .padding(horizontal = 4.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.Bookmark, contentDescription = null, tint = Echo.colors.accent, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(formatTimeMs(bm.positionMs), style = Echo.type.caption1.tabularFigures(), color = Echo.colors.textPrimary)
                                        Spacer(Modifier.width(8.dp))
                                        Text(bm.label, style = Echo.type.footnote, color = Echo.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Box(
                                            modifier = Modifier
                                                .size(Echo.spacing.minHitArea)
                                                .clip(CircleShape)
                                                .clickable { onDeleteBookmark(bm) },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                Icons.Default.Delete,
                                                contentDescription = "Delete bookmark",
                                                tint = Echo.colors.textSecondary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    if (idx < bookmarks.lastIndex) {
                                        EchoDivider(leadingInset = 0.dp)
                                    }
                                }
                            }

                            SideDivider()
                            SideLabel("Up next (${playlistTitles.size})")
                            if (playlistTitles.isEmpty()) {
                                Text("Single item playback", style = Echo.type.footnote, color = Echo.colors.textSecondary)
                            } else {
                                playlistTitles.forEachIndexed { idx, itemTitle ->
                                    val active = idx == currentIndex
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .defaultMinSize(minHeight = Echo.spacing.minHitArea)
                                            .clip(EchoShapes.art)
                                            .background(if (active) Echo.colors.accentFill else Color.Transparent)
                                            .clickable {
                                                onSelectPlaylistIndex(idx)
                                                onDismiss()
                                            }
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (active) {
                                            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Echo.colors.accent, modifier = Modifier.size(16.dp))
                                        } else {
                                            Text(
                                                text = "${idx + 1}",
                                                style = Echo.type.caption1.tabularFigures(),
                                                color = Echo.colors.textSecondary,
                                                modifier = Modifier.width(18.dp)
                                            )
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = itemTitle,
                                            style = Echo.type.footnote.copy(fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal),
                                            color = if (active) Echo.colors.accent else Echo.colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    if (idx < playlistTitles.lastIndex) {
                                        EchoDivider(leadingInset = 0.dp)
                                    }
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
private fun SideLabel(text: String) {
    Text(
        text = text,
        style = GxType.Footnote.copy(fontWeight = FontWeight.Medium),
        color = GravitTextSecondaryAccessible
    )
}

@Composable
private fun SideDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(vertical = 2.dp),
        thickness = 0.5.dp,
        color = Echo.colors.separator
    )
}

@Composable
private fun SideChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val accent = Echo.colors.accent
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = Echo.spacing.minHitArea)
            .clip(EchoShapes.pill)
            .background(if (selected) Echo.colors.accentFill else Color.Transparent)
            .gxDpadFocusable(EchoShapes.pill)
            .semantics {
                this.selected = selected
                role = Role.Button
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = Echo.type.footnote.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
            color = if (selected) accent else Echo.colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SideToggle(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
            .gxDpadFocusable(RoundedCornerShape(GxTokens.Radius.chip))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = GxTokens.Spacing.s4),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = GxType.Subhead, color = GravitTextPrimary, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(GxTokens.Spacing.s8))
        GravitMonochromeSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SideSlider(
    title: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = GxType.Footnote, color = GravitTextPrimary)
            Text(valueLabel, style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold), color = GravitTextSecondaryAccessible)
        }
        GravitSlider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range
        )
    }
}

@Composable
private fun SidePanelVideoDetailsText(
    videoResolution: String,
    durationState: State<Long>,
    decoderLabel: String
) {
    Text(
        text = "$videoResolution · ${formatTimeMs(durationState.value)} · $decoderLabel",
        style = GxType.Caption,
        color = GravitTextSecondaryAccessible
    )
}

@Composable
private fun SidePanelBookmarkChip(
    positionState: State<Long>,
    onAddBookmark: () -> Unit
) {
    SideChip(
        label = "Mark ${formatTimeMs(positionState.value)}",
        selected = true,
        onClick = onAddBookmark
    )
}
