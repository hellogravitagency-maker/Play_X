package com.playx.player.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.playx.player.data.RecycleBinEntry
import com.playx.player.data.RecycleBinRepository
import com.playx.player.ui.theme.GravitElevated
import com.playx.player.ui.theme.GravitSystemRed
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondaryAccessible
import com.playx.player.ui.theme.GxTokens
import com.playx.player.ui.theme.GxType

@Composable
fun RecycleBinSheet(
    entries: List<RecycleBinEntry>,
    retentionDays: Int,
    onRestoreEntry: (String) -> Unit,
    onDeleteForever: (String) -> Unit,
    onEmptyBin: () -> Unit,
    onDismiss: () -> Unit
) {
    val totalSize = RecycleBinRepository.totalSizeBytes(entries)
    val subtitleText = if (entries.isEmpty()) {
        "Deleted videos are kept for $retentionDays days before auto-clean"
    } else {
        "${entries.size} item(s) · ${formatRecycleSize(totalSize)} recoverable"
    }

    GravitModalSheet(
        onDismiss = onDismiss,
        title = "Recycle Bin",
        subtitle = subtitleText
    ) {
        RecycleBinContent(
            entries = entries,
            retentionDays = retentionDays,
            onRestoreEntry = onRestoreEntry,
            onDeleteForever = onDeleteForever,
            onEmptyBin = onEmptyBin
        )
    }
}

@Composable
fun RecycleBinContent(
    entries: List<RecycleBinEntry>,
    retentionDays: Int,
    onRestoreEntry: (String) -> Unit,
    onDeleteForever: (String) -> Unit,
    onEmptyBin: () -> Unit,
    cardFill: androidx.compose.ui.graphics.Color = GravitElevated,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .semantics { testTagsAsResourceId = true }
            .testTag("recycle_bin_sheet"),
        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
    ) {
        if (entries.isEmpty()) {
            GravitBentoCard(
                modifier = Modifier.fillMaxWidth(),
                fillColor = cardFill
            ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(GxTokens.Spacing.s16),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = null,
                            tint = GravitTextSecondaryAccessible,
                            modifier = Modifier.size(GxTokens.Size.iconStandard)
                        )
                        Text(
                            text = "Recycle Bin is empty",
                            style = GxType.Headline,
                            color = GravitTextPrimary
                        )
                        Text(
                            text = "Move videos or selected folders to Recycle Bin to safely restore them anytime.",
                            style = GxType.Footnote,
                            color = GravitTextSecondaryAccessible
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (retentionDays > 0) "Auto-clean: $retentionDays days" else "Auto-clean: Off",
                        style = GxType.Caption,
                        color = GravitTextSecondaryAccessible
                    )
                    GravitPillButton(
                        text = "Empty Bin",
                        primary = false,
                        onClick = onEmptyBin
                    )
                }

                entries.forEach { entry ->
                    GravitBentoCard(
                        modifier = Modifier.fillMaxWidth(),
                        fillColor = cardFill
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(GxTokens.Spacing.s12),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Movie,
                                contentDescription = null,
                                tint = GravitTextPrimary,
                                modifier = Modifier
                                    .size(GxTokens.Size.iconStandard)
                                    .clip(RoundedCornerShape(GxTokens.Radius.chip))
                                    .background(GravitElevated)
                                    .padding(GxTokens.Spacing.s4)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.title,
                                    style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                                    color = GravitTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val batch = entry.batchLabel?.let { " · $it" }.orEmpty()
                                Text(
                                    text = "${formatRecycleSize(entry.sizeBytes)} · ${formatDeletedAgo(entry.deletedAtMs)}$batch",
                                    style = GxType.Caption,
                                    color = GravitTextSecondaryAccessible,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (entry.originalParent.isNotBlank()) {
                                    Text(
                                        text = entry.originalParent,
                                        style = GxType.Caption,
                                        color = GravitTextSecondaryAccessible,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            IconButton(onClick = { onRestoreEntry(entry.id) }) {
                                Icon(
                                    imageVector = Icons.Outlined.RestoreFromTrash,
                                    contentDescription = "Restore",
                                    tint = GravitTextPrimary
                                )
                            }
                            IconButton(onClick = { onDeleteForever(entry.id) }) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteForever,
                                    contentDescription = "Delete permanently",
                                    tint = GravitSystemRed
                                )
                            }
                        }
                    }
                }
        }
    }
}

private fun formatRecycleSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> "%.1f GB".format(bytes / gb)
        bytes >= mb -> "%.1f MB".format(bytes / mb)
        bytes >= kb -> "%.0f KB".format(bytes / kb)
        else -> "$bytes B"
    }
}

private fun formatDeletedAgo(deletedAtMs: Long): String {
    val secs = ((System.currentTimeMillis() - deletedAtMs).coerceAtLeast(0L)) / 1000L
    return when {
        secs < 60L -> "Just now"
        secs < 3600L -> "${secs / 60L}m ago"
        secs < 86_400L -> "${secs / 3600L}h ago"
        else -> "${secs / 86_400L}d ago"
    }
}
