package com.playx.player

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.playx.player.model.AppThemeMode
import com.playx.player.ui.theme.GxType
import com.playx.player.ui.theme.LocalIsTvMode
import com.playx.player.ui.theme.LocalTvTypeScale
import com.playx.player.ui.theme.PlayXTheme
import com.playx.player.ui.theme.TV_TYPE_SCALE
import com.playx.player.ui.theme.isAndroidTvDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows

@RunWith(RobolectricTestRunner::class)
class AndroidTvSupportTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun manifestDeclaresLeanbackLauncherAndOptionalTvFeatures() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        val matches = pm.queryIntentActivities(intent, 0)
        assertTrue(
            "Expected MainActivity to expose CATEGORY_LEANBACK_LAUNCHER",
            matches.any { it.activityInfo.name.endsWith("MainActivity") }
        )
    }

    @Test
    fun tvDetectionChecksUiModeAndLeanbackSystemFeature() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertFalse(isAndroidTvDevice(context))

        Shadows.shadowOf(context.packageManager)
            .setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
        assertTrue(isAndroidTvDevice(context))

        Shadows.shadowOf(context.packageManager)
            .setSystemFeature(PackageManager.FEATURE_LEANBACK, false)
        val tvConfig = Configuration(context.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_TYPE_MASK.inv()) or Configuration.UI_MODE_TYPE_TELEVISION
        }
        val tvCtx = context.createConfigurationContext(tvConfig)
        assertTrue(isAndroidTvDevice(tvCtx))
    }

    @Test
    fun tvModeScalesAllGxTypeStylesBy150PercentForTenFootViewing() {
        var phoneBodySp = 0f
        var tvBodySp = 0f
        var tvLargeTitleSp = 0f
        var tvCaptionSp = 0f
        var tvFlagObserved = false
        var tvScaleObserved = 0f

        composeRule.setContent {
            PlayXTheme(themeMode = AppThemeMode.DARK, tvModeOverride = false) {
                phoneBodySp = GxType.Body.fontSize.value
            }
            PlayXTheme(themeMode = AppThemeMode.DARK, tvModeOverride = true) {
                tvFlagObserved = LocalIsTvMode.current
                tvScaleObserved = LocalTvTypeScale.current
                tvBodySp = GxType.Body.fontSize.value
                tvLargeTitleSp = GxType.LargeTitle.fontSize.value
                tvCaptionSp = GxType.Caption.fontSize.value
            }
        }
        composeRule.waitForIdle()

        assertEquals(1.5f, TV_TYPE_SCALE, 0.001f)
        assertTrue(tvFlagObserved)
        assertEquals(1.5f, tvScaleObserved, 0.001f)
        assertEquals(17f, phoneBodySp, 0.01f)
        assertEquals(25.5f, tvBodySp, 0.01f)
        assertEquals(51f, tvLargeTitleSp, 0.01f)
        assertEquals(16.5f, tvCaptionSp, 0.01f)
    }
}
