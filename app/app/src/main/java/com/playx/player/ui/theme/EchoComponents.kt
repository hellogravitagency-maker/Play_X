@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.playx.player.ui.theme

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

enum class EchoButtonVariant { Primary, Secondary, Quiet, Destructive }

enum class EchoButtonSize(val height: Dp, val minHit: Dp, val horizontalPad: Dp) {
    Compact(36.dp, 48.dp, 14.dp),
    Regular(44.dp, 48.dp, 18.dp),
    Large(50.dp, 50.dp, 22.dp)
}

@Composable
fun EchoButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: EchoButtonVariant = EchoButtonVariant.Primary,
    size: EchoButtonSize = EchoButtonSize.Large,
    leadingIcon: ImageVector? = null,
    enabled: Boolean = true,
    fillWidth: Boolean = false
) {
    val colors = Echo.colors
    val type = Echo.type
    val bgColor = when (variant) {
        EchoButtonVariant.Primary -> if (enabled) colors.accent else colors.fill
        EchoButtonVariant.Secondary -> colors.fill
        EchoButtonVariant.Quiet -> Color.Transparent
        EchoButtonVariant.Destructive -> colors.danger.copy(alpha = if (colors.isDark) 0.16f else 0.11f)
    }
    val fgColor = when (variant) {
        EchoButtonVariant.Primary -> if (enabled) colors.onAccent else colors.textTertiary
        EchoButtonVariant.Secondary -> if (enabled) colors.textPrimary else colors.textTertiary
        EchoButtonVariant.Quiet -> if (enabled) colors.accent else colors.textTertiary
        EchoButtonVariant.Destructive -> if (enabled) colors.danger else colors.textTertiary
    }
    val textStyle = when (size) {
        EchoButtonSize.Compact -> type.subhead.copy(fontWeight = FontWeight.SemiBold)
        EchoButtonSize.Regular -> type.callout.copy(fontWeight = FontWeight.SemiBold)
        EchoButtonSize.Large -> type.headline
    }
    val outer = modifier
        .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
        .defaultMinSize(minWidth = size.minHit, minHeight = size.minHit)
        .echoPress(
            enabled = enabled,
            pressedScale = 0.97f,
            haptic = if (variant == EchoButtonVariant.Primary) EchoHapticType.Light else null,
            role = Role.Button,
            onClickLabel = label,
            onClick = onClick
        )

    Box(modifier = outer, contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier
                .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .height(size.height)
                .clip(EchoShapes.pill)
                .background(bgColor)
                .padding(horizontal = size.horizontalPad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = fgColor,
                    modifier = Modifier.size(if (size == EchoButtonSize.Compact) 16.dp else 18.dp)
                )
                Spacer(Modifier.width(Echo.spacing.s2))
            }
            Text(
                text = label,
                style = textStyle,
                color = fgColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun EchoActionPair(
    primaryLabel: String,
    primaryIcon: ImageVector,
    onPrimary: () -> Unit,
    secondaryLabel: String,
    secondaryIcon: ImageVector,
    onSecondary: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s3),
        verticalAlignment = Alignment.CenterVertically
    ) {
        EchoButton(
            label = primaryLabel,
            onClick = onPrimary,
            variant = EchoButtonVariant.Primary,
            size = EchoButtonSize.Large,
            leadingIcon = primaryIcon,
            fillWidth = true,
            modifier = Modifier.weight(1f)
        )
        EchoButton(
            label = secondaryLabel,
            onClick = onSecondary,
            variant = EchoButtonVariant.Secondary,
            size = EchoButtonSize.Large,
            leadingIcon = secondaryIcon,
            fillWidth = true,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
fun EchoIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    visualSize: Dp = 36.dp,
    tint: Color? = null,
    background: Color? = null,
    selected: Boolean = false,
    enabled: Boolean = true
) {
    val colors = Echo.colors
    val resolvedBg = background ?: when {
        selected -> colors.accentFill
        else -> colors.fill
    }
    val resolvedTint = tint ?: when {
        !enabled -> colors.textTertiary
        selected -> colors.accent
        else -> colors.textPrimary
    }

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = Echo.spacing.minHitArea, minHeight = Echo.spacing.minHitArea)
            .echoPress(
                enabled = enabled,
                pressedScale = 0.94f,
                haptic = EchoHapticType.Selection,
                role = Role.Button,
                onClickLabel = contentDescription,
                onClick = onClick
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(visualSize)
                .clip(CircleShape)
                .background(resolvedBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = resolvedTint,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
fun EchoChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null
) {
    val colors = Echo.colors
    val type = Echo.type
    val bg by animateColorAsState(
        targetValue = if (selected) colors.accent else colors.fill,
        animationSpec = tween(EchoMotion.Fade),
        label = "echo_chip_bg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) colors.onAccent else colors.textPrimary,
        animationSpec = tween(EchoMotion.Fade),
        label = "echo_chip_fg"
    )

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = Echo.spacing.minHitArea, minHeight = Echo.spacing.minHitArea)
            .echoPress(
                pressedScale = 0.96f,
                haptic = EchoHapticType.Selection,
                role = Role.Button,
                onClickLabel = label,
                onClick = onClick
            )
            .semantics {
                this.selected = selected
                this.contentDescription = label
            },
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .height(34.dp)
                .clip(EchoShapes.pill)
                .background(bg)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(15.dp)
                )
            }
            Text(
                text = label,
                style = type.subhead.copy(fontWeight = FontWeight.Medium),
                color = fg,
                maxLines = 1
            )
        }
    }
}

@Composable
fun <T> EchoSegmented(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    if (options.isEmpty()) return
    val colors = Echo.colors
    val type = Echo.type
    val selectedIndex = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(EchoShapes.pill)
            .background(colors.fill)
            .padding(3.dp)
    ) {
        val segmentWidth = maxWidth / options.size
        val thumbOffset by animateDpAsState(
            targetValue = segmentWidth * selectedIndex,
            animationSpec = tween(EchoMotion.Crossfade, easing = EchoMotion.PressEase),
            label = "echo_segment_thumb"
        )
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .width(segmentWidth)
                .height(32.dp)
                .clip(EchoShapes.pill)
                .background(colors.surfaceRaised)
                .border(0.5.dp, colors.separator.copy(alpha = 0.35f), EchoShapes.pill)
        )
        Row(modifier = Modifier.fillMaxSize()) {
            options.forEach { (value, title) ->
                val isSelected = value == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clip(EchoShapes.pill)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Tab,
                            onClick = { onSelect(value) }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = title,
                        style = type.subhead.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = if (isSelected) colors.textPrimary else colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun EchoSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier,
    onSearch: (() -> Unit)? = null
) {
    val colors = Echo.colors
    val type = Echo.type
    var focused by remember { mutableStateOf(false) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(EchoShapes.squircle(Echo.radius.r12))
            .background(colors.fill)
            .border(
                width = if (focused) 1.dp else 0.dp,
                color = if (focused) colors.accent.copy(alpha = 0.55f) else Color.Transparent,
                shape = EchoShapes.squircle(Echo.radius.r12)
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = if (focused) colors.accent else colors.textSecondary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(8.dp))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(
                    text = placeholder,
                    style = type.subhead,
                    color = colors.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = type.subhead.copy(color = colors.textPrimary),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch?.invoke() }),
                modifier = fieldModifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused }
            )
        }
        AnimatedVisibility(
            visible = query.isNotEmpty(),
            enter = fadeIn(tween(EchoMotion.Fade)),
            exit = fadeOut(tween(EchoMotion.Fade))
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(colors.textTertiary.copy(alpha = 0.22f))
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "Clear search",
                        onClick = { onQueryChange("") }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Clear",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
fun EchoDivider(
    modifier: Modifier = Modifier,
    leadingInset: Dp = Echo.spacing.screenMargin
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = leadingInset)
            .height(Echo.spacing.hairline)
            .background(Echo.colors.separator)
    )
}

@Composable
fun EchoShelfHeader(
    title: String,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    subtitle: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val colors = Echo.colors
    val type = Echo.type
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Echo.spacing.screenMargin),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            if (!eyebrow.isNullOrBlank()) {
                Text(
                    text = eyebrow.uppercase(),
                    style = type.caption2.eyebrow(),
                    color = colors.textSecondary
                )
                Spacer(Modifier.height(2.dp))
            }
            Text(
                text = title,
                style = type.title2,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() }
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = type.footnote,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            EchoButton(
                label = actionLabel,
                onClick = onAction,
                variant = EchoButtonVariant.Quiet,
                size = EchoButtonSize.Compact
            )
        }
    }
}

/**
 * Clean borderless Echo list row for open-canvas content screens with 0.5 dp inset hairline.
 */
@Composable
fun EchoRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    meta: String? = null,
    selected: Boolean = false,
    showDivider: Boolean = true,
    dividerInset: Dp = Echo.spacing.hairlineInset,
    onLongClick: (() -> Unit)? = null,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    val colors = Echo.colors
    val type = Echo.type
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (selected) Modifier.background(colors.accentFill) else Modifier
            )
            .echoRowPress(
                haptic = EchoHapticType.Light,
                role = Role.Button,
                onClickLabel = title,
                onLongClick = onLongClick,
                onClick = onClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Echo.spacing.rowMinHeight)
                .padding(
                    start = Echo.spacing.rowLeadingPadding,
                    end = Echo.spacing.screenMargin,
                    top = 10.dp,
                    bottom = 10.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leading != null) {
                leading()
                Spacer(Modifier.width(Echo.spacing.rowArtGap))
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = title,
                    style = type.callout.copy(fontWeight = FontWeight.Medium),
                    color = if (selected) colors.accent else colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = type.footnote,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!meta.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = meta,
                        style = type.caption1.tabularFigures(),
                        color = colors.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(Echo.spacing.s2))
                trailing()
            }
        }
        if (showDivider) {
            EchoDivider(leadingInset = dividerInset)
        }
    }
}

/**
 * Inset-grouped container used strictly on Settings, Preferences, Tools, and Sheets.
 */
@Composable
fun EchoGroupSection(
    modifier: Modifier = Modifier,
    title: String? = null,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = Echo.colors
    val type = Echo.type
    Column(modifier = modifier.fillMaxWidth()) {
        if (!title.isNullOrBlank()) {
            Text(
                text = title.uppercase(),
                style = type.caption1.eyebrow(),
                color = colors.textSecondary,
                modifier = Modifier
                    .padding(horizontal = Echo.spacing.screenMargin + 4.dp)
                    .padding(bottom = 8.dp)
                    .semantics { heading() }
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Echo.spacing.screenMargin)
                .clip(EchoShapes.card)
                .background(colors.surface)
                .border(0.5.dp, colors.separator.copy(alpha = 0.45f), EchoShapes.card)
        ) {
            content()
        }
        if (!footer.isNullOrBlank()) {
            Text(
                text = footer,
                style = type.footnote,
                color = colors.textSecondary,
                modifier = Modifier
                    .padding(horizontal = Echo.spacing.screenMargin + 4.dp)
                    .padding(top = 8.dp)
            )
        }
    }
}

@Composable
fun EchoGroupRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    value: String? = null,
    leadingIcon: ImageVector? = null,
    leadingTint: Color? = null,
    leadingBg: Color? = null,
    destructive: Boolean = false,
    showChevron: Boolean = false,
    showDivider: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    val colors = Echo.colors
    val type = Echo.type
    val rowModifier = modifier
        .fillMaxWidth()
        .then(
            if (onClick != null) {
                Modifier.echoRowPress(
                    haptic = EchoHapticType.Selection,
                    role = Role.Button,
                    onClickLabel = title,
                    onClick = onClick
                )
            } else {
                Modifier
            }
        )

    Column(modifier = rowModifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Echo.spacing.rowMinHeightCompact)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingIcon != null) {
                val tileBg = leadingBg ?: if (destructive) colors.danger.copy(alpha = 0.14f) else colors.fill
                val tileFg = leadingTint ?: if (destructive) colors.danger else colors.textPrimary
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(EchoShapes.squircle(8.dp))
                        .background(tileBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = tileFg,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = type.callout.copy(fontWeight = FontWeight.Medium),
                    color = if (destructive) colors.danger else colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = type.footnote,
                        color = colors.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (!value.isNullOrBlank()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = value,
                    style = type.subhead,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (trailing != null) {
                Spacer(Modifier.width(8.dp))
                trailing()
            } else if (showChevron) {
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = colors.textTertiary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        if (showDivider) {
            EchoDivider(leadingInset = if (leadingIcon != null) 60.dp else 16.dp)
        }
    }
}

@Composable
fun EchoSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    title: String? = null,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = Echo.colors
    val type = Echo.type
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        shape = EchoShapes.sheetTop,
        containerColor = colors.surface,
        contentColor = colors.textPrimary,
        scrimColor = colors.scrim,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 6.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(EchoShapes.pill)
                    .background(colors.textTertiary.copy(alpha = 0.4f))
            )
        }
    ) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp)
        ) {
            if (!title.isNullOrBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Echo.spacing.screenMargin)
                        .padding(top = 6.dp, bottom = 14.dp)
                ) {
                    Text(
                        text = title,
                        style = type.title2,
                        color = colors.textPrimary
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = subtitle,
                            style = type.footnote,
                            color = colors.textSecondary
                        )
                    }
                }
            }
            content()
        }
    }
}

@Composable
fun EchoAlert(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissLabel: String? = "Cancel",
    destructive: Boolean = false
) {
    val colors = Echo.colors
    val type = Echo.type
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .widthIn(max = 400.dp),
            shape = EchoShapes.dialog,
            color = colors.surface,
            border = BorderStroke(0.5.dp, colors.separator)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    text = title,
                    style = type.title3,
                    color = colors.textPrimary
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = body,
                    style = type.subhead,
                    color = colors.textSecondary
                )
                Spacer(Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (!dismissLabel.isNullOrBlank()) {
                        EchoButton(
                            label = dismissLabel,
                            onClick = onDismiss,
                            variant = EchoButtonVariant.Secondary,
                            size = EchoButtonSize.Regular,
                            fillWidth = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    EchoButton(
                        label = confirmLabel,
                        onClick = onConfirm,
                        variant = if (destructive) EchoButtonVariant.Destructive else EchoButtonVariant.Primary,
                        size = EchoButtonSize.Regular,
                        fillWidth = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
fun EchoEmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val colors = Echo.colors
    val type = Echo.type
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(EchoShapes.card)
                .background(colors.fill),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(26.dp)
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = title,
            style = type.title3,
            color = colors.textPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = type.subhead,
            color = colors.textSecondary,
            textAlign = TextAlign.Center
        )
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            Spacer(Modifier.height(18.dp))
            EchoButton(
                label = actionLabel,
                onClick = onAction,
                variant = EchoButtonVariant.Primary,
                size = EchoButtonSize.Regular
            )
        }
    }
}

@Composable
fun EchoAvatar(
    initials: String,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = Echo.spacing.avatarSmall,
    contentDescription: String = "Profile and settings"
) {
    val ink = if (accentColor.luminance() > 0.52f) Color(0xFF14102B) else Color.White
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = Echo.spacing.minHitArea, minHeight = Echo.spacing.minHitArea)
            .echoPress(
                pressedScale = 0.94f,
                haptic = EchoHapticType.Selection,
                role = Role.Button,
                onClickLabel = contentDescription,
                onClick = onClick
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(accentColor, accentColor.copy(alpha = 0.82f))
                    )
                )
                .border(0.5.dp, Color.White.copy(alpha = 0.25f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initials.take(2).uppercase(),
                style = Echo.type.footnote.copy(fontWeight = FontWeight.SemiBold),
                color = ink,
                maxLines = 1
            )
        }
    }
}

@Composable
fun EchoNavBar(
    title: String,
    scrolled: Boolean,
    modifier: Modifier = Modifier,
    navigationIcon: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null
) {
    val colors = Echo.colors
    val type = Echo.type
    val titleAlpha by animateFloatAsState(
        targetValue = if (scrolled) 1f else 0f,
        animationSpec = tween(EchoMotion.Fade),
        label = "echo_navbar_title"
    )
    val barModifier = if (scrolled) {
        modifier
            .fillMaxWidth()
            .echoMaterial(
                kind = EchoMaterialKind.Bar,
                shape = EchoShapes.rounded(0.dp),
                edge = EchoMaterialEdge.Bottom
            )
    } else {
        modifier
            .fillMaxWidth()
            .background(Color.Transparent)
    }

    Column(modifier = barModifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .height(52.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (navigationIcon != null) {
                navigationIcon()
            }
            Text(
                text = title,
                style = type.headline,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp)
                    .alpha(titleAlpha)
            )
            if (trailing != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    content = trailing
                )
            }
        }
    }
}

data class EchoTabItem<T>(
    val route: T,
    val label: String,
    val icon: ImageVector,
    val tag: String? = null
)

@Composable
fun <T> EchoTabBar(
    items: List<EchoTabItem<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = Echo.colors
    val type = Echo.type
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .echoChromeShadow(EchoShapes.pill, elevation = 16.dp)
            .echoMaterial(
                kind = EchoMaterialKind.Chrome,
                shape = EchoShapes.pill,
                edge = EchoMaterialEdge.Full
            )
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEach { item ->
            val isSelected = item.route == selected
            val tint by animateColorAsState(
                targetValue = if (isSelected) colors.accent else colors.textSecondary,
                animationSpec = tween(EchoMotion.Fade),
                label = "echo_tab_tint"
            )
            val pillBg by animateColorAsState(
                targetValue = if (isSelected) colors.accentFill else Color.Transparent,
                animationSpec = tween(EchoMotion.Fade),
                label = "echo_tab_bg"
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = Echo.spacing.minHitArea)
                    .clip(EchoShapes.pill)
                    .background(pillBg)
                    .echoPress(
                        pressedScale = 0.95f,
                        haptic = EchoHapticType.Selection,
                        role = Role.Tab,
                        onClickLabel = item.label,
                        onClick = { onSelect(item.route) }
                    )
                    .semantics {
                        this.selected = isSelected
                        this.contentDescription = item.label
                    }
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = item.label,
                    style = type.caption2.copy(
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = tint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
