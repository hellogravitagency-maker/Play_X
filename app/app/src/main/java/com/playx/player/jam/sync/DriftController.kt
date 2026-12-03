package com.playx.player.jam.sync

import com.playx.player.jam.domain.RoomStatePayload
import kotlin.math.abs

/**
 * Computes playback drift and chooses between:
 * - No-op when |drift| < 60 ms (or restores nominal rate once |drift| < 30 ms)
 * - Soft playback-rate nudge (+-5% relative to room rate) when 60 <= |drift| <= 1000 ms
 * - Hard seek to expected + 150 ms when |drift| > 1000 ms
 */
class DriftController {
    companion object {
        const val DEADBAND_ENTER_MS = 60L
        const val DEADBAND_EXIT_MS = 30L
        const val HARD_SEEK_THRESHOLD_MS = 1000L
        const val SEEK_LEAD_COMPENSATION_MS = 150L
        const val MAX_RATE_NUDGE = 0.05f
        const val DRIFT_DIVISOR = 2000f
    }

    sealed class Correction {
        data class None(val driftMs: Long, val nominalRate: Float) : Correction()
        data class RateNudge(val driftMs: Long, val targetRate: Float) : Correction()
        data class HardSeek(val driftMs: Long, val targetPositionMs: Long, val nominalRate: Float) : Correction()
    }

    private var currentlyNudging = false

    fun expectedPositionMs(state: RoomStatePayload, hostNowMs: Long): Long {
        if (!state.playing) return state.positionMs.coerceAtLeast(0L)
        val elapsedHostMs = (hostNowMs - state.hostTimeMs).coerceAtLeast(0L)
        return (state.positionMs + (elapsedHostMs * state.rate).toLong()).coerceAtLeast(0L)
    }

    fun evaluate(
        state: RoomStatePayload,
        hostNowMs: Long,
        localPositionMs: Long
    ): Correction {
        val expected = expectedPositionMs(state, hostNowMs)
        val drift = localPositionMs - expected
        val absDrift = abs(drift)

        if (absDrift > HARD_SEEK_THRESHOLD_MS) {
            currentlyNudging = false
            return Correction.HardSeek(
                driftMs = drift,
                targetPositionMs = (expected + SEEK_LEAD_COMPENSATION_MS).coerceAtLeast(0L),
                nominalRate = state.rate
            )
        }

        if (!state.playing) {
            currentlyNudging = false
            return if (absDrift >= DEADBAND_ENTER_MS) {
                Correction.HardSeek(driftMs = drift, targetPositionMs = expected, nominalRate = state.rate)
            } else {
                Correction.None(driftMs = drift, nominalRate = state.rate)
            }
        }

        val shouldNudge = if (currentlyNudging) {
            absDrift >= DEADBAND_EXIT_MS
        } else {
            absDrift >= DEADBAND_ENTER_MS
        }

        return if (!shouldNudge) {
            currentlyNudging = false
            Correction.None(driftMs = drift, nominalRate = state.rate)
        } else {
            currentlyNudging = true
            val factorDelta = (drift.toFloat() / DRIFT_DIVISOR).coerceIn(-MAX_RATE_NUDGE, MAX_RATE_NUDGE)
            val targetRate = (state.rate * (1f - factorDelta)).coerceIn(0.25f, 4.0f)
            Correction.RateNudge(driftMs = drift, targetRate = targetRate)
        }
    }

    fun reset() {
        currentlyNudging = false
    }
}
