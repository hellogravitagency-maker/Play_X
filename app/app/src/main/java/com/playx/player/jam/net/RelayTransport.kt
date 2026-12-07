package com.playx.player.jam.net

import com.playx.player.jam.crypto.JamSessionCrypto
import com.playx.player.jam.domain.JamConnectionKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Tracks per-peer transport mode (Direct P2P / TURN / Realtime AEAD Relay) independently
 * of Android/Coroutines so multi-peer fallback logic is directly unit-testable.
 */
class RelayFallbackTracker {
    private val peerModes = ConcurrentHashMap<String, JamConnectionKind>()

    fun registerPendingPeer(peerId: String) {
        peerModes.putIfAbsent(peerId, JamConnectionKind.DIRECT)
    }

    fun markTransportConnected(peerId: String, kind: JamConnectionKind) {
        peerModes[peerId] = kind
    }

    fun triggerRelayFallback(peerId: String): Boolean {
        val current = peerModes[peerId]
        if (current == JamConnectionKind.RELAY) return false
        peerModes[peerId] = JamConnectionKind.RELAY
        return true
    }

    fun isRelayed(peerId: String): Boolean = peerModes[peerId] == JamConnectionKind.RELAY

    fun removePeer(peerId: String) {
        peerModes.remove(peerId)
    }

    fun clear() {
        peerModes.clear()
    }

    fun overallConnectionKind(relayOnlyPref: Boolean): JamConnectionKind {
        val values = peerModes.values
        return when {
            values.any { it == JamConnectionKind.RELAY } -> JamConnectionKind.RELAY
            relayOnlyPref || values.any { it == JamConnectionKind.TURN } -> JamConnectionKind.TURN
            else -> JamConnectionKind.DIRECT
        }
    }
}

/**
 * Manages E2EE control-frame relay over Supabase Realtime (`jam:<nameplate>`)
 * and per-peer 10-second ICE fallback timers.
 */
class RelayTransport(
    private val fallbackTimeoutMs: Long = DEFAULT_ICE_FALLBACK_TIMEOUT_MS
) {
    companion object {
        const val DEFAULT_ICE_FALLBACK_TIMEOUT_MS = 10_000L
    }

    private val tracker = RelayFallbackTracker()
    private val fallbackJobs = ConcurrentHashMap<String, Job>()
    private val connectedFlags = ConcurrentHashMap<String, Boolean>()

    fun scheduleIceFallback(
        peerId: String,
        scope: CoroutineScope,
        onFallbackTriggered: () -> Unit
    ) {
        tracker.registerPendingPeer(peerId)
        connectedFlags[peerId] = false
        fallbackJobs.remove(peerId)?.cancel()
        fallbackJobs[peerId] = scope.launch {
            delay(fallbackTimeoutMs)
            if (connectedFlags[peerId] != true) {
                tracker.triggerRelayFallback(peerId)
                JamLogger.d("Peer $peerId falling back to E2EE Realtime relay after ${fallbackTimeoutMs}ms")
                onFallbackTriggered()
            }
        }
    }

    fun markPeerTransportConnected(peerId: String, kind: JamConnectionKind) {
        connectedFlags[peerId] = true
        fallbackJobs.remove(peerId)?.cancel()
        tracker.markTransportConnected(peerId, kind)
    }

    fun forceRelayFallback(peerId: String): Boolean {
        fallbackJobs.remove(peerId)?.cancel()
        connectedFlags[peerId] = false
        tracker.triggerRelayFallback(peerId)
        JamLogger.d("Peer $peerId switched to E2EE Realtime relay after ICE disconnect")
        return true
    }

    fun isPeerRelayed(peerId: String): Boolean = tracker.isRelayed(peerId)

    fun overallConnectionKind(relayOnlyPref: Boolean): JamConnectionKind =
        tracker.overallConnectionKind(relayOnlyPref)

    fun sendEncryptedFrame(
        scope: CoroutineScope,
        channel: JamRoomChannel,
        crypto: JamSessionCrypto,
        fromUid: String,
        toUid: String,
        cborPlaintext: ByteArray
    ) {
        val encrypted = crypto.encryptFrame(cborPlaintext)
        scope.launch {
            runCatching {
                channel.send(
                    SignalingPacket(
                        kind = "AEAD_RELAY",
                        fromUid = fromUid,
                        toUid = toUid,
                        dataB64 = encrypted.toB64()
                    )
                )
            }.onFailure { err ->
                JamLogger.w("Relay send failed for peer $toUid", err)
            }
        }
    }

    fun removePeer(peerId: String) {
        fallbackJobs.remove(peerId)?.cancel()
        connectedFlags.remove(peerId)
        tracker.removePeer(peerId)
    }

    fun clear() {
        for (job in fallbackJobs.values) job.cancel()
        fallbackJobs.clear()
        connectedFlags.clear()
        tracker.clear()
    }
}
