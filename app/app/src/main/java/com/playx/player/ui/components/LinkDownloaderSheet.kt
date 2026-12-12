package com.playx.player.ui.components

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.playx.player.download.DetectedPlaylistEntry
import com.playx.player.download.DownloadQuality
import com.playx.player.download.LinkDownloadJob
import com.playx.player.download.LinkDownloadStatus
import com.playx.player.download.PlaylistLinkDetector
import com.playx.player.download.UrlInspectionResult
import com.playx.player.ui.theme.GravitElevated
import com.playx.player.ui.theme.GravitPillFill
import com.playx.player.ui.theme.GravitPillText
import com.playx.player.ui.theme.GravitSystemRed
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondaryAccessible
import com.playx.player.ui.theme.GxTokens
import com.playx.player.ui.theme.GxType

@Composable
fun LinkDownloaderSheet(
    initialUrl: String = "",
    inspecting: Boolean,
    inspectionResult: UrlInspectionResult?,
    inspectionError: String?,
    jobs: List<LinkDownloadJob>,
    onInspectUrl: (String) -> Unit,
    onDismissInspection: () -> Unit,
    onDownloadUrl: (url: String, title: String, quality: DownloadQuality) -> Unit,
    onStreamUrl: (url: String, title: String) -> Unit,
    onPlayDownloadedUri: (Uri, String) -> Unit,
    onCancelJob: (String) -> Unit,
    onRemoveJob: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var urlInput by remember(initialUrl) { mutableStateOf(initialUrl) }
    var selectedQuality by remember { mutableStateOf(DownloadQuality.BEST) }

    var editableEntries by remember(inspectionResult) {
        mutableStateOf(inspectionResult?.entries ?: emptyList())
    }

    GravitModalSheet(
        onDismiss = onDismiss,
        title = "Link & Playlist Downloader",
        subtitle = "Instagram, Pinterest, YouTube, TikTok, X, playlists (.m3u/.m3u8/.mpd), or any link"
    ) {
        Column(
            modifier = Modifier
                .semantics { testTagsAsResourceId = true }
                .testTag("link_downloader_sheet"),
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
        ) {
            GravitBentoCard(fillColor = GravitElevated) {
                Column(
                    modifier = Modifier.padding(GxTokens.Spacing.s14),
                    verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
                ) {
                    GravitTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        placeholder = "https://www.instagram.com/reel/... or pinterest.com/pin/...",
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("link_downloader_url_field")
                    )

                    if (PlaylistLinkDetector.looksLikeHttpUrl(urlInput)) {
                        val kind = PlaylistLinkDetector.classifyUrl(urlInput)
                        val isPl = PlaylistLinkDetector.isProbablePlaylistUrl(urlInput)
                        Text(
                            text = buildString {
                                append("Detected: ${kind.label}")
                                if (isPl) append(" · Playlist link detected")
                            },
                            style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                            color = GravitTextPrimary
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                    ) {
                        DownloadQuality.entries.forEach { q ->
                            val active = selectedQuality == q
                            Text(
                                text = q.label,
                                style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                                color = if (active) GravitPillText else GravitTextPrimary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(GxTokens.Radius.chip))
                                    .background(if (active) GravitPillFill else GravitElevated)
                                    .clickable { selectedQuality = q }
                                    .padding(horizontal = GxTokens.Spacing.s10, vertical = GxTokens.Spacing.s6)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                    ) {
                        GravitPillButton(
                            text = "Paste",
                            icon = Icons.Outlined.ContentPaste,
                            primary = false,
                            onClick = {
                                val clip = clipboard.getText()?.text.orEmpty()
                                val extracted = PlaylistLinkDetector.extractFirstHttpUrl(clip) ?: clip.trim()
                                if (extracted.isNotBlank()) urlInput = extracted
                            }
                        )
                        val valid = PlaylistLinkDetector.looksLikeHttpUrl(urlInput)
                        GravitPillButton(
                            text = if (inspecting) "Detecting…" else "Detect Playlist",
                            icon = Icons.Outlined.Search,
                            primary = false,
                            onClick = { if (valid && !inspecting) onInspectUrl(urlInput.trim()) }
                        )
                        GravitPillButton(
                            text = "Download",
                            icon = Icons.Outlined.Download,
                            primary = true,
                            onClick = {
                                if (valid) onDownloadUrl(urlInput.trim(), "", selectedQuality)
                            }
                        )
                        GravitPillButton(
                            text = "Stream",
                            icon = Icons.Outlined.PlayArrow,
                            primary = false,
                            onClick = {
                                if (valid) {
                                    val clean = urlInput.trim()
                                    val title = clean.substringAfterLast('/').substringBefore('?').ifBlank { "Stream" }
                                    onStreamUrl(clean, title)
                                }
                            }
                        )
                    }

                    if (!inspectionError.isNullOrBlank()) {
                        Text(
                            text = inspectionError,
                            style = GxType.Caption,
                            color = GravitSystemRed
                        )
                    }
                }
            }

            if (inspectionResult != null) {
                GravitBentoCard(fillColor = GravitElevated) {
                    Column(
                        modifier = Modifier.padding(GxTokens.Spacing.s14),
                        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (inspectionResult.isPlaylist) {
                                        "Playlist Detected (${editableEntries.size}) · ${inspectionResult.platform.label}"
                                    } else {
                                        "Detected Media · ${inspectionResult.platform.label}"
                                    },
                                    style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                                    color = GravitTextPrimary
                                )
                                Text(
                                    text = inspectionResult.title,
                                    style = GxType.Caption,
                                    color = GravitTextSecondaryAccessible,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                inspectionResult.note?.let { note ->
                                    Text(
                                        text = note,
                                        style = GxType.Caption,
                                        color = GravitTextSecondaryAccessible
                                    )
                                }
                            }
                            IconButton(onClick = onDismissInspection) {
                                Icon(Icons.Outlined.Close, contentDescription = "Dismiss", tint = GravitTextSecondaryAccessible)
                            }
                        }

                        if (editableEntries.isNotEmpty()) {
                            val selectedCount = editableEntries.count { it.selected }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                            ) {
                                GravitPillButton(
                                    text = "All",
                                    primary = false,
                                    onClick = { editableEntries = editableEntries.map { it.copy(selected = true) } }
                                )
                                GravitPillButton(
                                    text = "None",
                                    primary = false,
                                    onClick = { editableEntries = editableEntries.map { it.copy(selected = false) } }
                                )
                                if (selectedCount > 0) {
                                    GravitPillButton(
                                        text = "Download ($selectedCount)",
                                        primary = true,
                                        onClick = {
                                            editableEntries.filter { it.selected }.forEach { entry ->
                                                onDownloadUrl(entry.url, entry.title, selectedQuality)
                                            }
                                        }
                                    )
                                    editableEntries.firstOrNull { it.selected }?.let { first ->
                                        GravitPillButton(
                                            text = "Play First",
                                            primary = false,
                                            onClick = { onStreamUrl(first.url, first.title) }
                                        )
                                    }
                                }
                            }

                            editableEntries.take(30).forEachIndexed { idx, entry ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            editableEntries = editableEntries.mapIndexed { i, e ->
                                                if (i == idx) e.copy(selected = !e.selected) else e
                                            }
                                        },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = entry.selected,
                                        onCheckedChange = { chk ->
                                            editableEntries = editableEntries.mapIndexed { i, e ->
                                                if (i == idx) e.copy(selected = chk) else e
                                            }
                                        }
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${idx + 1}. ${entry.title}",
                                            style = GxType.Footnote,
                                            color = GravitTextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val meta = listOfNotNull(
                                            entry.qualityLabel,
                                            entry.durationSec?.let { "${it.toInt()}s" }
                                        ).joinToString(" · ")
                                        if (meta.isNotEmpty()) {
                                            Text(
                                                text = meta,
                                                style = GxType.Caption,
                                                color = GravitTextSecondaryAccessible
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (jobs.isNotEmpty()) {
                Text(
                    text = "Download Queue (${jobs.size})",
                    style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                    color = GravitTextPrimary
                )
                jobs.forEach { job ->
                    GravitBentoCard(fillColor = GravitElevated) {
                        Column(
                            modifier = Modifier.padding(GxTokens.Spacing.s12),
                            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = job.title,
                                        style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                                        color = GravitTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${job.platform.label} · ${job.quality.label} · ${job.statusText}",
                                        style = GxType.Caption,
                                        color = if (job.status == LinkDownloadStatus.FAILED) GravitSystemRed else GravitTextSecondaryAccessible,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                when (job.status) {
                                    LinkDownloadStatus.COMPLETED -> {
                                        job.savedUri?.let { uri ->
                                            GravitPillButton(
                                                text = "Play",
                                                primary = true,
                                                onClick = { onPlayDownloadedUri(uri, job.title) }
                                            )
                                        }
                                    }
                                    LinkDownloadStatus.QUEUED, LinkDownloadStatus.RESOLVING, LinkDownloadStatus.DOWNLOADING -> {
                                        GravitPillButton(
                                            text = "Cancel",
                                            primary = false,
                                            onClick = { onCancelJob(job.id) }
                                        )
                                    }
                                    LinkDownloadStatus.FAILED, LinkDownloadStatus.CANCELLED -> {
                                        GravitPillButton(
                                            text = "Remove",
                                            primary = false,
                                            onClick = { onRemoveJob(job.id) }
                                        )
                                    }
                                }
                            }
                            if (job.status == LinkDownloadStatus.DOWNLOADING || job.status == LinkDownloadStatus.RESOLVING) {
                                LinearProgressIndicator(
                                    progress = { job.progress.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            } else {
                Spacer(Modifier.height(GxTokens.Spacing.s4))
            }
        }
    }
}
