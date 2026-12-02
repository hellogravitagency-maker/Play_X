package com.playx.player.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.playx.player.model.AppThemeMode

/**
 * PlayX Pro — Pure Monochrome White & Dark Design System (`https://gravit.agency/` × Apple).
 * Strictly achromatic neutral palette (no chromatic accent colors).
 */
@Immutable
data class GravitPalette(
    val isDark: Boolean,
    val pitch: Color,
    val background: Color,
    val surface: Color,
    val surfaceHover: Color,
    val surfaceRaised: Color,
    val glass: Color,
    val glassClear: Color,
    val glassOpaque: Color,
    val scrim: Color,
    val specularRim: Color,
    val border: Color,
    val borderSubtle: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val pillFill: Color,
    val pillText: Color,
    val trackNeutral: Color,
    val switchOffTrack: Color,
    val switchKnobOn: Color,
    val switchKnobOff: Color
)

private val GravitLightPalette = GravitPalette(
    isDark = false,
    pitch = Color(0xFF000000),
    background = Color(0xFFFFFFFF),        // --app-background: #fff
    surface = Color(0xFFF5F5F7),           // --app-surface: #f5f5f7
    surfaceHover = Color(0xFFEDEDF0),      // --app-surface-hover: #ededf0
    surfaceRaised = Color(0xFFFFFFFF),     // --app-surface-raised: #fff
    glass = Color(0xEBFFFFFF),             // Crisp translucent white glass
    glassClear = Color(0xD6121214),        // Cinema video overlay pill (legible over bright video)
    glassOpaque = Color(0xFAFFFFFF),
    scrim = Color(0x52000000),             // --app-scrim: #00000052
    specularRim = Color(0x88FFFFFF),
    border = Color(0xFFD2D2D7),            // --app-border: #d2d2d7
    borderSubtle = Color(0xFFE8E8ED),      // --app-border-subtle: #e8e8ed
    textPrimary = Color(0xFF1D1D1F),       // --app-text-primary: #1d1d1f
    textSecondary = Color(0xFF6E6E73),     // --app-text-secondary: #6e6e73
    textMuted = Color(0xFF737378),         // --app-text-muted: #737378
    pillFill = Color(0xFF1D1D1F),          // Solid monochrome CTA fill
    pillText = Color(0xFFFFFFFF),          // Ink inside primary CTA
    trackNeutral = Color(0xFFE5E5EA),
    switchOffTrack = Color(0xFFD2D2D7),
    switchKnobOn = Color(0xFFFFFFFF),
    switchKnobOff = Color(0xFFFFFFFF)
)

private val GravitDarkPalette = GravitPalette(
    isDark = true,
    pitch = Color(0xFF000000),
    background = Color(0xFF000000),        // --app-background: #000
    surface = Color(0xFF161617),           // --app-surface: #161617
    surfaceHover = Color(0xFF1D1D1F),      // --app-surface-hover: #1d1d1f
    surfaceRaised = Color(0xFF262629),     // Active floating pill inside dark tray
    glass = Color(0xD8161617),             // Frosted obsidian glass
    glassClear = Color(0xCC0C0C0E),        // Cinema video overlay HUD glass
    glassOpaque = Color(0xFA161617),
    scrim = Color(0x8F000000),             // --app-scrim: #0000008f
    specularRim = Color(0x38FFFFFF),
    border = Color(0x29FFFFFF),            // --app-border: #ffffff29
    borderSubtle = Color(0x17FFFFFF),      // --app-border-subtle: #ffffff17
    textPrimary = Color(0xFFF5F5F7),       // --app-text-primary: #f5f5f7
    textSecondary = Color(0xFFA1A1A6),     // --app-text-secondary: #a1a1a6
    textMuted = Color(0xFF8E8E93),         // --app-text-muted: #8e8e93
    pillFill = Color(0xFFF5F5F7),          // Solid monochrome CTA fill
    pillText = Color(0xFF000000),          // Ink inside primary CTA
    trackNeutral = Color(0xFF2C2C2E),
    switchOffTrack = Color(0xFF2C2C2E),
    switchKnobOn = Color(0xFF000000),
    switchKnobOff = Color(0xFFF5F5F7)
)

val LocalGravitColors = staticCompositionLocalOf { GravitDarkPalette }
val LocalReduceMotionOverride = staticCompositionLocalOf { false }

val GravitIsDark: Boolean @Composable @ReadOnlyComposable get() = LocalGravitColors.current.isDark
val GravitPitch: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.pitch
val GravitVoid: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.background
val GravitSidebar: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.surface
val GravitTitanium: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.surface
val GravitElevated: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.surfaceHover
val GravitElevatedHigh: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.surfaceRaised

val GravitGlass: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.glass
val GravitGlassClear: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.glassClear
val GravitGlassOpaque: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.glassOpaque
val GravitScrim: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.scrim
val GravitSpecularRim: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.specularRim
val GravitBorder: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.border
val GravitBorderSubtle: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.borderSubtle

val GravitTextPrimary: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.textPrimary
val GravitTextSecondary: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.textSecondary
val GravitTextMuted: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.textMuted
val GravitPillFill: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.pillFill
val GravitPillText: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.pillText
val GravitTrackNeutral: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.trackNeutral

// Strict Achromatic Aliases (no chromatic colors anywhere)
val GravitIceBlue: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.textPrimary
val GravitIceSoft: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.textSecondary
val GravitEmber: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.textPrimary
val GravitEmberHover: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.pillFill
val GravitEmberSubtle: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.surfaceHover
val GravitIndigo: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.textSecondary
val GravitSuccess: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.textPrimary
val GravitWarning: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.textSecondary
val GravitDestructive: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.textPrimary

// Compatibility aliases
val AppleBlack: Color @Composable @ReadOnlyComposable get() = GravitPitch
val AppleCanvas: Color @Composable @ReadOnlyComposable get() = GravitVoid
val AppleSurface: Color @Composable @ReadOnlyComposable get() = GravitTitanium
val AppleSurfaceSubtle: Color @Composable @ReadOnlyComposable get() = GravitElevated
val AppleSurfaceElevated: Color @Composable @ReadOnlyComposable get() = GravitElevatedHigh
val AppleGlassFill: Color @Composable @ReadOnlyComposable get() = GravitGlass
val AppleGlassClear: Color @Composable @ReadOnlyComposable get() = GravitGlassClear
val AppleGlassOpaque: Color @Composable @ReadOnlyComposable get() = GravitGlassOpaque
val AppleGlassLight: Color @Composable @ReadOnlyComposable get() = GravitSpecularRim
val AppleHairline: Color @Composable @ReadOnlyComposable get() = GravitBorderSubtle
val AppleBlue: Color @Composable @ReadOnlyComposable get() = GravitTextPrimary
val AppleTeal: Color @Composable @ReadOnlyComposable get() = GravitTextSecondary
val AppleIndigo: Color @Composable @ReadOnlyComposable get() = GravitTextSecondary
val AppleGreen: Color @Composable @ReadOnlyComposable get() = GravitTextPrimary
val AppleAmber: Color @Composable @ReadOnlyComposable get() = GravitTextSecondary
val AppleRed: Color @Composable @ReadOnlyComposable get() = GravitTextPrimary
val TextPrimary: Color @Composable @ReadOnlyComposable get() = GravitTextPrimary
val TextSecondary: Color @Composable @ReadOnlyComposable get() = GravitTextSecondary
val TextTertiary: Color @Composable @ReadOnlyComposable get() = GravitTextMuted

object GravitSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val xxxl = 32.dp
}

object GravitRadius {
    val xs = 6.dp
    val sm = 10.dp
    val md = 14.dp
    val lg = 20.dp
    val xl = 26.dp
}

val GravitMonoStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontFeatureSettings = "tnum"
)

@Composable
private fun buildGravitTypography(palette: GravitPalette): Typography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 36.sp,
        lineHeight = 39.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.9).sp,
        color = palette.textPrimary
    ),
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 30.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.75).sp,
        color = palette.textPrimary
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 21.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.42).sp,
        color = palette.textPrimary
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 16.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.22).sp,
        color = palette.textPrimary
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 14.5.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = (-0.1).sp,
        color = palette.textPrimary
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 12.5.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.sp,
        color = palette.textSecondary
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 11.5.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.4.sp,
        color = palette.textMuted
    )
)

@Composable
fun PlayXTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    reduceMotionOverride: Boolean = false,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        AppThemeMode.SYSTEM -> systemDark
        AppThemeMode.WHITE -> false
        AppThemeMode.DARK -> true
    }
    val palette = if (useDark) GravitDarkPalette else GravitLightPalette
    val colorScheme = if (useDark) {
        darkColorScheme(
            primary = palette.pillFill,
            onPrimary = palette.pillText,
            secondary = palette.textSecondary,
            onSecondary = palette.background,
            tertiary = palette.textMuted,
            error = palette.textPrimary,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceHover,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.borderSubtle
        )
    } else {
        lightColorScheme(
            primary = palette.pillFill,
            onPrimary = palette.pillText,
            secondary = palette.textSecondary,
            onSecondary = palette.background,
            tertiary = palette.textMuted,
            error = palette.textPrimary,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceHover,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.borderSubtle
        )
    }

    CompositionLocalProvider(
        LocalGravitColors provides palette,
        LocalReduceMotionOverride provides reduceMotionOverride
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = buildGravitTypography(palette),
            content = content
        )
    }
}
