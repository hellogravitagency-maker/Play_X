package com.playx.player.jam.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import androidx.media3.datasource.DataSource
import com.playx.player.data.SettingsRepository
import com.playx.player.download.DownloadQuality
import com.playx.player.download.LinkDownloadManager
import com.playx.player.download.PlaylistLinkDetector
import com.playx.player.jam.crypto.CryptoException
import com.playx.player.jam.crypto.JamCrypto
import com.playx.player.jam.crypto.JamRole
import com.playx.player.jam.crypto.JamSessionCrypto
import com.playx.player.jam.crypto.NoiseKkSession
import com.playx.player.jam.crypto.Spake2Session
import com.playx.player.jam.crypto.hexToByteArray
import com.playx.player.jam.crypto.toHexString
import com.playx.player.jam.domain.DirectOfferPayload
import com.playx.player.jam.domain.DrawPoint
import com.playx.player.jam.domain.FileFingerprintPayload
import com.playx.player.jam.domain.FriendSavePayload
import com.playx.player.jam.domain.FriendSaveState
import com.playx.player.jam.domain.HelloPayload
import com.playx.player.jam.domain.JamCborCodec
import com.playx.player.jam.domain.JamChatMessage
import com.playx.player.jam.domain.JamClock
import com.playx.player.jam.domain.JamConnectionKind
import com.playx.player.jam.domain.JamControlMode
import com.playx.player.jam.domain.JamFileMatchResult
import com.playx.player.jam.domain.JamFloatingReaction
import com.playx.player.jam.domain.JamFrame
import com.playx.player.jam.domain.JamFrameType
import com.playx.player.jam.domain.JamInviteCodeInfo
import com.playx.player.jam.domain.JamLinkCodec
import com.playx.player.jam.domain.JamParticipant
import com.playx.player.jam.domain.JamPlaybackPort
import com.playx.player.jam.domain.JamQueuePlaybackMode
import com.playx.player.jam.domain.JamSessionState
import com.playx.player.jam.domain.JamSessionSummary
import com.playx.player.jam.domain.JamTransportPort
import com.playx.player.jam.domain.PendingFriendInvite
import com.playx.player.jam.domain.PresenceHeartbeatPayload
import com.playx.player.jam.domain.ScheduledPartyPayload
import com.playx.player.jam.domain.SealedFriendInvitePayload
import com.playx.player.jam.domain.SharedQueueItem
import com.playx.player.jam.domain.StreamChunkDataPayload
import com.playx.player.jam.domain.StreamChunkReqPayload
import com.playx.player.jam.domain.StreamMetaPayload
import com.playx.player.jam.domain.StreamReadyPayload
import com.playx.player.jam.domain.SubtitleSharePayload
import com.playx.player.jam.domain.UdpOfferPayload
import com.playx.player.jam.friends.FriendEntity
import com.playx.player.jam.friends.FriendInviteValidator
import com.playx.player.jam.friends.FriendRepository
import com.playx.player.jam.friends.JamInviteBus
import com.playx.player.jam.player.FileFingerprintCalculator
import com.playx.player.jam.player.HostStreamChunkStore
import com.playx.player.jam.player.HostStreamDataSourceFactory
import com.playx.player.jam.player.JamEncryptedCacheManager
import com.playx.player.jam.player.JamFileServer
import com.playx.player.jam.player.JamTranscoder
import com.playx.player.jam.player.readHostVideoChunk
import com.playx.player.jam.sync.SessionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

data class JamLinkTarget(
    val streamUri: Uri,
    val canonicalUrl: String,
    val title: String,
    val platformLabel: String,
    val audioUri: Uri? = null,
    val httpHeaders: Map<String, String> = emptyMap(),
    val durationMs: Long = 0L
)

sealed class JamUiPhase {
    data object Idle : JamUiPhase()
    data class TranscodingLighterCopy(
        val movieTitle: String,
        val progressPercent: Int
    ) : JamUiPhase()
    data object CreatingRoom : JamUiPhase()
    data class HostingLobby(
        val nameplate: String,
        val secret: String,
        val formattedCode: String,
        val deepLinkUri: String,
        val remainingSec: Int,
        val wrongCodeNotice: Boolean = false
    ) : JamUiPhase()
    data object Connecting : JamUiPhase()
    data class JoiningPreview(
        val hostName: String,
        val movieTitle: String,
        val durationMs: Long,
        val resolutionLabel: String,
        val fileSizeBytes: Long,
        val posterBytes: ByteArray?,
        val matchedLocalUri: Uri? = null,
        val matchedLocalTitle: String? = null,
        val streamSupported: Boolean = false,
        val streamBlockedReason: String? = null,
        val streamLimitReached: Boolean = false,
        val isOnWifi: Boolean = false,
        val autoStreamOnWifi: Boolean = false,
        val externalUrl: String = "",
        val platformLabel: String = ""
    ) : JamUiPhase()
    data object NeedsVideoSelection : JamUiPhase()
    data class FileCheckReady(
        val matchResult: JamFileMatchResult,
        val selectedUri: Uri,
        val selectedTitle: String,
        val durationMismatchMs: Long
    ) : JamUiPhase()
    data object InSession : JamUiPhase()
    data class Error(
        val kind: JamErrorKind,
        val message: String
    ) : JamUiPhase()
}

enum class JamErrorKind {
    WRONG_CODE,
    EXPIRED_CODE,
    ROOM_FULL,
    PEER_LEFT,
    CONNECTION_LOST,
    FILE_MISMATCH,
    NO_INTERNET,
    CRYPTO_UNAVAILABLE,
    BACKEND_UNCONFIGURED,
    PERMISSION_DENIED
}

/**
 * Coordinates the full GX Jam lifecycle across `PlaybackService`, Supabase signaling,
 * SPAKE2 handshake, WebRTC DataChannel, E2EE Realtime relay fallback, file fingerprinting,
 * chat/reactions, and `SessionEngine`.
 */
class JamSessionCoordinator(
    private val appContext: Context,
    private val signaling: SupabaseSignaling = SupabaseSignaling()
) {
    companion object {
        const val MAX_STREAM_GUESTS = 4
        const val WARM_UP_READ_AHEAD_BYTES = 4L * 1024L * 1024L
        const val MAX_SUBTITLE_BYTES = 2 * 1024 * 1024
        const val AEAD_RELAY_STREAM_BLOCKED_MESSAGE =
            "Your connection to the host is relayed, so streaming isn't available. Play your own copy instead."

        internal fun isDirectTransportAllowed(relayOnly: Boolean): Boolean = !relayOnly

        internal fun canRelayFrameOverAeadRelay(type: JamFrameType): Boolean =
            type != JamFrameType.STREAM_REQ && type != JamFrameType.STREAM_DATA

        internal fun isAeadRelayOnlyPath(
            peerRelayed: Boolean,
            directConnected: Boolean,
            webrtcMediaOpen: Boolean
        ): Boolean = peerRelayed && !directConnected && !webrtcMediaOpen
    }

    val friendRepository: FriendRepository by lazy { FriendRepository(appContext) }
    val cacheManager = JamEncryptedCacheManager(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _phase = MutableStateFlow<JamUiPhase>(JamUiPhase.Idle)
    val phase: StateFlow<JamUiPhase> = _phase.asStateFlow()

    private val _sessionState = MutableStateFlow(JamSessionState())
    val sessionState: StateFlow<JamSessionState> = _sessionState.asStateFlow()

    private val _chatMessages = MutableStateFlow<List<JamChatMessage>>(emptyList())
    val chatMessages: StateFlow<List<JamChatMessage>> = _chatMessages.asStateFlow()

    private val _floatingReactions = MutableStateFlow<List<JamFloatingReaction>>(emptyList())
    val floatingReactions: StateFlow<List<JamFloatingReaction>> = _floatingReactions.asStateFlow()

    private val _sessionSummary = MutableStateFlow<JamSessionSummary?>(null)
    val sessionSummary: StateFlow<JamSessionSummary?> = _sessionSummary.asStateFlow()

    private val _incomingSubtitle = MutableSharedFlow<SubtitleSharePayload>(extraBufferCapacity = 4)
    val incomingSubtitle: SharedFlow<SubtitleSharePayload> = _incomingSubtitle.asSharedFlow()

    private val _incomingStreamSwitch = MutableSharedFlow<Pair<Uri, String>>(extraBufferCapacity = 4)
    val incomingStreamSwitch: SharedFlow<Pair<Uri, String>> = _incomingStreamSwitch.asSharedFlow()

    private val _incomingLinkSwitch = MutableSharedFlow<JamLinkTarget>(extraBufferCapacity = 4)
    val incomingLinkSwitch: SharedFlow<JamLinkTarget> = _incomingLinkSwitch.asSharedFlow()

    private var localUid: String = ""
    private var localDisplayName: String = "You"
    private var localAvatarColor: Int = 0
    private var activeRoom: JamRoomChannel? = null
    private val activeRooms = CopyOnWriteArrayList<JamRoomChannel>()
    private val roomListenJobs = CopyOnWriteArrayList<Job>()
    private var countdownJob: Job? = null
    private var tickJob: Job? = null
    private var servingJob: Job? = null
    private var friendInviteTimeoutJob: Job? = null
    private var presenceJob: Job? = null
    @Volatile
    private var presenceEnabled: Boolean = false
    private var cancelTranscodeHandle: (() -> Unit)? = null
    private val relayTransport = RelayTransport()

    private var activeNameplate: String = ""
    private var activeSecret: String = ""
    private var hostUid: String = ""
    private var isHostRole: Boolean = false
    private var activeRelayOnly: Boolean = false
    private var cachedTurnServers: List<TurnIceServer> = emptyList()

    private val pendingHostPakes = ConcurrentHashMap<String, Pair<String, Spake2Session>>() // peerUid -> (nameplate, secret) -> session
    private val channelSecretsByNameplate = ConcurrentHashMap<String, String>()
    private val lockedNameplates = ConcurrentHashMap.newKeySet<String>()
    private val peerFailureReported = ConcurrentHashMap<String, Boolean>()
    private val expectedNoiseFriendsByNameplate = ConcurrentHashMap<String, CopyOnWriteArrayList<FriendEntity>>()
    private val pendingInvitedFriendsByEdPub = ConcurrentHashMap<String, FriendEntity>()
    private var guestPake: Spake2Session? = null
    private var guestNoiseKk: NoiseKkSession? = null
    @Volatile
    private var guestHandshakeReplySeen: Boolean = false
    private val peerCryptos = ConcurrentHashMap<String, JamSessionCrypto>()
    private val peerTransports = ConcurrentHashMap<String, WebRtcPeerTransport>()
    private val peerChannels = ConcurrentHashMap<String, JamRoomChannel>()
    private var directTransport: DirectStreamTransport? = null
    private val directLabels = ConcurrentHashMap<String, String>()
    private val localFriendSaveRequests = ConcurrentHashMap<String, Boolean>()
    private val peerFriendSaveRequests = ConcurrentHashMap<String, FriendSavePayload>()

    private var localFingerprint: FileFingerprintPayload? = null
    private var remoteHostFingerprint: FileFingerprintPayload? = null
    private var selectedVideoUri: Uri? = null
    private var selectedVideoTitle: String = ""
    private var activeHostStreamEnabled: Boolean = false
    private var activeHostStreamId: String = ""
    private var activeSourcePeerId: String = ""
    private var streamGeneration: Int = 0
    private var localStreamMeta: StreamMetaPayload? = null
    private var remoteHostStreamMeta: StreamMetaPayload? = null
    private var guestStreamStore: HostStreamChunkStore? = null
    private val fileServer = JamFileServer()
    private val streamingGuestIds = ConcurrentHashMap.newKeySet<String>()
    private val readyStreamingGuestIds = ConcurrentHashMap.newKeySet<String>()
    private val proxiedStreamRequesters = ConcurrentHashMap<Long, ConcurrentHashMap.KeySetView<String, Boolean>>()
    private val queueLocalUris = ConcurrentHashMap<String, Uri>()
    private val settingsRepo by lazy { SettingsRepository(appContext) }
    private val linkDownloadManager by lazy { LinkDownloadManager(appContext) }
    private var activeLinkTarget: JamLinkTarget? = null
    private var hostServingLocksActive = false
    private var guestReadySent = false
    private var guestPendingHostName: String = "Host"
    private var cachedLocalMatchUri: Uri? = null
    private var cachedLocalMatchTitle: String? = null
    private var guestMatchJob: Job? = null

    private var playbackPort: JamPlaybackPort? = null
    private var sessionEngine: SessionEngine? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile
    private var networkLostDuringSession: Boolean = false
    private var onSessionEndedCallback: (() -> Unit)? = null
    private var onNotificationUpdate: ((Int?) -> Unit)? = null
    private var onHostServingLocksChanged: ((Boolean) -> Unit)? = null

    private val elapsedClock = object : JamClock {
        override fun elapsedRealtimeMs(): Long = SystemClock.elapsedRealtime()
    }

    fun attachPlaybackHooks(
        port: JamPlaybackPort,
        onNotificationCountChanged: (Int?) -> Unit,
        onSessionEnded: () -> Unit,
        onHostServingLocksChanged: (Boolean) -> Unit = {}
    ) {
        playbackPort = port
        onNotificationUpdate = onNotificationCountChanged
        onSessionEndedCallback = onSessionEnded
        this.onHostServingLocksChanged = onHostServingLocksChanged
    }

    fun buildSessionRequests(): JamPlaybackRequests = JamPlaybackRequests(
        onPlay = { mainHandler.post { sessionEngine?.onLocalPlayRequest() } },
        onPause = { mainHandler.post { sessionEngine?.onLocalPauseRequest() } },
        onSeek = { pos -> mainHandler.post { sessionEngine?.onLocalSeekRequest(pos) } },
        onRate = { rate -> mainHandler.post { sessionEngine?.onLocalRateRequest(rate) } },
        onBuffering = { buf -> mainHandler.post { sessionEngine?.onLocalBufferingChanged(buf) } }
    )

    fun hasInternet(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun hasWifiConnection(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    fun shareExternalSubtitle(fileName: String, rawText: String) {
        if (!_sessionState.value.active) return
        val bytes = rawText.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_SUBTITLE_BYTES) return
        val payload = JamCborCodec.encodePayload(
            SubtitleSharePayload(
                fileName = fileName.take(120),
                content = rawText
            )
        )
        if (isHostRole) {
            for (peerId in peerCryptos.keys) {
                sendEncryptedFrame(
                    peerId,
                    JamFrame(
                        seq = 0L,
                        type = JamFrameType.SUBTITLE_SHARE,
                        sentAt = elapsedClock.elapsedRealtimeMs(),
                        payload = payload
                    )
                )
            }
        } else {
            sendFrameToHost(JamFrameType.SUBTITLE_SHARE, payload)
        }
    }

    fun startHostingWithOptionalLighterCopy(
        displayName: String,
        videoUri: Uri,
        videoTitle: String,
        durationHintMs: Long = 0L,
        relayOnly: Boolean = false,
        hostStreamEnabled: Boolean = true,
        makeLighterCopy: Boolean = false,
        friends: List<FriendEntity> = emptyList()
    ) {
        if (!makeLighterCopy) {
            if (friends.isNotEmpty()) {
                inviteFriends(friends, displayName, videoUri, videoTitle, durationHintMs, relayOnly, hostStreamEnabled)
            } else {
                startHosting(displayName, videoUri, videoTitle, durationHintMs, relayOnly, hostStreamEnabled)
            }
            return
        }
        if (!JamCrypto.isAvailable) {
            _phase.value = JamUiPhase.Error(JamErrorKind.CRYPTO_UNAVAILABLE, "Secure crypto library unavailable on this device.")
            return
        }
        if (!signaling.isConfigured) {
            _phase.value = JamUiPhase.Error(JamErrorKind.BACKEND_UNCONFIGURED, "Supabase signaling is not configured in local.properties.")
            return
        }
        if (!hasInternet()) {
            _phase.value = JamUiPhase.Error(JamErrorKind.NO_INTERNET, "No internet connection. Connect to Wi-Fi or cellular data to start a Jam.")
            return
        }

        endSessionInternal(sendBye = false)
        _phase.value = JamUiPhase.TranscodingLighterCopy(movieTitle = videoTitle, progressPercent = 0)
        cancelTranscodeHandle = JamTranscoder.start720pTranscode(
            context = appContext,
            sourceUri = videoUri,
            onProgress = { pct ->
                mainHandler.post {
                    val cur = _phase.value
                    if (cur is JamUiPhase.TranscodingLighterCopy) {
                        _phase.value = cur.copy(progressPercent = pct)
                    }
                }
            },
            onComplete = { result ->
                mainHandler.post {
                    cancelTranscodeHandle = null
                    result.onSuccess { lightUri ->
                        val title720 = "$videoTitle (720p)"
                        if (friends.isNotEmpty()) {
                            inviteFriends(friends, displayName, lightUri, title720, durationHintMs, relayOnly, hostStreamEnabled)
                        } else {
                            startHosting(displayName, lightUri, title720, durationHintMs, relayOnly, hostStreamEnabled)
                        }
                    }.onFailure { err ->
                        JamTranscoder.cleanupStaleFiles(appContext)
                        _phase.value = JamUiPhase.Error(
                            JamErrorKind.CONNECTION_LOST,
                            "Unable to create lighter 720p copy: ${err.localizedMessage ?: "codec error"}"
                        )
                    }
                }
            }
        )
    }

    fun cancelLighterCopyTranscode() {
        cancelTranscodeHandle?.invoke()
        cancelTranscodeHandle = null
        JamTranscoder.cleanupStaleFiles(appContext)
        _phase.value = JamUiPhase.Idle
    }

    fun startHosting(
        displayName: String,
        videoUri: Uri,
        videoTitle: String,
        durationHintMs: Long = 0L,
        relayOnly: Boolean = false,
        hostStreamEnabled: Boolean = true
    ) {
        if (!JamCrypto.isAvailable) {
            _phase.value = JamUiPhase.Error(JamErrorKind.CRYPTO_UNAVAILABLE, "Secure crypto library unavailable on this device.")
            return
        }
        if (!signaling.isConfigured) {
            _phase.value = JamUiPhase.Error(JamErrorKind.BACKEND_UNCONFIGURED, "Supabase signaling is not configured in local.properties.")
            return
        }
        if (!hasInternet()) {
            _phase.value = JamUiPhase.Error(JamErrorKind.NO_INTERNET, "No internet connection. Connect to Wi-Fi or cellular data to start a Jam.")
            return
        }

        endSessionInternal(sendBye = false)
        isHostRole = true
        activeRelayOnly = relayOnly
        activeHostStreamEnabled = hostStreamEnabled
        localDisplayName = displayName.ifBlank { "Host" }
        localAvatarColor = resolveLocalAvatarColor()
        selectedVideoUri = videoUri
        selectedVideoTitle = videoTitle
        _phase.value = JamUiPhase.CreatingRoom

        scope.launch {
            runCatching {
                val computedFp = FileFingerprintCalculator.compute(appContext, videoUri, durationHintMs)
                localFingerprint = computedFp
                val visualMeta = FileFingerprintCalculator.extractHostVisualMeta(
                    appContext, videoUri, computedFp.durationMs, computedFp.sizeBytes
                )
                val mime = appContext.contentResolver.getType(videoUri)?.ifBlank { "video/mp4" } ?: "video/mp4"
                streamGeneration++
                val streamId = "${computedFp.sha256Hex.take(12).ifBlank { "s-${computedFp.sizeBytes}" }}-g$streamGeneration"
                if (hostStreamEnabled) {
                    activeHostStreamId = streamId
                    localStreamMeta = StreamMetaPayload(
                        streamId = streamId,
                        fileSizeBytes = computedFp.sizeBytes,
                        chunkSizeBytes = HostStreamChunkStore.FAST_STREAM_CHUNK_BYTES,
                        mimeType = mime,
                        durationMs = computedFp.durationMs,
                        titleHint = videoTitle,
                        resolutionLabel = visualMeta.resolutionLabel,
                        bitrateBps = visualMeta.bitrateBps,
                        posterWebpB64 = visualMeta.posterWebpB64
                    )
                } else {
                    localStreamMeta = StreamMetaPayload(
                        streamId = "",
                        fileSizeBytes = computedFp.sizeBytes,
                        chunkSizeBytes = HostStreamChunkStore.FAST_STREAM_CHUNK_BYTES,
                        mimeType = mime,
                        durationMs = computedFp.durationMs,
                        titleHint = videoTitle,
                        resolutionLabel = visualMeta.resolutionLabel,
                        bitrateBps = visualMeta.bitrateBps,
                        posterWebpB64 = visualMeta.posterWebpB64
                    )
                }
                localUid = signaling.ensureSignedIn()
                hostUid = localUid
                activeSourcePeerId = localUid
                localStreamMeta = localStreamMeta?.copy(sourcePeerId = localUid)
                val alloc = signaling.allocateNameplate()
                activeNameplate = alloc.nameplate
                activeSecret = JamCrypto.newCodeSecret()
                channelSecretsByNameplate[activeNameplate] = activeSecret
                val formatted = "${activeNameplate} · ${activeSecret.substring(0, 4)} · ${activeSecret.substring(4, 8)}"
                val deepLink = "gxplayer://jam#$activeNameplate-${activeSecret.substring(0, 4)}-${activeSecret.substring(4, 8)}"

                val turnServers = runCatching { signaling.fetchTurnCredentials().iceServers }.getOrDefault(emptyList())
                cachedTurnServers = turnServers
                val channel = signaling.openRoomChannel(activeNameplate)
                activeRoom = channel
                activeRooms.add(channel)

                setupEngine(isHost = true)
                sessionEngine?.setLocalVideoFingerprint(computedFp)
                val initialControl = if (settingsRepo.settings.value.jamDefaultHostOnly) {
                    JamControlMode.HOST_ONLY
                } else {
                    JamControlMode.EVERYONE
                }
                val inviteInfo = JamInviteCodeInfo(
                    nameplate = activeNameplate,
                    formattedCode = formatted,
                    deepLinkUri = deepLink,
                    remainingSec = alloc.ttlSeconds
                )
                _sessionState.value = JamSessionState(
                    active = true,
                    isHost = true,
                    hostDisplayName = localDisplayName,
                    nameplate = activeNameplate,
                    fullCode = "$activeNameplate-${activeSecret.substring(0, 4)}-${activeSecret.substring(4, 8)}",
                    connectionKind = if (relayOnly) JamConnectionKind.TURN else JamConnectionKind.DIRECT,
                    relayOnly = relayOnly,
                    controlMode = initialControl,
                    fileMatch = JamFileMatchResult.MATCH_EXACT,
                    videoDurationMs = computedFp.durationMs,
                    videoTitle = videoTitle,
                    participants = listOf(
                        JamParticipant(localUid, localDisplayName, localAvatarColor, isHost = true, fileMatched = true)
                    ),
                    activeInvite = inviteInfo,
                    canControlPlayback = true,
                    canChangeVideo = true,
                    activeSourcePeerId = localUid
                )

                listenHostChannel(channel, activeNameplate, turnServers, relayOnly)
                channel.subscribe()

                _phase.value = JamUiPhase.HostingLobby(
                    nameplate = activeNameplate,
                    secret = activeSecret,
                    formattedCode = formatted,
                    deepLinkUri = deepLink,
                    remainingSec = alloc.ttlSeconds
                )
                startCountdown(alloc.ttlSeconds)
                startEngineTicker()
            }.onFailure { err ->
                JamLogger.w("Failed to start host jam", err)
                _phase.value = mapNetworkError(err)
            }
        }
    }

    fun inviteMore() {
        if (!isHostRole || !_sessionState.value.active) return
        if (_sessionState.value.participants.size >= SessionEngine.MAX_PARTICIPANTS) {
            return
        }
        if (!hasInternet()) {
            _phase.value = JamUiPhase.Error(JamErrorKind.NO_INTERNET, "No internet connection to generate a new invite code.")
            return
        }
        scope.launch {
            runCatching {
                val alloc = signaling.allocateNameplate()
                activeNameplate = alloc.nameplate
                activeSecret = JamCrypto.newCodeSecret()
                channelSecretsByNameplate[activeNameplate] = activeSecret
                val formatted = "${activeNameplate} · ${activeSecret.substring(0, 4)} · ${activeSecret.substring(4, 8)}"
                val deepLink = "gxplayer://jam#$activeNameplate-${activeSecret.substring(0, 4)}-${activeSecret.substring(4, 8)}"

                val turnServers = cachedTurnServers.ifEmpty {
                    runCatching { signaling.fetchTurnCredentials().iceServers }.getOrDefault(emptyList())
                }
                cachedTurnServers = turnServers

                val channel = signaling.openRoomChannel(activeNameplate)
                activeRoom = channel
                activeRooms.add(channel)
                listenHostChannel(channel, activeNameplate, turnServers, activeRelayOnly)
                channel.subscribe()

                val inviteInfo = JamInviteCodeInfo(
                    nameplate = activeNameplate,
                    formattedCode = formatted,
                    deepLinkUri = deepLink,
                    remainingSec = alloc.ttlSeconds
                )
                _sessionState.value = _sessionState.value.copy(
                    nameplate = activeNameplate,
                    fullCode = "$activeNameplate-${activeSecret.substring(0, 4)}-${activeSecret.substring(4, 8)}",
                    activeInvite = inviteInfo
                )
                if (_phase.value is JamUiPhase.HostingLobby) {
                    _phase.value = JamUiPhase.HostingLobby(
                        nameplate = activeNameplate,
                        secret = activeSecret,
                        formattedCode = formatted,
                        deepLinkUri = deepLink,
                        remainingSec = alloc.ttlSeconds
                    )
                }
                startCountdown(alloc.ttlSeconds)
            }.onFailure { err ->
                JamLogger.w("Failed to allocate invite-more nameplate", err)
            }
        }
    }

    fun joinByCode(rawCode: String, displayName: String, relayOnly: Boolean = false) {
        if (!JamCrypto.isAvailable) {
            _phase.value = JamUiPhase.Error(JamErrorKind.CRYPTO_UNAVAILABLE, "Secure crypto library unavailable on this device.")
            return
        }
        if (!signaling.isConfigured) {
            _phase.value = JamUiPhase.Error(JamErrorKind.BACKEND_UNCONFIGURED, "Supabase signaling is not configured in local.properties.")
            return
        }
        if (!hasInternet()) {
            _phase.value = JamUiPhase.Error(JamErrorKind.NO_INTERNET, "No internet connection.")
            return
        }

        val parsed = runCatching { JamCrypto.parseCode(rawCode) }.getOrNull()
        if (parsed == null) {
            _phase.value = JamUiPhase.Error(JamErrorKind.WRONG_CODE, "Invalid code format. Check the 12-character Jam code.")
            return
        }

        endSessionInternal(sendBye = false)
        isHostRole = false
        activeRelayOnly = relayOnly
        localDisplayName = displayName.ifBlank { "Guest" }
        localAvatarColor = resolveLocalAvatarColor()
        activeNameplate = parsed.nameplate
        activeSecret = parsed.secret
        _phase.value = JamUiPhase.Connecting

        scope.launch {
            runCatching {
                localUid = signaling.ensureSignedIn()
                val joined = signaling.joinNameplate(activeNameplate)
                hostUid = joined.hostUid
                val turnServers = runCatching { signaling.fetchTurnCredentials().iceServers }.getOrDefault(emptyList())
                cachedTurnServers = turnServers

                val pake = JamCrypto.startSpake2(activeNameplate, activeSecret, JamRole.GUEST)
                guestPake = pake
                guestHandshakeReplySeen = false

                val channel = signaling.openRoomChannel(activeNameplate)
                activeRoom = channel
                activeRooms.add(channel)
                setupEngine(isHost = false)
                _sessionState.value = JamSessionState(
                    active = true,
                    isHost = false,
                    nameplate = activeNameplate,
                    fullCode = parsed.canonical,
                    connectionKind = if (relayOnly) JamConnectionKind.TURN else JamConnectionKind.DIRECT,
                    connectionLabel = if (relayOnly) "TURN Relay Only (Connecting…)" else "Connecting P2P…",
                    relayOnly = relayOnly
                )

                listenGuestChannel(channel, pake, turnServers, relayOnly)
                channel.subscribe()

                for (attempt in 0 until 4) {
                    if (activeRoom !== channel || _phase.value != JamUiPhase.Connecting || guestHandshakeReplySeen) break
                    val activePake = if (attempt == 0) {
                        pake
                    } else {
                        JamCrypto.startSpake2(activeNameplate, activeSecret, JamRole.GUEST).also { guestPake = it }
                    }
                    channel.send(
                        SignalingPacket(
                            kind = "PAKE_HELLO",
                            fromUid = localUid,
                            toUid = hostUid,
                            dataB64 = activePake.outboundMessage().toB64()
                        )
                    )
                    delay(1_800L)
                }
                if (!guestHandshakeReplySeen && activeRoom === channel && _phase.value == JamUiPhase.Connecting) {
                    endSessionInternal(sendBye = false)
                    _phase.value = JamUiPhase.Error(
                        JamErrorKind.CONNECTION_LOST,
                        "Host didn't respond in time. Check the room code and network."
                    )
                }
            }.onFailure { err ->
                JamLogger.w("Failed to join jam", err)
                _phase.value = mapNetworkError(err)
            }
        }
    }

    fun selectGuestVideoAndVerify(uri: Uri, title: String, durationHintMs: Long = 0L) {
        scope.launch {
            val localFp = FileFingerprintCalculator.compute(appContext, uri, durationHintMs)
            localFingerprint = localFp
            sessionEngine?.setLocalVideoFingerprint(localFp)
            selectedVideoUri = uri
            selectedVideoTitle = title

            val hostFp = remoteHostFingerprint
            val result = if (hostFp != null) {
                FileFingerprintCalculator.compare(localFp, hostFp)
            } else {
                JamFileMatchResult.MATCH_EXACT
            }
            val diff = if (hostFp != null) kotlin.math.abs(localFp.durationMs - hostFp.durationMs) else 0L
            _sessionState.value = _sessionState.value.copy(fileMatch = result)
            _phase.value = JamUiPhase.FileCheckReady(
                matchResult = result,
                selectedUri = uri,
                selectedTitle = title,
                durationMismatchMs = diff
            )
            sendFrameToHost(JamFrameType.FILE_FP, JamCborCodec.encodePayload(localFp))
        }
    }

    fun enterPlayerInSession(): Pair<Uri, String>? {
        val uri = selectedVideoUri ?: return null
        _phase.value = JamUiPhase.InSession
        onNotificationUpdate?.invoke(_sessionState.value.participants.size.coerceAtLeast(1))
        return uri to selectedVideoTitle
    }

    fun enterPlayerLinkTarget(): JamLinkTarget? {
        val target = activeLinkTarget ?: return null
        if (selectedVideoUri != target.streamUri) return null
        _phase.value = JamUiPhase.InSession
        onNotificationUpdate?.invoke(_sessionState.value.participants.size.coerceAtLeast(1))
        return target
    }

    private suspend fun resolveLinkForJam(rawUrl: String): JamLinkTarget {
        val clean = PlaylistLinkDetector.normalizeInputUrl(rawUrl) ?: rawUrl.trim()
        require(clean.startsWith("http://") || clean.startsWith("https://")) {
            "Enter a valid http:// or https:// video link"
        }
        val platformLabel = PlaylistLinkDetector.classifyUrl(clean).label
        val userAgent = settingsRepo.settings.value.httpUserAgent.ifBlank { "GXPlayer (Android)" }
        val inspected = linkDownloadManager.inspectUrl(clean, userAgent).getOrNull()
        if (inspected != null) {
            val picked = inspected.videoQualities
                .filter { (it.height ?: 0) <= (DownloadQuality.P1080.maxHeight ?: 1080) }
                .maxByOrNull { it.height ?: 0 }
                ?: inspected.videoQualities.firstOrNull()
            val resolvedUrl = picked?.streamUrl
                ?: inspected.directMediaUrl
                ?: clean
            val audioUrl = picked?.audioStreamUrl ?: inspected.previewAudioUrl
            val headers = picked?.httpHeaders?.takeIf { it.isNotEmpty() } ?: inspected.httpHeaders
            val durMs = ((inspected.durationSec ?: 0.0) * 1000.0).toLong().coerceAtLeast(0L)
            return JamLinkTarget(
                streamUri = Uri.parse(resolvedUrl),
                canonicalUrl = inspected.sourceUrl.ifBlank { clean },
                title = inspected.title.ifBlank { "$platformLabel Video" },
                platformLabel = inspected.platform.label.ifBlank { platformLabel },
                audioUri = audioUrl?.takeIf { it.isNotBlank() }?.let(Uri::parse),
                httpHeaders = headers,
                durationMs = durMs
            )
        }
        return JamLinkTarget(
            streamUri = Uri.parse(clean),
            canonicalUrl = clean,
            title = clean.substringAfterLast('/').substringBefore('?').ifBlank { "$platformLabel Video" },
            platformLabel = platformLabel,
            durationMs = 0L
        )
    }

    fun startHostingLink(
        displayName: String,
        rawUrl: String,
        relayOnly: Boolean = false
    ) {
        if (!JamCrypto.isAvailable) {
            _phase.value = JamUiPhase.Error(JamErrorKind.CRYPTO_UNAVAILABLE, "Secure crypto library unavailable on this device.")
            return
        }
        if (!signaling.isConfigured) {
            _phase.value = JamUiPhase.Error(JamErrorKind.BACKEND_UNCONFIGURED, "Supabase signaling is not configured in local.properties.")
            return
        }
        if (!hasInternet()) {
            _phase.value = JamUiPhase.Error(JamErrorKind.NO_INTERNET, "No internet connection.")
            return
        }

        endSessionInternal(sendBye = false)
        isHostRole = true
        activeRelayOnly = relayOnly
        activeHostStreamEnabled = false
        localDisplayName = displayName.ifBlank { "Host" }
        localAvatarColor = resolveLocalAvatarColor()
        _phase.value = JamUiPhase.CreatingRoom
        _sessionState.value = _sessionState.value.copy(isResolvingLink = true)

        scope.launch {
            runCatching {
                val target = resolveLinkForJam(rawUrl)
                activeLinkTarget = target
                selectedVideoUri = target.streamUri
                selectedVideoTitle = target.title
                val computedFp = JamLinkCodec.linkFingerprint(target.canonicalUrl, target.durationMs)
                localFingerprint = computedFp
                streamGeneration++
                localUid = signaling.ensureSignedIn()
                hostUid = localUid
                activeSourcePeerId = localUid
                localStreamMeta = StreamMetaPayload(
                    streamId = "",
                    fileSizeBytes = 0L,
                    chunkSizeBytes = HostStreamChunkStore.FAST_STREAM_CHUNK_BYTES,
                    mimeType = "video/mp4",
                    durationMs = target.durationMs,
                    titleHint = target.title,
                    resolutionLabel = target.platformLabel,
                    sourcePeerId = localUid,
                    externalUrl = target.canonicalUrl,
                    platformLabel = target.platformLabel
                )
                val alloc = signaling.allocateNameplate()
                activeNameplate = alloc.nameplate
                activeSecret = JamCrypto.newCodeSecret()
                channelSecretsByNameplate[activeNameplate] = activeSecret
                val formatted = "${activeNameplate} · ${activeSecret.substring(0, 4)} · ${activeSecret.substring(4, 8)}"
                val deepLink = "gxplayer://jam#$activeNameplate-${activeSecret.substring(0, 4)}-${activeSecret.substring(4, 8)}"
                val turnServers = runCatching { signaling.fetchTurnCredentials().iceServers }.getOrDefault(emptyList())
                cachedTurnServers = turnServers
                val channel = signaling.openRoomChannel(activeNameplate)
                activeRoom = channel
                activeRooms.add(channel)

                setupEngine(isHost = true)
                sessionEngine?.setLocalVideoFingerprint(computedFp)
                val initialControl = if (settingsRepo.settings.value.jamDefaultHostOnly) {
                    JamControlMode.HOST_ONLY
                } else {
                    JamControlMode.EVERYONE
                }
                val inviteInfo = JamInviteCodeInfo(
                    nameplate = activeNameplate,
                    formattedCode = formatted,
                    deepLinkUri = deepLink,
                    remainingSec = alloc.ttlSeconds
                )
                _sessionState.value = JamSessionState(
                    active = true,
                    isHost = true,
                    hostDisplayName = localDisplayName,
                    nameplate = activeNameplate,
                    fullCode = "$activeNameplate-${activeSecret.substring(0, 4)}-${activeSecret.substring(4, 8)}",
                    connectionKind = if (relayOnly) JamConnectionKind.TURN else JamConnectionKind.DIRECT,
                    relayOnly = relayOnly,
                    controlMode = initialControl,
                    fileMatch = JamFileMatchResult.MATCH_EXACT,
                    videoDurationMs = target.durationMs,
                    videoTitle = target.title,
                    participants = listOf(
                        JamParticipant(localUid, localDisplayName, localAvatarColor, isHost = true, fileMatched = true)
                    ),
                    activeInvite = inviteInfo,
                    canControlPlayback = true,
                    canChangeVideo = true,
                    activeSourcePeerId = localUid,
                    activeLinkUrl = target.canonicalUrl,
                    activeLinkPlatform = target.platformLabel,
                    isResolvingLink = false
                )

                listenHostChannel(channel, activeNameplate, turnServers, relayOnly)
                channel.subscribe()

                _phase.value = JamUiPhase.HostingLobby(
                    nameplate = activeNameplate,
                    secret = activeSecret,
                    formattedCode = formatted,
                    deepLinkUri = deepLink,
                    remainingSec = alloc.ttlSeconds
                )
                refreshConnectionStatus()
                onNotificationUpdate?.invoke(1)
                startCountdown(alloc.ttlSeconds)
            }.onFailure { err ->
                _sessionState.value = _sessionState.value.copy(isResolvingLink = false)
                _phase.value = JamUiPhase.Error(JamErrorKind.CONNECTION_LOST, err.message ?: "Unable to stream link in Jam.")
            }
        }
    }

    suspend fun resolveGuestLinkAndEnterSession(): JamLinkTarget? {
        val meta = remoteHostStreamMeta ?: return null
        val rawUrl = meta.externalUrl.takeIf { it.isNotBlank() } ?: return null
        _sessionState.value = _sessionState.value.copy(isResolvingLink = true)
        return runCatching {
            val target = resolveLinkForJam(rawUrl)
            activeLinkTarget = target
            selectedVideoUri = target.streamUri
            selectedVideoTitle = target.title
            val fp = JamLinkCodec.linkFingerprint(target.canonicalUrl, target.durationMs)
            localFingerprint = fp
            sessionEngine?.setLocalVideoFingerprint(fp)
            sendFrameToHost(JamFrameType.FILE_FP, JamCborCodec.encodePayload(fp))
            guestReadySent = true
            sendFrameToHost(
                JamFrameType.STREAM_READY,
                JamCborCodec.encodePayload(
                    StreamReadyPayload(
                        streamId = meta.streamId,
                        bufferedBytes = 0L,
                        bufferedMs = 0L,
                        ready = true
                    )
                )
            )
            _sessionState.value = _sessionState.value.copy(
                fileMatch = JamFileMatchResult.MATCH_EXACT,
                modeBStreamActive = false,
                streamBlockedReason = null,
                videoTitle = target.title,
                videoDurationMs = target.durationMs.takeIf { it > 0L } ?: meta.durationMs,
                activeLinkUrl = target.canonicalUrl,
                activeLinkPlatform = target.platformLabel,
                isResolvingLink = false,
                readinessLabel = ""
            )
            _phase.value = JamUiPhase.InSession
            onNotificationUpdate?.invoke(_sessionState.value.participants.size.coerceAtLeast(1))
            target
        }.onFailure { err ->
            _sessionState.value = _sessionState.value.copy(isResolvingLink = false)
            _phase.value = JamUiPhase.Error(JamErrorKind.CONNECTION_LOST, err.message ?: "Couldn't open shared link.")
        }.getOrNull()
    }

    fun changeLinkVideo(rawUrl: String) {
        if (!_sessionState.value.active) return
        val engine = sessionEngine ?: return
        if (!engine.isLocalAuthorizedForVideoChange()) return
        _sessionState.value = _sessionState.value.copy(isResolvingLink = true)
        scope.launch {
            runCatching {
                val target = resolveLinkForJam(rawUrl)
                activeLinkTarget = target
                selectedVideoUri = target.streamUri
                selectedVideoTitle = target.title
                val computedFp = JamLinkCodec.linkFingerprint(target.canonicalUrl, target.durationMs)
                localFingerprint = computedFp
                engine.setLocalVideoFingerprint(computedFp)
                val meta = StreamMetaPayload(
                    streamId = "",
                    fileSizeBytes = 0L,
                    chunkSizeBytes = HostStreamChunkStore.FAST_STREAM_CHUNK_BYTES,
                    mimeType = "video/mp4",
                    durationMs = target.durationMs,
                    titleHint = target.title,
                    resolutionLabel = target.platformLabel,
                    sourcePeerId = localUid,
                    externalUrl = target.canonicalUrl,
                    platformLabel = target.platformLabel
                )
                localStreamMeta = meta
                activeHostStreamEnabled = false
                activeHostStreamId = ""
                activeSourcePeerId = localUid
                remoteHostStreamMeta = null
                guestStreamStore?.close()
                guestStreamStore = null
                guestReadySent = false
                streamingGuestIds.clear()
                readyStreamingGuestIds.clear()
                proxiedStreamRequesters.clear()
                fileServer.clear()

                val fpBytes = JamCborCodec.encodePayload(computedFp)
                val metaBytes = JamCborCodec.encodePayload(meta)
                if (isHostRole) {
                    engine.resetForMediaSwitch(localUid)
                    for (pid in peerCryptos.keys) {
                        sendEncryptedFrame(pid, JamFrame(seq = 0L, type = JamFrameType.FILE_FP, sentAt = elapsedClock.elapsedRealtimeMs(), payload = fpBytes))
                        sendEncryptedFrame(pid, JamFrame(seq = 0L, type = JamFrameType.STREAM_META, sentAt = elapsedClock.elapsedRealtimeMs(), payload = metaBytes))
                    }
                } else {
                    sendFrameToHost(JamFrameType.FILE_FP, fpBytes)
                    sendFrameToHost(JamFrameType.REQ_CHANGE_VIDEO, metaBytes)
                }

                _sessionState.value = _sessionState.value.copy(
                    fileMatch = JamFileMatchResult.MATCH_EXACT,
                    modeBStreamActive = false,
                    streamProgressBytes = 0L,
                    videoDurationMs = target.durationMs,
                    videoTitle = target.title,
                    activeSourcePeerId = localUid,
                    activeLinkUrl = target.canonicalUrl,
                    activeLinkPlatform = target.platformLabel,
                    isResolvingLink = false,
                    readinessLabel = "Switched to ${target.platformLabel}: ${target.title}"
                )
                if (_phase.value is JamUiPhase.InSession) {
                    _incomingLinkSwitch.tryEmit(target)
                }
            }.onFailure { err ->
                _sessionState.value = _sessionState.value.copy(
                    isResolvingLink = false,
                    readinessLabel = err.message ?: "Link resolution failed"
                )
            }
        }
    }

    fun requestManualFilePicker() {
        _phase.value = JamUiPhase.NeedsVideoSelection
    }

    fun selectMatchedLocalCopyAndWatch(): Pair<Uri, String>? {
        val uri = cachedLocalMatchUri ?: return null
        val title = cachedLocalMatchTitle ?: remoteHostStreamMeta?.titleHint ?: "Local Copy"
        selectedVideoUri = uri
        selectedVideoTitle = title
        scope.launch {
            val localFp = localFingerprint ?: FileFingerprintCalculator.compute(appContext, uri, remoteHostFingerprint?.durationMs ?: 0L)
            localFingerprint = localFp
            sessionEngine?.setLocalVideoFingerprint(localFp)
            sendFrameToHost(JamFrameType.FILE_FP, JamCborCodec.encodePayload(localFp))
            sendFrameToHost(
                JamFrameType.STREAM_READY,
                JamCborCodec.encodePayload(
                    StreamReadyPayload(
                        streamId = remoteHostStreamMeta?.streamId.orEmpty(),
                        bufferedBytes = 0L,
                        bufferedMs = 0L,
                        ready = true
                    )
                )
            )
        }
        _sessionState.value = _sessionState.value.copy(
            fileMatch = JamFileMatchResult.MATCH_EXACT,
            modeBStreamActive = false,
            streamBlockedReason = null,
            readinessLabel = ""
        )
        return enterPlayerInSession()
    }

    private fun isHostPathAeadRelayOnly(targetPeer: String): Boolean =
        targetPeer.isNotBlank() && isAeadRelayOnlyPath(
            peerRelayed = relayTransport.isPeerRelayed(targetPeer),
            directConnected = directTransport?.isDirectConnected(targetPeer) == true,
            webrtcMediaOpen = peerTransports[targetPeer]?.isMediaChannelOpen() == true
        )

    private fun refreshConnectionStatus() {
        val kind = relayTransport.overallConnectionKind(activeRelayOnly)
        val dt = directTransport
        val activeDirectLabel = peerCryptos.keys.firstNotNullOfOrNull { pid ->
            dt?.connectionLabel(pid) ?: directLabels[pid]
        }
        val label = when {
            activeDirectLabel != null && dt != null && peerCryptos.keys.any { dt.isDirectConnected(it) } ->
                "$activeDirectLabel (XChaCha20-Poly1305)"
            kind == JamConnectionKind.DIRECT && peerTransports.isNotEmpty() ->
                "Direct Peer-to-Peer (XChaCha20-Poly1305 + WebRTC DTLS)"
            kind == JamConnectionKind.TURN && activeRelayOnly ->
                "Hide My IP · TURN Relay Only (XChaCha20-Poly1305)"
            kind == JamConnectionKind.TURN ->
                "TURN Relay (E2EE XChaCha20-Poly1305)"
            kind == JamConnectionKind.RELAY ->
                "Encrypted Cloud Relay (XChaCha20-Poly1305)"
            else -> _sessionState.value.connectionLabel
        }
        val hostRelayedOnly = !isHostRole && isHostPathAeadRelayOnly(hostUid)
        if (hostRelayedOnly && _sessionState.value.modeBStreamActive) {
            guestStreamStore?.close()
            guestStreamStore = null
        }
        val nextBlockedReason = if (hostRelayedOnly && _sessionState.value.activeLinkUrl.isBlank()) AEAD_RELAY_STREAM_BLOCKED_MESSAGE else null
        _sessionState.value = _sessionState.value.copy(
            connectionKind = kind,
            connectionLabel = label,
            modeBStreamActive = if (hostRelayedOnly) false else _sessionState.value.modeBStreamActive,
            streamBlockedReason = nextBlockedReason
        )
        sessionEngine?.setTransportPath(kind, activeRelayOnly)
        val curPhase = _phase.value
        if (curPhase is JamUiPhase.JoiningPreview) {
            val hasStreamMeta = remoteHostStreamMeta?.streamId?.isNotBlank() == true
            val canStreamNow = hasStreamMeta && !hostRelayedOnly
            if (curPhase.streamSupported != canStreamNow || curPhase.streamBlockedReason != nextBlockedReason) {
                _phase.value = curPhase.copy(
                    streamSupported = canStreamNow,
                    streamBlockedReason = if (hasStreamMeta) nextBlockedReason else null
                )
            }
        } else if (hostRelayedOnly && curPhase is JamUiPhase.InSession && selectedVideoUri?.scheme == "gxstream") {
            selectedVideoUri = null
            _phase.value = JamUiPhase.NeedsVideoSelection
        }
    }

    private fun ensureDirectTransport(): DirectStreamTransport? {
        if (!isDirectTransportAllowed(activeRelayOnly) || localUid.isBlank()) return null
        directTransport?.let { return it }
        val dt = DirectStreamTransport(
            scope = scope,
            localUid = localUid,
            relayOnly = activeRelayOnly,
            onSendControlFrame = { pid, frame -> sendEncryptedFrame(pid, frame) },
            onPeerFrameReceived = { pid, cborBytes ->
                val frame = runCatching { JamCborCodec.decodeFrame(cborBytes) }.getOrNull() ?: return@DirectStreamTransport
                if (frame.type == JamFrameType.STREAM_REQ || frame.type == JamFrameType.STREAM_DATA) {
                    handleDecryptedMedia(pid, cborBytes)
                } else {
                    mainHandler.post { handleDecryptedControl(pid, cborBytes) }
                }
            },
            onDirectConnected = { pid, kind, label ->
                directLabels[pid] = label
                relayTransport.markPeerTransportConnected(pid, kind)
                mainHandler.post {
                    refreshConnectionStatus()
                    val curPhase = _phase.value
                    if (curPhase is JamUiPhase.JoiningPreview && pid == hostUid) {
                        val hasMeta = remoteHostStreamMeta?.streamId?.isNotBlank() == true
                        _phase.value = curPhase.copy(streamSupported = hasMeta, streamBlockedReason = null)
                    }
                    val store = guestStreamStore
                    if (!isHostRole && store != null && _sessionState.value.modeBStreamActive && store.bufferedByteCount() == 0L) {
                        kickOffWarmUpStreamRequests(store)
                    }
                }
            },
            onDirectDisconnected = { pid ->
                directLabels.remove(pid)
                val hasWebRtc = peerTransports[pid] != null && !relayTransport.isPeerRelayed(pid)
                if (!hasWebRtc && activeRoom != null && peerCryptos.containsKey(pid)) {
                    relayTransport.forceRelayFallback(pid)
                }
                mainHandler.post { refreshConnectionStatus() }
            }
        )
        dt.startIfNeeded()
        directTransport = dt
        return dt
    }

    fun startModeBStream(): Pair<Uri, String>? {
        val meta = remoteHostStreamMeta ?: return null
        val targetPeer = if (isHostRole && activeSourcePeerId.isNotBlank() && activeSourcePeerId != localUid) {
            activeSourcePeerId
        } else {
            hostUid
        }
        if (isHostPathAeadRelayOnly(targetPeer)) {
            guestStreamStore?.close()
            guestStreamStore = null
            _sessionState.value = _sessionState.value.copy(
                modeBStreamActive = false,
                streamBlockedReason = AEAD_RELAY_STREAM_BLOCKED_MESSAGE
            )
            val curPhase = _phase.value
            if (curPhase is JamUiPhase.JoiningPreview) {
                _phase.value = curPhase.copy(
                    streamSupported = false,
                    streamBlockedReason = AEAD_RELAY_STREAM_BLOCKED_MESSAGE
                )
            }
            return null
        }
        val target = prepareStreamReceiverStore(meta) ?: return null
        return enterPlayerInSession() ?: target
    }

    private fun prepareStreamReceiverStore(meta: StreamMetaPayload): Pair<Uri, String>? {
        if (meta.streamId.isBlank()) return null
        guestReadySent = false
        guestStreamStore?.close()
        val store = HostStreamChunkStore(
            streamId = meta.streamId,
            fileSizeBytes = meta.fileSizeBytes,
            chunkSizeBytes = meta.chunkSizeBytes.coerceIn(1024, HostStreamChunkStore.MAX_CHUNK_BYTES)
        )
        guestStreamStore = store
        val streamUri = Uri.parse("gxstream://${meta.streamId}")
        val title = meta.titleHint.ifBlank { "Host Stream" }
        selectedVideoUri = streamUri
        selectedVideoTitle = title
        val srcPeer = meta.sourcePeerId.ifBlank { hostUid }
        activeSourcePeerId = srcPeer
        _sessionState.value = _sessionState.value.copy(
            fileMatch = JamFileMatchResult.MATCH_EXACT,
            streamProgressBytes = 0L,
            modeBStreamActive = true,
            activeSourcePeerId = srcPeer,
            readinessLabel = "Buffering stream…"
        )
        kickOffWarmUpStreamRequests(store)
        return streamUri to title
    }

    private fun kickOffWarmUpStreamRequests(store: HostStreamChunkStore) {
        val chunkSize = store.chunkSizeBytes.toLong().coerceAtLeast(1L)
        val warmEnd = WARM_UP_READ_AHEAD_BYTES.coerceAtMost(store.fileSizeBytes)
        val targetPeer = if (isHostRole && activeSourcePeerId.isNotBlank() && activeSourcePeerId != localUid) {
            activeSourcePeerId
        } else {
            hostUid
        }
        val offsetsToWarm = ArrayList<Long>()
        var offset = 0L
        while (offset < warmEnd && offset < store.fileSizeBytes) {
            offsetsToWarm.add(offset)
            offset += chunkSize
        }
        // Also pre-warm the final 2 chunks so MP4 (`moov`-at-end) and MKV (`Cues`) containers open
        // without an extra EOF seek roundtrip.
        if (store.fileSizeBytes > warmEnd) {
            val totalChunks = (store.fileSizeBytes + chunkSize - 1L) / chunkSize
            val tailStart = (totalChunks - 2L).coerceAtLeast(warmEnd / chunkSize)
            for (idx in tailStart until totalChunks) {
                val tailOffset = idx * chunkSize
                if (tailOffset >= warmEnd && tailOffset < store.fileSizeBytes) {
                    offsetsToWarm.add(tailOffset)
                }
            }
        }
        scope.launch(Dispatchers.IO) {
            for (reqOffset in offsetsToWarm) {
                if (guestStreamStore !== store) break
                val req = StreamChunkReqPayload(
                    streamId = store.streamId,
                    offsetBytes = reqOffset,
                    lengthBytes = store.chunkSizeBytes
                )
                sendMediaFrame(
                    targetPeer,
                    JamFrame(
                        seq = 0L,
                        type = JamFrameType.STREAM_REQ,
                        sentAt = elapsedClock.elapsedRealtimeMs(),
                        payload = JamCborCodec.encodePayload(req)
                    )
                )
            }
        }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun createModeBDataSourceFactory(): DataSource.Factory? {
        val store = guestStreamStore ?: return null
        val reqCh = Channel<Pair<Long, Int>>(256)
        store.setOnCloseListener { reqCh.close() }
        scope.launch(Dispatchers.IO) {
            for ((offsetBytes, lengthBytes) in reqCh) {
                if (guestStreamStore !== store) break
                val targetPeer = if (isHostRole && activeSourcePeerId.isNotBlank() && activeSourcePeerId != localUid) {
                    activeSourcePeerId
                } else {
                    hostUid
                }
                sendMediaFrame(
                    targetPeer,
                    JamFrame(
                        seq = 0L,
                        type = JamFrameType.STREAM_REQ,
                        sentAt = elapsedClock.elapsedRealtimeMs(),
                        payload = JamCborCodec.encodePayload(
                            StreamChunkReqPayload(
                                streamId = store.streamId,
                                offsetBytes = offsetBytes,
                                lengthBytes = lengthBytes
                            )
                        )
                    )
                )
            }
        }
        val upstream = HostStreamDataSourceFactory(store) { offsetBytes, lengthBytes ->
            reqCh.trySend(offsetBytes to lengthBytes)
        }
        return cacheManager.wrapWithEncryptedCache(upstream)
    }

    fun setControlMode(mode: JamControlMode) {
        sessionEngine?.setControlMode(mode)
    }

    fun setPeerControl(peerId: String, allowed: Boolean) {
        sessionEngine?.setPeerControl(peerId, allowed)
    }

    fun setAllowViewerVideoChange(allowed: Boolean) {
        sessionEngine?.setAllowViewerVideoChange(allowed)
    }

    fun kickPeer(peerId: String) {
        if (!isHostRole || !_sessionState.value.active || peerId == localUid) return
        sendEncryptedFrame(
            peerId,
            JamFrame(seq = 0L, type = JamFrameType.BYE, sentAt = elapsedClock.elapsedRealtimeMs())
        )
        removePeerResources(peerId)
    }

    fun setPauseOnBuffer(enabled: Boolean) {
        sessionEngine?.setPauseOnBuffer(enabled)
    }

    fun clearSharedSubtitleOffer() {
        if (_sessionState.value.sharedSubtitleOffer != null) {
            _sessionState.value = _sessionState.value.copy(sharedSubtitleOffer = null)
        }
    }

    fun forceResync() {
        sessionEngine?.forceResync()
    }

    fun respondReadyCheck(ready: Boolean) {
        sessionEngine?.respondReadyCheck(ready)
    }

    fun forceReadyCheckStart() {
        sessionEngine?.forceReadyCheckStart()
    }

    fun sendDrawStroke(strokeId: String, colorIdx: Int, points: List<DrawPoint>) {
        sessionEngine?.sendDrawStroke(strokeId, colorIdx, points)
    }

    fun clearDrawStrokes() {
        sessionEngine?.clearDrawStrokes()
    }

    fun setVoiceTalking(speaking: Boolean) {
        sessionEngine?.setVoiceSpeaking(speaking)
        for (t in peerTransports.values) {
            t.setVoiceTransmitting(speaking)
        }
    }

    fun setVoiceOpenMic(openMic: Boolean) {
        sessionEngine?.setVoiceOpenMic(openMic)
        val speaking = _sessionState.value.localVoiceSpeaking
        for (t in peerTransports.values) {
            t.setVoiceTransmitting(speaking)
        }
    }

    fun setPeerVoiceMuted(peerId: String, muted: Boolean) {
        sessionEngine?.setPeerVoiceMuted(peerId, muted)
        peerTransports[peerId]?.setRemoteVoiceMuted(muted)
    }

    fun syncHostFromPlayer(positionMs: Long, playing: Boolean, rate: Float) {
        sessionEngine?.initializeHostFromCurrentPlayback(positionMs, playing, rate)
    }

    fun changeVirtualVideo(videoTitle: String, durationHintMs: Long = 0L) {
        if (!_sessionState.value.active || !isHostRole) return
        val engine = sessionEngine ?: return
        selectedVideoUri = null
        selectedVideoTitle = videoTitle
        localStreamMeta = null
        activeHostStreamEnabled = false
        activeHostStreamId = ""
        activeSourcePeerId = localUid
        remoteHostStreamMeta = null
        activeLinkTarget = null
        guestStreamStore?.close()
        guestStreamStore = null
        guestReadySent = false
        streamingGuestIds.clear()
        readyStreamingGuestIds.clear()
        proxiedStreamRequesters.clear()
        fileServer.clear()

        val fp = FileFingerprintPayload(
            sha256Hex = "virtual-$videoTitle-$durationHintMs",
            sizeBytes = 0L,
            durationMs = durationHintMs.coerceAtLeast(0L)
        )
        localFingerprint = fp
        val meta = StreamMetaPayload(
            streamId = "",
            fileSizeBytes = 0L,
            chunkSizeBytes = HostStreamChunkStore.FAST_STREAM_CHUNK_BYTES,
            mimeType = "video/mp4",
            durationMs = durationHintMs.coerceAtLeast(0L),
            titleHint = videoTitle,
            sourcePeerId = localUid
        )
        engine.resetForMediaSwitch(localUid)
        val fpBytes = JamCborCodec.encodePayload(fp)
        val metaBytes = JamCborCodec.encodePayload(meta)
        for (pid in peerCryptos.keys) {
            sendEncryptedFrame(pid, JamFrame(seq = 0L, type = JamFrameType.FILE_FP, sentAt = elapsedClock.elapsedRealtimeMs(), payload = fpBytes))
            sendEncryptedFrame(pid, JamFrame(seq = 0L, type = JamFrameType.STREAM_META, sentAt = elapsedClock.elapsedRealtimeMs(), payload = metaBytes))
        }
        _sessionState.value = _sessionState.value.copy(
            videoTitle = videoTitle,
            videoDurationMs = durationHintMs.coerceAtLeast(0L),
            modeBStreamActive = false,
            streamProgressBytes = 0L,
            activeSourcePeerId = localUid,
            readinessLabel = "Switched video: $videoTitle"
        )
    }

    fun changeVideo(
        videoUri: Uri,
        videoTitle: String,
        durationHintMs: Long = 0L,
        streamToGuests: Boolean = true
    ) {
        if (!_sessionState.value.active) return
        val engine = sessionEngine ?: return
        if (!engine.isLocalAuthorizedForVideoChange()) return

        scope.launch {
            runCatching {
                val computedFp = FileFingerprintCalculator.compute(appContext, videoUri, durationHintMs)
                localFingerprint = computedFp
                engine.setLocalVideoFingerprint(computedFp)
                val visualMeta = FileFingerprintCalculator.extractHostVisualMeta(
                    appContext, videoUri, computedFp.durationMs, computedFp.sizeBytes
                )
                val mime = appContext.contentResolver.getType(videoUri)?.ifBlank { "video/mp4" } ?: "video/mp4"
                streamGeneration++
                val streamId = if (streamToGuests) {
                    "${computedFp.sha256Hex.take(12).ifBlank { "s-${computedFp.sizeBytes}" }}-g$streamGeneration"
                } else {
                    ""
                }
                val meta = StreamMetaPayload(
                    streamId = streamId,
                    fileSizeBytes = computedFp.sizeBytes,
                    chunkSizeBytes = HostStreamChunkStore.FAST_STREAM_CHUNK_BYTES,
                    mimeType = mime,
                    durationMs = computedFp.durationMs,
                    titleHint = videoTitle,
                    resolutionLabel = visualMeta.resolutionLabel,
                    bitrateBps = visualMeta.bitrateBps,
                    posterWebpB64 = visualMeta.posterWebpB64,
                    sourcePeerId = localUid
                )
                selectedVideoUri = videoUri
                selectedVideoTitle = videoTitle
                activeLinkTarget = null
                localStreamMeta = meta
                activeHostStreamEnabled = streamToGuests
                activeHostStreamId = streamId
                activeSourcePeerId = localUid
                remoteHostStreamMeta = null
                guestStreamStore?.close()
                guestStreamStore = null
                guestReadySent = false
                streamingGuestIds.clear()
                readyStreamingGuestIds.clear()
                proxiedStreamRequesters.clear()
                fileServer.clear()

                val fpBytes = JamCborCodec.encodePayload(computedFp)
                val metaBytes = JamCborCodec.encodePayload(meta)
                if (isHostRole) {
                    engine.resetForMediaSwitch(localUid)
                    for (pid in peerCryptos.keys) {
                        sendEncryptedFrame(
                            pid,
                            JamFrame(seq = 0L, type = JamFrameType.FILE_FP, sentAt = elapsedClock.elapsedRealtimeMs(), payload = fpBytes)
                        )
                        sendEncryptedFrame(
                            pid,
                            JamFrame(seq = 0L, type = JamFrameType.STREAM_META, sentAt = elapsedClock.elapsedRealtimeMs(), payload = metaBytes)
                        )
                    }
                } else {
                    sendFrameToHost(JamFrameType.FILE_FP, fpBytes)
                    sendFrameToHost(JamFrameType.REQ_CHANGE_VIDEO, metaBytes)
                }

                _sessionState.value = _sessionState.value.copy(
                    fileMatch = JamFileMatchResult.MATCH_EXACT,
                    modeBStreamActive = false,
                    streamProgressBytes = 0L,
                    videoDurationMs = computedFp.durationMs,
                    videoTitle = videoTitle,
                    activeSourcePeerId = localUid,
                    activeLinkUrl = "",
                    activeLinkPlatform = "",
                    isResolvingLink = false,
                    readinessLabel = if (isHostRole) "Switched video: $videoTitle" else "Sharing your video to room"
                )
                if (_phase.value is JamUiPhase.InSession) {
                    _incomingStreamSwitch.tryEmit(videoUri to videoTitle)
                }
            }.onFailure { err ->
                JamLogger.w("Failed to change Jam video", err)
            }
        }
    }

    fun sendChatMessage(text: String) {
        sessionEngine?.sendChat(text)
    }

    fun sendReaction(symbol: String) {
        sessionEngine?.sendReaction(symbol)
    }

    fun replayPinnedReaction(reactionId: Long) {
        sessionEngine?.replayPinnedReaction(reactionId)
    }

    fun addVideoToQueue(
        uri: Uri? = null,
        title: String,
        durationMs: Long = 0L,
        playbackMode: JamQueuePlaybackMode = JamQueuePlaybackMode.MODE_A
    ) {
        val itemId = "q-${localUid.take(6)}-${System.currentTimeMillis()}"
        if (uri != null) {
            queueLocalUris[itemId] = uri
        }
        sessionEngine?.addQueueItem(itemId, title, durationMs, playbackMode)
    }

    fun addLinkToQueue(rawUrl: String) {
        val clean = PlaylistLinkDetector.normalizeInputUrl(rawUrl) ?: return
        val label = PlaylistLinkDetector.classifyUrl(clean).label
        val title = "$label Video"
        val itemId = JamLinkCodec.encodeQueueLinkItemId(clean)
        sessionEngine?.addQueueItem(itemId, title, 0L, JamQueuePlaybackMode.MODE_A)
    }

    fun upvoteQueueItem(itemId: String) {
        sessionEngine?.upvoteQueueItem(itemId)
    }

    fun removeQueueItem(itemId: String) {
        queueLocalUris.remove(itemId)
        sessionEngine?.removeQueueItem(itemId)
    }

    fun setQueueItemMode(itemId: String, mode: JamQueuePlaybackMode) {
        sessionEngine?.setQueueItemMode(itemId, mode)
    }

    fun setQueueAllowMembers(allowed: Boolean) {
        sessionEngine?.setQueueAllowMembers(allowed)
    }

    fun startNextQueueItem(modeOverride: JamQueuePlaybackMode? = null) {
        sessionEngine?.startNextQueueItem(modeOverride)
    }

    fun requestSaveFriend(peerId: String) {
        if (!JamCrypto.isAvailable) return
        val pub = friendRepository.getPublicIdentity()
        localFriendSaveRequests[peerId] = true
        val payload = FriendSavePayload(
            edPubHex = pub.edPubHex,
            xPubHex = pub.xPubHex,
            displayName = localDisplayName
        )
        sendEncryptedFrame(
            peerId,
            JamFrame(
                seq = 0L,
                type = JamFrameType.FRIEND_SAVE,
                sentAt = elapsedClock.elapsedRealtimeMs(),
                payload = JamCborCodec.encodePayload(payload)
            )
        )
        val peerReq = peerFriendSaveRequests[peerId]
        if (peerReq != null) {
            scope.launch {
                friendRepository.saveMutualFriend(peerReq.displayName, peerReq.edPubHex, peerReq.xPubHex)
                updateParticipantFriendState(peerId, FriendSaveState.MUTUAL_SAVED)
            }
        } else {
            updateParticipantFriendState(peerId, FriendSaveState.LOCAL_REQUESTED)
        }
    }

    fun ignoreFriendRequest(peerId: String) {
        peerFriendSaveRequests.remove(peerId)
        updateParticipantFriendState(peerId, FriendSaveState.NONE)
    }

    fun dismissSessionSummary() {
        _sessionSummary.value = null
    }

    fun acceptFriendFromSummary(participant: JamParticipant) {
        val summary = _sessionSummary.value ?: return
        if (participant.friendSaveState != FriendSaveState.PEER_REQUESTED || participant.edPubHex.isBlank() || participant.xPubHex.isBlank()) {
            return
        }
        scope.launch {
            runCatching {
                friendRepository.saveMutualFriend(participant.displayName, participant.edPubHex, participant.xPubHex)
            }
            val updated = summary.participants.map {
                if (it.id == participant.id) it.copy(friendSaveState = FriendSaveState.MUTUAL_SAVED) else it
            }
            _sessionSummary.value = summary.copy(participants = updated)
        }
    }

    fun declineFriendInvite(invite: PendingFriendInvite) {
        if (!JamCrypto.isAvailable || !signaling.isConfigured) return
        scope.launch(Dispatchers.IO) {
            runCatching {
                val uid = localUid.ifBlank { signaling.ensureSignedIn() }
                val myId = friendRepository.identityStore.getOrCreateIdentity()
                val myPub = friendRepository.getPublicIdentity()
                val payload = JamCborCodec.encodePayload(
                    SealedFriendInvitePayload(
                        nameplate = invite.nameplate,
                        hostUid = invite.hostUid,
                        hostEdPubHex = myPub.edPubHex,
                        hostXPubHex = myPub.xPubHex,
                        hostName = myPub.friendId,
                        tsMs = System.currentTimeMillis(),
                        nonceHex = ByteArray(16).also { SecureRandom().nextBytes(it) }.toHexString()
                    )
                )
                val sealed = JamCrypto.sealFriendInvite(
                    inviterEdPriv = myId.edPriv,
                    receiverXPub = invite.hostXPubHex.hexToByteArray(),
                    payload = payload
                )
                signaling.joinNameplate(invite.nameplate)
                val ch = signaling.openRoomChannel(invite.nameplate)
                ch.subscribe()
                ch.send(
                    SignalingPacket(
                        kind = "INVITE_DECLINE",
                        fromUid = uid,
                        toUid = invite.hostUid,
                        dataB64 = sealed.toB64()
                    )
                )
                delay(200L)
                ch.close()
            }
        }
    }

    fun setPresenceHeartbeatEnabled(enabled: Boolean) {
        if (presenceEnabled == enabled && (!enabled || presenceJob?.isActive == true)) return
        presenceEnabled = enabled
        presenceJob?.cancel()
        presenceJob = null
        if (!enabled) return
        presenceJob = scope.launch(Dispatchers.IO) {
            while (isActive && presenceEnabled) {
                runCatching { sendPresenceHeartbeatOnce() }
                JamInviteBus.pruneStalePresence()
                delay(FriendInviteValidator.PRESENCE_HEARTBEAT_INTERVAL_MS)
            }
        }
    }

    internal suspend fun sendPresenceHeartbeatOnce(
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        if (!presenceEnabled || !JamCrypto.isAvailable || !signaling.isConfigured) return 0
        val friends = friendRepository.observeActiveFriends().first().filter { !it.blocked }
        if (friends.isEmpty()) return 0
        val myId = friendRepository.identityStore.getOrCreateIdentity()
        val myPub = friendRepository.getPublicIdentity()
        var sentCount = 0
        for (friend in friends) {
            val nonceHex = ByteArray(16).also { SecureRandom().nextBytes(it) }.toHexString()
            val payload = PresenceHeartbeatPayload(
                senderEdPubHex = myPub.edPubHex,
                tsMs = nowMs,
                nonceHex = nonceHex,
                online = true
            )
            val frame = JamFrame(
                seq = 1L,
                type = JamFrameType.PRESENCE_HEARTBEAT,
                sentAt = nowMs,
                payload = JamCborCodec.encodePayload(payload)
            )
            val sealed = runCatching {
                JamCrypto.sealFriendInvite(
                    inviterEdPriv = myId.edPriv,
                    receiverXPub = friend.xPubHex.hexToByteArray(),
                    payload = JamCborCodec.encodeFrame(frame)
                )
            }.getOrNull() ?: continue
            val ok = runCatching {
                signaling.sendInvite(friend.mailboxId, sealed.toB64())
                true
            }.getOrDefault(false)
            if (ok) sentCount++
        }
        return sentCount
    }

    fun scheduleWatchParty(
        friends: List<FriendEntity>,
        videoTitle: String,
        scheduledStartEpochMs: Long,
        displayName: String,
        onScheduled: (ScheduledWatchParty) -> Unit = {}
    ) {
        if (!JamCrypto.isAvailable || !signaling.isConfigured) return
        val eligibleFriends = friends.filter { !it.blocked }.take(SessionEngine.MAX_GUESTS)
        if (eligibleFriends.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            runCatching {
                val uid = localUid.ifBlank { signaling.ensureSignedIn() }
                val myId = friendRepository.identityStore.getOrCreateIdentity()
                val myPub = friendRepository.getPublicIdentity()
                val nowMs = System.currentTimeMillis()
                val partyId = "sp-${nowMs}-${ByteArray(4).also { SecureRandom().nextBytes(it) }.toHexString()}"
                val cleanTitle = videoTitle.trim().ifBlank { "Watch party" }.take(120)
                val cleanName = displayName.ifBlank { "Host" }.take(32)

                for (friend in eligibleFriends) {
                    val nonceHex = ByteArray(16).also { SecureRandom().nextBytes(it) }.toHexString()
                    val payload = ScheduledPartyPayload(
                        partyId = partyId,
                        hostUid = uid,
                        hostEdPubHex = myPub.edPubHex,
                        hostXPubHex = myPub.xPubHex,
                        hostName = cleanName,
                        videoTitle = cleanTitle,
                        scheduledStartEpochMs = scheduledStartEpochMs,
                        tsMs = nowMs,
                        nonceHex = nonceHex
                    )
                    val frame = JamFrame(
                        seq = 1L,
                        type = JamFrameType.SCHEDULED_INVITE,
                        sentAt = nowMs,
                        payload = JamCborCodec.encodePayload(payload)
                    )
                    val sealed = JamCrypto.sealFriendInvite(
                        inviterEdPriv = myId.edPriv,
                        receiverXPub = friend.xPubHex.hexToByteArray(),
                        payload = JamCborCodec.encodeFrame(frame)
                    )
                    signaling.sendInvite(friend.mailboxId, sealed.toB64())
                }

                val saved = ScheduledWatchPartyManager.saveAndScheduleReminder(
                    context = appContext,
                    party = ScheduledWatchParty(
                        partyId = partyId,
                        hostName = cleanName,
                        videoTitle = cleanTitle,
                        scheduledStartEpochMs = scheduledStartEpochMs,
                        reminderTriggerMs = ScheduledWatchPartyManager.computeReminderTriggerMs(scheduledStartEpochMs, nowMs)
                            ?: scheduledStartEpochMs,
                        friendNames = eligibleFriends.map { it.displayName },
                        isHost = true
                    ),
                    nowMs = nowMs
                )
                mainHandler.post { onScheduled(saved) }
            }.onFailure { err ->
                JamLogger.w("Failed to send scheduled watch party invite", err)
            }
        }
    }

    fun inviteFriend(
        friend: FriendEntity,
        displayName: String,
        videoUri: Uri,
        videoTitle: String,
        durationHintMs: Long = 0L,
        relayOnly: Boolean = false,
        hostStreamEnabled: Boolean = true
    ) {
        inviteFriends(
            friends = listOf(friend),
            displayName = displayName,
            videoUri = videoUri,
            videoTitle = videoTitle,
            durationHintMs = durationHintMs,
            relayOnly = relayOnly,
            hostStreamEnabled = hostStreamEnabled
        )
    }

    fun inviteFriends(
        friends: List<FriendEntity>,
        displayName: String,
        videoUri: Uri,
        videoTitle: String,
        durationHintMs: Long = 0L,
        relayOnly: Boolean = false,
        hostStreamEnabled: Boolean = true
    ) {
        if (!JamCrypto.isAvailable) {
            _phase.value = JamUiPhase.Error(JamErrorKind.CRYPTO_UNAVAILABLE, "Secure crypto library unavailable on this device.")
            return
        }
        if (!signaling.isConfigured) {
            _phase.value = JamUiPhase.Error(JamErrorKind.BACKEND_UNCONFIGURED, "Supabase signaling is not configured in local.properties.")
            return
        }
        if (!hasInternet()) {
            _phase.value = JamUiPhase.Error(JamErrorKind.NO_INTERNET, "No internet connection.")
            return
        }
        val eligibleFriends = friends.filter { !it.blocked }.take(SessionEngine.MAX_GUESTS)
        if (eligibleFriends.isEmpty()) return

        endSessionInternal(sendBye = false)
        isHostRole = true
        activeRelayOnly = relayOnly
        activeHostStreamEnabled = hostStreamEnabled
        localDisplayName = displayName.ifBlank { "Host" }
        localAvatarColor = resolveLocalAvatarColor()
        selectedVideoUri = videoUri
        selectedVideoTitle = videoTitle
        _phase.value = JamUiPhase.CreatingRoom

        scope.launch {
            runCatching {
                val computedFp = FileFingerprintCalculator.compute(appContext, videoUri, durationHintMs)
                localFingerprint = computedFp
                val visualMeta = FileFingerprintCalculator.extractHostVisualMeta(
                    appContext, videoUri, computedFp.durationMs, computedFp.sizeBytes
                )
                val mime = appContext.contentResolver.getType(videoUri)?.ifBlank { "video/mp4" } ?: "video/mp4"
                streamGeneration++
                val streamId = "${computedFp.sha256Hex.take(12).ifBlank { "s-${computedFp.sizeBytes}" }}-g$streamGeneration"
                if (hostStreamEnabled) {
                    activeHostStreamId = streamId
                    localStreamMeta = StreamMetaPayload(
                        streamId = streamId,
                        fileSizeBytes = computedFp.sizeBytes,
                        chunkSizeBytes = HostStreamChunkStore.FAST_STREAM_CHUNK_BYTES,
                        mimeType = mime,
                        durationMs = computedFp.durationMs,
                        titleHint = videoTitle,
                        resolutionLabel = visualMeta.resolutionLabel,
                        bitrateBps = visualMeta.bitrateBps,
                        posterWebpB64 = visualMeta.posterWebpB64
                    )
                } else {
                    localStreamMeta = StreamMetaPayload(
                        streamId = "",
                        fileSizeBytes = computedFp.sizeBytes,
                        chunkSizeBytes = HostStreamChunkStore.FAST_STREAM_CHUNK_BYTES,
                        mimeType = mime,
                        durationMs = computedFp.durationMs,
                        titleHint = videoTitle,
                        resolutionLabel = visualMeta.resolutionLabel,
                        bitrateBps = visualMeta.bitrateBps,
                        posterWebpB64 = visualMeta.posterWebpB64
                    )
                }
                localUid = signaling.ensureSignedIn()
                hostUid = localUid
                activeSourcePeerId = localUid
                localStreamMeta = localStreamMeta?.copy(sourcePeerId = localUid)
                val alloc = signaling.allocateNameplate()
                activeNameplate = alloc.nameplate
                activeSecret = JamCrypto.newCodeSecret()
                channelSecretsByNameplate[activeNameplate] = activeSecret
                expectedNoiseFriendsByNameplate[activeNameplate] = CopyOnWriteArrayList(eligibleFriends)
                pendingInvitedFriendsByEdPub.clear()
                eligibleFriends.forEach { f ->
                    pendingInvitedFriendsByEdPub[f.edPubHex.trim().lowercase()] = f
                }

                val myId = friendRepository.identityStore.getOrCreateIdentity()
                val myPub = friendRepository.getPublicIdentity()
                val rng = SecureRandom()
                val sentNowMs = System.currentTimeMillis()
                for (friend in eligibleFriends) {
                    val nonce = ByteArray(16).also { rng.nextBytes(it) }.toHexString()
                    val invitePayload = JamCborCodec.encodePayload(
                        SealedFriendInvitePayload(
                            nameplate = activeNameplate,
                            hostUid = localUid,
                            hostEdPubHex = myPub.edPubHex,
                            hostXPubHex = myPub.xPubHex,
                            hostName = localDisplayName,
                            videoTitle = videoTitle,
                            tsMs = sentNowMs,
                            nonceHex = nonce
                        )
                    )
                    val sealed = JamCrypto.sealFriendInvite(
                        inviterEdPriv = myId.edPriv,
                        receiverXPub = friend.xPubHex.hexToByteArray(),
                        payload = invitePayload
                    )
                    signaling.sendInvite(friend.mailboxId, sealed.toB64())
                }

                val namesLabel = if (eligibleFriends.size == 1) {
                    "FRIEND INVITE · ${eligibleFriends.first().displayName}"
                } else {
                    "${eligibleFriends.size} FRIENDS INVITED"
                }
                val formatted = "$activeNameplate · $namesLabel"
                val deepLink = "gxplayer://jam#$activeNameplate-${activeSecret.substring(0, 4)}-${activeSecret.substring(4, 8)}"
                val turnServers = runCatching { signaling.fetchTurnCredentials().iceServers }.getOrDefault(emptyList())
                cachedTurnServers = turnServers

                val channel = signaling.openRoomChannel(activeNameplate)
                activeRoom = channel
                activeRooms.add(channel)
                setupEngine(isHost = true)
                sessionEngine?.setLocalVideoFingerprint(computedFp)
                val initialControl = if (settingsRepo.settings.value.jamDefaultHostOnly) {
                    JamControlMode.HOST_ONLY
                } else {
                    JamControlMode.EVERYONE
                }
                _sessionState.value = JamSessionState(
                    active = true,
                    isHost = true,
                    hostDisplayName = localDisplayName,
                    nameplate = activeNameplate,
                    fullCode = "$activeNameplate-${activeSecret.substring(0, 4)}-${activeSecret.substring(4, 8)}",
                    connectionKind = if (relayOnly) JamConnectionKind.TURN else JamConnectionKind.DIRECT,
                    relayOnly = relayOnly,
                    controlMode = initialControl,
                    fileMatch = JamFileMatchResult.MATCH_EXACT,
                    videoDurationMs = computedFp.durationMs,
                    videoTitle = videoTitle,
                    participants = listOf(
                        JamParticipant(localUid, localDisplayName, localAvatarColor, isHost = true, fileMatched = true)
                    ),
                    activeInvite = JamInviteCodeInfo(activeNameplate, formatted, deepLink, alloc.ttlSeconds),
                    canControlPlayback = true,
                    canChangeVideo = true,
                    activeSourcePeerId = localUid
                )

                listenHostChannel(channel, activeNameplate, turnServers, relayOnly)
                channel.subscribe()

                _phase.value = JamUiPhase.HostingLobby(
                    nameplate = activeNameplate,
                    secret = activeSecret,
                    formattedCode = formatted,
                    deepLinkUri = deepLink,
                    remainingSec = alloc.ttlSeconds
                )
                startCountdown(alloc.ttlSeconds)
                startEngineTicker()
                startFriendInviteTimeout()
            }.onFailure { err ->
                JamLogger.w("Failed to send friend invite", err)
                _phase.value = mapNetworkError(err)
            }
        }
    }

    private fun startFriendInviteTimeout() {
        friendInviteTimeoutJob?.cancel()
        friendInviteTimeoutJob = scope.launch {
            delay(60_000L)
            val missing = pendingInvitedFriendsByEdPub.values.toList()
            if (missing.isNotEmpty()) {
                val msg = if (missing.size == 1) {
                    "${missing.first().displayName} isn't available"
                } else {
                    "${missing.joinToString(", ") { it.displayName }} aren't available"
                }
                _sessionState.value = _sessionState.value.copy(inviteStatusNotice = msg)
                pendingInvitedFriendsByEdPub.clear()
            }
        }
    }

    fun acceptFriendInvite(
        invite: PendingFriendInvite,
        displayName: String,
        relayOnly: Boolean = false
    ) {
        if (!JamCrypto.isAvailable) {
            _phase.value = JamUiPhase.Error(JamErrorKind.CRYPTO_UNAVAILABLE, "Secure crypto library unavailable on this device.")
            return
        }
        if (!signaling.isConfigured) {
            _phase.value = JamUiPhase.Error(JamErrorKind.BACKEND_UNCONFIGURED, "Supabase signaling is not configured in local.properties.")
            return
        }
        if (!hasInternet()) {
            _phase.value = JamUiPhase.Error(JamErrorKind.NO_INTERNET, "No internet connection.")
            return
        }

        endSessionInternal(sendBye = false)
        isHostRole = false
        activeRelayOnly = relayOnly
        localDisplayName = displayName.ifBlank { "Guest" }
        localAvatarColor = resolveLocalAvatarColor()
        activeNameplate = invite.nameplate
        hostUid = invite.hostUid
        guestPendingHostName = invite.friendName.ifBlank { "Host" }
        _phase.value = JamUiPhase.Connecting

        scope.launch {
            runCatching {
                localUid = signaling.ensureSignedIn()
                val joined = signaling.joinNameplate(activeNameplate)
                hostUid = joined.hostUid
                val turnServers = runCatching { signaling.fetchTurnCredentials().iceServers }.getOrDefault(emptyList())
                cachedTurnServers = turnServers

                val myId = friendRepository.identityStore.getOrCreateIdentity()
                val noise = JamCrypto.startNoiseKkInitiator(
                    myXPriv = myId.xPriv,
                    peerXPub = invite.hostXPubHex.hexToByteArray(),
                    nameplate = activeNameplate,
                    role = JamRole.GUEST
                )
                guestNoiseKk = noise
                guestHandshakeReplySeen = false
                val msg1 = noise.writeHandshakeMessage()

                val channel = signaling.openRoomChannel(activeNameplate)
                activeRoom = channel
                activeRooms.add(channel)
                setupEngine(isHost = false)
                _sessionState.value = JamSessionState(
                    active = true,
                    isHost = false,
                    nameplate = activeNameplate,
                    fullCode = activeNameplate,
                    connectionKind = if (relayOnly) JamConnectionKind.TURN else JamConnectionKind.DIRECT,
                    connectionLabel = if (relayOnly) "TURN Relay Only (Connecting…)" else "Connecting P2P…",
                    relayOnly = relayOnly
                )

                listenGuestNoiseChannel(channel, noise, turnServers, relayOnly)
                channel.subscribe()
                for (attempt in 0 until 4) {
                    if (activeRoom !== channel || _phase.value != JamUiPhase.Connecting || guestHandshakeReplySeen) break
                    val attemptMsg = if (attempt == 0) {
                        msg1
                    } else {
                        val fresh = JamCrypto.startNoiseKkInitiator(
                            myXPriv = myId.xPriv,
                            peerXPub = invite.hostXPubHex.hexToByteArray(),
                            nameplate = activeNameplate,
                            role = JamRole.GUEST
                        )
                        guestNoiseKk = fresh
                        fresh.writeHandshakeMessage()
                    }
                    channel.send(
                        SignalingPacket(
                            kind = "NOISE_KK_1",
                            fromUid = localUid,
                            toUid = hostUid,
                            dataB64 = attemptMsg.toB64()
                        )
                    )
                    delay(1_800L)
                }
                if (!guestHandshakeReplySeen && activeRoom === channel && _phase.value == JamUiPhase.Connecting) {
                    endSessionInternal(sendBye = false)
                    _phase.value = JamUiPhase.Error(
                        JamErrorKind.CONNECTION_LOST,
                        "Host didn't respond in time. Try again when host is ready."
                    )
                }
            }.onFailure { err ->
                JamLogger.w("Failed to accept friend invite", err)
                _phase.value = mapNetworkError(err)
            }
        }
    }

    private fun updateParticipantFriendState(peerId: String, state: FriendSaveState) {
        val existing = _sessionState.value.participants.firstOrNull { it.id == peerId } ?: return
        sessionEngine?.upsertParticipant(existing.copy(friendSaveState = state))
    }

    fun leaveOrEndSession() {
        val capture = _sessionState.value.participants.count { it.id != localUid && it.edPubHex.isNotBlank() } > 0
        endSessionInternal(sendBye = true, captureSummary = capture)
        _phase.value = JamUiPhase.Idle
    }

    private fun setupEngine(isHost: Boolean) {
        val port = playbackPort ?: object : JamPlaybackPort {
            override val isPlaying: Boolean = false
            override val currentPositionMs: Long = 0L
            override val durationMs: Long = 0L
            override val playbackSpeed: Float = 1.0f
            override fun applyPlay() {}
            override fun applyPause() {}
            override fun applySeek(positionMs: Long) {}
            override fun applyPlaybackSpeed(speed: Float) {}
        }

        val transport = object : JamTransportPort {
            override fun sendToPeer(peerId: String, frame: JamFrame) {
                sendEncryptedFrame(peerId, frame)
            }

            override fun broadcast(frame: JamFrame) {
                for (peerId in peerCryptos.keys) {
                    sendEncryptedFrame(peerId, frame)
                }
            }
        }

        val savedPrefs = settingsRepo.settings.value
        val defaultHostOnly = isHost && savedPrefs.jamDefaultHostOnly
        ensureNetworkCallbackRegistered()
        sessionEngine = SessionEngine(
            isHost = isHost,
            localParticipantId = localUid,
            localDisplayName = localDisplayName,
            localAvatarColor = localAvatarColor,
            hostUid = if (isHost) localUid else hostUid,
            relayOnly = activeRelayOnly,
            readyCheckOnPlay = true,
            clock = elapsedClock,
            playback = port,
            transport = transport,
            initialControlMode = if (defaultHostOnly) JamControlMode.HOST_ONLY else JamControlMode.EVERYONE,
            initialManualControlMode = defaultHostOnly,
            initialPauseOnBuffer = savedPrefs.jamPauseOnBuffer,
            initialTightSync = savedPrefs.jamTightSync,
            onChatMessage = { msg ->
                val next = (_chatMessages.value + msg).takeLast(200)
                _chatMessages.value = next
            },
            onFloatingReaction = { reaction ->
                _floatingReactions.value = (_floatingReactions.value + reaction).takeLast(24)
                scope.launch {
                    delay(1500L)
                    _floatingReactions.value = _floatingReactions.value.filterNot { it.id == reaction.id }
                }
            },
            onSubtitleReceived = { sub ->
                _sessionState.value = _sessionState.value.copy(sharedSubtitleOffer = sub)
                _incomingSubtitle.tryEmit(sub)
            },
            onBecameHost = { newHostUid ->
                if (newHostUid == localUid && !isHostRole) {
                    isHostRole = true
                    hostUid = localUid
                    guestMatchJob?.cancel()
                    guestMatchJob = null
                    if (selectedVideoUri != null && selectedVideoUri?.scheme != "gxstream") {
                        activeSourcePeerId = localUid
                    }
                    _sessionState.value = _sessionState.value.copy(
                        isHost = true,
                        hostDisplayName = localDisplayName
                    )
                } else if (newHostUid.isNotBlank() && newHostUid != localUid) {
                    hostUid = newHostUid
                }
            },
            onWaitingForHost = { message ->
                _sessionState.value = _sessionState.value.copy(
                    statusBanner = message
                )
            },
            onVersionMismatch = { message ->
                endSessionInternal(sendBye = false)
                _phase.value = JamUiPhase.Error(JamErrorKind.PEER_LEFT, message)
            },
            onQueueItemStarted = { item ->
                val linkUrl = item.externalUrl.takeIf { it.isNotBlank() }
                    ?: JamLinkCodec.decodeQueueLinkItemId(item.itemId)
                val uri = queueLocalUris.remove(item.itemId)
                val streamToGuests = item.playbackMode == JamQueuePlaybackMode.MODE_B
                if (linkUrl != null) {
                    changeLinkVideo(linkUrl)
                } else if (uri != null) {
                    changeVideo(uri, item.title, item.durationMs, streamToGuests = streamToGuests)
                } else if (isHostRole) {
                    changeVirtualVideo(item.title, item.durationMs)
                }
            }
        ) { snap ->
            val currentTitle = selectedVideoTitle.ifBlank { remoteHostStreamMeta?.titleHint.orEmpty() }
            val currentDurMs = (localStreamMeta?.durationMs?.takeIf { it > 0L }
                ?: remoteHostStreamMeta?.durationMs?.takeIf { it > 0L }
                ?: localFingerprint?.durationMs?.takeIf { it > 0L }
                ?: remoteHostFingerprint?.durationMs?.takeIf { it > 0L }
                ?: 0L)
            _sessionState.value = _sessionState.value.copy(
                roomPlaying = snap.roomPlaying,
                roomRate = snap.roomRate,
                roomPositionMs = snap.roomPositionMs,
                videoDurationMs = currentDurMs,
                videoTitle = currentTitle,
                clockSynced = snap.clockSynced,
                pauseOnBuffer = snap.pauseOnBuffer,
                controlMode = snap.controlMode,
                waitingForName = snap.waitingForName,
                driftMs = snap.driftMs,
                rttMs = snap.rttMs,
                participants = snap.participants,
                canControlPlayback = snap.localCanControl,
                canChangeVideo = isHostRole || (snap.allowViewerVideoChange && snap.localCanControl),
                allowViewerVideoChange = snap.allowViewerVideoChange,
                activeSourcePeerId = snap.activeSourcePeerId,
                statusBanner = snap.statusBanner,
                diagnostics = snap.diagnostics,
                readyCheck = snap.readyCheck,
                countdownSec = snap.countdownSec,
                pinnedReactions = snap.pinnedReactions,
                queue = snap.queue,
                upNextItem = snap.queue.firstOrNull(),
                localCanAddQueue = snap.localCanAddQueue,
                queueAllowMembers = snap.queueAllowMembers,
                drawStrokes = snap.drawStrokes,
                voiceOpenMic = snap.voiceOpenMic,
                localVoiceSpeaking = snap.localVoiceSpeaking,
                speakingPeerIds = snap.speakingPeerIds,
                mutedVoicePeerIds = snap.mutedVoicePeerIds,
                videoDuckFactor = snap.videoDuckFactor,
                localUid = localUid
            )
            onNotificationUpdate?.invoke(snap.participants.size.coerceAtLeast(1))
            if (snap.participants.size > 1 && currentTitle.isNotBlank() && snap.roomPlaying) {
                val peerEds = snap.participants
                    .filter { it.id != localUid && it.edPubHex.isNotBlank() }
                    .map { it.edPubHex }
                if (peerEds.isNotEmpty()) {
                    val safeUri = selectedVideoUri?.takeIf { it.scheme != "gxstream" }?.toString().orEmpty()
                    scope.launch(Dispatchers.IO) {
                        runCatching {
                            friendRepository.recordWatchedTogether(
                                friendEdPubKeys = peerEds,
                                videoTitle = currentTitle,
                                videoUri = safeUri,
                                durationMs = currentDurMs
                            )
                        }
                    }
                }
            }
        }
    }

    private fun listenHostChannel(
        channel: JamRoomChannel,
        nameplate: String,
        turnServers: List<TurnIceServer>,
        relayOnly: Boolean
    ) {
        val job = scope.launch {
            channel.packets.collect { pkt ->
                if (pkt.fromUid == localUid) return@collect
                runCatching {
                    when (pkt.kind) {
                        "PAKE_HELLO" -> {
                            if (nameplate in lockedNameplates || peerCryptos.containsKey(pkt.fromUid)) {
                                return@runCatching
                            }
                            if (peerCryptos.size >= SessionEngine.MAX_GUESTS) {
                                channel.send(
                                    SignalingPacket(
                                        kind = "ROOM_FULL",
                                        fromUid = localUid,
                                        toUid = pkt.fromUid
                                    )
                                )
                                return@runCatching
                            }
                            val secretForChannel = channelSecretsByNameplate[nameplate] ?: activeSecret
                            val pake = JamCrypto.startSpake2(nameplate, secretForChannel, JamRole.HOST)
                            pendingHostPakes[pkt.fromUid] = nameplate to pake
                            peerChannels[pkt.fromUid] = channel
                            val outMsg = pake.outboundMessage()
                            val mac = pake.processPeerMessage(pkt.dataB64.fromB64())
                            channel.send(
                                SignalingPacket(
                                    kind = "PAKE_HELLO",
                                    fromUid = localUid,
                                    toUid = pkt.fromUid,
                                    dataB64 = outMsg.toB64()
                                )
                            )
                            channel.send(
                                SignalingPacket(
                                    kind = "PAKE_CONFIRM",
                                    fromUid = localUid,
                                    toUid = pkt.fromUid,
                                    dataB64 = mac.toB64()
                                )
                            )
                        }
                        "PAKE_CONFIRM" -> {
                            if (pkt.toUid != localUid) return@runCatching
                            val (_, pake) = pendingHostPakes.remove(pkt.fromUid) ?: return@runCatching
                            try {
                                if (peerCryptos.size >= SessionEngine.MAX_GUESTS && !peerCryptos.containsKey(pkt.fromUid)) {
                                    channel.send(SignalingPacket(kind = "ROOM_FULL", fromUid = localUid, toUid = pkt.fromUid))
                                    return@runCatching
                                }
                                val crypto = pake.verifyPeerConfirmation(pkt.dataB64.fromB64())
                                peerCryptos[pkt.fromUid] = crypto
                                peerChannels[pkt.fromUid] = channel
                                refreshHostSafetyWordsOnPeerJoin(crypto)
                                sendHelloAndFingerprint(pkt.fromUid)
                                createPeerTransport(pkt.fromUid, isOfferer = true, crypto, turnServers, relayOnly, channel)
                                startEngineTicker()
                            } catch (_: CryptoException.KeyConfirmationFailed) {
                                val cur = _phase.value
                                if (cur is JamUiPhase.HostingLobby) {
                                    _phase.value = cur.copy(wrongCodeNotice = true)
                                }
                                scope.launch {
                                    // Wait briefly to see if honest guest already reported via PAKE_FAIL; otherwise host enforces lockout.
                                    delay(500L)
                                    if (peerFailureReported.remove(pkt.fromUid) != true) {
                                        runCatching {
                                            val res = signaling.reportFailure(nameplate)
                                            if (res.closed) {
                                                lockedNameplates.add(nameplate)
                                                channelSecretsByNameplate.remove(nameplate)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        "PAKE_FAIL" -> {
                            peerFailureReported[pkt.fromUid] = true
                            val cur = _phase.value
                            if (cur is JamUiPhase.HostingLobby) {
                                _phase.value = cur.copy(wrongCodeNotice = true)
                            }
                        }
                        "NOISE_KK_1" -> if (pkt.toUid == localUid && !peerCryptos.containsKey(pkt.fromUid)) {
                            if (peerCryptos.size >= SessionEngine.MAX_GUESTS && !peerCryptos.containsKey(pkt.fromUid)) {
                                channel.send(SignalingPacket(kind = "ROOM_FULL", fromUid = localUid, toUid = pkt.fromUid))
                                return@runCatching
                            }
                            val candidates = expectedNoiseFriendsByNameplate[nameplate] ?: return@runCatching
                            val myId = friendRepository.identityStore.getOrCreateIdentity()
                            var authenticated: Pair<FriendEntity, com.playx.player.jam.crypto.JamSessionCrypto>? = null
                            var replyMsg2: ByteArray? = null
                            for (candidate in candidates) {
                                if (candidate.blocked) continue
                                val attempt = runCatching {
                                    val noise = JamCrypto.startNoiseKkResponder(
                                        myXPriv = myId.xPriv,
                                        peerXPub = candidate.xPubHex.hexToByteArray(),
                                        nameplate = nameplate,
                                        role = JamRole.HOST
                                    )
                                    noise.readHandshakeMessage(pkt.dataB64.fromB64())
                                    val msg2 = noise.writeHandshakeMessage()
                                    val crypto = noise.finish()
                                    Triple(candidate, crypto, msg2)
                                }.getOrNull()
                                if (attempt != null) {
                                    authenticated = attempt.first to attempt.second
                                    replyMsg2 = attempt.third
                                    break
                                }
                            }
                            val (friend, crypto) = authenticated ?: return@runCatching
                            val msg2 = replyMsg2 ?: return@runCatching
                            pendingInvitedFriendsByEdPub.remove(friend.edPubHex.trim().lowercase())
                            peerCryptos[pkt.fromUid] = crypto
                            peerChannels[pkt.fromUid] = channel
                            refreshHostSafetyWordsOnPeerJoin(crypto)
                            channel.send(
                                SignalingPacket(
                                    kind = "NOISE_KK_2",
                                    fromUid = localUid,
                                    toUid = pkt.fromUid,
                                    dataB64 = msg2.toB64()
                                )
                            )
                            sendHelloAndFingerprint(pkt.fromUid)
                            createPeerTransport(pkt.fromUid, isOfferer = true, crypto, turnServers, relayOnly, channel)
                            startEngineTicker()
                        }
                        "INVITE_DECLINE" -> if (pkt.toUid == localUid) {
                            runCatching {
                                val myId = friendRepository.identityStore.getOrCreateIdentity()
                                val opened = JamCrypto.openFriendInvite(myId.xPriv, pkt.dataB64.fromB64())
                                val inviterEd = opened.inviterEdPub.toHexString().lowercase()
                                val declinedFriend = pendingInvitedFriendsByEdPub.remove(inviterEd)
                                if (declinedFriend != null) {
                                    _sessionState.value = _sessionState.value.copy(
                                        inviteStatusNotice = "${declinedFriend.displayName} isn't available"
                                    )
                                }
                            }
                        }
                        "AEAD_SIGNAL" -> if (pkt.toUid == localUid) {
                            peerTransports[pkt.fromUid]?.onEncryptedSignalFrame(pkt.dataB64.fromB64())
                        }
                        "AEAD_RELAY" -> if (pkt.toUid == localUid) {
                            val crypto = peerCryptos[pkt.fromUid] ?: return@runCatching
                            val dec = crypto.decryptFrame(JamCborCodec.requireBoundedAeadFrame(pkt.dataB64.fromB64()))
                            handleDecryptedControl(pkt.fromUid, dec.plaintext, fromAeadRelay = true)
                        }
                    }
                }.onFailure { err ->
                    JamLogger.w("Ignoring malformed/replayed host signaling packet ${pkt.kind}", err)
                }
            }
        }
        roomListenJobs.add(job)
    }

    private fun listenGuestChannel(
        channel: JamRoomChannel,
        pake: Spake2Session,
        turnServers: List<TurnIceServer>,
        relayOnly: Boolean
    ) {
        val job = scope.launch {
            channel.packets.collect { pkt ->
                if (pkt.fromUid == localUid) return@collect
                runCatching {
                    val activePake = guestPake ?: pake
                    when (pkt.kind) {
                        "ROOM_FULL" -> if (pkt.toUid == localUid) {
                            guestHandshakeReplySeen = true
                            endSessionInternal(sendBye = false)
                            _phase.value = JamUiPhase.Error(JamErrorKind.ROOM_FULL, "This Jam room is full (8 people max).")
                        }
                        "PAKE_HELLO" -> if (pkt.toUid == localUid) {
                            guestHandshakeReplySeen = true
                            val mac = activePake.processPeerMessage(pkt.dataB64.fromB64())
                            channel.send(
                                SignalingPacket(
                                    kind = "PAKE_CONFIRM",
                                    fromUid = localUid,
                                    toUid = hostUid,
                                    dataB64 = mac.toB64()
                                )
                            )
                        }
                        "PAKE_CONFIRM" -> if (pkt.toUid == localUid) {
                            guestHandshakeReplySeen = true
                            try {
                                val crypto = activePake.verifyPeerConfirmation(pkt.dataB64.fromB64())
                                peerCryptos[hostUid] = crypto
                                peerChannels[hostUid] = channel
                                _sessionState.value = _sessionState.value.copy(safetyWords = crypto.safetyWords())
                                sendHelloAndFingerprint(hostUid)
                                createPeerTransport(hostUid, isOfferer = false, crypto, turnServers, relayOnly, channel)
                                startEngineTicker()
                                _phase.value = JamUiPhase.Connecting
                            } catch (_: CryptoException.KeyConfirmationFailed) {
                                runCatching { signaling.reportFailure(activeNameplate) }
                                runCatching {
                                    channel.send(SignalingPacket(kind = "PAKE_FAIL", fromUid = localUid, toUid = hostUid))
                                }
                                endSessionInternal(sendBye = false)
                                _phase.value = JamUiPhase.Error(JamErrorKind.WRONG_CODE, "Wrong code. Check the code with the host and try again.")
                            }
                        }
                        "AEAD_SIGNAL" -> if (pkt.toUid == localUid) {
                            peerTransports[pkt.fromUid]?.onEncryptedSignalFrame(pkt.dataB64.fromB64())
                        }
                        "AEAD_RELAY" -> if (pkt.toUid == localUid) {
                            val crypto = peerCryptos[pkt.fromUid] ?: return@runCatching
                            val dec = crypto.decryptFrame(JamCborCodec.requireBoundedAeadFrame(pkt.dataB64.fromB64()))
                            handleDecryptedControl(pkt.fromUid, dec.plaintext, fromAeadRelay = true)
                        }
                        "HOST_BYE" -> {
                            handleIncomingHostDeparture(pkt.fromUid)
                        }
                    }
                }.onFailure { err ->
                    JamLogger.w("Ignoring malformed/replayed guest signaling packet ${pkt.kind}", err)
                }
            }
        }
        roomListenJobs.add(job)
    }

    private fun listenGuestNoiseChannel(
        channel: JamRoomChannel,
        noise: NoiseKkSession,
        turnServers: List<TurnIceServer>,
        relayOnly: Boolean
    ) {
        val job = scope.launch {
            channel.packets.collect { pkt ->
                if (pkt.fromUid == localUid) return@collect
                runCatching {
                    val activeNoise = guestNoiseKk ?: noise
                    when (pkt.kind) {
                        "ROOM_FULL" -> if (pkt.toUid == localUid) {
                            guestHandshakeReplySeen = true
                            endSessionInternal(sendBye = false)
                            _phase.value = JamUiPhase.Error(JamErrorKind.ROOM_FULL, "This Jam room is full (8 people max).")
                        }
                        "NOISE_KK_2" -> if (pkt.toUid == localUid) {
                            guestHandshakeReplySeen = true
                            runCatching {
                                activeNoise.readHandshakeMessage(pkt.dataB64.fromB64())
                                val crypto = activeNoise.finish()
                                peerCryptos[hostUid] = crypto
                                peerChannels[hostUid] = channel
                                _sessionState.value = _sessionState.value.copy(safetyWords = crypto.safetyWords())
                                sendHelloAndFingerprint(hostUid)
                                createPeerTransport(hostUid, isOfferer = false, crypto, turnServers, relayOnly, channel)
                                startEngineTicker()
                                _phase.value = JamUiPhase.Connecting
                            }.onFailure { err ->
                                JamLogger.w("Noise KK initiator handshake failed", err)
                                endSessionInternal(sendBye = false)
                                _phase.value = JamUiPhase.Error(JamErrorKind.CONNECTION_LOST, "Friend authentication failed.")
                            }
                        }
                        "AEAD_SIGNAL" -> if (pkt.toUid == localUid) {
                            peerTransports[pkt.fromUid]?.onEncryptedSignalFrame(pkt.dataB64.fromB64())
                        }
                        "AEAD_RELAY" -> if (pkt.toUid == localUid) {
                            val crypto = peerCryptos[pkt.fromUid] ?: return@runCatching
                            val dec = crypto.decryptFrame(JamCborCodec.requireBoundedAeadFrame(pkt.dataB64.fromB64()))
                            handleDecryptedControl(pkt.fromUid, dec.plaintext, fromAeadRelay = true)
                        }
                        "HOST_BYE" -> {
                            handleIncomingHostDeparture(pkt.fromUid)
                        }
                    }
                }.onFailure { err ->
                    JamLogger.w("Ignoring malformed/replayed noise signaling packet ${pkt.kind}", err)
                }
            }
        }
        roomListenJobs.add(job)
    }

    private fun createPeerTransport(
        peerId: String,
        isOfferer: Boolean,
        crypto: JamSessionCrypto,
        turnServers: List<TurnIceServer>,
        relayOnly: Boolean,
        channel: JamRoomChannel
    ) {
        val transport = WebRtcPeerTransport(
            context = appContext,
            peerId = peerId,
            isOfferer = isOfferer,
            sessionCrypto = crypto,
            iceServerSpecs = turnServers,
            relayOnly = relayOnly,
            onSendEncryptedSignal = { frameBytes ->
                scope.launch {
                    runCatching {
                        channel.send(
                            SignalingPacket(
                                kind = "AEAD_SIGNAL",
                                fromUid = localUid,
                                toUid = peerId,
                                dataB64 = frameBytes.toB64()
                            )
                        )
                    }
                }
            },
            onControlMessage = { plainBytes ->
                mainHandler.post { handleDecryptedControl(peerId, plainBytes) }
            },
            onMediaMessage = { plainBytes ->
                handleDecryptedMedia(peerId, plainBytes)
            },
            onMediaChannelOpen = {
                mainHandler.post {
                    val store = guestStreamStore
                    if (!isHostRole && store != null && _sessionState.value.modeBStreamActive && store.bufferedByteCount() == 0L) {
                        kickOffWarmUpStreamRequests(store)
                    }
                }
            },
            onConnected = { kind ->
                relayTransport.markPeerTransportConnected(peerId, kind)
                refreshConnectionStatus()
                sendHelloAndFingerprint(peerId)
            },
            onDisconnected = { reason ->
                if (directTransport?.isDirectConnected(peerId) == true) {
                    return@WebRtcPeerTransport
                }
                if (!isHostRole) {
                    if (!relayTransport.isPeerRelayed(peerId)) {
                        if (activeRoom != null && peerCryptos.containsKey(peerId)) {
                            relayTransport.forceRelayFallback(peerId)
                            refreshConnectionStatus()
                        } else {
                            _phase.value = JamUiPhase.Error(JamErrorKind.CONNECTION_LOST, "Connection lost ($reason). Rejoin with code.")
                        }
                    }
                } else {
                    if (!relayTransport.isPeerRelayed(peerId)) {
                        if (activeRoom != null && peerCryptos.containsKey(peerId) && !streamingGuestIds.contains(peerId)) {
                            relayTransport.forceRelayFallback(peerId)
                            refreshConnectionStatus()
                        } else {
                            removePeerResources(peerId)
                        }
                    }
                }
            }
        )
        peerTransports[peerId] = transport
        transport.start()

        relayTransport.scheduleIceFallback(peerId, scope) {
            if (directTransport?.isDirectConnected(peerId) == true) {
                return@scheduleIceFallback
            }
            refreshConnectionStatus()
        }
    }

    private fun resolveLocalAvatarColor(): Int {
        val prefs = appContext.getSharedPreferences("playx_preferences", android.content.Context.MODE_PRIVATE)
        val stored = prefs.getLong("profile_color_argb", 0L)
        return if (stored != 0L) stored.toInt() else 0
    }

    private fun sendHelloAndFingerprint(peerId: String) {
        ensureDirectTransport()?.sendOffersToPeer(peerId)
        val pub = runCatching { friendRepository.getPublicIdentity() }.getOrNull()
        val effectiveColor = if (localAvatarColor != 0) localAvatarColor else localUid.hashCode()
        val engineHello = sessionEngine?.buildHelloFrame()
        val basePayload = engineHello?.let {
            runCatching { JamCborCodec.decodePayload<HelloPayload>(it.payload) }.getOrNull()
        }
        val hello = JamCborCodec.encodePayload(
            HelloPayload(
                participantId = localUid,
                displayName = localDisplayName,
                avatarColor = effectiveColor,
                edPubHex = pub?.edPubHex.orEmpty(),
                xPubHex = pub?.xPubHex.orEmpty(),
                protocolMajor = basePayload?.protocolMajor ?: 1,
                protocolMinor = basePayload?.protocolMinor ?: 0,
                resumeTokenHex = basePayload?.resumeTokenHex
            )
        )
        sendEncryptedFrame(peerId, JamFrame(seq = 0L, type = JamFrameType.HELLO, sentAt = elapsedClock.elapsedRealtimeMs(), payload = hello))
        localFingerprint?.let { fp ->
            sendEncryptedFrame(
                peerId,
                JamFrame(seq = 0L, type = JamFrameType.FILE_FP, sentAt = elapsedClock.elapsedRealtimeMs(), payload = JamCborCodec.encodePayload(fp))
            )
        }
        if (activeSourcePeerId.isBlank() || activeSourcePeerId == localUid) {
            localStreamMeta?.let { meta ->
                val limitHit = activeHostStreamEnabled &&
                    streamingGuestIds.size >= MAX_STREAM_GUESTS &&
                    !streamingGuestIds.contains(peerId)
                val outMeta = if (limitHit) meta.copy(streamLimitReached = true) else meta
                sendEncryptedFrame(
                    peerId,
                    JamFrame(
                        seq = 0L,
                        type = JamFrameType.STREAM_META,
                        sentAt = elapsedClock.elapsedRealtimeMs(),
                        payload = JamCborCodec.encodePayload(outMeta)
                    )
                )
            }
        } else if (isHostRole) {
            remoteHostStreamMeta?.let { meta ->
                sendEncryptedFrame(
                    peerId,
                    JamFrame(
                        seq = 0L,
                        type = JamFrameType.STREAM_META,
                        sentAt = elapsedClock.elapsedRealtimeMs(),
                        payload = JamCborCodec.encodePayload(meta)
                    )
                )
            }
        }
    }

    private fun handleDecryptedControl(peerId: String, cborBytes: ByteArray, fromAeadRelay: Boolean = false) {
        val frame = runCatching { JamCborCodec.decodeFrame(cborBytes) }.getOrNull() ?: return
        if (fromAeadRelay && !canRelayFrameOverAeadRelay(frame.type)) {
            JamLogger.w("Refusing Mode B ${frame.type} frame over AEAD_RELAY from peer $peerId")
            return
        }
        when (frame.type) {
            JamFrameType.HELLO -> {
                val hello = JamCborCodec.decodePayload<HelloPayload>(frame.payload)
                sessionEngine?.onRemoteFrame(peerId, frame, fromAeadRelay)
                if (sessionEngine == null) return
                scope.launch {
                    val savedFriend = if (hello.edPubHex.isNotBlank()) {
                        runCatching { friendRepository.getFriendByEdPub(hello.edPubHex) }.getOrNull()
                    } else null
                    val resolvedName = savedFriend?.displayName ?: hello.displayName
                    if (!isHostRole && peerId == hostUid) {
                        guestPendingHostName = resolvedName
                        _sessionState.value = _sessionState.value.copy(hostDisplayName = resolvedName)
                        val cur = _phase.value
                        if (cur is JamUiPhase.JoiningPreview) {
                            _phase.value = cur.copy(hostName = resolvedName)
                        }
                    }
                    val initialSaveState = when {
                        savedFriend != null -> FriendSaveState.MUTUAL_SAVED
                        peerFriendSaveRequests.containsKey(peerId) -> FriendSaveState.PEER_REQUESTED
                        localFriendSaveRequests[peerId] == true -> FriendSaveState.LOCAL_REQUESTED
                        else -> FriendSaveState.NONE
                    }
                    val existing = _sessionState.value.participants.firstOrNull { it.id == peerId }
                    sessionEngine?.upsertParticipant(
                        JamParticipant(
                            id = peerId,
                            displayName = resolvedName,
                            avatarColor = hello.avatarColor,
                            isHost = existing?.isHost ?: (!isHostRole && peerId == hostUid),
                            fileMatched = existing?.fileMatched ?: false,
                            isBuffering = existing?.isBuffering ?: false,
                            catchingUp = existing?.catchingUp ?: false,
                            driftMs = existing?.driftMs ?: 0L,
                            canControl = existing?.canControl ?: false,
                            edPubHex = hello.edPubHex,
                            xPubHex = hello.xPubHex,
                            friendSaveState = initialSaveState
                        )
                    )
                }
            }
            JamFrameType.FRIEND_SAVE -> {
                val req = runCatching { JamCborCodec.decodePayload<FriendSavePayload>(frame.payload) }.getOrNull() ?: return
                peerFriendSaveRequests[peerId] = req
                if (localFriendSaveRequests[peerId] == true) {
                    scope.launch {
                        runCatching {
                            friendRepository.saveMutualFriend(req.displayName, req.edPubHex, req.xPubHex)
                        }
                        updateParticipantFriendState(peerId, FriendSaveState.MUTUAL_SAVED)
                    }
                } else {
                    updateParticipantFriendState(peerId, FriendSaveState.PEER_REQUESTED)
                }
            }
            JamFrameType.FILE_FP -> {
                val fp = JamCborCodec.decodePayload<FileFingerprintPayload>(frame.payload)
                if (!isHostRole) {
                    remoteHostFingerprint = fp
                    val curLocal = localFingerprint
                    if (curLocal != null) {
                        val res = FileFingerprintCalculator.compare(curLocal, fp)
                        _sessionState.value = _sessionState.value.copy(fileMatch = res)
                    } else {
                        evaluateGuestJoiningPreview()
                    }
                } else {
                    val localFp = localFingerprint
                    val matched = localFp != null &&
                        FileFingerprintCalculator.compare(localFp, fp) != JamFileMatchResult.MISMATCH_BLOCKED
                    val existing = _sessionState.value.participants.firstOrNull { it.id == peerId }
                    if (existing != null) {
                        sessionEngine?.upsertParticipant(existing.copy(fileMatched = matched))
                    }
                }
            }
            JamFrameType.STREAM_META -> {
                val meta = runCatching { JamCborCodec.decodePayload<StreamMetaPayload>(frame.payload) }.getOrNull() ?: return
                val sourceId = meta.sourcePeerId.ifBlank { hostUid }
                if (sourceId == localUid) return
                val prevStreamId = remoteHostStreamMeta?.streamId
                val prevLinkUrl = remoteHostStreamMeta?.externalUrl.orEmpty()
                activeHostStreamEnabled = false
                activeHostStreamId = ""
                streamingGuestIds.clear()
                readyStreamingGuestIds.clear()
                fileServer.clear()
                activeSourcePeerId = sourceId
                remoteHostStreamMeta = meta
                if (meta.externalUrl.isBlank()) {
                    activeLinkTarget = null
                }
                _sessionState.value = _sessionState.value.copy(
                    remoteStreamMeta = meta,
                    videoDurationMs = meta.durationMs.takeIf { it > 0L } ?: _sessionState.value.videoDurationMs,
                    videoTitle = meta.titleHint.ifBlank { selectedVideoTitle },
                    activeSourcePeerId = sourceId,
                    activeLinkUrl = meta.externalUrl,
                    activeLinkPlatform = meta.platformLabel
                )
                if (_phase.value is JamUiPhase.InSession || _sessionState.value.modeBStreamActive || _phase.value is JamUiPhase.FileCheckReady) {
                    if (meta.externalUrl.isNotBlank() && meta.externalUrl != prevLinkUrl) {
                        sessionEngine?.resetFollowerDriftForSwitch()
                        _sessionState.value = _sessionState.value.copy(isResolvingLink = true)
                        scope.launch {
                            runCatching {
                                val resolved = resolveLinkForJam(meta.externalUrl)
                                activeLinkTarget = resolved
                                selectedVideoUri = resolved.streamUri
                                selectedVideoTitle = resolved.title
                                _sessionState.value = _sessionState.value.copy(
                                    isResolvingLink = false,
                                    videoTitle = resolved.title,
                                    videoDurationMs = resolved.durationMs.takeIf { it > 0L } ?: meta.durationMs
                                )
                                _incomingLinkSwitch.tryEmit(resolved)
                            }.onFailure {
                                _sessionState.value = _sessionState.value.copy(isResolvingLink = false)
                            }
                        }
                    } else if (meta.streamId.isNotBlank() && meta.streamId != prevStreamId) {
                        sessionEngine?.resetFollowerDriftForSwitch()
                        prepareStreamReceiverStore(meta)?.let { target ->
                            _incomingStreamSwitch.tryEmit(target)
                        }
                    }
                } else {
                    evaluateGuestJoiningPreview()
                }
            }
            JamFrameType.REQ_CHANGE_VIDEO -> {
                if (!isHostRole) return
                val engine = sessionEngine ?: return
                if (!engine.isPeerAuthorizedForVideoChange(peerId)) return
                val rawMeta = runCatching { JamCborCodec.decodePayload<StreamMetaPayload>(frame.payload) }.getOrNull() ?: return
                val normalized = rawMeta.copy(sourcePeerId = peerId)
                if (normalized.streamId.isBlank() && normalized.externalUrl.isBlank()) return
                activeHostStreamEnabled = false
                activeHostStreamId = ""
                activeSourcePeerId = peerId
                streamingGuestIds.clear()
                readyStreamingGuestIds.clear()
                proxiedStreamRequesters.clear()
                fileServer.clear()
                localStreamMeta = null
                remoteHostStreamMeta = normalized
                engine.resetForMediaSwitch(peerId)
                val encodedMeta = JamCborCodec.encodePayload(normalized)
                for (otherId in peerCryptos.keys) {
                    if (otherId != peerId) {
                        sendEncryptedFrame(
                            otherId,
                            JamFrame(seq = 0L, type = JamFrameType.STREAM_META, sentAt = elapsedClock.elapsedRealtimeMs(), payload = encodedMeta)
                        )
                    }
                }
                _sessionState.value = _sessionState.value.copy(
                    remoteStreamMeta = normalized,
                    videoTitle = normalized.titleHint,
                    activeSourcePeerId = peerId,
                    activeLinkUrl = normalized.externalUrl,
                    activeLinkPlatform = normalized.platformLabel
                )
                if (normalized.externalUrl.isNotBlank()) {
                    scope.launch {
                        runCatching {
                            val resolved = resolveLinkForJam(normalized.externalUrl)
                            activeLinkTarget = resolved
                            selectedVideoUri = resolved.streamUri
                            selectedVideoTitle = resolved.title
                            if (_phase.value is JamUiPhase.InSession) {
                                _incomingLinkSwitch.tryEmit(resolved)
                            }
                        }
                    }
                } else {
                    prepareStreamReceiverStore(normalized)?.let { target ->
                        if (_phase.value is JamUiPhase.InSession) {
                            _incomingStreamSwitch.tryEmit(target)
                        }
                    }
                }
            }
            JamFrameType.STREAM_READY -> {
                val ready = runCatching { JamCborCodec.decodePayload<StreamReadyPayload>(frame.payload) }.getOrNull() ?: return
                if (isHostRole) {
                    if (ready.ready) {
                        readyStreamingGuestIds.add(peerId)
                    } else {
                        readyStreamingGuestIds.remove(peerId)
                    }
                    updateHostReadinessLabel()
                } else if (!ready.ready && selectedVideoUri?.scheme == "gxstream") {
                    endSessionInternal(sendBye = false)
                    _phase.value = JamUiPhase.Error(
                        JamErrorKind.ROOM_FULL,
                        "Host stream limit reached (4 streaming guests max). Join with your own copy of the movie."
                    )
                }
            }
            JamFrameType.SUBTITLE_SHARE -> {
                val sub = runCatching { JamCborCodec.decodePayload<SubtitleSharePayload>(frame.payload) }.getOrNull() ?: return
                if (sub.content.toByteArray(Charsets.UTF_8).size <= MAX_SUBTITLE_BYTES) {
                    _sessionState.value = _sessionState.value.copy(sharedSubtitleOffer = sub)
                    _incomingSubtitle.tryEmit(sub)
                    if (isHostRole) {
                        for (otherId in peerCryptos.keys) {
                            if (otherId != peerId) {
                                sendEncryptedFrame(
                                    otherId,
                                    JamFrame(seq = 0L, type = JamFrameType.SUBTITLE_SHARE, sentAt = elapsedClock.elapsedRealtimeMs(), payload = frame.payload)
                                )
                            }
                        }
                    }
                }
            }
            JamFrameType.DIRECT_OFFER -> {
                if (!isDirectTransportAllowed(activeRelayOnly)) return
                val offer = runCatching { JamCborCodec.decodePayload<DirectOfferPayload>(frame.payload) }.getOrNull() ?: return
                ensureDirectTransport()?.onDirectOfferReceived(peerId, offer, isHostRole)
            }
            JamFrameType.UDP_OFFER -> {
                if (!isDirectTransportAllowed(activeRelayOnly)) return
                val offer = runCatching { JamCborCodec.decodePayload<UdpOfferPayload>(frame.payload) }.getOrNull() ?: return
                ensureDirectTransport()?.onUdpOfferReceived(peerId, offer)
            }
            JamFrameType.STREAM_REQ, JamFrameType.STREAM_DATA -> {
                handleDecryptedMedia(peerId, cborBytes)
            }
            JamFrameType.BYE -> {
                if (!isHostRole && peerId == hostUid) {
                    handleIncomingHostDeparture(peerId)
                } else {
                    removePeerResources(peerId)
                }
            }
            else -> sessionEngine?.onRemoteFrame(peerId, frame, fromAeadRelay)
        }
    }

    private fun handleDecryptedMedia(peerId: String, cborBytes: ByteArray) {
        val frame = runCatching { JamCborCodec.decodeFrame(cborBytes) }.getOrNull() ?: return
        when (frame.type) {
            JamFrameType.STREAM_REQ -> {
                val req = runCatching { JamCborCodec.decodePayload<StreamChunkReqPayload>(frame.payload) }.getOrNull() ?: return
                if (isHostRole && activeSourcePeerId.isNotBlank() && activeSourcePeerId != localUid) {
                    val remoteMeta = remoteHostStreamMeta ?: return
                    if (req.streamId != remoteMeta.streamId) return
                    val cached = guestStreamStore?.getCachedChunk(req.offsetBytes)
                    if (cached != null) {
                        val endOff = req.offsetBytes + cached.size.toLong()
                        val eof = remoteMeta.fileSizeBytes in 1L..endOff
                        val chunkFrame = JamFrame(
                            seq = 0L,
                            type = JamFrameType.STREAM_DATA,
                            sentAt = elapsedClock.elapsedRealtimeMs(),
                            payload = JamCborCodec.encodePayload(
                                StreamChunkDataPayload(req.streamId, req.offsetBytes, cached, eof)
                            )
                        )
                        sendMediaFrame(peerId, chunkFrame)
                    } else {
                        proxiedStreamRequesters
                            .computeIfAbsent(req.offsetBytes) { ConcurrentHashMap.newKeySet() }
                            .add(peerId)
                        sendMediaFrame(activeSourcePeerId, frame)
                    }
                    return
                }
                if (!activeHostStreamEnabled && activeSourcePeerId != localUid) return
                val streamId = activeHostStreamId
                if (streamId.isBlank() || req.streamId != streamId) return
                if (!streamingGuestIds.contains(peerId)) {
                    if (streamingGuestIds.size >= MAX_STREAM_GUESTS) {
                        mainHandler.post {
                            sendEncryptedFrame(
                                peerId,
                                JamFrame(
                                    seq = 0L,
                                    type = JamFrameType.STREAM_READY,
                                    sentAt = elapsedClock.elapsedRealtimeMs(),
                                    payload = JamCborCodec.encodePayload(
                                        StreamReadyPayload(
                                            streamId = streamId,
                                            bufferedBytes = 0L,
                                            bufferedMs = 0L,
                                            ready = false
                                        )
                                    )
                                )
                            )
                        }
                        return
                    }
                    streamingGuestIds.add(peerId)
                    mainHandler.post {
                        if (!hostServingLocksActive) {
                            hostServingLocksActive = true
                            onHostServingLocksChanged?.invoke(true)
                        }
                        updateHostReadinessLabel()
                    }
                }
                fileServer.enqueueRequest(peerId, req)
                ensureHostServingLoop()
            }
            JamFrameType.STREAM_DATA -> {
                val chunk = runCatching { JamCborCodec.decodePayload<StreamChunkDataPayload>(frame.payload) }.getOrNull() ?: return
                val store = guestStreamStore ?: return
                store.onChunkReceived(chunk)
                if (isHostRole) {
                    val waiters = proxiedStreamRequesters.remove(chunk.offsetBytes)
                    if (waiters != null) {
                        for (waiterId in waiters) {
                            sendMediaFrame(waiterId, frame)
                        }
                    }
                }
                val buffered = store.bufferedByteCount()
                val meta = remoteHostStreamMeta
                val targetBytes = if (meta != null) {
                    ((meta.bitrateBps.coerceAtLeast(800_000L) / 8L) * 10L)
                        .coerceIn(1024L * 1024L, 8L * 1024L * 1024L)
                        .coerceAtMost(meta.fileSizeBytes.coerceAtLeast(1L))
                } else {
                    1024L * 1024L
                }
                val becameReady = !isHostRole && !guestReadySent && (buffered >= targetBytes || chunk.eof)
                mainHandler.post {
                    _sessionState.value = _sessionState.value.copy(
                        streamProgressBytes = buffered,
                        readinessLabel = if (isHostRole || becameReady || guestReadySent) "" else "Buffering stream…"
                    )
                    if (becameReady && !guestReadySent) {
                        guestReadySent = true
                        val estMs = if (meta != null && meta.bitrateBps > 0L) {
                            (buffered * 8L * 1000L) / meta.bitrateBps
                        } else 10_000L
                        sendFrameToHost(
                            JamFrameType.STREAM_READY,
                            JamCborCodec.encodePayload(
                                StreamReadyPayload(
                                    streamId = meta?.streamId.orEmpty(),
                                    bufferedBytes = buffered,
                                    bufferedMs = estMs,
                                    ready = true
                                )
                            )
                        )
                    }
                }
            }
            else -> Unit
        }
    }

    private fun ensureHostServingLoop() {
        if (servingJob?.isActive == true) return
        servingJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                val next = fileServer.nextEligibleRequest { pid ->
                    when {
                        directTransport?.isDirectConnected(pid) == true -> 0L
                        peerTransports[pid]?.isMediaChannelOpen() == true -> peerTransports[pid]?.mediaBufferedAmount() ?: 0L
                        else -> 0L
                    }
                }
                if (next == null) {
                    if (!fileServer.hasPendingRequests()) break
                    delay(4L)
                    continue
                }
                val (pid, chunkReq) = next
                val hostUri = selectedVideoUri ?: break
                val chunk = readHostVideoChunk(
                    appContext,
                    hostUri,
                    chunkReq.streamId,
                    chunkReq.offsetBytes,
                    chunkReq.lengthBytes,
                    expectedStreamId = activeHostStreamId
                ) ?: continue
                val frame = JamFrame(
                    seq = 0L,
                    type = JamFrameType.STREAM_DATA,
                    sentAt = elapsedClock.elapsedRealtimeMs(),
                    payload = JamCborCodec.encodePayload(chunk)
                )
                if (sendMediaFrame(pid, frame)) {
                    fileServer.recordBytesSent(chunk.data.size, elapsedClock.elapsedRealtimeMs())
                    val measuredBps = fileServer.measuredUploadBps
                    val meta = localStreamMeta
                    val activeCount = streamingGuestIds.size.coerceAtLeast(1)
                    if (measuredBps > 0L && meta != null && meta.bitrateBps > 0L) {
                        val warning = if (meta.bitrateBps * activeCount > measuredBps) {
                            "Your upload may be too slow for $activeCount ${if (activeCount == 1) "person" else "people"} at this quality. Expect buffering."
                        } else ""
                        if (_sessionState.value.bandwidthWarning != warning) {
                            mainHandler.post {
                                _sessionState.value = _sessionState.value.copy(bandwidthWarning = warning)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun updateHostReadinessLabel() {
        if (!isHostRole) return
        val total = streamingGuestIds.size
        val readyCount = readyStreamingGuestIds.count { it in streamingGuestIds }
        val label = if (total > 0 && readyCount < total) {
            "Getting everyone ready… ($readyCount/$total)"
        } else ""
        if (_sessionState.value.readinessLabel != label) {
            _sessionState.value = _sessionState.value.copy(readinessLabel = label)
        }
    }

    private fun evaluateGuestJoiningPreview() {
        val cur = _phase.value
        if (cur !is JamUiPhase.Connecting && cur !is JamUiPhase.JoiningPreview) return
        val fp = remoteHostFingerprint
        val meta = remoteHostStreamMeta
        if (fp == null && meta == null) return

        guestMatchJob?.cancel()
        guestMatchJob = scope.launch {
            val match = if (cachedLocalMatchUri != null) {
                cachedLocalMatchUri!! to (cachedLocalMatchTitle ?: "Local Copy")
            } else if (fp != null) {
                withContext(Dispatchers.IO) {
                    FileFingerprintCalculator.findLocalMatchByFingerprint(appContext, fp)
                }?.also { (uri, title) ->
                    cachedLocalMatchUri = uri
                    cachedLocalMatchTitle = title
                    localFingerprint = fp
                }
            } else null

            val latestCur = _phase.value
            if (latestCur !is JamUiPhase.Connecting && latestCur !is JamUiPhase.JoiningPreview) return@launch

            val posterBytes = meta?.posterWebpB64?.takeIf { it.isNotBlank() }?.let { b64 ->
                runCatching { Base64.decode(b64, Base64.NO_WRAP) }.getOrNull()
            }
            val latestMeta = remoteHostStreamMeta
            val hasStreamMeta = latestMeta?.streamId?.isNotBlank() == true
            val relayBlocked = isHostPathAeadRelayOnly(hostUid)
            val streamSupported = hasStreamMeta && !relayBlocked
            val settings = settingsRepo.settings.value
            val preview = JamUiPhase.JoiningPreview(
                hostName = _sessionState.value.hostDisplayName.ifBlank { guestPendingHostName },
                movieTitle = latestMeta?.titleHint?.ifBlank { "Shared Movie" } ?: "Shared Movie",
                durationMs = latestMeta?.durationMs?.takeIf { it > 0L } ?: fp?.durationMs ?: 0L,
                resolutionLabel = latestMeta?.resolutionLabel?.ifBlank { "HD" } ?: "HD",
                fileSizeBytes = latestMeta?.fileSizeBytes?.takeIf { it > 0L } ?: fp?.sizeBytes ?: 0L,
                posterBytes = posterBytes,
                matchedLocalUri = match?.first,
                matchedLocalTitle = match?.second,
                streamSupported = streamSupported,
                streamBlockedReason = if (hasStreamMeta && relayBlocked && latestMeta?.externalUrl.isNullOrBlank()) AEAD_RELAY_STREAM_BLOCKED_MESSAGE else null,
                streamLimitReached = latestMeta?.streamLimitReached == true,
                isOnWifi = hasWifiConnection(),
                autoStreamOnWifi = settings.jamAutoStreamOnWifi,
                externalUrl = latestMeta?.externalUrl.orEmpty(),
                platformLabel = latestMeta?.platformLabel.orEmpty()
            )
            _phase.value = preview
        }
    }

    private fun removePeerResources(peerId: String) {
        directTransport?.removePeer(peerId)
        directLabels.remove(peerId)
        relayTransport.removePeer(peerId)
        peerTransports.remove(peerId)?.close()
        peerCryptos.remove(peerId)
        peerChannels.remove(peerId)
        streamingGuestIds.remove(peerId)
        readyStreamingGuestIds.remove(peerId)
        fileServer.removePeer(peerId)
        if (streamingGuestIds.isEmpty() && hostServingLocksActive) {
            hostServingLocksActive = false
            onHostServingLocksChanged?.invoke(false)
        }
        updateHostReadinessLabel()
        sessionEngine?.removeParticipant(peerId)
        _sessionState.value = _sessionState.value.copy(
            safetyWords = if (isHostRole) {
                peerCryptos.values.firstOrNull()?.safetyWords() ?: emptyList()
            } else {
                _sessionState.value.safetyWords
            }
        )
        refreshConnectionStatus()
    }

    private fun refreshHostSafetyWordsOnPeerJoin(crypto: JamSessionCrypto) {
        if (peerCryptos.size == 1 || _sessionState.value.safetyWords.isEmpty()) {
            _sessionState.value = _sessionState.value.copy(safetyWords = crypto.safetyWords())
        }
    }

    private fun sendMediaFrame(peerId: String, frame: JamFrame): Boolean {
        if (directTransport?.sendFrame(peerId, frame) == true) {
            return true
        }
        if (relayTransport.isPeerRelayed(peerId)) {
            return false
        }
        val bytes = JamCborCodec.encodeFrame(frame)
        return peerTransports[peerId]?.sendMediaPlaintext(bytes) == true
    }

    private fun sendFrameToHost(type: JamFrameType, payload: ByteArray) {
        if (hostUid.isBlank()) return
        sendEncryptedFrame(hostUid, JamFrame(seq = 0L, type = type, sentAt = elapsedClock.elapsedRealtimeMs(), payload = payload))
    }

    private fun sendEncryptedFrame(peerId: String, frame: JamFrame) {
        if (!canRelayFrameOverAeadRelay(frame.type)) {
            sendMediaFrame(peerId, frame)
            return
        }
        if (frame.type != JamFrameType.DIRECT_OFFER && frame.type != JamFrameType.UDP_OFFER) {
            if (directTransport?.isDirectConnected(peerId) == true && directTransport?.sendFrame(peerId, frame) == true) {
                return
            }
        }
        val bytes = JamCborCodec.encodeFrame(frame)
        val useRelay = relayTransport.isPeerRelayed(peerId)
        if (!useRelay) {
            val sent = peerTransports[peerId]?.sendControlPlaintext(bytes) == true
            if (sent) return
        }
        val crypto = peerCryptos[peerId] ?: return
        val channel = peerChannels[peerId] ?: activeRoom ?: return
        relayTransport.sendEncryptedFrame(scope, channel, crypto, localUid, peerId, bytes)
    }

    private fun startCountdown(totalSeconds: Int) {
        countdownJob?.cancel()
        countdownJob = scope.launch {
            var remaining = totalSeconds
            while (remaining > 0) {
                delay(1000L)
                remaining--
                val cur = _phase.value
                if (cur is JamUiPhase.HostingLobby) {
                    _phase.value = cur.copy(remainingSec = remaining)
                }
                _sessionState.value.activeInvite?.let { inv ->
                    _sessionState.value = _sessionState.value.copy(
                        activeInvite = inv.copy(remainingSec = remaining)
                    )
                }
                if (_phase.value !is JamUiPhase.HostingLobby && _phase.value != JamUiPhase.InSession) {
                    break
                }
            }
            if (_phase.value is JamUiPhase.HostingLobby && peerCryptos.isEmpty()) {
                endSessionInternal(sendBye = false)
                _phase.value = JamUiPhase.Error(JamErrorKind.EXPIRED_CODE, "Jam code expired after 10 minutes.")
            }
        }
    }

    private fun startEngineTicker() {
        if (tickJob?.isActive == true) return
        tickJob = scope.launch {
            while (true) {
                delay(50L)
                sessionEngine?.onTick()
            }
        }
    }

    private fun handleIncomingHostDeparture(oldHostId: String) {
        if (isHostRole) return
        val engine = sessionEngine
        if (engine == null) {
            val capture = _sessionState.value.participants.count { it.id != localUid && it.edPubHex.isNotBlank() } > 0
            endSessionInternal(sendBye = false, captureSummary = capture)
            _phase.value = JamUiPhase.Error(JamErrorKind.PEER_LEFT, "Host ended the Jam.")
            return
        }
        val departingId = oldHostId.ifBlank { hostUid }
        directTransport?.removePeer(departingId)
        directLabels.remove(departingId)
        relayTransport.removePeer(departingId)
        peerTransports.remove(departingId)?.close()
        peerCryptos.remove(departingId)
        peerChannels.remove(departingId)
        streamingGuestIds.remove(departingId)
        readyStreamingGuestIds.remove(departingId)
        fileServer.removePeer(departingId)
        engine.onHostLeft()
    }

    private fun ensureNetworkCallbackRegistered() {
        if (networkCallback != null) return
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) {
                mainHandler.post {
                    if (sessionEngine != null && !hasInternet()) {
                        networkLostDuringSession = true
                        sessionEngine?.onNetworkDisconnected()
                    }
                }
            }

            override fun onAvailable(network: Network) {
                mainHandler.post {
                    if (networkLostDuringSession && sessionEngine != null) {
                        networkLostDuringSession = false
                        val kind = relayTransport.overallConnectionKind(activeRelayOnly)
                        sessionEngine?.onNetworkReconnected(kind)
                        refreshConnectionStatus()
                        scope.launch {
                            activeRooms.forEach { ch -> runCatching { ch.subscribe() } }
                        }
                    }
                }
            }
        }
        runCatching {
            cm.registerDefaultNetworkCallback(cb)
            networkCallback = cb
        }
    }

    private fun unregisterNetworkCallback() {
        val cb = networkCallback ?: return
        networkCallback = null
        networkLostDuringSession = false
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        runCatching { cm.unregisterNetworkCallback(cb) }
    }

    private fun endSessionInternal(sendBye: Boolean, captureSummary: Boolean = false) {
        if (captureSummary) {
            val remoteParticipants = _sessionState.value.participants.filter {
                it.id != localUid && it.edPubHex.isNotBlank()
            }
            if (remoteParticipants.isNotEmpty()) {
                _sessionSummary.value = JamSessionSummary(
                    movieTitle = selectedVideoTitle.ifBlank { "GX Jam" },
                    endReason = if (sendBye) "You left the Jam" else "Host ended the Jam",
                    participants = remoteParticipants
                )
            }
        }
        if (sendBye) {
            val bye = JamFrame(seq = 0L, type = JamFrameType.BYE, sentAt = elapsedClock.elapsedRealtimeMs())
            for (peerId in peerCryptos.keys) {
                sendEncryptedFrame(peerId, bye)
            }
            if (isHostRole) {
                val channelsSnapshot = activeRooms.toList()
                scope.launch {
                    channelsSnapshot.forEach { ch ->
                        runCatching { ch.send(SignalingPacket(kind = "HOST_BYE", fromUid = localUid)) }
                    }
                }
            }
        }
        countdownJob?.cancel()
        tickJob?.cancel()
        unregisterNetworkCallback()
        servingJob?.cancel()
        servingJob = null
        cancelTranscodeHandle?.invoke()
        cancelTranscodeHandle = null
        JamTranscoder.cleanupStaleFiles(appContext)
        friendInviteTimeoutJob?.cancel()
        friendInviteTimeoutJob = null
        guestMatchJob?.cancel()
        guestMatchJob = null
        relayTransport.clear()
        roomListenJobs.forEach { it.cancel() }
        roomListenJobs.clear()
        val channelsToClose = activeRooms.toList()
        activeRooms.clear()
        activeRoom = null
        if (channelsToClose.isNotEmpty()) {
            scope.launch {
                channelsToClose.forEach { ch -> runCatching { ch.close() } }
            }
        }
        for (t in peerTransports.values) t.close()
        peerTransports.clear()
        directTransport?.close()
        directTransport = null
        directLabels.clear()
        guestHandshakeReplySeen = false
        peerCryptos.clear()
        peerChannels.clear()
        pendingHostPakes.clear()
        channelSecretsByNameplate.clear()
        lockedNameplates.clear()
        peerFailureReported.clear()
        expectedNoiseFriendsByNameplate.clear()
        pendingInvitedFriendsByEdPub.clear()
        localFriendSaveRequests.clear()
        peerFriendSaveRequests.clear()
        streamingGuestIds.clear()
        readyStreamingGuestIds.clear()
        proxiedStreamRequesters.clear()
        fileServer.clear()
        if (hostServingLocksActive) {
            hostServingLocksActive = false
            onHostServingLocksChanged?.invoke(false)
        }
        guestReadySent = false
        guestPendingHostName = "Host"
        cachedLocalMatchUri = null
        cachedLocalMatchTitle = null
        guestPake = null
        guestNoiseKk = null
        sessionEngine = null
        remoteHostFingerprint = null
        activeHostStreamEnabled = false
        activeHostStreamId = ""
        activeSourcePeerId = ""
        localStreamMeta = null
        remoteHostStreamMeta = null
        activeLinkTarget = null
        guestStreamStore?.close()
        guestStreamStore = null
        cacheManager.releaseAndWipe()
        queueLocalUris.clear()
        _chatMessages.value = emptyList()
        _floatingReactions.value = emptyList()
        _sessionState.value = JamSessionState()
        onNotificationUpdate?.invoke(null)
        onSessionEndedCallback?.invoke()
    }

    private fun mapNetworkError(err: Throwable): JamUiPhase.Error {
        return when (err) {
            is SupabaseException -> when (err.statusCode) {
                404, 410 -> JamUiPhase.Error(JamErrorKind.EXPIRED_CODE, "Code not found or expired.")
                409 -> JamUiPhase.Error(JamErrorKind.ROOM_FULL, "This Jam room is full (8 people max).")
                423 -> JamUiPhase.Error(JamErrorKind.WRONG_CODE, "Code locked after 3 wrong attempts.")
                else -> JamUiPhase.Error(JamErrorKind.CONNECTION_LOST, err.message ?: "Signaling failed.")
            }
            else -> JamUiPhase.Error(JamErrorKind.CONNECTION_LOST, err.message ?: "Unable to connect.")
        }
    }
}

data class JamPlaybackRequests(
    val onPlay: () -> Unit,
    val onPause: () -> Unit,
    val onSeek: (Long) -> Unit,
    val onRate: (Float) -> Unit,
    val onBuffering: (Boolean) -> Unit
)
