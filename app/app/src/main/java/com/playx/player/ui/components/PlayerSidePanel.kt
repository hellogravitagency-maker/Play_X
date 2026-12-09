package com.playx.player.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.playx.player.player.GestureEngine
import com.playx.player.ui.theme.GravitElevated
import com.playx.player.ui.theme.GravitGlassOpaque
import com.playx.player.ui.theme.GravitIsDark
import com.playx.player.ui.theme.GravitMonoStyle
import com.playx.player.ui.theme.GravitPillFill
import com.playx.player.ui.theme.GravitPillText
import com.playx.player.ui.theme.GravitTextMuted
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondary
import com.playx.player.ui.theme.GravitTitanium
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class PlayerSideTab(val label: String, val icon: ImageVector) {
    CONTROLS("Play", Icons.Default.PlayArrow),
    AUDIO("Audio", Icons.Default.Equalizer),
    SUBTITLES("Subs", Icons.Default.ClosedCaption),
    PICTURE("More", Icons.Default.Tune),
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
    onSelectPlaylistIndex: (Int) -> Unit,
    onAddBookmark: () -> Unit,
    onSeekToBookmark: (VideoBookmark) -> Unit,
    onDeleteBookmark: (VideoBookmark) -> Unit
) {
    val reduceMotion = rememberReduceMotion()
    val visible = activeTab != null
    val isDark = GravitIsDark
    val _unusedToggleGestureFlag = onToggleGestureFlag

    BackHandler(enabled = visible) {
        onDismiss()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(if (reduceMotion) snap() else GravitMotion.uiSpring()),
            exit = fadeOut(if (reduceMotion) snap() else GravitMotion.uiSpring()),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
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
                .padding(end = 12.dp, top = 12.dp, bottom = 12.dp)
        ) {
            val currentTab = activeTab ?: PlayerSideTab.CONTROLS
            val panelShape = RoundedCornerShape(22.dp)
            val panelFill = if (isDark) Color(0xF5141417) else GravitGlassOpaque

            Column(
                modifier = Modifier
                    .widthIn(min = 296.dp, max = 358.dp)
                    .heightIn(max = 520.dp)
                    .clip(panelShape)
                    .background(panelFill)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                // Header: Options label + Theme Toggle + Close
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Options",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = GravitTextPrimary
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(GravitElevated)
                                .clickable(onClick = onToggleTheme),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isDark) Icons.Default.LightMode else Icons.Default.DarkMode,
                                contentDescription = if (isDark) "Switch to White Theme" else "Switch to Black Theme",
                                tint = GravitTextPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(GravitElevated)
                                .clickable(onClick = onDismiss),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                tint = GravitTextPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // 5-Tab Segmented Row (Play · Audio · Subs · More · Queue)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CircleShape)
                        .background(GravitElevated)
                        .padding(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    PlayerSideTab.entries.forEach { entry ->
                        val selected = currentTab == entry
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(29.dp)
                                .clip(CircleShape)
                                .background(
                                    if (selected) SolidColor(GravitPillFill)
                                    else SolidColor(Color.Transparent)
                                )
                                .clickable { onSelectTab(entry) }
                                .padding(horizontal = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = entry.icon,
                                contentDescription = null,
                                tint = if (selected) GravitPillText else GravitTextSecondary,
                                modifier = Modifier.size(11.dp)
                            )
                            Spacer(Modifier.width(2.5.dp))
                            Text(
                                text = entry.label,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) GravitPillText else GravitTextSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                SideDivider()

                // Scrollable Inspector Body
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (currentTab) {
                        PlayerSideTab.CONTROLS -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SideLabel("Playback Speed")
                                Text(
                                    text = String.format(Locale.US, "%.2fx", playbackSpeed),
                                    style = GravitMonoStyle,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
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
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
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
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f).forEach { spd ->
                                    SideChip(
                                        label = "${spd}x",
                                        selected = abs(playbackSpeed - spd) < 0.02f
                                    ) { onChangeSpeed(spd) }
                                }
                            }

                            SideDivider()
                            SideLabel("Decoder")
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                DecoderMode.entries.forEach { mode ->
                                    SideChip(
                                        label = mode.label,
                                        selected = decoderMode == mode,
                                        modifier = Modifier.weight(1f),
                                        onClick = { onSelectDecoder(mode) }
                                    )
                                }
                            }

                            SideLabel("Repeat")
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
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
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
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
                            SideToggle("Finish Video Before Sleep", settings.sleepFinishCurrentVideo) { c ->
                                onUpdateSettings { it.copy(sleepFinishCurrentVideo = c) }
                            }

                            SideDivider()
                            SideSlider(
                                title = "Double-Tap Jump",
                                valueLabel = "${settings.doubleTapSeekSeconds} s",
                                value = settings.doubleTapSeekSeconds.toFloat(),
                                range = 1f..60f
                            ) { v ->
                                onUpdateSettings { it.copy(doubleTapSeekSeconds = v.roundToInt().coerceIn(1, 60)) }
                            }
                            SideSlider(
                                title = "Hold-for-Fast Speed",
                                valueLabel = String.format(Locale.US, "%.2fx", settings.longPressFastSpeed),
                                value = settings.longPressFastSpeed.coerceIn(1.25f, 4.0f),
                                range = 1.25f..4.0f
                            ) { v ->
                                val snapped = (v * 4f).roundToInt() / 4f
                                onUpdateSettings { it.copy(longPressFastSpeed = snapped.coerceIn(1.25f, 4.0f)) }
                            }
                            val autoStep = SettingsRepository.stepForAutoHideMs(settings.autoHideDelayMs)
                            SideSlider(
                                title = "HUD Auto-Hide",
                                valueLabel = String.format(Locale.US, "%.1f s", settings.autoHideDelayMs / 1000.0),
                                value = autoStep.toFloat(),
                                range = 0f..23f
                            ) { v ->
                                val ms = SettingsRepository.autoHideMsForStep(v.roundToInt())
                                onUpdateSettings { it.copy(autoHideDelayMs = ms) }
                            }

                            SideDivider()
                            SideToggle("Resume Playback Position", settings.resumeEnabled) { c ->
                                onUpdateSettings { it.copy(resumeEnabled = c) }
                            }
                            SideToggle("Show Remaining Time", settings.showRemainingTime) { c ->
                                onUpdateSettings { it.copy(showRemainingTime = c) }
                            }
                            SideToggle("Shuffle Playlist", settings.shuffleEnabled) { c ->
                                onUpdateSettings { it.copy(shuffleEnabled = c) }
                            }
                            SideToggle("Background Play", backgroundPlayEnabled, onToggleBackgroundPlay)
                            SideToggle(
                                "Lock Rotation with Touch",
                                (settings.lockTarget and LockTarget.ROTATION) != 0
                            ) { checked ->
                                onUpdateSettings {
                                    val nextTarget = if (checked) it.lockTarget or LockTarget.ROTATION else it.lockTarget and LockTarget.ROTATION.inv()
                                    it.copy(lockTarget = nextTarget or LockTarget.TOUCH)
                                }
                            }
                        }

                        PlayerSideTab.AUDIO -> {
                            SideToggle("Mute", muted, onToggleMute)
                            SideSlider(
                                title = "Volume & Boost",
                                valueLabel = if (eqState.softwareBoostPercent > 100) "${eqState.softwareBoostPercent}% Boost" else "${eqState.softwareBoostPercent}%",
                                value = eqState.softwareBoostPercent.toFloat(),
                                range = 0f..200f
                            ) { onSoftwareBoostChange(it.roundToInt()) }

                            SideDivider()
                            SideToggle("5-Band Equalizer", eqState.enabled, onToggleEq)

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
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
                                    .height(74.dp)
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
                                title = "Bass Boost",
                                valueLabel = "${(eqState.bassBoostStrength / 10f).roundToInt()}%",
                                value = eqState.bassBoostStrength.toFloat(),
                                range = 0f..1000f
                            ) { onBassBoostChange(it.roundToInt()) }

                            SideSlider(
                                title = "Spatial Virtualizer",
                                valueLabel = "${(eqState.virtualizerStrength / 10f).roundToInt()}%",
                                value = eqState.virtualizerStrength.toFloat(),
                                range = 0f..1000f
                            ) { onVirtualizerChange(it.roundToInt()) }

                            SideLabel("Stereo Routing")
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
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
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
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
                                SideLabel("Audio Track")
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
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
                                    text = externalAudioName ?: "External Audio",
                                    fontSize = 12.5.sp,
                                    color = GravitTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    if (externalAudioName != null) {
                                        SideChip(label = "Clear", selected = false, onClick = onClearExternalAudio)
                                    }
                                    SideChip(label = "Browse", selected = false, onClick = onPickExternalAudio)
                                }
                            }
                        }

                        PlayerSideTab.SUBTITLES -> {
                            val subStyle = settings.subtitleStyle
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                SideChip(
                                    label = "Load File",
                                    selected = true,
                                    modifier = Modifier.weight(1f),
                                    onClick = onPickSubtitleFile
                                )
                                if (hasLoadedSubtitle || embeddedSubTracks.isNotEmpty()) {
                                    SideChip(
                                        label = "Show/Hide",
                                        selected = false,
                                        modifier = Modifier.weight(1f),
                                        onClick = onToggleSubtitleVisible
                                    )
                                }
                            }

                            if (embeddedSubTracks.isNotEmpty()) {
                                SideLabel("Embedded Tracks")
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    embeddedSubTracks.forEach { track ->
                                        SideChip(label = track.label, selected = track.selected) {
                                            onSelectEmbeddedSubTrack(track)
                                        }
                                    }
                                }
                            }

                            if (hasLoadedSubtitle) {
                                SideLabel("Cue Navigation")
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    SideChip(label = "Prev Line", selected = false, modifier = Modifier.weight(1f)) {
                                        onJumpSubtitleCue(-1)
                                    }
                                    SideChip(label = "Next Line", selected = false, modifier = Modifier.weight(1f)) {
                                        onJumpSubtitleCue(1)
                                    }
                                }
                            }

                            SideLabel("Sync (${String.format(Locale.US, "%+.1fs", syncOffsetMs / 1000f)})")
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(-500L to "-0.5s", -100L to "-0.1s", 0L to "Reset", 100L to "+0.1s", 500L to "+0.5s").forEach { (delta, lbl) ->
                                    SideChip(
                                        label = lbl,
                                        selected = delta == 0L && syncOffsetMs == 0L,
                                        modifier = Modifier.weight(1f),
                                        onClick = { onSyncOffsetChange(if (delta == 0L) 0L else syncOffsetMs + delta) }
                                    )
                                }
                            }

                            SideLabel("Speed (${String.format(Locale.US, "%.1f%%", subtitleSpeed * 100f)})")
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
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
                                SideLabel("Transcript (${subtitleCues.size} cues)")
                                val startWindow = if (activeCueIndex >= 0) (activeCueIndex - 4).coerceAtLeast(0) else 0
                                val visibleCues = subtitleCues.drop(startWindow).take(30)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 148.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(GravitTitanium)
                                        .verticalScroll(rememberScrollState())
                                        .padding(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    visibleCues.forEach { cue ->
                                        val isActive = cue.index == activeCueIndex
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (isActive) GravitPillFill else Color.Transparent)
                                                .clickable { onSeekToMs(cue.startMs) }
                                                .padding(horizontal = 8.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = formatTimeMs(cue.startMs),
                                                style = GravitMonoStyle,
                                                fontSize = 11.sp,
                                                color = if (isActive) GravitPillText else GravitTextMuted,
                                                modifier = Modifier.width(46.dp)
                                            )
                                            Text(
                                                text = cue.text.replace("\n", " "),
                                                fontSize = 11.5.sp,
                                                color = if (isActive) GravitPillText else GravitTextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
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
                                SideLabel("Text Color")
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(0xFFFFFFFFL, 0xFFE5E5EAL, 0xFFA1A1A6L, 0xFF1D1D1FL).forEach { argb ->
                                        val selected = subStyle.textColorArgb == argb
                                        Box(
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .background(Color(argb))
                                                .then(
                                                    if (selected) {
                                                        Modifier.border(2.2.dp, GravitTextPrimary, CircleShape)
                                                    } else {
                                                        Modifier
                                                    }
                                                )
                                                .clickable {
                                                    onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(textColorArgb = argb)) }
                                                }
                                        )
                                    }
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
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

                            SideToggle("Soft Shadow", subStyle.borderEnabled) { checked ->
                                onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(borderEnabled = checked)) }
                            }
                            SideToggle("Background Box", subStyle.backgroundEnabled) { checked ->
                                onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(backgroundEnabled = checked)) }
                            }
                            SideToggle("Smooth Fade-Out", subStyle.fadeOut) { checked ->
                                onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(fadeOut = checked)) }
                            }
                        }

                        PlayerSideTab.PICTURE -> {
                            SideLabel("Frame & Capture")
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                SideChip(label = "-1f", selected = false, modifier = Modifier.weight(1f)) { onStepFrame(-1) }
                                SideChip(label = "+1f", selected = false, modifier = Modifier.weight(1f)) { onStepFrame(1) }
                                SideChip(label = "Snap", selected = false, modifier = Modifier.weight(1f)) { onCaptureSnapshot() }
                                SideChip(label = "PiP", selected = false, modifier = Modifier.weight(1f)) {
                                    onDismiss()
                                    onEnterPip()
                                }
                            }

                            SideLabel("A-B Loop")
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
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

                            SideDivider()
                            SideLabel("Aspect & Zoom")
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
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
                                SideChip(label = "Reset Zoom (100%)", selected = false, modifier = Modifier.fillMaxWidth()) {
                                    onResetZoom()
                                }
                            }

                            SideLabel("Transform")
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                SideChip(
                                    label = if (videoRotationDeg != 0) "${videoRotationDeg}°" else "Rotate",
                                    selected = videoRotationDeg != 0,
                                    modifier = Modifier.weight(1f),
                                    onClick = onRotateVideo
                                )
                                SideChip(
                                    label = "Mirror",
                                    selected = mirrorHorizontal,
                                    modifier = Modifier.weight(1f),
                                    onClick = onToggleMirror
                                )
                                SideChip(
                                    label = "Flip V",
                                    selected = flipVertical,
                                    modifier = Modifier.weight(1f),
                                    onClick = onToggleFlipVertical
                                )
                            }

                            SideDivider()
                            SideToggle("Auto-Rotate", settings.autoRotateToVideo) { c ->
                                onUpdateSettings { it.copy(autoRotateToVideo = c) }
                            }
                            SideToggle("Ambient Edge Lighting", settings.ambientGlowEnabled) { c ->
                                onUpdateSettings { it.copy(ambientGlowEnabled = c) }
                            }
                            SideToggle("Night Eye-Comfort Filter", settings.nightModeEnabled) { c ->
                                onUpdateSettings { it.copy(nightModeEnabled = c) }
                            }
                            if (settings.nightModeEnabled) {
                                SideSlider(
                                    title = "Filter Warmth",
                                    valueLabel = "${(settings.nightModeStrength * 100).roundToInt()}%",
                                    value = settings.nightModeStrength.coerceIn(0.05f, 0.65f),
                                    range = 0.05f..0.65f
                                ) { v ->
                                    onUpdateSettings { it.copy(nightModeStrength = v.coerceIn(0.05f, 0.65f)) }
                                }
                            }
                            SideToggle("Audio Only", videoTrackOff, onToggleVideoTrackOff)

                            SideDivider()
                            SideLabel("Media Properties")
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(GravitTitanium)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = GravitTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                SidePanelVideoDetailsText(
                                    videoResolution = videoResolution,
                                    durationState = durationState,
                                    decoderLabel = decoderMode.label
                                )
                                Text(
                                    "${audioTracks.size} audio · ${embeddedSubTracks.size} embedded sub(s)",
                                    style = GravitMonoStyle,
                                    fontSize = 10.5.sp,
                                    color = GravitTextMuted
                                )
                            }
                        }

                        PlayerSideTab.QUEUE -> {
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
                                    text = "No bookmarks yet. Tap + Mark to save a timestamp.",
                                    fontSize = 11.5.sp,
                                    color = GravitTextMuted
                                )
                            } else {
                                bookmarks.forEach { bm ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(GravitTitanium)
                                            .clickable {
                                                onSeekToBookmark(bm)
                                                onDismiss()
                                            }
                                            .padding(horizontal = 9.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.Bookmark, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(13.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(formatTimeMs(bm.positionMs), style = GravitMonoStyle, fontSize = 11.sp, color = GravitTextPrimary)
                                        Spacer(Modifier.width(6.dp))
                                        Text(bm.label, fontSize = 11.5.sp, color = GravitTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Icon(
                                            Icons.Default.Delete,
                                            contentDescription = "Delete",
                                            tint = GravitTextMuted,
                                            modifier = Modifier
                                                .size(15.dp)
                                                .clickable { onDeleteBookmark(bm) }
                                        )
                                    }
                                }
                            }

                            SideDivider()
                            SideLabel("Playlist Queue (${playlistTitles.size})")
                            if (playlistTitles.isEmpty()) {
                                Text("Single item playback", fontSize = 11.5.sp, color = GravitTextMuted)
                            } else {
                                playlistTitles.forEachIndexed { idx, itemTitle ->
                                    val active = idx == currentIndex
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(if (active) GravitPillFill else GravitTitanium)
                                            .clickable {
                                                onSelectPlaylistIndex(idx)
                                                onDismiss()
                                            }
                                            .padding(horizontal = 9.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (active) {
                                            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = GravitPillText, modifier = Modifier.size(13.dp))
                                        } else {
                                            Text(
                                                "${idx + 1}",
                                                style = GravitMonoStyle,
                                                fontSize = 11.sp,
                                                color = GravitTextMuted,
                                                modifier = Modifier.width(16.dp)
                                            )
                                        }
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = itemTitle,
                                            fontSize = 12.sp,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (active) GravitPillText else GravitTextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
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
}

@Composable
private fun SideLabel(text: String) {
    Text(
        text = text,
        fontSize = 11.5.sp,
        fontWeight = FontWeight.Medium,
        color = GravitTextSecondary
    )
}

@Composable
private fun SideDivider() {
    Spacer(Modifier.height(2.dp))
}

@Composable
private fun SideChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(29.dp)
            .clip(CircleShape)
            .background(if (selected) GravitPillFill else GravitElevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) GravitPillText else GravitTextPrimary,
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
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 12.5.sp, color = GravitTextPrimary, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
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
            Text(title, fontSize = 12.sp, color = GravitTextPrimary)
            Text(valueLabel, style = GravitMonoStyle, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = GravitTextSecondary)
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
        "$videoResolution · ${formatTimeMs(durationState.value)} · $decoderLabel",
        style = GravitMonoStyle,
        fontSize = 10.5.sp,
        color = GravitTextSecondary
    )
}

@Composable
private fun SidePanelBookmarkChip(
    positionState: State<Long>,
    onAddBookmark: () -> Unit
) {
    SideChip(
        label = "+ Mark ${formatTimeMs(positionState.value)}",
        selected = true,
        onClick = onAddBookmark
    )
}
