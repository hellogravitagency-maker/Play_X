package com.playx.player

import com.playx.player.jam.domain.JamConnectionKind
import com.playx.player.jam.domain.JamFrameType
import com.playx.player.jam.domain.JamSessionState
import com.playx.player.jam.net.JamSessionCoordinator
import com.playx.player.jam.net.JamUiPhase
import com.playx.player.jam.net.TurnIceServer
import com.playx.player.jam.net.WebRtcPeerTransport
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class JamPrivacyAndRelayPolicyTest {

    @Test
    fun `Hide My IP suppresses host srflx and prflx ICE candidates and keeps only relay`() {
        val hostCand = "candidate:1 1 udp 2122260223 192.168.1.42 54321 typ host generation 0"
        val srflxCand = "candidate:2 1 udp 1686052607 203.0.113.10 54321 typ srflx raddr 192.168.1.42 rport 54321"
        val prflxCand = "candidate:3 1 udp 1853824767 203.0.113.10 55555 typ prflx raddr 192.168.1.42 rport 54321"
        val relayCand = "candidate:4 1 udp 41885439 198.51.100.2 58901 typ relay raddr 203.0.113.10 rport 54321"
        val multiTypSpoof = "candidate:5 1 udp 1 192.168.1.42 5000 typ host typ relay"

        assertFalse(WebRtcPeerTransport.shouldEmitIceCandidate(hostCand, relayOnly = true))
        assertFalse(WebRtcPeerTransport.shouldEmitIceCandidate(srflxCand, relayOnly = true))
        assertFalse(WebRtcPeerTransport.shouldEmitIceCandidate(prflxCand, relayOnly = true))
        assertFalse(WebRtcPeerTransport.shouldEmitIceCandidate(multiTypSpoof, relayOnly = true))
        assertTrue(WebRtcPeerTransport.shouldEmitIceCandidate(relayCand, relayOnly = true))

        assertTrue(WebRtcPeerTransport.shouldEmitIceCandidate(hostCand, relayOnly = false))
        assertTrue(WebRtcPeerTransport.shouldEmitIceCandidate(srflxCand, relayOnly = false))
        assertTrue(WebRtcPeerTransport.shouldEmitIceCandidate(relayCand, relayOnly = false))
    }

    @Test
    fun `Hide My IP strips non-relay candidates from SDP and excludes STUN servers`() {
        val rawSdp = listOf(
            "v=0",
            "a=fingerprint:sha-256 AA:BB:CC",
            "a=candidate:1 1 udp 2122260223 192.168.1.42 54321 typ host",
            "a=candidate:2 1 udp 1686052607 203.0.113.10 54321 typ srflx raddr 192.168.1.42 rport 54321",
            "a=candidate:4 1 udp 41885439 198.51.100.2 58901 typ relay raddr 0.0.0.0 rport 0"
        ).joinToString("\r\n")

        val sanitized = WebRtcPeerTransport.sanitizeSdpForRelayOnly(rawSdp, relayOnly = true)
        assertFalse(sanitized.contains("typ host"))
        assertFalse(sanitized.contains("typ srflx"))
        assertTrue(sanitized.contains("typ relay"))
        assertTrue(sanitized.contains("a=fingerprint:sha-256"))

        val servers = listOf(
            TurnIceServer(urls = listOf("stun:stun.l.google.com:19302")),
            TurnIceServer(
                urls = listOf("turn:turn.example.com:3478?transport=udp", "turns:turn.example.com:5349"),
                username = "u",
                credential = "p"
            )
        )
        val filtered = WebRtcPeerTransport.filterIceServers(servers, relayOnly = true)
        assertEquals(1, filtered.size)
        assertEquals(listOf("turn:turn.example.com:3478?transport=udp", "turns:turn.example.com:5349"), filtered[0].urls)

        val stunOnly = listOf(TurnIceServer(urls = listOf("stun:stun.l.google.com:19302")))
        assertTrue(WebRtcPeerTransport.filterIceServers(stunOnly, relayOnly = true).isEmpty())
    }

    @Test
    fun `Hide My IP disables DirectStreamTransport`() {
        assertFalse(JamSessionCoordinator.isDirectTransportAllowed(relayOnly = true))
        assertTrue(JamSessionCoordinator.isDirectTransportAllowed(relayOnly = false))
    }

    @Test
    fun `AEAD_RELAY refuses Mode B video frames and keeps chat control and sync working`() {
        assertFalse(JamSessionCoordinator.canRelayFrameOverAeadRelay(JamFrameType.STREAM_REQ))
        assertFalse(JamSessionCoordinator.canRelayFrameOverAeadRelay(JamFrameType.STREAM_DATA))

        val allowedTypes = listOf(
            JamFrameType.HELLO,
            JamFrameType.CLOCK_PING,
            JamFrameType.CLOCK_PONG,
            JamFrameType.STATE,
            JamFrameType.REQ_PLAY,
            JamFrameType.REQ_PAUSE,
            JamFrameType.REQ_SEEK,
            JamFrameType.REQ_RATE,
            JamFrameType.CHAT,
            JamFrameType.REACT,
            JamFrameType.SUBTITLE_SHARE,
            JamFrameType.FILE_FP,
            JamFrameType.STREAM_META,
            JamFrameType.BYE
        )
        for (type in allowedTypes) {
            assertTrue(
                JamSessionCoordinator.canRelayFrameOverAeadRelay(type),
                "Expected $type to remain allowed over AEAD_RELAY"
            )
        }

        assertTrue(
            JamSessionCoordinator.isAeadRelayOnlyPath(
                peerRelayed = true,
                directConnected = false,
                webrtcMediaOpen = false
            )
        )
        assertFalse(
            JamSessionCoordinator.isAeadRelayOnlyPath(
                peerRelayed = false,
                directConnected = false,
                webrtcMediaOpen = true
            )
        )
        assertFalse(
            JamSessionCoordinator.isAeadRelayOnlyPath(
                peerRelayed = true,
                directConnected = true,
                webrtcMediaOpen = false
            )
        )
    }

    @Test
    fun `AEAD_RELAY UI state exposes exact copy-instead message`() {
        val expectedMsg =
            "Your connection to the host is relayed, so streaming isn't available. Play your own copy instead."
        assertEquals(expectedMsg, JamSessionCoordinator.AEAD_RELAY_STREAM_BLOCKED_MESSAGE)

        val preview = JamUiPhase.JoiningPreview(
            hostName = "Alex",
            movieTitle = "Demo",
            durationMs = 60_000L,
            resolutionLabel = "1080p",
            fileSizeBytes = 10_000_000L,
            posterBytes = null,
            streamSupported = false,
            streamBlockedReason = JamSessionCoordinator.AEAD_RELAY_STREAM_BLOCKED_MESSAGE
        )
        assertFalse(preview.streamSupported)
        assertEquals(expectedMsg, preview.streamBlockedReason)

        val state = JamSessionState(
            active = true,
            connectionKind = JamConnectionKind.RELAY,
            streamBlockedReason = JamSessionCoordinator.AEAD_RELAY_STREAM_BLOCKED_MESSAGE
        )
        assertEquals(expectedMsg, state.streamBlockedReason)
        assertNull(JamSessionState().streamBlockedReason)
    }
}
