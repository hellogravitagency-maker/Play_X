package com.playx.player

import android.content.Context
import android.content.pm.ActivityInfo
import android.media.MediaFormat
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import com.playx.player.data.SettingsRepository
import com.playx.player.model.HdrMode
import com.playx.player.player.HdrController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HdrControllerTest {

    @Test
    fun hdrPolicyPassesThroughOnHdrDisplaysAndToneMapsOnSdrDisplays() {
        val hdrAuto = HdrController.resolveHdrConfig(
            mode = HdrMode.AUTO,
            displaySupportsHdr = true,
            sdkInt = Build.VERSION_CODES.TIRAMISU
        )
        assertTrue(hdrAuto.passthroughHdr)
        assertFalse(hdrAuto.applySdrToneMapEffects)
        assertEquals(ActivityInfo.COLOR_MODE_HDR, hdrAuto.windowColorMode)
        assertNull(hdrAuto.colorTransferRequest)

        val sdrAuto = HdrController.resolveHdrConfig(
            mode = HdrMode.AUTO,
            displaySupportsHdr = false,
            sdkInt = Build.VERSION_CODES.TIRAMISU
        )
        assertFalse(sdrAuto.passthroughHdr)
        assertTrue(sdrAuto.applySdrToneMapEffects)
        assertEquals(ActivityInfo.COLOR_MODE_DEFAULT, sdrAuto.windowColorMode)
        assertEquals(MediaFormat.COLOR_TRANSFER_SDR_VIDEO, sdrAuto.colorTransferRequest)
        assertTrue(HdrController.buildSdrToneMapEffects().isNotEmpty())
    }

    @Test
    fun hdrModePersistsInSettingsRepository() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SettingsRepository(context)
        assertEquals(HdrMode.AUTO, repo.settings.value.hdrMode)
        repo.updateSettings { it.copy(hdrMode = HdrMode.TONE_MAP_SDR) }
        assertEquals(HdrMode.TONE_MAP_SDR, SettingsRepository(context).settings.value.hdrMode)
        assertNotNull(HdrController.queryDisplayHdrCapabilities(context))
    }
}
