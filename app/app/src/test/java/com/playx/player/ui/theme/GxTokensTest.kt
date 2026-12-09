package com.playx.player.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class GxTokensTest {

    @Test
    fun `generated kotlin tokens match phase 0 specification`() {
        assertEquals(Color(0xFFF2F2F7), GxTokens.Colors.Light.background)
        assertEquals(Color(0xFFFFFFFF), GxTokens.Colors.Light.surface)
        assertEquals(Color(0xFFFFFFFF), GxTokens.Colors.Light.elevatedSurface)
        assertEquals(Color(0xFF000000), GxTokens.Colors.Light.label)
        assertEquals(Color(0x993C3C43), GxTokens.Colors.Light.secondaryLabel)
        assertEquals(Color(0x4D3C3C43), GxTokens.Colors.Light.tertiaryLabel)
        assertEquals(Color(0x4A3C3C43), GxTokens.Colors.Light.separator)
        assertEquals(Color(0xFF007AFF), GxTokens.Colors.Light.blue)
        assertEquals(Color(0xFF34C759), GxTokens.Colors.Light.green)
        assertEquals(Color(0xFFFF9500), GxTokens.Colors.Light.orange)
        assertEquals(Color(0xFFFF3B30), GxTokens.Colors.Light.red)

        assertEquals(Color(0xFF000000), GxTokens.Colors.Dark.background)
        assertEquals(Color(0xFF1C1C1E), GxTokens.Colors.Dark.surface)
        assertEquals(Color(0xFF2C2C2E), GxTokens.Colors.Dark.elevatedSurface)
        assertEquals(Color(0xFFFFFFFF), GxTokens.Colors.Dark.label)
        assertEquals(Color(0x99EBEBF5), GxTokens.Colors.Dark.secondaryLabel)
        assertEquals(Color(0x4DEBEBF5), GxTokens.Colors.Dark.tertiaryLabel)
        assertEquals(Color(0xA6545458), GxTokens.Colors.Dark.separator)
        assertEquals(Color(0xFF0A84FF), GxTokens.Colors.Dark.blue)
        assertEquals(Color(0xFF30D158), GxTokens.Colors.Dark.green)
        assertEquals(Color(0xFFFF9F0A), GxTokens.Colors.Dark.orange)
        assertEquals(Color(0xFFFF453A), GxTokens.Colors.Dark.red)

        assertEquals(Color(0xCC121216), GxTokens.Colors.VideoHud.glass)
        assertEquals(Color(0xFF1C1C1E), GxTokens.Colors.VideoHud.solidFallback)
        assertEquals(Color(0x1FFFFFFF), GxTokens.Colors.VideoHud.border)
        assertEquals(Color(0xFFFFFFFF), GxTokens.Colors.VideoHud.text)

        assertEquals(34.sp, GxTokens.Type.largeTitleSize)
        assertEquals(40.sp, GxTokens.Type.largeTitleLineHeight)
        assertEquals(FontWeight.Bold, GxTokens.Type.largeTitleWeight)
        assertEquals(22.sp, GxTokens.Type.titleSize)
        assertEquals(28.sp, GxTokens.Type.titleLineHeight)
        assertEquals(FontWeight.SemiBold, GxTokens.Type.titleWeight)
        assertEquals(17.sp, GxTokens.Type.headlineSize)
        assertEquals(22.sp, GxTokens.Type.headlineLineHeight)
        assertEquals(17.sp, GxTokens.Type.bodySize)
        assertEquals(15.sp, GxTokens.Type.subheadSize)
        assertEquals(13.sp, GxTokens.Type.footnoteSize)
        assertEquals(11.sp, GxTokens.Type.captionSize)

        assertEquals(8.dp, GxTokens.Radius.chip)
        assertEquals(12.dp, GxTokens.Radius.card)
        assertEquals(12.dp, GxTokens.Radius.thumbnail)
        assertEquals(20.dp, GxTokens.Radius.sheet)
        assertEquals(28.dp, GxTokens.Radius.dock)

        assertEquals(48.dp, GxTokens.Size.touchTargetAndroid)
        assertEquals(200, GxTokens.Motion.fadeDurationMs)
        assertEquals(3000, GxTokens.Motion.hudAutoHideMs)
        assertEquals(5000, GxTokens.Motion.firstPlayOverlayMs)
        assertEquals(8.dp, GxTokens.Elevation.floatingOffsetY)
        assertEquals(24.dp, GxTokens.Elevation.floatingBlur)
        assertEquals(0.18f, GxTokens.Elevation.floatingShadowAlpha, 1e-6f)
    }
}
