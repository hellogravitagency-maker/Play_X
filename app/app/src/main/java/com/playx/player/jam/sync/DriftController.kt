package com.playx.player.jam.sync

import com.playx.player.jam.core.FfiDriftDecisionKind
import com.playx.player.jam.core.GxDriftController
import com.playx.player.jam.domain.RoomStatePayload

/**
 * Facade over Rust `gx_jam::drift::DriftController` via UniFFI.
 */
class DriftController(
    tightSync: Boolean = false
) {
    companion object {
        const val DEADBAND_ENTER_MS = 90L
        const val DEADBAND_EXIT_MS = 35L
        const val TIGHT_DEADBAND_ENTER_MS = 55L
        const val TIGHT_DEADBAND_EXIT_MS = 25L
        const val PAUSED_SEEK_DEADBAND_MS = 180L
        const val HARD_SEEK_THRESHOLD_MS = 1400L
        const val TIGHT_HARD_SEEK_THRESHOLD_MS = 1000L
        const val SEEK_LEAD_COMPENSATION_MS = 150L
        const val MAX_RATE_NUDGE = 0.05f
        const val DRIFT_DIVISOR = 2500f
        const val TIGHT_DRIFT_DIVISOR = 1700f
    }

    sealed class Correction {
        data class None(val driftMs: Long, val nominalRate: Float) : Correction()
        data class RateNudge(val driftMs: Long, val targetRate: Float) : Correction()
        data class HardSeek(val driftMs: Long, val targetPositionMs: Long, val nominalRate: Float) : Correction()
    }

    private val rust = GxDriftController(tightSync)

    var tightSync: Boolean = tightSync
        set(value) {
            field = value
            rust.setTightSync(value)
        }

    fun reset() = rust.reset()

    fun expectedPositionMs(state: RoomStatePayload, hostNowMs: Long): Long {
        return rust.expectedPositionMs(state.playing, state.positionMs, state.rate, state.hostTimeMs, hostNowMs)
    }

    fun evaluate(state: RoomStatePayload, hostNowMs: Long, localPositionMs: Long): Correction {
        val effectivePlaying = state.playing && state.waitingForName == null
        val res = rust.evaluate(
            playing = effectivePlaying,
            positionMs = state.positionMs,
            rate = state.rate,
            hostTimeMs = state.hostTimeMs,
            hostNowMs = hostNowMs,
            localPositionMs = localPositionMs
        )
        return when (res.kind) {
            FfiDriftDecisionKind.NONE -> Correction.None(res.driftMs, res.targetRate)
            FfiDriftDecisionKind.RATE_NUDGE -> Correction.RateNudge(res.driftMs, res.targetRate)
            FfiDriftDecisionKind.HARD_SEEK -> Correction.HardSeek(res.driftMs, res.targetPositionMs, res.targetRate)
        }
    }
}
