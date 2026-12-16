package com.playx.player.ui.theme

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * ECHO spacing scale (4 dp grid: s0..s10) + layout metrics.
 */
object EchoSpacing {
    val s0: Dp = 0.dp
    val s1: Dp = 4.dp
    val s2: Dp = 8.dp
    val s3: Dp = 12.dp
    val s4: Dp = 16.dp
    val s5: Dp = 20.dp
    val s6: Dp = 24.dp
    val s7: Dp = 32.dp
    val s8: Dp = 40.dp
    val s9: Dp = 48.dp
    val s10: Dp = 64.dp

    val screenMargin: Dp = 20.dp
    val sectionGap: Dp = 32.dp
    val sectionHeaderGap: Dp = 12.dp
    val shelfCardGap: Dp = 12.dp
    val rowMinHeight: Dp = 64.dp
    val rowMinHeightCompact: Dp = 52.dp
    val rowLeadingPadding: Dp = 20.dp
    val rowTrailingPadding: Dp = 8.dp
    val rowArtGap: Dp = 12.dp
    val hairlineInset: Dp = 80.dp
    val hairline: Dp = 0.5.dp
    val minHitArea: Dp = 48.dp

    val iconInline: Dp = 16.dp
    val iconRowTrailing: Dp = 20.dp
    val iconDefault: Dp = 24.dp
    val iconTransportSecondary: Dp = 28.dp
    val iconTransportSkip: Dp = 36.dp
    val iconPlayPause: Dp = 44.dp

    val thumbRowW: Dp = 96.dp
    val thumbRowH: Dp = 54.dp
    val iconWellSize: Dp = 44.dp
    val avatarSmall: Dp = 36.dp
    val avatarMedium: Dp = 44.dp
    val avatarLarge: Dp = 56.dp
}

/**
 * ECHO radii: r4 badges, r8 thumbs, r12 art/fields/tiles, r16 grouped containers/cards,
 * r20 feature cards, r24 dialogs, r28 sheet top corners, pill = capsule.
 */
object EchoRadius {
    val r4: Dp = 4.dp
    val r8: Dp = 8.dp
    val r12: Dp = 12.dp
    val r16: Dp = 16.dp
    val r20: Dp = 20.dp
    val r24: Dp = 24.dp
    val r28: Dp = 28.dp
    val pill: Dp = 999.dp
}

object EchoInsets {
    val navBarHeight: Dp = 44.dp
    val tabBarHeight: Dp = 54.dp
    val contentTailPadding: Dp = 20.dp
}

/**
 * Continuous-corner shape factories matching Echo's G2 superellipse aesthetic.
 */
object EchoShapes {
    fun squircle(radius: Dp): Shape = SquircleShape(radius)

    fun squircleTop(radius: Dp): Shape = SquircleShape(
        CornerSize(radius),
        CornerSize(radius),
        CornerSize(0.dp),
        CornerSize(0.dp)
    )

    fun rounded(radius: Dp): Shape = RoundedCornerShape(radius)

    val pill: Shape = RoundedCornerShape(50)
    val badge: Shape = RoundedCornerShape(EchoRadius.r4)
    val thumb: Shape = RoundedCornerShape(EchoRadius.r8)
    val art: Shape = SquircleShape(EchoRadius.r12)
    val card: Shape = SquircleShape(EchoRadius.r16)
    val feature: Shape = SquircleShape(EchoRadius.r20)
    val dialog: Shape = SquircleShape(EchoRadius.r24)
    val sheetTop: Shape = squircleTop(EchoRadius.r28)
}

/**
 * Continuous-curvature squircle (G2 superellipse) implementing [CornerBasedShape].
 */
class SquircleShape(
    topStart: CornerSize,
    topEnd: CornerSize,
    bottomEnd: CornerSize,
    bottomStart: CornerSize
) : CornerBasedShape(topStart, topEnd, bottomEnd, bottomStart) {

    constructor(radius: Dp) : this(
        CornerSize(radius),
        CornerSize(radius),
        CornerSize(radius),
        CornerSize(radius)
    )

    constructor(percent: Int = 50) : this(
        CornerSize(percent),
        CornerSize(percent),
        CornerSize(percent),
        CornerSize(percent)
    )

    override fun copy(
        topStart: CornerSize,
        topEnd: CornerSize,
        bottomEnd: CornerSize,
        bottomStart: CornerSize
    ): CornerBasedShape = SquircleShape(topStart, topEnd, bottomEnd, bottomStart)

    override fun createOutline(
        size: Size,
        topStart: Float,
        topEnd: Float,
        bottomEnd: Float,
        bottomStart: Float,
        layoutDirection: LayoutDirection
    ): Outline {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return Outline.Rectangle(Rect.Zero)

        val isLtr = layoutDirection == LayoutDirection.Ltr
        val tl = if (isLtr) topStart else topEnd
        val tr = if (isLtr) topEnd else topStart
        val br = if (isLtr) bottomEnd else bottomStart
        val bl = if (isLtr) bottomStart else bottomEnd

        if (tl <= 0f && tr <= 0f && br <= 0f && bl <= 0f) {
            return Outline.Rectangle(Rect(0f, 0f, w, h))
        }

        return Outline.Generic(createSquirclePath(w, h, tl, tr, br, bl))
    }
}

private fun createSquirclePath(
    w: Float,
    h: Float,
    tlRadius: Float,
    trRadius: Float,
    brRadius: Float,
    blRadius: Float
): Path {
    val path = Path()
    val maxRadius = minOf(w, h) / 2f
    val tl = tlRadius.coerceIn(0f, maxRadius)
    val tr = trRadius.coerceIn(0f, maxRadius)
    val br = brRadius.coerceIn(0f, maxRadius)
    val bl = blRadius.coerceIn(0f, maxRadius)

    val k = 1.528665f
    var lTl = tl * k
    var lTr = tr * k
    var lBr = br * k
    var lBl = bl * k

    val maxWTop = lTl + lTr
    if (maxWTop > w && maxWTop > 0f) {
        val s = w / maxWTop; lTl *= s; lTr *= s
    }
    val maxWBottom = lBl + lBr
    if (maxWBottom > w && maxWBottom > 0f) {
        val s = w / maxWBottom; lBl *= s; lBr *= s
    }
    val maxHLeft = lTl + lBl
    if (maxHLeft > h && maxHLeft > 0f) {
        val s = h / maxHLeft; lTl *= s; lBl *= s
    }
    val maxHRight = lTr + lBr
    if (maxHRight > h && maxHRight > 0f) {
        val s = h / maxHRight; lTr *= s; lBr *= s
    }

    val c = 0.18f
    path.moveTo(lTl, 0f)
    path.lineTo(w - lTr, 0f)
    path.cubicTo(w - lTr * c, 0f, w, lTr * c, w, lTr)
    path.lineTo(w, h - lBr)
    path.cubicTo(w, h - lBr * c, w - lBr * c, h, w - lBr, h)
    path.lineTo(lBl, h)
    path.cubicTo(lBl * c, h, 0f, h - lBl * c, 0f, h - lBl)
    path.lineTo(0f, lTl)
    path.cubicTo(0f, lTl * c, lTl * c, 0f, lTl, 0f)
    path.close()
    return path
}
