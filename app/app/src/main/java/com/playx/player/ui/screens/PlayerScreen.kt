package com.playx.player.ui.screens

import android.content.res.Configuration
import android.view.LayoutInflater
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.playx.player.R
import com.playx.player.jam.domain.JamChatMessage
import com.playx.player.jam.domain.JamFloatingReaction
import com.playx.player.jam.domain.JamSessionState
import com.playx.player.jam.ui.JamChatPanelContent
import com.playx.player.jam.ui.JamFloatingReactionsOverlay
import com.playx.player.jam.ui.JamLandscapeChatDrawer
import com.playx.player.jam.ui.JamModalSheet
import com.playx.player.jam.ui.JamPlayerOverlayHud
import com.playx.player.model.ABLoopState
import com.playx.player.model.AspectMode
import com.playx.player.model.DecoderMode
import com.playx.player.model.GestureFlags
import com.playx.player.model.LoopMode
import com.playx.player.model.PlayerSettings
import com.playx.player.model.ScreenOrientationMode
import com.playx.player.model.SubtitleAlignment
import com.playx.player.model.VideoBookmark
import com.playx.player.player.GestureEngine
import com.playx.player.player.SwipeDirection
import com.playx.player.player.TapZone
import com.playx.player.player.VerticalTarget
import com.playx.player.player.VideoOrientation
import com.playx.player.ui.components.AppleAnimatedPlayPauseIcon
import com.playx.player.ui.components.GravitGlassSurface
import com.playx.player.ui.components.GravitMotion
import com.playx.player.ui.components.formatTimeMs
import com.playx.player.ui.components.gravitPressScale
import com.playx.player.ui.components.rememberReduceMotion
import com.playx.player.ui.theme.GravitMonoStyle
import com.playx.player.ui.theme.GravitPitch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private val CinemaGlass = Color(0xD2121214)
private val CinemaChipFill = Color(0xFF242426)
private val CinemaBorder = Color(0x2EFFFFFF)
private val CinemaBorderSubtle = Color(0x18FFFFFF)
private val CinemaInk = Color(0xFFF5F5F7)
private val CinemaInkMuted = Color(0xFFA1A1A6)

private enum class ActiveGestureMode {
    NONE, SEEK, BRIGHTNESS, VOLUME, SPEED_2F, ZOOM_PAN, LONG_PRESS_2X
}

@androidx.annotation.OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    player: Player,
    title: String,
    isPlaying: Boolean,
    currentPositionMs: Long,
    durationMs: Long,
    playbackSpeed: Float,
    decoderMode: DecoderMode,
    aspectMode: AspectMode,
    settings: PlayerSettings,
    brightnessNormalized: Float,
    volumePercent: Int,
    activeSubtitleText: String?,
    abLoop: ABLoopState,
    sleepTimerRemainingSec: Int?,
    screenOrientationMode: ScreenOrientationMode = ScreenOrientationMode.AUTO,
    videoRotationDeg: Int,
    mirrorHorizontal: Boolean,
    flipVertical: Boolean = false,
    muted: Boolean = false,
    videoTrackOff: Boolean = false,
    backgroundPlayEnabled: Boolean,
    bookmarks: List<VideoBookmark> = emptyList(),
    isInPipMode: Boolean,
    hasNext: Boolean,
    hasPrev: Boolean,
    isBuffering: Boolean = false,
    isEnded: Boolean = false,
    videoWidth: Int = 0,
    videoHeight: Int = 0,
    videoUnappliedRotationDeg: Int = 0,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onStepFrame: (Int) -> Unit,
    onChangeSpeed: (Float) -> Unit,
    onCycleDecoder: () -> Unit,
    onCycleAspect: () -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onVolumePercentChange: (Int) -> Unit,
    onJumpSubtitleCue: (Int) -> Unit,
    onSubtitleBottomPaddingChange: (Float) -> Unit,
    onSubtitleTextSizeChange: (Float) -> Unit = {},
    onToggleRemainingTime: () -> Unit,
    onLockChanged: (Boolean) -> Unit = {},
    onShowToast: (String) -> Unit = {},
    onEnterPip: () -> Unit,
    onCaptureSnapshot: () -> Unit,
    onToggleBackgroundPlay: () -> Unit,
    onToggleMute: () -> Unit = {},
    onToggleNightMode: () -> Unit = {},
    onToggleMirror: () -> Unit = {},
    onToggleFlipVertical: () -> Unit = {},
    onToggleVideoTrackOff: () -> Unit = {},
    onRotateVideo: () -> Unit = {},
    onToggleAutoRotateToVideo: () -> Unit = {},
    onToggleScreenOrientation: () -> ScreenOrientationMode = { ScreenOrientationMode.AUTO },
    onCycleScreenOrientation: () -> ScreenOrientationMode = { ScreenOrientationMode.AUTO },
    onReplay: () -> Unit = {},
    onCycleSleepTimer: () -> Int? = { null },
    onCycleLoop: () -> Unit = {},
    onToggleShuffle: () -> Unit = {},
    onToggleAbRepeat: () -> Unit = {},
    onAddBookmark: () -> Unit = {},
    onOpenQueueSheet: () -> Unit = {},
    onOpenMediaInfo: () -> Unit = {},
    onOpenAudioSheet: () -> Unit,
    onOpenSubtitleSheet: () -> Unit,
    onOpenToolsSheet: () -> Unit,
    onPrevVideo: () -> Unit,
    onNextVideo: () -> Unit,
    jamAvailable: Boolean = false,
    jamSessionState: JamSessionState = JamSessionState(),
    jamChatMessages: List<JamChatMessage> = emptyList(),
    jamFloatingReactions: List<JamFloatingReaction> = emptyList(),
    onOpenJamSheet: () -> Unit = {},
    onSendJamChat: (String) -> Unit = {},
    onSendJamReaction: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val xdpi = context.resources.displayMetrics.xdpi
    val haptic = LocalHapticFeedback.current
    val reduceMotion = rememberReduceMotion()
    val touchSlopPx = remember(context) { ViewConfiguration.get(context).scaledTouchSlop.toFloat() }
    val longPressTimeoutMs = remember { ViewConfiguration.getLongPressTimeout().toLong() }
    val scope = rememberCoroutineScope()

    var controlsVisible by remember { mutableStateOf(true) }
    var isLocked by remember { mutableStateOf(false) }
    var showUnlockButton by remember { mutableStateOf(false) }
    var showQuickTools by remember { mutableStateOf(false) }
    var showSpeedPicker by remember { mutableStateOf(false) }
    var showJamChat by remember { mutableStateOf(false) }
    var lastSeenJamChatCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(jamSessionState.active) {
        if (!jamSessionState.active) {
            showJamChat = false
            lastSeenJamChatCount = 0
        }
    }
    LaunchedEffect(showJamChat, jamChatMessages.size) {
        if (showJamChat) {
            lastSeenJamChatCount = jamChatMessages.size
        }
    }
    var modeToastText by remember { mutableStateOf<String?>(null) }
    var modeToastJob by remember { mutableStateOf<Job?>(null) }
    var containerSize by remember { mutableStateOf(IntSize(1920, 1080)) }

    fun showModeToast(msg: String) {
        modeToastText = msg
        modeToastJob?.cancel()
        modeToastJob = scope.launch {
            delay(1200L)
            modeToastText = null
        }
    }

    var targetZoomScale by remember { mutableFloatStateOf(1f) }
    val animatedZoomScale by animateFloatAsState(
        targetValue = targetZoomScale,
        animationSpec = GravitMotion.adaptiveSpring(reduceMotion),
        label = "zoomSpring"
    )
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    val animatedRotation by animateFloatAsState(
        targetValue = videoRotationDeg.toFloat(),
        animationSpec = if (reduceMotion) snap() else GravitMotion.sheetSpring(),
        label = "rotationSpring"
    )

    var activeMode by remember { mutableStateOf(ActiveGestureMode.NONE) }
    var seekPreviewMs by remember { mutableLongStateOf(0L) }
    var seekDeltaMs by remember { mutableLongStateOf(0L) }
    var isScrubbingBar by remember { mutableStateOf(false) }
    var scrubBarTargetMs by remember { mutableLongStateOf(0L) }
    var boostHintShown by remember { mutableStateOf(false) }
    var subtitleSizeHudSp by remember { mutableStateOf<Float?>(null) }
    var subtitleSizeHudJob by remember { mutableStateOf<Job?>(null) }

    var tapFeedbackZone by remember { mutableStateOf(TapZone.NONE) }
    var tapFeedbackCumulativeSec by remember { mutableIntStateOf(0) }
    var tapFeedbackJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(controlsVisible, isPlaying, activeMode, isScrubbingBar, showQuickTools, showSpeedPicker, settings.autoHideDelayMs) {
        if (!controlsVisible || isLocked) {
            showQuickTools = false
            showSpeedPicker = false
        }
        if (controlsVisible && isPlaying && activeMode == ActiveGestureMode.NONE && !isScrubbingBar && !showQuickTools && !showSpeedPicker) {
            delay(settings.autoHideDelayMs.toLong().coerceAtLeast(1000L))
            controlsVisible = false
            showQuickTools = false
            showSpeedPicker = false
        }
    }

    LaunchedEffect(showUnlockButton) {
        if (showUnlockButton) {
            delay(2500L)
            showUnlockButton = false
        }
    }

    fun triggerTapSeek(zone: TapZone) {
        val stepSec = settings.doubleTapSeekSeconds
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        when (zone) {
            TapZone.REWIND -> {
                onSeekBy(-stepSec * 1000L)
                tapFeedbackCumulativeSec = if (tapFeedbackZone == TapZone.REWIND) {
                    tapFeedbackCumulativeSec + stepSec
                } else stepSec
            }
            TapZone.FAST_FORWARD -> {
                onSeekBy(stepSec * 1000L)
                tapFeedbackCumulativeSec = if (tapFeedbackZone == TapZone.FAST_FORWARD) {
                    tapFeedbackCumulativeSec + stepSec
                } else stepSec
            }
            TapZone.PLAY_PAUSE -> {
                onTogglePlayPause()
                tapFeedbackCumulativeSec = 0
            }
            TapZone.NONE -> return
        }
        tapFeedbackZone = zone
        tapFeedbackJob?.cancel()
        tapFeedbackJob = scope.launch {
            delay(GestureEngine.TAP_SEEK_RESET_MS)
            tapFeedbackZone = TapZone.NONE
            tapFeedbackCumulativeSec = 0
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(GravitPitch)
            .onSizeChanged { containerSize = it }
    ) {
        // Subtle ambient edge glow behind letterboxed canvas when enabled
        if (settings.ambientGlowEnabled && !isInPipMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(Color.White.copy(alpha = 0.05f), GravitPitch)
                        )
                    )
            )
        }

        // 1. Video Surface with spring-animated zoom, rubber-band pan, and rotation-optimized TextureView
        val targetAspectRatio: Float? = when (aspectMode) {
            AspectMode.RATIO_16_9 -> 16f / 9f
            AspectMode.RATIO_4_3 -> 4f / 3f
            AspectMode.RATIO_21_9 -> 21f / 9f
            else -> null
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val (targetBoxW, targetBoxH) = GestureEngine.computeRotatedVideoBounds(
                containerW = maxWidth.value,
                containerH = maxHeight.value,
                rotationDeg = videoRotationDeg,
                targetAspectRatio = targetAspectRatio
            )
            val animBoxW by animateDpAsState(
                targetValue = targetBoxW.dp,
                animationSpec = if (reduceMotion) snap() else GravitMotion.uiSpring(),
                label = "videoBoxW"
            )
            val animBoxH by animateDpAsState(
                targetValue = targetBoxH.dp,
                animationSpec = if (reduceMotion) snap() else GravitMotion.uiSpring(),
                label = "videoBoxH"
            )

            Box(
                modifier = Modifier
                    .requiredSize(width = animBoxW, height = animBoxH)
                    .graphicsLayer {
                        scaleX = animatedZoomScale * (if (mirrorHorizontal) -1f else 1f)
                        scaleY = animatedZoomScale * (if (flipVertical) -1f else 1f)
                        translationX = panOffset.x
                        translationY = panOffset.y
                        rotationZ = animatedRotation
                    }
            ) {
                AndroidView(
                    factory = { ctx ->
                        (LayoutInflater.from(ctx).inflate(R.layout.playx_player_view, null, false) as PlayerView).apply {
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            this.player = player
                        }
                    },
                    update = { view ->
                        if (view.player !== player) view.player = player
                        view.resizeMode = when (aspectMode) {
                            AspectMode.FIT, AspectMode.ORIGINAL -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                            AspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            AspectMode.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                            AspectMode.RATIO_16_9,
                            AspectMode.RATIO_4_3,
                            AspectMode.RATIO_21_9 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (videoTrackOff) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(GravitPitch.copy(alpha = 0.96f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        GravitGlassSurface(shape = CircleShape, fillColor = CinemaGlass, borderColor = CinemaBorder) {
                            Icon(
                                Icons.Default.MusicNote,
                                contentDescription = "Audio-Only Mode",
                                tint = CinemaInk,
                                modifier = Modifier.padding(24.dp).size(40.dp)
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(title, color = CinemaInk, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(3.dp))
                        Text("AUDIO-ONLY MODE", style = GravitMonoStyle, color = CinemaInkMuted, fontSize = 11.5.sp)
                    }
                }
            }
        }

        // 2. Night Mode Warm Blue-Light Filter
        if (settings.nightModeEnabled) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFFFF8C1A).copy(alpha = settings.nightModeStrength.coerceIn(0.05f, 0.65f)))
            )
        }

        // 3. MX-Engine + GRAVIT Fluid Gesture Layer
        if (!isInPipMode) {
            var firstTapTimeMs by remember { mutableLongStateOf(0L) }
            var lastTapX by remember { mutableFloatStateOf(0f) }
            var doubleTapTriggered by remember { mutableStateOf(false) }
            var singleTapJob by remember { mutableStateOf<Job?>(null) }

            val latestIsLocked by rememberUpdatedState(isLocked)
            val latestIsPlaying by rememberUpdatedState(isPlaying)
            val latestSettings by rememberUpdatedState(settings)
            val latestBrightness by rememberUpdatedState(brightnessNormalized)
            val latestVolume by rememberUpdatedState(volumePercent)
            val latestSpeed by rememberUpdatedState(playbackSpeed)
            val latestDurationMs by rememberUpdatedState(durationMs)
            val latestOnSeekTo by rememberUpdatedState(onSeekTo)
            val latestOnBrightnessChange by rememberUpdatedState(onBrightnessChange)
            val latestOnVolumePercentChange by rememberUpdatedState(onVolumePercentChange)
            val latestOnChangeSpeed by rememberUpdatedState(onChangeSpeed)
            val latestOnShowToast by rememberUpdatedState(onShowToast)
            val latestTriggerTapSeek by rememberUpdatedState(::triggerTapSeek)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(player) {
                        awaitEachGesture {
                            val firstDown = awaitFirstDown(requireUnconsumed = false)
                            val startPos = firstDown.position
                            var totalDx = 0f
                            var totalDy = 0f
                            var longPressStepDx = 0f
                            var lastLiveSeekAtMs = 0L
                            var mode = ActiveGestureMode.NONE
                            val startBrightness = latestBrightness
                            val startVolume = latestVolume
                            val startSpeed = latestSpeed
                            var activeLongPressSpeed = latestSettings.longPressFastSpeed
                            val startPosMs = player.currentPosition
                            var movedBeyondSlop = false
                            var boostedCrossingTriggered = startVolume >= 100

                            val longPressJob = if (!latestIsLocked && latestIsPlaying && (latestSettings.gestureFlags and GestureFlags.LONG_PRESS_FAST_SPEED) != 0) {
                                scope.launch {
                                    delay(longPressTimeoutMs)
                                    if (!movedBeyondSlop && mode == ActiveGestureMode.NONE) {
                                        mode = ActiveGestureMode.LONG_PRESS_2X
                                        activeMode = mode
                                        activeLongPressSpeed = latestSettings.longPressFastSpeed
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        latestOnChangeSpeed(activeLongPressSpeed)
                                    }
                                }
                            } else null

                            var maxPointers = 1
                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val changes = event.changes
                                    val pressedCount = changes.count { it.pressed }
                                    if (pressedCount > maxPointers) maxPointers = pressedCount

                                    if (pressedCount == 0) {
                                        longPressJob?.cancel()
                                        if (mode == ActiveGestureMode.LONG_PRESS_2X) {
                                            latestOnChangeSpeed(startSpeed)
                                        } else if (mode == ActiveGestureMode.SEEK) {
                                            latestOnSeekTo(seekPreviewMs)
                                        } else if (mode == ActiveGestureMode.ZOOM_PAN) {
                                            val maxPanX = (containerSize.width * (targetZoomScale - 1f) * 0.5f).coerceAtLeast(0f)
                                            val maxPanY = (containerSize.height * (targetZoomScale - 1f) * 0.5f).coerceAtLeast(0f)
                                            panOffset = Offset(
                                                panOffset.x.coerceIn(-maxPanX, maxPanX),
                                                panOffset.y.coerceIn(-maxPanY, maxPanY)
                                            )
                                        } else if (mode == ActiveGestureMode.NONE && !movedBeyondSlop) {
                                            val now = System.currentTimeMillis()
                                            val curFlags = latestSettings.gestureFlags
                                            if (latestIsLocked) {
                                                showUnlockButton = !showUnlockButton
                                            } else if (!GestureEngine.shouldWaitForDoubleTap(curFlags)) {
                                                controlsVisible = !controlsVisible
                                            } else if (now - firstTapTimeMs <= GestureEngine.DOUBLE_TAP_WINDOW_MS &&
                                                abs(startPos.x - lastTapX) < containerSize.width * 0.35f
                                            ) {
                                                doubleTapTriggered = true
                                                singleTapJob?.cancel()
                                                if ((curFlags and GestureFlags.DOUBLE_TAP_ZOOM) != 0) {
                                                    val next = GestureEngine.computeDoubleTapZoomPan(
                                                        tapX = startPos.x,
                                                        tapY = startPos.y,
                                                        widthPx = containerSize.width.toFloat(),
                                                        heightPx = containerSize.height.toFloat(),
                                                        currentZoom = targetZoomScale,
                                                        currentPanX = panOffset.x,
                                                        currentPanY = panOffset.y
                                                    )
                                                    targetZoomScale = next.zoom
                                                    panOffset = Offset(next.panX, next.panY)
                                                } else {
                                                    val zone = GestureEngine.classifyDoubleTapZone(
                                                        curFlags,
                                                        containerSize.width.toFloat(),
                                                        startPos.x
                                                    )
                                                    if (zone != TapZone.NONE) {
                                                        latestTriggerTapSeek(zone)
                                                    }
                                                }
                                            } else {
                                                firstTapTimeMs = now
                                                lastTapX = startPos.x
                                                doubleTapTriggered = false
                                                singleTapJob?.cancel()
                                                singleTapJob = scope.launch {
                                                    delay(GestureEngine.DOUBLE_TAP_WINDOW_MS)
                                                    if (!doubleTapTriggered) {
                                                        if (showQuickTools || showSpeedPicker) {
                                                            showQuickTools = false
                                                            showSpeedPicker = false
                                                        } else {
                                                            controlsVisible = !controlsVisible
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        activeMode = ActiveGestureMode.NONE
                                        break
                                    }

                                    if (latestIsLocked) {
                                        changes.forEach { it.consume() }
                                        continue
                                    }

                                    if (pressedCount >= 2) {
                                        longPressJob?.cancel()
                                        val zoomChange = event.calculateZoom()
                                        val panChange = event.calculatePan()
                                        val centroid = event.calculateCentroid(useCurrent = true)
                                        val prevCentroid = event.calculateCentroid(useCurrent = false)
                                        val cDy = prevCentroid.y - centroid.y

                                        if (mode == ActiveGestureMode.NONE) {
                                            movedBeyondSlop = true
                                            totalDy += cDy
                                            if (abs(zoomChange - 1f) > 0.04f &&
                                                (latestSettings.gestureFlags and (GestureFlags.ZOOM or GestureFlags.ZOOM_PAN)) != 0
                                            ) {
                                                mode = ActiveGestureMode.ZOOM_PAN
                                                activeMode = mode
                                            } else if (abs(totalDy) > touchSlopPx &&
                                                (latestSettings.gestureFlags and GestureFlags.PLAYBACK_SPEED) != 0
                                            ) {
                                                mode = ActiveGestureMode.SPEED_2F
                                                activeMode = mode
                                                totalDy = 0f
                                            }
                                        }

                                        when (mode) {
                                            ActiveGestureMode.ZOOM_PAN -> {
                                                targetZoomScale = GestureEngine.clampZoom(targetZoomScale * zoomChange)
                                                if (targetZoomScale <= 1.01f) {
                                                    panOffset = Offset.Zero
                                                } else {
                                                    val maxPanX = (containerSize.width * (targetZoomScale - 1f) * 0.5f)
                                                    val maxPanY = (containerSize.height * (targetZoomScale - 1f) * 0.5f)
                                                    val rawX = panOffset.x + panChange.x
                                                    val rawY = panOffset.y + panChange.y
                                                    val rx = if (abs(rawX) > maxPanX) {
                                                        val sign = if (rawX >= 0f) 1f else -1f
                                                        sign * (maxPanX + GravitMotion.rubberband(abs(rawX) - maxPanX, containerSize.width.toFloat()))
                                                    } else rawX
                                                    val ry = if (abs(rawY) > maxPanY) {
                                                        val sign = if (rawY >= 0f) 1f else -1f
                                                        sign * (maxPanY + GravitMotion.rubberband(abs(rawY) - maxPanY, containerSize.height.toFloat()))
                                                    } else rawY
                                                    panOffset = Offset(rx, ry)
                                                }
                                                changes.forEach { it.consume() }
                                            }
                                            ActiveGestureMode.SPEED_2F -> {
                                                totalDy += cDy
                                                val newSpeed = GestureEngine.computeTwoFingerSpeed(startSpeed, totalDy, density)
                                                latestOnChangeSpeed(newSpeed)
                                                changes.forEach { it.consume() }
                                            }
                                            else -> {}
                                        }
                                    } else if (maxPointers == 1 && mode == ActiveGestureMode.LONG_PRESS_2X) {
                                        val p = changes.first()
                                        val stepDx = p.position.x - p.previousPosition.x
                                        longPressStepDx += stepDx
                                        if (abs(longPressStepDx) >= touchSlopPx) {
                                            val dir = if (longPressStepDx > 0f) 1 else -1
                                            longPressStepDx = 0f
                                            val nextSpeed = GestureEngine.stepLongPressSpeed(activeLongPressSpeed, dir)
                                            if (nextSpeed != activeLongPressSpeed) {
                                                activeLongPressSpeed = nextSpeed
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                latestOnChangeSpeed(activeLongPressSpeed)
                                            }
                                        }
                                        p.consume()
                                    } else if (maxPointers == 1) {
                                        val p = changes.first()
                                        val stepDx = p.position.x - p.previousPosition.x
                                        val stepDy = p.position.y - p.previousPosition.y
                                        totalDx += stepDx
                                        totalDy += stepDy

                                        if (mode == ActiveGestureMode.NONE) {
                                            val dir = GestureEngine.classifyDirection(totalDx, totalDy, touchSlopPx)
                                            if (dir != SwipeDirection.NONE) {
                                                movedBeyondSlop = true
                                                longPressJob?.cancel()
                                                mode = when (dir) {
                                                    SwipeDirection.LEFT, SwipeDirection.RIGHT -> {
                                                        if ((latestSettings.gestureFlags and GestureFlags.SEEK) != 0) {
                                                            seekPreviewMs = startPosMs
                                                            seekDeltaMs = 0L
                                                            totalDx = 0f
                                                            totalDy = 0f
                                                            ActiveGestureMode.SEEK
                                                        } else ActiveGestureMode.NONE
                                                    }
                                                    SwipeDirection.UP, SwipeDirection.DOWN -> {
                                                        when (GestureEngine.classifyVerticalTarget(
                                                            startPos.x,
                                                            containerSize.width.toFloat(),
                                                            latestSettings.gestureFlags
                                                        )) {
                                                            VerticalTarget.BRIGHTNESS -> {
                                                                totalDx = 0f
                                                                totalDy = 0f
                                                                ActiveGestureMode.BRIGHTNESS
                                                            }
                                                            VerticalTarget.VOLUME -> {
                                                                totalDx = 0f
                                                                totalDy = 0f
                                                                ActiveGestureMode.VOLUME
                                                            }
                                                            null -> ActiveGestureMode.NONE
                                                        }
                                                    }
                                                    SwipeDirection.NONE -> ActiveGestureMode.NONE
                                                }
                                                activeMode = mode
                                            }
                                        }

                                        when (mode) {
                                            ActiveGestureMode.SEEK -> {
                                                val delta = GestureEngine.computeHorizontalSeekDeltaMs(
                                                    totalDx,
                                                    xdpi,
                                                    latestSettings.dragSeekSpeedSecPerCm
                                                )
                                                val maxDur = latestDurationMs.coerceAtLeast(1L)
                                                val target = (startPosMs + delta).coerceIn(0L, maxDur)
                                                seekPreviewMs = target
                                                seekDeltaMs = target - startPosMs
                                                val nowMs = System.currentTimeMillis()
                                                if (nowMs - lastLiveSeekAtMs >= 150L) {
                                                    lastLiveSeekAtMs = nowMs
                                                    latestOnSeekTo(target)
                                                }
                                                p.consume()
                                            }
                                            ActiveGestureMode.BRIGHTNESS -> {
                                                val normDelta = GestureEngine.computeVerticalFloatDelta(
                                                    -totalDy,
                                                    density,
                                                    containerSize.height.toFloat()
                                                )
                                                latestOnBrightnessChange((startBrightness + normDelta).coerceIn(0f, 1f))
                                                p.consume()
                                            }
                                            ActiveGestureMode.VOLUME -> {
                                                val maxVol = if (latestSettings.audioBoostEnabled) 200 else 100
                                                val volDelta = (GestureEngine.computeVerticalFloatDelta(
                                                    -totalDy,
                                                    density,
                                                    containerSize.height.toFloat()
                                                ) * 100f).roundToInt()
                                                var nextVol = (startVolume + volDelta).coerceIn(0, maxVol)
                                                if (startVolume < 100 && nextVol > 100 && latestSettings.audioBoostEnabled) {
                                                    nextVol = 100
                                                    if (!boostHintShown) {
                                                        boostHintShown = true
                                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                        latestOnShowToast("Drag up again for software boost (up to 200%)")
                                                    }
                                                } else if (nextVol > 100 && !boostedCrossingTriggered) {
                                                    boostedCrossingTriggered = true
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                }
                                                latestOnVolumePercentChange(nextVol)
                                                p.consume()
                                            }
                                            else -> {}
                                        }
                                    }
                                }
                            } finally {
                                longPressJob?.cancel()
                                activeMode = ActiveGestureMode.NONE
                            }
                        }
                    }
            )
        }

        // 4. Subtitle Overlay (with 0.6 cm scroll, press move, pinch 16-60 sp)
        val effectiveBottomPadding by animateDpAsState(
            targetValue = when {
                isInPipMode -> 8.dp
                controlsVisible && !isLocked -> (settings.subtitleStyle.bottomPaddingDp + 132f).dp
                else -> settings.subtitleStyle.bottomPaddingDp.dp
            },
            animationSpec = GravitMotion.adaptiveSpring(reduceMotion),
            label = "subtitleBottomOffset"
        )

        AnimatedVisibility(
            visible = !activeSubtitleText.isNullOrBlank(),
            enter = fadeIn(GravitMotion.adaptiveSpring(reduceMotion)),
            exit = if (settings.subtitleStyle.fadeOut && !reduceMotion) fadeOut(GravitMotion.uiSpring()) else fadeOut(snap()),
            modifier = Modifier.align(
                when (settings.subtitleStyle.alignment) {
                    SubtitleAlignment.LEFT -> Alignment.BottomStart
                    SubtitleAlignment.CENTER -> Alignment.BottomCenter
                    SubtitleAlignment.RIGHT -> Alignment.BottomEnd
                }
            )
        ) {
            val subStyle = settings.subtitleStyle
            val textAlign = when (subStyle.alignment) {
                SubtitleAlignment.LEFT -> TextAlign.Start
                SubtitleAlignment.CENTER -> TextAlign.Center
                SubtitleAlignment.RIGHT -> TextAlign.End
            }
            val subScrollEnabled = (settings.gestureFlags and GestureFlags.SUBTITLE_SCROLL) != 0
            val subUpDownEnabled = (settings.gestureFlags and GestureFlags.SUBTITLE_UP_DOWN) != 0
            val subZoomEnabled = (settings.gestureFlags and GestureFlags.SUBTITLE_ZOOM) != 0
            var subPressed by remember { mutableStateOf(false) }
            val maxPadDp = (containerSize.height / density * 0.8f).coerceAtLeast(180f)

            Box(
                modifier = Modifier
                    .padding(start = 24.dp, end = 24.dp, bottom = effectiveBottomPadding)
                    .then(
                        if (!isLocked && !isInPipMode && (subScrollEnabled || subUpDownEnabled || subZoomEnabled)) {
                            Modifier.pointerInput(subScrollEnabled, subUpDownEnabled, subZoomEnabled, subStyle.bottomPaddingDp, subStyle.textSizeSp, maxPadDp) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    if (subUpDownEnabled) subPressed = true
                                    var dragX = 0f
                                    var dragY = 0f
                                    val startPad = subStyle.bottomPaddingDp
                                    var liveSizeSp = subStyle.textSizeSp
                                    var subMode = 0

                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val pressed = event.changes.count { it.pressed }
                                        if (pressed == 0) {
                                            subPressed = false
                                            if (subMode == 2 && subScrollEnabled) {
                                                val step = GestureEngine.subtitleScrollStep(dragX, xdpi)
                                                if (step != 0) onJumpSubtitleCue(step)
                                            }
                                            break
                                        }
                                        if (pressed >= 2 && subZoomEnabled) {
                                            val zoom = event.calculateZoom()
                                            if (abs(zoom - 1f) > 0.005f || subMode == 3) {
                                                subMode = 3
                                                liveSizeSp = GestureEngine.clampSubtitleTextSizeSp(liveSizeSp * zoom)
                                                onSubtitleTextSizeChange(liveSizeSp)
                                                subtitleSizeHudSp = liveSizeSp
                                                subtitleSizeHudJob?.cancel()
                                                subtitleSizeHudJob = scope.launch {
                                                    delay(900L)
                                                    subtitleSizeHudSp = null
                                                }
                                                event.changes.forEach { it.consume() }
                                            }
                                        } else if (pressed == 1 && subMode != 3) {
                                            val c = event.changes.first()
                                            val dx = c.position.x - c.previousPosition.x
                                            val dy = c.position.y - c.previousPosition.y
                                            dragX += dx
                                            dragY += dy
                                            if (subMode == 0) {
                                                val dir = GestureEngine.classifyDirection(dragX, dragY, touchSlopPx * 0.6f)
                                                when (dir) {
                                                    SwipeDirection.UP, SwipeDirection.DOWN -> if (subUpDownEnabled) subMode = 1
                                                    SwipeDirection.LEFT, SwipeDirection.RIGHT -> if (subScrollEnabled) subMode = 2
                                                    SwipeDirection.NONE -> {}
                                                }
                                            }
                                            if (subMode == 1) {
                                                val nextPad = (startPad - (dragY / density)).coerceIn(0f, maxPadDp)
                                                onSubtitleBottomPaddingChange(nextPad)
                                                c.consume()
                                            } else if (subMode == 2) {
                                                c.consume()
                                            }
                                        }
                                    }
                                }
                            }
                        } else Modifier
                    )
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        when {
                            subPressed -> Color(0x60DDDDDD)
                            subStyle.backgroundEnabled -> Color(0xB00A0A0F)
                            else -> Color.Transparent
                        }
                    )
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(
                    text = activeSubtitleText.orEmpty(),
                    textAlign = textAlign,
                    style = TextStyle(
                        color = Color(subStyle.textColorArgb),
                        fontSize = if (isInPipMode) 11.sp else (subStyle.textSizeSp * subStyle.scale.coerceIn(0.5f, 5.5f)).sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = if (isInPipMode) 14.sp else ((subStyle.textSizeSp * subStyle.scale.coerceIn(0.5f, 5.5f)) * 1.28f).sp,
                        shadow = if (subStyle.borderEnabled) {
                            Shadow(color = Color.Black, offset = Offset(1f, 1f), blurRadius = 4f)
                        } else null
                    )
                )
            }
        }

        // 5. GRAVIT Glass Gesture Feedback HUDs
        if (!isInPipMode) {
            AnimatedVisibility(
                visible = modeToastText != null && activeMode == ActiveGestureMode.NONE,
                enter = fadeIn(GravitMotion.adaptiveSpring(reduceMotion)),
                exit = fadeOut(GravitMotion.adaptiveSpring(reduceMotion)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .displayCutoutPadding()
                    .padding(top = if (controlsVisible && !isLocked) 76.dp else 18.dp)
            ) {
                GravitGlassSurface(
                    shape = CircleShape,
                    fillColor = CinemaGlass,
                    borderColor = CinemaBorder
                ) {
                    Text(
                        text = modeToastText.orEmpty(),
                        style = GravitMotion.TabularStyle,
                        color = CinemaInk,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
                    )
                }
            }

            subtitleSizeHudSp?.let { sp ->
                GravitGlassSurface(
                    shape = CircleShape,
                    fillColor = CinemaGlass,
                    borderColor = CinemaBorder,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = if (controlsVisible && !isLocked) 76.dp else 18.dp)
                ) {
                    Text(
                        "Subtitle ${sp.roundToInt()} sp",
                        style = GravitMotion.TabularStyle,
                        color = CinemaInk,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }

            if (activeMode == ActiveGestureMode.BRIGHTNESS) {
                GravitVerticalHudPill(
                    icon = Icons.Default.BrightnessHigh,
                    label = "${(brightnessNormalized * 100).roundToInt()}%",
                    progress = brightnessNormalized,
                    accent = CinemaInk,
                    reduceMotion = reduceMotion,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 24.dp)
                )
            }

            if (activeMode == ActiveGestureMode.VOLUME) {
                val isBoost = volumePercent > 100
                GravitVerticalHudPill(
                    icon = Icons.AutoMirrored.Filled.VolumeUp,
                    label = if (isBoost) "$volumePercent% Boost" else "$volumePercent%",
                    progress = (volumePercent / 200f).coerceIn(0f, 1f),
                    accent = CinemaInk,
                    reduceMotion = reduceMotion,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 24.dp)
                )
            }

            if (activeMode == ActiveGestureMode.SEEK) {
                val safeDur = durationMs.coerceAtLeast(1L).toFloat()
                val seekFrac = (seekPreviewMs / safeDur).coerceIn(0f, 1f)
                GravitGlassSurface(
                    shape = RoundedCornerShape(22.dp),
                    fillColor = CinemaGlass,
                    borderColor = CinemaBorder,
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(min = 188.dp)
                            .padding(horizontal = 24.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            formatTimeMs(seekPreviewMs),
                            style = GravitMotion.TabularStyle,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = CinemaInk
                        )
                        val sign = if (seekDeltaMs >= 0) "+" else "-"
                        Text(
                            "$sign${formatTimeMs(abs(seekDeltaMs))}",
                            style = GravitMotion.TabularStyle,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = CinemaInkMuted
                        )
                        Spacer(Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .width(148.dp)
                                .height(3.5.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.22f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(seekFrac)
                                    .clip(CircleShape)
                                    .background(CinemaInk)
                            )
                        }
                    }
                }
            }

            if (isBuffering && activeMode == ActiveGestureMode.NONE && !videoTrackOff) {
                GravitGlassSurface(
                    shape = CircleShape,
                    fillColor = CinemaGlass,
                    borderColor = CinemaBorder,
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            color = CinemaInk,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            "BUFFERING",
                            style = GravitMonoStyle,
                            fontSize = 11.sp,
                            color = CinemaInk
                        )
                    }
                }
            }

            if (isEnded && !isBuffering && activeMode == ActiveGestureMode.NONE) {
                GravitGlassSurface(
                    shape = RoundedCornerShape(22.dp),
                    fillColor = CinemaGlass,
                    borderColor = CinemaBorder,
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(CinemaInk)
                                .gravitPressScale(pressedScale = 0.94f, enableHaptic = true, onClick = onReplay)
                                .padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.Replay, contentDescription = "Replay", tint = Color.Black, modifier = Modifier.size(16.dp))
                            Text("Replay", color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (hasNext) {
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(CinemaChipFill)
                                    .border(0.75.dp, CinemaBorder, CircleShape)
                                    .gravitPressScale(pressedScale = 0.94f, enableHaptic = true, onClick = onNextVideo)
                                    .padding(horizontal = 16.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.SkipNext, contentDescription = "Next Video", tint = CinemaInk, modifier = Modifier.size(16.dp))
                                Text("Next", color = CinemaInk, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            if (activeMode == ActiveGestureMode.LONG_PRESS_2X || activeMode == ActiveGestureMode.SPEED_2F) {
                GravitGlassSurface(
                    shape = CircleShape,
                    fillColor = CinemaGlass,
                    borderColor = CinemaBorder,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = if (controlsVisible && !isLocked) 76.dp else 18.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.FastForward, contentDescription = null, tint = CinemaInk, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            String.format("%.2fx", playbackSpeed),
                            style = GravitMotion.TabularStyle,
                            color = CinemaInk,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                    }
                }
            }

            // Zoom Pill indicator when zoomed > 1.02x or < 0.98x
            if (abs(targetZoomScale - 1f) > 0.02f && !controlsVisible && activeMode == ActiveGestureMode.NONE) {
                GravitGlassSurface(
                    shape = CircleShape,
                    fillColor = CinemaGlass,
                    borderColor = CinemaBorder,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(top = 18.dp, end = 16.dp)
                        .gravitPressScale(pressedScale = 0.94f, enableHaptic = true) {
                            targetZoomScale = 1f
                            panOffset = Offset.Zero
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.ZoomIn, contentDescription = null, tint = CinemaInk, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            "${(targetZoomScale * 100).roundToInt()}% · Reset",
                            style = GravitMotion.TabularStyle,
                            fontSize = 11.5.sp,
                            color = CinemaInk
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = tapFeedbackZone != TapZone.NONE,
                enter = if (reduceMotion) fadeIn(snap()) else scaleIn(initialScale = 0.88f, animationSpec = GravitMotion.microSpring()) + fadeIn(),
                exit = if (reduceMotion) fadeOut(snap()) else scaleOut(targetScale = 0.92f, animationSpec = GravitMotion.microSpring()) + fadeOut(),
                modifier = Modifier
                    .align(
                        when (tapFeedbackZone) {
                            TapZone.REWIND -> Alignment.CenterStart
                            TapZone.FAST_FORWARD -> Alignment.CenterEnd
                            else -> Alignment.Center
                        }
                    )
                    .padding(horizontal = 36.dp)
            ) {
                GravitGlassSurface(shape = CircleShape, fillColor = CinemaGlass, borderColor = CinemaBorder) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = when (tapFeedbackZone) {
                                TapZone.REWIND -> Icons.Default.FastRewind
                                TapZone.FAST_FORWARD -> Icons.Default.FastForward
                                else -> if (isPlaying) Icons.Default.PlayArrow else Icons.Default.Pause
                            },
                            contentDescription = null,
                            tint = CinemaInk
                        )
                        if (tapFeedbackCumulativeSec > 0) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (tapFeedbackZone == TapZone.REWIND) "-${tapFeedbackCumulativeSec}s" else "+${tapFeedbackCumulativeSec}s",
                                style = GravitMotion.TabularStyle,
                                color = CinemaInk,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        // 6. Lock Pill (safe area aware)
        AnimatedVisibility(
            visible = isLocked && showUnlockButton && !isInPipMode,
            enter = if (reduceMotion) fadeIn(snap()) else scaleIn(initialScale = 0.9f, animationSpec = GravitMotion.uiSpring()) + fadeIn(),
            exit = fadeOut(GravitMotion.adaptiveSpring(reduceMotion)),
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .displayCutoutPadding()
                .padding(20.dp)
        ) {
            GravitGlassSurface(
                shape = CircleShape,
                fillColor = CinemaGlass,
                borderColor = CinemaBorder,
                modifier = Modifier.gravitPressScale(enableHaptic = true) {
                    isLocked = false
                    controlsVisible = true
                    onLockChanged(false)
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.LockOpen, contentDescription = "Unlock", tint = CinemaInk, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Tap to Unlock", color = CinemaInk, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // 7. Edge-to-Edge Monochrome Cinema HUD (No Floating Bars, No Center Controls)
        // 6b. GX Jam monochrome participant, chat, reaction & sync HUD overlay
        if (jamSessionState.active && !isInPipMode) {
            JamPlayerOverlayHud(
                sessionState = jamSessionState,
                unreadChatCount = (jamChatMessages.size - lastSeenJamChatCount).coerceAtLeast(0),
                onOpenSecuritySheet = onOpenJamSheet,
                onOpenChat = { showJamChat = !showJamChat },
                onSendReaction = onSendJamReaction,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .displayCutoutPadding()
                    .padding(
                        start = 14.dp,
                        top = if (controlsVisible && !isLocked) 66.dp else 12.dp
                    )
            )

            JamFloatingReactionsOverlay(
                reactions = jamFloatingReactions,
                reduceMotion = reduceMotion,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 20.dp, bottom = 112.dp)
            )
        }

        AnimatedVisibility(
            visible = controlsVisible && !isLocked && !isInPipMode,
            enter = if (reduceMotion) fadeIn(snap()) else fadeIn(GravitMotion.uiSpring()),
            exit = if (reduceMotion) fadeOut(snap()) else fadeOut(GravitMotion.uiSpring()),
            modifier = Modifier.fillMaxSize()
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val wideHud = maxWidth >= 560.dp
                val videoOrient = GestureEngine.classifyVideoOrientation(
                    width = videoWidth,
                    height = videoHeight,
                    unappliedRotationDeg = videoUnappliedRotationDeg,
                    manualRotationDeg = videoRotationDeg
                )

                // Protective edge gradient scrims (full-bleed, zero floating cards)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(132.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.78f), Color.Black.copy(alpha = 0.28f), Color.Transparent)
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(228.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.42f), Color.Black.copy(alpha = 0.88f))
                            )
                        )
                )

                // Scrim behind Quick Controls Popover or Speed Picker
                if (showQuickTools || showSpeedPicker) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = if (showQuickTools) 0.46f else 0.20f))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                showQuickTools = false
                                showSpeedPicker = false
                            }
                    )
                }

                // Top Edge Toolbar (directly over top scrim, no floating pill container)
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .displayCutoutPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val topBtnSize = if (wideHud) 40.dp else 36.dp
                        val topIconSize = if (wideHud) 21.dp else 19.dp
                        GravitHudIconButton(
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            onClick = onBack,
                            buttonSize = topBtnSize,
                            iconSize = topIconSize
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 6.dp)
                        ) {
                            Text(
                                text = title,
                                color = CinemaInk,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = if (wideHud) 16.sp else 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val resLabel = if (videoWidth > 0 && videoHeight > 0) {
                                val minDim = minOf(videoWidth, videoHeight)
                                val orientTag = when (videoOrient) {
                                    VideoOrientation.LANDSCAPE -> "LAND"
                                    VideoOrientation.PORTRAIT -> "PORT"
                                    VideoOrientation.SQUARE -> "1:1"
                                }
                                val tier = when {
                                    minDim >= 2160 -> "4K"
                                    minDim >= 1440 -> "1440p"
                                    minDim >= 1080 -> "1080p"
                                    minDim >= 720 -> "720p"
                                    else -> "${minDim}p"
                                }
                                "$tier · $orientTag"
                            } else null

                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (resLabel != null) {
                                    Text(resLabel, style = GravitMonoStyle, fontSize = 10.sp, color = CinemaInkMuted)
                                }
                                if (screenOrientationMode != ScreenOrientationMode.AUTO) {
                                    Text(screenOrientationMode.label.uppercase(), style = GravitMonoStyle, fontSize = 10.sp, color = CinemaInk)
                                } else if (settings.autoRotateToVideo && videoWidth > 0 && videoHeight > 0) {
                                    Text("SMART ROT", style = GravitMonoStyle, fontSize = 10.sp, color = CinemaInkMuted)
                                }
                                if (videoRotationDeg != 0) {
                                    Text("${videoRotationDeg}°", style = GravitMonoStyle, fontSize = 10.sp, color = CinemaInk)
                                }
                                if (abs(playbackSpeed - 1f) > 0.01f) {
                                    Text(String.format("%.2gx", playbackSpeed), style = GravitMonoStyle, fontSize = 10.sp, color = CinemaInk)
                                }
                                if (abLoop.isActive) Text("A-B", style = GravitMonoStyle, fontSize = 10.sp, color = CinemaInk)
                                if (muted) Text("MUTED", style = GravitMonoStyle, fontSize = 10.sp, color = CinemaInk)
                                if (settings.nightModeEnabled) Text("NIGHT", style = GravitMonoStyle, fontSize = 10.sp, color = CinemaInkMuted)
                                if (backgroundPlayEnabled) Text("BG", style = GravitMonoStyle, fontSize = 10.sp, color = CinemaInkMuted)
                                if (abs(targetZoomScale - 1f) > 0.02f) {
                                    Text("${(targetZoomScale * 100).roundToInt()}%", style = GravitMonoStyle, fontSize = 10.sp, color = CinemaInkMuted)
                                }
                                if (sleepTimerRemainingSec != null) {
                                    Text(
                                        "SLEEP ${sleepTimerRemainingSec / 60}:${String.format("%02d", sleepTimerRemainingSec % 60)}",
                                        style = GravitMonoStyle,
                                        fontSize = 10.sp,
                                        color = CinemaInkMuted
                                    )
                                }
                            }
                        }

                        GravitHudPill(
                            text = decoderMode.label,
                            tint = CinemaInk,
                            onClick = {
                                onCycleDecoder()
                                val all = DecoderMode.entries
                                val next = all[(all.indexOf(decoderMode) + 1) % all.size]
                                showModeToast("Decoder · ${next.label}")
                            }
                        )
                        Spacer(Modifier.width(4.dp))
                        GravitHudIconButton(
                            icon = Icons.Default.Equalizer,
                            contentDescription = "Equalizer",
                            onClick = {
                                showQuickTools = false
                                showSpeedPicker = false
                                onOpenAudioSheet()
                            },
                            buttonSize = topBtnSize,
                            iconSize = topIconSize
                        )
                        if (jamAvailable) {
                            GravitHudIconButton(
                                icon = Icons.Default.Groups,
                                contentDescription = "GX Jam",
                                onClick = {
                                    showQuickTools = false
                                    showSpeedPicker = false
                                    onOpenJamSheet()
                                },
                                buttonSize = topBtnSize,
                                iconSize = topIconSize
                            )
                        }
                        GravitHudIconButton(
                            icon = Icons.Default.ClosedCaption,
                            contentDescription = "Subtitles",
                            onClick = {
                                showQuickTools = false
                                showSpeedPicker = false
                                onOpenSubtitleSheet()
                            },
                            buttonSize = topBtnSize,
                            iconSize = topIconSize
                        )
                        if (wideHud) {
                            GravitHudIconButton(
                                icon = Icons.AutoMirrored.Filled.QueueMusic,
                                contentDescription = "Queue & Bookmarks",
                                onClick = {
                                    showQuickTools = false
                                    showSpeedPicker = false
                                    onOpenQueueSheet()
                                },
                                buttonSize = topBtnSize,
                                iconSize = topIconSize
                            )
                            GravitHudIconButton(
                                icon = Icons.Default.Info,
                                contentDescription = "Properties",
                                onClick = {
                                    showQuickTools = false
                                    showSpeedPicker = false
                                    onOpenMediaInfo()
                                },
                                buttonSize = topBtnSize,
                                iconSize = topIconSize
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .then(
                                    if (showQuickTools) {
                                        Modifier
                                            .background(CinemaChipFill)
                                            .border(0.75.dp, CinemaBorder, CircleShape)
                                    } else {
                                        Modifier
                                    }
                                )
                        ) {
                            GravitHudIconButton(
                                icon = Icons.Default.Tune,
                                contentDescription = "Controls & Menu",
                                onClick = {
                                    showSpeedPicker = false
                                    showQuickTools = !showQuickTools
                                },
                                buttonSize = topBtnSize,
                                iconSize = topIconSize
                            )
                        }
                    }

                    // Categorized Quick Controls Popover
                    AnimatedVisibility(
                        visible = showQuickTools,
                        enter = if (reduceMotion) fadeIn(snap()) else scaleIn(
                            initialScale = 0.94f,
                            animationSpec = GravitMotion.microSpring()
                        ) + fadeIn(GravitMotion.microSpring()),
                        exit = fadeOut(GravitMotion.adaptiveSpring(reduceMotion)),
                        modifier = Modifier
                            .align(Alignment.End)
                            .padding(top = 8.dp, end = 4.dp)
                    ) {
                        GravitGlassSurface(
                            shape = RoundedCornerShape(22.dp),
                            fillColor = Color(0xF5111116),
                            borderColor = CinemaBorder,
                            modifier = Modifier.widthIn(max = 368.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(9.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "CONTROLS",
                                        style = GravitMonoStyle,
                                        fontSize = 10.5.sp,
                                        color = CinemaInkMuted
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        GravitHudPill(text = "-1f", tint = CinemaInk, onClick = { onStepFrame(-1) })
                                        GravitHudPill(text = "+1f", tint = CinemaInk, onClick = { onStepFrame(1) })
                                        GravitHudPill(
                                            text = "All Settings",
                                            tint = CinemaInk,
                                            onClick = {
                                                showQuickTools = false
                                                onOpenToolsSheet()
                                            }
                                        )
                                    }
                                }

                                Box(Modifier.fillMaxWidth().height(0.5.dp).background(CinemaBorderSubtle))

                                Text("SCREEN & PICTURE", style = GravitMonoStyle, fontSize = 9.5.sp, color = CinemaInkMuted)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    QuickToolTile(
                                        label = if (screenOrientationMode == ScreenOrientationMode.AUTO && settings.autoRotateToVideo) {
                                            "Smart"
                                        } else {
                                            screenOrientationMode.label
                                        },
                                        active = screenOrientationMode != ScreenOrientationMode.AUTO || settings.autoRotateToVideo,
                                        icon = Icons.Default.ScreenRotation,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        val next = onCycleScreenOrientation()
                                        showModeToast(
                                            if (next == ScreenOrientationMode.AUTO && settings.autoRotateToVideo) {
                                                "Screen · Smart Video Match"
                                            } else {
                                                "Screen · ${next.label}"
                                            }
                                        )
                                    }
                                    QuickToolTile(
                                        label = if (videoRotationDeg != 0) "${videoRotationDeg}°" else "Rotate",
                                        active = videoRotationDeg != 0,
                                        icon = Icons.AutoMirrored.Filled.RotateRight,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        val nextDeg = (videoRotationDeg + 90) % 360
                                        onRotateVideo()
                                        showModeToast("Video · ${nextDeg}°")
                                    }
                                    QuickToolTile(
                                        label = "Mirror",
                                        active = mirrorHorizontal,
                                        icon = Icons.Default.Flip,
                                        modifier = Modifier.weight(1f),
                                        onClick = onToggleMirror
                                    )
                                    QuickToolTile(
                                        label = "Flip V",
                                        active = flipVertical,
                                        icon = Icons.Default.Flip,
                                        iconRotationDeg = 90f,
                                        modifier = Modifier.weight(1f),
                                        onClick = onToggleFlipVertical
                                    )
                                    QuickToolTile(
                                        label = "Night",
                                        active = settings.nightModeEnabled,
                                        icon = Icons.Default.NightsStay,
                                        modifier = Modifier.weight(1f),
                                        onClick = onToggleNightMode
                                    )
                                }

                                Text("PLAYBACK & TIMING", style = GravitMonoStyle, fontSize = 9.5.sp, color = CinemaInkMuted)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    QuickToolTile(
                                        label = if (abLoop.isActive) "A-B ✓" else if (abLoop.pointAMs != null) "A → B" else "A-B",
                                        active = abLoop.pointAMs != null,
                                        icon = Icons.Default.Repeat,
                                        modifier = Modifier.weight(1f),
                                        onClick = onToggleAbRepeat
                                    )
                                    QuickToolTile(
                                        label = when (settings.loopMode) {
                                            LoopMode.OFF -> "Loop"
                                            LoopMode.ONE -> "Loop 1"
                                            LoopMode.ALL -> "Loop All"
                                        },
                                        active = settings.loopMode != LoopMode.OFF,
                                        icon = if (settings.loopMode == LoopMode.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                                        modifier = Modifier.weight(1f),
                                        onClick = onCycleLoop
                                    )
                                    QuickToolTile(
                                        label = "Shuffle",
                                        active = settings.shuffleEnabled,
                                        icon = Icons.Default.Shuffle,
                                        modifier = Modifier.weight(1f),
                                        onClick = onToggleShuffle
                                    )
                                    QuickToolTile(
                                        label = if (sleepTimerRemainingSec != null) "${(sleepTimerRemainingSec + 59) / 60}m" else "Sleep",
                                        active = sleepTimerRemainingSec != null,
                                        icon = Icons.Default.Timer,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        val mins = onCycleSleepTimer()
                                        showModeToast(if (mins != null) "Sleep · ${mins}m" else "Sleep · Off")
                                    }
                                    QuickToolTile(
                                        label = "Shot",
                                        active = false,
                                        icon = Icons.Default.CameraAlt,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        showQuickTools = false
                                        onCaptureSnapshot()
                                    }
                                }

                                Text("AUDIO & LIBRARY", style = GravitMonoStyle, fontSize = 9.5.sp, color = CinemaInkMuted)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    QuickToolTile(
                                        label = "BG Play",
                                        active = backgroundPlayEnabled,
                                        icon = Icons.Default.Headphones,
                                        modifier = Modifier.weight(1f),
                                        onClick = onToggleBackgroundPlay
                                    )
                                    QuickToolTile(
                                        label = if (videoTrackOff) "Video On" else "Audio Only",
                                        active = videoTrackOff,
                                        icon = Icons.Default.VisibilityOff,
                                        modifier = Modifier.weight(1f),
                                        onClick = onToggleVideoTrackOff
                                    )
                                    QuickToolTile(
                                        label = "+Mark",
                                        active = false,
                                        icon = Icons.Default.BookmarkAdd,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        showQuickTools = false
                                        onAddBookmark()
                                    }
                                    QuickToolTile(
                                        label = "Queue",
                                        active = false,
                                        icon = Icons.AutoMirrored.Filled.QueueMusic,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        showQuickTools = false
                                        onOpenQueueSheet()
                                    }
                                    QuickToolTile(
                                        label = "Info",
                                        active = false,
                                        icon = Icons.Default.Info,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        showQuickTools = false
                                        onOpenMediaInfo()
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom Edge Dock (Directly over bottom scrim — NO floating bar container, NO center controls)
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .displayCutoutPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Inline Playback Speed Picker Pill
                    AnimatedVisibility(
                        visible = showSpeedPicker,
                        enter = if (reduceMotion) fadeIn(snap()) else scaleIn(initialScale = 0.94f, animationSpec = GravitMotion.microSpring()) + fadeIn(),
                        exit = fadeOut(GravitMotion.adaptiveSpring(reduceMotion)),
                        modifier = Modifier.padding(bottom = 8.dp)
                    ) {
                        GravitGlassSurface(
                            shape = CircleShape,
                            fillColor = Color(0xF2121214),
                            borderColor = CinemaBorder
                        ) {
                            val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f)
                            Row(
                                modifier = Modifier
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 6.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                GravitHudIconButton(
                                    icon = Icons.Default.Remove,
                                    contentDescription = "Slower",
                                    onClick = { onChangeSpeed((playbackSpeed - 0.05f).coerceAtLeast(GestureEngine.MIN_SPEED)) },
                                    buttonSize = 26.dp,
                                    iconSize = 14.dp
                                )
                                speeds.forEach { spd ->
                                    val selected = abs(playbackSpeed - spd) < 0.02f
                                    val label = when (spd) {
                                        1.0f -> "1x"
                                        2.0f -> "2x"
                                        3.0f -> "3x"
                                        else -> "${spd}x"
                                    }
                                    GravitHudPill(
                                        text = label,
                                        tint = if (selected) Color.Black else CinemaInk,
                                        active = selected,
                                        horizontalPadding = 8.dp,
                                        onClick = {
                                            onChangeSpeed(spd)
                                            showSpeedPicker = false
                                        }
                                    )
                                }
                                GravitHudIconButton(
                                    icon = Icons.Default.Add,
                                    contentDescription = "Faster",
                                    onClick = { onChangeSpeed((playbackSpeed + 0.05f).coerceAtMost(GestureEngine.MAX_SPEED)) },
                                    buttonSize = 26.dp,
                                    iconSize = 14.dp
                                )
                            }
                        }
                    }

                    // Contextual A-B Repeat Pill (visible only while A or A-B is active)
                    AnimatedVisibility(
                        visible = abLoop.pointAMs != null && !showSpeedPicker,
                        enter = fadeIn(GravitMotion.adaptiveSpring(reduceMotion)),
                        exit = fadeOut(GravitMotion.adaptiveSpring(reduceMotion)),
                        modifier = Modifier.padding(bottom = 6.dp)
                    ) {
                        GravitGlassSurface(
                            shape = CircleShape,
                            fillColor = CinemaGlass,
                            borderColor = CinemaBorder,
                            modifier = Modifier.gravitPressScale(pressedScale = 0.95f, enableHaptic = true, onClick = onToggleAbRepeat)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val aText = formatTimeMs(abLoop.pointAMs ?: 0L)
                                val bText = abLoop.pointBMs?.let { formatTimeMs(it) }
                                Text(
                                    text = if (bText != null) "A $aText — B $bText" else "A $aText · Tap to set B",
                                    style = GravitMotion.TabularStyle,
                                    color = CinemaInk,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (bText != null) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear A-B", tint = CinemaInkMuted, modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }

                    val safeDuration = durationMs.coerceAtLeast(1L)
                    val shownPositionMs = if (isScrubbingBar) scrubBarTargetMs else currentPositionMs

                    AnimatedVisibility(
                        visible = isScrubbingBar,
                        enter = fadeIn(snap()),
                        exit = fadeOut(GravitMotion.adaptiveSpring(reduceMotion))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = formatTimeMs(shownPositionMs),
                                style = GravitMotion.TabularStyle,
                                color = CinemaInk,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    // Full-Width Timeline Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            formatTimeMs(shownPositionMs),
                            style = GravitMotion.TabularStyle,
                            color = CinemaInk,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )

                        GravitCapsuleScrubber(
                            positionMs = shownPositionMs,
                            durationMs = safeDuration,
                            abLoop = abLoop,
                            bookmarks = bookmarks,
                            isScrubbing = isScrubbingBar,
                            reduceMotion = reduceMotion,
                            onScrubStart = { posMs ->
                                isScrubbingBar = true
                                scrubBarTargetMs = posMs
                                onSeekTo(posMs)
                            },
                            onScrubMove = { posMs ->
                                scrubBarTargetMs = posMs
                                onSeekTo(posMs)
                            },
                            onScrubEnd = {
                                isScrubbingBar = false
                            },
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 10.dp)
                        )

                        Text(
                            text = if (settings.showRemainingTime) {
                                "-${formatTimeMs((durationMs - shownPositionMs).coerceAtLeast(0L))}"
                            } else {
                                formatTimeMs(durationMs)
                            },
                            style = GravitMotion.TabularStyle,
                            color = CinemaInkMuted,
                            fontSize = 12.sp,
                            modifier = Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onToggleRemainingTime
                            )
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    val navBtnSize = if (wideHud) 38.dp else 34.dp
                    val navIconSize = if (wideHud) 20.dp else 18.dp

                    // Unified Bottom Transport & Primary Controls Row (replaces center controls cleanly)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Left: Lock, Smart Screen Rotate (tap: Land <-> Port, long-press: Auto), Video 90° Rotate
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            GravitHudIconButton(
                                icon = Icons.Default.Lock,
                                contentDescription = "Lock Controls",
                                onClick = {
                                    showQuickTools = false
                                    showSpeedPicker = false
                                    isLocked = true
                                    showUnlockButton = true
                                    onLockChanged(true)
                                },
                                buttonSize = navBtnSize,
                                iconSize = navIconSize
                            )
                            GravitHudLongPressIconButton(
                                icon = Icons.Default.ScreenRotation,
                                contentDescription = "Rotate Screen",
                                buttonSize = navBtnSize,
                                iconSize = navIconSize,
                                onClick = {
                                    val next = onToggleScreenOrientation()
                                    showModeToast("Screen · ${next.label}")
                                },
                                onLongClick = {
                                    val next = onCycleScreenOrientation()
                                    showModeToast(
                                        if (next == ScreenOrientationMode.AUTO && settings.autoRotateToVideo) {
                                            "Screen · Smart Video Match"
                                        } else {
                                            "Screen · ${next.label}"
                                        }
                                    )
                                }
                            )
                            if (wideHud) {
                                GravitHudIconButton(
                                    icon = Icons.AutoMirrored.Filled.RotateRight,
                                    contentDescription = "Rotate Video 90°",
                                    onClick = {
                                        val nextDeg = (videoRotationDeg + 90) % 360
                                        onRotateVideo()
                                        showModeToast("Video · ${nextDeg}°")
                                    },
                                    buttonSize = navBtnSize,
                                    iconSize = navIconSize
                                )
                            }
                        }

                        // Center-Bottom: Transport Controls (Prev · Rew · Play/Pause · Fwd · Next)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (wideHud) 10.dp else 4.dp)
                        ) {
                            if (hasPrev) {
                                GravitHudIconButton(
                                    icon = Icons.Default.SkipPrevious,
                                    contentDescription = "Previous Video",
                                    onClick = onPrevVideo,
                                    buttonSize = navBtnSize,
                                    iconSize = if (wideHud) 22.dp else 20.dp
                                )
                            }
                            if (wideHud) {
                                GravitHudIconButton(
                                    icon = Icons.Default.FastRewind,
                                    contentDescription = "Rewind ${settings.doubleTapSeekSeconds}s",
                                    onClick = { onSeekBy(-settings.doubleTapSeekSeconds * 1000L) },
                                    buttonSize = navBtnSize,
                                    iconSize = 21.dp
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(if (wideHud) 44.dp else 42.dp)
                                    .clip(CircleShape)
                                    .background(CinemaInk)
                                    .gravitPressScale(pressedScale = 0.90f, enableHaptic = true, onClick = onTogglePlayPause),
                                contentAlignment = Alignment.Center
                            ) {
                                AppleAnimatedPlayPauseIcon(
                                    isPlaying = isPlaying,
                                    tint = Color.Black,
                                    modifier = Modifier.size(if (wideHud) 24.dp else 22.dp)
                                )
                            }
                            if (wideHud) {
                                GravitHudIconButton(
                                    icon = Icons.Default.FastForward,
                                    contentDescription = "Forward ${settings.doubleTapSeekSeconds}s",
                                    onClick = { onSeekBy(settings.doubleTapSeekSeconds * 1000L) },
                                    buttonSize = navBtnSize,
                                    iconSize = 21.dp
                                )
                            }
                            if (hasNext) {
                                GravitHudIconButton(
                                    icon = Icons.Default.SkipNext,
                                    contentDescription = "Next Video",
                                    onClick = onNextVideo,
                                    buttonSize = navBtnSize,
                                    iconSize = if (wideHud) 22.dp else 20.dp
                                )
                            }
                        }

                        // Right: Speed, Optional Zoom Reset, Mute (wide), Aspect, PiP
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (abs(targetZoomScale - 1f) > 0.02f) {
                                GravitHudPill(
                                    text = "${(targetZoomScale * 100).roundToInt()}%",
                                    tint = CinemaInk,
                                    onClick = {
                                        targetZoomScale = 1f
                                        panOffset = Offset.Zero
                                    }
                                )
                            }
                            val speedActive = showSpeedPicker || abs(playbackSpeed - 1f) > 0.01f
                            GravitHudLongPressPill(
                                text = String.format("%.2gx", playbackSpeed),
                                tint = if (speedActive) Color.Black else CinemaInk,
                                active = speedActive,
                                onClick = {
                                    showQuickTools = false
                                    showSpeedPicker = !showSpeedPicker
                                },
                                onLongClick = {
                                    onChangeSpeed(1.0f)
                                    showSpeedPicker = false
                                    showModeToast("Speed · 1.0x")
                                }
                            )
                            if (wideHud) {
                                GravitHudIconButton(
                                    icon = if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = if (muted) "Unmute" else "Mute",
                                    onClick = onToggleMute,
                                    buttonSize = navBtnSize,
                                    iconSize = navIconSize
                                )
                            }
                            GravitHudPill(
                                text = aspectMode.label,
                                tint = CinemaInk,
                                onClick = {
                                    onCycleAspect()
                                    val all = AspectMode.entries
                                    val next = all[(all.indexOf(aspectMode) + 1) % all.size]
                                    showModeToast("Aspect · ${next.label}")
                                }
                            )
                            GravitHudIconButton(
                                icon = Icons.Default.PictureInPictureAlt,
                                contentDescription = "Picture-in-Picture",
                                onClick = {
                                    showQuickTools = false
                                    showSpeedPicker = false
                                    onEnterPip()
                                },
                                buttonSize = navBtnSize,
                                iconSize = navIconSize
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    // Quick Feature Strip (direct 1-tap player features without floating cards)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GravitQuickFeatureChip(
                            label = if (settings.autoRotateToVideo) "Smart Rotate" else "Free Rotate",
                            icon = Icons.Default.ScreenRotation,
                            active = settings.autoRotateToVideo,
                            onClick = {
                                onToggleAutoRotateToVideo()
                                showModeToast(if (!settings.autoRotateToVideo) "Smart Rotate · ON" else "Smart Rotate · OFF")
                            }
                        )
                        GravitQuickFeatureChip(
                            label = if (videoRotationDeg != 0) "Rotate ${videoRotationDeg}°" else "Rotate 90°",
                            icon = Icons.AutoMirrored.Filled.RotateRight,
                            active = videoRotationDeg != 0,
                            onClick = {
                                val nextDeg = (videoRotationDeg + 90) % 360
                                onRotateVideo()
                                showModeToast("Video · ${nextDeg}°")
                            }
                        )
                        GravitQuickFeatureChip(
                            label = "+Bookmark",
                            icon = Icons.Default.BookmarkAdd,
                            active = false,
                            onClick = onAddBookmark
                        )
                        GravitQuickFeatureChip(
                            label = if (abLoop.isActive) "A-B ✓" else if (abLoop.pointAMs != null) "Set B" else "A-B",
                            icon = Icons.Default.Repeat,
                            active = abLoop.pointAMs != null,
                            onClick = onToggleAbRepeat
                        )
                        if (!isPlaying) {
                            GravitQuickFeatureChip(
                                label = "-1f",
                                active = false,
                                onClick = { onStepFrame(-1) }
                            )
                            GravitQuickFeatureChip(
                                label = "+1f",
                                active = false,
                                onClick = { onStepFrame(1) }
                            )
                        }
                        GravitQuickFeatureChip(
                            label = "Snapshot",
                            icon = Icons.Default.CameraAlt,
                            active = false,
                            onClick = onCaptureSnapshot
                        )
                        if (!wideHud) {
                            GravitQuickFeatureChip(
                                label = if (muted) "Muted" else "Mute",
                                icon = if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                active = muted,
                                onClick = onToggleMute
                            )
                        }
                        GravitQuickFeatureChip(
                            label = "Night",
                            icon = Icons.Default.NightsStay,
                            active = settings.nightModeEnabled,
                            onClick = onToggleNightMode
                        )
                        GravitQuickFeatureChip(
                            label = "Mirror",
                            icon = Icons.Default.Flip,
                            active = mirrorHorizontal,
                            onClick = onToggleMirror
                        )
                        GravitQuickFeatureChip(
                            label = "Flip V",
                            icon = Icons.Default.Flip,
                            iconRotationDeg = 90f,
                            active = flipVertical,
                            onClick = onToggleFlipVertical
                        )
                        GravitQuickFeatureChip(
                            label = when (settings.loopMode) {
                                LoopMode.OFF -> "Loop"
                                LoopMode.ONE -> "Loop 1"
                                LoopMode.ALL -> "Loop All"
                            },
                            icon = if (settings.loopMode == LoopMode.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                            active = settings.loopMode != LoopMode.OFF,
                            onClick = onCycleLoop
                        )
                        GravitQuickFeatureChip(
                            label = if (sleepTimerRemainingSec != null) "Sleep ${(sleepTimerRemainingSec + 59) / 60}m" else "Sleep",
                            icon = Icons.Default.Timer,
                            active = sleepTimerRemainingSec != null,
                            onClick = {
                                val mins = onCycleSleepTimer()
                                showModeToast(if (mins != null) "Sleep · ${mins}m" else "Sleep · Off")
                            }
                        )
                        GravitQuickFeatureChip(
                            label = if (videoTrackOff) "Video On" else "Audio Only",
                            icon = Icons.Default.VisibilityOff,
                            active = videoTrackOff,
                            onClick = onToggleVideoTrackOff
                        )
                        GravitQuickFeatureChip(
                            label = "BG Play",
                            icon = Icons.Default.Headphones,
                            active = backgroundPlayEnabled,
                            onClick = onToggleBackgroundPlay
                        )
                        if (!wideHud) {
                            GravitQuickFeatureChip(
                                label = "Queue",
                                icon = Icons.AutoMirrored.Filled.QueueMusic,
                                active = false,
                                onClick = onOpenQueueSheet
                            )
                            GravitQuickFeatureChip(
                                label = "Info",
                                icon = Icons.Default.Info,
                                active = false,
                                onClick = onOpenMediaInfo
                            )
                        }
                    }
                }
            }
        }

        // 8. GX Jam E2EE Chat (right-side glass drawer in landscape, bottom sheet in portrait)
        val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (jamSessionState.active && !isInPipMode) {
            if (isLandscape) {
                JamLandscapeChatDrawer(
                    visible = showJamChat,
                    participantCount = jamSessionState.participants.size,
                    messages = jamChatMessages,
                    reduceMotion = reduceMotion,
                    onSendMessage = onSendJamChat,
                    onSendReaction = onSendJamReaction,
                    onClose = { showJamChat = false },
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            } else if (showJamChat) {
                JamModalSheet(
                    title = "GX Jam Chat",
                    subtitle = "${jamSessionState.participants.size} watching · End-to-end encrypted",
                    onDismiss = { showJamChat = false }
                ) {
                    JamChatPanelContent(
                        participantCount = jamSessionState.participants.size,
                        messages = jamChatMessages,
                        onSendMessage = onSendJamChat,
                        onSendReaction = onSendJamReaction
                    )
                }
            }
        }
    }
}

@Composable
private fun GravitCapsuleScrubber(
    positionMs: Long,
    durationMs: Long,
    abLoop: ABLoopState,
    bookmarks: List<VideoBookmark>,
    isScrubbing: Boolean,
    reduceMotion: Boolean,
    onScrubStart: (Long) -> Unit,
    onScrubMove: (Long) -> Unit,
    onScrubEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val trackHeight by animateDpAsState(
        targetValue = if (isScrubbing) 8.dp else 4.dp,
        animationSpec = if (reduceMotion) snap() else GravitMotion.microSpring(),
        label = "scrubberHeight"
    )
    val thumbRadius by animateDpAsState(
        targetValue = if (isScrubbing) 8.5.dp else 5.5.dp,
        animationSpec = if (reduceMotion) snap() else GravitMotion.microSpring(),
        label = "scrubberThumb"
    )
    val safeDur = durationMs.coerceAtLeast(1L).toFloat()
    val frac = (positionMs.toFloat() / safeDur).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .height(34.dp)
            .pointerInput(durationMs) {
                detectTapGestures { offset ->
                    val ratio = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                    onScrubStart((ratio * durationMs).roundToInt().toLong())
                    onScrubEnd()
                }
            }
            .pointerInput(durationMs) {
                var dragPosPx = 0f
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragPosPx = offset.x
                        val ratio = (dragPosPx / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        onScrubStart((ratio * durationMs).roundToInt().toLong())
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        dragPosPx = (dragPosPx + dragAmount).coerceIn(0f, size.width.toFloat())
                        val ratio = (dragPosPx / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        onScrubMove((ratio * durationMs).roundToInt().toLong())
                    },
                    onDragEnd = { onScrubEnd() },
                    onDragCancel = { onScrubEnd() }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
        ) {
            val th = trackHeight.toPx()
            val cy = size.height / 2f
            val top = cy - th / 2f
            val corner = CornerRadius(th / 2f, th / 2f)

            drawRoundRect(
                color = Color.White.copy(alpha = 0.22f),
                topLeft = Offset(0f, top),
                size = Size(size.width, th),
                cornerRadius = corner
            )

            val fillW = (size.width * frac).coerceIn(0f, size.width)
            if (fillW > 0f) {
                drawRoundRect(
                    color = CinemaInk,
                    topLeft = Offset(0f, top),
                    size = Size(fillW, th),
                    cornerRadius = corner
                )
            }

            abLoop.pointAMs?.let { a ->
                val ax = (a / safeDur).coerceIn(0f, 1f) * size.width
                val bx = abLoop.pointBMs?.let { b -> (b / safeDur).coerceIn(0f, 1f) * size.width } ?: ax
                if (bx > ax) {
                    drawRoundRect(
                        color = CinemaInk.copy(alpha = 0.78f),
                        topLeft = Offset(ax, top),
                        size = Size((bx - ax).coerceAtLeast(3.dp.toPx()), th),
                        cornerRadius = corner
                    )
                }
                drawCircle(CinemaInk, radius = 4.dp.toPx(), center = Offset(ax, cy))
            }
            abLoop.pointBMs?.let { b ->
                val bx = (b / safeDur).coerceIn(0f, 1f) * size.width
                drawCircle(CinemaInkMuted, radius = 4.dp.toPx(), center = Offset(bx, cy))
            }

            bookmarks.forEach { bm ->
                val bx = (bm.positionMs / safeDur).coerceIn(0f, 1f) * size.width
                drawCircle(CinemaInk.copy(alpha = 0.75f), radius = 3.dp.toPx(), center = Offset(bx, cy))
            }

            if (isScrubbing) {
                drawCircle(
                    color = CinemaInk.copy(alpha = 0.25f),
                    radius = thumbRadius.toPx() * 1.9f,
                    center = Offset(fillW, cy)
                )
            }
            drawCircle(
                color = CinemaInk,
                radius = thumbRadius.toPx(),
                center = Offset(fillW, cy)
            )
        }
    }
}

@Composable
private fun GravitHudIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    buttonSize: Dp = 40.dp,
    iconSize: Dp = 20.dp
) {
    Box(
        modifier = Modifier
            .size(buttonSize)
            .clip(CircleShape)
            .gravitPressScale(pressedScale = 0.89f, enableHaptic = true, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription, tint = CinemaInk, modifier = Modifier.size(iconSize))
    }
}

@Composable
private fun GravitHudLongPressIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    buttonSize: Dp = 40.dp,
    iconSize: Dp = 20.dp
) {
    val haptic = LocalHapticFeedback.current
    Box(
        modifier = Modifier
            .size(buttonSize)
            .clip(CircleShape)
            .pointerInput(onClick, onLongClick) {
                detectTapGestures(
                    onTap = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClick()
                    },
                    onLongPress = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongClick()
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription, tint = CinemaInk, modifier = Modifier.size(iconSize))
    }
}

@Composable
private fun QuickToolTile(
    label: String,
    active: Boolean,
    icon: ImageVector? = null,
    iconRotationDeg: Float = 0f,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) CinemaInk else CinemaChipFill)
            .border(
                width = 0.6.dp,
                color = if (active) CinemaInk else CinemaBorder,
                shape = RoundedCornerShape(12.dp)
            )
            .gravitPressScale(pressedScale = 0.94f, enableHaptic = true, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) Color.Black else CinemaInk,
                modifier = Modifier
                    .size(16.dp)
                    .graphicsLayer { rotationZ = iconRotationDeg }
            )
            Spacer(Modifier.height(4.dp))
        }
        Text(
            text = label,
            color = if (active) Color.Black else CinemaInk,
            fontSize = 10.2.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun GravitHudPill(
    text: String,
    tint: Color,
    active: Boolean = false,
    horizontalPadding: Dp = 11.dp,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (active) CinemaInk else Color(0x40FFFFFF).copy(alpha = 0.14f))
            .border(0.6.dp, if (active) CinemaInk else CinemaBorderSubtle, CircleShape)
            .gravitPressScale(pressedScale = 0.93f, enableHaptic = true, onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = 5.5.dp)
    ) {
        Text(
            text = text,
            style = GravitMotion.TabularStyle,
            color = tint,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun GravitHudLongPressPill(
    text: String,
    tint: Color,
    active: Boolean = false,
    horizontalPadding: Dp = 11.dp,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (active) CinemaInk else Color.White.copy(alpha = 0.14f))
            .border(0.6.dp, if (active) CinemaInk else CinemaBorderSubtle, CircleShape)
            .pointerInput(onClick, onLongClick) {
                detectTapGestures(
                    onTap = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClick()
                    },
                    onLongPress = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongClick()
                    }
                )
            }
            .padding(horizontal = horizontalPadding, vertical = 5.5.dp)
    ) {
        Text(
            text = text,
            style = GravitMotion.TabularStyle,
            color = tint,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun GravitQuickFeatureChip(
    label: String,
    icon: ImageVector? = null,
    iconRotationDeg: Float = 0f,
    active: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (active) CinemaInk else Color.White.copy(alpha = 0.10f))
            .border(0.6.dp, if (active) CinemaInk else CinemaBorderSubtle, CircleShape)
            .gravitPressScale(pressedScale = 0.94f, enableHaptic = true, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) Color.Black else CinemaInk,
                modifier = Modifier
                    .size(13.5.dp)
                    .graphicsLayer { rotationZ = iconRotationDeg }
            )
        }
        Text(
            text = label,
            color = if (active) Color.Black else CinemaInk,
            fontSize = 11.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun GravitVerticalHudPill(
    icon: ImageVector,
    label: String,
    progress: Float,
    accent: Color,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = if (reduceMotion) snap() else GravitMotion.microSpring(),
        label = "hudBarSpring"
    )
    GravitGlassSurface(shape = RoundedCornerShape(22.dp), fillColor = CinemaGlass, borderColor = CinemaBorder, modifier = modifier) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .width(7.dp)
                    .height(114.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.2f))
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(animatedProgress)
                        .clip(CircleShape)
                        .background(accent)
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(label, style = GravitMotion.TabularStyle, color = CinemaInk, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
