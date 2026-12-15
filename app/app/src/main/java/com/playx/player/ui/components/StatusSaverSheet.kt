package com.playx.player.ui.components

import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.playx.player.data.HiddenAndStatusSnapshot
import com.playx.player.data.HiddenMediaItem
import com.playx.player.data.StatusMediaItem
import com.playx.player.ui.theme.GravitElevated
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondaryAccessible
import com.playx.player.ui.theme.GxTokens
import com.playx.player.ui.theme.GxType
import com.playx.player.ui.theme.LocalGravitColors

@Composable
fun StatusSaverSheet(
    snapshot: HiddenAndStatusSnapshot,
    scanning: Boolean,
    onRefresh: () -> Unit,
    onGrantStatusFolder: () -> Unit,
    onSaveStatus: (StatusMediaItem) -> Unit,
    onSaveAllStatuses: () -> Unit,
    onPlayStatusVideo: (StatusMediaItem) -> Unit,
    onPlayHiddenVideo: (HiddenMediaItem) -> Unit,
    onUnhideHiddenFolder: (HiddenMediaItem) -> Unit,
    onDismiss: () -> Unit
) {
    GravitModalSheet(
        onDismiss = onDismiss,
        title = "Hidden Media & Status Saver",
        subtitle = "Save WhatsApp statuses and uncover .nomedia / hidden videos"
    ) {
        StatusSaverPageContent(
            snapshot = snapshot,
            scanning = scanning,
            onRefresh = onRefresh,
            onGrantStatusFolder = onGrantStatusFolder,
            onSaveStatus = onSaveStatus,
            onSaveAllStatuses = onSaveAllStatuses,
            onPlayStatusVideo = onPlayStatusVideo,
            onPlayHiddenVideo = onPlayHiddenVideo,
            onUnhideHiddenFolder = onUnhideHiddenFolder,
            cardFill = GravitElevated,
            modifier = Modifier
                .semantics { testTagsAsResourceId = true }
                .testTag("status_saver_sheet")
        )
    }
}

@Composable
fun StatusSaverPageContent(
    snapshot: HiddenAndStatusSnapshot,
    scanning: Boolean,
    onRefresh: () -> Unit,
    onGrantStatusFolder: () -> Unit,
    onSaveStatus: (StatusMediaItem) -> Unit,
    onSaveAllStatuses: () -> Unit,
    onPlayStatusVideo: (StatusMediaItem) -> Unit,
    onPlayHiddenVideo: (HiddenMediaItem) -> Unit,
    onUnhideHiddenFolder: (HiddenMediaItem) -> Unit,
    cardFill: Color = LocalGravitColors.current.surface,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
        ) {
            GravitPillButton(
                text = if (scanning) "Scanning…" else "Refresh",
                icon = Icons.Outlined.Refresh,
                primary = false,
                onClick = onRefresh
            )
            GravitPillButton(
                text = "Grant Status Folder",
                icon = Icons.Outlined.FolderOpen,
                primary = snapshot.needsStatusSafGrant,
                onClick = onGrantStatusFolder
            )
            if (snapshot.statuses.any { !it.alreadySaved }) {
                GravitPillButton(
                    text = "Save All (${snapshot.statuses.count { !it.alreadySaved }})",
                    icon = Icons.Outlined.Download,
                    primary = true,
                    onClick = onSaveAllStatuses
                )
            }
        }

        Text(
            text = "Status Saver (${snapshot.statuses.size})",
            style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
            color = GravitTextPrimary
        )
        if (snapshot.statuses.isEmpty()) {
            GravitBentoCard(fillColor = cardFill) {
                Column(
                    modifier = Modifier.padding(GxTokens.Spacing.s14),
                    verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                ) {
                    Text(
                        text = "No statuses found yet",
                        style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                        color = GravitTextPrimary
                    )
                    Text(
                        text = "Tap 'Grant Status Folder' and select WhatsApp/Media/.Statuses (or Android/media/com.whatsapp/WhatsApp/Media/.Statuses) to view and save statuses.",
                        style = GxType.Caption,
                        color = GravitTextSecondaryAccessible
                    )
                }
            }
        } else {
            snapshot.statuses.take(60).forEach { status ->
                GravitBentoCard(fillColor = cardFill) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(GxTokens.Spacing.s12),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
                    ) {
                        Icon(
                            imageVector = if (status.isVideo) Icons.Outlined.Movie else Icons.Outlined.Image,
                            contentDescription = null,
                            tint = GravitTextPrimary,
                            modifier = Modifier.size(GxTokens.Size.iconMedium)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = status.name,
                                style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                                color = GravitTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${status.sourceLabel} · ${if (status.isVideo) "Video" else "Image"}",
                                style = GxType.Caption,
                                color = GravitTextSecondaryAccessible
                            )
                        }
                        if (status.isVideo) {
                            GravitPillButton(
                                text = "Play",
                                icon = Icons.Outlined.PlayArrow,
                                primary = false,
                                onClick = { onPlayStatusVideo(status) }
                            )
                        }
                        GravitPillButton(
                            text = if (status.alreadySaved) "Saved" else "Save",
                            primary = !status.alreadySaved,
                            onClick = { if (!status.alreadySaved) onSaveStatus(status) }
                        )
                    }
                }
            }
        }

        Text(
            text = "Hidden Media (${snapshot.hiddenVideos.size})",
            style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
            color = GravitTextPrimary
        )
        if (snapshot.hiddenVideos.isEmpty()) {
            GravitBentoCard(fillColor = cardFill) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(GxTokens.Spacing.s14),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Visibility,
                        contentDescription = null,
                        tint = GravitTextSecondaryAccessible
                    )
                    Text(
                        text = "No .nomedia or dot-folder videos found on accessible storage.",
                        style = GxType.Caption,
                        color = GravitTextSecondaryAccessible
                    )
                }
            }
        } else {
            snapshot.hiddenVideos.take(60).forEach { hidden ->
                GravitBentoCard(fillColor = cardFill) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(GxTokens.Spacing.s12),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Visibility,
                            contentDescription = null,
                            tint = GravitTextPrimary,
                            modifier = Modifier.size(GxTokens.Size.iconMedium)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = hidden.name,
                                style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                                color = GravitTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${hidden.reason} · ${hidden.folderPath}",
                                style = GxType.Caption,
                                color = GravitTextSecondaryAccessible,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        GravitPillButton(
                            text = "Unhide",
                            primary = false,
                            onClick = { onUnhideHiddenFolder(hidden) }
                        )
                        GravitPillButton(
                            text = "Play",
                            primary = true,
                            onClick = { onPlayHiddenVideo(hidden) }
                        )
                    }
                }
            }
        }
    }
}
