package com.playx.player.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

/**
 * Single accessor for Echo Calm design tokens across Play-x Android.
 */
object Echo {
    val colors: EchoColors
        @Composable @ReadOnlyComposable get() = LocalEchoColors.current
    val type: EchoType
        @Composable @ReadOnlyComposable get() = LocalEchoType.current
    val spacing = EchoSpacing
    val radius = EchoRadius
    val shapes = EchoShapes
    val motion = EchoMotion
    val insets = EchoInsets
}

@Immutable
data class EchoColors(
    val isDark: Boolean,
    /** Plain content screens (Folders, Videos, Explore). Pure white light / true black dark. */
    val bg: Color,
    /** Settings and inset-grouped screens (#F2F2F7 light / #000000 dark). */
    val bgGrouped: Color,
    /** Grouped cell, sheet container, dialog. */
    val surface: Color,
    /** Floating chrome fallback, popover, elevated card. */
    val surfaceRaised: Color,
    /** Search field, chip, segmented container, icon well, skeleton block. */
    val fill: Color,
    /** Pressed row / cell highlight. */
    val fillPressed: Color,
    /** Hairline (0.5 dp). */
    val separator: Color,
    val separatorOpaque: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    /** Single meaningful accent (Echo Monochrome by default, customizable by user). */
    val accent: Color,
    val onAccent: Color,
    /** Soft tinted fill for active chips, featured banners, icon accents. */
    val accentFill: Color,
    val love: Color,
    val danger: Color,
    val success: Color,
    val scrim: Color
) {
    val onArt: Color get() = Color.White
    val onArtSecondary: Color get() = Color.White.copy(alpha = 0.72f)
}

internal object EchoPalette {
    // Light ("Calm" pure white canvas + #F2F2F7 grouped)
    val LightBg = Color(0xFFFFFFFF)
    val LightBgGrouped = Color(0xFFF2F2F7)
    val LightSurface = Color(0xFFFFFFFF)
    val LightSurfaceRaised = Color(0xFFFFFFFF)
    val LightFill = Color(0x14787880)
    val LightFillPressed = Color(0x0D000000)
    val LightSeparator = Color(0x2E3C3C43)
    val LightTextPrimary = Color(0xFF1D1D1F)
    val LightTextSecondary = Color(0xFF6E6E73)
    val LightTextTertiary = Color(0xFF8E8E93)
    val LightLove = Color(0xFFD70040)
    val LightDanger = Color(0xFFC62828)
    val LightSuccess = Color(0xFF1F8A4C)
    val LightScrim = Color(0x66000000)

    // Dark (Pure OLED Black with cohesive obsidian surfaces & crisp silver neutrals)
    val DarkBg = Color(0xFF000000)
    val DarkBgGrouped = Color(0xFF000000)
    val DarkSurface = Color(0xFF111114)
    val DarkSurfaceRaised = Color(0xFF1C1C21)
    val DarkFill = Color(0x1CFFFFFF)
    val DarkFillPressed = Color(0x14FFFFFF)
    val DarkSeparator = Color(0x1AFFFFFF)
    val DarkTextPrimary = Color(0xFFF5F5F7)
    val DarkTextSecondary = Color(0xFFA0A0A8)
    val DarkTextTertiary = Color(0xFF84848D)
    val DarkLove = Color(0xFFFF5C7C)
    val DarkDanger = Color(0xFFFF5E57)
    val DarkSuccess = Color(0xFF30D158)
    val DarkScrim = Color(0xB8000000)

    // Neutral Monochrome default accent (WCAG >= 4.5:1 verified, zero purple)
    val MonoLight = Color(0xFF1D1D1F)
    val MonoDark = Color(0xFFF5F5F7)
    val OnMonoLight = Color(0xFFFFFFFF)
    val OnMonoDark = Color(0xFF0A0A0C)
}

@Immutable
data class EchoAccentSpec(
    val light: Color,
    val dark: Color,
    val onLight: Color,
    val onDark: Color
)

fun echoContrastOn(background: Color): Color {
    val darkInk = Color(0xFF111214)
    return if (contrastRatio(background, darkInk) >= contrastRatio(background, Color.White)) {
        darkInk
    } else {
        Color.White
    }
}

private fun contrastRatio(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    val hi = maxOf(la, lb)
    val lo = minOf(la, lb)
    return (hi + 0.05f) / (lo + 0.05f)
}

private fun colorToHsl(color: Color): FloatArray {
    val r = color.red; val g = color.green; val b = color.blue
    val max = maxOf(r, g, b); val min = minOf(r, g, b)
    val l = (max + min) / 2f
    if (max == min) return floatArrayOf(0f, 0f, l)
    val d = max - min
    val s = if (l > 0.5f) d / (2f - max - min) else d / (max + min)
    val h = when (max) {
        r -> ((g - b) / d + (if (g < b) 6f else 0f)) / 6f
        g -> ((b - r) / d + 2f) / 6f
        else -> ((r - g) / d + 4f) / 6f
    }
    return floatArrayOf(h * 360f, s, l)
}

private fun hslToColor(hDeg: Float, s: Float, l: Float): Color {
    val h = ((hDeg % 360f) + 360f) % 360f / 360f
    if (s == 0f) return Color(l, l, l)
    val q = if (l < 0.5f) l * (1f + s) else l + s - l * s
    val p = 2f * l - q
    fun hue2rgb(tIn: Float): Float {
        var t = tIn
        if (t < 0f) t += 1f
        if (t > 1f) t -= 1f
        return when {
            t < 1f / 6f -> p + (q - p) * 6f * t
            t < 1f / 2f -> q
            t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
            else -> p
        }
    }
    return Color(hue2rgb(h + 1f / 3f), hue2rgb(h), hue2rgb(h - 1f / 3f))
}

fun echoAccentSpecForArgb(accentColorArgb: Long): EchoAccentSpec {
    // Default (0L) uses clean Monochrome, matching Play-x's calm white & black aesthetic.
    if (accentColorArgb == 0L || accentColorArgb == 0xFFA1A1A6L || accentColorArgb == 0xFF3A3A3CL) {
        return EchoAccentSpec(
            light = EchoPalette.MonoLight,
            dark = EchoPalette.MonoDark,
            onLight = EchoPalette.OnMonoLight,
            onDark = EchoPalette.OnMonoDark
        )
    }
    val base = Color(accentColorArgb)
    val hsl = colorToHsl(base)
    var l = hsl[2]
    var light = base
    var guard = 0
    while (contrastRatio(light, Color.White) < 4.5f && l > 0.12f && guard++ < 40) {
        l -= 0.02f
        light = hslToColor(hsl[0], hsl[1], l)
    }
    var dl = (hsl[2] + 0.14f).coerceIn(0.55f, 0.88f)
    var dark = hslToColor(hsl[0], hsl[1], dl)
    var dGuard = 0
    while (contrastRatio(dark, EchoPalette.DarkBg) < 4.5f && dl < 0.92f && dGuard++ < 40) {
        dl = (dl + 0.02f).coerceAtMost(0.92f)
        dark = hslToColor(hsl[0], hsl[1], dl)
    }
    return EchoAccentSpec(light, dark, echoContrastOn(light), echoContrastOn(dark))
}

fun echoColorsFor(isDark: Boolean, accentColorArgb: Long = 0L): EchoColors {
    val P = EchoPalette
    val spec = echoAccentSpecForArgb(accentColorArgb)
    val isMono = accentColorArgb == 0L || accentColorArgb == 0xFFA1A1A6L || accentColorArgb == 0xFF3A3A3CL
    return if (isDark) {
        val a = spec.dark
        EchoColors(
            isDark = true,
            bg = P.DarkBg,
            bgGrouped = P.DarkBgGrouped,
            surface = P.DarkSurface,
            surfaceRaised = P.DarkSurfaceRaised,
            fill = P.DarkFill,
            fillPressed = P.DarkFillPressed,
            separator = P.DarkSeparator,
            separatorOpaque = P.DarkSeparator.compositeOver(P.DarkBg),
            textPrimary = P.DarkTextPrimary,
            textSecondary = P.DarkTextSecondary,
            textTertiary = P.DarkTextTertiary,
            accent = a,
            onAccent = spec.onDark,
            accentFill = if (isMono) Color(0x1CFFFFFF) else a.copy(alpha = 0.18f),
            love = P.DarkLove,
            danger = P.DarkDanger,
            success = P.DarkSuccess,
            scrim = P.DarkScrim
        )
    } else {
        val a = spec.light
        EchoColors(
            isDark = false,
            bg = P.LightBg,
            bgGrouped = P.LightBgGrouped,
            surface = P.LightSurface,
            surfaceRaised = P.LightSurfaceRaised,
            fill = P.LightFill,
            fillPressed = P.LightFillPressed,
            separator = P.LightSeparator,
            separatorOpaque = P.LightSeparator.compositeOver(P.LightBg),
            textPrimary = P.LightTextPrimary,
            textSecondary = P.LightTextSecondary,
            textTertiary = P.LightTextTertiary,
            accent = a,
            onAccent = spec.onLight,
            accentFill = lerp(P.LightBg, a, if (isMono) 0.08f else 0.12f),
            love = P.LightLove,
            danger = P.LightDanger,
            success = P.LightSuccess,
            scrim = P.LightScrim
        )
    }
}

val LocalEchoColors = compositionLocalOf { echoColorsFor(isDark = false, accentColorArgb = 0L) }
