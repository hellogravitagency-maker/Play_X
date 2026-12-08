package com.playx.player

import com.playx.player.jam.domain.JamClock
import com.playx.player.jam.domain.JamFrame
import com.playx.player.jam.domain.JamFrameType
import com.playx.player.jam.domain.JamParticipant
import com.playx.player.jam.domain.JamPlaybackPort
import com.playx.player.jam.domain.JamTransportPort
import com.playx.player.jam.sync.SessionEngine
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.random.Random

/**
 * Deterministic discrete-event sync simulation driving [com.playx.player.jam.sync.ClockSync],
 * [com.playx.player.jam.sync.DriftController], and [SessionEngine] over a fake clock +
 * lossy/jittered network (`5..300 ms` latency, `±50 ms` jitter, `2%` packet loss).
 */
class JamSyncSimulationTest {

    private class SimClock(
        private val baseClockMs: () -> Long,
        private val skewMs: Long
    ) : JamClock {
        override fun elapsedRealtimeMs(): Long = baseClockMs() + skewMs
    }

    private class SimPlayback(
        val initialAttached: Boolean = true,
        val initialPlaying: Boolean = false,
        val initialPosMs: Long = 0L,
        val duration: Long = 3_600_000L
    ) : JamPlaybackPort {
        override var hasAttachedPlayer: Boolean = initialAttached
        override var isPlaying: Boolean = initialPlaying
        override var currentPositionMs: Long = initialPosMs
        override val durationMs: Long get() = duration
        override var playbackSpeed: Float = 1.0f

        val seekTimestampsMs = ArrayList<Long>()
        val pauseEventsMs = ArrayList<Long>()
        val playEventsMs = ArrayList<Long>()
        var currentSimNowMs: Long = 0L

        fun advance(dtMs: Long) {
            if (isPlaying) {
                currentPositionMs = (currentPositionMs + (dtMs * playbackSpeed).toLong()).coerceIn(0L, duration)
            }
        }

        override fun applyPlay() {
            if (!isPlaying) {
                isPlaying = true
                playEventsMs += currentSimNowMs
            }
        }

        override fun applyPause() {
            if (isPlaying) {
                isPlaying = false
                pauseEventsMs += currentSimNowMs
            }
        }

        override fun applySeek(positionMs: Long) {
            currentPositionMs = positionMs.coerceIn(0L, duration)
            seekTimestampsMs += currentSimNowMs
        }

        override fun applyPlaybackSpeed(speed: Float) {
            playbackSpeed = speed
        }
    }

    private data class Packet(
        val deliverAtMs: Long,
        val fromPeerId: String,
        val toPeerId: String,
        val frame: JamFrame
    ) : Comparable<Packet> {
        override fun compareTo(other: Packet): Int = deliverAtMs.compareTo(other.deliverAtMs)
    }

    private class FakeNetwork(
        private val seed: Long,
        private val baseLatencyMs: Long = 90L,
        private val jitterMs: Long = 50L,
        private val lossRate: Double = 0.02,
        private val minLatencyMs: Long = 5L,
        private val maxLatencyMs: Long = 300L
    ) {
        private val rng = Random(seed)
        private val queue = PriorityQueue<Packet>()

        fun send(nowMs: Long, fromPeerId: String, toPeerId: String, frame: JamFrame) {
            if (rng.nextDouble() < lossRate) return
            val jitter = if (jitterMs > 0L) rng.nextLong(-jitterMs, jitterMs + 1L) else 0L
            val delay = (baseLatencyMs + jitter).coerceIn(minLatencyMs, maxLatencyMs)
            queue.add(Packet(nowMs + delay, fromPeerId, toPeerId, frame))
        }

        fun drainReady(nowMs: Long): List<Packet> {
            val out = ArrayList<Packet>()
            while (queue.isNotEmpty() && queue.peek()!!.deliverAtMs <= nowMs) {
                out += queue.poll()!!
            }
            return out
        }
    }

    private fun runPlaybackSimulation(
        tightSync: Boolean,
        seed: Long,
        baseLatencyMs: Long = 90L,
        jitterMs: Long = 50L,
        lossRate: Double = 0.02,
        initialGuestOffsetMs: Long = 600L,
        durationMs: Long = 25_000L
    ): Triple<Long, List<Long>, List<Long>> {
        var simTimeMs = 1_000_000L
        val hostPlayback = SimPlayback(initialPlaying = true, initialPosMs = 30_000L)
        val guestPlayback = SimPlayback(initialPlaying = true, initialPosMs = 30_000L + initialGuestOffsetMs)
        val network = FakeNetwork(seed = seed, baseLatencyMs = baseLatencyMs, jitterMs = jitterMs, lossRate = lossRate)

        lateinit var hostEngine: SessionEngine
        lateinit var guestEngine: SessionEngine

        val hostTransport = object : JamTransportPort {
            override fun sendToPeer(peerId: String, frame: JamFrame) {
                network.send(simTimeMs, "host", peerId, frame)
            }

            override fun broadcast(frame: JamFrame) {
                network.send(simTimeMs, "host", "guest", frame)
            }
        }
        val guestTransport = object : JamTransportPort {
            override fun sendToPeer(peerId: String, frame: JamFrame) {
                network.send(simTimeMs, "guest", peerId, frame)
            }

            override fun broadcast(frame: JamFrame) {
                network.send(simTimeMs, "guest", "host", frame)
            }
        }

        hostEngine = SessionEngine(
            isHost = true,
            localParticipantId = "host",
            localDisplayName = "Host",
            clock = SimClock({ simTimeMs }, 0L),
            playback = hostPlayback,
            transport = hostTransport,
            initialPauseOnBuffer = true,
            initialTightSync = tightSync
        )
        guestEngine = SessionEngine(
            isHost = false,
            localParticipantId = "guest",
            localDisplayName = "Guest",
            clock = SimClock({ simTimeMs }, 47_500L), // 47.5s clock offset between devices
            playback = guestPlayback,
            transport = guestTransport,
            initialPauseOnBuffer = true,
            initialTightSync = tightSync
        )

        hostEngine.upsertParticipant(JamParticipant("host", "Host", avatarColor = 0, isHost = true, fileMatched = true, canControl = true))
        hostEngine.upsertParticipant(JamParticipant("guest", "Guest", avatarColor = 0, isHost = false, fileMatched = true, canControl = true))
        guestEngine.upsertParticipant(JamParticipant("host", "Host", avatarColor = 0, isHost = true, fileMatched = true, canControl = true))
        guestEngine.upsertParticipant(JamParticipant("guest", "Guest", avatarColor = 0, isHost = false, fileMatched = true, canControl = true))

        hostEngine.initializeHostFromCurrentPlayback(positionMs = 30_000L, playing = true, rate = 1.0f)

        val stepMs = 10L
        var maxSteadyStateDriftMs = 0L

        for (t in 0L..durationMs step stepMs) {
            simTimeMs = 1_000_000L + t
            hostPlayback.currentSimNowMs = simTimeMs
            guestPlayback.currentSimNowMs = simTimeMs

            for (pkt in network.drainReady(simTimeMs)) {
                when (pkt.toPeerId) {
                    "host" -> hostEngine.onRemoteFrame(pkt.fromPeerId, pkt.frame)
                    "guest" -> guestEngine.onRemoteFrame(pkt.fromPeerId, pkt.frame)
                }
            }

            hostEngine.onTick()
            guestEngine.onTick()

            hostPlayback.advance(stepMs)
            guestPlayback.advance(stepMs)

            if (t >= 20_000L) {
                val drift = abs(guestPlayback.currentPositionMs - hostPlayback.currentPositionMs)
                if (drift > maxSteadyStateDriftMs) {
                    maxSteadyStateDriftMs = drift
                }
            }
        }

        return Triple(maxSteadyStateDriftMs, guestPlayback.seekTimestampsMs, hostPlayback.pauseEventsMs)
    }

    @Test
    fun `steady state drift stays below 90ms in normal mode and 55ms in tight sync within 20s`() {
        for (seed in listOf(101L, 202L, 303L)) {
            val (normalDrift, _, _) = runPlaybackSimulation(
                tightSync = false,
                seed = seed,
                baseLatencyMs = 95L,
                jitterMs = 50L,
                lossRate = 0.02,
                initialGuestOffsetMs = 650L
            )
            assertTrue(normalDrift < 90L, "seed=$seed normal steady-state drift ${normalDrift}ms >= 90ms")

            val (tightDrift, _, _) = runPlaybackSimulation(
                tightSync = true,
                seed = seed,
                baseLatencyMs = 95L,
                jitterMs = 50L,
                lossRate = 0.02,
                initialGuestOffsetMs = 650L
            )
            assertTrue(tightDrift < 55L, "seed=$seed tight-sync steady-state drift ${tightDrift}ms >= 55ms")
        }

        // Also verify full 5..300ms latency span converges within 20s
        val (highLatencyNormal, _, _) = runPlaybackSimulation(
            tightSync = false,
            seed = 777L,
            baseLatencyMs = 240L,
            jitterMs = 50L,
            lossRate = 0.02,
            initialGuestOffsetMs = 700L
        )
        assertTrue(highLatencyNormal < 90L, "high-latency normal drift ${highLatencyNormal}ms >= 90ms")

        val (highLatencyTight, _, _) = runPlaybackSimulation(
            tightSync = true,
            seed = 777L,
            baseLatencyMs = 240L,
            jitterMs = 50L,
            lossRate = 0.02,
            initialGuestOffsetMs = 700L
        )
        assertTrue(highLatencyTight < 55L, "high-latency tight drift ${highLatencyTight}ms >= 55ms")
    }

    @Test
    fun `hard seek triggers at most once per 2_4s cooldown under repeated large drift`() {
        var simTimeMs = 1_000_000L
        val hostPlayback = SimPlayback(initialPlaying = true, initialPosMs = 50_000L)
        val guestPlayback = SimPlayback(initialPlaying = true, initialPosMs = 10_000L)
        val network = FakeNetwork(seed = 404L, baseLatencyMs = 40L, jitterMs = 20L, lossRate = 0.02)

        lateinit var hostEngine: SessionEngine
        lateinit var guestEngine: SessionEngine
        val hardSeekTimes = ArrayList<Long>()

        val trackedGuestPlayback = object : JamPlaybackPort by guestPlayback {
            override fun applySeek(positionMs: Long) {
                // Intentionally ignore seek effect on guest position after first initial sync
                // so guest stays > 2s behind, exercising follower hard-seek cooldown!
                hardSeekTimes += simTimeMs
                guestPlayback.applySeek(positionMs)
            }
        }

        hostEngine = SessionEngine(
            isHost = true,
            localParticipantId = "host",
            localDisplayName = "Host",
            clock = SimClock({ simTimeMs }, 0L),
            playback = hostPlayback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) = network.send(simTimeMs, "host", peerId, frame)
                override fun broadcast(frame: JamFrame) = network.send(simTimeMs, "host", "guest", frame)
            }
        )
        guestEngine = SessionEngine(
            isHost = false,
            localParticipantId = "guest",
            localDisplayName = "Guest",
            clock = SimClock({ simTimeMs }, 0L),
            playback = trackedGuestPlayback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) = network.send(simTimeMs, "guest", peerId, frame)
                override fun broadcast(frame: JamFrame) = network.send(simTimeMs, "guest", "host", frame)
            }
        )

        hostEngine.upsertParticipant(JamParticipant("host", "Host", avatarColor = 0, isHost = true, canControl = true))
        hostEngine.upsertParticipant(JamParticipant("guest", "Guest", avatarColor = 0, isHost = false, canControl = true))
        guestEngine.upsertParticipant(JamParticipant("host", "Host", avatarColor = 0, isHost = true, canControl = true))
        guestEngine.upsertParticipant(JamParticipant("guest", "Guest", avatarColor = 0, isHost = false, canControl = true))
        hostEngine.initializeHostFromCurrentPlayback(50_000L, true, 1.0f)

        for (t in 0L..12_000L step 50L) {
            simTimeMs = 1_000_000L + t
            hostPlayback.currentSimNowMs = simTimeMs
            guestPlayback.currentSimNowMs = simTimeMs
            for (pkt in network.drainReady(simTimeMs)) {
                if (pkt.toPeerId == "host") hostEngine.onRemoteFrame(pkt.fromPeerId, pkt.frame)
                else guestEngine.onRemoteFrame(pkt.fromPeerId, pkt.frame)
            }
            hostEngine.onTick()
            guestEngine.onTick()
            hostPlayback.advance(50L)
            // Pin guest far behind host so hard seek condition repeatedly fires on every tick
            guestPlayback.currentPositionMs = 10_000L
        }

        assertTrue(hardSeekTimes.size >= 3, "Expected multiple hard seeks over 12s, got ${hardSeekTimes.size}")
        for (i in 1 until hardSeekTimes.size) {
            val delta = hardSeekTimes[i] - hardSeekTimes[i - 1]
            assertTrue(
                delta >= 2_400L,
                "Hard seek interval ${delta}ms violated 2400ms cooldown (times=$hardSeekTimes)"
            )
        }
    }

    @Test
    fun `pause on buffer toggles at most twice in any 10s window`() {
        var simTimeMs = 1_000_000L
        val hostPlayback = SimPlayback(initialPlaying = true, initialPosMs = 10_000L)
        val guestPlayback = SimPlayback(initialPlaying = true, initialPosMs = 10_000L)
        val network = FakeNetwork(seed = 909L, baseLatencyMs = 20L, jitterMs = 5L, lossRate = 0.0)

        lateinit var hostEngine: SessionEngine
        lateinit var guestEngine: SessionEngine

        val snapshots = ArrayList<Pair<Long, Boolean>>()
        var lastPausedByBuffer = false

        hostEngine = SessionEngine(
            isHost = true,
            localParticipantId = "host",
            localDisplayName = "Host",
            clock = SimClock({ simTimeMs }, 0L),
            playback = hostPlayback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) = network.send(simTimeMs, "host", peerId, frame)
                override fun broadcast(frame: JamFrame) = network.send(simTimeMs, "host", "guest", frame)
            },
            initialPauseOnBuffer = true,
            onStateSnapshot = { snap ->
                val paused = snap.waitingForName != null
                if (paused != lastPausedByBuffer) {
                    lastPausedByBuffer = paused
                    snapshots += (simTimeMs to paused)
                }
            }
        )
        guestEngine = SessionEngine(
            isHost = false,
            localParticipantId = "guest",
            localDisplayName = "Guest",
            clock = SimClock({ simTimeMs }, 0L),
            playback = guestPlayback,
            transport = object : JamTransportPort {
                override fun sendToPeer(peerId: String, frame: JamFrame) = network.send(simTimeMs, "guest", peerId, frame)
                override fun broadcast(frame: JamFrame) = network.send(simTimeMs, "guest", "host", frame)
            },
            initialPauseOnBuffer = true
        )

        hostEngine.upsertParticipant(JamParticipant("host", "Host", avatarColor = 0, isHost = true, canControl = true))
        hostEngine.upsertParticipant(JamParticipant("guest", "Guest", avatarColor = 0, isHost = false, canControl = true))
        guestEngine.upsertParticipant(JamParticipant("host", "Host", avatarColor = 0, isHost = true, canControl = true))
        guestEngine.upsertParticipant(JamParticipant("guest", "Guest", avatarColor = 0, isHost = false, canControl = true))
        hostEngine.initializeHostFromCurrentPlayback(10_000L, true, 1.0f)

        // Repeated rapid buffer/ready cycles every 1.4s for 28s
        for (t in 0L..28_000L step 50L) {
            simTimeMs = 1_000_000L + t
            hostPlayback.currentSimNowMs = simTimeMs
            guestPlayback.currentSimNowMs = simTimeMs

            val cyclePhase = t % 1_400L
            if (cyclePhase == 100L) guestEngine.onLocalBufferingChanged(true)
            if (cyclePhase == 900L) guestEngine.onLocalBufferingChanged(false)

            for (pkt in network.drainReady(simTimeMs)) {
                if (pkt.toPeerId == "host") hostEngine.onRemoteFrame(pkt.fromPeerId, pkt.frame)
                else guestEngine.onRemoteFrame(pkt.fromPeerId, pkt.frame)
            }
            hostEngine.onTick()
            guestEngine.onTick()
            hostPlayback.advance(50L)
        }

        // Let buffering clear at the end and verify room resumes cleanly
        simTimeMs = 1_028_500L
        guestEngine.onLocalBufferingChanged(false)
        for (t in 28_500L..29_200L step 50L) {
            simTimeMs = 1_000_000L + t
            hostPlayback.currentSimNowMs = simTimeMs
            for (pkt in network.drainReady(simTimeMs)) {
                if (pkt.toPeerId == "host") hostEngine.onRemoteFrame(pkt.fromPeerId, pkt.frame)
            }
            hostEngine.onTick()
        }
        assertFalse(lastPausedByBuffer, "Host must not remain stranded in pause-on-buffer")
        assertTrue(snapshots.size >= 2, "Expected at least one buffer pause+resume cycle")

        // Sliding 10s window check across all recorded transitions
        for (i in snapshots.indices) {
            val windowEnd = snapshots[i].first + 10_000L
            val inWindow = snapshots.count { (ts, _) -> ts >= snapshots[i].first && ts < windowEnd }
            assertTrue(
                inWindow <= 2,
                "Pause-on-buffer toggled $inWindow times in 10s window starting at ${snapshots[i].first}: $snapshots"
            )
        }
        assertEquals(0, snapshots.size % 2, "Every buffer pause should pair cleanly with resume")
    }
}
