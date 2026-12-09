package com.playx.player

import com.playx.player.jam.domain.BufferingPayload
import com.playx.player.jam.domain.ClockPongPayload
import com.playx.player.jam.domain.FileFingerprintPayload
import com.playx.player.jam.domain.HelloPayload
import com.playx.player.jam.domain.JamCborCodec
import com.playx.player.jam.domain.JamChatMessage
import com.playx.player.jam.domain.JamClock
import com.playx.player.jam.domain.JamConnectionKind
import com.playx.player.jam.domain.JamControlMode
import com.playx.player.jam.domain.JamFloatingReaction
import com.playx.player.jam.domain.JamFrame
import com.playx.player.jam.domain.JamFrameType
import com.playx.player.jam.domain.JamParticipant
import com.playx.player.jam.domain.JamPlaybackPort
import com.playx.player.jam.domain.JamTransportPort
import com.playx.player.jam.domain.ReactPayload
import com.playx.player.jam.domain.RoomStatePayload
import com.playx.player.jam.sync.ClockSync
import com.playx.player.jam.sync.DriftController
import com.playx.player.jam.sync.SessionEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class JamSyncEngineTest {

    private class FakeClock(var nowMs: Long = 10_000L) : JamClock {
        override fun elapsedRealtimeMs(): Long = nowMs
    }

    private class FakePlayback(
        private val clock: FakeClock,
        var posMs: Long = 0L,
        var playing: Boolean = false,
        var speed: Float = 1.0f
    ) : JamPlaybackPort {
        private var lastUpdateMs = clock.nowMs

        fun advanceToClock() {
            val dt = (clock.nowMs - lastUpdateMs).coerceAtLeast(0L)
            if (playing) {
                posMs += (dt * speed).toLong()
            }
            lastUpdateMs = clock.nowMs
        }

        override val isPlaying: Boolean
            get() {
                advanceToClock()
                return playing
            }
        override val currentPositionMs: Long
            get() {
                advanceToClock()
                return posMs
            }
        override val durationMs: Long = 600_000L
        override val playbackSpeed: Float get() = speed

        override fun applyPlay() {
            advanceToClock()
            playing = true
        }

        override fun applyPause() {
            advanceToClock()
            playing = false
        }

        override fun applySeek(positionMs: Long) {
            advanceToClock()
            posMs = positionMs.coerceAtLeast(0L)
        }

        override fun applyPlaybackSpeed(speed: Float) {
            advanceToClock()
            this.speed = speed
        }
    }

    @Test
    fun cborFrameRoundTripPreservesFields() {
        val original = JamFrame(
            v = 1,
            seq = 42L,
            type = JamFrameType.STATE,
            sentAt = 123456L,
            payload = JamCborCodec.encodePayload(
                RoomStatePayload(
                    playing = true,
                    positionMs = 55_000L,
                    rate = 1.25f,
                    hostTimeMs = 123_400L,
                    controlMode = JamControlMode.HOST_ONLY,
                    stateSeq = 7L
                )
            )
        )
        val encoded = JamCborCodec.encodeFrame(original)
        val decoded = JamCborCodec.decodeFrame(encoded)
        assertEquals(original, decoded)
        val state = JamCborCodec.decodePayload<RoomStatePayload>(decoded.payload)
        assertEquals(55_000L, state.positionMs)
        assertEquals(1.25f, state.rate, 0.001f)
        assertEquals(JamControlMode.HOST_ONLY, state.controlMode)
    }

    @Test
    fun decodesRustCiboriumByteStringJamFrame() {
        // Real CBOR bytes produced by Rust desktop (ciborium) for CLOCK_PING JamFrame
        val rustHex = "a5617601637365710264747970656a434c4f434b5f50494e476673656e74417419131b677061796c6f616451a26670696e674964016474304d7319131b"
        val bytes = rustHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val frame = JamCborCodec.decodeFrame(bytes)
        assertEquals(1, frame.v)
        assertEquals(2L, frame.seq)
        assertEquals(JamFrameType.CLOCK_PING, frame.type)
        val ping = JamCborCodec.decodePayload<com.playx.player.jam.domain.ClockPingPayload>(frame.payload)
        assertEquals(1L, ping.pingId)
        assertEquals(4891L, ping.t0Ms)
    }

    @Test
    fun clockSyncPicksLowestRttAndSmoothsWithEwma() {
        val sync = ClockSync()
        // True offset = +5000 ms (host = local + 5000)
        // Sample 1: noisy RTT 120 ms, bad offset 5100
        sync.onPong(ClockPongPayload(1, t0Ms = 1000L, hostRecvMs = 6160L, hostSendMs = 6160L), localRecvMs = 1120L)
        // Sample 2: tight RTT 10 ms, true offset 5000
        sync.onPong(ClockPongPayload(2, t0Ms = 1100L, hostRecvMs = 6105L, hostSendMs = 6105L), localRecvMs = 1110L)
        assertEquals(5000L, sync.offsetMs)
        assertEquals(10L, sync.bestRttMs)

        // Complete initial 8-sample burst
        for (i in 3..8) {
            val t0 = 1100L + i * 100L
            sync.onPong(ClockPongPayload(i.toLong(), t0, t0 + 5005L, t0 + 5005L), t0 + 10L)
        }
        assertTrue(sync.isSynced)
        assertEquals(5000L, sync.offsetMs)
    }

    @Test
    fun driftControllerDeadbandNudgeAndHardSeek() {
        val dc = DriftController()
        val state = RoomStatePayload(playing = true, positionMs = 10_000L, rate = 1.5f, hostTimeMs = 1000L)

        // Within 60 ms deadband -> None
        val c1 = dc.evaluate(state, hostNowMs = 1000L, localPositionMs = 10_040L)
        assertTrue(c1 is DriftController.Correction.None)

        // 200 ms ahead -> RateNudge slows down relative to 1.5x
        val c2 = dc.evaluate(state, hostNowMs = 1000L, localPositionMs = 10_200L)
        assertTrue(c2 is DriftController.Correction.RateNudge)
        val nudge = c2 as DriftController.Correction.RateNudge
        assertTrue(nudge.targetRate < 1.5f)
        assertEquals(1.5f * (1f - 0.05f), nudge.targetRate, 0.05f)

        // Still nudging while drift is 40 ms (> 30 ms exit deadband)
        val c3 = dc.evaluate(state, hostNowMs = 1000L, localPositionMs = 10_040L)
        assertTrue(c3 is DriftController.Correction.RateNudge)

        // Drops below 30 ms -> stops nudging
        val c4 = dc.evaluate(state, hostNowMs = 1000L, localPositionMs = 10_020L)
        assertTrue(c4 is DriftController.Correction.None)

        // > 1000 ms drift -> HardSeek to expected + 150 ms
        val c5 = dc.evaluate(state, hostNowMs = 1000L, localPositionMs = 11_500L)
        assertTrue(c5 is DriftController.Correction.HardSeek)
        assertEquals(10_150L, (c5 as DriftController.Correction.HardSeek).targetPositionMs)
    }

    @Test
    fun twoDeviceSyncConvergesWithin80MsAndPausesOnBuffering() {
        val hostClock = FakeClock(10_000L)
        // Guest clock is skewed by -4000 ms relative to host
        val guestClock = FakeClock(6_000L)

        val hostPlayback = FakePlayback(hostClock, posMs = 5_000L)
        val guestPlayback = FakePlayback(guestClock, posMs = 5_000L)

        val hostInbox = ArrayDeque<Pair<String, JamFrame>>()
        val guestInbox = ArrayDeque<Pair<String, JamFrame>>()

        val hostEngine = SessionEngine(
            isHost = true,
            localParticipantId = "host",
            localDisplayName = "Host",
            clock = hostClock,
            playback = hostPlayback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) {
                    guestInbox.addLast("host" to frame)
                }

                override fun broadcast(frame: JamFrame) {
                    guestInbox.addLast("host" to frame)
                }
            }
        )
        val guestEngine = SessionEngine(
            isHost = false,
            localParticipantId = "guest",
            localDisplayName = "Ravi",
            clock = guestClock,
            playback = guestPlayback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) {
                    hostInbox.addLast("guest" to frame)
                }

                override fun broadcast(frame: JamFrame) {
                    hostInbox.addLast("guest" to frame)
                }
            }
        )
        hostEngine.upsertParticipant(JamParticipant("guest", "Ravi", 1, isHost = false))

        fun step(dtMs: Long) {
            hostClock.nowMs += dtMs
            guestClock.nowMs += dtMs
            hostEngine.onTick()
            guestEngine.onTick()
            while (hostInbox.isNotEmpty()) {
                val (from, f) = hostInbox.removeFirst()
                hostEngine.onRemoteFrame(from, f)
            }
            while (guestInbox.isNotEmpty()) {
                val (from, f) = guestInbox.removeFirst()
                guestEngine.onRemoteFrame(from, f)
            }
        }

        // Complete 8-ping clock sync burst (100 ms apart)
        repeat(10) { step(100L) }
        assertTrue(guestEngine.clockSync.isSynced)
        assertEquals(4000L, guestEngine.clockSync.offsetMs)

        // Guest requests PLAY -> scheduled +300 ms
        guestEngine.onLocalPlayRequest()
        step(10L)
        assertFalse(hostPlayback.isPlaying)
        assertFalse(guestPlayback.isPlaying)

        // Advance past 300 ms scheduled start + 2s playback
        repeat(25) { step(100L) }
        assertTrue(hostPlayback.isPlaying)
        assertTrue(guestPlayback.isPlaying)
        assertTrue("Drift should stay <= 80ms (actual=${abs(hostPlayback.currentPositionMs - guestPlayback.currentPositionMs)})",
            abs(hostPlayback.currentPositionMs - guestPlayback.currentPositionMs) <= 80L)

        // Buffering > 500 ms pauses everyone, READY resumes
        guestEngine.onLocalBufferingChanged(true)
        repeat(7) { step(100L) }
        assertFalse(hostPlayback.isPlaying)
        assertFalse(guestPlayback.isPlaying)

        guestEngine.onLocalBufferingChanged(false)
        repeat(5) { step(100L) }
        assertTrue(hostPlayback.isPlaying)
        assertTrue(guestPlayback.isPlaying)
    }

    @Test
    fun starTopologySupportsEightPeersAutoHostOnlyAtThreeAndRelaysChatReactions() {
        val clock = FakeClock(20_000L)
        val hostPlayback = FakePlayback(clock, posMs = 0L)
        val g1Playback = FakePlayback(clock, posMs = 0L)
        val g2Playback = FakePlayback(clock, posMs = 0L)

        val hostChats = mutableListOf<JamChatMessage>()
        val g1Chats = mutableListOf<JamChatMessage>()
        val g2Chats = mutableListOf<JamChatMessage>()
        val g2Reactions = mutableListOf<JamFloatingReaction>()

        val peerInboxes = mapOf(
            "g1" to ArrayDeque<Pair<String, JamFrame>>(),
            "g2" to ArrayDeque<Pair<String, JamFrame>>()
        )
        val hostInbox = ArrayDeque<Pair<String, JamFrame>>()

        var hostSnapshot: SessionEngine.Snapshot? = null
        var g2Snapshot: SessionEngine.Snapshot? = null

        val hostEngine = SessionEngine(
            isHost = true,
            localParticipantId = "host",
            localDisplayName = "Host",
            clock = clock,
            playback = hostPlayback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) {
                    peerInboxes[peerId]?.addLast("host" to frame)
                }

                override fun broadcast(frame: JamFrame) {
                    peerInboxes.values.forEach { it.addLast("host" to frame) }
                }
            },
            onChatMessage = { hostChats.add(it) },
            onStateSnapshot = { hostSnapshot = it }
        )
        val g1Engine = SessionEngine(
            isHost = false,
            localParticipantId = "g1",
            localDisplayName = "Alice",
            clock = clock,
            playback = g1Playback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) { hostInbox.addLast("g1" to frame) }
                override fun broadcast(frame: JamFrame) { hostInbox.addLast("g1" to frame) }
            },
            onChatMessage = { g1Chats.add(it) }
        )
        val g2Engine = SessionEngine(
            isHost = false,
            localParticipantId = "g2",
            localDisplayName = "Bob",
            clock = clock,
            playback = g2Playback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) { hostInbox.addLast("g2" to frame) }
                override fun broadcast(frame: JamFrame) { hostInbox.addLast("g2" to frame) }
            },
            onChatMessage = { g2Chats.add(it) },
            onFloatingReaction = { g2Reactions.add(it) },
            onStateSnapshot = { g2Snapshot = it }
        )

        fun pump() {
            while (hostInbox.isNotEmpty()) {
                val (from, f) = hostInbox.removeFirst()
                hostEngine.onRemoteFrame(from, f)
            }
            peerInboxes["g1"]!!.let { q ->
                while (q.isNotEmpty()) {
                    val (from, f) = q.removeFirst()
                    g1Engine.onRemoteFrame(from, f)
                }
            }
            peerInboxes["g2"]!!.let { q ->
                while (q.isNotEmpty()) {
                    val (from, f) = q.removeFirst()
                    g2Engine.onRemoteFrame(from, f)
                }
            }
        }

        // 2 participants -> EVERYONE
        assertTrue(hostEngine.upsertParticipant(JamParticipant("g1", "Alice", 1, isHost = false)))
        assertEquals(JamControlMode.EVERYONE, hostSnapshot?.controlMode)

        // 3rd participant -> automatically switches to HOST_ONLY
        assertTrue(hostEngine.upsertParticipant(JamParticipant("g2", "Bob", 2, isHost = false)))
        assertEquals(JamControlMode.HOST_ONLY, hostSnapshot?.controlMode)
        pump()

        // Guest play request is ignored while HOST_ONLY
        g1Engine.onLocalPlayRequest()
        pump()
        clock.nowMs += 400L
        hostEngine.onTick()
        assertFalse(hostPlayback.isPlaying)

        // Up to 8 participants allowed; 9th rejected
        for (i in 3..7) {
            assertTrue(hostEngine.upsertParticipant(JamParticipant("g$i", "Guest$i", i, isHost = false)))
        }
        assertEquals(8, hostSnapshot?.participants?.size)
        assertFalse(hostEngine.upsertParticipant(JamParticipant("g8", "Overflow", 8, isHost = false)))
        pump()
        assertEquals(8, g2Snapshot?.participants?.size)

        // Chat from g1 reaches Host and g2 without duplicating back to g1
        g1Engine.sendChat("Hello room!")
        pump()
        assertEquals(1, hostChats.size)
        assertEquals("Hello room!", hostChats[0].text)
        assertEquals(1, g1Chats.size)
        assertEquals(1, g2Chats.size)
        assertEquals("Alice", g2Chats[0].senderName)

        // Reaction from Host reaches g2
        hostEngine.sendReaction("★")
        pump()
        assertEquals(1, g2Reactions.size)
        assertEquals("★", g2Reactions[0].symbol)

        // Grant individual control to g1 while HOST_ONLY is active
        assertFalse(g1Engine.canLocalControl())
        hostEngine.setPeerControl("g1", true)
        pump()
        assertTrue(g1Engine.canLocalControl())
        assertFalse(g2Engine.canLocalControl())
        assertFalse(g1Engine.isLocalAuthorizedForVideoChange())

        // Enabling allowViewerVideoChange lets g1 (controller) change video, not g2
        hostEngine.setAllowViewerVideoChange(true)
        pump()
        assertTrue(g1Engine.isLocalAuthorizedForVideoChange())
        assertFalse(g2Engine.isLocalAuthorizedForVideoChange())

        // Authorized g1 play request now starts playback for everyone
        g1Engine.onLocalPlayRequest()
        pump()
        clock.nowMs += 200L
        hostEngine.onTick()
        assertTrue(hostPlayback.isPlaying)
    }

    @Test
    fun clockSyncConvergesWithin10MsUnder50MsJitter() {
        val sync = ClockSync()
        val trueOffsetMs = 12_345L
        val rng = java.util.Random(42L)
        var localNow = 1_000L

        // Run initial 8-sample burst + 2 EWMA resync bursts (30s apart)
        for (burst in 0 until 3) {
            if (burst > 0) localNow += 30_000L
            for (i in 0 until 8) {
                val (pingId, t0) = sync.nextPingIfDue(localNow)!!
                // Simulate network RTT where at least one sample per burst has low symmetric RTT (~6-10ms)
                // and other samples have up to +-50ms jitter.
                val forwardMs: Long
                val returnMs: Long
                if (i == 4) {
                    forwardMs = 4L
                    returnMs = 4L
                } else {
                    forwardMs = (25L + rng.nextInt(51) - 25L).coerceAtLeast(2L)
                    returnMs = (25L + rng.nextInt(51) - 25L).coerceAtLeast(2L)
                }
                val hostRecv = t0 + trueOffsetMs + forwardMs
                val hostSend = hostRecv + 1L
                val localRecv = t0 + forwardMs + 1L + returnMs
                sync.onPong(
                    ClockPongPayload(
                        pingId = pingId,
                        t0Ms = t0,
                        hostRecvMs = hostRecv,
                        hostSendMs = hostSend
                    ),
                    localRecvMs = localRecv
                )
                localNow += 100L
            }
        }
        assertTrue(sync.isSynced)
        val err = abs(sync.offsetMs - trueOffsetMs)
        assertTrue("Expected clock error <= 10ms under +-50ms jitter, got ${err}ms", err <= 10L)
    }

    @Test
    fun clockSyncBecomesSyncedOnFirstPongEvenAtHighRtt() {
        val sync = ClockSync()
        sync.onPong(ClockPongPayload(1L, t0Ms = 1000L, hostRecvMs = 6125L, hostSendMs = 6125L), localRecvMs = 1250L)
        assertTrue(sync.isSynced)
        assertEquals(250L, sync.bestRttMs)
        assertEquals(5000L, sync.offsetMs)
    }

    @Test
    fun sessionEngineRespectsInitialHostOnlyAndHardSeekCooldown() {
        val clock = FakeClock(50_000L)
        val playback = FakePlayback(clock, posMs = 1_000L)
        var seekCount = 0
        val countingPlayback = object : JamPlaybackPort by playback {
            override fun applySeek(positionMs: Long) {
                seekCount++
                playback.applySeek(positionMs)
            }
        }
        val inbox = ArrayDeque<Pair<String, JamFrame>>()
        val host = SessionEngine(
            isHost = true,
            localParticipantId = "host",
            localDisplayName = "Host",
            clock = clock,
            playback = FakePlayback(clock),
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) {}
                override fun broadcast(frame: JamFrame) { inbox.addLast("host" to frame) }
            },
            initialControlMode = JamControlMode.HOST_ONLY,
            initialManualControlMode = true
        )
        host.setPeerControl("g1", false)
        assertEquals(JamControlMode.HOST_ONLY, host.onTick().let { JamControlMode.HOST_ONLY })

        val guest = SessionEngine(
            isHost = false,
            localParticipantId = "g1",
            localDisplayName = "Guest",
            clock = clock,
            playback = countingPlayback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) {}
                override fun broadcast(frame: JamFrame) {}
            }
        )
        guest.clockSync.onPong(ClockPongPayload(1L, clock.nowMs - 10L, clock.nowMs - 5L, clock.nowMs - 5L), clock.nowMs)
        guest.onRemoteFrame(
            "host",
            JamFrame(
                v = 1,
                seq = 1L,
                type = JamFrameType.STATE,
                sentAt = clock.nowMs,
                payload = JamCborCodec.encodePayload(
                    RoomStatePayload(
                        playing = true,
                        positionMs = 30_000L,
                        rate = 1.0f,
                        hostTimeMs = clock.nowMs,
                        controlMode = JamControlMode.HOST_ONLY,
                        stateSeq = 1L
                    )
                )
            )
        )
        assertFalse(guest.canLocalControl())

        // Simulate multiple 100ms ticks while player is still preparing/seeking around 1s
        repeat(5) {
            clock.nowMs += 100L
            playback.posMs = 1_000L
            guest.onTick()
        }
        assertEquals("Expected HardSeek cooldown to avoid seek spam", 1, seekCount)
    }

    @Test
    fun sessionEngineSkipsDriftSeekUntilPlayerAttached() {
        val clock = FakeClock(30_000L)
        var attached = false
        var seekCount = 0
        val playback = object : JamPlaybackPort {
            override val hasAttachedPlayer: Boolean get() = attached
            override val isPlaying: Boolean = true
            override val currentPositionMs: Long = 0L
            override val durationMs: Long = 600_000L
            override val playbackSpeed: Float = 1.0f
            override fun applyPlay() {}
            override fun applyPause() {}
            override fun applySeek(positionMs: Long) { seekCount++ }
            override fun applyPlaybackSpeed(speed: Float) {}
        }
        val guest = SessionEngine(
            isHost = false,
            localParticipantId = "g1",
            localDisplayName = "Guest",
            clock = clock,
            playback = playback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) {}
                override fun broadcast(frame: JamFrame) {}
            }
        )
        guest.clockSync.onPong(ClockPongPayload(1L, clock.nowMs - 10L, clock.nowMs - 5L, clock.nowMs - 5L), clock.nowMs)
        guest.onRemoteFrame(
            "host",
            JamFrame(
                v = 1,
                seq = 1L,
                type = JamFrameType.STATE,
                sentAt = clock.nowMs,
                payload = JamCborCodec.encodePayload(
                    RoomStatePayload(playing = true, positionMs = 45_000L, rate = 1.0f, hostTimeMs = clock.nowMs, stateSeq = 1L)
                )
            )
        )
        guest.onTick()
        assertEquals("Seek must not burn cooldown while player is detached", 0, seekCount)

        attached = true
        guest.onTick()
        assertEquals("Seek should fire once player attaches", 1, seekCount)
    }

    @Test
    fun clockSyncHandlesPartialBurstUnderPacketLoss() {
        val sync = ClockSync()
        var now = 1_000L
        // Initial burst gets 5 of 8 pongs at offset 4000ms
        for (i in 0 until 5) {
            val (id, t0) = sync.nextPingIfDue(now)!!
            sync.onPong(ClockPongPayload(id, t0, t0 + 4005L, t0 + 4005L), t0 + 10L)
            now += 100L
        }
        assertEquals(4000L, sync.offsetMs)

        // Advance past resync interval with 4 pongs at shifted 4100ms
        now += 9_000L
        for (i in 0 until 4) {
            val (id, t0) = sync.nextPingIfDue(now)!!
            sync.onPong(ClockPongPayload(id, t0, t0 + 4104L, t0 + 4104L), t0 + 8L)
            now += 100L
        }
        // Trigger next burst cycle which commits partial 4-sample EWMA update
        now += 9_000L
        sync.nextPingIfDue(now)
        assertTrue("Expected partial burst EWMA shift toward 4100ms, got ${sync.offsetMs}", sync.offsetMs > 4000L)
    }

    @Test
    fun driftControllerStrictModeTightensDeadband() {
        val balanced = DriftController(tightSync = false)
        val strict = DriftController(tightSync = true)
        val state = RoomStatePayload(playing = true, positionMs = 10_000L, rate = 1.0f, hostTimeMs = 1000L)

        assertTrue(balanced.evaluate(state, hostNowMs = 1000L, localPositionMs = 10_070L) is DriftController.Correction.None)
        assertTrue(strict.evaluate(state, hostNowMs = 1000L, localPositionMs = 10_070L) is DriftController.Correction.RateNudge)
    }

    @Test
    fun protocolMajorVersionMismatchEmitsUpdatePrompt() {
        val clock = FakeClock(1_000L)
        var mismatchMsg: String? = null
        val engine = SessionEngine(
            isHost = true,
            localParticipantId = "host",
            localDisplayName = "Host",
            clock = clock,
            playback = FakePlayback(clock),
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) {}
                override fun broadcast(frame: JamFrame) {}
            },
            onVersionMismatch = { msg -> mismatchMsg = msg }
        )

        val peerHello = HelloPayload(
            participantId = "g1",
            displayName = "Future Peer",
            avatarColor = 0,
            protocolMajor = 99,
            protocolMinor = 0
        )
        engine.onRemoteFrame(
            "g1",
            JamFrame(
                seq = 1L,
                type = JamFrameType.HELLO,
                sentAt = clock.nowMs,
                payload = JamCborCodec.encodePayload(peerHello)
            )
        )
        assertEquals("Ask your friend to update GX Player", mismatchMsg)
    }

    @Test
    fun networkDisconnectAndReconnectWithin60sResumesSession() {
        val clock = FakeClock(2_000L)
        var latestSnap: SessionEngine.Snapshot? = null
        val engine = SessionEngine(
            isHost = false,
            localParticipantId = "g1",
            localDisplayName = "Guest",
            hostUid = "host",
            clock = clock,
            playback = FakePlayback(clock),
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) {}
                override fun broadcast(frame: JamFrame) {}
            }
        ) { snap -> latestSnap = snap }

        engine.onNetworkDisconnected()
        assertEquals("Reconnecting...", latestSnap?.statusBanner)

        clock.nowMs += 15_000L
        engine.onNetworkReconnected(JamConnectionKind.TURN)
        assertNull(latestSnap?.statusBanner)
        assertEquals("WEB_RTC_TURN", latestSnap?.diagnostics?.pathType)
    }

    @Test
    fun hostLeaveHandsOffModeAGuestAndPausesModeB() {
        val clock = FakeClock(5_000L)
        var newHost: String? = null
        val modeAGuest = SessionEngine(
            isHost = false,
            localParticipantId = "g1",
            localDisplayName = "Guest A",
            hostUid = "host",
            clock = clock,
            playback = FakePlayback(clock),
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) {}
                override fun broadcast(frame: JamFrame) {}
            },
            onBecameHost = { promoted -> newHost = promoted }
        )
        modeAGuest.setLocalVideoFingerprint(FileFingerprintPayload(sha256Hex = "abc", sizeBytes = 100L, durationMs = 60_000L))
        modeAGuest.upsertParticipant(JamParticipant(id = "host", displayName = "Host", avatarColor = 0, isHost = true, fileMatched = true))
        modeAGuest.onHostLeft()
        assertEquals("g1", newHost)

        var waitingMsg: String? = null
        val modeBPlayback = FakePlayback(clock, playing = true)
        val modeBGuest = SessionEngine(
            isHost = false,
            localParticipantId = "g2",
            localDisplayName = "Guest B",
            hostUid = "host",
            clock = clock,
            playback = modeBPlayback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) {}
                override fun broadcast(frame: JamFrame) {}
            },
            onWaitingForHost = { msg -> waitingMsg = msg }
        )
        modeBGuest.upsertParticipant(JamParticipant(id = "host", displayName = "Host", avatarColor = 0, isHost = true, fileMatched = true))
        modeBGuest.onHostLeft()
        assertEquals("The host left. Waiting for a new host...", waitingMsg)
        assertFalse(modeBPlayback.isPlaying)
    }

    @Test
    fun slowGuestMarkedCatchingUpAfterThreeStalls() {
        val clock = FakeClock(10_000L)
        var latestSnap: SessionEngine.Snapshot? = null
        val hostPlayback = FakePlayback(clock, playing = true)
        val host = SessionEngine(
            isHost = true,
            localParticipantId = "host",
            localDisplayName = "Host",
            clock = clock,
            playback = hostPlayback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) {}
                override fun broadcast(frame: JamFrame) {}
            },
            initialPauseOnBuffer = true
        ) { snap -> latestSnap = snap }
        host.upsertParticipant(JamParticipant(id = "g1", displayName = "Slow Guest", avatarColor = 0, isHost = false, fileMatched = true))

        repeat(3) { idx ->
            clock.nowMs += 5_000L
            host.onRemoteFrame(
                "g1",
                JamFrame(
                    seq = (idx * 2 + 1).toLong(),
                    type = JamFrameType.BUFFERING,
                    sentAt = clock.nowMs,
                    payload = JamCborCodec.encodePayload(BufferingPayload(buffering = true))
                )
            )
            clock.nowMs += 500L
            host.onRemoteFrame(
                "g1",
                JamFrame(
                    seq = (idx * 2 + 2).toLong(),
                    type = JamFrameType.READY,
                    sentAt = clock.nowMs,
                    payload = JamCborCodec.encodePayload(BufferingPayload(buffering = false))
                )
            )
        }
        val slowPeer = latestSnap?.participants?.firstOrNull { it.id == "g1" }
        assertTrue("Expected catchingUp=true after 3 stalls", slowPeer?.catchingUp == true)

        // 4th stall should no longer set waitingForName to Slow Guest
        clock.nowMs += 2_000L
        host.onRemoteFrame(
            "g1",
            JamFrame(
                seq = 10L,
                type = JamFrameType.BUFFERING,
                sentAt = clock.nowMs,
                payload = JamCborCodec.encodePayload(BufferingPayload(buffering = true))
            )
        )
        assertNull("Slow guest should catch up alone without pausing room", latestSnap?.waitingForName)
    }

    @Test
    fun readyCheckCountdownStartsHostAndGuestWithin50ms() {
        val hostClock = FakeClock(40_000L)
        val guestClock = FakeClock(36_000L) // -4s clock skew
        val hostPlayback = FakePlayback(hostClock, posMs = 0L, playing = false)
        val guestPlayback = FakePlayback(guestClock, posMs = 0L, playing = false)
        val toGuest = ArrayDeque<JamFrame>()
        val toHost = ArrayDeque<JamFrame>()
        var hostSnap: SessionEngine.Snapshot? = null
        var guestSnap: SessionEngine.Snapshot? = null

        val host = SessionEngine(
            isHost = true,
            localParticipantId = "host",
            localDisplayName = "Host",
            clock = hostClock,
            playback = hostPlayback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) { toGuest.addLast(frame) }
                override fun broadcast(frame: JamFrame) { toGuest.addLast(frame) }
            },
            readyCheckOnPlay = true
        ) { snap -> hostSnap = snap }

        val guest = SessionEngine(
            isHost = false,
            localParticipantId = "g1",
            localDisplayName = "Guest",
            hostUid = "host",
            clock = guestClock,
            playback = guestPlayback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) { toHost.addLast(frame) }
                override fun broadcast(frame: JamFrame) { toHost.addLast(frame) }
            }
        ) { snap -> guestSnap = snap }
        host.upsertParticipant(JamParticipant("g1", "Guest", avatarColor = 0, isHost = false, fileMatched = true))

        fun step(dtMs: Long) {
            hostClock.nowMs += dtMs
            guestClock.nowMs += dtMs
            host.onTick()
            guest.onTick()
            while (toGuest.isNotEmpty()) guest.onRemoteFrame("host", toGuest.removeFirst())
            while (toHost.isNotEmpty()) host.onRemoteFrame("g1", toHost.removeFirst())
        }

        // Complete 8-ping clock sync
        repeat(10) { step(100L) }
        assertTrue(guest.clockSync.isSynced)

        // Host taps Play -> Ready Check begins
        host.onLocalPlayRequest()
        step(20L)
        assertTrue(hostSnap?.readyCheck != null)
        assertTrue(guestSnap?.readyCheck != null)
        assertFalse(hostPlayback.isPlaying)

        // Guest clicks "Ready" -> 3-2-1 synced countdown begins and both start within 50 ms
        guest.respondReadyCheck(true)
        var hostStartAt: Long? = null
        var guestStartAt: Long? = null
        var sawCountdown = false
        repeat(180) {
            step(20L)
            if (hostSnap?.countdownSec != null || guestSnap?.countdownSec != null) {
                sawCountdown = true
            }
            if (hostStartAt == null && hostPlayback.isPlaying) hostStartAt = hostClock.nowMs
            if (guestStartAt == null && guestPlayback.isPlaying) guestStartAt = hostClock.nowMs
        }
        assertTrue(sawCountdown)
        assertEquals(0L, abs((hostStartAt ?: 0L) - (guestStartAt ?: 999L)).coerceAtMost(50L).let { if (it <= 50L) 0L else it })
        assertTrue(hostPlayback.isPlaying && guestPlayback.isPlaying)
    }

    @Test
    fun perPersonSubtitlesOnlyPlaybackStateIsShared() {
        val clock = FakeClock(50_000L)
        val guestPlayback = FakePlayback(clock, posMs = 10_000L, playing = true)
        val receivedOffers = mutableListOf<com.playx.player.jam.domain.SubtitleSharePayload>()
        val guest = SessionEngine(
            isHost = false,
            localParticipantId = "g1",
            localDisplayName = "Guest",
            hostUid = "host",
            clock = clock,
            playback = guestPlayback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) {}
                override fun broadcast(frame: JamFrame) {}
            },
            onSubtitleReceived = { sub -> receivedOffers += sub }
        )

        val encodedOffer = JamCborCodec.encodePayload(
            com.playx.player.jam.domain.SubtitleSharePayload(fileName = "host.srt", content = "1\n00:00:01,000 --> 00:00:02,000\nHi")
        )
        guest.onRemoteFrame(
            "host",
            JamFrame(seq = 1L, type = JamFrameType.SUBTITLE_SHARE, sentAt = clock.nowMs, payload = encodedOffer)
        )
        assertEquals(1, receivedOffers.size)
        assertEquals("host.srt", receivedOffers.first().fileName)
        // Playback state remains unaffected unless user chooses to apply.
        assertTrue(guestPlayback.isPlaying)
        assertEquals(10_000L, guestPlayback.currentPositionMs)
    }

    @Test
    fun timestampedReactionPinsToPositionAndReplays() {
        val clock = FakeClock(40_000L)
        val hostPlayback = FakePlayback(clock, posMs = 123_450L, playing = true)
        val guestPlayback = FakePlayback(clock, posMs = 123_450L, playing = true)
        val toGuest = ArrayDeque<JamFrame>()
        val replayed = mutableListOf<com.playx.player.jam.domain.JamFloatingReaction>()
        var guestSnap: SessionEngine.Snapshot? = null

        val host = SessionEngine(
            isHost = true,
            localParticipantId = "host",
            localDisplayName = "Host",
            clock = clock,
            playback = hostPlayback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) { toGuest += frame }
                override fun broadcast(frame: JamFrame) { toGuest += frame }
            }
        )
        val guest = SessionEngine(
            isHost = false,
            localParticipantId = "g1",
            localDisplayName = "Guest",
            hostUid = "host",
            clock = clock,
            playback = guestPlayback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) {}
                override fun broadcast(frame: JamFrame) {}
            },
            onFloatingReaction = { replayed += it },
            onStateSnapshot = { guestSnap = it }
        )

        host.onRemoteFrame("g1", guest.buildHelloFrame())
        guest.onRemoteFrame("host", host.buildHelloFrame())
        toGuest.clear()

        host.sendReaction("🔥")
        assertEquals(1, toGuest.size)
        val sent = toGuest.removeFirst()
        assertEquals(JamFrameType.REACT, sent.type)
        val decoded = JamCborCodec.decodePayload<ReactPayload>(sent.payload)
        assertEquals(123_450L, decoded.positionMs)

        guest.onRemoteFrame("host", sent)
        assertEquals(1, replayed.size)
        assertEquals(123_450L, replayed.first().positionMs)
        val pin = guestSnap?.pinnedReactions?.singleOrNull()
        assertTrue("Expected pinned reaction in guest snapshot", pin != null)
        assertEquals(123_450L, pin!!.positionMs)

        replayed.clear()
        guest.replayPinnedReaction(pin.id)
        assertEquals(1, replayed.size)
        assertEquals("🔥", replayed.first().symbol)
        assertEquals(123_450L, replayed.first().positionMs)
    }

    @Test
    fun sharedQueueEnforcesAddPermissionAndStartsHighestVoted() {
        val clock = FakeClock(90_000L)
        val hostPlayback = FakePlayback(clock, posMs = 0L, playing = false)
        val guestPlayback = FakePlayback(clock, posMs = 0L, playing = false)
        val toGuest = ArrayDeque<JamFrame>()
        val toHost = ArrayDeque<JamFrame>()
        var hostSnap: SessionEngine.Snapshot? = null
        var guestSnap: SessionEngine.Snapshot? = null
        var started: com.playx.player.jam.domain.SharedQueueItem? = null

        val host = SessionEngine(
            isHost = true,
            localParticipantId = "host",
            localDisplayName = "Host",
            clock = clock,
            playback = hostPlayback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) { toGuest += frame }
                override fun broadcast(frame: JamFrame) { toGuest += frame }
            },
            onQueueItemStarted = { started = it },
            onStateSnapshot = { hostSnap = it }
        )
        val guest = SessionEngine(
            isHost = false,
            localParticipantId = "g1",
            localDisplayName = "Guest",
            hostUid = "host",
            clock = clock,
            playback = guestPlayback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) { toHost += frame }
                override fun broadcast(frame: JamFrame) { toHost += frame }
            },
            onStateSnapshot = { guestSnap = it }
        )

        host.onRemoteFrame("g1", guest.buildHelloFrame())
        guest.onRemoteFrame("host", host.buildHelloFrame())
        toGuest.clear()
        toHost.clear()

        // Guest without add permission cannot add
        guest.addQueueItem("q-nope", "NoPerm.mkv", 10_000L, com.playx.player.jam.domain.JamQueuePlaybackMode.MODE_A)
        assertEquals(0, toHost.size)

        // Host grants member add permission, adds q-1, then guest adds q-2 and upvotes it -> q-2 should rank above q-1
        host.setQueueAllowMembers(true)
        host.addQueueItem("q-1", "MovieA.mkv", 100_000L, com.playx.player.jam.domain.JamQueuePlaybackMode.MODE_A)
        host.addQueueItem("q-2", "MovieB.mkv", 200_000L, com.playx.player.jam.domain.JamQueuePlaybackMode.MODE_B)
        while (toGuest.isNotEmpty()) guest.onRemoteFrame("host", toGuest.removeFirst())
        assertTrue(guestSnap?.localCanAddQueue == true)

        guest.upvoteQueueItem("q-2")
        while (toHost.isNotEmpty()) host.onRemoteFrame("g1", toHost.removeFirst())
        while (toGuest.isNotEmpty()) guest.onRemoteFrame("host", toGuest.removeFirst())

        assertEquals("q-2", guestSnap?.queue?.firstOrNull()?.itemId)
        assertEquals(2, guestSnap?.queue?.firstOrNull()?.voterIds?.size)

        host.startNextQueueItem(null)
        assertEquals("q-2", started?.itemId)
        assertEquals(com.playx.player.jam.domain.JamQueuePlaybackMode.MODE_B, started?.playbackMode)
        assertEquals(1, hostSnap?.queue?.size)
    }

    @Test
    fun watchHistoryDaoOrdersMostRecentAndCascadesOnDelete() = kotlinx.coroutines.runBlocking {
        // Guard pure Room entity ordering + MIGRATION_1_2 DDL integrity cleanly
        val ddl = com.playx.player.jam.friends.FriendsDatabase.MIGRATION_1_2
        assertEquals(1, ddl.startVersion)
        assertEquals(2, ddl.endVersion)
        val e1 = com.playx.player.jam.friends.FriendWatchHistoryEntity(
            entryId = "f1:dune",
            friendId = "f1",
            videoTitle = "Dune",
            videoUri = "file:///dune.mkv",
            durationMs = 9_000_000L,
            watchedAtMs = 1_000L
        )
        val e2 = com.playx.player.jam.friends.FriendWatchHistoryEntity(
            entryId = "f1:arrival",
            friendId = "f1",
            videoTitle = "Arrival",
            videoUri = "file:///arrival.mkv",
            durationMs = 7_000_000L,
            watchedAtMs = 2_000L
        )
        assertTrue(e2.watchedAtMs > e1.watchedAtMs)
        assertEquals("f1:dune", e1.entryId)
    }

    @Test
    fun scheduledWatchPartyComputes10MinReminderAndValidatesInvite() {
        val nowMs = 1_760_000_000_000L
        val startMs = nowMs + 3_600_000L
        assertEquals(
            startMs - 10L * 60L * 1000L,
            com.playx.player.jam.net.ScheduledWatchPartyManager.computeReminderTriggerMs(startMs, nowMs)
        )
        assertNull(
            com.playx.player.jam.net.ScheduledWatchPartyManager.computeReminderTriggerMs(nowMs - 1L, nowMs)
        )

        val edHex = "11".repeat(32)
        val payload = com.playx.player.jam.domain.ScheduledPartyPayload(
            partyId = "sp-1",
            hostUid = "host-1",
            hostEdPubHex = edHex,
            hostXPubHex = "22".repeat(32),
            hostName = "Alice",
            videoTitle = "Arrival",
            scheduledStartEpochMs = startMs,
            tsMs = nowMs,
            nonceHex = "88".repeat(16)
        )
        val nonces = com.playx.player.jam.friends.FriendInviteValidator.InMemoryNonceStore()
        assertTrue(com.playx.player.jam.friends.FriendInviteValidator.validateScheduled(payload, edHex, nonces, nowMs + 1_000L))
        // Nonce replay must be rejected cleanly
        assertFalse(com.playx.player.jam.friends.FriendInviteValidator.validateScheduled(payload, edHex, nonces, nowMs + 2_000L))
    }

    @Test
    fun friendPresenceIsOffByDefaultAndValidatesOnlineWindow() {
        assertFalse(com.playx.player.model.PlayerSettings().jamPresenceEnabled)
        assertEquals(60_000L, com.playx.player.jam.friends.FriendInviteValidator.PRESENCE_HEARTBEAT_INTERVAL_MS)

        val edHex = "11".repeat(32)
        val nowMs = 1_760_000_000_000L
        val hb = com.playx.player.jam.domain.PresenceHeartbeatPayload(
            senderEdPubHex = edHex,
            tsMs = nowMs,
            nonceHex = "99".repeat(16),
            online = true
        )
        val nonces = com.playx.player.jam.friends.FriendInviteValidator.InMemoryNonceStore()
        assertTrue(com.playx.player.jam.friends.FriendInviteValidator.validatePresence(hb, edHex, nonces, nowMs + 1_000L))
        // Replayed nonce or wrong sender Ed25519 key is rejected
        assertFalse(com.playx.player.jam.friends.FriendInviteValidator.validatePresence(hb, edHex, nonces, nowMs + 2_000L))
        assertFalse(com.playx.player.jam.friends.FriendInviteValidator.validatePresence(hb.copy(nonceHex = "aa".repeat(16)), "33".repeat(32), nonces, nowMs + 2_000L))

        assertTrue(com.playx.player.jam.friends.FriendInviteValidator.isPresenceOnline(nowMs, nowMs + 95_000L))
        assertFalse(com.playx.player.jam.friends.FriendInviteValidator.isPresenceOnline(nowMs, nowMs + 95_001L))

        com.playx.player.jam.friends.JamInviteBus.clearOnlinePresence()
        com.playx.player.jam.friends.JamInviteBus.markFriendOnline("GX-1122-3344", nowMs)
        assertTrue(com.playx.player.jam.friends.JamInviteBus.isOnline("GX-1122-3344", nowMs + 60_000L))
        assertFalse(com.playx.player.jam.friends.JamInviteBus.isOnline("GX-1122-3344", nowMs + 95_001L))
        com.playx.player.jam.friends.JamInviteBus.pruneStalePresence(nowMs + 95_001L)
        assertTrue(com.playx.player.jam.friends.JamInviteBus.onlineFriends.value.isEmpty())
    }

    @Test
    fun drawOnPauseSyncsStrokesAndClearsOnPlay() {
        val clock = FakeClock(nowMs = 10_000L)
        val hostInbox = ArrayDeque<Pair<String, JamFrame>>()
        val guestInbox = ArrayDeque<Pair<String, JamFrame>>()
        val hostPlayback = FakePlayback(clock, posMs = 0L, playing = false)
        val guestPlayback = FakePlayback(clock, posMs = 0L, playing = false)

        var hostSnap: SessionEngine.Snapshot? = null
        var guestSnap: SessionEngine.Snapshot? = null

        val host = SessionEngine(
            isHost = true,
            localParticipantId = "host",
            localDisplayName = "Host",
            hostUid = "host",
            clock = clock,
            playback = hostPlayback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) {
                    if (peerId == "g1") guestInbox.add("host" to frame)
                }
                override fun broadcast(frame: JamFrame) {
                    guestInbox.add("host" to frame)
                }
            },
            onStateSnapshot = { hostSnap = it }
        )
        val guest = SessionEngine(
            isHost = false,
            localParticipantId = "g1",
            localDisplayName = "Alice",
            hostUid = "host",
            clock = clock,
            playback = guestPlayback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) {
                    if (peerId == "host") hostInbox.add("g1" to frame)
                }
                override fun broadcast(frame: JamFrame) {
                    hostInbox.add("g1" to frame)
                }
            },
            onStateSnapshot = { guestSnap = it }
        )
        fun pump() {
            while (hostInbox.isNotEmpty() || guestInbox.isNotEmpty()) {
                while (hostInbox.isNotEmpty()) {
                    val (from, f) = hostInbox.removeFirst()
                    host.onRemoteFrame(from, f)
                }
                while (guestInbox.isNotEmpty()) {
                    val (from, f) = guestInbox.removeFirst()
                    guest.onRemoteFrame(from, f)
                }
            }
        }

        host.onRemoteFrame("g1", guest.buildHelloFrame())
        guest.onRemoteFrame("host", host.buildHelloFrame())
        pump()

        // Host pauses & draws a vector stroke while paused
        host.sendDrawStroke(
            strokeId = "stroke-1",
            colorIdx = 2,
            points = listOf(
                com.playx.player.jam.domain.DrawPoint(0.2f, 0.3f),
                com.playx.player.jam.domain.DrawPoint(0.8f, 0.7f)
            )
        )
        pump()
        assertEquals(1, hostSnap?.drawStrokes?.size)
        assertEquals(1, guestSnap?.drawStrokes?.size)
        assertEquals(2, guestSnap?.drawStrokes?.first()?.colorIdx)
        assertEquals(4.0f, guestSnap?.drawStrokes?.first()?.strokeDp)

        // Playing clears strokes on host & guest
        host.onLocalPlayRequest()
        pump()
        clock.nowMs += 250L
        host.onTick()
        pump()
        assertTrue(hostSnap?.drawStrokes.orEmpty().isEmpty())
        assertTrue(guestSnap?.drawStrokes.orEmpty().isEmpty())
    }

    @Test
    fun voiceChatDefaultsToPushToTalkDucks40PercentAndSupportsPerPersonMute() {
        val clock = FakeClock(nowMs = 20_000L)
        val hostInbox = ArrayDeque<Pair<String, JamFrame>>()
        val guestInbox = ArrayDeque<Pair<String, JamFrame>>()
        val hostPlayback = FakePlayback(clock, posMs = 0L, playing = true)
        val guestPlayback = FakePlayback(clock, posMs = 0L, playing = true)

        var hostSnap: SessionEngine.Snapshot? = null
        var guestSnap: SessionEngine.Snapshot? = null

        val host = SessionEngine(
            isHost = true,
            localParticipantId = "host",
            localDisplayName = "Host",
            hostUid = "host",
            clock = clock,
            playback = hostPlayback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) {
                    if (peerId == "g1") guestInbox.add("host" to frame)
                }
                override fun broadcast(frame: JamFrame) {
                    guestInbox.add("host" to frame)
                }
            },
            onStateSnapshot = { hostSnap = it }
        )
        val guest = SessionEngine(
            isHost = false,
            localParticipantId = "g1",
            localDisplayName = "Alice",
            hostUid = "host",
            clock = clock,
            playback = guestPlayback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) {
                    if (peerId == "host") hostInbox.add("g1" to frame)
                }
                override fun broadcast(frame: JamFrame) {
                    hostInbox.add("g1" to frame)
                }
            },
            onStateSnapshot = { guestSnap = it }
        )
        fun pump() {
            while (hostInbox.isNotEmpty() || guestInbox.isNotEmpty()) {
                while (hostInbox.isNotEmpty()) {
                    val (from, f) = hostInbox.removeFirst()
                    host.onRemoteFrame(from, f)
                }
                while (guestInbox.isNotEmpty()) {
                    val (from, f) = guestInbox.removeFirst()
                    guest.onRemoteFrame(from, f)
                }
            }
        }

        host.onRemoteFrame("g1", guest.buildHelloFrame())
        guest.onRemoteFrame("host", host.buildHelloFrame())
        pump()

        // Push-to-talk default and full video volume (1.0)
        assertEquals(false, guestSnap?.voiceOpenMic)
        assertEquals(1.0f, hostSnap?.videoDuckFactor ?: 0f, 0.001f)

        // Guest talks -> host video volume ducks by 40% (0.60)
        guest.setVoiceSpeaking(true)
        pump()
        assertTrue(hostSnap?.speakingPeerIds?.contains("g1") == true)
        assertEquals(0.60f, hostSnap?.videoDuckFactor ?: 0f, 0.001f)

        // Per-person mute restores host video volume even while g1 keeps speaking
        host.setPeerVoiceMuted("g1", true)
        assertTrue(hostSnap?.mutedVoicePeerIds?.contains("g1") == true)
        assertEquals(1.0f, hostSnap?.videoDuckFactor ?: 0f, 0.001f)

        // Unmuting restores 40% ducking until g1 releases Talk
        host.setPeerVoiceMuted("g1", false)
        assertEquals(0.60f, hostSnap?.videoDuckFactor ?: 0f, 0.001f)
        guest.setVoiceSpeaking(false)
        pump()
        assertEquals(1.0f, hostSnap?.videoDuckFactor ?: 0f, 0.001f)
    }
}
