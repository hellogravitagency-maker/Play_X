package com.playx.player.ui.components

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.playx.player.ui.theme.GravitBorder
import com.playx.player.ui.theme.GravitGlassOpaque
import com.playx.player.ui.theme.GravitMonoStyle
import com.playx.player.ui.theme.GravitPillFill
import com.playx.player.ui.theme.GravitPillText
import com.playx.player.ui.theme.GravitScrim
import com.playx.player.ui.theme.GravitTextMuted
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondary
import com.playx.player.ui.theme.GravitTitanium
import com.playx.player.ui.theme.GravitTrackNeutral
import com.playx.player.update.AppUpdateManager
import com.playx.player.update.UpdateInfo
import com.playx.player.update.UpdateNotificationManager
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * OTA update sheet in GRAVIT Monochrome style: release notes, verified download progress,
 * mandatory enforcement, and browser fallback on failure.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppUpdateDialog(
    update: UpdateInfo,
    isCurrentRelease: Boolean = false,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isDownloading by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var downloadError by remember { mutableStateOf<String?>(null) }
    // Bumped when a dismissal is refused (mandatory or downloading) so the sheet re-opens.
    var refused by remember { mutableIntStateOf(0) }

    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(180),
        label = "ota_progress"
    )

    val sizeLabel = remember(update.apkSize) {
        if (update.apkSize > 0L) String.format(Locale.US, "%.1f MB", update.apkSize / (1024.0 * 1024.0)) else null
    }
    val installedVersion = remember(context) { AppUpdateManager.getInstalledVersionName(context) }
    val dateLabel = remember(update.publishedAt) {
        update.publishedAt.trim().take(10).takeIf { it.length == 10 }
    }

    fun startUpdateDownload() {
        if (isDownloading) return
        if (!AppUpdateManager.canRequestPackageInstalls(context)) {
            Toast.makeText(context, "Allow GX Player to install app updates", Toast.LENGTH_LONG).show()
            AppUpdateManager.openInstallPermissionSettings(context)
            return
        }
        downloadError = null
        isDownloading = true
        progress = 0.04f
        scope.launch {
            val apkFile = AppUpdateManager.downloadApk(
                context = context,
                downloadUrl = update.downloadUrl,
                expectedSha256 = update.sha256
            ) { p -> progress = p }
            if (apkFile != null && apkFile.exists() && apkFile.length() > 1_000_000L) {
                UpdateNotificationManager.dismiss(context)
                isDownloading = false
                onDismiss()
                AppUpdateManager.installApk(context, apkFile)
            } else {
                isDownloading = false
                downloadError = "Couldn't finish download. Check connection or download directly."
            }
        }
    }

    val dismissBlocked = !isCurrentRelease && (isDownloading || update.isMandatory)

    BackHandler(enabled = dismissBlocked) {
        refused++
    }

    key(refused) {
        val sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { target ->
                if (target == SheetValue.Hidden && dismissBlocked) false else true
            }
        )

        ModalBottomSheet(
            onDismissRequest = {
                if (!dismissBlocked) onDismiss() else refused++
            },
            sheetState = sheetState,
            containerColor = GravitGlassOpaque,
            contentColor = GravitTextPrimary,
            scrimColor = GravitScrim,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            contentWindowInsets = { WindowInsets.safeDrawing },
            dragHandle = { AppleSheetDragHandle() }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    GravitIconTile(
                        icon = Icons.Outlined.SystemUpdate,
                        tint = GravitTextPrimary,
                        tileSize = 40.dp,
                        cornerRadius = 10.dp,
                        iconSize = 20.dp
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                isCurrentRelease -> "GX PLAYER · CURRENT UPDATE"
                                update.isMandatory -> "GX PLAYER · MANDATORY UPDATE"
                                else -> "GX PLAYER · UPDATE AVAILABLE"
                            },
                            style = GravitMonoStyle,
                            fontSize = 10.5.sp,
                            color = GravitTextMuted
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = update.releaseTitle.ifBlank { "Update Available" },
                            style = MaterialTheme.typography.headlineSmall,
                            color = GravitTextPrimary
                        )
                    }
                }

                val versionSummary = if (isCurrentRelease) {
                    listOfNotNull("Version ${update.versionName}", sizeLabel, dateLabel).joinToString(" · ")
                } else {
                    listOfNotNull("v$installedVersion → v${update.versionName}", sizeLabel, dateLabel).joinToString(" · ")
                }
                Text(
                    text = versionSummary,
                    style = GravitMonoStyle,
                    fontSize = 12.5.sp,
                    color = GravitTextSecondary
                )

                GravitBentoCard {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "What's new",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = GravitTextPrimary
                        )
                        Text(
                            text = update.releaseNotes.ifBlank { "Bug fixes and performance improvements." },
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = GravitTextSecondary
                        )
                    }
                }

                if (isDownloading) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { animatedProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(CircleShape),
                            color = GravitPillFill,
                            trackColor = GravitTrackNeutral
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (animatedProgress >= 0.99f) "Preparing installer…" else "Downloading update…",
                                fontSize = 12.sp,
                                color = GravitTextSecondary
                            )
                            Text(
                                text = "${(animatedProgress * 100).toInt()}%",
                                style = GravitMonoStyle,
                                fontSize = 12.sp,
                                color = GravitTextSecondary
                            )
                        }
                    }
                }

                if (downloadError != null && !isDownloading) {
                    Text(
                        text = downloadError.orEmpty(),
                        fontSize = 12.5.sp,
                        color = GravitTextPrimary
                    )
                }

                if (isCurrentRelease) {
                    GravitPillButton(
                        text = "Open Release Page",
                        icon = Icons.Outlined.OpenInBrowser,
                        primary = false,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { AppUpdateManager.openBrowserDownload(context, update.downloadUrl) }
                    )
                    GravitPillButton(
                        text = "Done",
                        primary = true,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onDismiss
                    )
                } else {
                    // Primary Action: Update / Downloading / Retry Update
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(CircleShape)
                            .background(GravitPillFill)
                            .alpha(if (isDownloading) 0.6f else 1f)
                            .clickable(enabled = !isDownloading) { startUpdateDownload() }
                            .padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SystemUpdate,
                            contentDescription = null,
                            tint = GravitPillText,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = when {
                                isDownloading -> "Downloading…"
                                downloadError != null -> "Retry Update"
                                else -> "Update"
                            },
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = GravitPillText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (!isDownloading && downloadError != null) {
                        GravitPillButton(
                            text = "Download in Browser",
                            icon = Icons.Outlined.OpenInBrowser,
                            primary = false,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { AppUpdateManager.openBrowserDownload(context, update.downloadUrl) }
                        )
                    } else if (!isDownloading && !update.isMandatory) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                                .clip(CircleShape)
                                .background(GravitTitanium)
                                .border(0.75.dp, GravitBorder, CircleShape)
                                .clickable { onDismiss() },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Not now",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = GravitTextSecondary
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
            }
        }
    }
}
