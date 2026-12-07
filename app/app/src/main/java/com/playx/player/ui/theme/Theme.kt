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
    background = Color(0xFFF4F4F6),        // Soft Porcelain canvas so white cards breathe cleanly
    surface = Color(0xFFFFFFFF),           // Crisp pure white cards
    surfaceHover = Color(0xFFEAEAEF),      // Subtle neutral well / pressed state
    surfaceRaised = Color(0xFFFFFFFF),     // Active floating pill
    glass = Color(0xF2FFFFFF),             // Frosted white dock
    glassClear = Color(0xD9121216),        // Cinema video overlay HUD glass
    glassOpaque = Color(0xFFFFFFFF),       // Sheet surface
    scrim = Color(0x47000000),
    specularRim = Color(0x18000000),
    border = Color(0x18000000),            // Whisper-thin control outline
    borderSubtle = Color(0x0D000000),      // Ultra-soft hairline divider
    textPrimary = Color(0xFF111114),
    textSecondary = Color(0xFF63636B),
    textMuted = Color(0xFF8E8E96),
    pillFill = Color(0xFF111114),          // Deep ink pill CTA
    pillText = Color(0xFFFFFFFF),
    trackNeutral = Color(0xFFE2E2E8),
    switchOffTrack = Color(0xFFDCDCE3),
    switchKnobOn = Color(0xFFFFFFFF),
    switchKnobOff = Color(0xFFFFFFFF),
    accentPrimary = Color(0xFF111114),
    accentCyan = Color(0xFF111114),
    accentAmber = Color(0xFF111114),
    accentEmerald = Color(0xFF111114),
    accentViolet = Color(0xFF111114),
    accentSky = Color(0xFF63636B),
    accentCoral = Color(0xFF111114),
    accentWarm = Color(0xFF111114)
)

private val GravitDarkPalette = GravitPalette(
    isDark = true,
    pitch = Color(0xFF000000),
    background = Color(0xFF000000),        // Pure OLED black matching Windows ui_kit.rs
    surface = Color(0xFF121215),           // Subtle matte carbon card matching Windows rgb(18,18,21)
    surfaceHover = Color(0xFF1C1C20),      // Elevated carbon well matching Windows rgb(28,28,32)
    surfaceRaised = Color(0xFF28282D),     // Active floating pill matching Windows rgb(40,40,45)
    glass = Color(0xF2121215),             // Frosted dark dock matching Windows glass()
    glassClear = Color(0xD90E0E11),        // Cinema video overlay HUD glass
    glassOpaque = Color(0xFF0B0B0D),       // Near-black modal sheet surface
    scrim = Color(0x99000000),
    specularRim = Color(0x14FFFFFF),
    border = Color(0x1AFFFFFF),            // Subtle glass rim
    borderSubtle = Color(0x10FFFFFF),      // Hairline divider
    textPrimary = Color(0xFFF5F5F7),
    textSecondary = Color(0xFFA1A1A6),
    textMuted = Color(0xFF6E6E73),
    pillFill = Color(0xFFFFFFFF),          // Pure white monochrome CTA matching Windows
    pillText = Color(0xFF000000),
    trackNeutral = Color(0xFF2C2C2E),
    switchOffTrack = Color(0xFF2C2C2E),
    switchKnobOn = Color(0xFF000000),
    switchKnobOff = Color(0xFFA1A1A6),
    accentPrimary = Color(0xFFFFFFFF),
    accentCyan = Color(0xFFFFFFFF),
    accentAmber = Color(0xFFFFFFFF),
    accentEmerald = Color(0xFFFFFFFF),
    accentViolet = Color(0xFFFFFFFF),
    accentSky = Color(0xFFA1A1A6),
    accentCoral = Color(0xFFFFFFFF),
    accentWarm = Color(0xFFFFFFFF)
)

@Immutable
data class GravitColorSwatch(
    val id: String,
    val label: String,
    val argb: Long
)

object GravitProfileColors {
    val swatches: List<GravitColorSwatch> = listOf(
        GravitColorSwatch("mono", "Monochrome", 0L),
        GravitColorSwatch("silver", "Silver", 0xFFA1A1A6L),
        GravitColorSwatch("blue", "Blue", 0xFF0A84FFL),
        GravitColorSwatch("indigo", "Indigo", 0xFF5E5CE6L),
        GravitColorSwatch("violet", "Violet", 0xFFBF5AF2L),
        GravitColorSwatch("rose", "Rose", 0xFFFF375FL),
        GravitColorSwatch("amber", "Amber", 0xFFFF9F0AL),
        GravitColorSwatch("emerald", "Emerald", 0xFF30D158L),
        GravitColorSwatch("cyan", "Cyan", 0xFF64D2FFL)
    )

    fun swatchLabel(argb: Long): String =
        swatches.firstOrNull { it.argb == argb }?.label ?: "Custom"

    fun contrastInk(bg: Color): Color {
        val lum = 0.2126f * bg.red + 0.7152f * bg.green + 0.0722f * bg.blue
        return if (lum > 0.50f) Color(0xFF000000) else Color(0xFFFFFFFF)
    }

    fun initialsFor(name: String): String {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return when {
            parts.isEmpty() -> "G"
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> "${parts.first().take(1)}${parts.last().take(1)}".uppercase()
        }
    }
}

private fun applyAccentToPalette(base: GravitPalette, accentColorArgb: Long): GravitPalette {
    if (accentColorArgb == 0L) return base
    val rawAccent = Color(accentColorArgb)
    val accent = if (!base.isDark && rawAccent == Color.White) Color(0xFF111114) else rawAccent
    val onAccent = GravitProfileColors.contrastInk(accent)
    return base.copy(
        pillFill = accent,
        pillText = onAccent,
        switchKnobOn = onAccent,
        accentPrimary = accent,
        accentCyan = accent,
        accentAmber = accent,
        accentEmerald = accent,
        accentViolet = accent,
        accentCoral = accent,
        accentWarm = accent
    )
}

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
    fontFamily = FontFamily.SansSerif,
    fontFeatureSettings = "tnum"
)

val GravitCodeStyle = TextStyle(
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
    accentColorArgb: Long = 0L,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        AppThemeMode.SYSTEM -> systemDark
        AppThemeMode.WHITE -> false
        AppThemeMode.DARK -> true
    }
    val palette = remember(useDark, accentColorArgb) {
        applyAccentToPalette(if (useDark) GravitDarkPalette else GravitLightPalette, accentColorArgb)
    }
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
