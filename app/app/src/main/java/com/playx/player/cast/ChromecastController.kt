package com.playx.player.cast

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.mediarouter.media.MediaControlIntent
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.playx.player.model.SubtitleCue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.Closeable

@Immutable
data class CastDeviceRoute(
    val id: String,
    val name: String,
    val isConnected: Boolean = false
)

@Immutable
data class CastSessionUiState(
    val routes: List<CastDeviceRoute> = emptyList(),
    val activeDeviceName: String? = null,
    val castingUrl: String? = null,
    val isCasting: Boolean = false,
    val isPlayingRemote: Boolean = false,
    val errorMessage: String? = null
)

class ChromecastController(
    context: Context,
    private val httpServer: CastMediaHttpServer = CastMediaHttpServer()
) : Closeable {
    private val appContext = context.applicationContext
    private val _state = MutableStateFlow(CastSessionUiState())
    val state: StateFlow<CastSessionUiState> = _state.asStateFlow()

    private val selector: MediaRouteSelector = MediaRouteSelector.Builder()
        .addControlCategory(
            CastMediaControlIntent.categoryForCast(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
        )
        .addControlCategory(MediaControlIntent.CATEGORY_REMOTE_PLAYBACK)
        .build()

    private var mediaRouter: MediaRouter? = null
    private var castContext: CastContext? = null
    private var pendingMedia: PendingCastRequest? = null

    private data class PendingCastRequest(
        val url: String,
        val subtitleUrl: String?,
        val mimeType: String,
        val title: String,
        val positionMs: Long
    )

    private val routeCallback = object : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = refreshRoutes()
        override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = refreshRoutes()
        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = refreshRoutes()
        override fun onRouteSelected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) = refreshRoutes()
        override fun onRouteUnselected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) = refreshRoutes()
    }

    private val sessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) {}
        override fun onSessionStarted(session: CastSession, sessionId: String) {
            val name = session.castDevice?.friendlyName ?: "Chromecast"
            _state.value = _state.value.copy(
                activeDeviceName = name,
                isCasting = true,
                errorMessage = null
            )
            pendingMedia?.let { req -> loadMediaIntoSession(session, req) }
        }

        override fun onSessionStartFailed(session: CastSession, error: Int) {
            httpServer.stop()
            _state.value = _state.value.copy(
                isCasting = false,
                activeDeviceName = null,
                castingUrl = null,
                errorMessage = "Could not connect to Chromecast (code $error)."
            )
        }

        override fun onSessionEnding(session: CastSession) {}
        override fun onSessionEnded(session: CastSession, error: Int) {
            httpServer.stop()
            pendingMedia = null
            _state.value = _state.value.copy(
                isCasting = false,
                activeDeviceName = null,
                castingUrl = null,
                isPlayingRemote = false
            )
        }

        override fun onSessionResuming(session: CastSession, sessionId: String) {}
        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
            val name = session.castDevice?.friendlyName ?: "Chromecast"
            _state.value = _state.value.copy(activeDeviceName = name, isCasting = true)
        }

        override fun onSessionResumeFailed(session: CastSession, error: Int) {}
        override fun onSessionSuspended(session: CastSession, reason: Int) {}
    }

    fun startDiscovery() {
        runCatching {
            val router = MediaRouter.getInstance(appContext)
            mediaRouter = router
            router.addCallback(
                selector,
                routeCallback,
                MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN
            )
            refreshRoutes()
        }
        val playAvailable = runCatching {
            GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(appContext) == ConnectionResult.SUCCESS
        }.getOrDefault(false)
        if (playAvailable) {
            runCatching {
                @Suppress("DEPRECATION")
                val ctx = CastContext.getSharedInstance(appContext)
                castContext = ctx
                ctx.sessionManager.addSessionManagerListener(sessionListener, CastSession::class.java)
                val activeSession = ctx.sessionManager.currentCastSession
                if (activeSession != null && activeSession.isConnected) {
                    _state.value = _state.value.copy(
                        isCasting = true,
                        activeDeviceName = activeSession.castDevice?.friendlyName ?: "Chromecast"
                    )
                }
            }
        }
    }

    fun refreshRoutes() {
        val router = mediaRouter ?: return
        val selectedId = router.selectedRoute.id
        val discovered = router.routes
            .filter { !it.isDefault && !it.isBluetooth && it.isEnabled && it.matchesSelector(selector) }
            .map { CastDeviceRoute(id = it.id, name = it.name.toString(), isConnected = it.id == selectedId) }
        _state.value = _state.value.copy(routes = discovered)
    }

    fun castMediaToRoute(
        routeId: String,
        videoUri: Uri,
        title: String,
        positionMs: Long,
        subtitleCues: List<SubtitleCue> = emptyList(),
        sourceOverride: CastMediaSource? = null
    ): Boolean {
        val source = sourceOverride
            ?: if (videoUri.scheme == "http" || videoUri.scheme == "https") {
                return false
            } else {
                CastMediaHttpServer.fromContentUri(appContext, videoUri, title)
            }
        if (source == null) {
            _state.value = _state.value.copy(errorMessage = "Could not open video for Chromecast.")
            return false
        }
        val (mediaUrl, subUrl) = httpServer.start(source = source, subtitleCues = subtitleCues)
        val req = PendingCastRequest(
            url = mediaUrl,
            subtitleUrl = subUrl,
            mimeType = source.mimeType,
            title = title,
            positionMs = positionMs
        )
        pendingMedia = req

        val router = mediaRouter
        val route = router?.routes?.firstOrNull { it.id == routeId }
        val activeSession = castContext?.sessionManager?.currentCastSession
        if (activeSession != null && activeSession.isConnected) {
            loadMediaIntoSession(activeSession, req)
        } else if (route != null) {
            route.select()
        }
        _state.value = _state.value.copy(
            castingUrl = mediaUrl,
            activeDeviceName = route?.name?.toString() ?: _state.value.activeDeviceName,
            isCasting = true,
            isPlayingRemote = true,
            errorMessage = null
        )
        return true
    }

    fun toggleRemotePlayPause() {
        val rmc = castContext?.sessionManager?.currentCastSession?.remoteMediaClient
        if (rmc != null) {
            if (rmc.isPlaying) {
                rmc.pause()
                _state.value = _state.value.copy(isPlayingRemote = false)
            } else {
                rmc.play()
                _state.value = _state.value.copy(isPlayingRemote = true)
            }
        } else {
            _state.value = _state.value.copy(isPlayingRemote = !_state.value.isPlayingRemote)
        }
    }

    fun seekRemote(positionMs: Long) {
        val rmc = castContext?.sessionManager?.currentCastSession?.remoteMediaClient ?: return
        rmc.seek(
            com.google.android.gms.cast.MediaSeekOptions.Builder()
                .setPosition(positionMs.coerceAtLeast(0L))
                .build()
        )
    }

    fun stopCasting() {
        runCatching {
            castContext?.sessionManager?.endCurrentSession(true)
        }
        runCatching {
            val router = mediaRouter
            val defaultRoute = router?.defaultRoute
            if (router != null && defaultRoute != null && router.selectedRoute.id != defaultRoute.id) {
                router.selectRoute(defaultRoute)
            }
        }
        httpServer.stop()
        pendingMedia = null
        _state.value = _state.value.copy(
            isCasting = false,
            activeDeviceName = null,
            castingUrl = null,
            isPlayingRemote = false
        )
    }

    private fun loadMediaIntoSession(session: CastSession, req: PendingCastRequest) {
        val rmc = session.remoteMediaClient ?: return
        val metadata = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply {
            putString(MediaMetadata.KEY_TITLE, req.title)
        }
        val tracks = if (req.subtitleUrl != null) {
            listOf(
                MediaTrack.Builder(1L, MediaTrack.TYPE_TEXT)
                    .setName("Subtitles")
                    .setSubtype(MediaTrack.SUBTYPE_SUBTITLES)
                    .setContentId(req.subtitleUrl)
                    .setContentType("text/vtt")
                    .build()
            )
        } else {
            emptyList()
        }
        val mediaInfo = MediaInfo.Builder(req.url)
            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType(req.mimeType)
            .setMetadata(metadata)
            .apply {
                if (tracks.isNotEmpty()) setMediaTracks(tracks)
            }
            .build()
        val loadData = MediaLoadRequestData.Builder()
            .setMediaInfo(mediaInfo)
            .setAutoplay(true)
            .setCurrentTime(req.positionMs.coerceAtLeast(0L))
            .build()
        rmc.load(loadData)
        _state.value = _state.value.copy(
            castingUrl = req.url,
            isCasting = true,
            isPlayingRemote = true
        )
    }

    override fun close() {
        runCatching { mediaRouter?.removeCallback(routeCallback) }
        runCatching { castContext?.sessionManager?.removeSessionManagerListener(sessionListener, CastSession::class.java) }
        httpServer.stop()
    }
}
