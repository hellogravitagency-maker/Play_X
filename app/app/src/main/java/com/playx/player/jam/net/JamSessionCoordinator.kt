package com.playx.player.jam.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.playx.player.jam.crypto.CryptoException
import com.playx.player.jam.crypto.JamCrypto
import com.playx.player.jam.crypto.JamRole
import com.playx.player.jam.crypto.JamSessionCrypto
import com.playx.player.jam.crypto.NoiseKkSession
import com.playx.player.jam.crypto.Spake2Session
import com.playx.player.jam.crypto.hexToByteArray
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
import com.playx.player.jam.domain.JamParticipant
import com.playx.player.jam.domain.JamPlaybackPort
import com.playx.player.jam.domain.JamSessionState
import com.playx.player.jam.domain.JamTransportPort
import com.playx.player.jam.domain.PendingFriendInvite
import com.playx.player.jam.domain.SealedFriendInvitePayload
import com.playx.player.jam.domain.StreamChunkDataPayload
import com.playx.player.jam.domain.StreamChunkReqPayload
import com.playx.player.jam.domain.StreamMetaPayload
import com.playx.player.jam.friends.FriendEntity
import com.playx.player.jam.friends.FriendRepository
import com.playx.player.jam.player.FileFingerprintCalculator
import com.playx.player.jam.player.HostStreamChunkStore
import com.playx.player.jam.player.HostStreamDataSourceFactory
import com.playx.player.jam.player.readHostVideoChunk
import com.playx.player.jam.sync.SessionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

sealed class JamUiPhase {
    data object Idle : JamUiPhase()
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
    val friendRepository: FriendRepository by lazy { FriendRepository(appContext) }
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

    private var localUid: String = ""
    private var localDisplayName: String = "You"
    private var activeRoom: JamRoomChannel? = null
    private val activeRooms = CopyOnWriteArrayList<JamRoomChannel>()
    private val roomListenJobs = CopyOnWriteArrayList<Job>()
    private var countdownJob: Job? = null
    private var tickJob: Job? = null
    private val relayTransport = RelayTransport()

    private var activeNameplate: String = ""
    private var activeSecret: String = ""
    private var hostUid: String = ""
    private var isHostRole: Boolean = false
    private var activeRelayOnly: Boolean = false
    private var cachedTurnServers: List<TurnIceServer> = emptyList()

    private val pendingHostPakes = ConcurrentHashMap<String, Pair<String, Spake2Session>>() // peerUid -> (nameplate, secret) -> session
    private val channelSecretsByNameplate = ConcurrentHashMap<String, String>()
    private val expectedNoiseFriendsByNameplate = ConcurrentHashMap<String, FriendEntity>()
    private var guestPake: Spake2Session? = null
    private var guestNoiseKk: NoiseKkSession? = null
    private val peerCryptos = ConcurrentHashMap<String, JamSessionCrypto>()
    private val peerTransports = ConcurrentHashMap<String, WebRtcPeerTransport>()
    private val peerChannels = ConcurrentHashMap<String, JamRoomChannel>()
    private val localFriendSaveRequests = ConcurrentHashMap<String, Boolean>()
    private val peerFriendSaveRequests = ConcurrentHashMap<String, FriendSavePayload>()

    private var localFingerprint: FileFingerprintPayload? = null
    private var remoteHostFingerprint: FileFingerprintPayload? = null
    private var selectedVideoUri: Uri? = null
    private var selectedVideoTitle: String = ""
    private var activeHostStreamEnabled: Boolean = false
    private var activeHostStreamId: String = ""
    private var localStreamMeta: StreamMetaPayload? = null
    private var remoteHostStreamMeta: StreamMetaPayload? = null
    private var guestStreamStore: HostStreamChunkStore? = null

    private var playbackPort: JamPlaybackPort? = null
    private var sessionEngine: SessionEngine? = null
    private var onSessionEndedCallback: (() -> Unit)? = null
    private var onNotificationUpdate: ((Int?) -> Unit)? = null

    private val elapsedClock = object : JamClock {
        override fun elapsedRealtimeMs(): Long = SystemClock.elapsedRealtime()
    }

    fun attachPlaybackHooks(
        port: JamPlaybackPort,
        onNotificationCountChanged: (Int?) -> Unit,
        onSessionEnded: () -> Unit
    ) {
        playbackPort = port
        onNotificationUpdate = onNotificationCountChanged
        onSessionEndedCallback = onSessionEnded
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

    fun startHosting(
        displayName: String,
        videoUri: Uri,
        videoTitle: String,
        durationHintMs: Long = 0L,
        relayOnly: Boolean = false,
        hostStreamEnabled: Boolean = false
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
        selectedVideoUri = videoUri
        selectedVideoTitle = videoTitle
        _phase.value = JamUiPhase.CreatingRoom

        scope.launch {
            runCatching {
                val computedFp = FileFingerprintCalculator.compute(appContext, videoUri, durationHintMs)
                localFingerprint = computedFp
                if (hostStreamEnabled) {
                    val streamId = computedFp.sha256Hex.take(16).ifBlank { "stream-${computedFp.sizeBytes}" }
                    activeHostStreamId = streamId
                    val mime = appContext.contentResolver.getType(videoUri)?.ifBlank { "video/mp4" } ?: "video/mp4"
                    localStreamMeta = StreamMetaPayload(
                        streamId = streamId,
                        fileSizeBytes = computedFp.sizeBytes,
                        chunkSizeBytes = HostStreamChunkStore.DEFAULT_CHUNK_BYTES,
                        mimeType = mime,
                        durationMs = computedFp.durationMs,
                        titleHint = videoTitle
                    )
                }
                localUid = signaling.ensureSignedIn()
                hostUid = localUid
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
                val inviteInfo = JamInviteCodeInfo(
                    nameplate = activeNameplate,
                    formattedCode = formatted,
                    deepLinkUri = deepLink,
                    remainingSec = alloc.ttlSeconds
                )
                _sessionState.value = JamSessionState(
                    active = true,
                    isHost = true,
                    nameplate = activeNameplate,
                    fullCode = "$activeNameplate-${activeSecret.substring(0, 4)}-${activeSecret.substring(4, 8)}",
                    connectionKind = if (relayOnly) JamConnectionKind.TURN else JamConnectionKind.DIRECT,
                    relayOnly = relayOnly,
                    controlMode = JamControlMode.EVERYONE,
                    fileMatch = JamFileMatchResult.MATCH_EXACT,
                    participants = listOf(
                        JamParticipant(localUid, localDisplayName, 0, isHost = true, fileMatched = true)
                    ),
                    activeInvite = inviteInfo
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
                    relayOnly = relayOnly
                )

                listenGuestChannel(channel, pake, turnServers, relayOnly)
                channel.subscribe()

                channel.send(
                    SignalingPacket(
                        kind = "PAKE_HELLO",
                        fromUid = localUid,
                        toUid = hostUid,
                        dataB64 = pake.outboundMessage().toB64()
                    )
                )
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

    fun startModeBStream(): Pair<Uri, String>? {
        val meta = remoteHostStreamMeta ?: return null
        guestStreamStore?.close()
        val store = HostStreamChunkStore(
            streamId = meta.streamId,
            fileSizeBytes = meta.fileSizeBytes,
            chunkSizeBytes = meta.chunkSizeBytes.coerceIn(1024, HostStreamChunkStore.DEFAULT_CHUNK_BYTES)
        )
        guestStreamStore = store
        val streamUri = Uri.parse("gxstream://${meta.streamId}")
        val title = meta.titleHint.ifBlank { "Host Stream" }
        selectedVideoUri = streamUri
        selectedVideoTitle = title
        _sessionState.value = _sessionState.value.copy(
            fileMatch = JamFileMatchResult.MATCH_EXACT,
            streamProgressBytes = 0L,
            modeBStreamActive = true
        )
        sendFrameToHost(
            JamFrameType.STREAM_REQ,
            JamCborCodec.encodePayload(
                StreamChunkReqPayload(
                    streamId = meta.streamId,
                    offsetBytes = 0L,
                    lengthBytes = store.chunkSizeBytes
                )
            )
        )
        return enterPlayerInSession()
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun createModeBDataSourceFactory(): androidx.media3.datasource.DataSource.Factory? {
        val store = guestStreamStore ?: return null
        return HostStreamDataSourceFactory(store) { offsetBytes, lengthBytes ->
            mainHandler.post {
                sendFrameToHost(
                    JamFrameType.STREAM_REQ,
                    JamCborCodec.encodePayload(
                        StreamChunkReqPayload(
                            streamId = store.streamId,
                            offsetBytes = offsetBytes,
                            lengthBytes = lengthBytes
                        )
                    )
                )
            }
        }
    }

    fun setControlMode(mode: JamControlMode) {
        sessionEngine?.setControlMode(mode)
    }

    fun sendChatMessage(text: String) {
        sessionEngine?.sendChat(text)
    }

    fun sendReaction(symbol: String) {
        sessionEngine?.sendReaction(symbol)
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

    fun inviteFriend(
        friend: FriendEntity,
        displayName: String,
        videoUri: Uri,
        videoTitle: String,
        durationHintMs: Long = 0L,
        relayOnly: Boolean = false,
        hostStreamEnabled: Boolean = false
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
        if (friend.blocked) return

        endSessionInternal(sendBye = false)
        isHostRole = true
        activeRelayOnly = relayOnly
        activeHostStreamEnabled = hostStreamEnabled
        localDisplayName = displayName.ifBlank { "Host" }
        selectedVideoUri = videoUri
        selectedVideoTitle = videoTitle
        _phase.value = JamUiPhase.CreatingRoom

        scope.launch {
            runCatching {
                val computedFp = FileFingerprintCalculator.compute(appContext, videoUri, durationHintMs)
                localFingerprint = computedFp
                if (hostStreamEnabled) {
                    val streamId = computedFp.sha256Hex.take(16).ifBlank { "stream-${computedFp.sizeBytes}" }
                    activeHostStreamId = streamId
                    val mime = appContext.contentResolver.getType(videoUri)?.ifBlank { "video/mp4" } ?: "video/mp4"
                    localStreamMeta = StreamMetaPayload(
                        streamId = streamId,
                        fileSizeBytes = computedFp.sizeBytes,
                        chunkSizeBytes = HostStreamChunkStore.DEFAULT_CHUNK_BYTES,
                        mimeType = mime,
                        durationMs = computedFp.durationMs,
                        titleHint = videoTitle
                    )
                }
                localUid = signaling.ensureSignedIn()
                hostUid = localUid
                val alloc = signaling.allocateNameplate()
                activeNameplate = alloc.nameplate
                activeSecret = JamCrypto.newCodeSecret()
                channelSecretsByNameplate[activeNameplate] = activeSecret
                expectedNoiseFriendsByNameplate[activeNameplate] = friend

                val myId = friendRepository.identityStore.getOrCreateIdentity()
                val myPub = friendRepository.getPublicIdentity()
                val invitePayload = JamCborCodec.encodePayload(
                    SealedFriendInvitePayload(
                        nameplate = activeNameplate,
                        hostUid = localUid,
                        hostEdPubHex = myPub.edPubHex,
                        hostXPubHex = myPub.xPubHex,
                        hostName = localDisplayName,
                        videoTitle = videoTitle
                    )
                )
                val sealed = JamCrypto.sealFriendInvite(
                    inviterEdPriv = myId.edPriv,
                    receiverXPub = friend.xPubHex.hexToByteArray(),
                    payload = invitePayload
                )
                signaling.sendInvite(friend.mailboxId, sealed.toB64())

                val formatted = "${activeNameplate} · FRIEND INVITE"
                val deepLink = "gxplayer://jam#$activeNameplate-${activeSecret.substring(0, 4)}-${activeSecret.substring(4, 8)}"
                val turnServers = runCatching { signaling.fetchTurnCredentials().iceServers }.getOrDefault(emptyList())
                cachedTurnServers = turnServers

                val channel = signaling.openRoomChannel(activeNameplate)
                activeRoom = channel
                activeRooms.add(channel)
                setupEngine(isHost = true)
                _sessionState.value = JamSessionState(
                    active = true,
                    isHost = true,
                    nameplate = activeNameplate,
                    fullCode = "$activeNameplate-${activeSecret.substring(0, 4)}-${activeSecret.substring(4, 8)}",
                    connectionKind = if (relayOnly) JamConnectionKind.TURN else JamConnectionKind.DIRECT,
                    relayOnly = relayOnly,
                    controlMode = JamControlMode.EVERYONE,
                    fileMatch = JamFileMatchResult.MATCH_EXACT,
                    participants = listOf(
                        JamParticipant(localUid, localDisplayName, 0, isHost = true, fileMatched = true)
                    ),
                    activeInvite = JamInviteCodeInfo(activeNameplate, formatted, deepLink, alloc.ttlSeconds)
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
                JamLogger.w("Failed to send friend invite", err)
                _phase.value = mapNetworkError(err)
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
        activeNameplate = invite.nameplate
        hostUid = invite.hostUid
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
                    relayOnly = relayOnly
                )

                listenGuestNoiseChannel(channel, noise, turnServers, relayOnly)
                channel.subscribe()
                channel.send(
                    SignalingPacket(
                        kind = "NOISE_KK_1",
                        fromUid = localUid,
                        toUid = hostUid,
                        dataB64 = msg1.toB64()
                    )
                )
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
        endSessionInternal(sendBye = true)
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

        sessionEngine = SessionEngine(
            isHost = isHost,
            localParticipantId = localUid,
            localDisplayName = localDisplayName,
            clock = elapsedClock,
            playback = port,
            transport = transport,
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
            }
        ) { snap ->
            _sessionState.value = _sessionState.value.copy(
                roomPlaying = snap.roomPlaying,
                roomRate = snap.roomRate,
                controlMode = snap.controlMode,
                waitingForName = snap.waitingForName,
                driftMs = snap.driftMs,
                rttMs = snap.rttMs,
                participants = snap.participants
            )
            onNotificationUpdate?.invoke(snap.participants.size.coerceAtLeast(1))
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
                when (pkt.kind) {
                    "PAKE_HELLO" -> {
                        if (peerCryptos.size >= SessionEngine.MAX_GUESTS) {
                            channel.send(
                                SignalingPacket(
                                    kind = "ROOM_FULL",
                                    fromUid = localUid,
                                    toUid = pkt.fromUid
                                )
                            )
                            return@collect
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
                        if (pkt.toUid != localUid) return@collect
                        val (_, pake) = pendingHostPakes.remove(pkt.fromUid) ?: return@collect
                        try {
                            if (peerCryptos.size >= SessionEngine.MAX_GUESTS && !peerCryptos.containsKey(pkt.fromUid)) {
                                channel.send(SignalingPacket(kind = "ROOM_FULL", fromUid = localUid, toUid = pkt.fromUid))
                                return@collect
                            }
                            val crypto = pake.verifyPeerConfirmation(pkt.dataB64.fromB64())
                            peerCryptos[pkt.fromUid] = crypto
                            peerChannels[pkt.fromUid] = channel
                            if (_sessionState.value.safetyWords.isEmpty()) {
                                _sessionState.value = _sessionState.value.copy(safetyWords = crypto.safetyWords())
                            }
                            createPeerTransport(pkt.fromUid, isOfferer = true, crypto, turnServers, relayOnly, channel)
                            startEngineTicker()
                        } catch (_: CryptoException.KeyConfirmationFailed) {
                            val cur = _phase.value
                            if (cur is JamUiPhase.HostingLobby) {
                                _phase.value = cur.copy(wrongCodeNotice = true)
                            }
                        }
                    }
                    "PAKE_FAIL" -> {
                        val cur = _phase.value
                        if (cur is JamUiPhase.HostingLobby) {
                            _phase.value = cur.copy(wrongCodeNotice = true)
                        }
                    }
                    "NOISE_KK_1" -> if (pkt.toUid == localUid) {
                        if (peerCryptos.size >= SessionEngine.MAX_GUESTS && !peerCryptos.containsKey(pkt.fromUid)) {
                            channel.send(SignalingPacket(kind = "ROOM_FULL", fromUid = localUid, toUid = pkt.fromUid))
                            return@collect
                        }
                        val friend = expectedNoiseFriendsByNameplate[nameplate] ?: return@collect
                        if (friend.blocked) return@collect
                        runCatching {
                            val myId = friendRepository.identityStore.getOrCreateIdentity()
                            val noise = JamCrypto.startNoiseKkResponder(
                                myXPriv = myId.xPriv,
                                peerXPub = friend.xPubHex.hexToByteArray(),
                                nameplate = nameplate,
                                role = JamRole.HOST
                            )
                            noise.readHandshakeMessage(pkt.dataB64.fromB64())
                            val msg2 = noise.writeHandshakeMessage()
                            val crypto = noise.finish()
                            peerCryptos[pkt.fromUid] = crypto
                            peerChannels[pkt.fromUid] = channel
                            if (_sessionState.value.safetyWords.isEmpty()) {
                                _sessionState.value = _sessionState.value.copy(safetyWords = crypto.safetyWords())
                            }
                            channel.send(
                                SignalingPacket(
                                    kind = "NOISE_KK_2",
                                    fromUid = localUid,
                                    toUid = pkt.fromUid,
                                    dataB64 = msg2.toB64()
                                )
                            )
                            createPeerTransport(pkt.fromUid, isOfferer = true, crypto, turnServers, relayOnly, channel)
                            startEngineTicker()
                        }.onFailure { err ->
                            JamLogger.w("Noise KK responder handshake failed", err)
                        }
                    }
                    "AEAD_SIGNAL" -> if (pkt.toUid == localUid) {
                        peerTransports[pkt.fromUid]?.onEncryptedSignalFrame(pkt.dataB64.fromB64())
                    }
                    "AEAD_RELAY" -> if (pkt.toUid == localUid) {
                        val crypto = peerCryptos[pkt.fromUid] ?: return@collect
                        val dec = crypto.decryptFrame(pkt.dataB64.fromB64())
                        handleDecryptedControl(pkt.fromUid, dec.plaintext)
                    }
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
                when (pkt.kind) {
                    "ROOM_FULL" -> if (pkt.toUid == localUid) {
                        endSessionInternal(sendBye = false)
                        _phase.value = JamUiPhase.Error(JamErrorKind.ROOM_FULL, "This Jam room is full (8 people max).")
                    }
                    "PAKE_HELLO" -> if (pkt.toUid == localUid) {
                        val mac = pake.processPeerMessage(pkt.dataB64.fromB64())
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
                        try {
                            val crypto = pake.verifyPeerConfirmation(pkt.dataB64.fromB64())
                            peerCryptos[hostUid] = crypto
                            peerChannels[hostUid] = channel
                            _sessionState.value = _sessionState.value.copy(safetyWords = crypto.safetyWords())
                            createPeerTransport(hostUid, isOfferer = false, crypto, turnServers, relayOnly, channel)
                            startEngineTicker()
                            _phase.value = JamUiPhase.NeedsVideoSelection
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
                        val crypto = peerCryptos[pkt.fromUid] ?: return@collect
                        val dec = crypto.decryptFrame(pkt.dataB64.fromB64())
                        handleDecryptedControl(pkt.fromUid, dec.plaintext)
                    }
                    "HOST_BYE" -> {
                        endSessionInternal(sendBye = false)
                        _phase.value = JamUiPhase.Error(JamErrorKind.PEER_LEFT, "Host ended the Jam session.")
                    }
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
                when (pkt.kind) {
                    "ROOM_FULL" -> if (pkt.toUid == localUid) {
                        endSessionInternal(sendBye = false)
                        _phase.value = JamUiPhase.Error(JamErrorKind.ROOM_FULL, "This Jam room is full (8 people max).")
                    }
                    "NOISE_KK_2" -> if (pkt.toUid == localUid) {
                        runCatching {
                            noise.readHandshakeMessage(pkt.dataB64.fromB64())
                            val crypto = noise.finish()
                            peerCryptos[hostUid] = crypto
                            peerChannels[hostUid] = channel
                            _sessionState.value = _sessionState.value.copy(safetyWords = crypto.safetyWords())
                            createPeerTransport(hostUid, isOfferer = false, crypto, turnServers, relayOnly, channel)
                            startEngineTicker()
                            _phase.value = JamUiPhase.NeedsVideoSelection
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
                        val crypto = peerCryptos[pkt.fromUid] ?: return@collect
                        val dec = crypto.decryptFrame(pkt.dataB64.fromB64())
                        handleDecryptedControl(pkt.fromUid, dec.plaintext)
                    }
                    "HOST_BYE" -> {
                        endSessionInternal(sendBye = false)
                        _phase.value = JamUiPhase.Error(JamErrorKind.PEER_LEFT, "Host ended the Jam session.")
                    }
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
            onConnected = { kind ->
                relayTransport.markPeerTransportConnected(peerId, kind)
                _sessionState.value = _sessionState.value.copy(
                    connectionKind = relayTransport.overallConnectionKind(activeRelayOnly)
                )
                sendHelloAndFingerprint(peerId)
            },
            onDisconnected = { reason ->
                if (!isHostRole) {
                    if (!relayTransport.isPeerRelayed(peerId)) {
                        _phase.value = JamUiPhase.Error(JamErrorKind.CONNECTION_LOST, "Connection lost ($reason). Rejoin with code.")
                    }
                } else {
                    if (!relayTransport.isPeerRelayed(peerId)) {
                        removePeerResources(peerId)
                    }
                }
            }
        )
        peerTransports[peerId] = transport
        transport.start()

        relayTransport.scheduleIceFallback(peerId, scope) {
            _sessionState.value = _sessionState.value.copy(
                connectionKind = relayTransport.overallConnectionKind(activeRelayOnly)
            )
            sendHelloAndFingerprint(peerId)
        }
    }

    private fun sendHelloAndFingerprint(peerId: String) {
        val pub = runCatching { friendRepository.getPublicIdentity() }.getOrNull()
        val hello = JamCborCodec.encodePayload(
            HelloPayload(
                participantId = localUid,
                displayName = localDisplayName,
                avatarColor = localUid.hashCode(),
                edPubHex = pub?.edPubHex.orEmpty(),
                xPubHex = pub?.xPubHex.orEmpty()
            )
        )
        sendEncryptedFrame(peerId, JamFrame(seq = 0L, type = JamFrameType.HELLO, sentAt = elapsedClock.elapsedRealtimeMs(), payload = hello))
        localFingerprint?.let { fp ->
            sendEncryptedFrame(
                peerId,
                JamFrame(seq = 0L, type = JamFrameType.FILE_FP, sentAt = elapsedClock.elapsedRealtimeMs(), payload = JamCborCodec.encodePayload(fp))
            )
        }
        if (isHostRole && activeHostStreamEnabled) {
            localStreamMeta?.let { meta ->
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

    private fun handleDecryptedControl(peerId: String, cborBytes: ByteArray) {
        val frame = runCatching { JamCborCodec.decodeFrame(cborBytes) }.getOrNull() ?: return
        when (frame.type) {
            JamFrameType.HELLO -> {
                val hello = JamCborCodec.decodePayload<HelloPayload>(frame.payload)
                scope.launch {
                    val savedFriend = if (hello.edPubHex.isNotBlank()) {
                        runCatching { friendRepository.getFriendByEdPub(hello.edPubHex) }.getOrNull()
                    } else null
                    val initialSaveState = when {
                        savedFriend != null -> FriendSaveState.MUTUAL_SAVED
                        peerFriendSaveRequests.containsKey(peerId) -> FriendSaveState.PEER_REQUESTED
                        localFriendSaveRequests[peerId] == true -> FriendSaveState.LOCAL_REQUESTED
                        else -> FriendSaveState.NONE
                    }
                    sessionEngine?.upsertParticipant(
                        JamParticipant(
                            id = peerId,
                            displayName = savedFriend?.displayName ?: hello.displayName,
                            avatarColor = hello.avatarColor,
                            isHost = !isHostRole,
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
                    localFingerprint?.let { local ->
                        val res = FileFingerprintCalculator.compare(local, fp)
                        _sessionState.value = _sessionState.value.copy(fileMatch = res)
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
                if (!isHostRole) {
                    val meta = runCatching { JamCborCodec.decodePayload<StreamMetaPayload>(frame.payload) }.getOrNull() ?: return
                    remoteHostStreamMeta = meta
                    _sessionState.value = _sessionState.value.copy(remoteStreamMeta = meta)
                }
            }
            JamFrameType.STREAM_REQ -> {
                if (isHostRole && activeHostStreamEnabled) {
                    val req = runCatching { JamCborCodec.decodePayload<StreamChunkReqPayload>(frame.payload) }.getOrNull() ?: return
                    val hostUri = selectedVideoUri ?: return
                    val streamId = activeHostStreamId
                    if (req.streamId != streamId) return
                    scope.launch(Dispatchers.IO) {
                        val chunk = readHostVideoChunk(appContext, hostUri, streamId, req.offsetBytes, req.lengthBytes)
                            ?: return@launch
                        val encoded = JamCborCodec.encodePayload(chunk)
                        mainHandler.post {
                            sendEncryptedFrame(
                                peerId,
                                JamFrame(
                                    seq = 0L,
                                    type = JamFrameType.STREAM_DATA,
                                    sentAt = elapsedClock.elapsedRealtimeMs(),
                                    payload = encoded
                                )
                            )
                        }
                    }
                }
            }
            JamFrameType.STREAM_DATA -> {
                if (!isHostRole) {
                    val chunk = runCatching { JamCborCodec.decodePayload<StreamChunkDataPayload>(frame.payload) }.getOrNull() ?: return
                    val store = guestStreamStore ?: return
                    store.onChunkReceived(chunk)
                    val buffered = store.bufferedByteCount()
                    _sessionState.value = _sessionState.value.copy(streamProgressBytes = buffered)
                }
            }
            JamFrameType.BYE -> {
                if (!isHostRole) {
                    endSessionInternal(sendBye = false)
                    _phase.value = JamUiPhase.Error(JamErrorKind.PEER_LEFT, "Host ended the Jam.")
                } else {
                    removePeerResources(peerId)
                }
            }
            else -> sessionEngine?.onRemoteFrame(peerId, frame)
        }
    }

    private fun removePeerResources(peerId: String) {
        relayTransport.removePeer(peerId)
        peerTransports.remove(peerId)?.close()
        peerCryptos.remove(peerId)
        peerChannels.remove(peerId)
        sessionEngine?.removeParticipant(peerId)
        _sessionState.value = _sessionState.value.copy(
            connectionKind = relayTransport.overallConnectionKind(activeRelayOnly)
        )
    }

    private fun sendFrameToHost(type: JamFrameType, payload: ByteArray) {
        if (hostUid.isBlank()) return
        sendEncryptedFrame(hostUid, JamFrame(seq = 0L, type = type, sentAt = elapsedClock.elapsedRealtimeMs(), payload = payload))
    }

    private fun sendEncryptedFrame(peerId: String, frame: JamFrame) {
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

    private fun endSessionInternal(sendBye: Boolean) {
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
        peerCryptos.clear()
        peerChannels.clear()
        pendingHostPakes.clear()
        channelSecretsByNameplate.clear()
        expectedNoiseFriendsByNameplate.clear()
        localFriendSaveRequests.clear()
        peerFriendSaveRequests.clear()
        guestPake = null
        guestNoiseKk = null
        sessionEngine = null
        remoteHostFingerprint = null
        activeHostStreamEnabled = false
        activeHostStreamId = ""
        localStreamMeta = null
        remoteHostStreamMeta = null
        guestStreamStore?.close()
        guestStreamStore = null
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
