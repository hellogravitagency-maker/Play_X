// @generated from design/design-tokens.json by :app:generateGxTokens. DO NOT EDIT.
package com.playx.player.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object GxTokens {
    object Colors {
        object Light {
            val background: Color = Color(0xFFF2F2F7)
            val surface: Color = Color(0xFFFFFFFF)
            val elevatedSurface: Color = Color(0xFFFFFFFF)
            val label: Color = Color(0xFF000000)
            val secondaryLabel: Color = Color(0x993C3C43)
            val accessibleSecondaryLabel: Color = Color(0xC73C3C43)
            val tertiaryLabel: Color = Color(0x4D3C3C43)
            val separator: Color = Color(0x4A3C3C43)
            val blue: Color = Color(0xFF007AFF)
            val green: Color = Color(0xFF34C759)
            val orange: Color = Color(0xFFFF9500)
            val red: Color = Color(0xFFFF3B30)
            val fillSubtle: Color = Color(0x1F3C3C43)
            val fillTrack: Color = Color(0x333C3C43)
            val dockGlass: Color = Color(0xE0FFFFFF)
            val dockSolidFallback: Color = Color(0xFFFFFFFF)
            val scrim: Color = Color(0x59000000)
        }
        object Dark {
            val background: Color = Color(0xFF000000)
            val surface: Color = Color(0xFF1C1C1E)
            val elevatedSurface: Color = Color(0xFF2C2C2E)
            val label: Color = Color(0xFFFFFFFF)
            val secondaryLabel: Color = Color(0x99EBEBF5)
            val accessibleSecondaryLabel: Color = Color(0x99EBEBF5)
            val tertiaryLabel: Color = Color(0x4DEBEBF5)
            val separator: Color = Color(0xA6545458)
            val blue: Color = Color(0xFF0A84FF)
            val green: Color = Color(0xFF30D158)
            val orange: Color = Color(0xFFFF9F0A)
            val red: Color = Color(0xFFFF453A)
            val fillSubtle: Color = Color(0xFF2C2C2E)
            val fillTrack: Color = Color(0xA6545458)
            val dockGlass: Color = Color(0xCC1C1C1E)
            val dockSolidFallback: Color = Color(0xFF1C1C1E)
            val scrim: Color = Color(0x99000000)
        }
        object VideoHud {
            val glass: Color = Color(0xCC121216)
            val solidFallback: Color = Color(0xFF1C1C1E)
            val border: Color = Color(0x1FFFFFFF)
            val text: Color = Color(0xFFFFFFFF)
            val secondaryText: Color = Color(0x99EBEBF5)
            val scrimTop: Color = Color(0x00000000)
            val scrimBottom: Color = Color(0x99000000)
            val trackNeutral: Color = Color(0x4DFFFFFF)
        }
    }

    object Type {
        val largeTitleSize = 34.sp
        val largeTitleLineHeight = 40.sp
        val largeTitleWeight = FontWeight.Bold
        val largeTitleLetterSpacing = (-0.4f).sp
        val titleSize = 22.sp
        val titleLineHeight = 28.sp
        val titleWeight = FontWeight.SemiBold
        val titleLetterSpacing = (-0.25f).sp
        val headlineSize = 17.sp
        val headlineLineHeight = 22.sp
        val headlineWeight = FontWeight.SemiBold
        val headlineLetterSpacing = (-0.15f).sp
        val bodySize = 17.sp
        val bodyLineHeight = 22.sp
        val bodyWeight = FontWeight.Normal
        val bodyLetterSpacing = (0.0f).sp
        val subheadSize = 15.sp
        val subheadLineHeight = 20.sp
        val subheadWeight = FontWeight.Normal
        val subheadLetterSpacing = (0.0f).sp
        val footnoteSize = 13.sp
        val footnoteLineHeight = 18.sp
        val footnoteWeight = FontWeight.Normal
        val footnoteLetterSpacing = (0.0f).sp
        val captionSize = 11.sp
        val captionLineHeight = 13.sp
        val captionWeight = FontWeight.Medium
        val captionLetterSpacing = (0.1f).sp
    }

    object Spacing {
        val none = 0.dp
        val hairline = 1.dp
        val s1_5 = 1.5.dp
        val s2 = 2.dp
        val s2_5 = 2.5.dp
        val s3 = 3.dp
        val s4 = 4.dp
        val s5 = 5.dp
        val s6 = 6.dp
        val s8 = 8.dp
        val s10 = 10.dp
        val s12 = 12.dp
        val s14 = 14.dp
        val s16 = 16.dp
        val s18 = 18.dp
        val s20 = 20.dp
        val s22 = 22.dp
        val s24 = 24.dp
        val s26 = 26.dp
        val s28 = 28.dp
        val s32 = 32.dp
        val s36 = 36.dp
        val s40 = 40.dp
        val s44 = 44.dp
        val s48 = 48.dp
        val s54 = 54.dp
        val s64 = 64.dp
        val s72 = 72.dp
        val s92 = 92.dp
        val marginPhone = 16.dp
        val marginTabletDesktop = 24.dp
        val separatorInset = 16.dp
    }

    object Radius {
        val none = 0.dp
        val chip = 8.dp
        val card = 12.dp
        val thumbnail = 12.dp
        val sheet = 20.dp
        val dock = 28.dp
        val pill = 999.dp
    }

    object Size {
        val borderPx = 1.dp
        val progressBar = 3.dp
        val sheetHandleHeight = 4.dp
        val syncDot = 6.dp
        val avatarOverlap = 8.dp
        val iconTiny = 12.dp
        val iconSmall = 16.dp
        val iconMedium = 20.dp
        val iconStandard = 24.dp
        const val iconStroke = 1.5f
        val jamAvatar = 28.dp
        val touchTargetDesktop = 32.dp
        val avatarTopBar = 36.dp
        val segmentedHeight = 40.dp
        val sheetHandleWidth = 40.dp
        val primaryButtonDesktop = 44.dp
        val avatarProfile = 44.dp
        val switchTrackWidth = 46.dp
        val switchTrackHeight = 26.dp
        val switchThumbSize = 22.dp
        val touchTargetAndroid = 48.dp
        val joinCodeBoxWidth = 42.dp
        val joinCodeBoxHeight = 48.dp
        val scrubberHitHeight = 48.dp
        val scrubberTrackRest = 4.dp
        val scrubberTrackActive = 8.dp
        val scrubberThumbRest = 6.dp
        val scrubberThumbActive = 9.dp
        val sliderHitHeight = 48.dp
        val sliderTrackRest = 4.dp
        val sliderTrackActive = 6.dp
        val sliderThumbRest = 16.dp
        val sliderThumbActive = 20.dp
        val floatingDockHeight = 64.dp
        val playerPlayPauseButton = 64.dp
        val hudSecondaryButton = 48.dp
        val thumbListWidth = 112.dp
        val thumbListHeight = 63.dp
        val carouselCardWidth = 240.dp
        val carouselThumbHeight = 135.dp
        val previewThumbWidth = 160.dp
        val previewThumbHeight = 90.dp
        val sidePanelWidth = 360.dp
        val maxContentWidth = 880.dp
        val firstPlayGuideBox = 280.dp
        val tabletBreakpoint = 600.dp
        val desktopBreakpoint = 840.dp
        val sidebarCollapseWidth = 900.dp
        val qrCodeSize = 192.dp
        val profilePreviewAvatar = 72.dp
        val swatchSize = 40.dp
        val dialogMaxWidth = 440.dp
        val sheetMaxHeight = 640.dp
    }

    object Motion {
        const val microSpringDampingRatio = 1.0f
        const val microSpringStiffness = 780.0f
        const val uiSpringDampingRatio = 1.0f
        const val uiSpringStiffness = 1500.0f
        const val sheetSpringDampingRatio = 0.88f
        const val sheetSpringStiffness = 400.0f
        const val majorSpringDampingRatio = 0.92f
        const val majorSpringStiffness = 320.0f
        const val fadeDurationMs = 200
        const val hudAutoHideMs = 3000
        const val firstPlayOverlayMs = 5000
    }

    object Elevation {
        val floatingOffsetY = 8.dp
        val floatingBlur = 24.dp
        const val floatingShadowAlpha = 0.18f
    }
}
