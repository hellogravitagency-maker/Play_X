package com.playx.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.playx.player.data.BridgeUpdateInfo
import com.playx.player.data.SettingsRepository
import com.playx.player.data.UpdateBridge
import kotlinx.coroutines.launch
import com.playx.player.model.AppThemeMode
import com.playx.player.model.DecoderMode
import com.playx.player.model.GestureFlags
import com.playx.player.model.LibraryViewMode
import com.playx.player.model.LockTarget
import com.playx.player.model.LoopMode
import com.playx.player.model.PlayerSettings
import com.playx.player.model.ReverbPreset
import com.playx.player.model.StereoMode
import com.playx.player.model.StorageVolumeSummary
import com.playx.player.model.SubtitleAlignment
import com.playx.player.ui.components.GravitBentoCard
import com.playx.player.ui.components.GravitGlassSurface
import com.playx.player.ui.components.GravitMonochromeSwitch
import com.playx.player.ui.components.GravitMotion
import com.playx.player.ui.components.GravitTwoToneTitle
import com.playx.player.ui.components.gravitPressScale
import com.playx.player.ui.theme.GravitBorder
import com.playx.player.ui.theme.GravitBorderSubtle
import com.playx.player.ui.theme.GravitElevated
import com.playx.player.ui.theme.GravitElevatedHigh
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
import kotlin.math.roundToInt

private enum class SettingsSection(val label: String) {
    PLAYBACK("Playback"),
    AUDIO_SUBS("Audio & Subs"),
    GESTURES("Gestures"),
    APPEARANCE("Display & Files"),
    ABOUT("System")
}

@Composable
fun SettingsScreen(
    settings: PlayerSettings,
    volumes: List<StorageVolumeSummary>,
    totalVideos: Int,
    onBack: () -> Unit,
    onRefreshLibrary: () -> Unit,
    onClearRecentStreams: () -> Unit,
    onToggleGestureFlag: (Int) -> Unit,
    onUpdateSettings: ((PlayerSettings) -> PlayerSettings) -> Unit
) {
    var activeSection by remember { mutableStateOf(SettingsSection.PLAYBACK) }
    var uaInput by remember(settings.httpUserAgent) { mutableStateOf(settings.httpUserAgent) }

    val show = { sec: SettingsSection -> activeSection == sec }

    Scaffold(containerColor = GravitVoid) { _ ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(bottom = 44.dp)
        ) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GravitGlassSurface(
                            shape = CircleShape,
                            fillColor = GravitTitanium,
                            modifier = Modifier.gravitPressScale(pressedScale = 0.95f, enableHaptic = true, onClick = onBack)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back to Library",
                                    tint = GravitTextPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Library", color = GravitTextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        Text(
                            text = "Settings",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = GravitTextPrimary
                        )

                        val isDark = GravitIsDark
                        GravitGlassSurface(
                            shape = CircleShape,
                            fillColor = GravitTitanium,
                            borderColor = GravitBorderSubtle,
                            modifier = Modifier.gravitPressScale(pressedScale = 0.95f, enableHaptic = true) {
                                val next = if (isDark) AppThemeMode.WHITE else AppThemeMode.DARK
                                onUpdateSettings { it.copy(themeMode = next) }
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (isDark) Icons.Default.LightMode else Icons.Default.DarkMode,
                                    contentDescription = "Switch Theme",
                                    tint = GravitTextPrimary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = if (isDark) "White" else "Dark",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = GravitTextPrimary
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SettingsSection.entries.forEach { sec ->
                            val selected = activeSection == sec
                            Row(
                                modifier = Modifier
                                    .height(34.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) GravitPillFill else GravitTitanium)
                                    .gravitPressScale(pressedScale = 0.96f, enableHaptic = true) { activeSection = sec }
                                    .padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = sec.label,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) GravitPillText else GravitTextSecondary
                                )
                            }
                        }
                    }
                }
            }

            // 1. PLAYBACK
            if (show(SettingsSection.PLAYBACK)) {
                item {
                    SettingsSectionBlock("01 · PLAYBACK", "Transport, loop, and auto-hide") {
                        SettingsSliderRow(
                            title = "Double-Tap Seek Step",
                            valueLabel = "${settings.doubleTapSeekSeconds} s",
                            value = settings.doubleTapSeekSeconds.toFloat(),
                            range = 5f..60f,
                            steps = 10
                        ) { v ->
                            onUpdateSettings { it.copy(doubleTapSeekSeconds = v.roundToInt()) }
                        }
                        SettingsDivider()
                        SettingsSliderRow(
                            title = "Hold-for-Fast Speed",
                            valueLabel = String.format("%.2fx", settings.longPressFastSpeed),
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
                            title = "HUD Auto-Hide Delay",
                            valueLabel = String.format("%.1f s", settings.autoHideDelayMs / 1000.0),
                            value = autoHideStep.toFloat(),
                            range = 0f..23f,
                            steps = 22
                        ) { v ->
                            val ms = SettingsRepository.autoHideMsForStep(v.roundToInt())
                            onUpdateSettings { it.copy(autoHideDelayMs = ms) }
                        }
                        SettingsDivider()
                        Text("Loop Mode", fontSize = 13.5.sp, color = GravitTextSecondary, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp))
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
                        Spacer(Modifier.height(6.dp))
                        SettingsToggleRow("Shuffle Playlist", settings.shuffleEnabled) { c ->
                            onUpdateSettings { it.copy(shuffleEnabled = c) }
                        }
                        SettingsDivider()
                        SettingsToggleRow("Show Remaining Time (-mm:ss)", settings.showRemainingTime) { c ->
                            onUpdateSettings { it.copy(showRemainingTime = c) }
                        }
                        SettingsDivider()
                        SettingsToggleRow("Sleep Timer: Finish Current Video", settings.sleepFinishCurrentVideo) { c ->
                            onUpdateSettings { it.copy(sleepFinishCurrentVideo = c) }
                        }
                        SettingsDivider()
                        SettingsToggleRow("Smart Auto-Rotate (Match Video)", settings.autoRotateToVideo) { c ->
                            onUpdateSettings { it.copy(autoRotateToVideo = c) }
                        }
                        SettingsDivider()
                        SettingsToggleRow(
                            "Lock Screen Rotation with Touch Lock",
                            (settings.lockTarget and LockTarget.ROTATION) != 0
                        ) { checked ->
                            onUpdateSettings {
                                val nextTarget = if (checked) it.lockTarget or LockTarget.ROTATION else it.lockTarget and LockTarget.ROTATION.inv()
                                it.copy(lockTarget = nextTarget or LockTarget.TOUCH)
                            }
                        }
                    }

                    SettingsSectionBlock("02 · DECODER & NETWORK", "Media3 hardware acceleration & HTTP headers") {
                        DecoderMode.entries.forEachIndexed { idx, mode ->
                            val selected = settings.defaultDecoderMode == mode
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) GravitElevated else Color.Transparent)
                                    .clickable { onUpdateSettings { it.copy(defaultDecoderMode = mode) } }
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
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
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = uaInput,
                            onValueChange = {
                                uaInput = it
                                onUpdateSettings { cur -> cur.copy(httpUserAgent = it.ifBlank { "GXPlayer/2.0 (Android)" }) }
                            },
                            label = { Text("HTTP User-Agent", fontSize = 12.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = GravitTextPrimary,
                                unfocusedBorderColor = GravitBorderSubtle,
                                focusedTextColor = GravitTextPrimary,
                                unfocusedTextColor = GravitTextPrimary
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    SettingsSectionBlock("03 · GX JAM PRIVACY", "End-to-end encrypted Watch Together networking") {
                        SettingsToggleRow("Hide my IP (relay only)", settings.jamRelayOnly) { checked ->
                            onUpdateSettings { it.copy(jamRelayOnly = checked) }
                        }
                        Text(
                            text = "Forces WebRTC ICE through TURN/relay servers so peers never see your direct IP address.",
                            fontSize = 12.sp,
                            color = GravitTextSecondary,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                        SettingsToggleRow("Mode B: Host-Stream (Experimental)", settings.jamHostStreamEnabled) { checked ->
                            onUpdateSettings { it.copy(jamHostStreamEnabled = checked) }
                        }
                        Text(
                            text = "Allows encrypted peer-to-peer chunk streaming from the host when a guest does not have a local video copy.",
                            fontSize = 12.sp,
                            color = GravitTextSecondary,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                }
            }

            // 2. AUDIO & SUBTITLES
            if (show(SettingsSection.AUDIO_SUBS)) {
                item {
                    SettingsSectionBlock("01 · AUDIO", "Equalizer, spatial DSP, and boost") {
                        SettingsToggleRow("Software Volume Boost (up to 200%)", settings.audioBoostEnabled) { c ->
                            onUpdateSettings { it.copy(audioBoostEnabled = c) }
                        }
                        SettingsDivider()
                        SettingsToggleRow("Equalizer Active", settings.eqEnabled) { c ->
                            onUpdateSettings { it.copy(eqEnabled = c) }
                        }
                        SettingsDivider()
                        Text("Stereo Routing", fontSize = 13.5.sp, color = GravitTextSecondary, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp))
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
                        Spacer(Modifier.height(10.dp))
                        Text("Default Reverb Room", fontSize = 13.5.sp, color = GravitTextSecondary, modifier = Modifier.padding(bottom = 8.dp))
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

            // SUBTITLES (paired inside Audio & Subs)
            if (show(SettingsSection.AUDIO_SUBS)) {
                item {
                    val sub = settings.subtitleStyle
                    SettingsSectionBlock("02 · SUBTITLES", "Default caption typography and plate") {
                        SettingsSliderRow(
                            title = "Default Text Size",
                            valueLabel = "${sub.textSizeSp.roundToInt()} sp",
                            value = sub.textSizeSp.coerceIn(16f, 60f),
                            range = 16f..60f
                        ) { v ->
                            onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(textSizeSp = v.coerceIn(16f, 60f))) }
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
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Caption Ink", fontSize = 14.sp, color = GravitTextPrimary)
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
                            modifier = Modifier.padding(vertical = 8.dp),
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
                        SettingsToggleRow("Frosted Subtitle Plate", sub.backgroundEnabled) { c ->
                            onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(backgroundEnabled = c)) }
                        }
                        SettingsDivider()
                        SettingsToggleRow("Drop Shadow Outline", sub.borderEnabled) { c ->
                            onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(borderEnabled = c)) }
                        }
                        SettingsDivider()
                        SettingsToggleRow("Smooth Cue Fade-Out", sub.fadeOut) { c ->
                            onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(fadeOut = c)) }
                        }
                    }
                }
            }

            // 3. GESTURES (Grouped cleanly)
            if (show(SettingsSection.GESTURES)) {
                item {
                    val navGestures = listOf(
                        GestureFlags.SEEK to "Horizontal Scrub Seek (10 s/cm)",
                        GestureFlags.BRIGHTNESS to "Left-Half Brightness (Gamma 1.8)",
                        GestureFlags.VOLUME to "Right-Half Volume (+200% Boost)",
                        GestureFlags.DOUBLE_TAP_FF_RW to "Double-Tap Left/Right Seek",
                        GestureFlags.DOUBLE_TAP_PLAY_PAUSE to "Double-Tap Center Play/Pause"
                    )
                    val zoomSpeedGestures = listOf(
                        GestureFlags.LONG_PRESS_FAST_SPEED to "Hold Screen for 2.0x + Slide Steps",
                        GestureFlags.PLAYBACK_SPEED to "Two-Finger Vertical Speed",
                        GestureFlags.ZOOM_PAN to "Pinch Zoom & Rubber-Band Pan",
                        GestureFlags.DOUBLE_TAP_ZOOM to "Double-Tap 2.0x Zoom (Overrides Zones)"
                    )
                    val subGestures = listOf(
                        GestureFlags.SUBTITLE_SCROLL to "Swipe Subtitles for Prev/Next Cue",
                        GestureFlags.SUBTITLE_ZOOM to "Pinch Subtitles to Resize (16–60 sp)",
                        GestureFlags.SUBTITLE_UP_DOWN to "Press & Drag Subtitle Position"
                    )

                    SettingsSectionBlock("01 · NAVIGATION & TOUCH", "Scrubbing, brightness, volume & taps") {
                        navGestures.forEachIndexed { idx, (flag, label) ->
                            SettingsToggleRow(label, (settings.gestureFlags and flag) != 0) {
                                onToggleGestureFlag(flag)
                            }
                            if (idx < navGestures.lastIndex) SettingsDivider()
                        }
                    }
                    SettingsSectionBlock("02 · SPEED & ZOOM", "Hold boost, two-finger speed & pinch") {
                        zoomSpeedGestures.forEachIndexed { idx, (flag, label) ->
                            SettingsToggleRow(label, (settings.gestureFlags and flag) != 0) {
                                onToggleGestureFlag(flag)
                            }
                            if (idx < zoomSpeedGestures.lastIndex) SettingsDivider()
                        }
                    }
                    SettingsSectionBlock("03 · SUBTITLE GESTURES", "Cue jumping, pinch resize & drag") {
                        subGestures.forEachIndexed { idx, (flag, label) ->
                            SettingsToggleRow(label, (settings.gestureFlags and flag) != 0) {
                                onToggleGestureFlag(flag)
                            }
                            if (idx < subGestures.lastIndex) SettingsDivider()
                        }
                        Spacer(Modifier.height(10.dp))
                        SettingsOptionChip(
                            label = "Restore Default Gesture Bitmask",
                            selected = settings.gestureFlags == GestureFlags.DEFAULT,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            onUpdateSettings { it.copy(gestureFlags = GestureFlags.DEFAULT) }
                        }
                    }
                }
            }

            // 4. DISPLAY & FILES (Appearance + Storage)
            if (show(SettingsSection.APPEARANCE)) {
                item {
                    SettingsSectionBlock("01 · APPEARANCE & MOTION", "White / Dark monochrome theme and motion") {
                        Text("Theme Appearance", fontSize = 13.5.sp, color = GravitTextSecondary, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp))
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
                        Spacer(Modifier.height(10.dp))
                        SettingsDivider()
                        Text("Library Layout", fontSize = 13.5.sp, color = GravitTextSecondary, modifier = Modifier.padding(top = 10.dp, bottom = 8.dp))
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
                        Spacer(Modifier.height(10.dp))
                        SettingsDivider()
                        SettingsToggleRow("Ambient Edge Lighting", settings.ambientGlowEnabled) { c ->
                            onUpdateSettings { it.copy(ambientGlowEnabled = c) }
                        }
                        SettingsDivider()
                        SettingsToggleRow("Reduce Motion (Instant Transitions)", settings.reduceMotion) { c ->
                            onUpdateSettings { it.copy(reduceMotion = c) }
                        }
                        SettingsDivider()
                        SettingsToggleRow("Night Mode (Warm Eye-Comfort Filter)", settings.nightModeEnabled) { c ->
                            onUpdateSettings { it.copy(nightModeEnabled = c) }
                        }
                        if (settings.nightModeEnabled) {
                            SettingsSliderRow(
                                title = "Night Filter Warmth",
                                valueLabel = "${(settings.nightModeStrength * 100).roundToInt()}%",
                                value = settings.nightModeStrength,
                                range = 0.08f..0.60f
                            ) { v ->
                                onUpdateSettings { it.copy(nightModeStrength = v) }
                            }
                        }
                    }

                    SettingsSectionBlock("02 · STORAGE & INDEXING", "$totalVideos videos indexed across ${volumes.size} location(s)") {
                        SettingsToggleRow("Folders First in Explorer", settings.foldersFirst) { c ->
                            onUpdateSettings { it.copy(foldersFirst = c) }
                        }
                        SettingsDivider()
                        SettingsToggleRow("Show Hidden Media & Dot-Folders", settings.showHiddenFiles) { c ->
                            onUpdateSettings { it.copy(showHiddenFiles = c) }
                        }
                        SettingsDivider()
                        volumes.forEach { vol ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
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
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Recent Stream URLs", fontSize = 14.sp, color = GravitTextPrimary)
                                Text("${settings.recentStreams.size} saved streams", fontSize = 12.sp, color = GravitTextSecondary)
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
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(40.dp)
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
            }

            // 5. SYSTEM (About + Mobile Update Bridge with non-overlapping aligned columns)
            if (show(SettingsSection.ABOUT)) {
                item {
                    val context = LocalContext.current
                    val scope = rememberCoroutineScope()
                    val (installedCode, installedName) = remember { UpdateBridge.currentAppVersion(context) }
                    var bridgeUrl by remember { mutableStateOf(UpdateBridge.savedBridgeUrl(context)) }
                    var bridgeBusy by remember { mutableStateOf(false) }
                    var downloadProgress by remember { mutableFloatStateOf(0f) }
                    var bridgeStatus by remember { mutableStateOf<String?>(null) }
                    var availableUpdate by remember { mutableStateOf<BridgeUpdateInfo?>(null) }

                    SettingsSectionBlock("01 · ABOUT GX PLAYER", "GRAVIT × Apple × MX Player Edition") {
                        val rows = listOf(
                            "Version" to "v$installedName (Build $installedCode)",
                            "Visual System" to "GRAVIT Monochrome White & Dark",
                            "Media Engine" to "AndroidX Media3 ExoPlayer 1.5",
                            "Gesture Physics" to "MX 3.6.1 Bitmask 0x33F9",
                            "Audio DSP" to "5-Band EQ + Bass + Virtualizer + Reverb + 200% Gain",
                            "Subtitles" to "SRT, VTT, ASS/SSA, SUB, SMI, MPL2, TMPlayer"
                        )
                        rows.forEachIndexed { idx, (k, v) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    k,
                                    fontSize = 13.sp,
                                    color = GravitTextSecondary,
                                    modifier = Modifier.width(104.dp)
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

                    SettingsSectionBlock("02 · MOBILE UPDATE BRIDGE", "Pull signed GX Player APK updates directly from your PC") {
                        OutlinedTextField(
                            value = bridgeUrl,
                            onValueChange = {
                                bridgeUrl = it
                                availableUpdate = null
                                UpdateBridge.saveBridgeUrl(context, it)
                            },
                            label = { Text("Bridge URL (LAN or USB reverse)", fontSize = 12.sp) },
                            placeholder = { Text("http://192.168.1.x:8765", fontSize = 13.sp) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = GravitTextPrimary,
                                unfocusedBorderColor = GravitBorder,
                                focusedTextColor = GravitTextPrimary,
                                unfocusedTextColor = GravitTextPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp)
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SettingsOptionChip(
                                label = "Find PC on Wi-Fi",
                                selected = false,
                                modifier = Modifier.weight(1f)
                            ) {
                                if (!bridgeBusy) {
                                    bridgeBusy = true
                                    bridgeStatus = "Scanning Wi-Fi for PC bridge..."
                                    scope.launch {
                                        val found = UpdateBridge.discoverBridgeOnLan(8765)
                                        if (found != null) {
                                            bridgeUrl = found
                                            availableUpdate = null
                                            UpdateBridge.saveBridgeUrl(context, found)
                                            bridgeStatus = "Found PC bridge at $found"
                                        } else {
                                            bridgeStatus = "No PC bridge found on Wi-Fi. Run send-update.ps1 on PC."
                                        }
                                        bridgeBusy = false
                                    }
                                }
                            }
                            SettingsOptionChip(
                                label = "USB (127.0.0.1)",
                                selected = bridgeUrl.contains("127.0.0.1"),
                                modifier = Modifier.weight(1f)
                            ) {
                                bridgeUrl = "http://127.0.0.1:8765"
                                availableUpdate = null
                                UpdateBridge.saveBridgeUrl(context, bridgeUrl)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(GravitTitanium)
                                    .border(0.75.dp, GravitBorder, RoundedCornerShape(12.dp))
                                    .clickable(enabled = !bridgeBusy) {
                                        bridgeBusy = true
                                        bridgeStatus = "Checking bridge..."
                                        UpdateBridge.saveBridgeUrl(context, bridgeUrl)
                                        scope.launch {
                                            runCatching { UpdateBridge.checkForUpdateWithAutoDiscovery(context, bridgeUrl) }
                                                .onSuccess { (resolvedUrl, info) ->
                                                    if (resolvedUrl != bridgeUrl) {
                                                        bridgeUrl = resolvedUrl
                                                    }
                                                    availableUpdate = info
                                                    val mb = info.sizeBytes / (1024f * 1024f)
                                                    bridgeStatus = if (info.versionCode > installedCode) {
                                                        "Update ready: v${info.versionName} (Build ${info.versionCode}, ${"%.1f".format(mb)} MB)"
                                                    } else {
                                                        "Bridge online ($resolvedUrl): v${info.versionName} (Build ${info.versionCode}, ${"%.1f".format(mb)} MB)"
                                                    }
                                                }
                                                .onFailure { err ->
                                                    bridgeStatus = err.message ?: "Unable to reach bridge"
                                                }
                                            bridgeBusy = false
                                        }
                                    }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("Check Update", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = GravitTextPrimary)
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(GravitPillFill)
                                    .clickable(enabled = !bridgeBusy) {
                                        bridgeBusy = true
                                        downloadProgress = 0f
                                        bridgeStatus = "Connecting & fetching GX Player update..."
                                        UpdateBridge.saveBridgeUrl(context, bridgeUrl)
                                        scope.launch {
                                            runCatching {
                                                val (resolvedUrl, info) = availableUpdate?.let {
                                                    UpdateBridge.normalizeBaseUrl(bridgeUrl) to it
                                                } ?: UpdateBridge.checkForUpdateWithAutoDiscovery(context, bridgeUrl)
                                                if (resolvedUrl != bridgeUrl) {
                                                    bridgeUrl = resolvedUrl
                                                }
                                                availableUpdate = info
                                                val file = UpdateBridge.downloadAndPrepareApk(context, info) { p ->
                                                    downloadProgress = p
                                                }
                                                UpdateBridge.installApk(context, file)
                                            }.onSuccess { started ->
                                                bridgeStatus = if (started) {
                                                    "Installer opened for GX Player update"
                                                } else {
                                                    "Allow 'Install unknown apps', then tap Install again"
                                                }
                                            }.onFailure { err ->
                                                bridgeStatus = err.message ?: "Update failed"
                                            }
                                            bridgeBusy = false
                                        }
                                    }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("Download & Install", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = GravitPillText)
                            }
                        }

                        if (bridgeBusy && downloadProgress > 0f && downloadProgress < 1f) {
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(
                                progress = { downloadProgress },
                                color = GravitTextPrimary,
                                trackColor = GravitTrackNeutral,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(CircleShape)
                            )
                        }

                        bridgeStatus?.let { status ->
                            Spacer(Modifier.height(8.dp))
                            Text(status, style = GravitMonoStyle, fontSize = 11.5.sp, color = GravitTextSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionBlock(
    eyebrow: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text(eyebrow, style = MaterialTheme.typography.labelSmall, color = GravitTextMuted)
        Spacer(Modifier.height(2.dp))
        Text(subtitle, fontSize = 13.sp, color = GravitTextSecondary)
        Spacer(Modifier.height(10.dp))
        GravitBentoCard {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(thickness = 0.5.dp, color = GravitBorderSubtle)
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
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 14.sp, color = GravitTextPrimary, modifier = Modifier.weight(1f))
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
    Column(modifier = Modifier.padding(vertical = 6.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, fontSize = 14.sp, color = GravitTextPrimary)
            Text(valueLabel, style = GravitMotion.TabularStyle, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = GravitTextPrimary)
        }
        com.playx.player.ui.components.GravitSlider(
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
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(36.dp)
            .clip(CircleShape)
            .background(if (selected) GravitPillFill else GravitVoid)
            .border(0.75.dp, if (selected) Color.Transparent else GravitBorder, CircleShape)
            .gravitPressScale(pressedScale = 0.96f, enableHaptic = true, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) GravitPillText else GravitTextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
