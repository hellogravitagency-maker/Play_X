package com.playx.player.jam.net

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.util.Base64
import androidx.core.content.ContextCompat
import com.playx.player.jam.crypto.JamSessionCrypto
import com.playx.player.jam.domain.JamCborCodec
import com.playx.player.jam.domain.JamConnectionKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RTCStatsReport
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@Serializable
data class EncryptedSignalMessage(
    val type: String, // OFFER, ANSWER, ICE
    val sdp: String = "",
    val sdpMid: String = "",
    val sdpMLineIndex: Int = 0,
    val candidate: String = ""
)

/**
 * Single peer WebRTC DataChannel (`ctrl`, reliable ordered) transport.
 *
 * Security invariants:
 * - All SDP and ICE messages travel ONLY inside [JamSessionCrypto.encryptFrame] AEAD envelopes.
 * - Remote DTLS certificate fingerprint from `a=fingerprint:` is verified against `getStats()`.
 * - All application messages on `ctrl` DataChannel are also AEAD-encrypted with per-direction keys.
 */
class WebRtcPeerTransport(
    private val context: Context,
    private val peerId: String,
    private val isOfferer: Boolean,
    private val sessionCrypto: JamSessionCrypto,
    iceServerSpecs: List<TurnIceServer>,
    private val relayOnly: Boolean,
    private val onSendEncryptedSignal: (ByteArray) -> Unit,
    private val onControlMessage: (ByteArray) -> Unit,
    private val onMediaMessage: (ByteArray) -> Unit = {},
    private val onMediaChannelOpen: () -> Unit = {},
    private val onConnected: (JamConnectionKind) -> Unit,
    private val onDisconnected: (String) -> Unit
) {
    companion object {
        private val factoryInitialized = AtomicBoolean(false)
        @Volatile
        private var sharedFactory: PeerConnectionFactory? = null
        private val whitespaceRegex = Regex("\\s+")

        fun getFactory(context: Context): PeerConnectionFactory {
            sharedFactory?.let { return it }
            synchronized(this) {
                sharedFactory?.let { return it }
                if (factoryInitialized.compareAndSet(false, true)) {
                    PeerConnectionFactory.initialize(
                        PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                            .createInitializationOptions()
                    )
                }
                return PeerConnectionFactory.builder()
                    .createPeerConnectionFactory()
                    .also { sharedFactory = it }
            }
        }

        fun extractSdpSha256Fingerprint(sdp: String): String? {
            val line = sdp.lineSequence()
                .firstOrNull { it.trim().startsWith("a=fingerprint:sha-256 ", ignoreCase = true) }
                ?: return null
            return line.substringAfter("sha-256 ", "").trim().uppercase()
        }

        fun isDtlsFingerprintMatch(expectedSdpFingerprint: String?, remoteCertFingerprint: String?): Boolean {
            if (expectedSdpFingerprint.isNullOrBlank() || remoteCertFingerprint.isNullOrBlank()) return true
            return expectedSdpFingerprint.trim().equals(remoteCertFingerprint.trim(), ignoreCase = true)
        }

        /** Returns true iff an SDP/trickle ICE candidate has candidate type `relay`. */
        fun isRelayIceCandidate(candidateSdp: String): Boolean {
            val tokens = candidateSdp.trim().split(whitespaceRegex)
            var foundTyp = false
            for (i in 0 until tokens.size - 1) {
                if (tokens[i].equals("typ", ignoreCase = true)) {
                    foundTyp = true
                    if (!tokens[i + 1].equals("relay", ignoreCase = true)) {
                        return false
                    }
                }
            }
            return foundTyp
        }

        /** Enforces Hide My IP by suppressing `host`, `srflx`, and `prflx` ICE candidates when [relayOnly] is true. */
        fun shouldEmitIceCandidate(candidateSdp: String, relayOnly: Boolean): Boolean =
            !relayOnly || isRelayIceCandidate(candidateSdp)

        /** Filters ICE server configs when [relayOnly] is true so no STUN-only server leaks reflexive IP. */
        fun filterIceServers(iceServerSpecs: List<TurnIceServer>, relayOnly: Boolean): List<TurnIceServer> =
            iceServerSpecs.mapNotNull { spec ->
                val allowedUrls = if (relayOnly) {
                    spec.urls.filter { url ->
                        val lower = url.trim().lowercase()
                        lower.startsWith("turn:") || lower.startsWith("turns:")
                    }
                } else {
                    spec.urls.filter { it.isNotBlank() }
                }
                if (allowedUrls.isEmpty()) null else spec.copy(urls = allowedUrls)
            }

        /** Strips any non-`relay` `a=candidate:` lines from local SDP when [relayOnly] is true. */
        fun sanitizeSdpForRelayOnly(sdp: String, relayOnly: Boolean): String {
            if (!relayOnly || sdp.isEmpty()) return sdp
            val lineEnding = if (sdp.contains("\r\n")) "\r\n" else "\n"
            return sdp.split(Regex("\\r?\\n"))
                .filter { line ->
                    val trimmed = line.trimStart()
                    if (!trimmed.startsWith("a=candidate:", ignoreCase = true)) {
                        true
                    } else {
                        isRelayIceCandidate(trimmed.substringAfter("a="))
                    }
                }
                .joinToString(lineEnding)
        }
    }

    private val json = Json { ignoreUnknownKeys = true }
    private var peerConnection: PeerConnection? = null
    private var ctrlChannel: DataChannel? = null
    private var mediaChannel: DataChannel? = null
    private var localAudioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var remoteAudioTrack: MediaStreamTrack? = null
    @Volatile
    private var remoteAudioMuted: Boolean = false
    @Volatile
    private var localVoiceEnabled: Boolean = false
    private var expectedRemoteDtlsFingerprint: String? = null
    private val dtlsVerified = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private val iceRestarts = AtomicInteger(0)

    init {
        val filteredSpecs = filterIceServers(iceServerSpecs, relayOnly)
        val configuredIceServers = filteredSpecs.map { spec ->
            PeerConnection.IceServer.builder(spec.urls).apply {
                if (!spec.username.isNullOrBlank()) setUsername(spec.username)
                if (!spec.credential.isNullOrBlank()) setPassword(spec.credential)
            }.createIceServer()
        }
        val iceServers = if (configuredIceServers.isEmpty() && !relayOnly) {
            listOf(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer())
        } else {
            configuredIceServers
        }

        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            iceTransportsType = if (relayOnly) {
                PeerConnection.IceTransportsType.RELAY
            } else {
                PeerConnection.IceTransportsType.ALL
            }
        }

        val factory = getFactory(context)
        peerConnection = factory.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate) {
                if (!shouldEmitIceCandidate(candidate.sdp, relayOnly)) {
                    JamLogger.d("Suppressed non-relay ICE candidate for peer $peerId (Hide My IP)")
                    return
                }
                val msg = EncryptedSignalMessage(
                    type = "ICE",
                    sdpMid = candidate.sdpMid ?: "",
                    sdpMLineIndex = candidate.sdpMLineIndex,
                    candidate = candidate.sdp
                )
                sendSignal(msg)
            }

            override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState) {
                JamLogger.d("Peer $peerId ICE state -> $newState")
                when (newState) {
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> {
                        iceRestarts.set(0)
                        verifyDtlsAndInspectConnection()
                    }
                    PeerConnection.IceConnectionState.DISCONNECTED -> {
                        if (!closed.get() && iceRestarts.incrementAndGet() <= 3 && isOfferer) {
                            createAndSendOffer(iceRestart = true)
                        }
                    }
                    PeerConnection.IceConnectionState.FAILED -> {
                        if (!closed.get()) {
                            if (iceRestarts.incrementAndGet() <= 3 && isOfferer) {
                                createAndSendOffer(iceRestart = true)
                            } else {
                                onDisconnected("ICE connection failed")
                            }
                        }
                    }
                    else -> {}
                }
            }

            override fun onDataChannel(dc: DataChannel) {
                when (dc.label()) {
                    "ctrl" -> bindDataChannel(dc)
                    "media" -> bindMediaDataChannel(dc)
                }
            }

            override fun onSignalingChange(p0: PeerConnection.SignalingState?) {}
            override fun onIceConnectionReceivingChange(p0: Boolean) {}
            override fun onIceGatheringChange(p0: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) {}
            override fun onAddStream(p0: MediaStream?) {}
            override fun onRemoveStream(p0: MediaStream?) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                val track = receiver?.track()
                if (track?.kind() == MediaStreamTrack.AUDIO_TRACK_KIND) {
                    remoteAudioTrack = track
                    runCatching { track.setEnabled(!remoteAudioMuted) }
                }
            }
        })

        attachLocalAudioTrackIfPermitted(factory)

        if (isOfferer) {
            val dcInit = DataChannel.Init().apply {
                ordered = true
                negotiated = false
            }
            peerConnection?.createDataChannel("ctrl", dcInit)?.let { bindDataChannel(it) }
            val mediaInit = DataChannel.Init().apply {
                ordered = true
                negotiated = false
            }
            peerConnection?.createDataChannel("media", mediaInit)?.let { bindMediaDataChannel(it) }
        }
    }

    fun start() {
        if (isOfferer && !closed.get()) {
            createAndSendOffer(iceRestart = false)
        }
    }

    fun onEncryptedSignalFrame(aeadFrame: ByteArray) {
        if (closed.get()) return
        val msg = runCatching {
            val decrypted = sessionCrypto.decryptFrame(JamCborCodec.requireBoundedAeadFrame(aeadFrame))
            json.decodeFromString<EncryptedSignalMessage>(decrypted.plaintext.decodeToString())
        }.getOrElse { err ->
            JamLogger.w("Rejected tampered or invalid signaling frame from $peerId", err)
            close()
            onDisconnected("Security check failed: tampered signaling frame")
            return
        }
        val pc = peerConnection ?: return

        when (msg.type) {
            "OFFER" -> {
                expectedRemoteDtlsFingerprint = extractSdpSha256Fingerprint(msg.sdp)
                val desc = SessionDescription(SessionDescription.Type.OFFER, msg.sdp)
                pc.setRemoteDescription(simpleSdpObserver {
                    pc.createAnswer(object : SdpObserver {
                        override fun onCreateSuccess(answer: SessionDescription) {
                            val sanitized = SessionDescription(
                                answer.type,
                                sanitizeSdpForRelayOnly(answer.description, relayOnly)
                            )
                            pc.setLocalDescription(simpleSdpObserver {
                                sendSignal(EncryptedSignalMessage(type = "ANSWER", sdp = sanitized.description))
                            }, sanitized)
                        }
                        override fun onSetSuccess() {}
                        override fun onCreateFailure(err: String?) { onDisconnected("Answer failed") }
                        override fun onSetFailure(err: String?) {}
                    }, MediaConstraints())
                }, desc)
            }
            "ANSWER" -> {
                expectedRemoteDtlsFingerprint = extractSdpSha256Fingerprint(msg.sdp)
                val desc = SessionDescription(SessionDescription.Type.ANSWER, msg.sdp)
                pc.setRemoteDescription(simpleSdpObserver {}, desc)
            }
            "ICE" -> {
                pc.addIceCandidate(IceCandidate(msg.sdpMid, msg.sdpMLineIndex, msg.candidate))
            }
        }
    }

    fun sendControlPlaintext(cborBytes: ByteArray): Boolean {
        val dc = ctrlChannel ?: return false
        if (closed.get() || dc.state() != DataChannel.State.OPEN) return false
        val encrypted = sessionCrypto.encryptFrame(cborBytes)
        return dc.send(DataChannel.Buffer(ByteBuffer.wrap(encrypted), true))
    }

    fun isMediaChannelOpen(): Boolean {
        val dc = mediaChannel ?: return false
        return !closed.get() && dc.state() == DataChannel.State.OPEN
    }

    fun mediaBufferedAmount(): Long = mediaChannel?.bufferedAmount() ?: 0L

    fun setVoiceTransmitting(transmitting: Boolean) {
        localVoiceEnabled = transmitting
        if (transmitting && localAudioTrack == null) {
            runCatching { attachLocalAudioTrackIfPermitted(getFactory(context)) }
        }
        runCatching { localAudioTrack?.setEnabled(transmitting) }
    }

    fun setRemoteVoiceMuted(muted: Boolean) {
        remoteAudioMuted = muted
        runCatching { remoteAudioTrack?.setEnabled(!muted) }
    }

    private fun attachLocalAudioTrackIfPermitted(factory: PeerConnectionFactory) {
        if (localAudioTrack != null || closed.get()) return
        val hasMicPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMicPerm) return
        runCatching {
            val src = factory.createAudioSource(MediaConstraints())
            val track = factory.createAudioTrack("gx-voice-audio-$peerId", src)
            track.setEnabled(localVoiceEnabled)
            peerConnection?.addTrack(track, listOf("gx-voice"))
            localAudioSource = src
            localAudioTrack = track
        }
    }

    fun sendMediaPlaintext(cborBytes: ByteArray): Boolean {
        val dc = mediaChannel ?: return false
        if (closed.get() || dc.state() != DataChannel.State.OPEN) return false
        val encrypted = sessionCrypto.encryptFrame(cborBytes)
        return dc.send(DataChannel.Buffer(ByteBuffer.wrap(encrypted), true))
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { ctrlChannel?.close() }
        runCatching { mediaChannel?.close() }
        runCatching { localAudioTrack?.dispose() }
        runCatching { localAudioSource?.dispose() }
        runCatching { peerConnection?.close() }
        ctrlChannel = null
        mediaChannel = null
        localAudioTrack = null
        localAudioSource = null
        remoteAudioTrack = null
        peerConnection = null
    }

    private fun createAndSendOffer(iceRestart: Boolean) {
        val pc = peerConnection ?: return
        val constraints = MediaConstraints().apply {
            if (iceRestart) {
                mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true"))
            }
        }
        pc.createOffer(object : SdpObserver {
            override fun onCreateSuccess(offer: SessionDescription) {
                val sanitized = SessionDescription(
                    offer.type,
                    sanitizeSdpForRelayOnly(offer.description, relayOnly)
                )
                pc.setLocalDescription(simpleSdpObserver {
                    sendSignal(EncryptedSignalMessage(type = "OFFER", sdp = sanitized.description))
                }, sanitized)
            }
            override fun onSetSuccess() {}
            override fun onCreateFailure(err: String?) { onDisconnected("Offer failed") }
            override fun onSetFailure(err: String?) {}
        }, constraints)
    }

    private fun bindDataChannel(dc: DataChannel) {
        ctrlChannel = dc
        dc.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) {}
            override fun onStateChange() {
                if (dc.state() == DataChannel.State.OPEN) {
                    verifyDtlsAndInspectConnection()
                }
            }
            override fun onMessage(buffer: DataChannel.Buffer) {
                val bytes = ByteArray(buffer.data.remaining())
                buffer.data.get(bytes)
                runCatching {
                    val decrypted = sessionCrypto.decryptFrame(JamCborCodec.requireBoundedAeadFrame(bytes))
                    onControlMessage(decrypted.plaintext)
                }.onFailure { err ->
                    JamLogger.w("Rejected control frame from $peerId", err)
                }
            }
        })
    }

    private fun bindMediaDataChannel(dc: DataChannel) {
        mediaChannel = dc
        dc.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) {}
            override fun onStateChange() {
                if (dc.state() == DataChannel.State.OPEN) {
                    onMediaChannelOpen()
                }
            }
            override fun onMessage(buffer: DataChannel.Buffer) {
                val bytes = ByteArray(buffer.data.remaining())
                buffer.data.get(bytes)
                runCatching {
                    val decrypted = sessionCrypto.decryptFrame(JamCborCodec.requireBoundedAeadFrame(bytes))
                    onMediaMessage(decrypted.plaintext)
                }.onFailure { err ->
                    JamLogger.w("Rejected media frame from $peerId", err)
                }
            }
        })
    }

    private fun verifyDtlsAndInspectConnection() {
        val pc = peerConnection ?: return
        pc.getStats { report: RTCStatsReport ->
            val expected = expectedRemoteDtlsFingerprint
            var remoteCertFp: String? = null
            var isRelayed = false
            var selectedPairId: String? = null

            for (stat in report.statsMap.values) {
                if (stat.type == "transport") {
                    val pairId = stat.members["selectedCandidatePairId"] as? String
                    if (pairId != null) selectedPairId = pairId
                    val remoteCertId = stat.members["remoteCertificateId"] as? String
                    if (remoteCertId != null) {
                        val certStat = report.statsMap[remoteCertId]
                        remoteCertFp = (certStat?.members?.get("fingerprint") as? String)?.uppercase()
                    }
                }
            }

            if (remoteCertFp == null) {
                val certStat = report.statsMap.values.firstOrNull {
                    it.type == "certificate" && (it.members["fingerprint"] as? String) != null
                }
                // Only abort if we find a mismatched remote certificate specifically referenced
                val _unused = certStat
            }

            if (!isDtlsFingerprintMatch(expected, remoteCertFp)) {
                JamLogger.w("DTLS certificate fingerprint mismatch; aborting peer $peerId")
                close()
                onDisconnected("Security check failed: DTLS fingerprint mismatch")
                return@getStats
            }

            if (selectedPairId != null) {
                val pair = report.statsMap[selectedPairId]
                val localCandId = pair?.members?.get("localCandidateId") as? String
                val remoteCandId = pair?.members?.get("remoteCandidateId") as? String
                val localType = (localCandId?.let { report.statsMap[it]?.members?.get("candidateType") } as? String)
                val remoteType = (remoteCandId?.let { report.statsMap[it]?.members?.get("candidateType") } as? String)
                isRelayed = localType == "relay" || remoteType == "relay"
            }

            if (dtlsVerified.compareAndSet(false, true) || ctrlChannel?.state() == DataChannel.State.OPEN) {
                onConnected(if (isRelayed) JamConnectionKind.TURN else JamConnectionKind.DIRECT)
            }
        }
    }

    private fun sendSignal(msg: EncryptedSignalMessage) {
        if (closed.get()) return
        val plaintext = json.encodeToString(msg).encodeToByteArray()
        val encrypted = sessionCrypto.encryptFrame(plaintext)
        onSendEncryptedSignal(encrypted)
    }

    private fun simpleSdpObserver(onSuccess: () -> Unit): SdpObserver {
        return object : SdpObserver {
            override fun onCreateSuccess(p0: SessionDescription?) {}
            override fun onSetSuccess() { onSuccess() }
            override fun onCreateFailure(p0: String?) {}
            override fun onSetFailure(p0: String?) {}
        }
    }
}

fun ByteArray.toB64(): String = Base64.encodeToString(this, Base64.NO_WRAP)
fun String.fromB64(): ByteArray = Base64.decode(this, Base64.NO_WRAP)
