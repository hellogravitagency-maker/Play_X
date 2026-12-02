package com.playx.player.audio

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import com.playx.player.model.EqualizerPreset
import com.playx.player.model.EqualizerState
import com.playx.player.model.PlayerSettings
import com.playx.player.model.ReverbPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages Android audio DSP effects attached to ExoPlayer's audio session, matching MX Player `nao`:
 * - 5-band Equalizer with all 10 MX/Android stock presets + custom presets
 * - BassBoost (0..1000)
 * - Virtualizer (0..1000)
 * - PresetReverb (None, Small/Medium/Large Room, Medium/Large Hall, Plate)
 * - Software Volume Boost (101%..200%) via LoudnessEnhancer (modeled on MX Player `SoundBar`)
 */
class AudioDspController {
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var presetReverb: PresetReverb? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var currentSessionId: Int = 0

    private val _state = MutableStateFlow(EqualizerState())
    val state: StateFlow<EqualizerState> = _state.asStateFlow()

    val presets: List<EqualizerPreset> = listOf(
        EqualizerPreset("Flat", listOf(0, 0, 0, 0, 0)),
        EqualizerPreset("Normal", listOf(300, 0, 0, 0, 300)),
        EqualizerPreset("Classical", listOf(500, 300, -200, 400, 400)),
        EqualizerPreset("Dance", listOf(600, 0, 200, 400, 100)),
        EqualizerPreset("Folk", listOf(300, 0, 0, 200, -100)),
        EqualizerPreset("Heavy Metal", listOf(400, 100, 900, 300, 0)),
        EqualizerPreset("Hip Hop", listOf(500, 300, 0, 100, 300)),
        EqualizerPreset("Jazz", listOf(400, 200, -200, 200, 500)),
        EqualizerPreset("Pop", listOf(-100, 200, 500, 100, -200)),
        EqualizerPreset("Rock", listOf(500, 300, -100, 300, 500)),
        EqualizerPreset("Cinema", listOf(450, 200, -100, 300, 500)),
        EqualizerPreset("Voice Clarity", listOf(-300, 150, 650, 500, 100))
    )

    fun restoreFromSettings(settings: PlayerSettings) {
        _state.value = _state.value.copy(
            enabled = settings.eqEnabled,
            selectedPreset = settings.eqPresetName,
            bandLevelsMb = settings.eqBandLevelsMb,
            bassBoostStrength = settings.bassBoostStrength,
            virtualizerStrength = settings.virtualizerStrength,
            reverbPreset = settings.reverbPreset
        )
    }

    fun attachToSession(audioSessionId: Int) {
        if (audioSessionId <= 0 || audioSessionId == currentSessionId) return
        release()
        currentSessionId = audioSessionId

        runCatching {
            val eq = Equalizer(0, audioSessionId).apply {
                enabled = _state.value.enabled
            }
            equalizer = eq
            val bands = eq.numberOfBands.toInt().coerceAtLeast(1)
            val range = eq.bandLevelRange
            val minMb = range[0]
            val maxMb = range[1]
            val freqs = (0 until bands).map { band -> eq.getCenterFreq(band.toShort()) / 1000 }
            val currentLevels = (0 until bands).map { band ->
                val saved = _state.value.bandLevelsMb.getOrNull(band) ?: 0
                val clamped = saved.coerceIn(minMb, maxMb)
                eq.setBandLevel(band.toShort(), clamped)
                clamped
            }
            _state.value = _state.value.copy(
                available = true,
                bandCount = bands,
                minBandLevelMb = minMb,
                maxBandLevelMb = maxMb,
                centerFreqsHz = freqs,
                bandLevelsMb = currentLevels
            )
        }.onFailure {
            _state.value = _state.value.copy(available = false)
        }

        runCatching {
            bassBoost = BassBoost(0, audioSessionId).apply {
                val strength = _state.value.bassBoostStrength.toShort().coerceIn(0, 1000)
                setStrength(strength)
                enabled = strength > 0
            }
        }

        runCatching {
            virtualizer = Virtualizer(0, audioSessionId).apply {
                val strength = _state.value.virtualizerStrength.toShort().coerceIn(0, 1000)
                setStrength(strength)
                enabled = strength > 0
            }
        }

        runCatching {
            presetReverb = PresetReverb(0, audioSessionId).apply {
                val presetId = _state.value.reverbPreset.presetId
                preset = presetId
                enabled = presetId != PresetReverb.PRESET_NONE
            }
        }

        runCatching {
            loudnessEnhancer = LoudnessEnhancer(audioSessionId).apply {
                applyBoostPercent(_state.value.softwareBoostPercent)
            }
        }
    }

    fun setEqualizerEnabled(enabled: Boolean) {
        runCatching { equalizer?.enabled = enabled }
        _state.value = _state.value.copy(enabled = enabled)
    }

    fun setBandLevel(bandIndex: Int, levelMb: Short) {
        val current = _state.value
        val clamped = levelMb.coerceIn(current.minBandLevelMb, current.maxBandLevelMb)
        runCatching { equalizer?.setBandLevel(bandIndex.toShort(), clamped) }
        val updated = current.bandLevelsMb.toMutableList()
        if (bandIndex in updated.indices) {
            updated[bandIndex] = clamped
        }
        _state.value = current.copy(
            bandLevelsMb = updated,
            selectedPreset = "Custom"
        )
    }

    fun applyPreset(preset: EqualizerPreset) {
        val current = _state.value
        val updated = (0 until current.bandCount).map { idx ->
            val raw = preset.bandLevelsMb.getOrElse(idx) { 0 }
            val clamped = raw.coerceIn(current.minBandLevelMb, current.maxBandLevelMb)
            runCatching { equalizer?.setBandLevel(idx.toShort(), clamped) }
            clamped
        }
        runCatching { equalizer?.enabled = true }
        _state.value = current.copy(
            enabled = true,
            bandLevelsMb = updated,
            selectedPreset = preset.name
        )
    }

    fun setBassBoost(strength: Int) {
        val clamped = strength.coerceIn(0, 1000)
        runCatching {
            bassBoost?.setStrength(clamped.toShort())
            bassBoost?.enabled = clamped > 0
        }
        _state.value = _state.value.copy(bassBoostStrength = clamped)
    }

    fun setVirtualizer(strength: Int) {
        val clamped = strength.coerceIn(0, 1000)
        runCatching {
            virtualizer?.setStrength(clamped.toShort())
            virtualizer?.enabled = clamped > 0
        }
        _state.value = _state.value.copy(virtualizerStrength = clamped)
    }

    fun setReverbPreset(reverb: ReverbPreset) {
        runCatching {
            presetReverb?.preset = reverb.presetId
            presetReverb?.enabled = reverb != ReverbPreset.NONE
        }
        _state.value = _state.value.copy(reverbPreset = reverb)
    }

    fun setSoftwareBoostPercent(percent: Int) {
        val clamped = percent.coerceIn(0, 200)
        applyBoostPercent(clamped)
        _state.value = _state.value.copy(softwareBoostPercent = clamped)
    }

    private fun applyBoostPercent(percent: Int) {
        val boostPct = (percent - 100).coerceIn(0, 100)
        val targetGainMb = boostPct * 15 // up to +1500 mB (+15 dB) at 200%
        runCatching {
            loudnessEnhancer?.setTargetGain(targetGainMb)
            loudnessEnhancer?.enabled = targetGainMb > 0
        }
    }

    fun release() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        runCatching { presetReverb?.release() }
        runCatching { loudnessEnhancer?.release() }
        equalizer = null
        bassBoost = null
        virtualizer = null
        presetReverb = null
        loudnessEnhancer = null
        currentSessionId = 0
    }
}
