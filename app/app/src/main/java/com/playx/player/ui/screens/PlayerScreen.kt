package com.playx.player.ui.screens

import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.view.LayoutInflater
import android.view.PixelCopy
import android.view.SurfaceView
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
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.NightsStay
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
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
import com.playx.player.ui.components.AMBIENT_GRID_CELLS
import com.playx.player.ui.components.AmbientLightmapRenderer
import com.playx.player.ui.components.AppleAnimatedPlayPauseIcon
import com.playx.player.ui.components.GravitGlassSurface
import com.playx.player.ui.components.GravitMotion
import com.playx.player.ui.components.computeVisualVideoRect
import com.playx.player.util.PerfTrace
import com.playx.player.ui.components.defaultAmbientFogSample
import com.playx.player.ui.components.formatTimeMs
import com.playx.player.ui.components.gravitPressScale
import com.playx.player.ui.components.rememberReduceMotion
import com.playx.player.ui.components.sampleAmbientFogFromArgb
import com.playx.player.ui.components.stepCriticallyDamped
import com.playx.player.ui.theme.GravitMonoStyle
import com.playx.player.ui.theme.GravitPitch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt

private val CinemaGlass = Color(0xCC121216)
private val CinemaPillCapsule = Color(0x9E121216)
private val CinemaChipFill = Color(0xFF242429)
private val CinemaBorder = Color.Transparent
private val CinemaBorderSubtle = Color.Transparent
private val CinemaInk = Color(0xFFF5F5F7)
private val CinemaInkMuted = Color(0xFFA0A0A8)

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
    positionState: State<Long>,
    durationState: State<Long>,
    playbackSpeed: Float,
    decoderMode: DecoderMode,
    aspectMode: AspectMode,
    settings: PlayerSettings,
    brightnessNormalized: Float,
    volumePercent: Int,
    activeSubtitleText: String?,
    activeSubtitleState: State<String?>? = null,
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
    nextTitle: String? = null,
    isBuffering: Boolean = false,
    isEnded: Boolean = false,
    videoWidth: Int = 0,
    videoHeight: Int = 0,
    videoUnappliedRotationDeg: Int = 0,
    zoomScale: Float = 1f,
    onZoomScaleChange: (Float) -> Unit = {},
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
    onSendJamReaction: (String) -> Unit = {},
    onSaveJamFriend: (String) -> Unit = {},
    onIgnoreJamFriend: (String) -> Unit = {},
    onForceJamResync: () -> Unit = {}
) {
    val recompositionProbe = LocalPlayerRecompositionProbe.current
    if (recompositionProbe != null) {
        SideEffect { recompositionProbe.onPlayerScreenRoot() }
    }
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

    var targetZoomScale by remember { mutableFloatStateOf(zoomScale) }
    LaunchedEffect(zoomScale) {
        if (abs(targetZoomScale - zoomScale) > 0.005f) {
            targetZoomScale = zoomScale
        }
    }
    fun updateZoom(nextZoom: Float) {
        val clamped = GestureEngine.clampZoom(nextZoom)
        targetZoomScale = clamped
        onZoomScaleChange(clamped)
    }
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
    var scrubMoved by remember { mutableStateOf(false) }
    var boostHintShown by remember { mutableStateOf(false) }
    var subtitleSizeHudSp by remember { mutableStateOf<Float?>(null) }
    var subtitleSizeHudJob by remember { mutableStateOf<Job?>(null) }

    var tapFeedbackZone by remember { mutableStateOf(TapZone.NONE) }
    var tapFeedbackCumulativeSec by remember { mutableIntStateOf(0) }
    var tapFeedbackJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(isEnded) {
        if (isEnded) {
            controlsVisible = true
        }
    }

    LaunchedEffect(controlsVisible, isPlaying, activeMode, isScrubbingBar, showSpeedPicker, settings.autoHideDelayMs) {
        if (!controlsVisible || isLocked) {
            showSpeedPicker = false
        }
        if (controlsVisible && isPlaying && activeMode == ActiveGestureMode.NONE && !isScrubbingBar && !showSpeedPicker) {
            delay(settings.autoHideDelayMs.toLong().coerceAtLeast(1000L))
            controlsVisible = false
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

    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }
    val ambientBitmap = remember { Bitmap.createBitmap(24, 16, Bitmap.Config.ARGB_8888) }
    val ambientPixelBuf = remember { IntArray(24 * 16) }
    val ambientRenderer = remember { AmbientLightmapRenderer() }
    val ambientDisposed = remember { AtomicBoolean(false) }
    val pixelCopyInFlight = remember { AtomicBoolean(false) }
    val pixelCopyThread = remember {
        HandlerThread("GXAmbientPixelCopy").apply { start() }
    }
    val pixelCopyHandler = remember(pixelCopyThread) { Handler(pixelCopyThread.looper) }
    DisposableEffect(Unit) {
        onDispose {
            ambientDisposed.set(true)
            pixelCopyHandler.post {
                if (!ambientBitmap.isRecycled) ambientBitmap.recycle()
                pixelCopyThread.quitSafely()
            }
            ambientRenderer.release()
        }
    }
    val initialFog = remember { defaultAmbientFogSample() }
    val ambientGridTargets = remember { initialFog.grid.copyOf() }
    val ambientGridSmoothed = remember { initialFog.grid.copyOf() }
    val ambientGridVel = remember { FloatArray(AMBIENT_GRID_CELLS * 3) }
    val ambientInsetsTarget = remember { initialFog.insets.copyOf() }
    val ambientInsetsSmoothed = remember { initialFog.insets.copyOf() }
    val ambientInsetsVel = remember { FloatArray(4) }
    val ambientVis = remember { floatArrayOf(0f) }
    val ambientVisTarget = remember { floatArrayOf(0f) }
    val ambientVisVel = remember { floatArrayOf(0f) }
    var ambientDrawTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(
        settings.ambientGlowEnabled,
        isInPipMode,
        videoTrackOff,
        isPlaying,
        mirrorHorizontal,
        flipVertical,
        videoRotationDeg
    ) {
        if (!settings.ambientGlowEnabled || isInPipMode || videoTrackOff) return@LaunchedEffect
        while (true) {
            val sv = playerViewRef?.videoSurfaceView as? SurfaceView
            if (sv != null &&
                sv.isAttachedToWindow &&
                sv.holder.surface?.isValid == true &&
                sv.width > 0 &&
                sv.height > 0 &&
                !ambientDisposed.get() &&
                !ambientBitmap.isRecycled &&
                pixelCopyInFlight.compareAndSet(false, true)
            ) {
                val sample = suspendCancellableCoroutine { cont ->
                    try {
                        PixelCopy.request(
                            sv,
                            ambientBitmap,
                            { result ->
                                val sampled = try {
                                    if (result == PixelCopy.SUCCESS &&
                                        !ambientDisposed.get() &&
                                        !ambientBitmap.isRecycled
                                    ) {
                                        ambientBitmap.getPixels(ambientPixelBuf, 0, 24, 0, 0, 24, 16)
                                        sampleAmbientFogFromArgb(
                                            pixels = ambientPixelBuf,
                                            width = 24,
                                            height = 16,
                                            mirrorHorizontal = mirrorHorizontal,
                                            flipVertical = flipVertical,
                                            rotationDeg = videoRotationDeg
                                        )
                                    } else {
                                        null
                                    }
                                } catch (_: Throwable) {
                                    null
                                } finally {
                                    pixelCopyInFlight.set(false)
                                }
                                if (cont.isActive) cont.resume(sampled)
                            },
                            pixelCopyHandler
                        )
                    } catch (_: Throwable) {
                        pixelCopyInFlight.set(false)
                        if (cont.isActive) cont.resume(null)
                    }
                }
                if (sample != null) {
                    sample.grid.copyInto(ambientGridTargets)
                    if (sample.validBounds) {
                        sample.insets.copyInto(ambientInsetsTarget)
                    }
                }
            }
            delay(if (isPlaying) 66L else 360L)
        }
    }

    LaunchedEffect(settings.ambientGlowEnabled, isInPipMode, reduceMotion, videoTrackOff) {
        if (isInPipMode) return@LaunchedEffect
        val activeTarget = settings.ambientGlowEnabled && !videoTrackOff
        ambientVisTarget[0] = if (activeTarget) 1f else 0f
        if (!activeTarget && ambientVis[0] <= 0.002f) {
            ambientVis[0] = 0f
            ambientVisVel[0] = 0f
            return@LaunchedEffect
        }
        var lastNs = 0L
        val colorResponse = if (reduceMotion) 1.15f else 0.48f
        val visResponse = if (reduceMotion) 0.42f else if (activeTarget) 0.34f else 0.24f
        while (true) {
            var settled = false
            withFrameNanos { now ->
                val dt = if (lastNs == 0L) 0.016f else ((now - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNs = now
                var moving = stepCriticallyDamped(ambientVis, ambientVisVel, ambientVisTarget, 1, dt, visResponse)
                if (ambientVis[0] > 0.002f || activeTarget) {
                    moving = stepCriticallyDamped(
                        ambientGridSmoothed,
                        ambientGridVel,
                        ambientGridTargets,
                        AMBIENT_GRID_CELLS * 3,
                        dt,
                        colorResponse
                    ) || moving
                    moving = stepCriticallyDamped(
                        ambientInsetsSmoothed,
                        ambientInsetsVel,
                        ambientInsetsTarget,
                        4,
                        dt,
                        0.65f
                    ) || moving
                }
                if (moving) {
                    ambientDrawTick++
                } else {
                    settled = true
                }
            }
            if (!activeTarget && ambientVis[0] <= 0.002f) {
                ambientVis[0] = 0f
                ambientVisVel[0] = 0f
                ambientDrawTick++
                return@LaunchedEffect
            }
            if (settled) {
                delay(60L)
                lastNs = 0L
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true }
            .testTag("player_root")
            .background(GravitPitch)
            .onSizeChanged { containerSize = it }
    ) {
        // 1. Video Surface + 2. Eye-Comfort Warm Blue-Light Filter
        // Multiplicative compositing attenuates blue/green channels while keeping pure black
        // letterboxes and dark shadows pitch black instead of washing them out with orange haze.
        val targetAspectRatio: Float? = when (aspectMode) {
            AspectMode.RATIO_16_9 -> 16f / 9f
            AspectMode.RATIO_4_3 -> 4f / 3f
            AspectMode.RATIO_21_9 -> 21f / 9f
            else -> null
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(GravitPitch)
                .then(
                    if (settings.nightModeEnabled) {
                        Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    } else {
                        Modifier
                    }
                )
        ) {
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

                // Smooth Apple-style Gaussian-diffused GPU ambient lightmap behind the video frame
                if (!isInPipMode && (settings.ambientGlowEnabled || ambientVis[0] > 0.002f) && !videoTrackOff) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val tick = ambientDrawTick
                        val visualRect = computeVisualVideoRect(
                            containerW = size.width,
                            containerH = size.height,
                            boxW = animBoxW.toPx(),
                            boxH = animBoxH.toPx(),
                            videoWidth = videoWidth,
                            videoHeight = videoHeight,
                            unappliedRotationDeg = videoUnappliedRotationDeg,
                            manualRotationDeg = videoRotationDeg,
                            aspectMode = aspectMode,
                            zoomScale = animatedZoomScale,
                            panOffset = panOffset
                        )
                        ambientRenderer.drawGlow(
                            scope = this,
                            videoRect = visualRect,
                            grid = ambientGridSmoothed,
                            insets = ambientInsetsSmoothed,
                            vis = ambientVis[0],
                            tick = tick
                        )
                    }
                }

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
                            (LayoutInflater.from(ctx).inflate(R.layout.playx_player_view, FrameLayout(ctx), false) as PlayerView).apply {
                                layoutParams = FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                subtitleView?.visibility = android.view.View.GONE
                                this.player = player
                                playerViewRef = this
                            }
                        },
                        update = { view ->
                            if (playerViewRef !== view) playerViewRef = view
                            if (view.player !== player) view.player = player
                            view.subtitleView?.visibility = android.view.View.GONE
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
                            Text("Audio only", color = CinemaInkMuted, fontSize = 12.sp)
                        }
                    }
                } else if (!isInPipMode && (settings.ambientGlowEnabled || ambientVis[0] > 0.002f)) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val tick = ambientDrawTick
                        val visualRect = computeVisualVideoRect(
                            containerW = size.width,
                            containerH = size.height,
                            boxW = animBoxW.toPx(),
                            boxH = animBoxH.toPx(),
                            videoWidth = videoWidth,
                            videoHeight = videoHeight,
                            unappliedRotationDeg = videoUnappliedRotationDeg,
                            manualRotationDeg = videoRotationDeg,
                            aspectMode = aspectMode,
                            zoomScale = animatedZoomScale,
                            panOffset = panOffset
                        )
                        ambientRenderer.drawRim(
                            scope = this,
                            videoRect = visualRect,
                            grid = ambientGridSmoothed,
                            insets = ambientInsetsSmoothed,
                            vis = ambientVis[0],
                            tick = tick
                        )
                    }
                }
            }

            if (settings.nightModeEnabled) {
                val warmTint = eyeComfortMultiplyColor(settings.nightModeStrength)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawRect(color = warmTint, blendMode = BlendMode.Multiply)
                }
            }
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
                                                    updateZoom(next.zoom)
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
                                                        if (showSpeedPicker) {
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
                                                updateZoom(targetZoomScale * zoomChange)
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
                                                val maxDur = durationState.value.coerceAtLeast(1L)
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

        // 4. Subtitle Overlay (borderless by default; supports scroll, move, pinch resize)
        val effectiveBottomPadding by animateDpAsState(
            targetValue = when {
                isInPipMode -> 8.dp
                controlsVisible && !isLocked -> (settings.subtitleStyle.bottomPaddingDp + 96f).dp
                else -> settings.subtitleStyle.bottomPaddingDp.dp
            },
            animationSpec = GravitMotion.adaptiveSpring(reduceMotion),
            label = "subtitleBottomOffset"
        )

        val maxPadDp = (containerSize.height / density * 0.8f).coerceAtLeast(180f)
        PlayerSubtitleOverlay(
            subtitleText = activeSubtitleText,
            subtitleState = activeSubtitleState,
            settings = settings,
            reduceMotion = reduceMotion,
            effectiveBottomPadding = effectiveBottomPadding,
            maxPadDp = maxPadDp,
            density = density,
            xdpi = xdpi,
            touchSlopPx = touchSlopPx,
            isLocked = isLocked,
            isInPipMode = isInPipMode,
            onJumpSubtitleCue = onJumpSubtitleCue,
            onSubtitleTextSizeChange = onSubtitleTextSizeChange,
            onSubtitleBottomPaddingChange = onSubtitleBottomPaddingChange,
            onShowSubtitleSizeHud = { liveSizeSp ->
                subtitleSizeHudSp = liveSizeSp
                subtitleSizeHudJob?.cancel()
                subtitleSizeHudJob = scope.launch {
                    delay(900L)
                    subtitleSizeHudSp = null
                }
            }
        )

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
                val safeDur = durationState.value.coerceAtLeast(1L).toFloat()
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
                            "Buffering…",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = CinemaInk
                        )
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
                            String.format(java.util.Locale.US, "%.2fx", playbackSpeed),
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
                            updateZoom(1f)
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
                showHudChip = settings.jamShowHudChip,
                onOpenSecuritySheet = onOpenJamSheet,
                onOpenChat = { showJamChat = !showJamChat },
                onSendReaction = onSendJamReaction,
                onSaveFriend = onSaveJamFriend,
                onIgnoreFriend = onIgnoreJamFriend,
                onForceResync = onForceJamResync,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .displayCutoutPadding()
                    .padding(
                        start = 14.dp,
                        top = if (controlsVisible && !isLocked) 66.dp else 12.dp
                    )
            )

            if (settings.jamShowReactions) {
                JamFloatingReactionsOverlay(
                    reactions = jamFloatingReactions,
                    reduceMotion = reduceMotion,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 20.dp, bottom = 112.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = controlsVisible && !isLocked && !isInPipMode,
            enter = if (reduceMotion) fadeIn(snap()) else fadeIn(GravitMotion.uiSpring()),
            exit = if (reduceMotion) fadeOut(snap()) else fadeOut(GravitMotion.uiSpring()),
            modifier = Modifier.fillMaxSize()
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val wideHud = maxWidth >= 560.dp

                // Protective edge gradient scrims (full-bleed, zero floating cards)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(112.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.72f), Color.Black.copy(alpha = 0.22f), Color.Transparent)
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(172.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.36f), Color.Black.copy(alpha = 0.84f))
                            )
                        )
                )

                // Scrim behind Speed Picker
                if (showSpeedPicker) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.20f))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                showSpeedPicker = false
                            }
                    )
                }

                // Top Edge Toolbar matching Windows smoked capsule aesthetic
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
                        val topBtnSize = if (wideHud) 40.dp else 38.dp
                        val topIconSize = if (wideHud) 20.dp else 18.dp
                        Box(
                            modifier = Modifier
                                .size(topBtnSize)
                                .clip(CircleShape)
                                .background(Color(0xD218181C))
                                .gravitPressScale(pressedScale = 0.89f, enableHaptic = true, onClick = onBack),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = CinemaInk,
                                modifier = Modifier.size(topIconSize)
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 10.dp)
                        ) {
                            Text(
                                text = title,
                                color = CinemaInk,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = if (wideHud) 16.sp else 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val metaParts = buildList {
                                if (videoWidth > 0 && videoHeight > 0) {
                                    val minDim = minOf(videoWidth, videoHeight)
                                    val tier = when {
                                        minDim >= 2160 -> "4K"
                                        minDim >= 1440 -> "1440p"
                                        minDim >= 1080 -> "1080p"
                                        minDim >= 720 -> "720p"
                                        else -> "${minDim}p"
                                    }
                                    add(tier)
                                }
                                if (abs(playbackSpeed - 1f) > 0.01f) add(String.format(java.util.Locale.US, "%.2gx", playbackSpeed))
                                if (muted) add("Muted")
                                if (sleepTimerRemainingSec != null) {
                                    add("Sleep ${sleepTimerRemainingSec / 60}:${String.format(java.util.Locale.US, "%02d", sleepTimerRemainingSec % 60)}")
                                }
                            }
                            if (metaParts.isNotEmpty()) {
                                Text(
                                    text = metaParts.joinToString(" · "),
                                    fontSize = 11.5.sp,
                                    color = CinemaInkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(CinemaPillCapsule)
                                .padding(horizontal = 5.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            GravitHudIconButton(
                                icon = if (settings.nightModeEnabled) Icons.Default.NightsStay else Icons.Outlined.NightsStay,
                                contentDescription = "Eye Comfort Mode",
                                onClick = {
                                    showSpeedPicker = false
                                    onToggleNightMode()
                                    showModeToast(if (!settings.nightModeEnabled) "Eye Comfort ON" else "Eye Comfort OFF")
                                },
                                buttonSize = topBtnSize - 4.dp,
                                iconSize = topIconSize - 1.dp,
                                containerColor = if (settings.nightModeEnabled) CinemaInk else Color.Transparent,
                                iconTint = if (settings.nightModeEnabled) Color.Black else CinemaInk
                            )
                            GravitHudIconButton(
                                icon = Icons.Outlined.ClosedCaption,
                                contentDescription = "Subtitles",
                                onClick = {
                                    showSpeedPicker = false
                                    onOpenSubtitleSheet()
                                },
                                buttonSize = topBtnSize - 4.dp,
                                iconSize = topIconSize - 1.dp,
                                containerColor = Color.Transparent
                            )
                            GravitHudIconButton(
                                icon = Icons.Default.Equalizer,
                                contentDescription = "Audio & Equalizer",
                                onClick = {
                                    showSpeedPicker = false
                                    onOpenAudioSheet()
                                },
                                buttonSize = topBtnSize - 4.dp,
                                iconSize = topIconSize - 1.dp,
                                containerColor = Color.Transparent
                            )
                            if (jamAvailable) {
                                GravitHudIconButton(
                                    icon = Icons.Outlined.Group,
                                    contentDescription = "Watch Together",
                                    onClick = {
                                        showSpeedPicker = false
                                        onOpenJamSheet()
                                    },
                                    buttonSize = topBtnSize - 4.dp,
                                    iconSize = topIconSize - 1.dp,
                                    containerColor = Color.Transparent
                                )
                            }
                            GravitHudIconButton(
                                icon = Icons.Outlined.Settings,
                                contentDescription = "Settings",
                                onClick = {
                                    showSpeedPicker = false
                                    onOpenToolsSheet()
                                },
                                buttonSize = topBtnSize - 4.dp,
                                iconSize = topIconSize - 1.dp,
                                containerColor = Color.Transparent
                            )
                        }
                    }
                }

                // Bottom Edge Dock matching Windows floating cinema glass dock (no center overlay clutter)
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .displayCutoutPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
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
                            fillColor = CinemaGlass,
                            borderColor = CinemaBorderSubtle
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

                    // Frame-Step Capsule when paused (-1f · +1f · Snap)
                    AnimatedVisibility(
                        visible = !isPlaying && !isEnded && !showSpeedPicker && abLoop.pointAMs == null,
                        enter = fadeIn(GravitMotion.adaptiveSpring(reduceMotion)),
                        exit = fadeOut(GravitMotion.adaptiveSpring(reduceMotion)),
                        modifier = Modifier.padding(bottom = 6.dp)
                    ) {
                        GravitGlassSurface(
                            shape = CircleShape,
                            fillColor = CinemaGlass,
                            borderColor = CinemaBorderSubtle
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                GravitHudPill(
                                    text = "-1f",
                                    tint = CinemaInk,
                                    horizontalPadding = 10.dp,
                                    onClick = { onStepFrame(-1) }
                                )
                                GravitHudPill(
                                    text = "+1f",
                                    tint = CinemaInk,
                                    horizontalPadding = 10.dp,
                                    onClick = { onStepFrame(1) }
                                )
                                GravitHudIconButton(
                                    icon = Icons.Default.CameraAlt,
                                    contentDescription = "Capture Frame",
                                    onClick = onCaptureSnapshot,
                                    buttonSize = 28.dp,
                                    iconSize = 15.dp,
                                    containerColor = Color.Transparent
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
                            borderColor = CinemaBorderSubtle,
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

                    GravitGlassSurface(
                        shape = RoundedCornerShape(24.dp),
                        fillColor = CinemaGlass,
                        borderColor = CinemaBorderSubtle,
                        modifier = Modifier
                            .widthIn(max = 880.dp)
                            .fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            PlayerTimelineSection(
                                positionState = positionState,
                                durationState = durationState,
                                abLoop = abLoop,
                                bookmarks = bookmarks,
                                isScrubbingBar = isScrubbingBar,
                                scrubBarTargetMs = scrubBarTargetMs,
                                showRemainingTime = settings.showRemainingTime,
                                reduceMotion = reduceMotion,
                                onScrubStart = { posMs ->
                                    scrubMoved = false
                                    isScrubbingBar = true
                                    scrubBarTargetMs = posMs
                                    onSeekTo(posMs)
                                },
                                onScrubMove = { posMs ->
                                    scrubMoved = true
                                    scrubBarTargetMs = posMs
                                    PerfTrace.suppressNextSeek()
                                    onSeekTo(posMs)
                                },
                                onScrubEnd = {
                                    if (scrubMoved) {
                                        onSeekTo(scrubBarTargetMs)
                                    }
                                    scrubMoved = false
                                    isScrubbingBar = false
                                },
                                onToggleRemainingTime = onToggleRemainingTime
                            )

                            Spacer(Modifier.height(6.dp))

                            val navBtnSize = if (wideHud) 38.dp else 34.dp
                            val navIconSize = if (wideHud) 19.dp else 17.dp
                            val orbSize = if (wideHud) 46.dp else 44.dp
                            val pillPad = if (wideHud) 11.dp else 8.dp

                            Box(
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (recompositionProbe != null) {
                                    SideEffect { recompositionProbe.onHudTransportRow() }
                                }
                                // Left: Lock, Rotate, and Prev/Next on wide screens
                                Row(
                                    modifier = Modifier.align(Alignment.CenterStart),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    GravitHudIconButton(
                                        icon = Icons.Default.Lock,
                                        contentDescription = "Lock Controls",
                                        onClick = {
                                            showSpeedPicker = false
                                            isLocked = true
                                            showUnlockButton = true
                                            onLockChanged(true)
                                        },
                                        buttonSize = navBtnSize,
                                        iconSize = navIconSize,
                                        containerColor = Color.Transparent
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
                                    if (wideHud && hasPrev) {
                                        GravitHudIconButton(
                                            icon = Icons.Default.SkipPrevious,
                                            contentDescription = "Previous Video",
                                            onClick = onPrevVideo,
                                            buttonSize = navBtnSize,
                                            iconSize = navIconSize,
                                            containerColor = Color.Transparent
                                        )
                                    }
                                    if (wideHud && hasNext) {
                                        GravitHudIconButton(
                                            icon = Icons.Default.SkipNext,
                                            contentDescription = "Next Video",
                                            onClick = onNextVideo,
                                            buttonSize = navBtnSize,
                                            iconSize = navIconSize,
                                            containerColor = Color.Transparent
                                        )
                                    }
                                }

                                // Center: Rewind · 42dp White Play Orb · Forward
                                Row(
                                    modifier = Modifier.align(Alignment.Center),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(if (wideHud) 10.dp else 4.dp)
                                ) {
                                    GravitHudIconButton(
                                        icon = Icons.Default.FastRewind,
                                        contentDescription = "Backward ${settings.doubleTapSeekSeconds}s",
                                        onClick = { onSeekBy(-settings.doubleTapSeekSeconds * 1000L) },
                                        buttonSize = navBtnSize,
                                        iconSize = navIconSize + 2.dp,
                                        containerColor = Color.Transparent
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(orbSize)
                                            .clip(CircleShape)
                                            .background(Color(0xFFF5F5F7))
                                            .gravitPressScale(pressedScale = 0.90f, enableHaptic = true) {
                                                if (isEnded) onReplay() else onTogglePlayPause()
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isEnded) {
                                            Icon(
                                                imageVector = Icons.Default.Replay,
                                                contentDescription = "Replay",
                                                tint = Color(0xFF0A0A0C),
                                                modifier = Modifier.size(if (wideHud) 22.dp else 20.dp)
                                            )
                                        } else {
                                            AppleAnimatedPlayPauseIcon(
                                                isPlaying = isPlaying,
                                                tint = Color(0xFF0A0A0C),
                                                modifier = Modifier.size(if (wideHud) 22.dp else 20.dp)
                                            )
                                        }
                                    }
                                    GravitHudIconButton(
                                        icon = Icons.Default.FastForward,
                                        contentDescription = "Forward ${settings.doubleTapSeekSeconds}s",
                                        onClick = { onSeekBy(settings.doubleTapSeekSeconds * 1000L) },
                                        buttonSize = navBtnSize,
                                        iconSize = navIconSize + 2.dp,
                                        containerColor = Color.Transparent
                                    )
                                }

                                // Right: Optional Zoom Reset, Speed, Mute (wide), Aspect, PiP
                                Row(
                                    modifier = Modifier.align(Alignment.CenterEnd),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    if (wideHud && abs(targetZoomScale - 1f) > 0.02f) {
                                        GravitHudPill(
                                            text = "${(targetZoomScale * 100).roundToInt()}%",
                                            tint = CinemaInk,
                                            horizontalPadding = pillPad,
                                            onClick = {
                                                updateZoom(1f)
                                                panOffset = Offset.Zero
                                            }
                                        )
                                    }
                                    val speedActive = showSpeedPicker || abs(playbackSpeed - 1f) > 0.01f
                                    GravitHudLongPressPill(
                                        text = String.format(java.util.Locale.US, "%.2gx", playbackSpeed),
                                        tint = CinemaInk,
                                        active = speedActive,
                                        horizontalPadding = pillPad,
                                        onClick = { showSpeedPicker = !showSpeedPicker },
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
                                            iconSize = navIconSize,
                                            containerColor = Color.Transparent
                                        )
                                    }
                                    GravitHudPill(
                                        text = aspectMode.label,
                                        tint = CinemaInk,
                                        horizontalPadding = pillPad,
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
                                            showSpeedPicker = false
                                            onEnterPip()
                                        },
                                        buttonSize = navBtnSize,
                                        iconSize = navIconSize,
                                        containerColor = Color.Transparent
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 7b. Up Next Card (final 10 seconds of video > 30s)
        PlayerUpNextOverlay(
            title = title,
            nextTitle = nextTitle,
            hasNext = hasNext,
            isInPipMode = isInPipMode,
            isLocked = isLocked,
            controlsVisible = controlsVisible,
            reduceMotion = reduceMotion,
            positionState = positionState,
            durationState = durationState,
            onNextVideo = onNextVideo
        )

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
private fun PlayerTimelineSection(
    positionState: State<Long>,
    durationState: State<Long>,
    abLoop: ABLoopState,
    bookmarks: List<VideoBookmark>,
    isScrubbingBar: Boolean,
    scrubBarTargetMs: Long,
    showRemainingTime: Boolean,
    reduceMotion: Boolean,
    onScrubStart: (Long) -> Unit,
    onScrubMove: (Long) -> Unit,
    onScrubEnd: () -> Unit,
    onToggleRemainingTime: () -> Unit
) {
    val probe = LocalPlayerRecompositionProbe.current
    if (probe != null) {
        SideEffect { probe.onTimelineSection() }
    }

    TimelineScrubPreviewBubble(
        visible = isScrubbingBar,
        targetMs = scrubBarTargetMs,
        reduceMotion = reduceMotion
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TimelineElapsedLabel(
            positionState = positionState,
            isScrubbingBar = isScrubbingBar,
            scrubBarTargetMs = scrubBarTargetMs
        )

        TimelineScrubberSlot(
            positionState = positionState,
            durationState = durationState,
            abLoop = abLoop,
            bookmarks = bookmarks,
            isScrubbing = isScrubbingBar,
            scrubBarTargetMs = scrubBarTargetMs,
            reduceMotion = reduceMotion,
            onScrubStart = onScrubStart,
            onScrubMove = onScrubMove,
            onScrubEnd = onScrubEnd,
            modifier = Modifier
                .weight(1f)
                .testTag("player_scrubber")
                .padding(horizontal = 10.dp)
        )

        TimelineRemainingLabel(
            positionState = positionState,
            durationState = durationState,
            showRemainingTime = showRemainingTime,
            onToggleRemainingTime = onToggleRemainingTime
        )
    }
}

@Composable
private fun TimelineScrubPreviewBubble(
    visible: Boolean,
    targetMs: Long,
    reduceMotion: Boolean
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(snap()),
        exit = fadeOut(GravitMotion.adaptiveSpring(reduceMotion))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            GravitGlassSurface(
                shape = CircleShape,
                fillColor = CinemaGlass,
                borderColor = CinemaBorder
            ) {
                Text(
                    text = formatTimeMs(targetMs),
                    style = GravitMotion.TabularStyle,
                    color = CinemaInk,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                )
            }
        }
    }
}

@Composable
private fun TimelineElapsedLabel(
    positionState: State<Long>,
    isScrubbingBar: Boolean,
    scrubBarTargetMs: Long
) {
    val probe = LocalPlayerRecompositionProbe.current
    if (probe != null) {
        SideEffect { probe.onElapsedTimeLabel() }
    }
    val shownPositionMs = if (isScrubbingBar) scrubBarTargetMs else positionState.value
    Text(
        formatTimeMs(shownPositionMs),
        style = GravitMotion.TabularStyle,
        color = CinemaInk,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium
    )
}

@Composable
private fun TimelineScrubberSlot(
    positionState: State<Long>,
    durationState: State<Long>,
    abLoop: ABLoopState,
    bookmarks: List<VideoBookmark>,
    isScrubbing: Boolean,
    scrubBarTargetMs: Long,
    reduceMotion: Boolean,
    onScrubStart: (Long) -> Unit,
    onScrubMove: (Long) -> Unit,
    onScrubEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val safeDuration = durationState.value.coerceAtLeast(1L)
    val shownPositionMs = if (isScrubbing) scrubBarTargetMs else positionState.value
    GravitCapsuleScrubber(
        positionMs = shownPositionMs,
        durationMs = safeDuration,
        abLoop = abLoop,
        bookmarks = bookmarks,
        isScrubbing = isScrubbing,
        reduceMotion = reduceMotion,
        onScrubStart = onScrubStart,
        onScrubMove = onScrubMove,
        onScrubEnd = onScrubEnd,
        modifier = modifier
    )
}

@Composable
private fun TimelineRemainingLabel(
    positionState: State<Long>,
    durationState: State<Long>,
    showRemainingTime: Boolean,
    onToggleRemainingTime: () -> Unit
) {
    val probe = LocalPlayerRecompositionProbe.current
    if (probe != null) {
        SideEffect { probe.onRemainingTimeLabel() }
    }
    val durationMs = durationState.value
    val label = if (showRemainingTime) {
        "-${formatTimeMs((durationMs - positionState.value).coerceAtLeast(0L))}"
    } else {
        formatTimeMs(durationMs)
    }
    Text(
        text = label,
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

@Composable
private fun BoxScope.PlayerSubtitleOverlay(
    subtitleText: String?,
    subtitleState: State<String?>?,
    settings: PlayerSettings,
    reduceMotion: Boolean,
    effectiveBottomPadding: androidx.compose.ui.unit.Dp,
    maxPadDp: Float,
    density: Float,
    xdpi: Float,
    touchSlopPx: Float,
    isLocked: Boolean,
    isInPipMode: Boolean,
    onJumpSubtitleCue: (Int) -> Unit,
    onSubtitleTextSizeChange: (Float) -> Unit,
    onSubtitleBottomPaddingChange: (Float) -> Unit,
    onShowSubtitleSizeHud: (Float) -> Unit
) {
    val probe = LocalPlayerRecompositionProbe.current
    if (probe != null) {
        SideEffect { probe.onSubtitleOverlay() }
    }
    val activeText = subtitleState?.value ?: subtitleText
    AnimatedVisibility(
        visible = !activeText.isNullOrBlank(),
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
                                            onShowSubtitleSizeHud(liveSizeSp)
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
                .clip(RoundedCornerShape(8.dp))
                .background(
                    when {
                        subPressed -> Color(0x45FFFFFF)
                        subStyle.backgroundEnabled -> Color(0xA6000000)
                        else -> Color.Transparent
                    }
                )
                .padding(
                    horizontal = if (subStyle.backgroundEnabled || subPressed) 12.dp else 4.dp,
                    vertical = if (subStyle.backgroundEnabled || subPressed) 5.dp else 2.dp
                )
        ) {
            Text(
                text = activeText.orEmpty(),
                textAlign = textAlign,
                style = TextStyle(
                    color = applyEyeComfortTint(
                        Color(subStyle.textColorArgb),
                        settings.nightModeEnabled,
                        settings.nightModeStrength
                    ),
                    fontSize = if (isInPipMode) 11.sp else (subStyle.textSizeSp * subStyle.scale.coerceIn(0.5f, 5.5f)).sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = if (isInPipMode) 14.sp else ((subStyle.textSizeSp * subStyle.scale.coerceIn(0.5f, 5.5f)) * 1.28f).sp,
                    shadow = if (subStyle.borderEnabled) {
                        Shadow(color = Color.Black.copy(alpha = 0.92f), offset = Offset(0f, 1.5f), blurRadius = 6f)
                    } else null
                )
            )
        }
    }
}

@Composable
private fun BoxScope.PlayerUpNextOverlay(
    title: String,
    nextTitle: String?,
    hasNext: Boolean,
    isInPipMode: Boolean,
    isLocked: Boolean,
    controlsVisible: Boolean,
    reduceMotion: Boolean,
    positionState: State<Long>,
    durationState: State<Long>,
    onNextVideo: () -> Unit
) {
    val probe = LocalPlayerRecompositionProbe.current
    if (probe != null) {
        SideEffect { probe.onUpNextOverlay() }
    }
    var upNextDismissed by remember(title) { mutableStateOf(false) }
    val showUpNext by remember(isInPipMode, isLocked, hasNext, nextTitle, title) {
        derivedStateOf {
            val totalDurMs = durationState.value
            val remMs = (totalDurMs - positionState.value).coerceAtLeast(0L)
            !isInPipMode &&
                !isLocked &&
                hasNext &&
                !nextTitle.isNullOrBlank() &&
                !upNextDismissed &&
                totalDurMs > 30_000L &&
                remMs in 1L..10_000L
        }
    }
    AnimatedVisibility(
        visible = showUpNext,
        enter = fadeIn(GravitMotion.adaptiveSpring(reduceMotion)),
        exit = fadeOut(GravitMotion.adaptiveSpring(reduceMotion)),
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .navigationBarsPadding()
            .displayCutoutPadding()
            .padding(end = 14.dp, bottom = if (controlsVisible) 138.dp else 18.dp)
    ) {
        val remSec = ((durationState.value - positionState.value).coerceAtLeast(0L) / 1000L).coerceAtLeast(1L)
        GravitGlassSurface(
            shape = RoundedCornerShape(16.dp),
            fillColor = CinemaGlass,
            borderColor = CinemaBorder
        ) {
            Row(
                modifier = Modifier
                    .widthIn(max = 280.dp)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "UP NEXT · ${remSec}s",
                        style = GravitMonoStyle,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = CinemaInkMuted
                    )
                    Text(
                        text = nextTitle.orEmpty(),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = CinemaInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                GravitHudPill(
                    text = "Play",
                    tint = Color.Black,
                    active = true,
                    horizontalPadding = 10.dp,
                    onClick = onNextVideo
                )
                GravitHudIconButton(
                    icon = Icons.Default.Close,
                    contentDescription = "Dismiss Up Next",
                    onClick = { upNextDismissed = true },
                    buttonSize = 26.dp,
                    iconSize = 14.dp,
                    containerColor = Color.Transparent
                )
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
    val probe = LocalPlayerRecompositionProbe.current
    if (probe != null) {
        SideEffect { probe.onScrubber() }
    }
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
                color = Color.White.copy(alpha = 0.18f),
                topLeft = Offset(0f, top),
                size = Size(size.width, th),
                cornerRadius = corner
            )

            val fillW = (size.width * frac).coerceIn(0f, size.width)
            if (fillW > 0f) {
                drawRoundRect(
                    color = Color.White,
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
                        color = Color.White.copy(alpha = 0.72f),
                        topLeft = Offset(ax, top),
                        size = Size((bx - ax).coerceAtLeast(3.dp.toPx()), th),
                        cornerRadius = corner
                    )
                }
                drawCircle(Color.White.copy(alpha = 0.85f), radius = 4.5.dp.toPx(), center = Offset(ax, cy))
            }
            abLoop.pointBMs?.let { b ->
                val bx = (b / safeDur).coerceIn(0f, 1f) * size.width
                drawCircle(Color.White.copy(alpha = 0.85f), radius = 4.5.dp.toPx(), center = Offset(bx, cy))
            }

            bookmarks.forEach { bm ->
                val bx = (bm.positionMs / safeDur).coerceIn(0f, 1f) * size.width
                drawCircle(Color.White.copy(alpha = 0.90f), radius = 3.5.dp.toPx(), center = Offset(bx, cy))
            }

            drawCircle(
                color = Color.White.copy(alpha = if (isScrubbing) 0.28f else 0.18f),
                radius = thumbRadius.toPx() * (if (isScrubbing) 2.0f else 1.55f),
                center = Offset(fillW, cy)
            )
            drawCircle(
                color = Color.White,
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
    iconSize: Dp = 20.dp,
    containerColor: Color = Color.Black.copy(alpha = 0.24f),
    iconTint: Color = CinemaInk
) {
    Box(
        modifier = Modifier
            .size(buttonSize)
            .clip(CircleShape)
            .background(containerColor)
            .gravitPressScale(pressedScale = 0.89f, enableHaptic = true, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription, tint = iconTint, modifier = Modifier.size(iconSize))
    }
}

@Composable
private fun GravitHudLongPressIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    buttonSize: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    containerColor: Color = Color.Transparent
) {
    val haptic = LocalHapticFeedback.current
    Box(
        modifier = Modifier
            .size(buttonSize)
            .clip(CircleShape)
            .background(containerColor)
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
            .background(if (active) CinemaInk else Color.White.copy(alpha = 0.12f))
            .gravitPressScale(pressedScale = 0.93f, enableHaptic = true, onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = 5.5.dp)
    ) {
        Text(
            text = text,
            style = GravitMotion.TabularStyle,
            color = if (active) Color.Black else tint,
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
            .background(if (active) CinemaInk else Color.White.copy(alpha = 0.12f))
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
            color = if (active) Color.Black else tint,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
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

internal fun eyeComfortMultiplyColor(strength: Float): Color {
    val s = strength.coerceIn(0.05f, 0.65f)
    val g = (1f - 0.46f * s).coerceIn(0.55f, 1f)
    val b = (1f - 1.15f * s).coerceIn(0.18f, 1f)
    return Color(red = 1f, green = g, blue = b, alpha = 1f)
}

internal fun applyEyeComfortTint(color: Color, enabled: Boolean, strength: Float): Color {
    if (!enabled) return color
    val tint = eyeComfortMultiplyColor(strength)
    return Color(
        red = color.red * tint.red,
        green = color.green * tint.green,
        blue = color.blue * tint.blue,
        alpha = color.alpha
    )
}

internal interface PlayerRecompositionProbe {
    fun onPlayerScreenRoot() {}
    fun onHudTransportRow() {}
    fun onSubtitleOverlay() {}
    fun onUpNextOverlay() {}
    fun onTimelineSection() {}
    fun onElapsedTimeLabel() {}
    fun onScrubber() {}
    fun onRemainingTimeLabel() {}
}

internal val LocalPlayerRecompositionProbe = staticCompositionLocalOf<PlayerRecompositionProbe?> { null }
