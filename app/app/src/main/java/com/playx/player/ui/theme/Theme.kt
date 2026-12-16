package com.playx.player.ui.theme

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.playx.player.model.AppThemeMode

/**
 * GX Player — Apple-style calm monochrome design system backed strictly by [GxTokens].
 */
@Immutable
data class GravitPalette(
    val isDark: Boolean,
    val pitch: Color,
    val background: Color,
    val sidebar: Color,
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
    val textSecondaryAccessible: Color,
    val textMuted: Color,
    val pillFill: Color,
    val pillText: Color,
    val trackNeutral: Color,
    val switchOffTrack: Color,
    val switchKnobOn: Color,
    val switchKnobOff: Color,
    val systemBlue: Color,
    val systemGreen: Color,
    val systemOrange: Color,
    val systemRed: Color,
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
    background = EchoPalette.LightBg,
    sidebar = EchoPalette.LightBgGrouped,
    surface = EchoPalette.LightSurface,
    surfaceHover = EchoPalette.LightBgGrouped,
    surfaceRaised = EchoPalette.LightSurfaceRaised,
    glass = EchoMaterialKind.Chrome.lightTint,
    glassClear = GxTokens.Colors.VideoHud.glass,
    glassOpaque = EchoPalette.LightSurfaceRaised,
    scrim = EchoPalette.LightScrim,
    specularRim = GxTokens.Colors.VideoHud.border,
    border = EchoPalette.LightSeparator,
    borderSubtle = EchoPalette.LightSeparator,
    textPrimary = EchoPalette.LightTextPrimary,
    textSecondary = EchoPalette.LightTextSecondary,
    textSecondaryAccessible = EchoPalette.LightTextSecondary,
    textMuted = EchoPalette.LightTextTertiary,
    pillFill = EchoPalette.MonoLight,
    pillText = EchoPalette.OnMonoLight,
    trackNeutral = EchoPalette.LightFill,
    switchOffTrack = Color(0x38787880),
    switchKnobOn = EchoPalette.OnMonoLight,
    switchKnobOff = Color.White,
    systemBlue = Color(0xFF007AFF),
    systemGreen = EchoPalette.LightSuccess,
    systemOrange = Color(0xFFD97706),
    systemRed = EchoPalette.LightDanger,
    accentPrimary = EchoPalette.MonoLight,
    accentCyan = Color(0xFF06B6D4),
    accentAmber = Color(0xFFD97706),
    accentEmerald = EchoPalette.LightSuccess,
    accentViolet = Color(0xFF0D9488),
    accentSky = EchoPalette.LightTextSecondary,
    accentCoral = Color(0xFFE11D48),
    accentWarm = Color(0xFFD97706)
)

private val GravitDarkPalette = GravitPalette(
    isDark = true,
    pitch = Color(0xFF000000),
    background = EchoPalette.DarkBg,
    sidebar = EchoPalette.DarkBgGrouped,
    surface = EchoPalette.DarkSurface,
    surfaceHover = EchoPalette.DarkSurfaceRaised,
    surfaceRaised = EchoPalette.DarkSurfaceRaised,
    glass = EchoMaterialKind.Chrome.darkTint,
    glassClear = GxTokens.Colors.VideoHud.glass,
    glassOpaque = EchoPalette.DarkSurface,
    scrim = EchoPalette.DarkScrim,
    specularRim = GxTokens.Colors.VideoHud.border,
    border = EchoPalette.DarkSeparator,
    borderSubtle = EchoPalette.DarkSeparator,
    textPrimary = EchoPalette.DarkTextPrimary,
    textSecondary = EchoPalette.DarkTextSecondary,
    textSecondaryAccessible = EchoPalette.DarkTextSecondary,
    textMuted = EchoPalette.DarkTextTertiary,
    pillFill = EchoPalette.MonoDark,
    pillText = EchoPalette.OnMonoDark,
    trackNeutral = EchoPalette.DarkFill,
    switchOffTrack = Color(0x52787880),
    switchKnobOn = EchoPalette.OnMonoDark,
    switchKnobOff = Color(0xFFF5F5F7),
    systemBlue = Color(0xFF0A84FF),
    systemGreen = EchoPalette.DarkSuccess,
    systemOrange = Color(0xFFFF9F0A),
    systemRed = EchoPalette.DarkDanger,
    accentPrimary = EchoPalette.MonoDark,
    accentCyan = Color(0xFF64D2FF),
    accentAmber = Color(0xFFFF9F0A),
    accentEmerald = EchoPalette.DarkSuccess,
    accentViolet = Color(0xFF2DD4BF),
    accentSky = EchoPalette.DarkTextSecondary,
    accentCoral = Color(0xFFFF453A),
    accentWarm = Color(0xFFFF9F0A)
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
        GravitColorSwatch("teal", "Teal", 0xFF14B8A6L),
        GravitColorSwatch("emerald", "Emerald", 0xFF22C55EL),
        GravitColorSwatch("amber", "Amber", 0xFFF59E0BL),
        GravitColorSwatch("coral", "Coral", 0xFFFF6B4AL),
        GravitColorSwatch("rose", "Rose", 0xFFE11D48L),
        GravitColorSwatch("cyan", "Cyan", 0xFF06B6D4L)
    )

    fun swatchLabel(argb: Long): String =
        swatches.firstOrNull { it.argb == argb }?.label ?: "Custom"

    fun contrastInk(bg: Color): Color {
        val lum = 0.2126f * bg.red + 0.7152f * bg.green + 0.0722f * bg.blue
        return if (lum > 0.50f) GxTokens.Colors.Light.label else GxTokens.Colors.Dark.label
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
    val spec = echoAccentSpecForArgb(accentColorArgb)
    val accent = if (base.isDark) spec.dark else spec.light
    val onAccent = if (base.isDark) spec.onDark else spec.onLight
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
val LocalReduceTransparencyOverride = staticCompositionLocalOf { false }
val LocalIsTvMode = staticCompositionLocalOf { false }
val LocalTvTypeScale = staticCompositionLocalOf { 1f }

const val TV_TYPE_SCALE: Float = 1.5f

fun isAndroidTvDevice(context: Context): Boolean {
    val uiModeManager = runCatching {
        context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    }.getOrNull()
    val isTvUiMode = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
        (context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION
    val hasLeanback = runCatching {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }.getOrDefault(false)
    return isTvUiMode || hasLeanback
}

val GravitIsDark: Boolean @Composable @ReadOnlyComposable get() = LocalGravitColors.current.isDark
val GravitPitch: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.pitch
val GravitVoid: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.background
val GravitSidebar: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.sidebar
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
val GravitTextSecondaryAccessible: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.textSecondaryAccessible
val GravitTextMuted: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.textMuted
val GravitPillFill: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.pillFill
val GravitPillText: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.pillText
val GravitTrackNeutral: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.trackNeutral

val GravitSystemBlue: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.systemBlue
val GravitSystemGreen: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.systemGreen
val GravitSystemOrange: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.systemOrange
val GravitSystemRed: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.systemRed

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
val GravitSuccess: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.systemGreen
val GravitWarning: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.systemOrange
val GravitDestructive: Color @Composable @ReadOnlyComposable get() = LocalGravitColors.current.systemRed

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
val AppleBlue: Color @Composable @ReadOnlyComposable get() = GravitSystemBlue
val AppleTeal: Color @Composable @ReadOnlyComposable get() = GravitCyan
val AppleIndigo: Color @Composable @ReadOnlyComposable get() = GravitViolet
val AppleGreen: Color @Composable @ReadOnlyComposable get() = GravitSystemGreen
val AppleAmber: Color @Composable @ReadOnlyComposable get() = GravitSystemOrange
val AppleRed: Color @Composable @ReadOnlyComposable get() = GravitSystemRed
val TextPrimary: Color @Composable @ReadOnlyComposable get() = GravitTextPrimary
val TextSecondary: Color @Composable @ReadOnlyComposable get() = GravitTextSecondary
val TextTertiary: Color @Composable @ReadOnlyComposable get() = GravitTextMuted

object GravitSpacing {
    val none = GxTokens.Spacing.none
    val hairline = GxTokens.Spacing.hairline
    val xs = GxTokens.Spacing.s4
    val sm = GxTokens.Spacing.s8
    val md = GxTokens.Spacing.s12
    val lg = GxTokens.Spacing.s16
    val xl = GxTokens.Spacing.s24
    val xxl = GxTokens.Spacing.s24
    val xxxl = GxTokens.Spacing.s32
    val section = GxTokens.Spacing.s48
}

object GravitRadius {
    val none = GxTokens.Radius.none
    val xs = GxTokens.Radius.chip
    val sm = GxTokens.Radius.chip
    val md = GxTokens.Radius.card
    val lg = GxTokens.Radius.sheet
    val xl = GxTokens.Radius.dock
}

object GxType {
    val LargeTitleBase = TextStyle(
        fontFamily = echoInterFamily(32f),
        fontSize = GxTokens.Type.largeTitleSize,
        lineHeight = GxTokens.Type.largeTitleLineHeight,
        fontWeight = GxTokens.Type.largeTitleWeight,
        letterSpacing = GxTokens.Type.largeTitleLetterSpacing
    )
    val TitleBase = TextStyle(
        fontFamily = echoInterFamily(22f),
        fontSize = GxTokens.Type.titleSize,
        lineHeight = GxTokens.Type.titleLineHeight,
        fontWeight = GxTokens.Type.titleWeight,
        letterSpacing = GxTokens.Type.titleLetterSpacing
    )
    val HeadlineBase = TextStyle(
        fontFamily = echoInterFamily(17f),
        fontSize = GxTokens.Type.headlineSize,
        lineHeight = GxTokens.Type.headlineLineHeight,
        fontWeight = GxTokens.Type.headlineWeight,
        letterSpacing = GxTokens.Type.headlineLetterSpacing
    )
    val BodyBase = TextStyle(
        fontFamily = echoInterFamily(17f),
        fontSize = GxTokens.Type.bodySize,
        lineHeight = GxTokens.Type.bodyLineHeight,
        fontWeight = GxTokens.Type.bodyWeight,
        letterSpacing = GxTokens.Type.bodyLetterSpacing
    )
    val SubheadBase = TextStyle(
        fontFamily = echoInterFamily(15f),
        fontSize = GxTokens.Type.subheadSize,
        lineHeight = GxTokens.Type.subheadLineHeight,
        fontWeight = GxTokens.Type.subheadWeight,
        letterSpacing = GxTokens.Type.subheadLetterSpacing
    )
    val FootnoteBase = TextStyle(
        fontFamily = echoInterFamily(14f),
        fontSize = GxTokens.Type.footnoteSize,
        lineHeight = GxTokens.Type.footnoteLineHeight,
        fontWeight = GxTokens.Type.footnoteWeight,
        letterSpacing = GxTokens.Type.footnoteLetterSpacing
    )
    val CaptionBase = TextStyle(
        fontFamily = echoInterFamily(14f),
        fontSize = GxTokens.Type.captionSize,
        lineHeight = GxTokens.Type.captionLineHeight,
        fontWeight = GxTokens.Type.captionWeight,
        letterSpacing = GxTokens.Type.captionLetterSpacing
    )

    fun scaled(style: TextStyle, scale: Float): TextStyle =
        if (scale == 1f) style else style.copy(
            fontSize = style.fontSize * scale,
            lineHeight = style.lineHeight * scale
        )

    val LargeTitle: TextStyle
        @Composable @ReadOnlyComposable get() = scaled(LargeTitleBase, LocalTvTypeScale.current)
    val Title: TextStyle
        @Composable @ReadOnlyComposable get() = scaled(TitleBase, LocalTvTypeScale.current)
    val Headline: TextStyle
        @Composable @ReadOnlyComposable get() = scaled(HeadlineBase, LocalTvTypeScale.current)
    val Body: TextStyle
        @Composable @ReadOnlyComposable get() = scaled(BodyBase, LocalTvTypeScale.current)
    val Subhead: TextStyle
        @Composable @ReadOnlyComposable get() = scaled(SubheadBase, LocalTvTypeScale.current)
    val Footnote: TextStyle
        @Composable @ReadOnlyComposable get() = scaled(FootnoteBase, LocalTvTypeScale.current)
    val Caption: TextStyle
        @Composable @ReadOnlyComposable get() = scaled(CaptionBase, LocalTvTypeScale.current)
}

val GravitMonoStyle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontFeatureSettings = "tnum"
)

val GravitCodeStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontFeatureSettings = "tnum"
)

private fun buildGravitTypography(palette: GravitPalette, typeScale: Float = 1f): Typography = Typography(
    displayLarge = GxType.scaled(GxType.LargeTitleBase, typeScale).copy(color = palette.textPrimary),
    displaySmall = GxType.scaled(GxType.TitleBase, typeScale).copy(color = palette.textPrimary),
    headlineSmall = GxType.scaled(GxType.TitleBase, typeScale).copy(color = palette.textPrimary),
    titleMedium = GxType.scaled(GxType.HeadlineBase, typeScale).copy(color = palette.textPrimary),
    bodyLarge = GxType.scaled(GxType.BodyBase, typeScale).copy(color = palette.textPrimary),
    bodyMedium = GxType.scaled(GxType.SubheadBase, typeScale).copy(color = palette.textPrimary),
    bodySmall = GxType.scaled(GxType.FootnoteBase, typeScale).copy(color = palette.textSecondaryAccessible),
    labelMedium = GxType.scaled(GxType.CaptionBase, typeScale).copy(color = palette.textSecondaryAccessible),
    labelSmall = GxType.scaled(GxType.CaptionBase, typeScale).copy(color = palette.textSecondaryAccessible)
)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PlayXTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    reduceMotionOverride: Boolean = false,
    reduceTransparencyOverride: Boolean = false,
    accentColorArgb: Long = 0L,
    tvModeOverride: Boolean? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val inputModeManager = LocalInputModeManager.current
    val isTv = remember(context, tvModeOverride) { tvModeOverride ?: isAndroidTvDevice(context) }
    LaunchedEffect(isTv, inputModeManager) {
        if (isTv) {
            runCatching { inputModeManager.requestInputMode(InputMode.Keyboard) }
        }
    }
    val tvTypeScale = if (isTv) TV_TYPE_SCALE else 1f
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
                secondary = palette.textSecondaryAccessible,
                onSecondary = palette.background,
                tertiary = palette.textMuted,
                error = palette.systemRed,
                background = palette.background,
                onBackground = palette.textPrimary,
                surface = palette.surface,
                onSurface = palette.textPrimary,
                surfaceVariant = palette.surfaceHover,
                onSurfaceVariant = palette.textSecondaryAccessible,
                outline = palette.borderSubtle
            )
        } else {
            lightColorScheme(
                primary = palette.pillFill,
                onPrimary = palette.pillText,
                secondary = palette.textSecondaryAccessible,
                onSecondary = palette.background,
                tertiary = palette.textMuted,
                error = palette.systemRed,
                background = palette.background,
                onBackground = palette.textPrimary,
                surface = palette.surface,
                onSurface = palette.textPrimary,
                surfaceVariant = palette.surfaceHover,
                onSurfaceVariant = palette.textSecondaryAccessible,
                outline = palette.borderSubtle
            )
        }
    }
    val typography = remember(palette, tvTypeScale) { buildGravitTypography(palette, tvTypeScale) }
    val echoColors = remember(useDark, accentColorArgb) { echoColorsFor(useDark, accentColorArgb) }
    val echoType = remember(tvTypeScale) { buildEchoType(tvTypeScale) }
    val echoBackdrop = rememberEchoBackdrop()

    CompositionLocalProvider(
        LocalGravitColors provides palette,
        LocalReduceMotionOverride provides reduceMotionOverride,
        LocalReduceTransparencyOverride provides reduceTransparencyOverride,
        LocalIsTvMode provides isTv,
        LocalTvTypeScale provides tvTypeScale,
        LocalEchoColors provides echoColors,
        LocalEchoType provides echoType,
        LocalReducedMotion provides reduceMotionOverride,
        LocalEchoReduceTransparency provides reduceTransparencyOverride,
        LocalEchoBackdrop provides echoBackdrop,
        LocalMinimumInteractiveComponentSize provides 48.dp
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            content = content
        )
    }
}
