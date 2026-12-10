package com.playx.player.player

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.hardware.display.DisplayManager
import android.media.MediaFormat
import android.os.Build
import android.view.Display
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.RgbAdjustment
import androidx.media3.exoplayer.ExoPlayer
import com.playx.player.model.HdrMode

data class DisplayHdrCapabilities(
    val supportsHdr: Boolean,
    val supportedTypes: List<Int>,
    val maxLuminanceNits: Float
)

data class ResolvedHdrConfig(
    val passthroughHdr: Boolean,
    val applySdrToneMapEffects: Boolean,
    val windowColorMode: Int,
    val colorTransferRequest: Int?
)

/**
 * Resolves HDR passthrough vs SDR tone-mapping per display capabilities and Media3 Effects.
 */
object HdrController {
    @Suppress("DEPRECATION")
    fun queryDisplayHdrCapabilities(context: Context): DisplayHdrCapabilities {
        val display: Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            (context as? Activity)?.display
                ?: (context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)?.getDisplay(Display.DEFAULT_DISPLAY)
        } else {
            (context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)?.getDisplay(Display.DEFAULT_DISPLAY)
        }
        val caps = display?.hdrCapabilities ?: return DisplayHdrCapabilities(false, emptyList(), 0f)
        val types = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            caps.supportedHdrTypes.toList()
        } else {
            caps.supportedHdrTypes.toList()
        }
        val supports = types.isNotEmpty() || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && display.isHdr)
        return DisplayHdrCapabilities(
            supportsHdr = supports,
            supportedTypes = types,
            maxLuminanceNits = caps.desiredMaxLuminance
        )
    }

    fun resolveHdrConfig(
        mode: HdrMode,
        displaySupportsHdr: Boolean,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): ResolvedHdrConfig {
        val passthrough = when (mode) {
            HdrMode.AUTO -> displaySupportsHdr
            HdrMode.PASSTHROUGH -> true
            HdrMode.TONE_MAP_SDR -> false
        }
        return if (passthrough) {
            ResolvedHdrConfig(
                passthroughHdr = true,
                applySdrToneMapEffects = false,
                windowColorMode = if (sdkInt >= Build.VERSION_CODES.O) ActivityInfo.COLOR_MODE_HDR else 0,
                colorTransferRequest = null
            )
        } else {
            ResolvedHdrConfig(
                passthroughHdr = false,
                applySdrToneMapEffects = true,
                windowColorMode = if (sdkInt >= Build.VERSION_CODES.O) ActivityInfo.COLOR_MODE_DEFAULT else 0,
                colorTransferRequest = if (sdkInt >= Build.VERSION_CODES.S) MediaFormat.COLOR_TRANSFER_SDR_VIDEO else null
            )
        }
    }

    @OptIn(UnstableApi::class)
    fun buildSdrToneMapEffects(): List<Effect> {
        // Attaching a Media3 GL Effect forces DefaultVideoFrameProcessor, which tone-maps
        // BT.2020 PQ/HLG frames to BT.709 SDR output cleanly across SDR displays.
        return listOf(RgbAdjustment.Builder().build())
    }

    @OptIn(UnstableApi::class)
    fun applyToPlayerAndWindow(activity: Activity, player: ExoPlayer, mode: HdrMode) {
        val caps = queryDisplayHdrCapabilities(activity)
        val resolved = resolveHdrConfig(mode, caps.supportsHdr)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { activity.window.colorMode = resolved.windowColorMode }
        }
        runCatching {
            player.setVideoEffects(
                if (resolved.applySdrToneMapEffects) buildSdrToneMapEffects() else emptyList()
            )
        }
    }
}
