package com.playx.player

import android.Manifest
import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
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
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.UnrecognizedInputFormatException
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import androidx.lifecycle.lifecycleScope
import com.playx.player.audio.AudioDspController
import com.playx.player.data.PlaylistHolder
import com.playx.player.data.SettingsRepository
import com.playx.player.jam.crypto.JamCrypto
import com.playx.player.jam.domain.JamControlMode
import com.playx.player.jam.domain.JamSessionState
import com.playx.player.jam.net.JamUiPhase
import com.playx.player.jam.ui.JamEndOfJamSummaryContent
import com.playx.player.jam.ui.JamErrorContent
import com.playx.player.jam.ui.JamHostLobbySheetContent
import com.playx.player.jam.ui.JamModalSheet
import com.playx.player.jam.ui.JamProgressContent
import com.playx.player.jam.ui.JamSecurityDetailsContent
import com.playx.player.jam.ui.JamStartFromMovieSheetContent
import com.playx.player.jam.ui.JamTranscodingProgressContent
import com.playx.player.model.ABLoopState
import com.playx.player.model.AppThemeMode
import com.playx.player.model.AspectMode
import com.playx.player.model.DecoderMode
import com.playx.player.model.LockTarget
import com.playx.player.model.LoopMode
import com.playx.player.model.ScreenOrientationMode
import com.playx.player.model.SubtitleCue
import com.playx.player.model.TrackOption
import com.playx.player.model.VideoBookmark
import com.playx.player.model.VideoChapter
import com.playx.player.network.NetworkShareDataSourceFactory
import com.playx.player.player.ChapterParser
import com.playx.player.player.GestureEngine
import com.playx.player.player.HdrController
import com.playx.player.player.PlaybackService
import com.playx.player.subtitles.AiSubtitleState
import com.playx.player.subtitles.SubtitleParser
import com.playx.player.subtitles.TranscriptSearchIndex
import com.playx.player.subtitles.WhisperSubtitleGenerator
import com.playx.player.ui.components.PlayerSideSettingsPanel
import com.playx.player.ui.components.PlayerSideTab
import com.playx.player.ui.components.formatTimeMs
import com.playx.player.ui.screens.PlayerScreen
import com.playx.player.ui.theme.PlayXTheme
import com.playx.player.util.PerfTrace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean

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
    private var incomingIntentState by mutableStateOf<Intent?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incomingIntentState = intent
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? PlaybackService.LocalBinder ?: return
            val svc = binder.getService()
            playbackService = svc
            val s = settingsRepository.settings.value
            svc.setStereoMode(s.stereoMode)
            svc.setHttpUserAgent(s.httpUserAgent)
            val jamActiveNow = svc.jamCoordinator.sessionState.value.active
            val exo = svc.ensurePlayer(s.defaultDecoderMode, jamLoadControl = jamActiveNow)
            activeExoPlayer = exo
            activeSessionPlayer = if (jamActiveNow) {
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
        val initialAudioUri = intent.getStringExtra(EXTRA_AUDIO_URI)?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
        val initialHttpHeaders = parseHeaderList(intent.getStringArrayListExtra(EXTRA_HTTP_HEADERS))
        val startIndexArg = intent.getIntExtra(EXTRA_START_INDEX, 0)
        val initialStartPosMs = intent.getLongExtra(EXTRA_START_POSITION_MS, -1L)
        val playlistPayload = PlaylistHolder.getOrFallback(
            intentUris = intent.getStringArrayListExtra(EXTRA_PLAYLIST_URIS),
            intentTitles = intent.getStringArrayListExtra(EXTRA_PLAYLIST_TITLES),
            fallbackUri = initialUri.toString(),
            fallbackTitle = initialTitle,
            startIndex = startIndexArg
        )
        val playlistUris = playlistPayload.uris
        val playlistTitles = playlistPayload.titles
        val startIndex = playlistPayload.startIndex

        val bindIntent = Intent(this, PlaybackService::class.java).setAction(PlaybackService.ACTION_LOCAL_BIND)
        startService(Intent(this, PlaybackService::class.java))
        serviceBound = bindService(bindIntent, serviceConnection, Context.BIND_AUTO_CREATE)

        var decoderMode by mutableStateOf(settingsRepository.settings.value.defaultDecoderMode)

        setContent {
            var currentPlaylistUris by remember { mutableStateOf(playlistUris) }
            var currentPlaylistTitles by remember { mutableStateOf(playlistTitles) }
            var currentIndex by remember { mutableIntStateOf(startIndex) }
            var currentUri by remember { mutableStateOf(Uri.parse(playlistUris.getOrElse(currentIndex) { initialUri.toString() })) }
            var currentTitle by remember { mutableStateOf(playlistTitles.getOrElse(currentIndex) { initialTitle }) }
            val latestNewIntent = incomingIntentState
            var pendingStartPosMs by remember { mutableStateOf(initialStartPosMs) }
            var streamHttpHeaders by remember { mutableStateOf(initialHttpHeaders) }
            var externalAudioUri by remember { mutableStateOf<Uri?>(initialAudioUri) }
            var externalAudioName by remember { mutableStateOf<String?>(initialAudioUri?.let { "Stream Audio" }) }
            LaunchedEffect(latestNewIntent) {
                val ni = latestNewIntent ?: return@LaunchedEffect
                val nUri = ni.data ?: ni.getStringExtra(EXTRA_URI)?.let { Uri.parse(it) } ?: return@LaunchedEffect
                val nTitle = ni.getStringExtra(EXTRA_TITLE)
                    ?: nUri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
                    ?: "Video"
                val nStartIdx = ni.getIntExtra(EXTRA_START_INDEX, 0)
                pendingStartPosMs = ni.getLongExtra(EXTRA_START_POSITION_MS, -1L)
                val nAudioUri = ni.getStringExtra(EXTRA_AUDIO_URI)?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
                externalAudioUri = nAudioUri
                externalAudioName = nAudioUri?.let { "Stream Audio" }
                streamHttpHeaders = parseHeaderList(ni.getStringArrayListExtra(EXTRA_HTTP_HEADERS))
                val nPayload = PlaylistHolder.getOrFallback(
                    intentUris = ni.getStringArrayListExtra(EXTRA_PLAYLIST_URIS),
                    intentTitles = ni.getStringArrayListExtra(EXTRA_PLAYLIST_TITLES),
                    fallbackUri = nUri.toString(),
                    fallbackTitle = nTitle,
                    startIndex = nStartIdx
                )
                currentPlaylistUris = nPayload.uris
                currentPlaylistTitles = nPayload.titles
                currentIndex = nPayload.startIndex
                currentUri = Uri.parse(nPayload.uris.getOrElse(nPayload.startIndex) { nUri.toString() })
                currentTitle = nPayload.titles.getOrElse(nPayload.startIndex) { nTitle }
                incomingIntentState = null
            }
            val themeSettings by settingsRepository.settings.collectAsState()
            PlayXTheme(
                themeMode = themeSettings.themeMode,
                reduceMotionOverride = themeSettings.reduceMotion,
                reduceTransparencyOverride = themeSettings.reduceTransparency,
                accentColorArgb = themeSettings.accentColorArgb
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
                val jamSessionSummary = jamCoordinator?.sessionSummary?.collectAsState()?.value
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
                var jamSheetInitialTab by remember { mutableIntStateOf(0) }
                var pendingQueueAddMode by remember { mutableStateOf(com.playx.player.jam.domain.JamQueuePlaybackMode.MODE_A) }
                val settings by settingsRepository.settings.collectAsState()
                val eqState by audioDsp.state.collectAsState()

                var isPlaying by remember { mutableStateOf(false) }
                val currentPosState = remember { mutableLongStateOf(0L) }
                val durationState = remember { mutableLongStateOf(0L) }
                var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
                var aspectMode by remember { mutableStateOf(AspectMode.FIT) }
                var zoomScale by remember { mutableFloatStateOf(1.0f) }

                val maxSysVol = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
                var volumePercent by remember {
                    val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    val sysPct = (cur * 100) / maxSysVol
                    val savedBoost = settingsRepository.settings.value.softwareBoostPercent
                    val initial = if (settingsRepository.settings.value.audioBoostEnabled && savedBoost > 100 && sysPct >= 95) {
                        savedBoost
                    } else {
                        sysPct
                    }
                    mutableIntStateOf(initial)
                }
                var brightnessNorm by remember { mutableFloatStateOf(0.55f) }

                var externalCues by remember { mutableStateOf<List<SubtitleCue>>(emptyList()) }
                var embeddedSubtitleText by remember { mutableStateOf<String?>(null) }
                var subSyncOffsetMs by remember { mutableLongStateOf(0L) }
                var subSpeedFloat by remember { mutableFloatStateOf(1.0f) }
                var subVisible by remember { mutableStateOf(true) }
                var aiSubtitleState by remember { mutableStateOf(AiSubtitleState()) }
                val aiCancelRef = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
                val aiScope = androidx.compose.runtime.rememberCoroutineScope()
                var aiJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
                val castController = remember(applicationContext) {
                    com.playx.player.cast.ChromecastController(applicationContext)
                }
                val streamDownloadManager = remember(applicationContext) {
                    com.playx.player.download.LinkDownloadManager(applicationContext)
                }
                val castUiState by castController.state.collectAsState()
                androidx.compose.runtime.LaunchedEffect(castController) {
                    castController.startDiscovery()
                }
                androidx.compose.runtime.DisposableEffect(castController) {
                    onDispose { castController.close() }
                }

                var audioTracks by remember { mutableStateOf<List<TrackOption>>(emptyList()) }
                var embeddedSubTracks by remember { mutableStateOf<List<TrackOption>>(emptyList()) }
                var videoTracks by remember { mutableStateOf<List<TrackOption>>(emptyList()) }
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
                var playbackErrorMessage by remember(currentUri) { mutableStateOf<String?>(null) }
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
                var chapters by remember(currentUri) {
                    mutableStateOf<List<VideoChapter>>(emptyList())
                }
                LaunchedEffect(currentUri, durationState.longValue) {
                    val uriNow = currentUri
                    val durNow = durationState.longValue
                    val parsed = withContext(Dispatchers.IO) {
                        ChapterParser.parseFromUri(this@PlayerActivity, uriNow, durNow)
                    }
                    if (parsed.isNotEmpty() && uriNow == currentUri) {
                        chapters = parsed
                    }
                }

                var sidePanelTab by remember { mutableStateOf<PlayerSideTab?>(null) }

                val subPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) {
                        val fileName = uri.lastPathSegment ?: "subtitle.srt"
                        val rawText = runCatching {
                            contentResolver.openInputStream(uri)?.use { stream ->
                                val bytes = stream.readBytes()
                                if (bytes.size <= 2 * 1024 * 1024) bytes.toString(Charsets.UTF_8) else null
                            }
                        }.getOrNull()
                        if (rawText != null) {
                            externalCues = SubtitleParser.parseText(rawText, fileName)
                        } else {
                            externalCues = SubtitleParser.parseFromUri(this, uri)
                        }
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

                val jamChangeVideoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) {
                        runCatching {
                            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        val rawName = uri.lastPathSegment ?: "Local Video"
                        val title = rawName.substringAfterLast('/').substringAfterLast(':').ifBlank { "Local Video" }
                        jamCoordinator?.changeVideo(uri, title)
                        Toast.makeText(this, "Switching Jam video: $title", Toast.LENGTH_SHORT).show()
                    }
                }
                val jamQueueAddPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) {
                        runCatching {
                            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        val rawName = uri.lastPathSegment ?: "Queued Video"
                        val qTitle = rawName.substringAfterLast('/').substringAfterLast(':').ifBlank { "Queued Video" }
                        jamCoordinator?.addVideoToQueue(
                            uri = uri,
                            title = qTitle,
                            durationMs = 0L,
                            playbackMode = pendingQueueAddMode
                        )
                        Toast.makeText(this, "Added to queue: $qTitle", Toast.LENGTH_SHORT).show()
                    }
                }

                LaunchedEffect(jamCoordinator) {
                    val coord = jamCoordinator ?: return@LaunchedEffect
                    coord.incomingSubtitle.collect { sharedSub ->
                        // Subtitles stay per-person; surface shared file as an opt-in offer.
                        Toast.makeText(
                            this@PlayerActivity,
                            "Shared subtitle available: ${sharedSub.fileName}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }

                LaunchedEffect(jamCoordinator) {
                    val coord = jamCoordinator ?: return@LaunchedEffect
                    coord.incomingStreamSwitch.collect { (newUri, newTitle) ->
                        if (newUri != currentUri) {
                            currentUri = newUri
                            currentTitle = newTitle
                            externalAudioUri = null
                            streamHttpHeaders = emptyMap()
                            externalCues = emptyList()
                        } else if (newTitle.isNotBlank()) {
                            currentTitle = newTitle
                        }
                        Toast.makeText(
                            this@PlayerActivity,
                            "Jam video changed: $newTitle",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }

                LaunchedEffect(jamCoordinator) {
                    val coord = jamCoordinator ?: return@LaunchedEffect
                    coord.incomingLinkSwitch.collect { target ->
                        currentUri = target.streamUri
                        currentTitle = target.title
                        externalAudioUri = target.audioUri
                        streamHttpHeaders = target.httpHeaders
                        externalCues = emptyList()
                        Toast.makeText(
                            this@PlayerActivity,
                            "Jam · ${target.platformLabel}: ${target.title}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }

                fun advancePlaylist(delta: Int, wrap: Boolean = false): Boolean {
                    if (currentPlaylistUris.isEmpty()) return false
                    if (jamSessionState.active && !jamSessionState.canChangeVideo) {
                        Toast.makeText(this@PlayerActivity, "Host controls the Jam video", Toast.LENGTH_SHORT).show()
                        return false
                    }
                    val nextIdx = if (settings.shuffleEnabled && currentPlaylistUris.size > 1) {
                        ((currentIndex + 1 + (System.currentTimeMillis() % (currentPlaylistUris.size - 1)).toInt()) % currentPlaylistUris.size)
                    } else {
                        val candidate = currentIndex + delta
                        when {
                            candidate in currentPlaylistUris.indices -> candidate
                            wrap -> ((candidate % currentPlaylistUris.size) + currentPlaylistUris.size) % currentPlaylistUris.size
                            else -> return false
                        }
                    }
                    val nextUri = Uri.parse(currentPlaylistUris[nextIdx])
                    val nextTitle = currentPlaylistTitles[nextIdx]
                    currentIndex = nextIdx
                    currentUri = nextUri
                    currentTitle = nextTitle
                    if (jamSessionState.active && jamSessionState.canChangeVideo) {
                        if (nextUri.scheme == "http" || nextUri.scheme == "https") {
                            jamCoordinator?.changeLinkVideo(nextUri.toString())
                        } else {
                            jamCoordinator?.changeVideo(nextUri, nextTitle)
                        }
                    }
                    return true
                }

                // Switch decoder mode / Jam buffer profile via PlaybackService
                LaunchedEffect(decoderMode, jamSessionState.active) {
                    val svc = playbackService
                    if (svc != null) {
                        activeExoPlayer = svc.ensurePlayer(decoderMode, jamLoadControl = jamSessionState.active)
                    }
                }

                LaunchedEffect(player, jamSessionState.active, jamSessionState.isHost) {
                    if (jamSessionState.active && jamSessionState.isHost && player.currentMediaItem != null) {
                        jamCoordinator?.syncHostFromPlayer(
                            positionMs = player.currentPosition.coerceAtLeast(0L),
                            playing = player.isPlaying,
                            rate = activeExoPlayer?.playbackParameters?.speed ?: playbackSpeed
                        )
                    }
                }

                var lastPreparedKey by remember { mutableStateOf<Triple<Uri, Uri?, String>?>(null) }

                // Load initial or switched video + optional external audio track
                LaunchedEffect(player, currentUri, externalAudioUri, settings.httpUserAgent, streamHttpHeaders) {
                    val prepKey = Triple(currentUri, externalAudioUri, "${settings.httpUserAgent}|${streamHttpHeaders.size}")
                    if (jamSessionState.active && lastPreparedKey == prepKey && player.currentMediaItem != null) {
                        return@LaunchedEffect
                    }
                    lastPreparedKey = prepKey
                    settingsRepository.setLastPlayedUri(currentUri.toString())
                    videoRotationDeg = 0
                    if (settings.autoRotateToVideo) {
                        screenOrientationMode = ScreenOrientationMode.AUTO
                    }
                    mirrorHorizontal = false
                    flipVertical = false
                    videoNaturalWidth = 0
                    videoNaturalHeight = 0
                    videoUnappliedRotationDeg = 0
                    isEnded = false
                    val explicitStartMs = if (pendingStartPosMs >= 0L) pendingStartPosMs.also { pendingStartPosMs = -1L } else -1L
                    val resumeMs = if (explicitStartMs >= 0L) {
                        explicitStartMs
                    } else if (settings.resumeEnabled) {
                        settingsRepository.getResumePosition(currentUri.toString())
                    } else {
                        0L
                    }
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
                    val uriScheme = currentUri.scheme?.lowercase(java.util.Locale.US)
                    if (extAudio != null || streamHttpHeaders.isNotEmpty() || uriScheme == "http" || uriScheme == "https" || uriScheme == "gxsmb") {
                        val effectiveUa = streamHttpHeaders.entries
                            .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
                            ?: settings.httpUserAgent
                        val cleanProps = streamHttpHeaders.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
                        val httpFactory = DefaultHttpDataSource.Factory()
                            .setUserAgent(effectiveUa)
                            .setAllowCrossProtocolRedirects(true)
                            .setConnectTimeoutMs(15_000)
                            .setReadTimeoutMs(20_000)
                            .apply {
                                if (cleanProps.isNotEmpty()) setDefaultRequestProperties(cleanProps)
                            }
                        val dsFactory = NetworkShareDataSourceFactory(this@PlayerActivity, httpFactory)
                        val msFactory = DefaultMediaSourceFactory(dsFactory)
                        val videoSource = msFactory.createMediaSource(mediaItem)
                        if (extAudio != null) {
                            val audioSource = msFactory.createMediaSource(MediaItem.fromUri(extAudio))
                            player.setMediaSource(MergingMediaSource(videoSource, audioSource))
                        } else {
                            player.setMediaSource(videoSource)
                        }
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
                        if (explicitStartMs >= 0L || resumeMs > 1000L) {
                            player.seekTo(resumeMs)
                        }
                        player.playWhenReady = true
                    } else if (jamSessionState.isHost) {
                        jamCoordinator?.syncHostFromPlayer(
                            positionMs = player.currentPosition.coerceAtLeast(0L),
                            playing = player.isPlaying,
                            rate = activeExoPlayer?.playbackParameters?.speed ?: playbackSpeed
                        )
                    }
                }

                LaunchedEffect(currentUri, settings.resumeEnabled, settings.continueOnOtherDeviceEnabled) {
                    if (settings.resumeEnabled && settings.continueOnOtherDeviceEnabled && !jamSessionState.active) {
                        val localPos = settingsRepository.getResumePosition(currentUri.toString())
                        val merged = com.playx.player.data.ResumeSyncStore.resolveMergedResumeMs(
                            context = this@PlayerActivity,
                            uri = currentUri,
                            localPosMs = localPos,
                            durationHintMs = durationState.longValue
                        )
                        if (merged > 1000L && merged != localPos && player.currentPosition < 3000L) {
                            player.seekTo(merged)
                            currentPosState.longValue = merged
                        }
                    }
                }

                LaunchedEffect(player, settings.hdrMode) {
                    HdrController.applyToPlayerAndWindow(this@PlayerActivity, player, settings.hdrMode)
                }

                LaunchedEffect(player, muted, jamSessionState.active, jamSessionState.videoDuckFactor) {
                    player.volume = when {
                        muted -> 0f
                        jamSessionState.active -> jamSessionState.videoDuckFactor.coerceIn(0f, 1f)
                        else -> 1f
                    }
                }

                LaunchedEffect(player, videoTrackOff, settings.preferredSubtitleLanguage) {
                    player.trackSelectionParameters = player.trackSelectionParameters
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, videoTrackOff)
                        .setPreferredTextLanguage(settings.preferredSubtitleLanguage.ifBlank { null })
                        .build()
                }

                LaunchedEffect(settings.stereoMode, settings.httpUserAgent) {
                    playbackService?.setStereoMode(settings.stereoMode)
                    playbackService?.setHttpUserAgent(settings.httpUserAgent)
                }

                LaunchedEffect(initialSubUri, currentIndex) {
                    if (currentIndex == startIndex && initialSubUri != null) {
                        externalCues = withContext(Dispatchers.IO) {
                            SubtitleParser.parseFromUri(this@PlayerActivity, initialSubUri)
                        }
                    } else {
                        externalCues = emptyList()
                    }
                }

                LaunchedEffect(externalCues, currentUri) {
                    if (externalCues.isNotEmpty()) {
                        withContext(Dispatchers.IO) {
                            TranscriptSearchIndex.upsertVideoCues(
                                context = applicationContext,
                                videoUri = currentUri.toString(),
                                videoTitle = currentTitle,
                                subtitleName = "active.srt",
                                cues = externalCues
                            )
                        }
                    }
                }

                var playWhenReadyState by remember(player) { mutableStateOf(player.playWhenReady) }

                // Debounced Jam buffering reporter: only mark peer stalled after >= 450 ms while playWhenReady is true,
                // preventing seeks, paused prepares, and transient rebuffers from pausing the whole room.
                LaunchedEffect(player, jamSessionState.active, isBuffering, playWhenReadyState) {
                    val coord = jamCoordinator ?: return@LaunchedEffect
                    if (!jamSessionState.active) return@LaunchedEffect
                    if (!isBuffering || !playWhenReadyState) {
                        coord.buildSessionRequests().onBuffering(false)
                    } else {
                        delay(450L)
                        if (player.playbackState == Player.STATE_BUFFERING && player.playWhenReady) {
                            coord.buildSessionRequests().onBuffering(true)
                        }
                    }
                }

                // Player listeners (playback state, audio session DSP, embedded tracks, loop/auto-advance)
                DisposableEffect(player) {
                    val reportedFirstFrame = AtomicBoolean(false)
                    val listener = object : Player.Listener {
                        override fun onIsPlayingChanged(playing: Boolean) {
                            isPlaying = playing
                            if (!playing && settings.resumeEnabled) {
                                val pos = player.currentPosition.coerceAtLeast(0L)
                                val dur = player.duration.coerceAtLeast(0L)
                                if (dur > 0L) {
                                    settingsRepository.saveResumePosition(currentUri.toString(), pos, dur, currentTitle)
                                    if (settings.continueOnOtherDeviceEnabled) {
                                        val syncUri = currentUri
                                        lifecycleScope.launch {
                                            com.playx.player.data.ResumeSyncStore.publishForUri(
                                                context = this@PlayerActivity,
                                                uri = syncUri,
                                                positionMs = pos,
                                                durationMs = dur
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                            playWhenReadyState = playWhenReady
                        }

                        override fun onPlaybackStateChanged(playbackState: Int) {
                            isBuffering = playbackState == Player.STATE_BUFFERING
                            isEnded = playbackState == Player.STATE_ENDED
                            if (playbackState == Player.STATE_READY) {
                                playbackErrorMessage = null
                                durationState.longValue = player.duration.coerceAtLeast(0L)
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
                                        if (!jamSessionState.active || jamSessionState.canControlPlayback) {
                                            controlPlayer.seekTo(0L)
                                            controlPlayer.play()
                                        }
                                    }
                                    LoopMode.ALL -> {
                                        if (!advancePlaylist(1, wrap = true)) {
                                            if (!jamSessionState.active || jamSessionState.canControlPlayback) {
                                                controlPlayer.seekTo(0L)
                                                controlPlayer.play()
                                            }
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
                            val vList = mutableListOf<TrackOption>()
                            tracks.groups.forEachIndexed { gIdx, group ->
                                for (tIdx in 0 until group.length) {
                                    if (!group.isTrackSupported(tIdx)) continue
                                    val fmt = group.getTrackFormat(tIdx)
                                    val lang = fmt.language?.takeIf { it.isNotBlank() && it != "und" }
                                    val title = fmt.label?.takeIf { it.isNotBlank() }
                                    val label = if (group.type == C.TRACK_TYPE_VIDEO) {
                                        val w = fmt.width
                                        val h = fmt.height
                                        val tag = when {
                                            h >= 2160 || w >= 3840 -> "4K"
                                            h > 0 -> "${h}p"
                                            else -> null
                                        }
                                        when {
                                            tag != null && w > 0 && h > 0 -> "$tag (${w}×${h})"
                                            tag != null -> tag
                                            !title.isNullOrBlank() -> title
                                            else -> "Video ${tIdx + 1}"
                                        }
                                    } else {
                                        listOfNotNull(title, lang, fmt.sampleMimeType?.substringAfter('/'))
                                            .joinToString(" · ")
                                            .ifBlank { "Track ${tIdx + 1}" }
                                    }
                                    val opt = TrackOption(gIdx, tIdx, label, group.isTrackSelected(tIdx))
                                    when (group.type) {
                                        C.TRACK_TYPE_AUDIO -> aList.add(opt)
                                        C.TRACK_TYPE_TEXT -> sList.add(opt)
                                        C.TRACK_TYPE_VIDEO -> vList.add(opt)
                                    }
                                }
                            }
                            audioTracks = aList
                            embeddedSubTracks = sList
                            videoTracks = vList
                            if (videoNaturalWidth == 0 || videoNaturalHeight == 0) {
                                val selectedVideoFmt = tracks.groups
                                    .asSequence()
                                    .filter { it.type == C.TRACK_TYPE_VIDEO }
                                    .flatMap { grp ->
                                        (0 until grp.length).asSequence()
                                            .filter { grp.isTrackSelected(it) }
                                            .map { grp.getTrackFormat(it) }
                                    }
                                    .firstOrNull { it.width > 0 && it.height > 0 }
                                if (selectedVideoFmt != null) {
                                    val pwr = if (selectedVideoFmt.pixelWidthHeightRatio > 0f) {
                                        selectedVideoFmt.pixelWidthHeightRatio
                                    } else 1f
                                    videoNaturalWidth = (selectedVideoFmt.width * pwr).toInt().coerceAtLeast(1)
                                    videoNaturalHeight = selectedVideoFmt.height
                                    videoUnappliedRotationDeg = selectedVideoFmt.rotationDegrees
                                    videoResolution = "${selectedVideoFmt.width} × ${selectedVideoFmt.height}"
                                }
                            }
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

                        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                            if (!jamSessionState.active) {
                                playbackSpeed = playbackParameters.speed
                            }
                        }

                        override fun onCues(cueGroup: CueGroup) {
                            embeddedSubtitleText = cueGroup.cues.joinToString("\n") { it.text?.toString().orEmpty() }
                                .takeIf { it.isNotBlank() }
                        }

                        override fun onRenderedFirstFrame() {
                            PerfTrace.endTapToFirstFrame()
                            if (reportedFirstFrame.compareAndSet(false, true)) {
                                runCatching { reportFullyDrawn() }
                            }
                        }

                        override fun onPositionDiscontinuity(
                            oldPosition: Player.PositionInfo,
                            newPosition: Player.PositionInfo,
                            reason: Int
                        ) {
                            if (reason == Player.DISCONTINUITY_REASON_SEEK ||
                                reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT
                            ) {
                                PerfTrace.onSeekDiscontinuity()
                            }
                        }

                        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                            isBuffering = false
                            playbackErrorMessage = formatPlaybackErrorMessage(error, currentUri)
                        }
                    }
                    val frameMetadataListener = VideoFrameMetadataListener { presentationTimeUs, _, _, _ ->
                        PerfTrace.onVideoFrameRendered(presentationTimeUs)
                    }
                    activeExoPlayer?.setVideoFrameMetadataListener(frameMetadataListener)
                    player.addListener(listener)
                    val currentVideoSize = player.videoSize
                    if (currentVideoSize.width > 0 && currentVideoSize.height > 0) {
                        val scaledW = (currentVideoSize.width * currentVideoSize.pixelWidthHeightRatio).toInt().coerceAtLeast(1)
                        videoNaturalWidth = scaledW
                        videoNaturalHeight = currentVideoSize.height
                        @Suppress("DEPRECATION")
                        videoUnappliedRotationDeg = currentVideoSize.unappliedRotationDegrees
                        videoResolution = "${currentVideoSize.width} × ${currentVideoSize.height}"
                    }
                    if (player.audioSessionId > 0) {
                        audioDsp.attachToSession(player.audioSessionId)
                    }
                    onDispose {
                        PerfTrace.reset()
                        activeExoPlayer?.clearVideoFrameMetadataListener(frameMetadataListener)
                        player.removeListener(listener)
                    }
                }

                // Position poll, A-B loop enforcement, and periodic resume checkpoint (every 10s)
                LaunchedEffect(player, abLoop) {
                    var tick = 0
                    while (true) {
                        val pos = player.currentPosition.coerceAtLeast(0L)
                        val dur = player.duration.coerceAtLeast(0L)
                        currentPosState.longValue = pos
                        if (dur != durationState.longValue) {
                            durationState.longValue = dur
                        }
                        val playingNow = player.isPlaying
                        if (playingNow != isPlaying) {
                            isPlaying = playingNow
                        }

                        if (abLoop.isActive && pos >= abLoop.pointBMs!!) {
                            controlPlayer.seekTo(abLoop.pointAMs!!)
                        }

                        if (tick > 0 && tick % 100 == 0 && dur > 0L && settings.resumeEnabled) {
                            settingsRepository.saveResumePosition(currentUri.toString(), pos, dur, currentTitle)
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
                    val persistedBoost = if (clamped > 100) clamped else 100
                    if (settingsRepository.settings.value.softwareBoostPercent != persistedBoost) {
                        settingsRepository.updateSettings { it.copy(softwareBoostPercent = persistedBoost) }
                    }
                }

                fun applyScreenOrientation(mode: ScreenOrientationMode) {
                    screenOrientationMode = mode
                    val effective = GestureEngine.resolveScreenOrientation(
                        mode = mode,
                        autoRotateToVideo = settings.autoRotateToVideo,
                        videoWidth = videoNaturalWidth,
                        videoHeight = videoNaturalHeight,
                        unappliedRotationDeg = videoUnappliedRotationDeg,
                        manualRotationDeg = videoRotationDeg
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
                    videoRotationDeg,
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

                fun selectVideoTrack(opt: TrackOption?) {
                    val builder = player.trackSelectionParameters.buildUpon()
                    if (opt == null) {
                        builder.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                    } else {
                        val group = player.currentTracks.groups.getOrNull(opt.groupIndex) ?: return
                        builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, opt.trackIndex))
                    }
                    player.trackSelectionParameters = builder.build()
                }

                val activeCueState = remember {
                    derivedStateOf {
                        if (!subVisible || externalCues.isEmpty()) null
                        else SubtitleParser.findActiveCue(externalCues, currentPosState.longValue, subSyncOffsetMs, subSpeedFloat)
                    }
                }
                val activeSubtitleState = remember {
                    derivedStateOf {
                        activeCueState.value?.text ?: if (subVisible) embeddedSubtitleText else null
                    }
                }

                keySubToggleHandler = { subVisible = !subVisible }
                keyCueJumpHandler = { delta ->
                    val target = SubtitleParser.findAdjacentCueStartMs(externalCues, currentPosState.longValue, subSyncOffsetMs, delta, subSpeedFloat)
                    if (target != null) {
                        controlPlayer.seekTo(target)
                        currentPosState.longValue = target
                    }
                }
                keyMuteHandler = { muted = !muted }
                keyRotateHandler = { videoRotationDeg = (videoRotationDeg + 90) % 360 }

                fun addBookmarkAtCurrent() {
                    val pos = currentPosState.longValue
                    val bm = VideoBookmark(pos, "Scene ${bookmarks.size + 1} (${formatTimeMs(pos)})")
                    val next = (bookmarks + bm).sortedBy { it.positionMs }
                    bookmarks = next
                    settingsRepository.saveBookmarks(currentUri.toString(), next)
                    Toast.makeText(this@PlayerActivity, "Bookmarked ${formatTimeMs(pos)}", Toast.LENGTH_SHORT).show()
                }

                val nextTrackTitle = remember(currentIndex, currentPlaylistTitles, settings.loopMode) {
                    when {
                        currentIndex + 1 < currentPlaylistTitles.size -> currentPlaylistTitles[currentIndex + 1]
                        settings.loopMode == LoopMode.ALL && currentPlaylistTitles.size > 1 -> currentPlaylistTitles[0]
                        else -> null
                    }
                }

                val displayedPlaybackSpeed = if (jamSessionState.active) jamSessionState.roomRate else playbackSpeed

                PlayerScreen(
                    player = controlPlayer,
                    videoUri = currentUri,
                    playbackErrorMessage = playbackErrorMessage,
                    onRetryPlayback = {
                        playbackErrorMessage = null
                        controlPlayer.prepare()
                        controlPlayer.play()
                    },
                    onDismissFirstPlayGuide = {
                        settingsRepository.updateSettings { it.copy(firstPlayGuideSeen = true) }
                    },
                    title = currentTitle,
                    isPlaying = isPlaying,
                    positionState = currentPosState,
                    durationState = durationState,
                    playbackSpeed = displayedPlaybackSpeed,
                    decoderMode = decoderMode,
                    aspectMode = aspectMode,
                    settings = settings,
                    brightnessNormalized = brightnessNorm,
                    volumePercent = volumePercent,
                    activeSubtitleText = null,
                    activeSubtitleState = activeSubtitleState,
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
                    chapters = chapters,
                    isInPipMode = isInPip,
                    hasNext = currentIndex < currentPlaylistUris.lastIndex || settings.loopMode == LoopMode.ALL,
                    hasPrev = currentIndex > 0 || settings.loopMode == LoopMode.ALL,
                    nextTitle = nextTrackTitle,
                    isBuffering = isBuffering,
                    isEnded = isEnded,
                    videoWidth = videoNaturalWidth,
                    videoHeight = videoNaturalHeight,
                    videoUnappliedRotationDeg = videoUnappliedRotationDeg,
                    videoResolution = videoResolution,
                    videoTracks = videoTracks,
                    hasSubtitles = externalCues.isNotEmpty() || embeddedSubTracks.isNotEmpty(),
                    subtitlesEnabled = subVisible,
                    zoomScale = zoomScale,
                    onZoomScaleChange = { zoomScale = it },
                    onBack = { finish() },
                    onTogglePlayPause = {
                        if (controlPlayer.isPlaying) controlPlayer.pause() else controlPlayer.play()
                    },
                    onSeekTo = { pos ->
                        val fromMs = controlPlayer.currentPosition.coerceAtLeast(0L)
                        val clamped = pos.coerceIn(0L, durationState.longValue.coerceAtLeast(1L))
                        PerfTrace.beginLocalSeekToFrame(fromMs = fromMs, targetMs = clamped)
                        controlPlayer.seekTo(clamped)
                        currentPosState.longValue = clamped
                    },
                    onSeekBy = { delta ->
                        val fromMs = controlPlayer.currentPosition.coerceAtLeast(0L)
                        val clamped = (fromMs + delta).coerceIn(0L, durationState.longValue.coerceAtLeast(1L))
                        PerfTrace.beginLocalSeekToFrame(fromMs = fromMs, targetMs = clamped)
                        controlPlayer.seekTo(clamped)
                        currentPosState.longValue = clamped
                    },
                    onStepFrame = { frameDelta ->
                        controlPlayer.pause()
                        val stepMs = 33L * frameDelta
                        val clamped = (controlPlayer.currentPosition + stepMs).coerceIn(0L, durationState.longValue.coerceAtLeast(1L))
                        controlPlayer.seekTo(clamped)
                        currentPosState.longValue = clamped
                    },
                    onChangeSpeed = { speed ->
                        if (jamSessionState.active && !jamSessionState.canControlPlayback) {
                            Toast.makeText(this, "Host-only playback control", Toast.LENGTH_SHORT).show()
                        } else {
                            val clamped = speed.coerceIn(GestureEngine.MIN_SPEED, GestureEngine.MAX_SPEED)
                            if (!jamSessionState.active) {
                                playbackSpeed = clamped
                            }
                            controlPlayer.playbackParameters = PlaybackParameters(clamped)
                        }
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
                    onSelectAspect = { aspectMode = it },
                    onSelectVideoTrack = ::selectVideoTrack,
                    onToggleSubtitles = {
                        if (externalCues.isEmpty() && embeddedSubTracks.isEmpty()) {
                            sidePanelTab = PlayerSideTab.SUBTITLES
                        } else {
                            subVisible = !subVisible
                            Toast.makeText(
                                this@PlayerActivity,
                                if (subVisible) "Subtitles on" else "Subtitles off",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    onBrightnessChange = ::applyBrightness,
                    onVolumePercentChange = ::applyVolumePercent,
                    onJumpSubtitleCue = { delta ->
                        val target = SubtitleParser.findAdjacentCueStartMs(externalCues, currentPosState.longValue, subSyncOffsetMs, delta, subSpeedFloat)
                        if (target != null) {
                            controlPlayer.seekTo(target)
                            currentPosState.longValue = target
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
                    onEnterPip = { enterPip(videoNaturalWidth, videoNaturalHeight, videoUnappliedRotationDeg + videoRotationDeg) },
                    onCaptureSnapshot = { captureFrameSnapshot(currentUri, currentPosState.longValue) },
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
                    onResetAutoOrientation = {
                        settingsRepository.updateSettings { it.copy(autoRotateToVideo = true) }
                        applyScreenOrientation(ScreenOrientationMode.AUTO)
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
                        val pos = currentPosState.longValue
                        abLoop = when {
                            abLoop.pointAMs == null -> abLoop.copy(pointAMs = pos, enabled = false)
                            abLoop.pointBMs == null && pos > abLoop.pointAMs!! -> abLoop.copy(pointBMs = pos, enabled = true)
                            else -> ABLoopState()
                        }
                    },
                    onAddBookmark = ::addBookmarkAtCurrent,
                    onOpenQueueSheet = { sidePanelTab = PlayerSideTab.QUEUE },
                    onOpenMediaInfo = { sidePanelTab = PlayerSideTab.PLAYBACK },
                    onOpenAudioSheet = { sidePanelTab = PlayerSideTab.AUDIO },
                    onOpenSubtitleSheet = { sidePanelTab = PlayerSideTab.SUBTITLES },
                    onOpenToolsSheet = { sidePanelTab = PlayerSideTab.PLAYBACK },
                    onPrevVideo = { advancePlaylist(-1, wrap = settings.loopMode == LoopMode.ALL) },
                    onNextVideo = { advancePlaylist(1, wrap = settings.loopMode == LoopMode.ALL) },
                    jamAvailable = jamAvailable,
                    jamSessionState = jamSessionState,
                    jamChatMessages = jamChatMessages,
                    jamFloatingReactions = jamFloatingReactions,
                    onOpenJamSheet = {
                        jamSheetInitialTab = 0
                        showJamSheet = true
                    },
                    onOpenJamQueue = {
                        jamSheetInitialTab = 1
                        showJamSheet = true
                    },
                    onSendJamChat = { text -> jamCoordinator?.sendChatMessage(text) },
                    onSendJamReaction = { sym -> jamCoordinator?.sendReaction(sym) },
                    onSaveJamFriend = { peerId -> jamCoordinator?.requestSaveFriend(peerId) },
                    onIgnoreJamFriend = { peerId -> jamCoordinator?.ignoreFriendRequest(peerId) },
                    onForceJamResync = { jamCoordinator?.forceResync() },
                    onReplayJamPinnedReaction = { reactionId -> jamCoordinator?.replayPinnedReaction(reactionId) },
                    onWatchChatLink = { url ->
                        if (jamSessionState.canChangeVideo) {
                            jamCoordinator?.changeLinkVideo(url)
                        } else if (jamSessionState.localCanAddQueue) {
                            jamCoordinator?.addLinkToQueue(url)
                            Toast.makeText(this@PlayerActivity, "Added link to Jam queue", Toast.LENGTH_SHORT).show()
                        }
                    },
                    castUiState = castUiState,
                    onRefreshCastRoutes = { castController.refreshRoutes() },
                    onSelectCastRoute = { routeId ->
                        val ok = castController.castMediaToRoute(
                            routeId = routeId,
                            videoUri = currentUri,
                            title = currentTitle,
                            positionMs = controlPlayer.currentPosition.coerceAtLeast(0L),
                            subtitleCues = externalCues
                        )
                        if (ok) {
                            controlPlayer.pause()
                        } else {
                            Toast.makeText(
                                this@PlayerActivity,
                                "Cast works with local videos on this device.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    onDisconnectCast = { castController.stopCasting() },
                    onToggleCastPlayPause = { castController.toggleRemotePlayPause() }
                )

                if (showJamSheet) {
                    when (val jp = jamPhase) {
                        is JamUiPhase.Idle -> {
                            val jamFriends by remember(jamCoordinator) {
                                jamCoordinator?.friendRepository?.observeAllFriends() ?: flowOf(emptyList())
                            }.collectAsState(initial = emptyList())
                            JamModalSheet(
                                title = "Watch Together",
                                subtitle = "Host this video for friends or join a room",
                                badgeText = "HOST",
                                badgeHighlighted = true,
                                onDismiss = { showJamSheet = false }
                            ) {
                                JamStartFromMovieSheetContent(
                                    movieTitle = currentTitle,
                                    friends = jamFriends,
                                    onStartWithCode = { makeLighter ->
                                        if (currentUri.scheme == "http" || currentUri.scheme == "https") {
                                            jamCoordinator?.startHostingLink(
                                                displayName = settings.jamDisplayName,
                                                rawUrl = jamSessionState.activeLinkUrl.ifBlank { currentUri.toString() },
                                                relayOnly = settings.jamRelayOnly
                                            )
                                        } else {
                                            jamCoordinator?.startHostingWithOptionalLighterCopy(
                                                displayName = settings.jamDisplayName,
                                                videoUri = currentUri,
                                                videoTitle = currentTitle,
                                                durationHintMs = durationState.longValue,
                                                relayOnly = settings.jamRelayOnly,
                                                hostStreamEnabled = settings.jamHostStreamEnabled,
                                                makeLighterCopy = makeLighter
                                            )
                                        }
                                    },
                                    onStartWithLink = { linkUrl ->
                                        jamCoordinator?.startHostingLink(
                                            displayName = settings.jamDisplayName,
                                            rawUrl = linkUrl,
                                            relayOnly = settings.jamRelayOnly
                                        )
                                    },
                                    onInviteFriends = { selected, makeLighter ->
                                        jamCoordinator?.startHostingWithOptionalLighterCopy(
                                            displayName = settings.jamDisplayName,
                                            videoUri = currentUri,
                                            videoTitle = currentTitle,
                                            durationHintMs = durationState.longValue,
                                            relayOnly = settings.jamRelayOnly,
                                            hostStreamEnabled = settings.jamHostStreamEnabled,
                                            makeLighterCopy = makeLighter,
                                            friends = selected
                                        )
                                    },
                                    onCancel = { showJamSheet = false },
                                    movieDurationMs = durationState.longValue,
                                    movieResolution = videoResolution,
                                    initialDisplayName = settings.jamDisplayName,
                                    initialRelayOnly = settings.jamRelayOnly,
                                    onJoinRoom = { code, name, relay ->
                                        jamCoordinator?.joinByCode(code, name, relay)
                                    }
                                )
                            }
                        }
                        is JamUiPhase.TranscodingLighterCopy -> {
                            JamModalSheet(
                                title = "Preparing 720p Copy",
                                subtitle = "Transcoding lighter H.264 stream",
                                onDismiss = {
                                    jamCoordinator?.cancelLighterCopyTranscode()
                                    showJamSheet = false
                                }
                            ) {
                                JamTranscodingProgressContent(
                                    movieTitle = jp.movieTitle,
                                    progressPercent = jp.progressPercent,
                                    onCancel = {
                                        jamCoordinator?.cancelLighterCopyTranscode()
                                        showJamSheet = false
                                    }
                                )
                            }
                        }
                        is JamUiPhase.CreatingRoom -> {
                            JamModalSheet(title = "Starting GX Jam", subtitle = "Allocating private room & hashing video", onDismiss = { showJamSheet = false }) {
                                JamProgressContent("Setting up end-to-end encrypted room…") {
                                    jamCoordinator?.leaveOrEndSession()
                                    showJamSheet = false
                                }
                            }
                        }
                        is JamUiPhase.Connecting -> {
                            JamModalSheet(title = "Joining GX Jam", subtitle = "Verifying room & performing handshake", onDismiss = { showJamSheet = false }) {
                                JamProgressContent("Connecting to friend's Jam room…") {
                                    jamCoordinator?.leaveOrEndSession()
                                    showJamSheet = false
                                }
                            }
                        }
                        is JamUiPhase.HostingLobby -> {
                            JamModalSheet(
                                title = "GX Jam Lobby",
                                subtitle = "Share code with up to 7 friends",
                                badgeText = "HOST",
                                badgeHighlighted = true,
                                onDismiss = { showJamSheet = false }
                            ) {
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
                                    },
                                    onChangeVideo = {
                                        jamChangeVideoPicker.launch(arrayOf("video/*"))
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
                                            settings.jamDisplayName,
                                            currentUri,
                                            currentTitle,
                                            durationState.longValue,
                                            relayOnly = settings.jamRelayOnly,
                                            hostStreamEnabled = settings.jamHostStreamEnabled
                                        )
                                        if (settings.jamDefaultHostOnly) {
                                            jamCoordinator?.setControlMode(JamControlMode.HOST_ONLY)
                                        }
                                    },
                                    onDismiss = {
                                        jamCoordinator?.leaveOrEndSession()
                                        showJamSheet = false
                                    }
                                )
                            }
                        }
                        else -> {
                            JamModalSheet(
                                title = "GX Jam Session",
                                subtitle = "End-to-end encrypted playback",
                                badgeText = if (jamSessionState.isHost) "HOST" else "SYNCED",
                                badgeHighlighted = jamSessionState.isHost,
                                onDismiss = { showJamSheet = false }
                            ) {
                                JamSecurityDetailsContent(
                                    state = jamSessionState,
                                    onToggleControlMode = { mode -> jamCoordinator?.setControlMode(mode) },
                                    onInviteMore = { jamCoordinator?.inviteMore() },
                                    onSaveFriend = { peerId -> jamCoordinator?.requestSaveFriend(peerId) },
                                    onIgnoreFriend = { peerId -> jamCoordinator?.ignoreFriendRequest(peerId) },
                                    onLeaveOrEnd = {
                                        jamCoordinator?.leaveOrEndSession()
                                        showJamSheet = false
                                    },
                                    onSetPeerControl = { peerId, allowed ->
                                        jamCoordinator?.setPeerControl(peerId, allowed)
                                    },
                                    onToggleViewerVideoChange = { allowed ->
                                        jamCoordinator?.setAllowViewerVideoChange(allowed)
                                    },
                                    onChangeVideo = {
                                        showJamSheet = false
                                        jamChangeVideoPicker.launch(arrayOf("video/*"))
                                    },
                                    onChangeLinkVideo = { url -> jamCoordinator?.changeLinkVideo(url) },
                                    onForceResync = { jamCoordinator?.forceResync() },
                                    onTogglePauseOnBuffer = { enabled -> jamCoordinator?.setPauseOnBuffer(enabled) },
                                    onTogglePlayPause = {
                                        if (controlPlayer.isPlaying) controlPlayer.pause() else controlPlayer.play()
                                    },
                                    onSeekBy = { delta ->
                                        val clamped = (controlPlayer.currentPosition + delta).coerceIn(0L, durationState.longValue.coerceAtLeast(1L))
                                        controlPlayer.seekTo(clamped)
                                        currentPosState.longValue = clamped
                                    },
                                    onChangeSpeed = { speed ->
                                        val clamped = speed.coerceIn(GestureEngine.MIN_SPEED, GestureEngine.MAX_SPEED)
                                        playbackSpeed = clamped
                                        controlPlayer.playbackParameters = PlaybackParameters(clamped)
                                    },
                                    onShareSubtitles = {
                                        showJamSheet = false
                                        subPicker.launch(arrayOf("*/*"))
                                    },
                                    onKickPeer = { peerId -> jamCoordinator?.kickPeer(peerId) },
                                    onApplySharedSubtitle = { sharedSub ->
                                        externalCues = SubtitleParser.parseText(sharedSub.content, sharedSub.fileName)
                                        subVisible = true
                                        jamCoordinator?.clearSharedSubtitleOffer()
                                        Toast.makeText(
                                            this@PlayerActivity,
                                            "Loaded ${externalCues.size} subtitle cues",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    onDismissSharedSubtitle = { jamCoordinator?.clearSharedSubtitleOffer() },
                                    initialTab = jamSheetInitialTab,
                                    onAddQueueVideo = { mode ->
                                        pendingQueueAddMode = mode
                                        jamQueueAddPicker.launch(arrayOf("video/*"))
                                    },
                                    onAddQueueLink = { url -> jamCoordinator?.addLinkToQueue(url) },
                                    onUpvoteQueueItem = { itemId -> jamCoordinator?.upvoteQueueItem(itemId) },
                                    onRemoveQueueItem = { itemId -> jamCoordinator?.removeQueueItem(itemId) },
                                    onSetQueueItemMode = { itemId, mode -> jamCoordinator?.setQueueItemMode(itemId, mode) },
                                    onSetQueueAllowMembers = { allowed -> jamCoordinator?.setQueueAllowMembers(allowed) },
                                    onStartNextQueueItem = { mode -> jamCoordinator?.startNextQueueItem(mode) },
                                    onWatchChatLink = { url ->
                                        if (jamSessionState.canChangeVideo) {
                                            jamCoordinator?.changeLinkVideo(url)
                                        } else if (jamSessionState.localCanAddQueue) {
                                            jamCoordinator?.addLinkToQueue(url)
                                            Toast.makeText(this@PlayerActivity, "Added link to Jam queue", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                if (jamSessionSummary != null) {
                    JamModalSheet(
                        title = "Jam Ended",
                        subtitle = jamSessionSummary.movieTitle,
                        onDismiss = { jamCoordinator?.dismissSessionSummary() }
                    ) {
                        JamEndOfJamSummaryContent(
                            summary = jamSessionSummary,
                            onAcceptFriend = { participant -> jamCoordinator?.acceptFriendFromSummary(participant) },
                            onDone = { jamCoordinator?.dismissSessionSummary() }
                        )
                    }
                }

                PlayerSideSettingsPanel(
                    activeTab = sidePanelTab,
                    onSelectTab = { sidePanelTab = it },
                    onDismiss = { sidePanelTab = null },
                    settings = settings,
                    playbackSpeed = playbackSpeed,
                    aspectMode = aspectMode,
                    zoomScale = zoomScale,
                    decoderMode = decoderMode,
                    abLoop = abLoop,
                    positionState = currentPosState,
                    durationState = durationState,
                    sleepTimerRemainingSec = sleepTimerRemainingSec,
                    activeSleepMinutes = activeSleepMinutes,
                    videoRotationDeg = videoRotationDeg,
                    mirrorHorizontal = mirrorHorizontal,
                    flipVertical = flipVertical,
                    videoTrackOff = videoTrackOff,
                    backgroundPlayEnabled = backgroundPlayEnabled,
                    onToggleTheme = {
                        val next = if (settings.themeMode == AppThemeMode.WHITE) AppThemeMode.DARK else AppThemeMode.WHITE
                        settingsRepository.updateSettings { it.copy(themeMode = next) }
                    },
                    onChangeSpeed = { speed ->
                        if (jamSessionState.active && !jamSessionState.canControlPlayback) {
                            Toast.makeText(this, "Host-only playback control", Toast.LENGTH_SHORT).show()
                        } else {
                            val clamped = speed.coerceIn(GestureEngine.MIN_SPEED, GestureEngine.MAX_SPEED)
                            if (!jamSessionState.active) {
                                playbackSpeed = clamped
                            }
                            controlPlayer.playbackParameters = PlaybackParameters(clamped)
                        }
                    },
                    onSelectAspect = { mode -> aspectMode = mode },
                    onChangeZoom = { next -> zoomScale = GestureEngine.clampZoom(next) },
                    onResetZoom = { zoomScale = 1.0f },
                    onStepFrame = { frameDelta ->
                        controlPlayer.pause()
                        val stepMs = 33L * frameDelta
                        val clamped = (controlPlayer.currentPosition + stepMs).coerceIn(0L, durationState.longValue.coerceAtLeast(1L))
                        controlPlayer.seekTo(clamped)
                        currentPosState.longValue = clamped
                    },
                    onCaptureSnapshot = { captureFrameSnapshot(currentUri, currentPosState.longValue) },
                    onEnterPip = { enterPip(videoNaturalWidth, videoNaturalHeight, videoUnappliedRotationDeg + videoRotationDeg) },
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
                    onToggleGestureFlag = { settingsRepository.toggleGestureFlag(it) },
                    onUpdateSettings = { updater ->
                        val wasAuto = settings.autoRotateToVideo
                        settingsRepository.updateSettings(updater)
                        if (!wasAuto && settingsRepository.settings.value.autoRotateToVideo) {
                            screenOrientationMode = ScreenOrientationMode.AUTO
                        }
                    },
                    eqState = eqState,
                    presets = audioDsp.presets,
                    audioTracks = audioTracks,
                    stereoMode = settings.stereoMode,
                    muted = muted,
                    externalAudioName = externalAudioName,
                    onSelectAudioTrack = ::selectTrack,
                    onPickExternalAudio = { audioPicker.launch(arrayOf("audio/*")) },
                    onClearExternalAudio = {
                        externalAudioUri = null
                        externalAudioName = null
                        Toast.makeText(this@PlayerActivity, "Switched to embedded audio", Toast.LENGTH_SHORT).show()
                    },
                    onToggleMute = { muted = it },
                    onSelectStereoMode = { mode ->
                        settingsRepository.updateSettings { it.copy(stereoMode = mode) }
                        playbackService?.setStereoMode(mode)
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
                    hasLoadedSubtitle = externalCues.isNotEmpty(),
                    syncOffsetMs = subSyncOffsetMs,
                    subtitleSpeed = subSpeedFloat,
                    subtitleCues = externalCues,
                    activeCueIndex = if (sidePanelTab == PlayerSideTab.SUBTITLES) (activeCueState.value?.index ?: -1) else -1,
                    embeddedSubTracks = embeddedSubTracks,
                    onSelectEmbeddedSubTrack = { opt ->
                        selectTrack(opt)
                        subVisible = true
                    },
                    onJumpSubtitleCue = { delta ->
                        val target = SubtitleParser.findAdjacentCueStartMs(externalCues, currentPosState.longValue, subSyncOffsetMs, delta, subSpeedFloat)
                        if (target != null) {
                            controlPlayer.seekTo(target)
                            currentPosState.longValue = target
                        }
                    },
                    onSeekToMs = { targetMs ->
                        controlPlayer.seekTo(targetMs)
                        currentPosState.longValue = targetMs
                    },
                    onSubtitleSpeedChange = { subSpeedFloat = it },
                    onPickSubtitleFile = { subPicker.launch(arrayOf("*/*")) },
                    onToggleSubtitleVisible = { subVisible = !subVisible },
                    onSyncOffsetChange = { subSyncOffsetMs = it },
                    title = currentTitle,
                    videoResolution = videoResolution,
                    playlistTitles = currentPlaylistTitles,
                    currentIndex = currentIndex,
                    bookmarks = bookmarks,
                    chapters = chapters,
                    aiSubtitleState = aiSubtitleState,
                    onStartAiSubtitles = {
                        if (!aiSubtitleState.isRunning) {
                            aiCancelRef.set(false)
                            aiJob?.cancel()
                            val activeUri = currentUri
                            val activeTitle = currentTitle
                            val modelChoice = settings.whisperModel
                            val translateChoice = settings.whisperTranslateToEnglish
                            aiJob = aiScope.launch {
                                val res = WhisperSubtitleGenerator.generate(
                                    context = this@PlayerActivity,
                                    videoUri = activeUri,
                                    videoTitle = activeTitle,
                                    model = modelChoice,
                                    translateToEnglish = translateChoice,
                                    isCancelled = { aiCancelRef.get() },
                                    onState = { st -> aiSubtitleState = st }
                                )
                                res.onSuccess { (_, cues) ->
                                    externalCues = cues
                                    subVisible = true
                                }
                            }
                        }
                    },
                    onCancelAiSubtitles = {
                        aiCancelRef.set(true)
                        aiJob?.cancel()
                        aiSubtitleState = aiSubtitleState.copy(
                            stage = com.playx.player.subtitles.AiSubtitleStage.CANCELLED,
                            progress = 0f,
                            statusText = "Cancelled"
                        )
                    },
                    onSelectPlaylistIndex = { idx ->
                        if (idx in currentPlaylistUris.indices) {
                            if (jamSessionState.active && !jamSessionState.canChangeVideo) {
                                Toast.makeText(this@PlayerActivity, "Host controls the Jam video", Toast.LENGTH_SHORT).show()
                            } else {
                                val nextUri = Uri.parse(currentPlaylistUris[idx])
                                val nextTitle = currentPlaylistTitles[idx]
                                currentIndex = idx
                                currentUri = nextUri
                                currentTitle = nextTitle
                                if (jamSessionState.active && jamSessionState.canChangeVideo) {
                                    if (nextUri.scheme == "http" || nextUri.scheme == "https") {
                                        jamCoordinator?.changeVirtualVideo(nextTitle, 0L)
                                    } else {
                                        jamCoordinator?.changeVideo(nextUri, nextTitle)
                                    }
                                }
                            }
                        }
                    },
                    onAddBookmark = ::addBookmarkAtCurrent,
                    onSeekToBookmark = { bm ->
                        controlPlayer.seekTo(bm.positionMs)
                        currentPosState.longValue = bm.positionMs
                    },
                    onDeleteBookmark = { bm ->
                        val next = bookmarks.filterNot { it == bm }
                        bookmarks = next
                        settingsRepository.saveBookmarks(currentUri.toString(), next)
                    },
                    onDownloadCurrentStream = if (currentUri.scheme?.startsWith("http", ignoreCase = true) == true) {
                        {
                            streamDownloadManager.enqueueDownload(
                                url = currentUri.toString(),
                                titleHint = currentTitle,
                                userAgent = settings.httpUserAgent,
                                onCompleted = {
                                    Toast.makeText(this@PlayerActivity, "Stream downloaded to Movies/GX-Downloads", Toast.LENGTH_SHORT).show()
                                }
                            )
                            Toast.makeText(this@PlayerActivity, "Downloading stream in background…", Toast.LENGTH_SHORT).show()
                        }
                    } else null
                )
            }
        }
    }

    private fun enterPip(
        videoWidth: Int = 0,
        videoHeight: Int = 0,
        rotationDeg: Int = 0
    ) {
        val ratio = if (videoWidth > 0 && videoHeight > 0) {
            val totalRot = ((rotationDeg % 360) + 360) % 360
            val (dispW, dispH) = if (totalRot % 180 == 90) videoHeight to videoWidth else videoWidth to videoHeight
            val aspect = (dispW.toFloat() / dispH.toFloat()).coerceIn(0.45f, 2.2f)
            Rational((aspect * 1000).toInt().coerceAtLeast(1), 1000)
        } else {
            Rational(16, 9)
        }
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(ratio)
            .build()
        enterPictureInPictureMode(params)
    }

    private fun captureFrameSnapshot(uri: Uri, positionMs: Long) {
        val appContext = applicationContext
        lifecycleScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val retriever = MediaMetadataRetriever()
                val bitmap = try {
                    retriever.setDataSource(appContext, uri)
                    retriever.getFrameAtTime(positionMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } finally {
                    runCatching { retriever.release() }
                }
                if (bitmap != null) {
                    try {
                        val outDir = appContext.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: appContext.filesDir
                        val outFile = File(outDir, "GXPlayer_Snap_${System.currentTimeMillis()}.png")
                        FileOutputStream(outFile).use { fos ->
                            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
                        }
                        outFile.name
                    } finally {
                        bitmap.recycle()
                    }
                } else {
                    null
                }
            }
            withContext(Dispatchers.Main) {
                result.onSuccess { name ->
                    Toast.makeText(
                        this@PlayerActivity,
                        if (name != null) "Saved snapshot: $name" else "Snapshot unavailable for this stream",
                        Toast.LENGTH_SHORT
                    ).show()
                }.onFailure {
                    Toast.makeText(this@PlayerActivity, "Snapshot failed: ${it.localizedMessage}", Toast.LENGTH_SHORT).show()
                }
            }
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
            if (uri != null && dur > 0L && settingsRepository.settings.value.resumeEnabled) {
                val resolvedTitle = p.currentMediaItem?.mediaMetadata?.title?.toString()
                settingsRepository.saveResumePosition(uri, pos, dur, resolvedTitle)
                if (settingsRepository.settings.value.continueOnOtherDeviceEnabled) {
                    val syncUri = Uri.parse(uri)
                    val ctx = applicationContext
                    kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                        com.playx.player.data.ResumeSyncStore.publishForUri(ctx, syncUri, pos, dur)
                    }
                }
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
        const val EXTRA_AUDIO_URI = "extra_audio_uri"
        const val EXTRA_HTTP_HEADERS = "extra_http_headers"
        const val EXTRA_PLAYLIST_URIS = "extra_playlist_uris"
        const val EXTRA_PLAYLIST_TITLES = "extra_playlist_titles"
        const val EXTRA_START_INDEX = "extra_start_index"
        const val EXTRA_START_POSITION_MS = "extra_start_position_ms"

        private fun formatPlaybackErrorMessage(
        error: androidx.media3.common.PlaybackException,
        uri: Uri
    ): String {
        var root: Throwable? = error
        while (root != null) {
            when (root) {
                is HttpDataSource.InvalidResponseCodeException -> {
                    val code = root.responseCode
                    return "Stream returned HTTP $code. Check the URL or try a different User-Agent."
                }
                is HttpDataSource.HttpDataSourceException -> {
                    val detail = root.cause?.localizedMessage?.takeIf { it.isNotBlank() }
                    return if (detail != null) {
                        "Unable to connect to stream: $detail"
                    } else {
                        "Network error while loading stream (${error.errorCodeName})."
                    }
                }
                is UnrecognizedInputFormatException -> {
                    return "This URL did not serve a playable video or playlist stream."
                }
            }
            root = root.cause
        }
        val scheme = uri.scheme?.lowercase(java.util.Locale.US)
        return if (scheme == "http" || scheme == "https" || scheme == "rtsp" || scheme == "rtmp") {
            "Unable to play stream (${error.errorCodeName})."
        } else {
            "Unable to play this video."
        }
    }

    private fun parseHeaderList(raw: List<String>?): Map<String, String> {
            if (raw.isNullOrEmpty()) return emptyMap()
            val out = LinkedHashMap<String, String>()
            for (line in raw) {
                val idx = line.indexOf(':')
                if (idx > 0) {
                    val k = line.substring(0, idx).trim()
                    val v = line.substring(idx + 1).trim()
                    if (k.isNotEmpty()) out[k] = v
                }
            }
            return out
        }

        fun createIntent(
            context: Context,
            uri: Uri,
            title: String,
            subtitleUri: Uri? = null,
            playlistUris: ArrayList<String>? = null,
            playlistTitles: ArrayList<String>? = null,
            startIndex: Int = 0,
            startPositionMs: Long = -1L,
            audioUri: Uri? = null,
            httpHeaders: Map<String, String> = emptyMap()
        ): Intent {
            return Intent(context, PlayerActivity::class.java).apply {
                putExtra(EXTRA_URI, uri.toString())
                putExtra(EXTRA_TITLE, title)
                subtitleUri?.let { putExtra(EXTRA_SUB_URI, it.toString()) }
                audioUri?.let { putExtra(EXTRA_AUDIO_URI, it.toString()) }
                if (uri.scheme.equals("content", ignoreCase = true)) {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    clipData = android.content.ClipData.newRawUri("", uri)
                }
                if (httpHeaders.isNotEmpty()) {
                    putStringArrayListExtra(
                        EXTRA_HTTP_HEADERS,
                        ArrayList(httpHeaders.entries.map { "${it.key}: ${it.value}" })
                    )
                }
                playlistUris?.let { putStringArrayListExtra(EXTRA_PLAYLIST_URIS, it) }
                playlistTitles?.let { putStringArrayListExtra(EXTRA_PLAYLIST_TITLES, it) }
                putExtra(EXTRA_START_INDEX, startIndex)
                if (startPositionMs >= 0L) putExtra(EXTRA_START_POSITION_MS, startPositionMs)
            }
        }
    }
}
