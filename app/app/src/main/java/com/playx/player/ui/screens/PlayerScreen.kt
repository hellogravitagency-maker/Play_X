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
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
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
import com.playx.player.jam.domain.JamPinnedReaction
import com.playx.player.jam.domain.JamSessionState
import com.playx.player.jam.ui.JamChatPanelContent
import com.playx.player.jam.ui.JamFloatingChatOverlay
import com.playx.player.jam.ui.JamFloatingReactionsOverlay
import com.playx.player.jam.ui.JamLandscapeChatDrawer
import com.playx.player.jam.ui.JamModalSheet
import com.playx.player.jam.ui.JamPlayerOverlayHud
import com.playx.player.jam.domain.DrawPoint
import com.playx.player.jam.ui.JamDrawOnPauseOverlay
import com.playx.player.jam.ui.JamReadyCountdownOverlay
import com.playx.player.model.ABLoopState
import com.playx.player.model.AspectMode
import com.playx.player.model.DecoderMode
import com.playx.player.model.GestureFlags
import com.playx.player.model.LoopMode
import com.playx.player.model.PlayerSettings
import com.playx.player.model.ScreenOrientationMode
import com.playx.player.model.SubtitleAlignment
import com.playx.player.model.TrackOption
import com.playx.player.model.VideoBookmark
import com.playx.player.model.VideoChapter
import com.playx.player.model.activeIntroChapter
import com.playx.player.player.GestureEngine
import com.playx.player.player.SwipeDirection
import com.playx.player.player.TapZone
import com.playx.player.player.VerticalTarget
import com.playx.player.ui.components.AMBIENT_GRID_CELLS
import com.playx.player.ui.components.AmbientLightmapRenderer
import com.playx.player.ui.components.AppleAnimatedPlayPauseIcon
import com.playx.player.ui.components.GravitGlassSurface
import com.playx.player.ui.components.GravitMotion
import com.playx.player.ui.components.GravitPillButton
import com.playx.player.ui.components.ThumbnailCache
import com.playx.player.ui.components.computeVisualVideoRect
import com.playx.player.util.PerfTrace
import com.playx.player.ui.components.defaultAmbientFogSample
import com.playx.player.ui.components.formatTimeMs
import com.playx.player.ui.components.gravitPressScale
import com.playx.player.ui.components.gxFloatingElevation
import com.playx.player.ui.components.rememberReduceMotion
import com.playx.player.ui.components.rememberReduceTransparency
import com.playx.player.ui.components.sampleAmbientFogFromArgb
import com.playx.player.ui.components.stepCriticallyDamped
import com.playx.player.ui.theme.GravitElevated
import com.playx.player.ui.theme.GravitMonoStyle
import com.playx.player.ui.theme.GravitPillFill
import com.playx.player.ui.theme.GravitPitch
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondaryAccessible
import com.playx.player.ui.theme.GxTokens
import com.playx.player.ui.theme.GxType
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt

private val CinemaGlass get() = GxTokens.Colors.VideoHud.glass
private val CinemaBorder get() = GxTokens.Colors.VideoHud.border
private val CinemaInk get() = GxTokens.Colors.VideoHud.text
private val CinemaInkMuted get() = GxTokens.Colors.VideoHud.secondaryText

private enum class ActiveGestureMode {
    NONE, SEEK, BRIGHTNESS, VOLUME, SPEED_2F, ZOOM_PAN, LONG_PRESS_2X
}

@androidx.annotation.OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(
    player: Player,
    videoUri: android.net.Uri? = null,
    playbackErrorMessage: String? = null,
    onRetryPlayback: () -> Unit = {},
    onDismissFirstPlayGuide: () -> Unit = {},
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
    chapters: List<VideoChapter> = emptyList(),
    isInPipMode: Boolean,
    hasNext: Boolean,
    hasPrev: Boolean,
    nextTitle: String? = null,
    isBuffering: Boolean = false,
    isEnded: Boolean = false,
    videoWidth: Int = 0,
    videoHeight: Int = 0,
    videoUnappliedRotationDeg: Int = 0,
    videoResolution: String = "",
    videoTracks: List<TrackOption> = emptyList(),
    hasSubtitles: Boolean = false,
    subtitlesEnabled: Boolean = true,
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
    onSelectAspect: (AspectMode) -> Unit = {},
    onSelectVideoTrack: (TrackOption?) -> Unit = {},
    onToggleSubtitles: () -> Unit = {},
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
    onResetAutoOrientation: () -> Unit = {},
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
    onForceJamResync: () -> Unit = {},
    onRespondJamReadyCheck: (Boolean) -> Unit = {},
    onForceJamReadyCheckStart: () -> Unit = {},
    onReplayJamPinnedReaction: (Long) -> Unit = {},
    onOpenJamQueue: () -> Unit = onOpenJamSheet,
    jamDrawModeActive: Boolean = false,
    jamDrawColorIdx: Int = 0,
    onToggleJamDrawMode: () -> Unit = {},
    onSendJamDrawStroke: (String, Int, List<DrawPoint>) -> Unit = { _, _, _ -> },
    onSetJamVoiceTalking: (Boolean) -> Unit = {},
    castUiState: com.playx.player.cast.CastSessionUiState = com.playx.player.cast.CastSessionUiState(),
    onRefreshCastRoutes: () -> Unit = {},
    onSelectCastRoute: (String) -> Unit = {},
    onDisconnectCast: () -> Unit = {},
    onToggleCastPlayPause: () -> Unit = {}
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
    val longPressTimeoutMs = remember {
        ViewConfiguration.getLongPressTimeout().toLong().coerceAtMost(GestureEngine.LONG_PRESS_HOLD_DELAY_MS)
    }
    val scope = rememberCoroutineScope()

    var controlsVisible by remember { mutableStateOf(true) }
    var isLocked by remember { mutableStateOf(false) }
    var showUnlockButton by remember { mutableStateOf(false) }
    var showJamChat by remember { mutableStateOf(false) }
    var showCastSheet by remember { mutableStateOf(false) }
    var showSpeedPicker by remember { mutableStateOf(false) }
    var showQualityPicker by remember { mutableStateOf(false) }
    @Suppress("UNUSED_VARIABLE")
    val _keepLegacyHudCallbacks = listOf(
        onCycleDecoder, onSelectAspect, onOpenAudioSheet, onOpenSubtitleSheet,
        onToggleNightMode, onToggleFlipVertical, onToggleVideoTrackOff, onRotateVideo,
        onToggleAutoRotateToVideo, onResetAutoOrientation, onCycleScreenOrientation,
        onCycleSleepTimer, onCycleLoop, onToggleShuffle, onToggleAbRepeat,
        onAddBookmark, onOpenQueueSheet, onOpenMediaInfo, onStepFrame,
        onEnterPip, onCaptureSnapshot, onToggleBackgroundPlay,
        onToggleMirror
    )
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
    var longPressDisplaySpeed by remember { mutableFloatStateOf(2.0f) }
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

    LaunchedEffect(controlsVisible) {
        if (!controlsVisible) {
            showSpeedPicker = false
            showQualityPicker = false
        }
    }

    LaunchedEffect(
        controlsVisible,
        isPlaying,
        activeMode,
        isScrubbingBar,
        showSpeedPicker,
        showQualityPicker,
        settings.autoHideDelayMs
    ) {
        if (controlsVisible &&
            isPlaying &&
            activeMode == ActiveGestureMode.NONE &&
            !isScrubbingBar &&
            !showSpeedPicker &&
            !showQualityPicker
        ) {
            delay(settings.autoHideDelayMs.toLong().coerceAtLeast(1000L))
            controlsVisible = false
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
        val colorResponse = if (reduceMotion) 1.25f else 0.58f
        val visResponse = if (reduceMotion) 0.45f else if (activeTarget) 0.40f else 0.28f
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
            .onPreviewKeyEvent { ev ->
                if (!controlsVisible &&
                    !isInPipMode &&
                    ev.type == KeyEventType.KeyUp &&
                    (ev.key == Key.DirectionCenter || ev.key == Key.DirectionUp || ev.key == Key.DirectionDown)
                ) {
                    controlsVisible = true
                    true
                } else {
                    false
                }
            }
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
                                    modifier = Modifier.padding(GxTokens.Spacing.s24).size(GxTokens.Spacing.s40)
                                )
                            }
                            Spacer(Modifier.height(GxTokens.Spacing.s14))
                            Text(title, style = GxType.Headline, color = CinemaInk)
                            Spacer(Modifier.height(GxTokens.Spacing.s4))
                            Text("Audio only", style = GxType.Footnote, color = CinemaInkMuted)
                        }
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
                                        activeLongPressSpeed = GestureEngine.longPressTargetSpeed(
                                            startSpeed,
                                            latestSettings.longPressFastSpeed
                                        )
                                        longPressDisplaySpeed = activeLongPressSpeed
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
                                                        controlsVisible = !controlsVisible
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
                                                longPressDisplaySpeed = nextSpeed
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

        // 3b. Draw-on-pause vector canvas
        if (jamSessionState.active && !isInPipMode) {
            JamDrawOnPauseOverlay(
                strokes = jamSessionState.drawStrokes,
                roomPlaying = jamSessionState.roomPlaying,
                canDraw = jamSessionState.isHost && !isLocked,
                drawModeActive = jamDrawModeActive,
                selectedColorIdx = jamDrawColorIdx,
                onCommitStroke = onSendJamDrawStroke
            )
        }

        // 4. Subtitle Overlay (borderless by default; supports scroll, move, pinch resize)
        val isCompactHud = (containerSize.width / density) < 600f
        val effectiveBottomPadding by animateDpAsState(
            targetValue = when {
                isInPipMode -> GxTokens.Spacing.s8
                controlsVisible && !isLocked -> settings.subtitleStyle.bottomPaddingDp.dp + GxTokens.Spacing.s92 + GxTokens.Spacing.s24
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
                    .padding(top = if (controlsVisible && !isLocked) GxTokens.Spacing.s72 + GxTokens.Spacing.s4 else GxTokens.Spacing.s18)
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
                        fontSize = GxTokens.Type.footnoteSize,
                        modifier = Modifier.padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s8)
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
                        .padding(top = if (controlsVisible && !isLocked) GxTokens.Spacing.s72 + GxTokens.Spacing.s4 else GxTokens.Spacing.s18)
                ) {
                    Text(
                        "Subtitle ${sp.roundToInt()} sp",
                        style = GravitMotion.TabularStyle,
                        color = CinemaInk,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = GxTokens.Type.footnoteSize,
                        modifier = Modifier.padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s8)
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
                        .padding(start = GxTokens.Spacing.s24)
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
                        .padding(end = GxTokens.Spacing.s24)
                )
            }

            if (activeMode == ActiveGestureMode.SEEK) {
                val safeDur = durationState.value.coerceAtLeast(1L).toFloat()
                val seekFrac = (seekPreviewMs / safeDur).coerceIn(0f, 1f)
                GravitGlassSurface(
                    shape = RoundedCornerShape(GxTokens.Radius.sheet),
                    fillColor = CinemaGlass,
                    borderColor = CinemaBorder,
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(min = GxTokens.Size.qrCodeSize)
                            .padding(horizontal = GxTokens.Spacing.s24, vertical = GxTokens.Spacing.s14),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            formatTimeMs(seekPreviewMs),
                            style = GravitMotion.TabularStyle,
                            fontSize = GxTokens.Type.titleSize,
                            fontWeight = FontWeight.SemiBold,
                            color = CinemaInk
                        )
                        val sign = if (seekDeltaMs >= 0) "+" else "-"
                        Text(
                            "$sign${formatTimeMs(abs(seekDeltaMs))}",
                            style = GravitMotion.TabularStyle,
                            fontSize = GxTokens.Type.footnoteSize,
                            fontWeight = FontWeight.SemiBold,
                            color = CinemaInkMuted
                        )
                        Spacer(Modifier.height(GxTokens.Spacing.s10))
                        Box(
                            modifier = Modifier
                                .width(GxTokens.Size.previewThumbWidth - GxTokens.Spacing.s12)
                                .height(GxTokens.Spacing.s4)
                                .clip(CircleShape)
                                .background(GxTokens.Colors.VideoHud.trackNeutral)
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
                        modifier = Modifier.padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s10),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
                    ) {
                        CircularProgressIndicator(
                            color = CinemaInk,
                            strokeWidth = GxTokens.Spacing.s2,
                            modifier = Modifier.size(GxTokens.Size.iconSmall)
                        )
                        Text(
                            "Buffering…",
                            style = GxType.Footnote.copy(fontWeight = FontWeight.Medium),
                            color = CinemaInk
                        )
                    }
                }
            }

            if (activeMode == ActiveGestureMode.LONG_PRESS_2X || activeMode == ActiveGestureMode.SPEED_2F) {
                val shownSpeed = if (activeMode == ActiveGestureMode.LONG_PRESS_2X) longPressDisplaySpeed else playbackSpeed
                GravitGlassSurface(
                    shape = RoundedCornerShape(GxTokens.Radius.dock),
                    fillColor = CinemaGlass,
                    borderColor = CinemaBorder,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = if (controlsVisible && !isLocked) GxTokens.Spacing.s72 + GxTokens.Spacing.s4 else GxTokens.Spacing.s18)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = GxTokens.Spacing.s18, vertical = GxTokens.Spacing.s8),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.FastForward, contentDescription = null, tint = CinemaInk, modifier = Modifier.size(GxTokens.Size.iconSmall))
                            Spacer(Modifier.width(GxTokens.Spacing.s6))
                            Text(
                                String.format(java.util.Locale.US, "%.2fx", shownSpeed),
                                style = GravitMotion.TabularStyle,
                                color = CinemaInk,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = GxTokens.Type.subheadSize
                            )
                        }
                        if (activeMode == ActiveGestureMode.LONG_PRESS_2X) {
                            Text(
                                "Slide ← / → to adjust speed",
                                style = GxType.Caption,
                                color = CinemaInkMuted
                            )
                        }
                    }
                }
            }

            if (abs(targetZoomScale - 1f) > 0.02f && !controlsVisible && activeMode == ActiveGestureMode.NONE) {
                GravitGlassSurface(
                    shape = CircleShape,
                    fillColor = CinemaGlass,
                    borderColor = CinemaBorder,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(top = GxTokens.Spacing.s18, end = GxTokens.Spacing.s16)
                        .gravitPressScale(pressedScale = 0.94f, enableHaptic = true) {
                            updateZoom(1f)
                            panOffset = Offset.Zero
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s6),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.ZoomIn, contentDescription = null, tint = CinemaInk, modifier = Modifier.size(GxTokens.Size.iconSmall))
                        Spacer(Modifier.width(GxTokens.Spacing.s6))
                        Text(
                            "${(targetZoomScale * 100).roundToInt()}% · Reset",
                            style = GravitMotion.TabularStyle,
                            fontSize = GxTokens.Type.footnoteSize,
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
                    .padding(horizontal = GxTokens.Spacing.s36)
            ) {
                GravitGlassSurface(shape = CircleShape, fillColor = CinemaGlass, borderColor = CinemaBorder) {
                    Row(
                        modifier = Modifier.padding(horizontal = GxTokens.Spacing.s18, vertical = GxTokens.Spacing.s12),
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
                            Spacer(Modifier.width(GxTokens.Spacing.s6))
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
                .padding(GxTokens.Spacing.s20)
        ) {
            GravitGlassSurface(
                shape = CircleShape,
                fillColor = CinemaGlass,
                borderColor = CinemaBorder,
                modifier = Modifier
                    .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                    .gravitPressScale(enableHaptic = true) {
                        isLocked = false
                        controlsVisible = true
                        onLockChanged(false)
                    }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s12),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.LockOpen, contentDescription = "Unlock", tint = CinemaInk, modifier = Modifier.size(GxTokens.Size.iconMedium))
                    Spacer(Modifier.width(GxTokens.Spacing.s8))
                    Text("Tap to unlock", style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold), color = CinemaInk)
                }
            }
        }

        // 6b. GX Jam participant, chat & reaction HUD overlay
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
                onRespondReadyCheck = onRespondJamReadyCheck,
                onForceReadyCheckStart = onForceJamReadyCheckStart,
                onOpenQueue = onOpenJamQueue,
                drawModeActive = jamDrawModeActive,
                onToggleDrawMode = onToggleJamDrawMode,
                onSetVoiceTalking = onSetJamVoiceTalking,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .displayCutoutPadding()
                    .padding(
                        end = GxTokens.Spacing.s16,
                        top = GxTokens.Spacing.s12
                    )
            )

            val floatingBottomOffset by androidx.compose.animation.core.animateDpAsState(
                targetValue = if (controlsVisible && !isLocked && playbackErrorMessage == null) {
                    GxTokens.Spacing.s92 + GxTokens.Spacing.s40
                } else {
                    GxTokens.Spacing.s32
                },
                animationSpec = if (reduceMotion) snap() else GravitMotion.uiSpring(),
                label = "jamFloatingBottomOffset"
            )
            if (settings.jamShowReactions) {
                JamFloatingReactionsOverlay(
                    reactions = jamFloatingReactions,
                    reduceMotion = reduceMotion,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = GxTokens.Spacing.s20, bottom = floatingBottomOffset)
                )
            }
            JamReadyCountdownOverlay(
                countdownSec = jamSessionState.countdownSec,
                modifier = Modifier.align(Alignment.Center)
            )

            if (!showJamChat) {
                JamFloatingChatOverlay(
                    messages = jamChatMessages,
                    reduceMotion = reduceMotion,
                    onOpenChat = { showJamChat = true },
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .navigationBarsPadding()
                        .padding(start = GxTokens.Spacing.s16, bottom = floatingBottomOffset)
                )
            }
        }

        AnimatedVisibility(
            visible = controlsVisible && !isLocked && !isInPipMode && playbackErrorMessage == null,
            enter = if (reduceMotion) fadeIn(snap()) else fadeIn(GravitMotion.uiSpring()),
            exit = if (reduceMotion) fadeOut(snap()) else fadeOut(GravitMotion.uiSpring()),
            modifier = Modifier.fillMaxSize()
        ) {
            val resTag = remember(videoWidth, videoHeight, videoResolution) {
                when {
                    videoHeight >= 2160 || videoWidth >= 3840 -> "4K"
                    videoHeight >= 1440 -> "1440p"
                    videoHeight >= 1080 -> "1080p"
                    videoHeight >= 720 -> "720p"
                    videoHeight >= 480 -> "480p"
                    videoHeight > 0 -> "${videoHeight}p"
                    videoResolution.isNotBlank() && videoResolution != "Auto" -> videoResolution
                    else -> ""
                }
            }
            val speedChipLabel = remember(playbackSpeed) {
                when {
                    abs(playbackSpeed - 1f) < 0.01f -> "1×"
                    abs(playbackSpeed * 10f - (playbackSpeed * 10f).roundToInt()) < 0.01f ->
                        String.format(java.util.Locale.US, "%.1f×", playbackSpeed)
                    else -> String.format(java.util.Locale.US, "%.2f×", playbackSpeed)
                }
            }
            val metaSummary = remember(resTag, playbackSpeed, speedChipLabel, muted, aspectMode, screenOrientationMode, settings.autoRotateToVideo) {
                buildList {
                    if (resTag.isNotEmpty()) add(resTag)
                    if (aspectMode != AspectMode.FIT) add(aspectMode.label)
                    if (abs(playbackSpeed - 1f) > 0.01f) add(speedChipLabel)
                    if (muted) add("Muted")
                }.joinToString(" · ")
            }

            Box(modifier = Modifier.fillMaxSize()) {
                // Soft backdrop dim + protective cinema edge scrims
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.24f))
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(GxTokens.Spacing.s92 + GxTokens.Spacing.s24)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(GxTokens.Size.previewThumbWidth + GxTokens.Spacing.s40)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.50f), Color.Black.copy(alpha = 0.88f))
                            )
                        )
                )

                if (showSpeedPicker || showQualityPicker) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                showSpeedPicker = false
                                showQualityPicker = false
                            }
                    )
                }

                // Top Row: Glass Back + Clean Title/Meta + Unified Top Action Pill (Rotate & Cast)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .displayCutoutPadding()
                        .padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s10),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
                ) {
                    GravitGlassSurface(
                        shape = CircleShape,
                        fillColor = CinemaGlass,
                        borderColor = CinemaBorder
                    ) {
                        GravitHudIconButton(
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            onClick = onBack,
                            buttonSize = GxTokens.Size.hudSecondaryButton,
                            iconSize = GxTokens.Size.iconStandard,
                            containerColor = Color.Transparent,
                            modifier = Modifier.testTag("player_back_button")
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(
                                end = if (jamSessionState.active && settings.jamShowHudChip) {
                                    GxTokens.Spacing.s48 * 4 + GxTokens.Spacing.s16
                                } else {
                                    0.dp
                                }
                            ),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = title,
                            style = GxType.Headline,
                            color = CinemaInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (metaSummary.isNotEmpty() && !jamSessionState.active) {
                            Spacer(Modifier.height(GxTokens.Spacing.s2))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                            ) {
                                if (videoTracks.size > 1 && resTag.isNotEmpty()) {
                                    Text(
                                        text = resTag,
                                        style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                                        color = CinemaInk,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(GxTokens.Radius.chip))
                                            .background(CinemaBorder)
                                            .clickable {
                                                showSpeedPicker = false
                                                showQualityPicker = !showQualityPicker
                                            }
                                            .padding(horizontal = GxTokens.Spacing.s6, vertical = GxTokens.Spacing.s2)
                                    )
                                    val restMeta = remember(playbackSpeed, speedChipLabel, muted, aspectMode) {
                                        buildList {
                                            if (aspectMode != AspectMode.FIT) add(aspectMode.label)
                                            if (abs(playbackSpeed - 1f) > 0.01f) add(speedChipLabel)
                                            if (muted) add("Muted")
                                        }.joinToString(" · ")
                                    }
                                    if (restMeta.isNotEmpty()) {
                                        Text(
                                            text = restMeta,
                                            style = GxType.Caption,
                                            color = CinemaInkMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                } else {
                                    Text(
                                        text = metaSummary,
                                        style = GxType.Caption,
                                        color = CinemaInkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    if (!jamSessionState.active) {
                        GravitGlassSurface(
                            shape = CircleShape,
                            fillColor = CinemaGlass,
                            borderColor = CinemaBorder
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = GxTokens.Spacing.s4)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    GravitHudIconButton(
                                        icon = Icons.Default.ScreenRotation,
                                        contentDescription = "Rotate screen (${screenOrientationMode.label})",
                                        onClick = {
                                            val next = onToggleScreenOrientation()
                                            showModeToast("Orientation: ${next.label}")
                                        },
                                        onLongClick = {
                                            onResetAutoOrientation()
                                            showModeToast("Auto-rotate: Match video")
                                        },
                                        buttonSize = GxTokens.Size.hudSecondaryButton,
                                        iconSize = GxTokens.Size.iconMedium,
                                        containerColor = Color.Transparent,
                                        iconTint = if (screenOrientationMode != ScreenOrientationMode.AUTO) {
                                            CinemaInk
                                        } else {
                                            CinemaInk.copy(alpha = 0.90f)
                                        },
                                        modifier = Modifier.testTag("player_rotate_button")
                                    )
                                    if (screenOrientationMode == ScreenOrientationMode.AUTO && settings.autoRotateToVideo) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(top = GxTokens.Spacing.s10, end = GxTokens.Spacing.s10)
                                                .size(GxTokens.Spacing.s5)
                                                .clip(CircleShape)
                                                .background(GxTokens.Colors.Dark.green)
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .width(GxTokens.Spacing.hairline)
                                        .height(GxTokens.Spacing.s18)
                                        .background(CinemaBorder)
                                )
                                GravitHudIconButton(
                                    icon = if (castUiState.isCasting) Icons.Default.CastConnected else Icons.Default.Cast,
                                    contentDescription = if (castUiState.isCasting) "Connected to Chromecast" else "Cast to Chromecast",
                                    onClick = {
                                        onRefreshCastRoutes()
                                        showCastSheet = true
                                    },
                                    buttonSize = GxTokens.Size.hudSecondaryButton,
                                    iconSize = GxTokens.Size.iconMedium,
                                    containerColor = Color.Transparent,
                                    iconTint = if (castUiState.isCasting) GxTokens.Colors.Dark.blue else CinemaInk,
                                    modifier = Modifier.testTag("player_cast_button")
                                )
                            }
                        }
                    }
                }

                // Centered Hero Transport Controls (hidden while gesture HUD / buffering / tap seek overlay active)
                if (activeMode == ActiveGestureMode.NONE &&
                    !isBuffering &&
                    tapFeedbackZone == TapZone.NONE &&
                    settings.firstPlayGuideSeen
                ) {
                    PlayerCenterTransport(
                        isPlaying = isPlaying,
                        isEnded = isEnded,
                        hasPrev = hasPrev,
                        hasNext = hasNext,
                        isCompact = isCompactHud,
                        onPrevVideo = onPrevVideo,
                        onSeekBackward = { onSeekBy(-10_000L) },
                        onTogglePlayPause = onTogglePlayPause,
                        onReplay = onReplay,
                        onSeekForward = { onSeekBy(10_000L) },
                        onNextVideo = onNextVideo,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                // Bottom HUD: Optional inline Speed / Stream Quality strip + Timeline + Unified Frosted Control Dock
                BoxWithConstraints(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .displayCutoutPadding()
                        .padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s12),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    val isVeryNarrow = maxWidth < 380.dp
                    Column(
                        modifier = Modifier
                            .widthIn(max = GxTokens.Size.maxContentWidth)
                            .fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (showSpeedPicker) {
                            GravitGlassSurface(
                                shape = RoundedCornerShape(GxTokens.Radius.sheet),
                                fillColor = CinemaGlass,
                                borderColor = CinemaBorder
                            ) {
                                FlowRow(
                                    modifier = Modifier.padding(horizontal = GxTokens.Spacing.s10, vertical = GxTokens.Spacing.s6),
                                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4, Alignment.CenterHorizontally),
                                    verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
                                ) {
                                    GravitHudPill(
                                        text = "−",
                                        tint = CinemaInk,
                                        horizontalPadding = GxTokens.Spacing.s10,
                                        onClick = {
                                            onChangeSpeed((playbackSpeed - GestureEngine.SPEED_STEP).coerceAtLeast(GestureEngine.MIN_SPEED))
                                        }
                                    )
                                    listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f).forEach { spd ->
                                        val selected = abs(playbackSpeed - spd) < 0.02f
                                        val lbl = when {
                                            abs(spd - 1f) < 0.01f -> "1×"
                                            abs(spd - 2f) < 0.01f -> "2×"
                                            abs(spd - 3f) < 0.01f -> "3×"
                                            else -> "${spd}×"
                                        }
                                        GravitHudPill(
                                            text = lbl,
                                            tint = CinemaInk,
                                            active = selected,
                                            horizontalPadding = GxTokens.Spacing.s10,
                                            onClick = {
                                                onChangeSpeed(spd)
                                                showSpeedPicker = false
                                            }
                                        )
                                    }
                                    GravitHudPill(
                                        text = "+",
                                        tint = CinemaInk,
                                        horizontalPadding = GxTokens.Spacing.s10,
                                        onClick = {
                                            onChangeSpeed((playbackSpeed + GestureEngine.SPEED_STEP).coerceAtMost(GestureEngine.MAX_SPEED))
                                        }
                                    )
                                }
                            }
                            Spacer(Modifier.height(GxTokens.Spacing.s8))
                        } else if (showQualityPicker && videoTracks.size > 1) {
                            GravitGlassSurface(
                                shape = RoundedCornerShape(GxTokens.Radius.sheet),
                                fillColor = CinemaGlass,
                                borderColor = CinemaBorder
                            ) {
                                FlowRow(
                                    modifier = Modifier.padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s8),
                                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6),
                                    verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                                ) {
                                    GravitHudPill(
                                        text = "Auto",
                                        tint = CinemaInk,
                                        active = videoTracks.none { it.selected },
                                        horizontalPadding = GxTokens.Spacing.s10,
                                        onClick = {
                                            onSelectVideoTrack(null)
                                            showQualityPicker = false
                                        }
                                    )
                                    videoTracks.forEach { tr ->
                                        GravitHudPill(
                                            text = tr.label,
                                            tint = CinemaInk,
                                            active = tr.selected,
                                            horizontalPadding = GxTokens.Spacing.s10,
                                            onClick = {
                                                onSelectVideoTrack(tr)
                                                showQualityPicker = false
                                            }
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(GxTokens.Spacing.s8))
                        }

                        PlayerTimelineSection(
                            videoUri = videoUri,
                            positionState = positionState,
                            durationState = durationState,
                            abLoop = abLoop,
                            bookmarks = bookmarks,
                            chapters = chapters,
                            pinnedReactions = jamSessionState.pinnedReactions,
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
                            onToggleRemainingTime = onToggleRemainingTime,
                            onReplayPinnedReaction = onReplayJamPinnedReaction
                        )

                        Spacer(Modifier.height(GxTokens.Spacing.s6))

                        // Unified Single-Row Frosted Control Dock
                        GravitGlassSurface(
                            shape = CircleShape,
                            fillColor = CinemaGlass,
                            borderColor = CinemaBorder
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = GxTokens.Spacing.s8, vertical = GxTokens.Spacing.s4),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s2)
                                ) {
                                    GravitHudIconButton(
                                        icon = Icons.Default.Lock,
                                        contentDescription = "Lock controls",
                                        onClick = {
                                            isLocked = true
                                            showUnlockButton = true
                                            showSpeedPicker = false
                                            showQualityPicker = false
                                            onLockChanged(true)
                                        },
                                        buttonSize = GxTokens.Size.hudSecondaryButton,
                                        visualSize = GxTokens.Spacing.s40,
                                        iconSize = GxTokens.Size.iconMedium,
                                        modifier = Modifier.testTag("player_lock_button")
                                    )
                                    GravitHudPill(
                                        text = speedChipLabel,
                                        tint = CinemaInk,
                                        active = showSpeedPicker || abs(playbackSpeed - 1f) > 0.01f,
                                        horizontalPadding = GxTokens.Spacing.s10,
                                        compactPillHeight = GxTokens.Spacing.s36 + GxTokens.Spacing.s2,
                                        onClick = {
                                            showQualityPicker = false
                                            showSpeedPicker = !showSpeedPicker
                                        }
                                    )
                                    val subsActive = hasSubtitles && subtitlesEnabled
                                    GravitHudIconButton(
                                        icon = Icons.Default.ClosedCaption,
                                        contentDescription = "Subtitles",
                                        onClick = onToggleSubtitles,
                                        buttonSize = GxTokens.Size.hudSecondaryButton,
                                        visualSize = GxTokens.Spacing.s40,
                                        iconSize = GxTokens.Size.iconMedium,
                                        containerColor = if (subsActive) CinemaInk.copy(alpha = 0.16f) else Color.Transparent,
                                        borderColor = if (subsActive) CinemaInk.copy(alpha = 0.42f) else Color.Transparent,
                                        iconTint = if (subsActive) CinemaInk else CinemaInk.copy(alpha = 0.68f),
                                        modifier = Modifier.testTag("player_subs_button")
                                    )
                                    if (!isVeryNarrow) {
                                        GravitHudIconButton(
                                            icon = if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                            contentDescription = if (muted) "Unmute" else "Mute",
                                            onClick = onToggleMute,
                                            buttonSize = GxTokens.Size.hudSecondaryButton,
                                            visualSize = GxTokens.Spacing.s40,
                                            iconSize = GxTokens.Size.iconMedium,
                                            containerColor = if (muted) CinemaInk.copy(alpha = 0.16f) else Color.Transparent,
                                            borderColor = if (muted) CinemaInk.copy(alpha = 0.42f) else Color.Transparent,
                                            iconTint = if (muted) CinemaInk else CinemaInk.copy(alpha = 0.86f),
                                            modifier = Modifier.testTag("player_mute_button")
                                        )
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s2)
                                ) {
                                    AspectRatioCycleButton(
                                        aspectMode = aspectMode,
                                        showLabel = true,
                                        onClick = {
                                            val all = AspectMode.entries
                                            val nextMode = all[(all.indexOf(aspectMode) + 1) % all.size]
                                            showSpeedPicker = false
                                            showQualityPicker = false
                                            onCycleAspect()
                                            panOffset = Offset.Zero
                                            showModeToast("Ratio · ${nextMode.label}")
                                        }
                                    )
                                    GravitHudIconButton(
                                        icon = Icons.Default.MoreHoriz,
                                        contentDescription = "More options",
                                        onClick = onOpenToolsSheet,
                                        buttonSize = GxTokens.Size.hudSecondaryButton,
                                        visualSize = GxTokens.Spacing.s40,
                                        iconSize = GxTokens.Size.iconStandard,
                                        modifier = Modifier.testTag("player_more_button")
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 7b. First-play 5-second gesture guide overlay (never shown again once dismissed)
        if (!settings.firstPlayGuideSeen && !isInPipMode && playbackErrorMessage == null) {
            FirstPlayGestureGuideOverlay(
                reduceMotion = reduceMotion,
                onDismiss = onDismissFirstPlayGuide,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // 7c. Playback error overlay (plain sentence + single action)
        if (!playbackErrorMessage.isNullOrBlank() && !isInPipMode) {
            PlaybackErrorOverlay(
                message = playbackErrorMessage,
                onRetry = onRetryPlayback,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // 7c. Skip intro glass pill (bottom-right when active chapter matches intro/opening/OP)
        PlayerSkipIntroOverlay(
            chapters = chapters,
            isInPipMode = isInPipMode,
            isLocked = isLocked,
            playbackErrorMessage = playbackErrorMessage,
            controlsVisible = controlsVisible,
            reduceMotion = reduceMotion,
            positionState = positionState,
            durationState = durationState,
            onSkipToMs = onSeekTo
        )

        // 7d. Up Next Card (final 10 seconds of video > 30s)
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

        if (showCastSheet) {
            CastDeviceSheet(
                castUiState = castUiState,
                onSelectRoute = { routeId ->
                    onSelectCastRoute(routeId)
                    showCastSheet = false
                },
                onTogglePlayPause = onToggleCastPlayPause,
                onDisconnect = {
                    onDisconnectCast()
                    showCastSheet = false
                },
                onDismiss = { showCastSheet = false }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CastDeviceSheet(
    castUiState: com.playx.player.cast.CastSessionUiState,
    onSelectRoute: (String) -> Unit,
    onTogglePlayPause: () -> Unit,
    onDisconnect: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = GravitElevated,
        contentColor = GravitTextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GxTokens.Spacing.s24, vertical = GxTokens.Spacing.s16)
                .testTag("cast_device_sheet"),
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
        ) {
            Text(
                text = if (castUiState.isCasting) {
                    "Casting to ${castUiState.activeDeviceName ?: "Chromecast"}"
                } else {
                    "Cast to TV"
                },
                style = GxType.Title,
                color = GravitTextPrimary
            )
            if (castUiState.isCasting) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    GravitPillButton(
                        text = if (castUiState.isPlayingRemote) "Pause" else "Play",
                        primary = true,
                        onClick = onTogglePlayPause,
                        modifier = Modifier.weight(1f)
                    )
                    GravitPillButton(
                        text = "Disconnect",
                        primary = false,
                        onClick = onDisconnect,
                        modifier = Modifier.weight(1f).testTag("cast_disconnect_btn")
                    )
                }
            } else if (castUiState.routes.isEmpty()) {
                Text(
                    text = "No Chromecast devices found on your Wi-Fi network.",
                    style = GxType.Subhead,
                    color = GravitTextSecondaryAccessible
                )
            } else {
                castUiState.routes.forEach { route ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                            .clip(RoundedCornerShape(GxTokens.Radius.card))
                            .background(if (route.isConnected) GravitPillFill else GravitPitch.copy(alpha = 0.08f))
                            .clickable { onSelectRoute(route.id) }
                            .padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s12),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
                        ) {
                            Icon(
                                imageVector = if (route.isConnected) Icons.Default.CastConnected else Icons.Default.Cast,
                                contentDescription = null,
                                tint = GravitTextPrimary,
                                modifier = Modifier.size(GxTokens.Size.iconStandard)
                            )
                            Text(
                                text = route.name,
                                style = GxType.Body,
                                color = GravitTextPrimary
                            )
                        }
                    }
                }
            }
            if (!castUiState.errorMessage.isNullOrBlank()) {
                Text(
                    text = castUiState.errorMessage,
                    style = GxType.Footnote,
                    color = GxTokens.Colors.Dark.red
                )
            }
            Spacer(Modifier.height(GxTokens.Spacing.s12))
        }
    }
}

@Composable
private fun PlayerTimelineSection(
    videoUri: android.net.Uri?,
    positionState: State<Long>,
    durationState: State<Long>,
    abLoop: ABLoopState,
    bookmarks: List<VideoBookmark>,
    chapters: List<VideoChapter> = emptyList(),
    pinnedReactions: List<JamPinnedReaction>,
    isScrubbingBar: Boolean,
    scrubBarTargetMs: Long,
    showRemainingTime: Boolean,
    reduceMotion: Boolean,
    onScrubStart: (Long) -> Unit,
    onScrubMove: (Long) -> Unit,
    onScrubEnd: () -> Unit,
    onToggleRemainingTime: () -> Unit,
    onReplayPinnedReaction: (Long) -> Unit
) {
    val probe = LocalPlayerRecompositionProbe.current
    if (probe != null) {
        SideEffect { probe.onTimelineSection() }
    }

    TimelineScrubPreviewBubble(
        videoUri = videoUri,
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
            chapters = chapters,
            pinnedReactions = pinnedReactions,
            isScrubbing = isScrubbingBar,
            scrubBarTargetMs = scrubBarTargetMs,
            reduceMotion = reduceMotion,
            onScrubStart = onScrubStart,
            onScrubMove = onScrubMove,
            onScrubEnd = onScrubEnd,
            onReplayPinnedReaction = onReplayPinnedReaction,
            modifier = Modifier
                .weight(1f)
                .testTag("player_scrubber")
                .padding(horizontal = GxTokens.Spacing.s10)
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
    videoUri: android.net.Uri?,
    visible: Boolean,
    targetMs: Long,
    reduceMotion: Boolean
) {
    val context = LocalContext.current
    val bucketMs = (targetMs / 1_000L) * 1_000L
    var previewBitmap by remember(videoUri) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(videoUri, visible, bucketMs) {
        if (!visible || videoUri == null) return@LaunchedEffect
        delay(60L)
        ThumbnailCache.loadFrameAt(
            context = context,
            uri = videoUri,
            positionMs = bucketMs,
            targetWidth = 320,
            targetHeight = 180
        )?.let { previewBitmap = it }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(snap()),
        exit = fadeOut(GravitMotion.adaptiveSpring(reduceMotion))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = GxTokens.Spacing.s8),
            contentAlignment = Alignment.Center
        ) {
            GravitGlassSurface(
                shape = RoundedCornerShape(GxTokens.Radius.card),
                fillColor = CinemaGlass,
                borderColor = CinemaBorder
            ) {
                Column(
                    modifier = Modifier.padding(GxTokens.Spacing.s6),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
                ) {
                    val bmp = previewBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp,
                            contentDescription = "Preview frame",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(width = GxTokens.Size.previewThumbWidth, height = GxTokens.Size.previewThumbHeight)
                                .clip(RoundedCornerShape(GxTokens.Radius.chip))
                        )
                    }
                    Text(
                        text = formatTimeMs(targetMs),
                        style = GravitMotion.TabularStyle,
                        color = CinemaInk,
                        fontSize = GxTokens.Type.footnoteSize,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = GxTokens.Spacing.s8, vertical = GxTokens.Spacing.s2)
                    )
                }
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
    chapters: List<VideoChapter> = emptyList(),
    pinnedReactions: List<JamPinnedReaction>,
    isScrubbing: Boolean,
    scrubBarTargetMs: Long,
    reduceMotion: Boolean,
    onScrubStart: (Long) -> Unit,
    onScrubMove: (Long) -> Unit,
    onScrubEnd: () -> Unit,
    onReplayPinnedReaction: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeDuration = durationState.value.coerceAtLeast(1L)
    val shownPositionMs = if (isScrubbing) scrubBarTargetMs else positionState.value
    GravitCapsuleScrubber(
        positionMs = shownPositionMs,
        durationMs = safeDuration,
        abLoop = abLoop,
        bookmarks = bookmarks,
        chapters = chapters,
        pinnedReactions = pinnedReactions,
        isScrubbing = isScrubbing,
        reduceMotion = reduceMotion,
        onScrubStart = onScrubStart,
        onScrubMove = onScrubMove,
        onScrubEnd = onScrubEnd,
        onReplayPinnedReaction = onReplayPinnedReaction,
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
                .padding(start = GxTokens.Spacing.s24, end = GxTokens.Spacing.s24, bottom = effectiveBottomPadding)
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
                .clip(RoundedCornerShape(GxTokens.Radius.chip))
                .background(
                    when {
                        subPressed -> GxTokens.Colors.VideoHud.trackNeutral
                        subStyle.backgroundEnabled -> GxTokens.Colors.VideoHud.scrimBottom
                        else -> Color.Transparent
                    }
                )
                .padding(
                    horizontal = if (subStyle.backgroundEnabled || subPressed) GxTokens.Spacing.s12 else GxTokens.Spacing.s4,
                    vertical = if (subStyle.backgroundEnabled || subPressed) GxTokens.Spacing.s6 else GxTokens.Spacing.s2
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
fun SkipIntroGlassPill(
    onSkip: () -> Unit,
    reduceTransparency: Boolean = rememberReduceTransparency(),
    modifier: Modifier = Modifier
) {
    val pillShape = RoundedCornerShape(GxTokens.Radius.dock)
    val fill = if (reduceTransparency) GxTokens.Colors.VideoHud.solidFallback else GxTokens.Colors.VideoHud.glass
    GravitGlassSurface(
        shape = pillShape,
        fillColor = fill,
        borderColor = GxTokens.Colors.VideoHud.border,
        modifier = modifier
            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
            .clip(pillShape)
            .clickable(onClick = onSkip)
            .testTag("skip_intro_pill")
    ) {
        Text(
            text = "Skip intro",
            style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
            color = GxTokens.Colors.VideoHud.text,
            modifier = Modifier.padding(
                horizontal = GxTokens.Spacing.s16,
                vertical = GxTokens.Spacing.s10
            )
        )
    }
}

@Composable
private fun BoxScope.PlayerSkipIntroOverlay(
    chapters: List<VideoChapter>,
    isInPipMode: Boolean,
    isLocked: Boolean,
    playbackErrorMessage: String?,
    controlsVisible: Boolean,
    reduceMotion: Boolean,
    positionState: State<Long>,
    durationState: State<Long>,
    onSkipToMs: (Long) -> Unit
) {
    val activeIntro by remember(chapters, isInPipMode, isLocked, playbackErrorMessage) {
        derivedStateOf {
            if (isInPipMode || isLocked || playbackErrorMessage != null || chapters.isEmpty()) {
                null
            } else {
                activeIntroChapter(chapters, positionState.value, durationState.value)
            }
        }
    }
    AnimatedVisibility(
        visible = activeIntro != null,
        enter = fadeIn(GravitMotion.adaptiveSpring(reduceMotion)),
        exit = fadeOut(GravitMotion.adaptiveSpring(reduceMotion)),
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .navigationBarsPadding()
            .displayCutoutPadding()
            .padding(
                end = GxTokens.Spacing.s16,
                bottom = if (controlsVisible) GxTokens.Spacing.s92 + GxTokens.Spacing.s32 else GxTokens.Spacing.s24
            )
    ) {
        val targetMs = activeIntro?.endMs ?: 0L
        SkipIntroGlassPill(onSkip = { onSkipToMs(targetMs) })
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
            .padding(end = GxTokens.Spacing.s14, bottom = if (controlsVisible) GxTokens.Spacing.s92 + GxTokens.Spacing.s32 else GxTokens.Spacing.s18)
    ) {
        val remSec = ((durationState.value - positionState.value).coerceAtLeast(0L) / 1000L).coerceAtLeast(1L)
        GravitGlassSurface(
            shape = RoundedCornerShape(GxTokens.Radius.card),
            fillColor = CinemaGlass,
            borderColor = CinemaBorder
        ) {
            Row(
                modifier = Modifier
                    .widthIn(max = GxTokens.Size.firstPlayGuideBox)
                    .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s10),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "UP NEXT · ${remSec}s",
                        style = GravitMonoStyle,
                        fontSize = GxTokens.Type.captionSize,
                        fontWeight = FontWeight.SemiBold,
                        color = CinemaInkMuted
                    )
                    Text(
                        text = nextTitle.orEmpty(),
                        style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                        color = CinemaInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                GravitHudPill(
                    text = "Play",
                    tint = GxTokens.Colors.Dark.background,
                    active = true,
                    horizontalPadding = GxTokens.Spacing.s10,
                    onClick = onNextVideo
                )
                GravitHudIconButton(
                    icon = Icons.Default.Close,
                    contentDescription = "Dismiss Up Next",
                    onClick = { upNextDismissed = true },
                    buttonSize = GxTokens.Size.touchTargetAndroid,
                    iconSize = GxTokens.Size.iconSmall,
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
    chapters: List<VideoChapter> = emptyList(),
    pinnedReactions: List<JamPinnedReaction>,
    isScrubbing: Boolean,
    reduceMotion: Boolean,
    onScrubStart: (Long) -> Unit,
    onScrubMove: (Long) -> Unit,
    onScrubEnd: () -> Unit,
    onReplayPinnedReaction: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val probe = LocalPlayerRecompositionProbe.current
    if (probe != null) {
        SideEffect { probe.onScrubber() }
    }
    val trackHeight by animateDpAsState(
        targetValue = if (isScrubbing) GxTokens.Size.scrubberTrackActive else GxTokens.Size.scrubberTrackRest,
        animationSpec = if (reduceMotion) snap() else GravitMotion.microSpring(),
        label = "scrubberHeight"
    )
    val thumbRadius by animateDpAsState(
        targetValue = if (isScrubbing) GxTokens.Size.scrubberThumbActive else GxTokens.Size.scrubberThumbRest,
        animationSpec = if (reduceMotion) snap() else GravitMotion.microSpring(),
        label = "scrubberThumb"
    )
    val safeDur = durationMs.coerceAtLeast(1L).toFloat()
    val frac = (positionMs.toFloat() / safeDur).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .height(GxTokens.Size.scrubberHitHeight)
            .pointerInput(durationMs, pinnedReactions) {
                val hitRadiusPx = GxTokens.Spacing.s16.toPx()
                detectTapGestures { offset ->
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val nearestPin = if (pinnedReactions.isEmpty()) {
                        null
                    } else {
                        pinnedReactions.minByOrNull { pin ->
                            val px = (pin.positionMs.toFloat() / safeDur).coerceIn(0f, 1f) * w
                            abs(px - offset.x)
                        }
                    }
                    if (nearestPin != null) {
                        val px = (nearestPin.positionMs.toFloat() / safeDur).coerceIn(0f, 1f) * w
                        if (abs(px - offset.x) <= hitRadiusPx) {
                            onReplayPinnedReaction(nearestPin.id)
                            return@detectTapGestures
                        }
                    }
                    val ratio = (offset.x / w).coerceIn(0f, 1f)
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
                .height(GxTokens.Spacing.s24)
        ) {
            val th = trackHeight.toPx()
            val cy = size.height / 2f
            val top = cy - th / 2f
            val corner = CornerRadius(th / 2f, th / 2f)

            drawRoundRect(
                color = GxTokens.Colors.VideoHud.trackNeutral,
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
                        color = CinemaInk.copy(alpha = 0.72f),
                        topLeft = Offset(ax, top),
                        size = Size((bx - ax).coerceAtLeast(GxTokens.Size.progressBar.toPx()), th),
                        cornerRadius = corner
                    )
                }
                drawCircle(CinemaInk.copy(alpha = 0.85f), radius = GxTokens.Spacing.s4.toPx(), center = Offset(ax, cy))
            }
            abLoop.pointBMs?.let { b ->
                val bx = (b / safeDur).coerceIn(0f, 1f) * size.width
                drawCircle(CinemaInk.copy(alpha = 0.85f), radius = GxTokens.Spacing.s4.toPx(), center = Offset(bx, cy))
            }

            bookmarks.forEach { bm ->
                val bx = (bm.positionMs / safeDur).coerceIn(0f, 1f) * size.width
                drawCircle(CinemaInk.copy(alpha = 0.90f), radius = GxTokens.Spacing.s4.toPx(), center = Offset(bx, cy))
            }

            chapters.forEach { ch ->
                if (ch.startMs > 0L) {
                    val cx = (ch.startMs / safeDur).coerceIn(0f, 1f) * size.width
                    val tickW = GxTokens.Spacing.s2.toPx()
                    val tickH = GxTokens.Spacing.s12.toPx()
                    drawRoundRect(
                        color = CinemaInk.copy(alpha = 0.85f),
                        topLeft = Offset(cx - tickW / 2f, cy - tickH / 2f),
                        size = Size(tickW, tickH),
                        cornerRadius = CornerRadius(tickW / 2f, tickW / 2f)
                    )
                }
            }

            pinnedReactions.forEach { pin ->
                val px = (pin.positionMs / safeDur).coerceIn(0f, 1f) * size.width
                drawCircle(
                    color = GxTokens.Colors.Dark.blue,
                    radius = GxTokens.Spacing.s4.toPx(),
                    center = Offset(px, cy)
                )
            }

            drawCircle(
                color = CinemaInk.copy(alpha = if (isScrubbing) 0.28f else 0.18f),
                radius = thumbRadius.toPx() * (if (isScrubbing) 2.0f else 1.55f),
                center = Offset(fillW, cy)
            )
            drawCircle(
                color = CinemaInk,
                radius = thumbRadius.toPx(),
                center = Offset(fillW, cy)
            )
        }
    }
}

@Composable
private fun FirstPlayGestureGuideOverlay(
    reduceMotion: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(Unit) {
        delay(GxTokens.Motion.firstPlayOverlayMs.toLong())
        onDismiss()
    }

    val shape = RoundedCornerShape(GxTokens.Radius.sheet)
    GravitGlassSurface(
        shape = shape,
        fillColor = CinemaGlass,
        borderColor = CinemaBorder,
        modifier = modifier
            .padding(horizontal = GxTokens.Spacing.s24)
            .widthIn(max = GxTokens.Size.firstPlayGuideBox)
            .gxFloatingElevation(shape)
            .testTag("first_play_guide")
            .clickable(onClick = onDismiss)
    ) {
        Column(
            modifier = Modifier.padding(GxTokens.Spacing.s20),
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Playback gestures",
                style = GxType.Headline,
                color = CinemaInk
            )
            FirstPlayGuideItem(Icons.Default.FastForward, "Swipe horizontally to seek", reduceMotion)
            FirstPlayGuideItem(Icons.Default.BrightnessHigh, "Swipe left edge for brightness", reduceMotion)
            FirstPlayGuideItem(Icons.AutoMirrored.Filled.VolumeUp, "Swipe right edge for volume", reduceMotion)
            FirstPlayGuideItem(Icons.Default.TouchApp, "Double tap sides to skip 10 s", reduceMotion)
            Text(
                text = "Tap to dismiss",
                style = GxType.Caption,
                color = CinemaInkMuted
            )
        }
    }
}

@Composable
private fun FirstPlayGuideItem(
    icon: ImageVector,
    label: String,
    reduceMotion: Boolean
) {
    val scale = remember { androidx.compose.animation.core.Animatable(if (reduceMotion) 1f else 0.92f) }
    LaunchedEffect(reduceMotion) {
        if (!reduceMotion) {
            scale.animateTo(1f, GravitMotion.uiSpring())
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = CinemaInk,
            modifier = Modifier.size(GxTokens.Size.iconMedium)
        )
        Text(
            text = label,
            style = GxType.Footnote,
            color = CinemaInk
        )
    }
}

@Composable
private fun PlaybackErrorOverlay(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(GxTokens.Radius.sheet)
    GravitGlassSurface(
        shape = shape,
        fillColor = CinemaGlass,
        borderColor = CinemaBorder,
        modifier = modifier
            .padding(horizontal = GxTokens.Spacing.s24)
            .widthIn(max = GxTokens.Size.firstPlayGuideBox)
            .gxFloatingElevation(shape)
            .testTag("player_error_card")
    ) {
        Column(
            modifier = Modifier.padding(GxTokens.Spacing.s24),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = CinemaInk,
                modifier = Modifier.size(GxTokens.Size.iconStandard)
            )
            Text(
                text = message,
                style = GxType.Subhead,
                color = CinemaInk,
                textAlign = TextAlign.Center
            )
            GravitPillButton(
                text = "Try again",
                primary = true,
                onClick = onRetry
            )
        }
    }
}

@Composable
private fun PlayerCenterTransport(
    isPlaying: Boolean,
    isEnded: Boolean,
    hasPrev: Boolean,
    hasNext: Boolean,
    isCompact: Boolean,
    onPrevVideo: () -> Unit,
    onSeekBackward: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onReplay: () -> Unit,
    onSeekForward: () -> Unit,
    onNextVideo: () -> Unit,
    modifier: Modifier = Modifier
) {
    val recompositionProbe = LocalPlayerRecompositionProbe.current
    if (recompositionProbe != null) {
        SideEffect { recompositionProbe.onHudTransportRow() }
    }
    val gap = if (isCompact) GxTokens.Spacing.s10 else GxTokens.Spacing.s20
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(gap)
    ) {
        GravitHudIconButton(
            icon = Icons.Default.SkipPrevious,
            contentDescription = "Previous video",
            onClick = { if (hasPrev) onPrevVideo() },
            buttonSize = GxTokens.Size.hudSecondaryButton,
            iconSize = GxTokens.Size.iconStandard,
            containerColor = CinemaGlass,
            borderColor = CinemaBorder,
            iconTint = if (hasPrev) CinemaInk else CinemaInk.copy(alpha = 0.34f),
            modifier = Modifier.testTag("player_prev_button")
        )
        GravitHudIconButton(
            icon = Icons.Default.Replay10,
            contentDescription = "Rewind 10 seconds",
            onClick = onSeekBackward,
            buttonSize = GxTokens.Size.touchTargetAndroid,
            iconSize = GxTokens.Size.iconStandard,
            containerColor = CinemaGlass,
            borderColor = CinemaBorder,
            modifier = Modifier.testTag("player_rw10_button")
        )
        Box(
            modifier = Modifier
                .size(GxTokens.Size.playerPlayPauseButton + GxTokens.Spacing.s4)
                .gxFloatingElevation(CircleShape)
                .clip(CircleShape)
                .background(CinemaInk)
                .testTag("player_play_pause")
                .gravitPressScale(pressedScale = 0.90f, enableHaptic = true) {
                    if (isEnded) onReplay() else onTogglePlayPause()
                },
            contentAlignment = Alignment.Center
        ) {
            if (isEnded) {
                Icon(
                    imageVector = Icons.Default.Replay,
                    contentDescription = "Replay",
                    tint = GxTokens.Colors.Dark.background,
                    modifier = Modifier.size(GxTokens.Size.iconStandard + GxTokens.Spacing.s4)
                )
            } else {
                AppleAnimatedPlayPauseIcon(
                    isPlaying = isPlaying,
                    tint = GxTokens.Colors.Dark.background,
                    modifier = Modifier.size(GxTokens.Size.iconStandard + GxTokens.Spacing.s4)
                )
            }
        }
        GravitHudIconButton(
            icon = Icons.Default.Forward10,
            contentDescription = "Forward 10 seconds",
            onClick = onSeekForward,
            buttonSize = GxTokens.Size.touchTargetAndroid,
            iconSize = GxTokens.Size.iconStandard,
            containerColor = CinemaGlass,
            borderColor = CinemaBorder,
            modifier = Modifier.testTag("player_ff10_button")
        )
        GravitHudIconButton(
            icon = Icons.Default.SkipNext,
            contentDescription = "Next video",
            onClick = { if (hasNext) onNextVideo() },
            buttonSize = GxTokens.Size.hudSecondaryButton,
            iconSize = GxTokens.Size.iconStandard,
            containerColor = CinemaGlass,
            borderColor = CinemaBorder,
            iconTint = if (hasNext) CinemaInk else CinemaInk.copy(alpha = 0.34f),
            modifier = Modifier.testTag("player_next_button")
        )
    }
}

@Composable
private fun AspectRatioCycleButton(
    aspectMode: AspectMode,
    showLabel: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val active = aspectMode != AspectMode.FIT
    val bg = if (active) CinemaInk.copy(alpha = 0.16f) else GxTokens.Colors.VideoHud.border
    val border = if (active) CinemaInk.copy(alpha = 0.44f) else CinemaBorder
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = GxTokens.Size.hudSecondaryButton)
            .clip(CircleShape)
            .testTag("player_aspect_button")
            .gravitPressScale(pressedScale = 0.92f, enableHaptic = true, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .height(GxTokens.Spacing.s36 + GxTokens.Spacing.s2)
                .clip(CircleShape)
                .background(bg)
                .border(GxTokens.Spacing.hairline, border, CircleShape)
                .padding(horizontal = GxTokens.Spacing.s12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
        ) {
            AspectModeIcon(
                mode = aspectMode,
                tint = CinemaInk,
                modifier = Modifier.size(GxTokens.Size.iconMedium)
            )
            if (showLabel) {
                Text(
                    text = aspectMode.label,
                    style = GravitMotion.TabularStyle,
                    color = CinemaInk,
                    fontSize = GxTokens.Type.footnoteSize,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun AspectModeIcon(
    mode: AspectMode,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val strokePx = 1.6.dp.toPx()
        val thinStrokePx = 1.2.dp.toPx()
        val pad = size.minDimension * 0.10f
        val left = pad
        val right = size.width - pad
        val top = pad + size.height * 0.08f
        val bottom = size.height - pad - size.height * 0.08f
        val frameW = (right - left).coerceAtLeast(1f)
        val frameH = (bottom - top).coerceAtLeast(1f)
        val corner = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())

        fun drawCornerBrackets(alpha: Float = 0.52f) {
            val leg = frameW * 0.22f
            val c = tint.copy(alpha = alpha)
            val s = Stroke(width = thinStrokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val tl = Path().apply {
                moveTo(left, top + leg); lineTo(left, top); lineTo(left + leg, top)
            }
            val tr = Path().apply {
                moveTo(right - leg, top); lineTo(right, top); lineTo(right, top + leg)
            }
            val bl = Path().apply {
                moveTo(left, bottom - leg); lineTo(left, bottom); lineTo(left + leg, bottom)
            }
            val br = Path().apply {
                moveTo(right - leg, bottom); lineTo(right, bottom); lineTo(right, bottom - leg)
            }
            drawPath(tl, c, style = s)
            drawPath(tr, c, style = s)
            drawPath(bl, c, style = s)
            drawPath(br, c, style = s)
        }

        when (mode) {
            AspectMode.FIT -> {
                drawCornerBrackets(0.55f)
                val innerW = frameW * 0.64f
                val innerH = frameH * 0.60f
                val ix = left + (frameW - innerW) / 2f
                val iy = top + (frameH - innerH) / 2f
                drawRoundRect(
                    color = tint.copy(alpha = 0.16f),
                    topLeft = Offset(ix, iy),
                    size = Size(innerW, innerH),
                    cornerRadius = corner
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(ix, iy),
                    size = Size(innerW, innerH),
                    cornerRadius = corner,
                    style = Stroke(width = strokePx)
                )
            }
            AspectMode.FILL -> {
                drawRoundRect(
                    color = tint.copy(alpha = 0.22f),
                    topLeft = Offset(left, top),
                    size = Size(frameW, frameH),
                    cornerRadius = corner
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(left, top),
                    size = Size(frameW, frameH),
                    cornerRadius = corner,
                    style = Stroke(width = strokePx)
                )
                // Subtle diagonal expand ticks indicating crop-to-fill
                val diag = frameW * 0.20f
                val inset = frameW * 0.16f
                drawLine(
                    tint,
                    Offset(left + inset, top + inset),
                    Offset(left + inset + diag, top + inset + diag * 0.85f),
                    strokeWidth = thinStrokePx,
                    cap = StrokeCap.Round
                )
                drawLine(
                    tint,
                    Offset(right - inset, bottom - inset),
                    Offset(right - inset - diag, bottom - inset - diag * 0.85f),
                    strokeWidth = thinStrokePx,
                    cap = StrokeCap.Round
                )
            }
            AspectMode.STRETCH -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(left, top),
                    size = Size(frameW, frameH),
                    cornerRadius = corner,
                    style = Stroke(width = strokePx)
                )
                val cy = top + frameH / 2f
                val arrowInset = frameW * 0.18f
                val head = frameW * 0.12f
                drawLine(tint, Offset(left + arrowInset, cy), Offset(right - arrowInset, cy), strokeWidth = thinStrokePx, cap = StrokeCap.Round)
                drawLine(tint, Offset(left + arrowInset, cy), Offset(left + arrowInset + head, cy - head), strokeWidth = thinStrokePx, cap = StrokeCap.Round)
                drawLine(tint, Offset(left + arrowInset, cy), Offset(left + arrowInset + head, cy + head), strokeWidth = thinStrokePx, cap = StrokeCap.Round)
                drawLine(tint, Offset(right - arrowInset, cy), Offset(right - arrowInset - head, cy - head), strokeWidth = thinStrokePx, cap = StrokeCap.Round)
                drawLine(tint, Offset(right - arrowInset, cy), Offset(right - arrowInset - head, cy + head), strokeWidth = thinStrokePx, cap = StrokeCap.Round)
            }
            AspectMode.ORIGINAL -> {
                drawCornerBrackets(0.45f)
                val innerW = frameW * 0.44f
                val innerH = frameH * 0.50f
                val ix = left + (frameW - innerW) / 2f
                val iy = top + (frameH - innerH) / 2f
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(ix, iy),
                    size = Size(innerW, innerH),
                    cornerRadius = corner,
                    style = Stroke(width = strokePx)
                )
                drawCircle(tint, radius = 1.4.dp.toPx(), center = Offset(left + frameW / 2f, top + frameH / 2f))
            }
            AspectMode.RATIO_16_9 -> {
                drawCornerBrackets(0.42f)
                val boxW = frameW * 0.90f
                val boxH = frameH * 0.62f
                val bx = left + (frameW - boxW) / 2f
                val by = top + (frameH - boxH) / 2f
                drawRoundRect(
                    color = tint.copy(alpha = 0.18f),
                    topLeft = Offset(bx, by),
                    size = Size(boxW, boxH),
                    cornerRadius = corner
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(bx, by),
                    size = Size(boxW, boxH),
                    cornerRadius = corner,
                    style = Stroke(width = strokePx)
                )
            }
            AspectMode.RATIO_4_3 -> {
                drawCornerBrackets(0.42f)
                val boxW = frameW * 0.60f
                val boxH = frameH * 0.88f
                val bx = left + (frameW - boxW) / 2f
                val by = top + (frameH - boxH) / 2f
                drawRoundRect(
                    color = tint.copy(alpha = 0.18f),
                    topLeft = Offset(bx, by),
                    size = Size(boxW, boxH),
                    cornerRadius = corner
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(bx, by),
                    size = Size(boxW, boxH),
                    cornerRadius = corner,
                    style = Stroke(width = strokePx)
                )
            }
            AspectMode.RATIO_21_9 -> {
                drawCornerBrackets(0.42f)
                val boxW = frameW * 0.94f
                val boxH = frameH * 0.42f
                val bx = left + (frameW - boxW) / 2f
                val by = top + (frameH - boxH) / 2f
                drawRoundRect(
                    color = tint.copy(alpha = 0.22f),
                    topLeft = Offset(bx, by),
                    size = Size(boxW, boxH),
                    cornerRadius = corner
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(bx, by),
                    size = Size(boxW, boxH),
                    cornerRadius = corner,
                    style = Stroke(width = strokePx)
                )
            }
        }
    }
}

@Composable
private fun GravitHudIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    buttonSize: Dp = GxTokens.Size.hudSecondaryButton,
    visualSize: Dp? = null,
    iconSize: Dp = GxTokens.Size.iconStandard,
    containerColor: Color = Color.Transparent,
    borderColor: Color = Color.Transparent,
    iconTint: Color = CinemaInk
) {
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = buttonSize, minHeight = buttonSize)
            .size(buttonSize)
            .clip(CircleShape)
            .then(
                if (visualSize == null) {
                    Modifier
                        .background(containerColor)
                        .then(
                            if (borderColor != Color.Transparent) {
                                Modifier.border(GxTokens.Spacing.hairline, borderColor, CircleShape)
                            } else {
                                Modifier
                            }
                        )
                } else {
                    Modifier
                }
            )
            .gravitPressScale(
                pressedScale = 0.89f,
                enableHaptic = true,
                onLongPress = onLongClick,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        if (visualSize != null) {
            Box(
                modifier = Modifier
                    .size(visualSize)
                    .clip(CircleShape)
                    .background(containerColor)
                    .then(
                        if (borderColor != Color.Transparent) {
                            Modifier.border(GxTokens.Spacing.hairline, borderColor, CircleShape)
                        } else {
                            Modifier
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = contentDescription, tint = iconTint, modifier = Modifier.size(iconSize))
            }
        } else {
            Icon(icon, contentDescription = contentDescription, tint = iconTint, modifier = Modifier.size(iconSize))
        }
    }
}

@Composable
private fun GravitHudPill(
    text: String,
    tint: Color,
    active: Boolean = false,
    horizontalPadding: Dp = GxTokens.Spacing.s12,
    compactPillHeight: Dp? = null,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = GxTokens.Size.hudSecondaryButton)
            .clip(CircleShape)
            .then(
                if (compactPillHeight == null) {
                    Modifier.background(if (active) CinemaInk else GxTokens.Colors.VideoHud.border)
                } else {
                    Modifier
                }
            )
            .gravitPressScale(pressedScale = 0.93f, enableHaptic = true, onClick = onClick)
            .then(
                if (compactPillHeight == null) {
                    Modifier.padding(horizontal = horizontalPadding, vertical = GxTokens.Spacing.s6)
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        if (compactPillHeight != null) {
            Box(
                modifier = Modifier
                    .height(compactPillHeight)
                    .clip(CircleShape)
                    .background(if (active) CinemaInk else GxTokens.Colors.VideoHud.border)
                    .padding(horizontal = horizontalPadding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = text,
                    style = GravitMotion.TabularStyle,
                    color = if (active) GxTokens.Colors.Dark.background else tint,
                    fontSize = GxTokens.Type.footnoteSize,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        } else {
            Text(
                text = text,
                style = GravitMotion.TabularStyle,
                color = if (active) GxTokens.Colors.Dark.background else tint,
                fontSize = GxTokens.Type.footnoteSize,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false
            )
        }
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
    GravitGlassSurface(shape = RoundedCornerShape(GxTokens.Radius.sheet), fillColor = CinemaGlass, borderColor = CinemaBorder, modifier = modifier) {
        Column(
            modifier = Modifier.padding(horizontal = GxTokens.Spacing.s14, vertical = GxTokens.Spacing.s14),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(GxTokens.Size.iconMedium))
            Spacer(Modifier.height(GxTokens.Spacing.s10))
            Box(
                modifier = Modifier
                    .width(GxTokens.Spacing.s8)
                    .height(GxTokens.Spacing.s92 + GxTokens.Spacing.s22)
                    .clip(CircleShape)
                    .background(GxTokens.Colors.VideoHud.trackNeutral)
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
            Spacer(Modifier.height(GxTokens.Spacing.s10))
            Text(label, style = GravitMotion.TabularStyle, color = CinemaInk, fontSize = GxTokens.Type.captionSize, fontWeight = FontWeight.SemiBold)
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
