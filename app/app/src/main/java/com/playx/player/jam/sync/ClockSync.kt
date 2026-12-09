package com.playx.player.jam.sync

import com.playx.player.jam.core.GxClockSync
import com.playx.player.jam.domain.ClockPongPayload

interface ClockSyncDelegate {
    fun offsetMs(): Long
    fun bestRttMs(): Long
    fun isSynced(): Boolean
    fun nextPingIfDue(localNowMs: Long): Pair<Long, Long>?
    fun onPong(pong: ClockPongPayload, localRecvMs: Long)
    fun localToHostMs(localNowMs: Long): Long
    fun hostToLocalMs(hostTimeMs: Long): Long
    fun resetBurstKeepSynced()
    fun reset()
}

private class StandaloneRustClockSync : ClockSyncDelegate {
    private val rust = GxClockSync()
    override fun offsetMs(): Long = rust.offsetMs()
    override fun bestRttMs(): Long = rust.bestRttMs()
    override fun isSynced(): Boolean = rust.isSynced()
    override fun nextPingIfDue(localNowMs: Long): Pair<Long, Long>? {
        val ping = rust.nextPingIfDue(localNowMs)
        return if (ping.due) ping.pingId to ping.t0Ms else null
    }
    override fun onPong(pong: ClockPongPayload, localRecvMs: Long) {
        rust.onPong(pong.pingId, pong.t0Ms, pong.hostRecvMs, pong.hostSendMs, localRecvMs)
    }
    override fun localToHostMs(localNowMs: Long): Long = rust.localToHostMs(localNowMs)
    override fun hostToLocalMs(hostTimeMs: Long): Long = rust.hostToLocalMs(hostTimeMs)
    override fun resetBurstKeepSynced() = rust.resetBurstKeepSynced()
    override fun reset() = rust.reset()
}

/**
 * Facade over Rust `gx_jam::clock_sync::ClockSync` via UniFFI (either standalone or session-owned).
 */
class ClockSync(
    private val delegate: ClockSyncDelegate = StandaloneRustClockSync()
) {
    companion object {
        const val BURST_SAMPLE_COUNT = 8
        const val PING_INTERVAL_MS = 100L
        const val INITIAL_RETRY_MS = 2_500L
        const val RESYNC_INTERVAL_MS = 8_000L
        const val EWMA_ALPHA = 0.2
    }

    var offsetMs: Long = 0L
        get() = delegate.offsetMs()
        private set

    var bestRttMs: Long = 0L
        get() = delegate.bestRttMs()
        private set

    var isSynced: Boolean = false
        get() = delegate.isSynced()
        private set

    fun nextPingIfDue(localNowMs: Long): Pair<Long, Long>? = delegate.nextPingIfDue(localNowMs)

    fun onPong(pong: ClockPongPayload, localRecvMs: Long) = delegate.onPong(pong, localRecvMs)

    fun localToHostMs(localNowMs: Long): Long = delegate.localToHostMs(localNowMs)

    fun hostToLocalMs(hostTimeMs: Long): Long = delegate.hostToLocalMs(hostTimeMs)

    fun resetBurstKeepSynced() = delegate.resetBurstKeepSynced()

    fun reset() = delegate.reset()
}
