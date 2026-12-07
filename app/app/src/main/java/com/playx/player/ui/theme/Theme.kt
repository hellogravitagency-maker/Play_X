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
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.playx.player.model.AppThemeMode

/**
 * GX Player — Apple White & Black Monochrome Design System (`White` & `Black`).
 * Matches the Windows GX-Player (`ui_kit.rs`) pure monochrome palette with zero gradients.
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
    val switchKnobOff: Color,
    val accentPrimary: Color,
    val accentCyan: Color,
    val accentAmber: Color,
    val accentEmerald: Color,
    val accentViolet: Color,
    val accentSky: Color,
    val accentCoral: Color,
    val accentWarm: Color
)

private val GravitLightPalette = GravitPalette(
    isDark = false,
    pitch = Color(0xFF000000),
    background = Color(0xFFFFFFFF),        // Pure White monochrome canvas
    surface = Color(0xFFF7F7F9),           // Crisp light neutral card (k::card)
    surfaceHover = Color(0xFFEDEDF1),      // Elevated light neutral (k::card_hi)
    surfaceRaised = Color(0xFFFFFFFF),     // Active floating pill (k::card_max)
    glass = Color(0xF6FFFFFF),             // Frosted white dock (k::glass)
    glassClear = Color(0xE4101012),        // Cinema video overlay HUD glass
    glassOpaque = Color(0xFFFFFFFF),       // Sheet surface (k::sheet)
    scrim = Color(0x52000000),
    specularRim = Color(0x26000000),
    border = Color(0x26000000),            // rgba(0, 0, 0, 38)
    borderSubtle = Color(0x12000000),      // rgba(0, 0, 0, 18)
    textPrimary = Color(0xFF111113),       // rgb(17, 17, 19)
    textSecondary = Color(0xFF66666C),     // rgb(102, 102, 108)
    textMuted = Color(0xFF8E8E93),         // rgb(142, 142, 147)
    pillFill = Color(0xFF000000),          // Pure Black pill CTA
    pillText = Color(0xFFFFFFFF),
    trackNeutral = Color(0xFFE5E5EA),      // rgb(229, 229, 234)
    switchOffTrack = Color(0xFFE5E5EA),
    switchKnobOn = Color(0xFFFFFFFF),
    switchKnobOff = Color(0xFFFFFFFF),
    accentPrimary = Color(0xFF111113),     // Strict achromatic monochrome
    accentCyan = Color(0xFF111113),
    accentAmber = Color(0xFF111113),
    accentEmerald = Color(0xFF111113),
    accentViolet = Color(0xFF111113),
    accentSky = Color(0xFF66666C),
    accentCoral = Color(0xFF111113),
    accentWarm = Color(0xFF111113)
)

private val GravitDarkPalette = GravitPalette(
    isDark = true,
    pitch = Color(0xFF000000),
    background = Color(0xFF000000),        // Pure Pitch Black monochrome canvas
    surface = Color(0xFF121215),           // Neutral carbon card (k::card)
    surfaceHover = Color(0xFF1C1C20),      // Elevated carbon card (k::card_hi)
    surfaceRaised = Color(0xFF28282D),     // Active floating pill (k::card_max)
    glass = Color(0xF2141416),             // Smoked carbon dock (k::glass)
    glassClear = Color(0xE4101012),        // Cinema video overlay HUD glass
    glassOpaque = Color(0xFF141416),       // Sheet surface (k::sheet)
    scrim = Color(0x94000000),
    specularRim = Color.Transparent,
    border = Color(0x1EFFFFFF),            // Subtle dark-mode control outline
    borderSubtle = Color(0x14FFFFFF),      // Subtle dark-mode hairline divider
    textPrimary = Color(0xFFF5F5F7),       // rgb(245, 245, 247)
    textSecondary = Color(0xFFA1A1A6),     // rgb(161, 161, 166)
    textMuted = Color(0xFF6E6E73),         // rgb(110, 110, 115)
    pillFill = Color(0xFFFFFFFF),          // Pure White pill CTA
    pillText = Color(0xFF000000),          // Pure Black ink on active pill
    trackNeutral = Color(0xFF2C2C2E),      // rgb(44, 44, 46)
    switchOffTrack = Color(0xFF2C2C2E),
    switchKnobOn = Color(0xFF000000),
    switchKnobOff = Color(0xFF98989D),     // rgb(152, 152, 157)
    accentPrimary = Color(0xFFF5F5F7),     // Strict achromatic monochrome
    accentCyan = Color(0xFFF5F5F7),
    accentAmber = Color(0xFFF5F5F7),
    accentEmerald = Color(0xFFF5F5F7),
    accentViolet = Color(0xFFF5F5F7),
    accentSky = Color(0xFFA1A1A6),
    accentCoral = Color(0xFFF5F5F7),
    accentWarm = Color(0xFFF5F5F7)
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

// Semantic Monochrome Tokens
val GravitAccent: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.accentPrimary
val GravitCyan: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.accentCyan
val GravitAmber: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.accentAmber
val GravitEmerald: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.accentEmerald
val GravitViolet: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.accentViolet
val GravitSky: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.accentSky
val GravitCoral: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.accentCoral
val GravitWarm: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.accentWarm

// Semantic & Compatibility Aliases
val GravitIceBlue: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.accentCyan
val GravitIceSoft: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.accentSky
val GravitEmber: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.accentWarm
val GravitEmberHover: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.accentPrimary
val GravitEmberSubtle: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.surfaceHover
val GravitIndigo: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.accentViolet
val GravitSuccess: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.accentEmerald
val GravitWarning: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.accentAmber
val GravitDestructive: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.accentCoral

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
val AppleBlue: Color @Composable @ReadOnlyComposable get() = GravitAccent
val AppleTeal: Color @Composable @ReadOnlyComposable get() = GravitCyan
val AppleIndigo: Color @Composable @ReadOnlyComposable get() = GravitViolet
val AppleGreen: Color @Composable @ReadOnlyComposable get() = GravitEmerald
val AppleAmber: Color @Composable @ReadOnlyComposable get() = GravitAmber
val AppleRed: Color @Composable @ReadOnlyComposable get() = GravitCoral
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
    val colorScheme = remember(palette) {
        if (useDark) {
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
    }
    val typography = remember(palette) { buildGravitTypography(palette) }

    CompositionLocalProvider(
        LocalGravitColors provides palette,
        LocalReduceMotionOverride provides reduceMotionOverride
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            content = content
        )
    }
}
