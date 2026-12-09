package com.playx.player.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.playx.player.data.SettingsRepository
import com.playx.player.model.ABLoopState
import com.playx.player.model.DecoderMode
import com.playx.player.model.EqualizerPreset
import com.playx.player.model.EqualizerState
import com.playx.player.model.GestureFlags
import com.playx.player.model.LockTarget
import com.playx.player.model.LoopMode
import com.playx.player.model.PlayerSettings
import com.playx.player.model.ReverbPreset
import com.playx.player.model.StereoMode
import com.playx.player.model.SubtitleAlignment
import com.playx.player.model.SubtitleCue
import com.playx.player.model.TrackOption
import com.playx.player.model.VideoBookmark
import com.playx.player.ui.theme.GravitElevated
import com.playx.player.ui.theme.GravitGlassOpaque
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
import com.playx.player.ui.theme.GxTokens
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GravitModalSheet(
    onDismiss: () -> Unit,
    title: String,
    subtitle: String,
    eyebrow: String? = null,
    trailing: @Composable (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = GravitGlassOpaque,
        contentColor = GravitTextPrimary,
        scrimColor = GravitScrim,
        shape = RoundedCornerShape(topStart = GxTokens.Radius.sheet, topEnd = GxTokens.Radius.sheet),
        contentWindowInsets = { WindowInsets.safeDrawing },
        dragHandle = { AppleSheetDragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = GxTokens.Spacing.s20, vertical = GxTokens.Spacing.s6)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = GxTokens.Spacing.s12),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    if (!eyebrow.isNullOrBlank()) {
                        Text(
                            text = eyebrow,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = GravitTextMuted
                        )
                        Spacer(Modifier.height(GxTokens.Spacing.s2))
                    }
                    Text(title, style = MaterialTheme.typography.headlineSmall)
                    if (subtitle.isNotBlank()) {
                        Spacer(Modifier.height(GxTokens.Spacing.s3))
                        Text(subtitle, style = MaterialTheme.typography.labelMedium, color = GravitTextSecondary)
                    }
                }
                if (trailing != null) {
                    Spacer(Modifier.width(GxTokens.Spacing.s12))
                    trailing()
                } else {
                    Box(
                        modifier = Modifier
                            .size(GxTokens.Size.touchTargetAndroid)
                            .clip(CircleShape)
                            .background(GravitElevated)
                            .gravitPressScale(pressedScale = 0.9f, enableHaptic = true, onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = GravitTextSecondary, modifier = Modifier.size(GxTokens.Spacing.s18))
                    }
                }
            }
            content()
            Spacer(Modifier.height(GxTokens.Spacing.s28))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioEqualizerSheet(
    eqState: EqualizerState,
    presets: List<EqualizerPreset>,
    audioTracks: List<TrackOption> = emptyList(),
    stereoMode: StereoMode = StereoMode.STEREO,
    muted: Boolean = false,
    audioDelayMs: Long = 0L,
    externalAudioName: String? = null,
    onSelectAudioTrack: (TrackOption) -> Unit = {},
    onPickExternalAudio: () -> Unit = {},
    onToggleMute: (Boolean) -> Unit = {},
    onSelectStereoMode: (StereoMode) -> Unit = {},
    onAudioDelayChange: (Long) -> Unit = {},
    onToggleEq: (Boolean) -> Unit,
    onSelectPreset: (EqualizerPreset) -> Unit,
    onBandLevelChange: (Int, Short) -> Unit,
    onBassBoostChange: (Int) -> Unit,
    onVirtualizerChange: (Int) -> Unit = {},
    onReverbChange: (ReverbPreset) -> Unit = {},
    onSoftwareBoostChange: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    GravitModalSheet(
        onDismiss = onDismiss,
        eyebrow = "ACOUSTIC DSP · 5-BAND + LOUDNESS",
        title = "Audio & Equalizer",
        subtitle = if (eqState.available) "Hardware AudioSession DSP active" else "Software loudness & acoustic tuning",
        trailing = { GravitSwitch(checked = eqState.enabled, onCheckedChange = onToggleEq) }
    ) {
        if (audioTracks.size > 1) {
            Spacer(Modifier.height(GxTokens.Spacing.s14))
            SectionHeader("Audio Track")
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
            ) {
                audioTracks.forEach { track ->
                    GravitChip(
                        label = track.label,
                        selected = track.selected,
                        onClick = { onSelectAudioTrack(track) }
                    )
                }
            }
        }

        Spacer(Modifier.height(GxTokens.Spacing.s14))
        SectionHeader("12 Acoustic Presets")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8),
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
        ) {
            presets.forEach { preset ->
                GravitChip(
                    label = preset.name,
                    selected = eqState.selectedPreset == preset.name,
                    onClick = { onSelectPreset(preset) }
                )
            }
        }

        Spacer(Modifier.height(GxTokens.Spacing.s16))
        SectionHeader("Frequency Response (${eqState.selectedPreset})")
        GravitBentoCard(fillColor = gravitSheetCardFill()) {
            Column(modifier = Modifier.padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s14)) {
                EqResponseCurve(
                    bandLevelsMb = eqState.bandLevelsMb,
                    minLevelMb = eqState.minBandLevelMb,
                    maxLevelMb = eqState.maxBandLevelMb,
                    enabled = eqState.enabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(GxTokens.Spacing.s92)
                        .padding(bottom = GxTokens.Spacing.s12)
                )
                eqState.bandLevelsMb.forEachIndexed { idx, levelMb ->
                    val freqHz = eqState.centerFreqsHz.getOrElse(idx) { 1000 }
                    val freqLabel = when {
                        freqHz >= 1000 && freqHz % 1000 == 0 -> "${freqHz / 1000} kHz"
                        freqHz >= 1000 -> String.format(java.util.Locale.US, "%.1f kHz", freqHz / 1000f)
                        else -> "$freqHz Hz"
                    }
                    val db = levelMb / 100f
                    val bandCol = if (eqState.enabled) GravitTextPrimary else GravitTextMuted
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(freqLabel, style = GravitMonoStyle, modifier = Modifier.width(GxTokens.Spacing.s64), fontSize = 12.sp, color = GravitTextSecondary)
                        GravitSlider(
                            value = levelMb.toFloat(),
                            onValueChange = { onBandLevelChange(idx, it.roundToInt().toShort()) },
                            valueRange = eqState.minBandLevelMb.toFloat()..eqState.maxBandLevelMb.toFloat(),
                            activeStart = bandCol,
                            activeEnd = bandCol,
                            modifier = Modifier.weight(1f).padding(horizontal = GxTokens.Spacing.s8)
                        )
                        Text(
                            String.format(java.util.Locale.US, "%+.1f dB", db),
                            style = GravitMotion.TabularStyle,
                            modifier = Modifier.width(GxTokens.Spacing.s64),
                            fontSize = 12.sp,
                            color = if (eqState.enabled && abs(db) > 0.1f) GravitTextPrimary else GravitTextSecondary
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(GxTokens.Spacing.s16))
        SectionHeader("Loudness, Bass & Virtualizer")
        GravitBentoCard(fillColor = gravitSheetCardFill()) {
            Column(modifier = Modifier.padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s12)) {
                val isBoost = eqState.softwareBoostPercent > 100
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Loudness & Software Boost", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text(
                        if (isBoost) "${eqState.softwareBoostPercent}% (+${(eqState.softwareBoostPercent - 100) * 15 / 100} dB)" else "${eqState.softwareBoostPercent}%",
                        style = GravitMotion.TabularStyle,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = GravitTextPrimary
                    )
                }
                GravitSlider(
                    value = eqState.softwareBoostPercent.toFloat(),
                    onValueChange = { onSoftwareBoostChange(it.roundToInt()) },
                    valueRange = 0f..200f,
                    activeStart = GravitTextPrimary,
                    activeEnd = GravitTextPrimary
                )
                Spacer(Modifier.height(GxTokens.Spacing.s4))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Bass Enhancement", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text("${eqState.bassBoostStrength / 10}%", style = GravitMotion.TabularStyle, fontSize = 13.5.sp, color = GravitTextPrimary)
                }
                GravitSlider(
                    value = eqState.bassBoostStrength.toFloat(),
                    onValueChange = { onBassBoostChange(it.roundToInt()) },
                    valueRange = 0f..1000f,
                    activeStart = GravitTextPrimary,
                    activeEnd = GravitTextPrimary
                )
                Spacer(Modifier.height(GxTokens.Spacing.s4))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Spatial Virtualizer", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text("${eqState.virtualizerStrength / 10}%", style = GravitMotion.TabularStyle, fontSize = 13.5.sp, color = GravitTextPrimary)
                }
                GravitSlider(
                    value = eqState.virtualizerStrength.toFloat(),
                    onValueChange = { onVirtualizerChange(it.roundToInt()) },
                    valueRange = 0f..1000f,
                    activeStart = GravitTextPrimary,
                    activeEnd = GravitTextPrimary
                )
            }
        }

        Spacer(Modifier.height(GxTokens.Spacing.s16))
        SectionHeader("Reverb Environment")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8),
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
        ) {
            ReverbPreset.entries.forEach { preset ->
                GravitChip(
                    label = preset.label,
                    selected = eqState.reverbPreset == preset,
                    onClick = { onReverbChange(preset) }
                )
            }
        }

        Spacer(Modifier.height(GxTokens.Spacing.s16))
        SectionHeader("Stereo Configuration")
        Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
            StereoMode.entries.forEach { mode ->
                GravitChip(
                    label = mode.label,
                    selected = stereoMode == mode,
                    onClick = { onSelectStereoMode(mode) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Spacer(Modifier.height(GxTokens.Spacing.s10))
        GravitBentoCard(fillColor = gravitSheetCardFill()) {
            Column(modifier = Modifier.padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s6)) {
                GravitToggleRow("Mute Audio", muted, onToggleMute)
                Spacer(Modifier.height(GxTokens.Spacing.s2))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = GxTokens.Spacing.s10),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("External Audio Track", fontSize = 14.sp, color = GravitTextPrimary)
                        Text(externalAudioName ?: "None loaded", fontSize = 12.sp, color = GravitTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    GravitChip(label = "Load Audio", selected = false, onClick = onPickExternalAudio)
                }
            }
        }

        Spacer(Modifier.height(GxTokens.Spacing.s16))
        SectionHeader("Audio Sync (${String.format(java.util.Locale.US, "%+d ms", audioDelayMs)})")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
        ) {
            listOf(-100L to "-100ms", -10L to "-10ms", 0L to "Reset", 10L to "+10ms", 100L to "+100ms").forEach { (delta, lbl) ->
                GravitChip(
                    label = lbl,
                    selected = delta == 0L && audioDelayMs == 0L,
                    onClick = { onAudioDelayChange(if (delta == 0L) 0L else audioDelayMs + delta) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
internal fun EqResponseCurve(
    bandLevelsMb: List<Short>,
    minLevelMb: Short,
    maxLevelMb: Short,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val reduceMotion = rememberReduceMotion()
    val range = (maxLevelMb - minLevelMb).coerceAtLeast(1).toFloat()
    val animLevels = (0 until 5).map { i ->
        val raw = bandLevelsMb.getOrElse(i) { 0 }.toFloat()
        val norm = ((raw - minLevelMb) / range).coerceIn(0f, 1f)
        animateFloatAsState(
            targetValue = norm,
            animationSpec = if (reduceMotion) snap() else GravitMotion.uiSpring(),
            label = "eqBand$i"
        ).value
    }

    val pulseTransition = rememberInfiniteTransition(label = "eqSpectrum")
    val phase by if (enabled && !reduceMotion) {
        pulseTransition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
            label = "eqPhase"
        )
    } else {
        remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    }

    val mutedColor = GravitTextMuted
    val curveStroke = if (enabled) GravitTextPrimary else mutedColor
    val curveAccent = if (enabled) GravitTextPrimary else mutedColor
    val pointCore = GravitTitanium

    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(GxTokens.Radius.card))
            .background(GravitVoid)
    ) {
        val midY = size.height / 2f
        // Monochrome animated spectrum bars behind the curve
        val barCount = 24
        val barSpacing = size.width / (barCount + 1)
        for (b in 0 until barCount) {
            val t = b.toFloat() / (barCount - 1).coerceAtLeast(1)
            val bandPos = t * 4f
            val lo = bandPos.toInt().coerceIn(0, 4)
            val hi = (lo + 1).coerceIn(0, 4)
            val frac = bandPos - lo
            val bandGain = animLevels[lo] * (1f - frac) + animLevels[hi] * frac
            val ripple = if (enabled && !reduceMotion) (sin(phase + b * 0.55f) * 0.09f) else 0f
            val hNorm = (0.14f + bandGain * 0.65f + ripple).coerceIn(0.08f, 0.92f)
            val bh = size.height * hNorm * 0.68f
            val bx = barSpacing * (b + 0.5f)
            val barTint = if (enabled) curveStroke.copy(alpha = 0.16f) else mutedColor.copy(alpha = 0.08f)
            drawRoundRect(
                color = barTint,
                topLeft = Offset(bx, size.height - bh),
                size = Size(GxTokens.Size.progressBar.toPx(), bh),
                cornerRadius = CornerRadius(GxTokens.Spacing.s2.toPx(), GxTokens.Spacing.s2.toPx())
            )
        }

        val padX = GxTokens.Spacing.s18.toPx()
        val padY = GxTokens.Spacing.s14.toPx()
        val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
        val usableH = (size.height - padY * 2f).coerceAtLeast(1f)
        val points = animLevels.mapIndexed { idx, norm ->
            val x = padX + usableW * (idx / 4f)
            val y = padY + usableH * (1f - norm)
            Offset(x, y)
        }
        val strokePath = Path().apply {
            moveTo(points.first().x, points.first().y)
            for (i in 0 until points.lastIndex) {
                val p0 = points[i]
                val p1 = points[i + 1]
                val cx = (p0.x + p1.x) / 2f
                cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
            }
        }
        val fillPath = Path().apply {
            addPath(strokePath)
            lineTo(points.last().x, size.height)
            lineTo(points.first().x, size.height)
            close()
        }
        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(listOf(curveAccent.copy(alpha = 0.18f), Color.Transparent))
        )
        drawPath(
            path = strokePath,
            color = curveStroke,
            style = Stroke(width = GxTokens.Spacing.s2_5.toPx(), cap = StrokeCap.Round)
        )
        points.forEach { pt ->
            val nodeCol = if (enabled) curveStroke else mutedColor
            drawCircle(color = nodeCol, radius = GxTokens.Spacing.s4.toPx(), center = pt)
            drawCircle(color = pointCore, radius = GxTokens.Spacing.s2.toPx(), center = pt)
        }
    }
}

@Composable
fun SubtitleSettingsSheet(
    settings: PlayerSettings,
    hasLoadedSubtitle: Boolean,
    cueCount: Int,
    syncOffsetMs: Long,
    subtitleSpeed: Float = 1.0f,
    subtitleCues: List<SubtitleCue> = emptyList(),
    activeCueIndex: Int = -1,
    embeddedTracks: List<TrackOption> = emptyList(),
    onSelectEmbeddedTrack: (TrackOption) -> Unit = {},
    onJumpCue: (Int) -> Unit = {},
    onSeekToCueMs: (Long) -> Unit = {},
    onSubtitleSpeedChange: (Float) -> Unit = {},
    onPickSubtitleFile: () -> Unit,
    onClearSubtitle: () -> Unit,
    onSyncOffsetChange: (Long) -> Unit,
    onUpdateSettings: ((PlayerSettings) -> PlayerSettings) -> Unit,
    onDismiss: () -> Unit
) {
    val subStyle = settings.subtitleStyle
    var activeTab by remember { mutableIntStateOf(if (subtitleCues.isNotEmpty()) 0 else 1) }

    GravitModalSheet(
        onDismiss = onDismiss,
        title = "Subtitles",
        subtitle = if (hasLoadedSubtitle) "$cueCount cues loaded" else "Tracks, sync & text style"
    ) {
        Spacer(Modifier.height(GxTokens.Spacing.s10))
        GravitSegmentedPill(
            tabs = listOf("Transcript", "Sync & Tracks", "Typography"),
            selectedIndex = activeTab,
            onSelect = { activeTab = it }
        )
        Spacer(Modifier.height(GxTokens.Spacing.s14))

        when (activeTab) {
            0 -> {
                Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                    GravitPillButton(
                        text = "Load Subtitle File",
                        primary = true,
                        modifier = Modifier.weight(1f),
                        onClick = onPickSubtitleFile
                    )
                    if (hasLoadedSubtitle) {
                        GravitChip(label = "Toggle", selected = false, onClick = onClearSubtitle)
                    }
                }
                if (hasLoadedSubtitle) {
                    Spacer(Modifier.height(GxTokens.Spacing.s12))
                    Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                        GravitChip(label = "Prev Line", selected = false, onClick = { onJumpCue(-1) }, modifier = Modifier.weight(1f))
                        GravitChip(label = "Next Line", selected = false, onClick = { onJumpCue(1) }, modifier = Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(GxTokens.Spacing.s14))
                SectionHeader("Transcript (${subtitleCues.size} cues)")
                if (subtitleCues.isEmpty()) {
                    GravitBentoCard {
                        Text(
                            "No external cue transcript loaded. Choose an SRT, VTT, ASS, SUB, or SMI file to browse and jump cues.",
                            fontSize = 13.sp,
                            color = GravitTextSecondary,
                            modifier = Modifier.padding(GxTokens.Spacing.s16)
                        )
                    }
                } else {
                    GravitBentoCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = GxTokens.Size.firstPlayGuideBox)
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = GxTokens.Spacing.s4)
                        ) {
                            subtitleCues.take(160).forEachIndexed { idx, cue ->
                                val isActive = cue.index == activeCueIndex
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(if (isActive) GravitElevated else Color.Transparent)
                                        .clickable { onSeekToCueMs((cue.startMs + syncOffsetMs).coerceAtLeast(0L)) }
                                        .padding(horizontal = GxTokens.Spacing.s14, vertical = GxTokens.Spacing.s10),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        formatTimeMs(cue.startMs),
                                        style = GravitMotion.TabularStyle,
                                        fontSize = 12.sp,
                                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isActive) GravitTextPrimary else GravitTextMuted,
                                        modifier = Modifier.width(GxTokens.Spacing.s54)
                                    )
                                    Text(
                                        cue.text.replace("\n", " "),
                                        fontSize = 13.sp,
                                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isActive) GravitTextPrimary else GravitTextSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (idx < minOf(subtitleCues.lastIndex, 159)) {
                                    Spacer(Modifier.height(GxTokens.Spacing.s2))
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                    GravitPillButton(
                        text = "Browse Subtitle File",
                        primary = true,
                        modifier = Modifier.weight(1f),
                        onClick = onPickSubtitleFile
                    )
                    if (hasLoadedSubtitle) {
                        GravitChip(label = "Toggle", selected = false, onClick = onClearSubtitle)
                    }
                }
                if (embeddedTracks.isNotEmpty()) {
                    Spacer(Modifier.height(GxTokens.Spacing.s16))
                    SectionHeader("Embedded Video Tracks")
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                    ) {
                        embeddedTracks.forEach { track ->
                            GravitChip(
                                label = track.label,
                                selected = track.selected,
                                onClick = { onSelectEmbeddedTrack(track) }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(GxTokens.Spacing.s16))
                SectionHeader("Synchronization (${String.format(java.util.Locale.US, "%+.1f s", syncOffsetMs / 1000f)})")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                ) {
                    listOf(-500L to "-0.5s", -100L to "-0.1s", 0L to "Reset", 100L to "+0.1s", 500L to "+0.5s").forEach { (delta, lbl) ->
                        GravitChip(
                            label = lbl,
                            selected = delta == 0L && syncOffsetMs == 0L,
                            onClick = { onSyncOffsetChange(if (delta == 0L) 0L else syncOffsetMs + delta) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(GxTokens.Spacing.s14))
                SectionHeader("Subtitle Speed (${String.format(java.util.Locale.US, "%.1f%%", subtitleSpeed * 100f)})")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                ) {
                    listOf(-0.01f to "-1.0%", -0.001f to "-0.1%", 0f to "100%", 0.001f to "+0.1%", 0.01f to "+1.0%").forEach { (delta, lbl) ->
                        GravitChip(
                            label = lbl,
                            selected = delta == 0f && abs(subtitleSpeed - 1.0f) < 0.0005f,
                            onClick = {
                                val next = if (delta == 0f) 1.0f else (subtitleSpeed + delta).coerceIn(0.5f, 2.0f)
                                onSubtitleSpeedChange(next)
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(GxTokens.Spacing.s16))
                SectionHeader("Gesture Adjustment")
                GravitBentoCard {
                    Column(modifier = Modifier.padding(GxTokens.Spacing.s14), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)) {
                        Text("• Swipe sideways on subtitles (0.6 cm): previous / next line", fontSize = 12.5.sp, color = GravitTextSecondary)
                        Text("• Press & drag subtitles vertically: adjust bottom position", fontSize = 12.5.sp, color = GravitTextSecondary)
                        Text("• Two-finger pinch on subtitles: resize 16–60 sp", fontSize = 12.5.sp, color = GravitTextSecondary)
                    }
                }
            }

            else -> {
                SectionHeader("Typography & Position")
                GravitBentoCard {
                    Column(modifier = Modifier.padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s12)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Font Size", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("${subStyle.textSizeSp.roundToInt()} sp", style = GravitMotion.TabularStyle, color = GravitTextPrimary)
                        }
                        GravitSlider(
                            value = subStyle.textSizeSp.coerceIn(16f, 60f),
                            onValueChange = { size ->
                                onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(textSizeSp = size.coerceIn(16f, 60f))) }
                            },
                            valueRange = 16f..60f
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Scale Multiplier", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(String.format(java.util.Locale.US, "%.2fx", subStyle.scale), style = GravitMotion.TabularStyle, color = GravitTextPrimary)
                        }
                        GravitSlider(
                            value = subStyle.scale.coerceIn(0.5f, 3.0f),
                            onValueChange = { sc ->
                                onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(scale = sc.coerceIn(0.5f, 3.0f))) }
                            },
                            valueRange = 0.5f..3.0f
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Bottom Margin", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("${subStyle.bottomPaddingDp.roundToInt()} dp", style = GravitMotion.TabularStyle, color = GravitTextPrimary)
                        }
                        GravitSlider(
                            value = subStyle.bottomPaddingDp.coerceIn(0f, 300f),
                            onValueChange = { pad ->
                                onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(bottomPaddingDp = pad.coerceIn(0f, 300f))) }
                            },
                            valueRange = 0f..300f
                        )
                        Spacer(Modifier.height(GxTokens.Spacing.s8))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Color", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)) {
                                listOf(0xFFFFFFFFL, 0xFFE5E5EAL, 0xFFA1A1A6L, 0xFF1D1D1FL).forEach { argb ->
                                    val selected = subStyle.textColorArgb == argb
                                    Box(
                                        modifier = Modifier
                                            .size(GxTokens.Size.touchTargetAndroid)
                                            .clip(CircleShape)
                                            .background(Color(argb))
                                            .then(
                                                if (selected) {
                                                    Modifier.border(GxTokens.Spacing.s2_5, GravitTextPrimary, CircleShape)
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
                        Spacer(Modifier.height(GxTokens.Spacing.s10))
                        Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                            SubtitleAlignment.entries.forEach { align ->
                                GravitChip(
                                    label = align.label,
                                    selected = subStyle.alignment == align,
                                    onClick = {
                                        onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(alignment = align)) }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(GxTokens.Spacing.s12))
                GravitBentoCard {
                    Column(modifier = Modifier.padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s4)) {
                        GravitToggleRow("Frosted Subtitle Background", subStyle.backgroundEnabled) { checked ->
                            onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(backgroundEnabled = checked)) }
                        }
                        Spacer(Modifier.height(GxTokens.Spacing.s2))
                        GravitToggleRow("Outline & Drop Shadow", subStyle.borderEnabled) { checked ->
                            onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(borderEnabled = checked)) }
                        }
                        Spacer(Modifier.height(GxTokens.Spacing.s2))
                        GravitToggleRow("Smooth Cue Fade-Out", subStyle.fadeOut) { checked ->
                            onUpdateSettings { it.copy(subtitleStyle = it.subtitleStyle.copy(fadeOut = checked)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AdvancedToolsSheet(
    settings: PlayerSettings,
    decoderMode: DecoderMode,
    abLoop: ABLoopState,
    currentPositionMs: Long,
    sleepTimerRemainingSec: Int?,
    activeSleepMinutes: Int? = null,
    videoRotationDeg: Int,
    mirrorHorizontal: Boolean,
    flipVertical: Boolean = false,
    videoTrackOff: Boolean = false,
    backgroundPlayEnabled: Boolean,
    onSelectDecoder: (DecoderMode) -> Unit,
    onSetPointA: (Long) -> Unit,
    onSetPointB: (Long) -> Unit,
    onClearABLoop: () -> Unit,
    onSetSleepTimerMin: (Int?) -> Unit,
    onRotateVideo: () -> Unit,
    onToggleMirror: () -> Unit,
    onToggleFlipVertical: () -> Unit = {},
    onToggleVideoTrackOff: (Boolean) -> Unit = {},
    onToggleBackgroundPlay: (Boolean) -> Unit,
    onOpenQueueSheet: () -> Unit = {},
    onOpenMediaInfo: () -> Unit = {},
    onToggleGestureFlag: (Int) -> Unit,
    onUpdateSettings: ((PlayerSettings) -> PlayerSettings) -> Unit,
    onDismiss: () -> Unit
) {
    var activeTab by remember { mutableIntStateOf(0) }
    GravitModalSheet(
        onDismiss = onDismiss,
        title = "Player Options",
        subtitle = "Playback, picture & gestures"
    ) {
        Spacer(Modifier.height(GxTokens.Spacing.s10))
        GravitSegmentedPill(
            tabs = listOf("Playback", "Picture", "Gestures"),
            selectedIndex = activeTab,
            onSelect = { activeTab = it }
        )
        Spacer(Modifier.height(GxTokens.Spacing.s14))

        when (activeTab) {
            0 -> {
                SectionHeader("Decoder Engine")
                Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                    DecoderMode.entries.forEach { mode ->
                        GravitChip(
                            label = mode.label,
                            selected = decoderMode == mode,
                            onClick = { onSelectDecoder(mode) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(Modifier.height(GxTokens.Spacing.s16))
                SectionHeader("Repeat & Queue")
                Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                    LoopMode.entries.forEach { mode ->
                        GravitChip(
                            label = mode.label,
                            selected = settings.loopMode == mode,
                            onClick = { onUpdateSettings { it.copy(loopMode = mode) } },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(GxTokens.Spacing.s8))
                GravitBentoCard {
                    Column(modifier = Modifier.padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s4)) {
                        GravitToggleRow("Shuffle Playlist", settings.shuffleEnabled) { checked ->
                            onUpdateSettings { it.copy(shuffleEnabled = checked) }
                        }
                        Spacer(Modifier.height(GxTokens.Spacing.s2))
                        GravitToggleRow("Background Audio Play", backgroundPlayEnabled, onToggleBackgroundPlay)
                    }
                }

                Spacer(Modifier.height(GxTokens.Spacing.s16))
                SectionHeader("A-B Segment Loop")
                Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                    GravitChip(
                        label = abLoop.pointAMs?.let { "A ${formatTimeMs(it)}" } ?: "Set Point A",
                        selected = abLoop.pointAMs != null,
                        onClick = { onSetPointA(currentPositionMs) },
                        modifier = Modifier.weight(1f)
                    )
                    GravitChip(
                        label = abLoop.pointBMs?.let { "B ${formatTimeMs(it)}" } ?: "Set Point B",
                        selected = abLoop.pointBMs != null,
                        onClick = { onSetPointB(currentPositionMs) },
                        modifier = Modifier.weight(1f)
                    )
                    if (abLoop.pointAMs != null || abLoop.pointBMs != null) {
                        GravitChip(label = "Clear", selected = false, onClick = onClearABLoop)
                    }
                }

                Spacer(Modifier.height(GxTokens.Spacing.s16))
                SectionHeader(
                    "Sleep Timer" + (sleepTimerRemainingSec?.let { " (${it / 60}m ${it % 60}s)" } ?: "")
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    listOf(null to "Off", 15 to "15m", 30 to "30m", 45 to "45m", 60 to "60m", 90 to "90m").forEach { (mins, label) ->
                        val isSelected = if (mins == null) sleepTimerRemainingSec == null else activeSleepMinutes == mins
                        GravitChip(
                            label = label,
                            selected = isSelected,
                            onClick = { onSetSleepTimerMin(mins) }
                        )
                    }
                }
                Spacer(Modifier.height(GxTokens.Spacing.s8))
                GravitBentoCard {
                    Box(modifier = Modifier.padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s4)) {
                        GravitToggleRow("Finish Current Video Before Pausing", settings.sleepFinishCurrentVideo) { checked ->
                            onUpdateSettings { it.copy(sleepFinishCurrentVideo = checked) }
                        }
                    }
                }
                Spacer(Modifier.height(GxTokens.Spacing.s14))
                Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                    GravitChip(label = "Queue & Bookmarks", selected = false, onClick = onOpenQueueSheet, modifier = Modifier.weight(1f))
                    GravitChip(label = "Media Properties", selected = false, onClick = onOpenMediaInfo, modifier = Modifier.weight(1f))
                }
            }

            1 -> {
                SectionHeader("Orientation & Transform")
                GravitBentoCard {
                    Column(modifier = Modifier.padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s8)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8), modifier = Modifier.padding(vertical = GxTokens.Spacing.s6)) {
                            GravitChip(
                                label = "Rotate $videoRotationDeg°",
                                selected = videoRotationDeg != 0,
                                onClick = onRotateVideo,
                                modifier = Modifier.weight(1f)
                            )
                            GravitChip(
                                label = if (mirrorHorizontal) "Mirror On" else "Mirror",
                                selected = mirrorHorizontal,
                                onClick = onToggleMirror,
                                modifier = Modifier.weight(1f)
                            )
                            GravitChip(
                                label = if (flipVertical) "Flip On" else "Flip V",
                                selected = flipVertical,
                                onClick = onToggleFlipVertical,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(GxTokens.Spacing.s2))
                        GravitToggleRow("Smart Auto-Rotate (Match Video)", settings.autoRotateToVideo) { checked ->
                            onUpdateSettings { it.copy(autoRotateToVideo = checked) }
                        }
                        Spacer(Modifier.height(GxTokens.Spacing.s2))
                        GravitToggleRow("Audio-Only Mode (Video Track Off)", videoTrackOff, onToggleVideoTrackOff)
                    }
                }

                Spacer(Modifier.height(GxTokens.Spacing.s16))
                SectionHeader("Night & Library Display")
                GravitBentoCard {
                    Column(modifier = Modifier.padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s4)) {
                        GravitToggleRow("Night Mode (Warm Filter)", settings.nightModeEnabled) { checked ->
                            onUpdateSettings { it.copy(nightModeEnabled = checked) }
                        }
                        if (settings.nightModeEnabled) {
                            GravitSlider(
                                value = settings.nightModeStrength.coerceIn(0.05f, 0.65f),
                                onValueChange = { v -> onUpdateSettings { it.copy(nightModeStrength = v.coerceIn(0.05f, 0.65f)) } },
                                valueRange = 0.05f..0.65f
                            )
                        }
                        Spacer(Modifier.height(GxTokens.Spacing.s2))
                        GravitToggleRow("Show Hidden Media & Folders", settings.showHiddenFiles) { checked ->
                            onUpdateSettings { it.copy(showHiddenFiles = checked) }
                        }
                    }
                }
            }

            2 -> {
                SectionHeader("HUD & Lock")
                GravitBentoCard {
                    Column(modifier = Modifier.padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s6)) {
                        GravitToggleRow("Lock Rotation with Touch Lock", (settings.lockTarget and LockTarget.ROTATION) != 0) { checked ->
                            onUpdateSettings {
                                val nextTarget = if (checked) it.lockTarget or LockTarget.ROTATION else it.lockTarget and LockTarget.ROTATION.inv()
                                it.copy(lockTarget = nextTarget or LockTarget.TOUCH)
                            }
                        }
                        Spacer(Modifier.height(GxTokens.Spacing.s2))
                        Spacer(Modifier.height(GxTokens.Spacing.s8))
                        Text(
                            "Auto-Hide Delay (${String.format(java.util.Locale.US, "%.1f s", settings.autoHideDelayMs / 1000.0)})",
                            fontSize = 13.sp,
                            color = GravitTextPrimary
                        )
                        val autoHideStep = SettingsRepository.stepForAutoHideMs(settings.autoHideDelayMs)
                        GravitSlider(
                            value = autoHideStep.toFloat(),
                            onValueChange = { step ->
                                val ms = SettingsRepository.autoHideMsForStep(step.roundToInt())
                                onUpdateSettings { it.copy(autoHideDelayMs = ms) }
                            },
                            valueRange = 0f..23f,
                            steps = 22
                        )
                    }
                }

                val gestureGroups = listOf(
                    "Navigation & Touch" to listOf(
                        GestureFlags.SEEK to "Horizontal Scrub Seek",
                        GestureFlags.BRIGHTNESS to "Left-Side Brightness",
                        GestureFlags.VOLUME to "Right-Side Volume",
                        GestureFlags.DOUBLE_TAP_FF_RW to "Double-Tap Left/Right Seek",
                        GestureFlags.DOUBLE_TAP_PLAY_PAUSE to "Double-Tap Center Play/Pause"
                    ),
                    "Speed & Zoom" to listOf(
                        GestureFlags.LONG_PRESS_FAST_SPEED to "Hold Screen for Fast Speed",
                        GestureFlags.PLAYBACK_SPEED to "Two-Finger Vertical Speed",
                        GestureFlags.ZOOM_PAN to "Pinch to Zoom & Pan",
                        GestureFlags.DOUBLE_TAP_ZOOM to "Double-Tap to Zoom"
                    ),
                    "Subtitle Gestures" to listOf(
                        GestureFlags.SUBTITLE_SCROLL to "Swipe Subtitles to Jump Cue",
                        GestureFlags.SUBTITLE_ZOOM to "Pinch Subtitles to Resize",
                        GestureFlags.SUBTITLE_UP_DOWN to "Drag Subtitle Position"
                    )
                )
                gestureGroups.forEach { (groupTitle, items) ->
                    Spacer(Modifier.height(GxTokens.Spacing.s16))
                    SectionHeader(groupTitle)
                    GravitBentoCard {
                        Column(modifier = Modifier.padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s4)) {
                            items.forEachIndexed { idx, (flag, label) ->
                                GravitToggleRow(label, (settings.gestureFlags and flag) != 0) {
                                    onToggleGestureFlag(flag)
                                }
                                if (idx < items.lastIndex) {
                                    Spacer(Modifier.height(GxTokens.Spacing.s2))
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
private fun SectionHeader(title: String) {
    Text(
        text = title,
        fontSize = 12.5.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.2.sp,
        color = GravitTextSecondary,
        modifier = Modifier.padding(start = GxTokens.Spacing.s4, bottom = GxTokens.Spacing.s8)
    )
}

@Composable
private fun GravitChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
            .clip(CircleShape)
            .background(if (selected) GravitPillFill else GravitElevated)
            .gravitPressScale(pressedScale = 0.96f, enableHaptic = true, onClick = onClick)
            .padding(horizontal = GxTokens.Spacing.s14),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) GravitPillText else GravitTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun GravitSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    GravitMonochromeSwitch(checked = checked, onCheckedChange = onCheckedChange)
}

@Composable
private fun GravitToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = GxTokens.Spacing.s8),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 14.sp, color = GravitTextPrimary, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(GxTokens.Spacing.s10))
        GravitSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

fun formatTimeMs(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s) else String.format(java.util.Locale.US, "%02d:%02d", m, s)
}

@Composable
fun PlaylistAndBookmarksSheet(
    playlistTitles: List<String>,
    currentIndex: Int,
    bookmarks: List<VideoBookmark>,
    currentPositionMs: Long,
    onSelectPlaylistIndex: (Int) -> Unit,
    onAddBookmark: () -> Unit,
    onSeekToBookmark: (VideoBookmark) -> Unit,
    onDeleteBookmark: (VideoBookmark) -> Unit,
    onDismiss: () -> Unit
) {
    GravitModalSheet(
        onDismiss = onDismiss,
        eyebrow = "PLAYBACK QUEUE · BOOKMARKS",
        title = "Queue & Bookmarks",
        subtitle = "${playlistTitles.size} in playlist · ${bookmarks.size} bookmarks"
    ) {
        Spacer(Modifier.height(GxTokens.Spacing.s10))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionHeader("Bookmarks")
            GravitChip(
                label = "+ Mark ${formatTimeMs(currentPositionMs)}",
                selected = true,
                onClick = onAddBookmark
            )
        }
        Spacer(Modifier.height(GxTokens.Spacing.s6))
        if (bookmarks.isEmpty()) {
            GravitBentoCard {
                Text(
                    "No bookmarks yet. Tap + Mark to save the current timestamp.",
                    fontSize = 13.5.sp,
                    color = GravitTextSecondary,
                    modifier = Modifier.padding(GxTokens.Spacing.s16)
                )
            }
        } else {
            GravitBentoCard {
                Column(modifier = Modifier.padding(vertical = GxTokens.Spacing.s4)) {
                    bookmarks.forEachIndexed { idx, bm ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSeekToBookmark(bm)
                                    onDismiss()
                                }
                                .padding(horizontal = GxTokens.Spacing.s14, vertical = GxTokens.Spacing.s10),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Bookmark, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(GxTokens.Spacing.s18))
                            Spacer(Modifier.width(GxTokens.Spacing.s10))
                            Text(
                                formatTimeMs(bm.positionMs),
                                style = GravitMotion.TabularStyle,
                                fontSize = 13.5.sp,
                                color = GravitTextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.width(GxTokens.Spacing.s64)
                            )
                            Text(
                                bm.label,
                                fontSize = 13.5.sp,
                                color = GravitTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Box(
                                modifier = Modifier
                                    .size(GxTokens.Size.touchTargetAndroid)
                                    .clip(CircleShape)
                                    .clickable { onDeleteBookmark(bm) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Remove bookmark", tint = GravitTextSecondary, modifier = Modifier.size(GxTokens.Spacing.s18))
                            }
                        }
                        if (idx < bookmarks.lastIndex) {
                            Spacer(Modifier.height(GxTokens.Spacing.s2))
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(GxTokens.Spacing.s18))
        SectionHeader("Playlist Queue (${playlistTitles.size})")
        GravitBentoCard {
            Column(modifier = Modifier.padding(vertical = GxTokens.Spacing.s4)) {
                playlistTitles.forEachIndexed { idx, itemTitle ->
                    val active = idx == currentIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (active) GravitElevated else Color.Transparent)
                            .clickable {
                                onSelectPlaylistIndex(idx)
                                onDismiss()
                            }
                            .padding(horizontal = GxTokens.Spacing.s14, vertical = GxTokens.Spacing.s12),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (active) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(GxTokens.Spacing.s18))
                        } else {
                            Text(
                                "${idx + 1}",
                                style = GravitMotion.TabularStyle,
                                fontSize = 12.5.sp,
                                color = GravitTextMuted,
                                modifier = Modifier.width(GxTokens.Spacing.s18)
                            )
                        }
                        Spacer(Modifier.width(GxTokens.Spacing.s10))
                        Text(
                            itemTitle,
                            fontSize = 14.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) GravitTextPrimary else GravitTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (idx < playlistTitles.lastIndex) {
                        Spacer(Modifier.height(GxTokens.Spacing.s2))
                    }
                }
            }
        }
    }
}

@Composable
fun MediaPropertiesSheet(
    title: String,
    sourceUri: String,
    resolution: String,
    durationMs: Long,
    decoderLabel: String,
    audioTrackCount: Int,
    subtitleTrackCount: Int,
    mimeType: String = "video/*",
    sizeBytes: Long = 0L,
    onDismiss: () -> Unit
) {
    GravitModalSheet(
        onDismiss = onDismiss,
        eyebrow = "MEDIA TELEMETRY · METADATA",
        title = "Media Properties",
        subtitle = "Container, decoder, and track summary"
    ) {
        Spacer(Modifier.height(GxTokens.Spacing.s12))

        val sizeText = if (sizeBytes > 0L) {
            val mb = sizeBytes / (1024.0 * 1024.0)
            if (mb >= 1024.0) String.format(java.util.Locale.US, "%.2f GB", mb / 1024.0) else String.format(java.util.Locale.US, "%.1f MB", mb)
        } else {
            "Stream / Unknown"
        }

        val rows = listOf(
            "Title" to title,
            "Duration" to formatTimeMs(durationMs),
            "Resolution" to resolution.ifBlank { "Auto" },
            "Decoder" to decoderLabel,
            "Format" to mimeType,
            "Size" to sizeText,
            "Audio Tracks" to audioTrackCount.toString(),
            "Subtitle Tracks" to subtitleTrackCount.toString(),
            "Source" to sourceUri
        )

        GravitBentoCard(fillColor = gravitSheetCardFill()) {
            Column(modifier = Modifier.padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s8)) {
                rows.forEachIndexed { idx, (k, v) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = GxTokens.Spacing.s10),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(k, fontSize = 13.sp, color = GravitTextSecondary, modifier = Modifier.width(GxTokens.Size.thumbListWidth))
                        Text(
                            v,
                            style = GravitMonoStyle,
                            fontSize = 12.5.sp,
                            color = GravitTextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (idx < rows.lastIndex) {
                        Spacer(Modifier.height(GxTokens.Spacing.s2))
                    }
                }
            }
        }
    }
}
