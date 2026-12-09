package com.playx.player.ui.components

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.playx.player.ui.theme.GravitGlassOpaque
import com.playx.player.ui.theme.GravitMonoStyle
import com.playx.player.ui.theme.GravitPillFill
import com.playx.player.ui.theme.GravitScrim
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondaryAccessible
import com.playx.player.ui.theme.GravitTrackNeutral
import com.playx.player.ui.theme.GxTokens
import com.playx.player.ui.theme.GxType
import com.playx.player.update.AppUpdateManager
import com.playx.player.update.UpdateDownloadResult
import com.playx.player.update.UpdateInfo
import com.playx.player.update.UpdateNotificationManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * OTA update sheet in calm monochrome style: release notes, verified download progress,
 * automatic resume after install-permission grant, cancellation, and browser fallback.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppUpdateDialog(
    update: UpdateInfo,
    isCurrentRelease: Boolean = false,
    onPostpone: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var downloadJob by remember { mutableStateOf<Job?>(null) }
    var isDownloading by remember { mutableStateOf(false) }
    var downloadedBytes by remember { mutableLongStateOf(0L) }
    var totalBytes by remember(update.apkSize) { mutableLongStateOf(update.apkSize) }
    var downloadError by remember { mutableStateOf<String?>(null) }
    var allowBrowserFallback by remember { mutableStateOf(true) }
    var awaitingInstallPermission by remember { mutableStateOf(false) }
    var installPermissionNotice by remember { mutableStateOf(false) }
    // Bumped when a dismissal is refused (mandatory or downloading) so the sheet re-opens.
    var refused by remember { mutableIntStateOf(0) }

    val targetFraction = if (totalBytes > 0L) {
        (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val animatedProgress by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = tween(180),
        label = "ota_progress"
    )

    val sizeLabel = remember(update.apkSize) {
        AppUpdateManager.formatByteCount(update.apkSize).ifBlank { null }
    }
    val installedVersion = remember(context) { AppUpdateManager.getInstalledVersionName(context) }
    val dateLabel = remember(update.publishedAt) {
        update.publishedAt.trim().take(10).takeIf { it.length == 10 }
    }

    fun startUpdateDownload() {
        if (isDownloading) return
        if (!AppUpdateManager.canRequestPackageInstalls(context)) {
            awaitingInstallPermission = true
            installPermissionNotice = true
            Toast.makeText(context, "Allow GX Player to install app updates", Toast.LENGTH_LONG).show()
            AppUpdateManager.openInstallPermissionSettings(context)
            return
        }
        installPermissionNotice = false
        downloadError = null
        allowBrowserFallback = true
        isDownloading = true
        downloadedBytes = 0L
        totalBytes = update.apkSize

        downloadJob?.cancel()
        downloadJob = scope.launch {
            try {
                when (
                    val result = AppUpdateManager.downloadApkDetailed(
                        context = context,
                        downloadUrl = update.downloadUrl,
                        expectedSha256 = update.sha256,
                        expectedVersionCode = update.versionCode,
                        expectedSizeBytes = update.apkSize
                    ) { read, total ->
                        downloadedBytes = read
                        if (total > 0L) totalBytes = total
                    }
                ) {
                    is UpdateDownloadResult.Success -> {
                        UpdateNotificationManager.dismiss(context)
                        isDownloading = false
                        downloadJob = null
                        onDismiss()
                        AppUpdateManager.installApk(context, result.file)
                    }
                    is UpdateDownloadResult.Failure -> {
                        isDownloading = false
                        downloadJob = null
                        downloadError = result.message
                        allowBrowserFallback = result.allowBrowserFallback
                    }
                }
            } catch (_: CancellationException) {
                isDownloading = false
                downloadJob = null
            }
        }
    }

    fun cancelUpdateDownload() {
        downloadJob?.cancel()
        downloadJob = null
        isDownloading = false
        downloadedBytes = 0L
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && awaitingInstallPermission) {
                awaitingInstallPermission = false
                if (AppUpdateManager.canRequestPackageInstalls(context)) {
                    installPermissionNotice = false
                    startUpdateDownload()
                } else {
                    installPermissionNotice = true
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            downloadJob?.cancel()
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
            shape = RoundedCornerShape(topStart = GxTokens.Radius.sheet, topEnd = GxTokens.Radius.sheet),
            contentWindowInsets = { WindowInsets.safeDrawing },
            dragHandle = { AppleSheetDragHandle() }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = GxTokens.Spacing.marginPhone, vertical = GxTokens.Spacing.s8),
                verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s14)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s14)
                ) {
                    GravitIconTile(
                        icon = Icons.Outlined.SystemUpdate,
                        tint = GravitTextPrimary,
                        tileSize = GxTokens.Size.avatarProfile,
                        cornerRadius = GxTokens.Radius.card,
                        iconSize = GxTokens.Size.iconStandard
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = update.releaseTitle.ifBlank { "Update Available" },
                            style = GxType.Title,
                            color = GravitTextPrimary
                        )
                        Spacer(Modifier.height(GxTokens.Spacing.s2))
                        val buildLabel = if (update.versionCode > 0L) "Build ${update.versionCode}" else null
                        val versionSummary = if (isCurrentRelease) {
                            listOfNotNull("Version ${update.versionName}", buildLabel, sizeLabel, dateLabel).joinToString(" · ")
                        } else {
                            listOfNotNull("v$installedVersion → v${update.versionName}", buildLabel, sizeLabel).joinToString(" · ")
                        }
                        Text(
                            text = versionSummary,
                            style = GxType.Footnote,
                            color = GravitTextSecondaryAccessible
                        )
                    }
                }

                GravitBentoCard(fillColor = gravitSheetCardFill()) {
                    Column(
                        modifier = Modifier.padding(GxTokens.Spacing.s16),
                        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                    ) {
                        Text(
                            text = "What's new",
                            style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                            color = GravitTextPrimary
                        )
                        Text(
                            text = update.releaseNotes.ifBlank { "Bug fixes and performance improvements." },
                            style = GxType.Footnote,
                            color = GravitTextSecondaryAccessible
                        )
                    }
                }

                if (isDownloading) {
                    val hasKnownTotal = totalBytes > 0L
                    val readText = AppUpdateManager.formatByteCount(downloadedBytes).ifBlank { "0.0 MB" }
                    val totalText = AppUpdateManager.formatByteCount(totalBytes)
                    Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)) {
                        if (hasKnownTotal) {
                            LinearProgressIndicator(
                                progress = { animatedProgress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(GxTokens.Spacing.s4)
                                    .clip(CircleShape),
                                color = GravitPillFill,
                                trackColor = GravitTrackNeutral
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(GxTokens.Spacing.s4)
                                    .clip(CircleShape),
                                color = GravitPillFill,
                                trackColor = GravitTrackNeutral
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = when {
                                    hasKnownTotal && animatedProgress >= 0.99f -> "Verifying & preparing installer…"
                                    hasKnownTotal -> "Downloading ($readText / $totalText)…"
                                    else -> "Downloading ($readText)…"
                                },
                                style = GxType.Caption,
                                color = GravitTextSecondaryAccessible
                            )
                            if (hasKnownTotal) {
                                Text(
                                    text = "${(animatedProgress * 100).toInt()}%",
                                    style = GxType.Caption,
                                    color = GravitTextSecondaryAccessible
                                )
                            }
                        }
                    }
                }

                if (installPermissionNotice && !isDownloading) {
                    Text(
                        text = "Allow GX Player to install unknown apps in Settings, then return to continue.",
                        style = GxType.Footnote,
                        color = GravitTextSecondaryAccessible
                    )
                }

                if (downloadError != null && !isDownloading) {
                    Text(
                        text = downloadError.orEmpty(),
                        style = GxType.Footnote,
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
                    GravitPillButton(
                        text = when {
                            isDownloading -> "Downloading…"
                            downloadError != null -> "Retry Update"
                            else -> "Update"
                        },
                        icon = Icons.Outlined.SystemUpdate,
                        primary = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(if (isDownloading) 0.55f else 1f),
                        onClick = { if (!isDownloading) startUpdateDownload() }
                    )

                    if (isDownloading) {
                        GravitPillButton(
                            text = "Cancel",
                            primary = false,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { cancelUpdateDownload() }
                        )
                    } else if (downloadError != null && allowBrowserFallback) {
                        GravitPillButton(
                            text = "Download in Browser",
                            icon = Icons.Outlined.OpenInBrowser,
                            primary = false,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { AppUpdateManager.openBrowserDownload(context, update.downloadUrl) }
                        )
                    } else if (!update.isMandatory) {
                        GravitPillButton(
                            text = "Not now",
                            primary = false,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                onPostpone?.invoke()
                                onDismiss()
                            }
                        )
                    }
                }

                Spacer(Modifier.height(GxTokens.Spacing.s10))
            }
        }
    }
}
