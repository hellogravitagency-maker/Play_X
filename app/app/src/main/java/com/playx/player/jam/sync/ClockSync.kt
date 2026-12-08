package com.playx.player.jam.sync

import com.playx.player.jam.domain.ClockPongPayload
import kotlin.math.roundToLong

/**
 * Pure-Kotlin NTP-style clock offset tracker:
 * - Collects 8 ping/pong samples 100 ms apart per sync burst
 * - Selects the offset from the lowest-RTT sample
 * - Re-syncs every 30 s and smooths offset with EWMA (alpha = 0.2)
 */
class ClockSync {
    companion object {
        const val BURST_SAMPLE_COUNT = 8
        const val PING_INTERVAL_MS = 100L
        const val RESYNC_INTERVAL_MS = 8_000L
        const val EWMA_ALPHA = 0.2
    }

    data class Sample(
        val rttMs: Long,
        val offsetMs: Long // hostTime - localTime
    )

    private val currentBurst = ArrayList<Sample>(BURST_SAMPLE_COUNT)
    private var hasAnySample = false
    private var initialBurstDone = false
    private var lastBurstStartedAtMs = Long.MIN_VALUE
    private var lastPingSentAtMs = Long.MIN_VALUE
    private var nextPingId = 1L
    private var burstPingsSent = 0

    var offsetMs: Long = 0L
        private set

    var bestRttMs: Long = 0L
        private set

    val isSynced: Boolean
        get() = hasAnySample

    fun nextPingIfDue(localNowMs: Long): Pair<Long, Long>? {
        val retryInterval = if (initialBurstDone) RESYNC_INTERVAL_MS else 2_500L
        if (lastBurstStartedAtMs == Long.MIN_VALUE ||
            (burstPingsSent >= BURST_SAMPLE_COUNT && localNowMs - lastBurstStartedAtMs >= RESYNC_INTERVAL_MS) ||
            (!initialBurstDone && localNowMs - lastBurstStartedAtMs >= retryInterval)
        ) {
            lastBurstStartedAtMs = localNowMs
            burstPingsSent = 0
            currentBurst.clear()
        }

        if (burstPingsSent < BURST_SAMPLE_COUNT &&
            (lastPingSentAtMs == Long.MIN_VALUE || localNowMs - lastPingSentAtMs >= PING_INTERVAL_MS)
        ) {
            val pingId = nextPingId++
            lastPingSentAtMs = localNowMs
            burstPingsSent++
            return pingId to localNowMs
        }
        return null
    }

    fun onPong(pong: ClockPongPayload, localRecvMs: Long): Sample {
        val rawRtt = (localRecvMs - pong.t0Ms) - (pong.hostSendMs - pong.hostRecvMs)
        val rtt = rawRtt.coerceAtLeast(0L)
        val offset = ((pong.hostRecvMs - pong.t0Ms) + (pong.hostSendMs - localRecvMs)) / 2L
        val sample = Sample(rttMs = rtt, offsetMs = offset)
        currentBurst.add(sample)
        hasAnySample = true

        val lowest = currentBurst.minByOrNull { it.rttMs } ?: sample
        bestRttMs = lowest.rttMs

        if (!initialBurstDone) {
            offsetMs = lowest.offsetMs
            if (currentBurst.size >= BURST_SAMPLE_COUNT) {
                initialBurstDone = true
            }
        } else if (currentBurst.size >= BURST_SAMPLE_COUNT) {
            offsetMs = ((1.0 - EWMA_ALPHA) * offsetMs + EWMA_ALPHA * lowest.offsetMs).roundToLong()
        }
        return sample
    }

    fun localToHostMs(localNowMs: Long): Long = localNowMs + offsetMs

    fun hostToLocalMs(hostTimeMs: Long): Long = hostTimeMs - offsetMs

    fun resetBurstKeepSynced() {
        currentBurst.clear()
        lastBurstStartedAtMs = Long.MIN_VALUE
        lastPingSentAtMs = Long.MIN_VALUE
        burstPingsSent = 0
    }

    fun reset() {
        currentBurst.clear()
        hasAnySample = false
        initialBurstDone = false
        lastBurstStartedAtMs = Long.MIN_VALUE
        lastPingSentAtMs = Long.MIN_VALUE
        burstPingsSent = 0
        offsetMs = 0L
        bestRttMs = 0L
    }
}
