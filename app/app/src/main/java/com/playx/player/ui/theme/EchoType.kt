@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package com.playx.player.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.playx.player.R

private val interFamilyCache = HashMap<String, FontFamily>()

private fun interFont(slot: FontWeight, wght: Int, opticalSize: Float): Font = Font(
    R.font.inter_variable,
    weight = slot,
    variationSettings = FontVariation.Settings(
        FontVariation.weight(wght.coerceIn(100, 900)),
        FontVariation.Setting("opsz", opticalSize.coerceIn(14f, 32f))
    )
)

fun echoInterFamily(opticalSize: Float): FontFamily {
    val key = "std:${opticalSize.toInt()}"
    return synchronized(interFamilyCache) {
        interFamilyCache.getOrPut(key) {
            FontFamily(
                interFont(FontWeight.Normal, 400, opticalSize),
                interFont(FontWeight.Medium, 500, opticalSize),
                interFont(FontWeight.SemiBold, 600, opticalSize),
                interFont(FontWeight.Bold, 700, opticalSize)
            )
        }
    }
}

@Immutable
data class EchoType(
    val display: TextStyle,
    val largeTitle: TextStyle,
    val title1: TextStyle,
    val title2: TextStyle,
    val title3: TextStyle,
    val headline: TextStyle,
    val body: TextStyle,
    val callout: TextStyle,
    val subhead: TextStyle,
    val footnote: TextStyle,
    val caption1: TextStyle,
    val caption2: TextStyle
)

fun TextStyle.emphasized(): TextStyle {
    val w = fontWeight?.weight ?: 400
    return copy(fontWeight = FontWeight((w + 100).coerceAtMost(700)))
}

fun TextStyle.tabularFigures(): TextStyle = copy(fontFeatureSettings = "tnum")

fun TextStyle.eyebrow(): TextStyle = copy(letterSpacing = 0.5.sp)

private fun style(
    size: Float,
    weight: Int,
    tracking: Float,
    lineHeight: Float,
    tvScale: Float = 1f
): TextStyle = TextStyle(
    fontFamily = echoInterFamily(size.coerceIn(14f, 32f)),
    fontWeight = FontWeight(weight),
    fontSize = (size * tvScale).sp,
    lineHeight = (lineHeight * tvScale).sp,
    letterSpacing = tracking.sp,
    color = Color.Unspecified
)

fun buildEchoType(tvScale: Float = 1f): EchoType = EchoType(
    display = style(48f, 700, -1.00f, 52f, tvScale),
    largeTitle = style(34f, 700, -0.74f, 41f, tvScale),
    title1 = style(28f, 700, -0.59f, 34f, tvScale),
    title2 = style(22f, 600, -0.40f, 28f, tvScale),
    title3 = style(20f, 600, -0.33f, 25f, tvScale),
    headline = style(17f, 600, -0.22f, 22f, tvScale),
    body = style(17f, 400, -0.22f, 22f, tvScale),
    callout = style(16f, 400, -0.18f, 21f, tvScale),
    subhead = style(15f, 400, -0.13f, 20f, tvScale),
    footnote = style(13f, 400, -0.04f, 18f, tvScale),
    caption1 = style(12f, 500, 0.00f, 16f, tvScale),
    caption2 = style(11f, 500, 0.05f, 13f, tvScale)
)

fun EchoType.toMaterialTypography(): Typography = Typography(
    displayLarge = largeTitle,
    displayMedium = largeTitle,
    displaySmall = title1,
    headlineLarge = title2,
    headlineMedium = title3,
    headlineSmall = title2,
    titleLarge = title2,
    titleMedium = headline,
    titleSmall = subhead.copy(fontWeight = FontWeight.SemiBold),
    bodyLarge = body,
    bodyMedium = subhead,
    bodySmall = footnote,
    labelLarge = subhead.copy(fontWeight = FontWeight.SemiBold),
    labelMedium = caption1,
    labelSmall = caption1
)

val LocalEchoType = compositionLocalOf { buildEchoType() }
