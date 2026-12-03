package com.playx.player

import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.IBinder
import android.util.Rational
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import com.playx.player.audio.AudioDspController
import com.playx.player.data.SettingsRepository
import com.playx.player.jam.crypto.JamCrypto
import com.playx.player.jam.domain.JamSessionState
import com.playx.player.jam.net.JamUiPhase
import com.playx.player.jam.ui.JamErrorContent
import com.playx.player.jam.ui.JamHostLobbySheetContent
import com.playx.player.jam.ui.JamModalSheet
import com.playx.player.jam.ui.JamProgressContent
import com.playx.player.jam.ui.JamSecurityDetailsContent
import com.playx.player.model.ABLoopState
import com.playx.player.model.AspectMode
import com.playx.player.model.DecoderMode
import com.playx.player.model.LockTarget
import com.playx.player.model.LoopMode
import com.playx.player.model.ScreenOrientationMode
import com.playx.player.model.SubtitleCue
import com.playx.player.model.TrackOption
import com.playx.player.model.VideoBookmark
import com.playx.player.player.GestureEngine
import com.playx.player.player.PlaybackService
import com.playx.player.subtitles.SubtitleParser
import com.playx.player.ui.components.AdvancedToolsSheet
import com.playx.player.ui.components.AudioEqualizerSheet
import com.playx.player.ui.components.MediaPropertiesSheet
import com.playx.player.ui.components.PlaylistAndBookmarksSheet
import com.playx.player.ui.components.SubtitleSettingsSheet
import com.playx.player.ui.components.formatTimeMs
import com.playx.player.ui.screens.PlayerScreen
import com.playx.player.ui.theme.PlayXTheme
import kotlinx.coroutines.delay
import java.io.File
import java.io.FileOutputStream

@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {

    private lateinit var settingsRepository: SettingsRepository
    private lateinit var audioManager: AudioManager
    private val audioDsp = AudioDspController()
    private var playbackService by mutableStateOf<PlaybackService?>(null)
    private var serviceBound = false
    private var activeExoPlayer by mutableStateOf<ExoPlayer?>(null)
    private var activeSessionPlayer by mutableStateOf<Player?>(null)

    private var isInPip by mutableStateOf(false)
    private var backgroundPlayEnabled by mutableStateOf(false)
    private var keySubToggleHandler: (() -> Unit)? = null
    private var keyCueJumpHandler: ((Int) -> Unit)? = null
    private var keyMuteHandler: (() -> Unit)? = null
    private var keyRotateHandler: (() -> Unit)? = null

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? PlaybackService.LocalBinder ?: return
            val svc = binder.getService()
            playbackService = svc
            val s = settingsRepository.settings.value
            svc.setStereoMode(s.stereoMode)
            svc.setHttpUserAgent(s.httpUserAgent)
            val exo = svc.ensurePlayer(s.defaultDecoderMode)
            activeExoPlayer = exo
            activeSessionPlayer = if (svc.jamCoordinator.sessionState.value.active) {
                svc.attachJamWrapper() ?: exo
            } else {
                svc.sessionPlayer ?: exo
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            playbackService = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveMode()

        settingsRepository = SettingsRepository(this)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioDsp.restoreFromSettings(settingsRepository.settings.value)

        val initialUri = intent.data ?: intent.getStringExtra(EXTRA_URI)?.let { Uri.parse(it) }
        if (initialUri == null) {
            finish()
            return
        }

        val initialTitle = intent.getStringExtra(EXTRA_TITLE)
            ?: initialUri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
            ?: "Video"
        val initialSubUri = intent.getStringExtra(EXTRA_SUB_URI)?.let { Uri.parse(it) }
        val playlistUris = intent.getStringArrayListExtra(EXTRA_PLAYLIST_URIS) ?: arrayListOf(initialUri.toString())
        val rawTitles = intent.getStringArrayListExtra(EXTRA_PLAYLIST_TITLES) ?: arrayListOf(initialTitle)
        val playlistTitles = ArrayList(
            playlistUris.indices.map { i -> rawTitles.getOrElse(i) { initialTitle } }
        )
        val startIndex = intent.getIntExtra(EXTRA_START_INDEX, 0).coerceIn(0, (playlistUris.size - 1).coerceAtLeast(0))

        val bindIntent = Intent(this, PlaybackService::class.java).setAction(PlaybackService.ACTION_LOCAL_BIND)
        startService(Intent(this, PlaybackService::class.java))
        serviceBound = bindService(bindIntent, serviceConnection, Context.BIND_AUTO_CREATE)

        var decoderMode by mutableStateOf(settingsRepository.settings.value.defaultDecoderMode)

        setContent {
            var currentIndex by remember { mutableIntStateOf(startIndex) }
            var currentUri by remember { mutableStateOf(Uri.parse(playlistUris.getOrElse(currentIndex) { initialUri.toString() })) }
            var currentTitle by remember { mutableStateOf(playlistTitles.getOrElse(currentIndex) { initialTitle }) }
            val themeSettings by settingsRepository.settings.collectAsState()
            PlayXTheme(
                themeMode = themeSettings.themeMode,
                reduceMotionOverride = themeSettings.reduceMotion
            ) {
                val player = activeExoPlayer
                if (player == null) {
                    Box(modifier = Modifier.fillMaxSize().background(Color.Black))
                    return@PlayXTheme
                }
                val svc = playbackService
                val jamAvailable = remember { JamCrypto.isAvailable }
                val jamCoordinator = svc?.jamCoordinator
                val jamPhase = jamCoordinator?.phase?.collectAsState()?.value ?: JamUiPhase.Idle
                val jamSessionState = jamCoordinator?.sessionState?.collectAsState()?.value ?: JamSessionState()
                val jamChatMessages = jamCoordinator?.chatMessages?.collectAsState()?.value ?: emptyList()
                val jamFloatingReactions = jamCoordinator?.floatingReactions?.collectAsState()?.value ?: emptyList()
                LaunchedEffect(jamSessionState.active, svc, player) {
                    activeSessionPlayer = if (svc != null && jamSessionState.active) {
                        svc.attachJamWrapper() ?: player
                    } else {
                        svc?.detachJamWrapper()
                        player
                    }
                }
                val controlPlayer: Player = activeSessionPlayer ?: player
                var showJamSheet by remember { mutableStateOf(false) }
                val settings by settingsRepository.settings.collectAsState()
                val eqState by audioDsp.state.collectAsState()

                var isPlaying by remember { mutableStateOf(false) }
                var currentPosMs by remember { mutableLongStateOf(0L) }
                var durationMs by remember { mutableLongStateOf(0L) }
                var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
                var aspectMode by remember { mutableStateOf(AspectMode.FIT) }

                val maxSysVol = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
                var volumePercent by remember {
                    val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    mutableIntStateOf((cur * 100) / maxSysVol)
                }
                var brightnessNorm by remember { mutableFloatStateOf(0.55f) }

                var externalCues by remember { mutableStateOf<List<SubtitleCue>>(emptyList()) }
                var embeddedSubtitleText by remember { mutableStateOf<String?>(null) }
                var subSyncOffsetMs by remember { mutableLongStateOf(0L) }
                var subSpeedFloat by remember { mutableFloatStateOf(1.0f) }
                var subVisible by remember { mutableStateOf(true) }

                var audioTracks by remember { mutableStateOf<List<TrackOption>>(emptyList()) }
                var embeddedSubTracks by remember { mutableStateOf<List<TrackOption>>(emptyList()) }
                var externalAudioUri by remember { mutableStateOf<Uri?>(null) }
                var externalAudioName by remember { mutableStateOf<String?>(null) }
                var audioDelayMs by remember { mutableLongStateOf(0L) }
                var muted by remember { mutableStateOf(false) }

                var abLoop by remember { mutableStateOf(ABLoopState()) }
                var sleepTimerRemainingSec by remember { mutableStateOf<Int?>(null) }
                var activeSleepMinutes by remember { mutableStateOf<Int?>(null) }
                var sleepFinishPending by remember { mutableStateOf(false) }
                var videoRotationDeg by remember { mutableIntStateOf(0) }
                var screenOrientationMode by remember { mutableStateOf(ScreenOrientationMode.AUTO) }
                var isTouchLocked by remember { mutableStateOf(false) }
                var isBuffering by remember { mutableStateOf(false) }
                var isEnded by remember { mutableStateOf(false) }
                var videoNaturalWidth by remember { mutableIntStateOf(0) }
                var videoNaturalHeight by remember { mutableIntStateOf(0) }
                var videoUnappliedRotationDeg by remember { mutableIntStateOf(0) }
                var mirrorHorizontal by remember { mutableStateOf(false) }
                var flipVertical by remember { mutableStateOf(false) }
                var videoTrackOff by remember { mutableStateOf(false) }
                var videoResolution by remember { mutableStateOf("Auto") }
                var bookmarks by remember(currentUri) {
                    mutableStateOf(settingsRepository.getBookmarks(currentUri.toString()))
                }

                var showAudioSheet by remember { mutableStateOf(false) }
                var showSubtitleSheet by remember { mutableStateOf(false) }
                var showToolsSheet by remember { mutableStateOf(false) }
                var showQueueSheet by remember { mutableStateOf(false) }
                var showMediaInfoSheet by remember { mutableStateOf(false) }

                val subPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) {
                        externalCues = SubtitleParser.parseFromUri(this, uri)
                        subVisible = true
                        Toast.makeText(this, "Loaded ${externalCues.size} subtitle cues", Toast.LENGTH_SHORT).show()
                    }
                }
                val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) {
                        externalAudioUri = uri
                        externalAudioName = uri.lastPathSegment ?: "External Audio"
                        Toast.makeText(this, "Loaded external audio: $externalAudioName", Toast.LENGTH_SHORT).show()
                    }
                }

                fun advancePlaylist(delta: Int, wrap: Boolean = false): Boolean {
                    if (playlistUris.isEmpty()) return false
                    val nextIdx = if (settings.shuffleEnabled && playlistUris.size > 1) {
                        ((currentIndex + 1 + (System.currentTimeMillis() % (playlistUris.size - 1)).toInt()) % playlistUris.size)
                    } else {
                        val candidate = currentIndex + delta
                        when {
                            candidate in playlistUris.indices -> candidate
                            wrap -> ((candidate % playlistUris.size) + playlistUris.size) % playlistUris.size
                            else -> return false
                        }
                    }
                    currentIndex = nextIdx
                    currentUri = Uri.parse(playlistUris[nextIdx])
                    currentTitle = playlistTitles[nextIdx]
                    return true
                }

                // Switch decoder mode via PlaybackService
                LaunchedEffect(decoderMode) {
                    val svc = playbackService
                    if (svc != null) {
                        activeExoPlayer = svc.ensurePlayer(decoderMode)
                    }
                }

                // Load initial or switched video + optional external audio track
                LaunchedEffect(player, currentUri, externalAudioUri, settings.httpUserAgent) {
                    settingsRepository.setLastPlayedUri(currentUri.toString())
                    videoRotationDeg = 0
                    mirrorHorizontal = false
                    flipVertical = false
                    videoNaturalWidth = 0
                    videoNaturalHeight = 0
                    videoUnappliedRotationDeg = 0
                    isEnded = false
                    val resumeMs = settingsRepository.getResumePosition(currentUri.toString())
                    val mediaItem = MediaItem.Builder()
                        .setUri(currentUri)
                        .setMediaMetadata(
                            MediaMetadata.Builder()
                                .setTitle(currentTitle)
                                .setSubtitle("GX Player")
                                .build()
                        )
                        .build()
                    val extAudio = externalAudioUri
                    if (extAudio != null) {
                        val httpFactory = DefaultHttpDataSource.Factory().setUserAgent(settings.httpUserAgent)
                        val dsFactory = DefaultDataSource.Factory(this@PlayerActivity, httpFactory)
                        val msFactory = DefaultMediaSourceFactory(dsFactory)
                        val videoSource = msFactory.createMediaSource(mediaItem)
                        val audioSource = msFactory.createMediaSource(MediaItem.fromUri(extAudio))
                        player.setMediaSource(MergingMediaSource(videoSource, audioSource))
                    } else if (currentUri.scheme == "gxstream") {
                        val modeBFactory = jamCoordinator?.createModeBDataSourceFactory()
                        if (modeBFactory != null) {
                            val msFactory = DefaultMediaSourceFactory(modeBFactory)
                            player.setMediaSource(msFactory.createMediaSource(mediaItem))
                        } else {
                            player.setMediaItem(mediaItem)
                        }
                    } else {
                        player.setMediaItem(mediaItem)
                    }
                    player.prepare()
                    if (!jamSessionState.active) {
                        if (resumeMs > 1000L) {
                            player.seekTo(resumeMs)
                        }
                        player.playWhenReady = true
                    }
                }

                LaunchedEffect(player, muted) {
                    player.volume = if (muted) 0f else 1f
                }

                LaunchedEffect(player, videoTrackOff) {
                    player.trackSelectionParameters = player.trackSelectionParameters
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, videoTrackOff)
                        .build()
                }

                LaunchedEffect(settings.stereoMode, settings.httpUserAgent) {
                    playbackService?.setStereoMode(settings.stereoMode)
                    playbackService?.setHttpUserAgent(settings.httpUserAgent)
                }

                LaunchedEffect(initialSubUri, currentIndex) {
                    if (currentIndex == startIndex && initialSubUri != null) {
                        externalCues = SubtitleParser.parseFromUri(this@PlayerActivity, initialSubUri)
                    } else {
                        externalCues = emptyList()
                    }
                }

                // Player listeners (playback state, audio session DSP, embedded tracks, loop/auto-advance)
                LaunchedEffect(player) {
                    val listener = object : Player.Listener {
                        override fun onIsPlayingChanged(playing: Boolean) {
                            isPlaying = playing
                        }

                        override fun onPlaybackStateChanged(playbackState: Int) {
                            isBuffering = playbackState == Player.STATE_BUFFERING
                            if (jamSessionState.active) {
                                jamCoordinator?.buildSessionRequests()?.onBuffering(isBuffering)
                            }
                            isEnded = playbackState == Player.STATE_ENDED
                            if (playbackState == Player.STATE_READY) {
                                durationMs = player.duration.coerceAtLeast(0L)
                            } else if (playbackState == Player.STATE_ENDED) {
                                if (sleepFinishPending) {
                                    sleepFinishPending = false
                                    sleepTimerRemainingSec = null
                                    activeSleepMinutes = null
                                    player.pause()
                                    Toast.makeText(this@PlayerActivity, "Sleep timer paused playback", Toast.LENGTH_SHORT).show()
                                    return
                                }
                                when (settings.loopMode) {
                                    LoopMode.ONE -> {
                                        player.seekTo(0L)
                                        player.playWhenReady = true
                                    }
                                    LoopMode.ALL -> {
                                        if (!advancePlaylist(1, wrap = true)) {
                                            player.seekTo(0L)
                                            player.playWhenReady = true
                                        }
                                    }
                                    LoopMode.OFF -> {
                                        advancePlaylist(1, wrap = false)
                                    }
                                }
                            }
                        }

                        override fun onTracksChanged(tracks: Tracks) {
                            val aList = mutableListOf<TrackOption>()
                            val sList = mutableListOf<TrackOption>()
                            tracks.groups.forEachIndexed { gIdx, group ->
                                for (tIdx in 0 until group.length) {
                                    if (!group.isTrackSupported(tIdx)) continue
                                    val fmt = group.getTrackFormat(tIdx)
                                    val lang = fmt.language?.takeIf { it.isNotBlank() && it != "und" }
                                    val title = fmt.label?.takeIf { it.isNotBlank() }
                                    val label = listOfNotNull(title, lang, fmt.sampleMimeType?.substringAfter('/'))
                                        .joinToString(" · ")
                                        .ifBlank { "Track ${tIdx + 1}" }
                                    val opt = TrackOption(gIdx, tIdx, label, group.isTrackSelected(tIdx))
                                    when (group.type) {
                                        C.TRACK_TYPE_AUDIO -> aList.add(opt)
                                        C.TRACK_TYPE_TEXT -> sList.add(opt)
                                    }
                                }
                            }
                            audioTracks = aList
                            embeddedSubTracks = sList
                        }

                        override fun onVideoSizeChanged(videoSize: VideoSize) {
                            if (videoSize.width > 0 && videoSize.height > 0) {
                                val scaledW = (videoSize.width * videoSize.pixelWidthHeightRatio).toInt().coerceAtLeast(1)
                                videoNaturalWidth = scaledW
                                videoNaturalHeight = videoSize.height
                                @Suppress("DEPRECATION")
                                videoUnappliedRotationDeg = videoSize.unappliedRotationDegrees
                                videoResolution = "${videoSize.width} × ${videoSize.height}"
                            }
                        }

                        override fun onAudioSessionIdChanged(audioSessionId: Int) {
                            audioDsp.attachToSession(audioSessionId)
                        }

                        override fun onCues(cueGroup: CueGroup) {
                            embeddedSubtitleText = cueGroup.cues.joinToString("\n") { it.text?.toString().orEmpty() }
                                .takeIf { it.isNotBlank() }
                        }
                    }
                    player.addListener(listener)
                    if (player.audioSessionId > 0) {
                        audioDsp.attachToSession(player.audioSessionId)
                    }
                }

                // Position poll, A-B loop enforcement, and resume checkpoint
                LaunchedEffect(player, abLoop) {
                    var tick = 0
                    while (true) {
                        currentPosMs = player.currentPosition.coerceAtLeast(0L)
                        durationMs = player.duration.coerceAtLeast(0L)
                        isPlaying = player.isPlaying

                        if (abLoop.isActive && currentPosMs >= abLoop.pointBMs!!) {
                            player.seekTo(abLoop.pointAMs!!)
                        }

                        if (tick % 10 == 0 && durationMs > 0L) {
                            settingsRepository.saveResumePosition(currentUri.toString(), currentPosMs, durationMs)
                        }
                        tick++
                        delay(100L)
                    }
                }

                // Sleep timer countdown (supports MX `finish_last_media` option)
                LaunchedEffect(sleepTimerRemainingSec, settings.sleepFinishCurrentVideo) {
                    val rem = sleepTimerRemainingSec ?: return@LaunchedEffect
                    if (rem <= 0) {
                        if (settings.sleepFinishCurrentVideo && player.isPlaying) {
                            sleepFinishPending = true
                            sleepTimerRemainingSec = null
                            Toast.makeText(
                                this@PlayerActivity,
                                "Sleep timer will pause when this video finishes",
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            player.pause()
                            sleepTimerRemainingSec = null
                            activeSleepMinutes = null
                            Toast.makeText(this@PlayerActivity, "Sleep timer paused playback", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        delay(1000L)
                        sleepTimerRemainingSec = rem - 1
                    }
                }

                fun applyBrightness(norm: Float) {
                    brightnessNorm = norm.coerceIn(0f, 1f)
                    val lp = window.attributes
                    lp.screenBrightness = GestureEngine.brightnessFromNormalized(brightnessNorm)
                    window.attributes = lp
                }

                var lastAppliedStreamVol by remember {
                    mutableIntStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))
                }

                fun applyVolumePercent(pct: Int) {
                    val clamped = pct.coerceIn(0, 200)
                    volumePercent = clamped
                    if (muted && clamped > 0) muted = false
                    val sysPct = clamped.coerceAtMost(100)
                    val targetStreamVol = Math.round((sysPct / 100f) * maxSysVol).coerceIn(0, maxSysVol)
                    if (targetStreamVol != lastAppliedStreamVol) {
                        lastAppliedStreamVol = targetStreamVol
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetStreamVol, 0)
                    }
                    audioDsp.setSoftwareBoostPercent(clamped)
                }

                fun applyScreenOrientation(mode: ScreenOrientationMode) {
                    screenOrientationMode = mode
                    val effective = GestureEngine.resolveScreenOrientation(
                        mode = mode,
                        autoRotateToVideo = settings.autoRotateToVideo,
                        videoWidth = videoNaturalWidth,
                        videoHeight = videoNaturalHeight,
                        unappliedRotationDeg = videoUnappliedRotationDeg,
                        manualRotationDeg = 0
                    )
                    requestedOrientation = when (effective) {
                        ScreenOrientationMode.AUTO -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        ScreenOrientationMode.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        ScreenOrientationMode.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                    }
                }

                LaunchedEffect(
                    screenOrientationMode,
                    settings.autoRotateToVideo,
                    videoNaturalWidth,
                    videoNaturalHeight,
                    videoUnappliedRotationDeg,
                    isTouchLocked
                ) {
                    if (!isTouchLocked || (settings.lockTarget and LockTarget.ROTATION) == 0) {
                        applyScreenOrientation(screenOrientationMode)
                    }
                }

                fun selectTrack(opt: TrackOption) {
                    val groups = player.currentTracks.groups
                    val group = groups.getOrNull(opt.groupIndex) ?: return
                    player.trackSelectionParameters = player.trackSelectionParameters
                        .buildUpon()
                        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, opt.trackIndex))
                        .build()
                }

                val activeCue = if (!subVisible) {
                    null
                } else {
                    SubtitleParser.findActiveCue(externalCues, currentPosMs, subSyncOffsetMs, subSpeedFloat)
                }
                val activeCueText = activeCue?.text ?: if (subVisible) embeddedSubtitleText else null

                keySubToggleHandler = { subVisible = !subVisible }
                keyCueJumpHandler = { delta ->
                    val target = SubtitleParser.findAdjacentCueStartMs(externalCues, currentPosMs, subSyncOffsetMs, delta, subSpeedFloat)
                    if (target != null) {
                        player.seekTo(target)
                        currentPosMs = target
                    }
                }
                keyMuteHandler = { muted = !muted }
                keyRotateHandler = { videoRotationDeg = (videoRotationDeg + 90) % 360 }

                fun addBookmarkAtCurrent() {
                    val bm = VideoBookmark(currentPosMs, "Scene ${bookmarks.size + 1} (${formatTimeMs(currentPosMs)})")
                    val next = (bookmarks + bm).sortedBy { it.positionMs }
                    bookmarks = next
                    settingsRepository.saveBookmarks(currentUri.toString(), next)
                    Toast.makeText(this@PlayerActivity, "Bookmarked ${formatTimeMs(currentPosMs)}", Toast.LENGTH_SHORT).show()
                }

                PlayerScreen(
                    player = controlPlayer,
                    title = currentTitle,
                    isPlaying = isPlaying,
                    currentPositionMs = currentPosMs,
                    durationMs = durationMs,
                    playbackSpeed = playbackSpeed,
                    decoderMode = decoderMode,
                    aspectMode = aspectMode,
                    settings = settings,
                    brightnessNormalized = brightnessNorm,
                    volumePercent = volumePercent,
                    activeSubtitleText = activeCueText,
                    abLoop = abLoop,
                    sleepTimerRemainingSec = sleepTimerRemainingSec,
                    screenOrientationMode = screenOrientationMode,
                    videoRotationDeg = videoRotationDeg,
                    mirrorHorizontal = mirrorHorizontal,
                    flipVertical = flipVertical,
                    muted = muted,
                    videoTrackOff = videoTrackOff,
                    backgroundPlayEnabled = backgroundPlayEnabled,
                    bookmarks = bookmarks,
                    isInPipMode = isInPip,
                    hasNext = currentIndex < playlistUris.lastIndex || settings.loopMode == LoopMode.ALL,
                    hasPrev = currentIndex > 0 || settings.loopMode == LoopMode.ALL,
                    isBuffering = isBuffering,
                    isEnded = isEnded,
                    videoWidth = videoNaturalWidth,
                    videoHeight = videoNaturalHeight,
                    videoUnappliedRotationDeg = videoUnappliedRotationDeg,
                    onBack = { finish() },
                    onTogglePlayPause = {
                        if (controlPlayer.isPlaying) controlPlayer.pause() else controlPlayer.play()
                    },
                    onSeekTo = { pos ->
                        val clamped = pos.coerceIn(0L, durationMs.coerceAtLeast(1L))
                        controlPlayer.seekTo(clamped)
                        currentPosMs = clamped
                    },
                    onSeekBy = { delta ->
                        val clamped = (controlPlayer.currentPosition + delta).coerceIn(0L, durationMs.coerceAtLeast(1L))
                        controlPlayer.seekTo(clamped)
                        currentPosMs = clamped
                    },
                    onStepFrame = { frameDelta ->
                        controlPlayer.pause()
                        val stepMs = 33L * frameDelta
                        val clamped = (controlPlayer.currentPosition + stepMs).coerceIn(0L, durationMs.coerceAtLeast(1L))
                        controlPlayer.seekTo(clamped)
                        currentPosMs = clamped
                    },
                    onChangeSpeed = { speed ->
                        val clamped = speed.coerceIn(GestureEngine.MIN_SPEED, GestureEngine.MAX_SPEED)
                        playbackSpeed = clamped
                        controlPlayer.playbackParameters = PlaybackParameters(clamped)
                    },
                    onCycleDecoder = {
                        val all = DecoderMode.entries
                        val next = all[(all.indexOf(decoderMode) + 1) % all.size]
                        decoderMode = next
                        settingsRepository.updateSettings { it.copy(defaultDecoderMode = next) }
                        Toast.makeText(this, "Decoder: ${next.label} (${next.description})", Toast.LENGTH_SHORT).show()
                    },
                    onCycleAspect = {
                        val all = AspectMode.entries
                        aspectMode = all[(all.indexOf(aspectMode) + 1) % all.size]
                    },
                    onBrightnessChange = ::applyBrightness,
                    onVolumePercentChange = ::applyVolumePercent,
                    onJumpSubtitleCue = { delta ->
                        val target = SubtitleParser.findAdjacentCueStartMs(externalCues, currentPosMs, subSyncOffsetMs, delta, subSpeedFloat)
                        if (target != null) {
                            controlPlayer.seekTo(target)
                            currentPosMs = target
                        }
                    },
                    onSubtitleBottomPaddingChange = { nextPad ->
                        settingsRepository.updateSettings {
                            it.copy(subtitleStyle = it.subtitleStyle.copy(bottomPaddingDp = nextPad))
                        }
                    },
                    onSubtitleTextSizeChange = { nextSizeSp ->
                        settingsRepository.updateSettings {
                            it.copy(subtitleStyle = it.subtitleStyle.copy(textSizeSp = nextSizeSp.coerceIn(16f, 60f)))
                        }
                    },
                    onToggleRemainingTime = {
                        settingsRepository.updateSettings { it.copy(showRemainingTime = !it.showRemainingTime) }
                    },
                    onLockChanged = { locked ->
                        isTouchLocked = locked
                        if ((settings.lockTarget and LockTarget.ROTATION) != 0) {
                            if (locked) {
                                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
                            } else {
                                applyScreenOrientation(screenOrientationMode)
                            }
                        }
                    },
                    onShowToast = { msg ->
                        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                    },
                    onEnterPip = { enterPip() },
                    onCaptureSnapshot = { captureFrameSnapshot(currentUri, currentPosMs) },
                    onToggleBackgroundPlay = {
                        backgroundPlayEnabled = !backgroundPlayEnabled
                        Toast.makeText(
                            this,
                            if (backgroundPlayEnabled) "Background Audio Play ON" else "Background Audio Play OFF",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onToggleMute = { muted = !muted },
                    onToggleNightMode = { settingsRepository.updateSettings { it.copy(nightModeEnabled = !it.nightModeEnabled) } },
                    onToggleMirror = { mirrorHorizontal = !mirrorHorizontal },
                    onToggleFlipVertical = { flipVertical = !flipVertical },
                    onToggleVideoTrackOff = { videoTrackOff = !videoTrackOff },
                    onRotateVideo = { videoRotationDeg = (videoRotationDeg + 90) % 360 },
                    onToggleAutoRotateToVideo = {
                        val nextAuto = !settings.autoRotateToVideo
                        settingsRepository.updateSettings { it.copy(autoRotateToVideo = nextAuto) }
                        if (nextAuto) {
                            screenOrientationMode = ScreenOrientationMode.AUTO
                        }
                    },
                    onToggleScreenOrientation = {
                        val isLand = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                        val next = if (isLand) ScreenOrientationMode.PORTRAIT else ScreenOrientationMode.LANDSCAPE
                        applyScreenOrientation(next)
                        next
                    },
                    onCycleScreenOrientation = {
                        val all = ScreenOrientationMode.entries
                        val next = all[(all.indexOf(screenOrientationMode) + 1) % all.size]
                        applyScreenOrientation(next)
                        next
                    },
                    onReplay = {
                        isEnded = false
                        controlPlayer.seekTo(0L)
                        controlPlayer.play()
                    },
                    onCycleSleepTimer = {
                        val steps = listOf(null, 15, 30, 45, 60)
                        val curIdx = steps.indexOf(activeSleepMinutes)
                        val nextMins = steps[(curIdx + 1) % steps.size]
                        activeSleepMinutes = nextMins
                        sleepFinishPending = false
                        sleepTimerRemainingSec = nextMins?.times(60)
                        nextMins
                    },
                    onCycleLoop = {
                        val all = LoopMode.entries
                        val next = all[(all.indexOf(settings.loopMode) + 1) % all.size]
                        settingsRepository.updateSettings { it.copy(loopMode = next) }
                        Toast.makeText(this, next.label, Toast.LENGTH_SHORT).show()
                    },
                    onToggleShuffle = {
                        val next = !settings.shuffleEnabled
                        settingsRepository.updateSettings { it.copy(shuffleEnabled = next) }
                        Toast.makeText(this, if (next) "Shuffle ON" else "Shuffle OFF", Toast.LENGTH_SHORT).show()
                    },
                    onToggleAbRepeat = {
                        abLoop = when {
                            abLoop.pointAMs == null -> abLoop.copy(pointAMs = currentPosMs, enabled = false)
                            abLoop.pointBMs == null && currentPosMs > abLoop.pointAMs!! -> abLoop.copy(pointBMs = currentPosMs, enabled = true)
                            else -> ABLoopState()
                        }
                    },
                    onAddBookmark = ::addBookmarkAtCurrent,
                    onOpenQueueSheet = { showQueueSheet = true },
                    onOpenMediaInfo = { showMediaInfoSheet = true },
                    onOpenAudioSheet = { showAudioSheet = true },
                    onOpenSubtitleSheet = { showSubtitleSheet = true },
                    onOpenToolsSheet = { showToolsSheet = true },
                    onPrevVideo = { advancePlaylist(-1, wrap = settings.loopMode == LoopMode.ALL) },
                    onNextVideo = { advancePlaylist(1, wrap = settings.loopMode == LoopMode.ALL) },
                    jamAvailable = jamAvailable,
                    jamSessionState = jamSessionState,
                    jamChatMessages = jamChatMessages,
                    jamFloatingReactions = jamFloatingReactions,
                    onOpenJamSheet = {
                        if (!jamSessionState.active && jamPhase == JamUiPhase.Idle) {
                            jamCoordinator?.startHosting(
                                "Host",
                                currentUri,
                                currentTitle,
                                durationMs,
                                relayOnly = settings.jamRelayOnly,
                                hostStreamEnabled = settings.jamHostStreamEnabled
                            )
                        }
                        showJamSheet = true
                    },
                    onSendJamChat = { text -> jamCoordinator?.sendChatMessage(text) },
                    onSendJamReaction = { sym -> jamCoordinator?.sendReaction(sym) }
                )

                if (showJamSheet) {
                    when (val jp = jamPhase) {
                        is JamUiPhase.CreatingRoom -> {
                            JamModalSheet(title = "Starting GX Jam", subtitle = "Allocating private room & hashing video", onDismiss = { showJamSheet = false }) {
                                JamProgressContent("Setting up end-to-end encrypted room…") {
                                    jamCoordinator?.leaveOrEndSession()
                                    showJamSheet = false
                                }
                            }
                        }
                        is JamUiPhase.HostingLobby -> {
                            JamModalSheet(title = "GX Jam Lobby", subtitle = "Share code with up to 7 friends", onDismiss = { showJamSheet = false }) {
                                JamHostLobbySheetContent(
                                    phase = jp,
                                    sessionState = jamSessionState,
                                    onStartWatching = {
                                        jamCoordinator?.enterPlayerInSession()
                                        showJamSheet = false
                                    },
                                    onEndJam = {
                                        jamCoordinator?.leaveOrEndSession()
                                        showJamSheet = false
                                    }
                                )
                            }
                        }
                        is JamUiPhase.Error -> {
                            JamModalSheet(title = "GX Jam", subtitle = "Session status", onDismiss = {
                                jamCoordinator?.leaveOrEndSession()
                                showJamSheet = false
                            }) {
                                JamErrorContent(
                                    error = jp,
                                    onRetry = {
                                        jamCoordinator?.startHosting(
                                            "Host",
                                            currentUri,
                                            currentTitle,
                                            durationMs,
                                            relayOnly = settings.jamRelayOnly,
                                            hostStreamEnabled = settings.jamHostStreamEnabled
                                        )
                                    },
                                    onDismiss = {
                                        jamCoordinator?.leaveOrEndSession()
                                        showJamSheet = false
                                    }
                                )
                            }
                        }
                        else -> {
                            JamModalSheet(title = "GX Jam Session", subtitle = "End-to-end encrypted playback", onDismiss = { showJamSheet = false }) {
                                JamSecurityDetailsContent(
                                    state = jamSessionState,
                                    onToggleControlMode = { mode -> jamCoordinator?.setControlMode(mode) },
                                    onInviteMore = { jamCoordinator?.inviteMore() },
                                    onSaveFriend = { peerId -> jamCoordinator?.requestSaveFriend(peerId) },
                                    onLeaveOrEnd = {
                                        jamCoordinator?.leaveOrEndSession()
                                        showJamSheet = false
                                    }
                                )
                            }
                        }
                    }
                }

                if (showAudioSheet) {
                    AudioEqualizerSheet(
                        eqState = eqState,
                        presets = audioDsp.presets,
                        audioTracks = audioTracks,
                        stereoMode = settings.stereoMode,
                        muted = muted,
                        audioDelayMs = audioDelayMs,
                        externalAudioName = externalAudioName,
                        onSelectAudioTrack = ::selectTrack,
                        onPickExternalAudio = { audioPicker.launch(arrayOf("audio/*")) },
                        onToggleMute = { muted = it },
                        onSelectStereoMode = { mode ->
                            settingsRepository.updateSettings { it.copy(stereoMode = mode) }
                            playbackService?.setStereoMode(mode)
                        },
                        onAudioDelayChange = { nextDelay ->
                            val delta = nextDelay - audioDelayMs
                            audioDelayMs = nextDelay
                            if (delta != 0L) subSyncOffsetMs += delta
                        },
                        onToggleEq = { enabled ->
                            audioDsp.setEqualizerEnabled(enabled)
                            settingsRepository.updateSettings { it.copy(eqEnabled = enabled) }
                        },
                        onSelectPreset = { preset ->
                            audioDsp.applyPreset(preset)
                            settingsRepository.updateSettings {
                                it.copy(eqEnabled = true, eqPresetName = preset.name, eqBandLevelsMb = preset.bandLevelsMb)
                            }
                        },
                        onBandLevelChange = { idx, mb ->
                            audioDsp.setBandLevel(idx, mb)
                            val updatedBands = audioDsp.state.value.bandLevelsMb
                            settingsRepository.updateSettings {
                                it.copy(eqPresetName = "Custom", eqBandLevelsMb = updatedBands)
                            }
                        },
                        onBassBoostChange = { strength ->
                            audioDsp.setBassBoost(strength)
                            settingsRepository.updateSettings { it.copy(bassBoostStrength = strength) }
                        },
                        onVirtualizerChange = { strength ->
                            audioDsp.setVirtualizer(strength)
                            settingsRepository.updateSettings { it.copy(virtualizerStrength = strength) }
                        },
                        onReverbChange = { reverb ->
                            audioDsp.setReverbPreset(reverb)
                            settingsRepository.updateSettings { it.copy(reverbPreset = reverb) }
                        },
                        onSoftwareBoostChange = ::applyVolumePercent,
                        onDismiss = { showAudioSheet = false }
                    )
                }

                if (showSubtitleSheet) {
                    SubtitleSettingsSheet(
                        settings = settings,
                        hasLoadedSubtitle = externalCues.isNotEmpty(),
                        cueCount = externalCues.size,
                        syncOffsetMs = subSyncOffsetMs,
                        subtitleSpeed = subSpeedFloat,
                        subtitleCues = externalCues,
                        activeCueIndex = activeCue?.index ?: -1,
                        embeddedTracks = embeddedSubTracks,
                        onSelectEmbeddedTrack = { opt ->
                            selectTrack(opt)
                            subVisible = true
                        },
                        onJumpCue = { delta ->
                            val target = SubtitleParser.findAdjacentCueStartMs(externalCues, currentPosMs, subSyncOffsetMs, delta, subSpeedFloat)
                            if (target != null) {
                                player.seekTo(target)
                                currentPosMs = target
                            }
                        },
                        onSeekToCueMs = { targetMs ->
                            player.seekTo(targetMs)
                            currentPosMs = targetMs
                        },
                        onSubtitleSpeedChange = { subSpeedFloat = it },
                        onPickSubtitleFile = { subPicker.launch(arrayOf("*/*")) },
                        onClearSubtitle = { subVisible = !subVisible },
                        onSyncOffsetChange = { subSyncOffsetMs = it },
                        onUpdateSettings = { settingsRepository.updateSettings(it) },
                        onDismiss = { showSubtitleSheet = false }
                    )
                }

                if (showToolsSheet) {
                    AdvancedToolsSheet(
                        settings = settings,
                        decoderMode = decoderMode,
                        abLoop = abLoop,
                        currentPositionMs = currentPosMs,
                        sleepTimerRemainingSec = sleepTimerRemainingSec,
                        activeSleepMinutes = activeSleepMinutes,
                        videoRotationDeg = videoRotationDeg,
                        mirrorHorizontal = mirrorHorizontal,
                        flipVertical = flipVertical,
                        videoTrackOff = videoTrackOff,
                        backgroundPlayEnabled = backgroundPlayEnabled,
                        onSelectDecoder = { mode ->
                            decoderMode = mode
                            settingsRepository.updateSettings { it.copy(defaultDecoderMode = mode) }
                        },
                        onSetPointA = { pos -> abLoop = abLoop.copy(pointAMs = pos, enabled = abLoop.pointBMs != null) },
                        onSetPointB = { pos ->
                            val a = abLoop.pointAMs ?: 0L
                            abLoop = if (pos > a) abLoop.copy(pointAMs = a, pointBMs = pos, enabled = true)
                            else abLoop.copy(pointBMs = pos, enabled = false)
                        },
                        onClearABLoop = { abLoop = ABLoopState() },
                        onSetSleepTimerMin = { mins ->
                            activeSleepMinutes = mins
                            sleepFinishPending = false
                            sleepTimerRemainingSec = mins?.times(60)
                        },
                        onRotateVideo = { videoRotationDeg = (videoRotationDeg + 90) % 360 },
                        onToggleMirror = { mirrorHorizontal = !mirrorHorizontal },
                        onToggleFlipVertical = { flipVertical = !flipVertical },
                        onToggleVideoTrackOff = { videoTrackOff = it },
                        onToggleBackgroundPlay = { backgroundPlayEnabled = it },
                        onOpenQueueSheet = {
                            showToolsSheet = false
                            showQueueSheet = true
                        },
                        onOpenMediaInfo = {
                            showToolsSheet = false
                            showMediaInfoSheet = true
                        },
                        onToggleGestureFlag = { settingsRepository.toggleGestureFlag(it) },
                        onUpdateSettings = { settingsRepository.updateSettings(it) },
                        onDismiss = { showToolsSheet = false }
                    )
                }

                if (showQueueSheet) {
                    PlaylistAndBookmarksSheet(
                        playlistTitles = playlistTitles,
                        currentIndex = currentIndex,
                        bookmarks = bookmarks,
                        currentPositionMs = currentPosMs,
                        onSelectPlaylistIndex = { idx ->
                            if (idx in playlistUris.indices) {
                                currentIndex = idx
                                currentUri = Uri.parse(playlistUris[idx])
                                currentTitle = playlistTitles[idx]
                            }
                        },
                        onAddBookmark = ::addBookmarkAtCurrent,
                        onSeekToBookmark = { bm ->
                            player.seekTo(bm.positionMs)
                            currentPosMs = bm.positionMs
                        },
                        onDeleteBookmark = { bm ->
                            val next = bookmarks.filterNot { it == bm }
                            bookmarks = next
                            settingsRepository.saveBookmarks(currentUri.toString(), next)
                        },
                        onDismiss = { showQueueSheet = false }
                    )
                }

                if (showMediaInfoSheet) {
                    MediaPropertiesSheet(
                        title = currentTitle,
                        sourceUri = currentUri.toString(),
                        resolution = videoResolution,
                        durationMs = durationMs,
                        decoderLabel = "${decoderMode.label} (${decoderMode.description})",
                        audioTrackCount = audioTracks.size + (if (externalAudioUri != null) 1 else 0),
                        subtitleTrackCount = embeddedSubTracks.size + (if (externalCues.isNotEmpty()) 1 else 0),
                        onDismiss = { showMediaInfoSheet = false }
                    )
                }
            }
        }
    }

    private fun enterPip() {
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .build()
        enterPictureInPictureMode(params)
    }

    private fun captureFrameSnapshot(uri: Uri, positionMs: Long) {
        runCatching {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(this, uri)
            val bitmap = retriever.getFrameAtTime(positionMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            retriever.release()
            if (bitmap != null) {
                val outDir = getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: filesDir
                val outFile = File(outDir, "PlayX_Snap_${System.currentTimeMillis()}.png")
                FileOutputStream(outFile).use { fos ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
                }
                Toast.makeText(this, "Saved snapshot: ${outFile.name}", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Snapshot unavailable for this stream", Toast.LENGTH_SHORT).show()
            }
        }.onFailure {
            Toast.makeText(this, "Snapshot failed: ${it.localizedMessage}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun enableImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPip = isInPictureInPictureMode
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (activeExoPlayer?.isPlaying == true && !backgroundPlayEnabled) {
            enterPip()
        }
    }

    override fun onStop() {
        super.onStop()
        val jamActive = playbackService?.jamCoordinator?.sessionState?.value?.active == true
        if (!backgroundPlayEnabled && !isInPip && !jamActive) {
            activeExoPlayer?.pause()
        }
    }

    override fun onDestroy() {
        val jamActive = playbackService?.jamCoordinator?.sessionState?.value?.active == true
        activeExoPlayer?.let { p ->
            val pos = p.currentPosition.coerceAtLeast(0L)
            val dur = p.duration.coerceAtLeast(0L)
            val uri = p.currentMediaItem?.localConfiguration?.uri?.toString()
            if (uri != null && dur > 0L) {
                settingsRepository.saveResumePosition(uri, pos, dur)
            }
            if (!backgroundPlayEnabled && !jamActive) {
                p.pause()
            }
        }
        if (serviceBound) {
            unbindService(serviceConnection)
            serviceBound = false
        }
        if (!backgroundPlayEnabled && !jamActive) {
            stopService(Intent(this, PlaybackService::class.java))
        }
        audioDsp.release()
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val player = activeSessionPlayer ?: activeExoPlayer
        if (player != null) {
            val stepMs = settingsRepository.settings.value.doubleTapSeekSeconds * 1000L
            when (keyCode) {
                KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_K, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    if (player.isPlaying) player.pause() else player.play()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    player.seekTo((player.currentPosition - stepMs).coerceAtLeast(0L))
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    val maxDur = player.duration.coerceAtLeast(1L)
                    player.seekTo((player.currentPosition + stepMs).coerceAtMost(maxDur))
                    return true
                }
                KeyEvent.KEYCODE_M -> {
                    keyMuteHandler?.invoke()
                    return true
                }
                KeyEvent.KEYCODE_C, KeyEvent.KEYCODE_S -> {
                    keySubToggleHandler?.invoke()
                    return true
                }
                KeyEvent.KEYCODE_Q -> {
                    keyCueJumpHandler?.invoke(-1)
                    return true
                }
                KeyEvent.KEYCODE_W -> {
                    keyCueJumpHandler?.invoke(1)
                    return true
                }
                KeyEvent.KEYCODE_R -> {
                    keyRotateHandler?.invoke()
                    return true
                }
                KeyEvent.KEYCODE_LEFT_BRACKET -> {
                    val next = (player.playbackParameters.speed - 0.1f).coerceIn(GestureEngine.MIN_SPEED, GestureEngine.MAX_SPEED)
                    player.playbackParameters = PlaybackParameters(next)
                    return true
                }
                KeyEvent.KEYCODE_RIGHT_BRACKET -> {
                    val next = (player.playbackParameters.speed + 0.1f).coerceIn(GestureEngine.MIN_SPEED, GestureEngine.MAX_SPEED)
                    player.playbackParameters = PlaybackParameters(next)
                    return true
                }
                KeyEvent.KEYCODE_COMMA -> {
                    player.pause()
                    player.seekTo((player.currentPosition - 33L).coerceAtLeast(0L))
                    return true
                }
                KeyEvent.KEYCODE_PERIOD -> {
                    player.pause()
                    player.seekTo((player.currentPosition + 33L).coerceAtMost(player.duration.coerceAtLeast(1L)))
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    companion object {
        const val EXTRA_URI = "extra_uri"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_SUB_URI = "extra_sub_uri"
        const val EXTRA_PLAYLIST_URIS = "extra_playlist_uris"
        const val EXTRA_PLAYLIST_TITLES = "extra_playlist_titles"
        const val EXTRA_START_INDEX = "extra_start_index"

        fun createIntent(
            context: Context,
            uri: Uri,
            title: String,
            subtitleUri: Uri? = null,
            playlistUris: ArrayList<String>? = null,
            playlistTitles: ArrayList<String>? = null,
            startIndex: Int = 0
        ): Intent {
            return Intent(context, PlayerActivity::class.java).apply {
                putExtra(EXTRA_URI, uri.toString())
                putExtra(EXTRA_TITLE, title)
                subtitleUri?.let { putExtra(EXTRA_SUB_URI, it.toString()) }
                playlistUris?.let { putStringArrayListExtra(EXTRA_PLAYLIST_URIS, it) }
                playlistTitles?.let { putStringArrayListExtra(EXTRA_PLAYLIST_TITLES, it) }
                putExtra(EXTRA_START_INDEX, startIndex)
            }
        }
    }
}
