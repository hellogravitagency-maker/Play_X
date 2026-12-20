package com.playx.player.ui.components

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.playx.player.download.AudioOutputFormat
import com.playx.player.download.AudioQualityOption
import com.playx.player.download.AudioQualityPreset
import com.playx.player.download.DetectedAsset
import com.playx.player.download.DownloadMode
import com.playx.player.download.DownloadQuality
import com.playx.player.download.DownloadRequestOptions
import com.playx.player.download.LinkDownloadJob
import com.playx.player.download.LinkDownloadStatus
import com.playx.player.download.MediaAssetKind
import com.playx.player.download.PlatformKind
import com.playx.player.download.PlaylistLinkDetector
import com.playx.player.download.UrlInspectionResult
import com.playx.player.download.VideoQualityOption
import com.playx.player.ui.theme.GravitBorderSubtle
import com.playx.player.ui.theme.GravitElevated
import com.playx.player.ui.theme.GravitGlassClear
import com.playx.player.ui.theme.GravitIsDark
import com.playx.player.ui.theme.GravitPillFill
import com.playx.player.ui.theme.GravitPillText
import com.playx.player.ui.theme.GravitSystemRed
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondaryAccessible
import com.playx.player.ui.theme.GxTokens
import com.playx.player.ui.theme.GxType
import com.playx.player.ui.theme.LocalGravitColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

@Composable
fun LinkDownloaderSheet(
    initialUrl: String = "",
    inspecting: Boolean,
    inspectionResult: UrlInspectionResult?,
    inspectionError: String?,
    jobs: List<LinkDownloadJob>,
    httpUserAgent: String = "GXPlayer (Android)",
    onInspectUrl: (String) -> Unit,
    onDismissInspection: () -> Unit,
    onDownloadUrl: (url: String, title: String, quality: DownloadQuality) -> Unit,
    onDownloadWithOptions: (DownloadRequestOptions) -> Unit = { opts ->
        onDownloadUrl(opts.url, opts.titleHint, opts.quality)
    },
    onStreamUrl: (url: String, title: String) -> Unit,
    onStreamWithOptions: (url: String, title: String, audioUrl: String?, headers: Map<String, String>, startPosMs: Long) -> Unit = { u, t, _, _, _ ->
        onStreamUrl(u, t)
    },
    onPlayDownloadedUri: (Uri, String) -> Unit,
    onWatchTogether: ((String) -> Unit)? = null,
    onCancelJob: (String) -> Unit,
    onRemoveJob: (String) -> Unit,
    onDismiss: () -> Unit
) {
    GravitModalSheet(
        onDismiss = onDismiss,
        title = "Universal Link Downloader",
        subtitle = "Auto-detects links · Video & Audio quality · Inline preview"
    ) {
        UniversalLinkDownloaderPanel(
            initialUrl = initialUrl,
            inlineMode = false,
            inspecting = inspecting,
            inspectionResult = inspectionResult,
            inspectionError = inspectionError,
            jobs = jobs,
            httpUserAgent = httpUserAgent,
            onInspectUrl = onInspectUrl,
            onDismissInspection = onDismissInspection,
            onDownloadWithOptions = onDownloadWithOptions,
            onStreamWithOptions = { url, title, audioUrl, headers, posMs ->
                onDismiss()
                onStreamWithOptions(url, title, audioUrl, headers, posMs)
            },
            onPlayDownloadedUri = { uri, title ->
                onDismiss()
                onPlayDownloadedUri(uri, title)
            },
            onWatchTogether = onWatchTogether?.let { handler ->
                { url ->
                    onDismiss()
                    handler(url)
                }
            },
            onCancelJob = onCancelJob,
            onRemoveJob = onRemoveJob,
            onExpandSheet = null,
            modifier = Modifier
                .semantics { testTagsAsResourceId = true }
                .testTag("link_downloader_sheet")
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UniversalLinkDownloaderPanel(
    initialUrl: String = "",
    inlineMode: Boolean = true,
    inspecting: Boolean,
    inspectionResult: UrlInspectionResult?,
    inspectionError: String?,
    jobs: List<LinkDownloadJob>,
    httpUserAgent: String = "GXPlayer (Android)",
    onInspectUrl: (String) -> Unit,
    onDismissInspection: () -> Unit,
    onDownloadWithOptions: (DownloadRequestOptions) -> Unit,
    onStreamWithOptions: (url: String, title: String, audioUrl: String?, headers: Map<String, String>, startPosMs: Long) -> Unit,
    onPlayDownloadedUri: (Uri, String) -> Unit,
    onWatchTogether: ((String) -> Unit)? = null,
    onCancelJob: (String) -> Unit,
    onRemoveJob: (String) -> Unit,
    onExpandSheet: (() -> Unit)? = null,
    onOpenFullPageBrowser: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnInspect by rememberUpdatedState(onInspectUrl)

    var urlInput by remember(initialUrl) { mutableStateOf(initialUrl) }
    var lastAutoInspectedUrl by remember { mutableStateOf("") }
    var clipboardCandidate by remember { mutableStateOf<String?>(null) }
    var dismissedClipboardUrl by remember { mutableStateOf<String?>(null) }
    var lastSeenClipTimestamp by remember { mutableLongStateOf(-1L) }

    var downloadMode by remember { mutableStateOf(DownloadMode.VIDEO) }
    var selectedPresetQuality by remember { mutableStateOf(DownloadQuality.BEST) }
    var selectedVideoOption by remember(inspectionResult) {
        mutableStateOf(inspectionResult?.videoQualities?.firstOrNull())
    }
    var selectedAudioPreset by remember { mutableStateOf(AudioQualityPreset.BEST) }
    var selectedAudioOption by remember(inspectionResult) {
        mutableStateOf(inspectionResult?.audioQualities?.firstOrNull())
    }
    var selectedAudioFormat by remember { mutableStateOf(AudioOutputFormat.M4A) }
    var showInlinePreview by remember(inspectionResult?.sourceUrl) { mutableStateOf(false) }

    var editableEntries by remember(inspectionResult) {
        mutableStateOf(inspectionResult?.entries ?: emptyList())
    }
    var editableAssets by remember(inspectionResult) {
        mutableStateOf(inspectionResult?.detectedAssets ?: emptyList())
    }
    var assetFilter by remember(inspectionResult?.sourceUrl) {
        mutableStateOf<MediaAssetKind?>(null)
    }
    var browserMode by remember { mutableStateOf(false) }
    var browserInitialUrl by remember(initialUrl) { mutableStateOf(initialUrl) }

    fun checkClipboardForLink(autoApplyIfBlank: Boolean) {
        runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            val desc = cm.primaryClipDescription ?: return
            val ts = desc.timestamp
            if (ts == lastSeenClipTimestamp && ts > 0L) return
            val hasText = desc.hasMimeType("text/*") || desc.hasMimeType("text/plain")
            if (!hasText) return
            val text = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
            lastSeenClipTimestamp = ts
            val extracted = PlaylistLinkDetector.extractFirstHttpUrl(text) ?: return
            if (extracted == dismissedClipboardUrl || extracted == urlInput.trim()) {
                clipboardCandidate = null
                return
            }
            if (autoApplyIfBlank && urlInput.isBlank()) {
                urlInput = extracted
                clipboardCandidate = null
            } else {
                clipboardCandidate = extracted
            }
        }
    }

    LaunchedEffect(Unit) {
        checkClipboardForLink(autoApplyIfBlank = true)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                checkClipboardForLink(autoApplyIfBlank = urlInput.isBlank())
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Auto-extract clean URL when share text is pasted, and auto-inspect after a short debounce
    val normalizedUrl = remember(urlInput) {
        PlaylistLinkDetector.normalizeInputUrl(urlInput)
    }
    LaunchedEffect(normalizedUrl) {
        val target = normalizedUrl?.trim().orEmpty()
        if (target.isEmpty() || target == lastAutoInspectedUrl || target == inspectionResult?.sourceUrl) {
            return@LaunchedEffect
        }
        delay(450L)
        if (!inspecting && target != lastAutoInspectedUrl) {
            lastAutoInspectedUrl = target
            latestOnInspect(target)
        }
    }

    val cardFill = if (inlineMode) LocalGravitColors.current.surface else gravitSheetCardFill()
    val nestedCardFill = if (inlineMode) GravitElevated else if (GravitIsDark) androidx.compose.ui.graphics.Color(0xFF1C1C22) else LocalGravitColors.current.surface

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
    ) {
        GravitBentoCard(
            fillColor = cardFill,
            borderColor = GravitBorderSubtle.copy(alpha = 0.24f),
            cornerRadius = GxTokens.Radius.card
        ) {
            Column(
                modifier = Modifier.padding(GxTokens.Spacing.s14),
                verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
            ) {
                // Header row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
                    ) {
                        GravitIconTile(
                            icon = Icons.Outlined.Download,
                            tint = GravitTextPrimary,
                            tileSize = GxTokens.Size.avatarTopBar,
                            cornerRadius = GxTokens.Radius.chip,
                            iconSize = GxTokens.Size.iconMedium
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Link Downloader",
                                style = GxType.Subhead.copy(fontWeight = FontWeight.Bold),
                                color = GravitTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Videos, images, audio & files from any link or browser",
                                style = GxType.Caption,
                                color = GravitTextSecondaryAccessible,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
                    ) {
                        if (jobs.isNotEmpty()) {
                            val activeCount = jobs.count {
                                it.status == LinkDownloadStatus.DOWNLOADING ||
                                    it.status == LinkDownloadStatus.RESOLVING ||
                                    it.status == LinkDownloadStatus.PROCESSING ||
                                    it.status == LinkDownloadStatus.QUEUED
                            }
                            GravitBadgePill(
                                text = if (activeCount > 0) "$activeCount active" else "${jobs.size}",
                                backgroundColor = GravitPillFill,
                                contentColor = GravitPillText
                            )
                        }
                        if (onExpandSheet != null) {
                            Box(
                                modifier = Modifier
                                    .size(GxTokens.Size.touchTargetAndroid)
                                    .clip(CircleShape)
                                    .semantics {
                                        role = Role.Button
                                        contentDescription = "Expand downloader sheet"
                                    }
                                    .clickable(onClick = onExpandSheet),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.OpenInFull,
                                    contentDescription = "Expand downloader",
                                    tint = GravitTextPrimary,
                                    modifier = Modifier.size(GxTokens.Size.iconSmall)
                                )
                            }
                        }
                    }
                }

                // Mode Switcher: Link / Paste vs In-App Browser
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CircleShape)
                        .background(nestedCardFill)
                        .border(GxTokens.Spacing.hairline, GravitBorderSubtle.copy(alpha = 0.25f), CircleShape)
                        .padding(GxTokens.Spacing.s4),
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
                ) {
                    listOf(
                        Triple(false, "Link / Paste", Icons.Outlined.Link),
                        Triple(true, "Browser", Icons.Outlined.Public)
                    ).forEach { (isBr, lbl, icon) ->
                        val isSel = browserMode == isBr
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                                .clip(CircleShape)
                                .background(if (isSel) GravitPillFill else Color.Transparent)
                                .semantics {
                                    this.selected = isSel
                                    role = Role.Button
                                    contentDescription = lbl
                                }
                                .clickable {
                                    if (isBr && onOpenFullPageBrowser != null) {
                                        onOpenFullPageBrowser(browserInitialUrl.ifBlank { normalizedUrl.orEmpty() })
                                    } else {
                                        browserMode = isBr
                                    }
                                }
                                .padding(horizontal = GxTokens.Spacing.s10),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = if (isSel) GravitPillText else GravitTextSecondaryAccessible,
                                modifier = Modifier.size(GxTokens.Size.iconSmall)
                            )
                            Spacer(Modifier.width(GxTokens.Spacing.s6))
                            Text(
                                text = lbl,
                                style = GxType.Footnote.copy(fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Medium),
                                color = if (isSel) GravitPillText else GravitTextSecondaryAccessible,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (browserMode) {
                    DownloaderBrowserSection(
                        initialUrl = browserInitialUrl.ifBlank { normalizedUrl.orEmpty() },
                        httpUserAgent = httpUserAgent,
                        nestedCardFill = nestedCardFill,
                        onDownloadAsset = { asset ->
                            onDownloadWithOptions(
                                DownloadRequestOptions(
                                    url = asset.url,
                                    titleHint = asset.title,
                                    mode = if (asset.kind == MediaAssetKind.AUDIO) DownloadMode.AUDIO_ONLY else DownloadMode.VIDEO,
                                    quality = if (asset.kind == MediaAssetKind.AUDIO) DownloadQuality.AUDIO_ONLY else DownloadQuality.BEST,
                                    assetKind = asset.kind,
                                    httpHeaders = asset.httpHeaders,
                                    thumbnailUrl = asset.thumbnailUrl
                                )
                            )
                        },
                        onStreamAsset = { u, t, headers ->
                            onStreamWithOptions(u, t, null, headers, 0L)
                        },
                        onExpandFullPage = onOpenFullPageBrowser
                    )
                } else {
                // Clipboard auto-detect banner
                AnimatedVisibility(
                    visible = clipboardCandidate != null,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    clipboardCandidate?.let { clipUrl ->
                        val kind = PlaylistLinkDetector.classifyUrl(clipUrl)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(GxTokens.Radius.chip))
                                .background(nestedCardFill)
                                .border(GxTokens.Spacing.hairline, GravitBorderSubtle.copy(alpha = 0.25f), RoundedCornerShape(GxTokens.Radius.chip))
                                .padding(horizontal = GxTokens.Spacing.s10, vertical = GxTokens.Spacing.s4),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                tint = GravitTextPrimary,
                                modifier = Modifier.size(GxTokens.Size.iconSmall)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Link detected · ${kind.label}",
                                    style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                                    color = GravitTextPrimary,
                                    maxLines = 1
                                )
                                Text(
                                    text = clipUrl,
                                    style = GxType.Caption,
                                    color = GravitTextSecondaryAccessible,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            AccessibleMiniPill(
                                text = "Load",
                                primary = true,
                                contentDescription = "Load detected clipboard link",
                                onClick = {
                                    urlInput = clipUrl
                                    lastAutoInspectedUrl = ""
                                    clipboardCandidate = null
                                }
                            )
                            Box(
                                modifier = Modifier
                                    .size(GxTokens.Size.touchTargetAndroid)
                                    .clip(CircleShape)
                                    .semantics {
                                        role = Role.Button
                                        contentDescription = "Dismiss clipboard link"
                                    }
                                    .clickable {
                                        dismissedClipboardUrl = clipUrl
                                        clipboardCandidate = null
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Dismiss",
                                    tint = GravitTextSecondaryAccessible,
                                    modifier = Modifier.size(GxTokens.Size.iconSmall)
                                )
                            }
                        }
                    }
                }

                // URL Input + inline Paste
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    GravitTextField(
                        value = urlInput,
                        onValueChange = { next ->
                            val extracted = PlaylistLinkDetector.extractFirstHttpUrl(next)
                            urlInput = if (extracted != null && next.contains('\n') || (extracted != null && next.length > extracted.length + 12)) {
                                extracted
                            } else {
                                next
                            }
                        },
                        placeholder = "Paste any video, reel, YouTube, or playlist link…",
                        leadingIcon = Icons.Outlined.Link,
                        fillColor = nestedCardFill,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("link_downloader_url_field")
                    )
                    Box(
                        modifier = Modifier
                            .size(GxTokens.Size.touchTargetAndroid)
                            .clip(RoundedCornerShape(GxTokens.Radius.card))
                            .background(nestedCardFill)
                            .semantics {
                                role = Role.Button
                                contentDescription = "Paste link from clipboard"
                            }
                            .clickable {
                                val clip = clipboard.getText()?.text.orEmpty()
                                val extracted = PlaylistLinkDetector.extractFirstHttpUrl(clip) ?: clip.trim()
                                if (extracted.isNotBlank()) {
                                    urlInput = extracted
                                    lastAutoInspectedUrl = ""
                                    clipboardCandidate = null
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentPaste,
                            contentDescription = "Paste",
                            tint = GravitTextPrimary,
                            modifier = Modifier.size(GxTokens.Size.iconMedium)
                        )
                    }
                }

                // Instant platform classification & quick action row
                if (normalizedUrl != null) {
                    val kind = PlaylistLinkDetector.classifyUrl(normalizedUrl)
                    val isPl = PlaylistLinkDetector.isProbablePlaylistUrl(normalizedUrl)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                        ) {
                            GravitBadgePill(
                                text = kind.label,
                                backgroundColor = GravitPillFill,
                                contentColor = GravitPillText
                            )
                            if (isPl) {
                                GravitBadgePill(
                                    text = "Playlist",
                                    backgroundColor = nestedCardFill,
                                    contentColor = GravitTextPrimary
                                )
                            }
                            if (inspecting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = GravitTextPrimary
                                )
                                Text(
                                    text = "Detecting qualities…",
                                    style = GxType.Caption,
                                    color = GravitTextSecondaryAccessible,
                                    maxLines = 1
                                )
                            } else if (inspectionResult != null && inspectionResult.sourceUrl == normalizedUrl) {
                                Text(
                                    text = inspectionResult.extractorBadge,
                                    style = GxType.Caption,
                                    color = GravitTextSecondaryAccessible,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)) {
                            AccessibleMiniPill(
                                text = "Browser",
                                icon = Icons.Outlined.Public,
                                primary = false,
                                contentDescription = "Open link in built-in browser",
                                onClick = {
                                    browserInitialUrl = normalizedUrl
                                    browserMode = true
                                }
                            )
                            AccessibleMiniPill(
                                text = if (inspecting) "Detecting" else "Detect",
                                icon = if (inspectionResult == null) Icons.Outlined.Search else Icons.Outlined.Refresh,
                                primary = false,
                                contentDescription = "Detect media streams and qualities",
                                onClick = {
                                    if (!inspecting) {
                                        lastAutoInspectedUrl = normalizedUrl
                                        onInspectUrl(normalizedUrl)
                                    }
                                }
                            )
                        }
                    }
                } else {
                    // Compact idle actions strip when no URL entered yet
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                    ) {
                        GravitPillButton(
                            text = "Paste & Detect",
                            icon = Icons.Outlined.ContentPaste,
                            primary = true,
                            onClick = {
                                val clip = clipboard.getText()?.text.orEmpty()
                                val extracted = PlaylistLinkDetector.extractFirstHttpUrl(clip) ?: clip.trim()
                                if (extracted.isNotBlank()) {
                                    urlInput = extracted
                                    lastAutoInspectedUrl = ""
                                }
                            }
                        )
                        if (jobs.isNotEmpty()) {
                            GravitPillButton(
                                text = "Downloads (${jobs.size})",
                                icon = Icons.Outlined.Download,
                                primary = false,
                                onClick = { onExpandSheet?.invoke() }
                            )
                        }
                    }
                }

                if (!inspectionError.isNullOrBlank()) {
                    Text(
                        text = inspectionError,
                        style = GxType.Caption,
                        color = GravitSystemRed
                    )
                }

                // Inspected Media Preview, View Video, & Multi-Quality / Audio Quality Controls
                val activeResult = inspectionResult?.takeIf { normalizedUrl == null || it.sourceUrl == normalizedUrl || urlInput.isNotBlank() }
                if (activeResult != null) {
                    val activeVideoUrl = selectedVideoOption?.streamUrl ?: activeResult.directMediaUrl ?: activeResult.sourceUrl
                    val activeAudioUrl = selectedVideoOption?.audioStreamUrl ?: activeResult.previewAudioUrl
                    val activeHeaders = remember(activeResult, selectedVideoOption) {
                        activeResult.httpHeaders + selectedVideoOption?.httpHeaders.orEmpty()
                    }
                    val canViewVideo = activeVideoUrl.startsWith("http") &&
                        PlaylistLinkDetector.classifyUrl(activeVideoUrl) !in setOf(
                            PlatformKind.WEB_PAGE,
                            PlatformKind.DIRECT_IMAGE,
                            PlatformKind.DIRECT_FILE
                        )

                    // 16:9 Thumbnail & Inline Video Preview Stage
                    MediaPreviewStage(
                        result = activeResult,
                        previewVideoUrl = activeVideoUrl,
                        previewAudioUrl = activeAudioUrl,
                        httpHeaders = activeHeaders,
                        userAgent = httpUserAgent,
                        isPlayingInline = showInlinePreview,
                        canPlay = canViewVideo,
                        onToggleInlinePreview = { showInlinePreview = !showInlinePreview },
                        onOpenFullPlayer = { startPosMs ->
                            showInlinePreview = false
                            onStreamWithOptions(activeVideoUrl, activeResult.title, activeAudioUrl, activeHeaders, startPosMs)
                        }
                    )

                    // Metadata title + author
                    Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s2)) {
                        Text(
                            text = activeResult.title,
                            style = GxType.Subhead.copy(fontWeight = FontWeight.Bold),
                            color = GravitTextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        val metaLine = listOfNotNull(
                            activeResult.author,
                            activeResult.durationSec?.let { formatTimeMs((it * 1000.0).toLong()) },
                            activeResult.note
                        ).joinToString(" · ")
                        if (metaLine.isNotEmpty()) {
                            Text(
                                text = metaLine,
                                style = GxType.Caption,
                                color = GravitTextSecondaryAccessible,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Video vs Audio Only mode toggle (48dp+ accessible segments)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(CircleShape)
                            .background(nestedCardFill)
                            .border(GxTokens.Spacing.hairline, GravitBorderSubtle.copy(alpha = 0.25f), CircleShape)
                            .padding(GxTokens.Spacing.s4),
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
                    ) {
                        listOf(
                            Triple(DownloadMode.VIDEO, "Video", Icons.Outlined.Movie),
                            Triple(DownloadMode.AUDIO_ONLY, "Audio Only", Icons.Outlined.AudioFile)
                        ).forEach { (mode, label, icon) ->
                            val isSelected = downloadMode == mode
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                                    .clip(CircleShape)
                                    .background(if (isSelected) GravitPillFill else Color.Transparent)
                                    .semantics {
                                        this.selected = isSelected
                                        role = Role.Button
                                        contentDescription = label
                                    }
                                    .clickable { downloadMode = mode }
                                    .padding(horizontal = GxTokens.Spacing.s10),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = if (isSelected) GravitPillText else GravitTextSecondaryAccessible,
                                    modifier = Modifier.size(GxTokens.Size.iconSmall)
                                )
                                Spacer(Modifier.width(GxTokens.Spacing.s6))
                                Text(
                                    text = label,
                                    style = GxType.Footnote.copy(
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                    ),
                                    color = if (isSelected) GravitPillText else GravitTextSecondaryAccessible,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (downloadMode == DownloadMode.VIDEO) {
                        Text(
                            text = "Video quality",
                            style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                            color = GravitTextSecondaryAccessible
                        )
                        if (activeResult.videoQualities.isNotEmpty()) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6),
                                verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                            ) {
                                activeResult.videoQualities.forEach { opt ->
                                    val isSel = selectedVideoOption?.id == opt.id
                                    QualityChoiceCard(
                                        title = opt.label,
                                        subtitle = opt.detailBadge.ifBlank { null },
                                        selected = isSel,
                                        fill = nestedCardFill,
                                        onClick = { selectedVideoOption = opt }
                                    )
                                }
                            }
                        } else {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6),
                                verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                            ) {
                                DownloadQuality.entries.filter { it != DownloadQuality.AUDIO_ONLY }.forEach { q ->
                                    val isSel = selectedPresetQuality == q
                                    QualityChoiceCard(
                                        title = q.label,
                                        subtitle = null,
                                        selected = isSel,
                                        fill = nestedCardFill,
                                        onClick = { selectedPresetQuality = q }
                                    )
                                }
                            }
                        }

                        if (selectedVideoOption?.requiresMuxing == true || activeResult.audioQualities.isNotEmpty()) {
                            Text(
                                text = "Audio track quality",
                                style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                                color = GravitTextSecondaryAccessible
                            )
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6),
                                verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                            ) {
                                AudioQualityPreset.entries.forEach { preset ->
                                    val isSel = selectedAudioPreset == preset
                                    QualityChoiceCard(
                                        title = preset.shortLabel,
                                        subtitle = preset.subtitle,
                                        selected = isSel,
                                        fill = nestedCardFill,
                                        onClick = { selectedAudioPreset = preset }
                                    )
                                }
                            }
                        }
                    } else {
                        // Audio Only Mode: Audio Quality + Source Stream + Format
                        Text(
                            text = "Audio quality",
                            style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                            color = GravitTextSecondaryAccessible
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6),
                            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                        ) {
                            AudioQualityPreset.entries.forEach { preset ->
                                val isSel = selectedAudioPreset == preset
                                QualityChoiceCard(
                                    title = preset.shortLabel,
                                    subtitle = preset.subtitle,
                                    selected = isSel,
                                    fill = nestedCardFill,
                                    onClick = { selectedAudioPreset = preset }
                                )
                            }
                        }

                        if (activeResult.audioQualities.isNotEmpty()) {
                            Text(
                                text = "Detected audio streams",
                                style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                                color = GravitTextSecondaryAccessible
                            )
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6),
                                verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                            ) {
                                activeResult.audioQualities.forEach { aOpt ->
                                    val isSel = selectedAudioOption?.id == aOpt.id
                                    QualityChoiceCard(
                                        title = aOpt.label,
                                        subtitle = aOpt.detailBadge.ifBlank { null },
                                        selected = isSel,
                                        fill = nestedCardFill,
                                        onClick = { selectedAudioOption = aOpt }
                                    )
                                }
                            }
                        }

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6),
                            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                        ) {
                            AudioOutputFormat.entries.forEach { fmt ->
                                QualityChoiceCard(
                                    title = fmt.label,
                                    subtitle = null,
                                    selected = selectedAudioFormat == fmt,
                                    fill = nestedCardFill,
                                    onClick = { selectedAudioFormat = fmt }
                                )
                            }
                        }
                    }

                    // Primary Download + View Video buttons
                    val isNonVideoAssetsOnly = activeResult.videoQualities.isEmpty() &&
                        activeResult.audioQualities.isEmpty() &&
                        editableAssets.isNotEmpty() &&
                        editableAssets.none { it.kind == MediaAssetKind.VIDEO }
                    val downloadCtaLabel = when {
                        isNonVideoAssetsOnly && editableAssets.size == 1 ->
                            "Download ${editableAssets[0].kind.label}"
                        isNonVideoAssetsOnly ->
                            "Download All (${editableAssets.size})"
                        downloadMode == DownloadMode.VIDEO -> {
                            val qLbl = selectedVideoOption?.label ?: selectedPresetQuality.label
                            "Download · $qLbl"
                        }
                        else -> "Download Audio · ${selectedAudioPreset.shortLabel}"
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                    ) {
                        GravitPillButton(
                            text = downloadCtaLabel,
                            icon = Icons.Outlined.Download,
                            primary = true,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (isNonVideoAssetsOnly) {
                                    editableAssets.forEach { asset ->
                                        onDownloadWithOptions(
                                            DownloadRequestOptions(
                                                url = asset.url,
                                                titleHint = asset.title,
                                                mode = if (asset.kind == MediaAssetKind.AUDIO) DownloadMode.AUDIO_ONLY else DownloadMode.VIDEO,
                                                quality = if (asset.kind == MediaAssetKind.AUDIO) DownloadQuality.AUDIO_ONLY else DownloadQuality.BEST,
                                                assetKind = asset.kind,
                                                httpHeaders = activeHeaders + asset.httpHeaders,
                                                thumbnailUrl = asset.thumbnailUrl ?: activeResult.thumbnailUrl
                                            )
                                        )
                                    }
                                    return@GravitPillButton
                                }
                                val mappedQuality = if (downloadMode == DownloadMode.AUDIO_ONLY) {
                                    DownloadQuality.AUDIO_ONLY
                                } else {
                                    when {
                                        selectedVideoOption?.height != null -> when {
                                            selectedVideoOption!!.height!! >= 2160 -> DownloadQuality.P2160
                                            selectedVideoOption!!.height!! >= 1440 -> DownloadQuality.P1440
                                            selectedVideoOption!!.height!! >= 1080 -> DownloadQuality.P1080
                                            selectedVideoOption!!.height!! >= 720 -> DownloadQuality.P720
                                            selectedVideoOption!!.height!! >= 480 -> DownloadQuality.P480
                                            else -> DownloadQuality.P360
                                        }
                                        else -> selectedPresetQuality
                                    }
                                }
                                onDownloadWithOptions(
                                    DownloadRequestOptions(
                                        url = activeResult.sourceUrl,
                                        titleHint = activeResult.title,
                                        mode = downloadMode,
                                        quality = mappedQuality,
                                        selectedVideoQuality = selectedVideoOption,
                                        audioPreset = selectedAudioPreset,
                                        selectedAudioQuality = selectedAudioOption,
                                        audioFormat = selectedAudioFormat,
                                        httpHeaders = activeHeaders,
                                        thumbnailUrl = activeResult.thumbnailUrl
                                    )
                                )
                            }
                        )
                        if (canViewVideo) {
                            GravitPillButton(
                                text = "View Video",
                                icon = Icons.Outlined.PlayArrow,
                                primary = false,
                                onClick = {
                                    showInlinePreview = false
                                    onStreamWithOptions(activeVideoUrl, activeResult.title, activeAudioUrl, activeHeaders, 0L)
                                }
                            )
                        }
                        if (onWatchTogether != null && activeResult.sourceUrl.isNotBlank()) {
                            GravitPillButton(
                                text = "Watch Together",
                                icon = Icons.Outlined.Group,
                                primary = false,
                                onClick = {
                                    showInlinePreview = false
                                    onWatchTogether(activeResult.sourceUrl)
                                }
                            )
                        }
                    }

                    // Playlist items (if multi-entry playlist)
                    if (activeResult.isPlaylist && editableEntries.size > 1) {
                        val selectedCount = editableEntries.count { it.selected }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(GxTokens.Radius.card))
                                .background(nestedCardFill)
                                .padding(GxTokens.Spacing.s10),
                            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Playlist (${editableEntries.size} items)",
                                    style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                                    color = GravitTextPrimary
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)) {
                                    AccessibleMiniPill(
                                        text = "All",
                                        primary = false,
                                        contentDescription = "Select all playlist items",
                                        onClick = { editableEntries = editableEntries.map { it.copy(selected = true) } }
                                    )
                                    AccessibleMiniPill(
                                        text = "None",
                                        primary = false,
                                        contentDescription = "Clear playlist selection",
                                        onClick = { editableEntries = editableEntries.map { it.copy(selected = false) } }
                                    )
                                }
                            }
                            if (selectedCount > 0) {
                                GravitPillButton(
                                    text = "Download Selected ($selectedCount)",
                                    icon = Icons.Outlined.Download,
                                    primary = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        editableEntries.filter { it.selected }.forEach { entry ->
                                            onDownloadWithOptions(
                                                DownloadRequestOptions(
                                                    url = entry.url,
                                                    titleHint = entry.title,
                                                    mode = downloadMode,
                                                    quality = if (downloadMode == DownloadMode.AUDIO_ONLY) DownloadQuality.AUDIO_ONLY else selectedPresetQuality,
                                                    audioPreset = selectedAudioPreset,
                                                    audioFormat = selectedAudioFormat,
                                                    httpHeaders = activeHeaders,
                                                    thumbnailUrl = entry.thumbnailUrl ?: activeResult.thumbnailUrl
                                                )
                                            )
                                        }
                                    }
                                )
                            }
                            editableEntries.take(25).forEachIndexed { idx, entry ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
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
                                            entry.durationSec?.let { formatTimeMs((it * 1000.0).toLong()) }
                                        ).joinToString(" · ")
                                        if (meta.isNotEmpty()) {
                                            Text(
                                                text = meta,
                                                style = GxType.Caption,
                                                color = GravitTextSecondaryAccessible
                                            )
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(GxTokens.Size.touchTargetAndroid)
                                            .clip(CircleShape)
                                            .semantics {
                                                role = Role.Button
                                                contentDescription = "Watch ${entry.title}"
                                            }
                                            .clickable {
                                                onStreamWithOptions(entry.url, entry.title, null, activeHeaders, 0L)
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.PlayArrow,
                                            contentDescription = null,
                                            tint = GravitTextPrimary,
                                            modifier = Modifier.size(GxTokens.Size.iconMedium)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Detected Page Media & Files (Videos, Images, Audio, Files)
                    if (editableAssets.isNotEmpty()) {
                        DetectedAssetsPanel(
                            heading = "Detected Media & Files (${editableAssets.size})",
                            assets = editableAssets,
                            selectedFilter = assetFilter,
                            onFilterChange = { assetFilter = it },
                            onToggleSelect = { idx, chk ->
                                editableAssets = editableAssets.mapIndexed { i, a ->
                                    if (i == idx) a.copy(selected = chk) else a
                                }
                            },
                            onSelectAll = { matching, chk ->
                                val matchSet = matching.toSet()
                                editableAssets = editableAssets.mapIndexed { i, a ->
                                    if (i in matchSet) a.copy(selected = chk) else a
                                }
                            },
                            onDownloadAsset = { asset ->
                                onDownloadWithOptions(
                                    DownloadRequestOptions(
                                        url = asset.url,
                                        titleHint = asset.title,
                                        mode = if (asset.kind == MediaAssetKind.AUDIO) DownloadMode.AUDIO_ONLY else DownloadMode.VIDEO,
                                        quality = if (asset.kind == MediaAssetKind.AUDIO) DownloadQuality.AUDIO_ONLY else DownloadQuality.BEST,
                                        assetKind = asset.kind,
                                        httpHeaders = activeHeaders + asset.httpHeaders,
                                        thumbnailUrl = asset.thumbnailUrl ?: activeResult.thumbnailUrl
                                    )
                                )
                            },
                            onStreamAsset = { u, t, headers ->
                                showInlinePreview = false
                                onStreamWithOptions(u, t, null, activeHeaders + headers, 0L)
                            },
                            containerFill = nestedCardFill
                        )
                    }
                } else if (normalizedUrl != null && !inspecting) {
                    // Fallback direct download/watch buttons before or if inspection produced no card
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                    ) {
                        GravitPillButton(
                            text = "Download",
                            icon = Icons.Outlined.Download,
                            primary = true,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onDownloadWithOptions(
                                    DownloadRequestOptions(
                                        url = normalizedUrl,
                                        mode = downloadMode,
                                        quality = if (downloadMode == DownloadMode.AUDIO_ONLY) DownloadQuality.AUDIO_ONLY else selectedPresetQuality,
                                        audioPreset = selectedAudioPreset,
                                        audioFormat = selectedAudioFormat
                                    )
                                )
                            }
                        )
                        GravitPillButton(
                            text = "View Stream",
                            icon = Icons.Outlined.PlayArrow,
                            primary = false,
                            onClick = {
                                val title = normalizedUrl.substringAfterLast('/').substringBefore('?').ifBlank { "Stream" }
                                onStreamWithOptions(normalizedUrl, title, null, emptyMap(), 0L)
                            }
                        )
                    }
                }
                }
            }
        }

        // Download Queue Cards (rendered inline when active or in sheet)
        val visibleJobs = if (inlineMode) jobs.take(4) else jobs
        if (visibleJobs.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Downloads (${jobs.size})",
                        style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                        color = GravitTextPrimary
                    )
                    if (inlineMode && jobs.size > 4 && onExpandSheet != null) {
                        AccessibleMiniPill(
                            text = "View all (${jobs.size})",
                            primary = false,
                            contentDescription = "View all downloads",
                            onClick = onExpandSheet
                        )
                    }
                }

                visibleJobs.forEach { job ->
                    GravitBentoCard(
                        fillColor = cardFill,
                        borderColor = GravitBorderSubtle.copy(alpha = 0.22f)
                    ) {
                        Column(
                            modifier = Modifier.padding(GxTokens.Spacing.s12),
                            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
                            ) {
                                GravitIconTile(
                                    icon = when (job.assetKind) {
                                        MediaAssetKind.AUDIO -> Icons.Outlined.AudioFile
                                        MediaAssetKind.IMAGE -> Icons.Outlined.Image
                                        MediaAssetKind.FILE -> Icons.Outlined.Description
                                        MediaAssetKind.VIDEO -> Icons.Outlined.Movie
                                    },
                                    tint = GravitTextPrimary,
                                    tileSize = GxTokens.Spacing.s36,
                                    cornerRadius = GxTokens.Radius.chip,
                                    iconSize = GxTokens.Size.iconSmall
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = job.title,
                                        style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                                        color = GravitTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${job.platform.label} · ${job.mode.label} · ${job.qualitySummary} · ${job.statusText}",
                                        style = GxType.Caption,
                                        color = if (job.status == LinkDownloadStatus.FAILED) GravitSystemRed else GravitTextSecondaryAccessible,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                when (job.status) {
                                    LinkDownloadStatus.COMPLETED -> {
                                        job.savedUri?.let { uri ->
                                            val ctaText = when (job.assetKind) {
                                                MediaAssetKind.AUDIO -> "Play"
                                                MediaAssetKind.VIDEO -> "View"
                                                MediaAssetKind.IMAGE, MediaAssetKind.FILE -> "Open"
                                            }
                                            GravitPillButton(
                                                text = ctaText,
                                                icon = Icons.Outlined.PlayArrow,
                                                primary = true,
                                                onClick = { onPlayDownloadedUri(uri, job.title) }
                                            )
                                        }
                                    }
                                    LinkDownloadStatus.QUEUED, LinkDownloadStatus.RESOLVING, LinkDownloadStatus.DOWNLOADING, LinkDownloadStatus.PROCESSING -> {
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
                            if (job.status == LinkDownloadStatus.DOWNLOADING ||
                                job.status == LinkDownloadStatus.RESOLVING ||
                                job.status == LinkDownloadStatus.PROCESSING
                            ) {
                                LinearProgressIndicator(
                                    progress = { job.progress.coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(CircleShape),
                                    color = GravitPillFill
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun MediaPreviewStage(
    result: UrlInspectionResult,
    previewVideoUrl: String,
    previewAudioUrl: String?,
    httpHeaders: Map<String, String>,
    userAgent: String,
    isPlayingInline: Boolean,
    canPlay: Boolean,
    onToggleInlinePreview: () -> Unit,
    onOpenFullPlayer: (startPosMs: Long) -> Unit
) {
    val context = LocalContext.current
    var thumbnailBmp by remember(result.thumbnailUrl) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(result.thumbnailUrl) {
        val tUrl = result.thumbnailUrl
        if (tUrl.isNullOrBlank()) {
            thumbnailBmp = null
            return@LaunchedEffect
        }
        thumbnailBmp = withContext(Dispatchers.IO) {
            runCatching {
                val conn = (URL(tUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8_000
                    readTimeout = 10_000
                    setRequestProperty("User-Agent", userAgent)
                    httpHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
                }
                val bmp = conn.inputStream.use { stream ->
                    BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 })
                }
                conn.disconnect()
                bmp?.asImageBitmap()
            }.getOrNull()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(GxTokens.Radius.card))
            .background(Color.Black)
            .border(GxTokens.Spacing.hairline, GravitBorderSubtle.copy(alpha = 0.25f), RoundedCornerShape(GxTokens.Radius.card))
    ) {
        if (isPlayingInline && canPlay) {
            InlineVideoPreviewPlayer(
                videoUrl = previewVideoUrl,
                audioUrl = previewAudioUrl,
                httpHeaders = httpHeaders,
                userAgent = userAgent,
                onOpenFullPlayer = onOpenFullPlayer,
                onClosePreview = onToggleInlinePreview
            )
        } else {
            val bmp = thumbnailBmp
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = result.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Movie,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.25f),
                        modifier = Modifier.size(44.dp)
                    )
                }
            }

            // Subtle dark scrim for legibility
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.36f),
                                Color.Black.copy(alpha = 0.14f),
                                Color.Black.copy(alpha = 0.56f)
                            )
                        )
                    )
            )

            // Top-left platform badge
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(GxTokens.Spacing.s10)
                    .clip(CircleShape)
                    .background(GravitGlassClear)
                    .padding(horizontal = GxTokens.Spacing.s10, vertical = GxTokens.Spacing.s4)
            ) {
                Text(
                    text = result.platform.label,
                    style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White
                )
            }

            // Top-right fullscreen watch button
            if (canPlay) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(GxTokens.Spacing.s4)
                        .size(GxTokens.Size.touchTargetAndroid)
                        .clip(CircleShape)
                        .semantics {
                            role = Role.Button
                            contentDescription = "Watch video fullscreen"
                        }
                        .clickable { onOpenFullPlayer(0L) },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(GxTokens.Spacing.s36)
                            .clip(CircleShape)
                            .background(GravitGlassClear),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Fullscreen,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(GxTokens.Size.iconMedium)
                        )
                    }
                }
            }

            // Center Play/Preview pill button
            if (canPlay) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .defaultMinSize(minWidth = GxTokens.Size.touchTargetAndroid, minHeight = GxTokens.Size.touchTargetAndroid)
                        .clip(CircleShape)
                        .semantics {
                            role = Role.Button
                            contentDescription = "Preview video"
                        }
                        .clickable(onClick = onToggleInlinePreview),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.94f))
                            .padding(horizontal = GxTokens.Spacing.s14, vertical = GxTokens.Spacing.s8),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PlayArrow,
                            contentDescription = null,
                            tint = Color(0xFF0A0A0D),
                            modifier = Modifier.size(GxTokens.Size.iconMedium)
                        )
                        Text(
                            text = "Preview",
                            style = GxType.Footnote.copy(fontWeight = FontWeight.Bold),
                            color = Color(0xFF0A0A0D)
                        )
                    }
                }
            }

            // Bottom-right duration + top quality badge
            val bottomMeta = listOfNotNull(
                result.videoQualities.firstOrNull()?.label,
                result.durationSec?.let { formatTimeMs((it * 1000.0).toLong()) }
            ).joinToString(" · ")
            if (bottomMeta.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(GxTokens.Spacing.s10)
                        .clip(CircleShape)
                        .background(GravitGlassClear)
                        .padding(horizontal = GxTokens.Spacing.s8, vertical = GxTokens.Spacing.s4)
                ) {
                    Text(
                        text = bottomMeta,
                        style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White
                    )
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun InlineVideoPreviewPlayer(
    videoUrl: String,
    audioUrl: String?,
    httpHeaders: Map<String, String>,
    userAgent: String,
    onOpenFullPlayer: (Long) -> Unit,
    onClosePreview: () -> Unit
) {
    val context = LocalContext.current
    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var isMuted by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }

    val exoPlayer = remember(videoUrl, audioUrl) {
        val effectiveUa = httpHeaders.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: userAgent
        val cleanHeaders = httpHeaders.filterKeys { !it.equals("User-Agent", true) }
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(effectiveUa)
            .setAllowCrossProtocolRedirects(true)
            .apply { if (cleanHeaders.isNotEmpty()) setDefaultRequestProperties(cleanHeaders) }
        val dsFactory = DefaultDataSource.Factory(context, httpFactory)
        val msFactory = DefaultMediaSourceFactory(dsFactory)

        ExoPlayer.Builder(context)
            .setMediaSourceFactory(msFactory)
            .build()
            .apply {
                val vItem = MediaItem.fromUri(videoUrl)
                if (!audioUrl.isNullOrBlank()) {
                    val vSrc = msFactory.createMediaSource(vItem)
                    val aSrc = msFactory.createMediaSource(MediaItem.fromUri(audioUrl))
                    setMediaSource(MergingMediaSource(vSrc, aSrc))
                } else {
                    setMediaItem(vItem)
                }
                prepare()
                playWhenReady = true
            }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(exoPlayer, isMuted) {
        exoPlayer.volume = if (isMuted) 0f else 1f
    }

    LaunchedEffect(exoPlayer) {
        while (true) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            durationMs = exoPlayer.duration.coerceAtLeast(0L)
            delay(250L)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    player = exoPlayer
                }
            },
            update = { view ->
                if (view.player !== exoPlayer) view.player = exoPlayer
            },
            modifier = Modifier.fillMaxSize()
        )

        if (isBuffering) {
            CircularProgressIndicator(
                modifier = Modifier
                    .size(32.dp)
                    .align(Alignment.Center),
                color = Color.White,
                strokeWidth = 2.5.dp
            )
        }

        // Top controls (Close & Fullscreen)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(GxTokens.Spacing.s4),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(GxTokens.Size.touchTargetAndroid)
                    .clip(CircleShape)
                    .semantics {
                        role = Role.Button
                        contentDescription = "Close inline preview"
                    }
                    .clickable(onClick = onClosePreview),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(GxTokens.Spacing.s32)
                        .clip(CircleShape)
                        .background(GravitGlassClear),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = null, tint = Color.White, modifier = Modifier.size(GxTokens.Size.iconSmall))
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(GxTokens.Size.touchTargetAndroid)
                        .clip(CircleShape)
                        .semantics {
                            role = Role.Button
                            contentDescription = if (isMuted) "Unmute preview" else "Mute preview"
                        }
                        .clickable { isMuted = !isMuted },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(GxTokens.Spacing.s32)
                            .clip(CircleShape)
                            .background(GravitGlassClear),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(GxTokens.Size.iconSmall)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(GxTokens.Size.touchTargetAndroid)
                        .clip(CircleShape)
                        .semantics {
                            role = Role.Button
                            contentDescription = "Open in full player"
                        }
                        .clickable { onOpenFullPlayer(positionMs) },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(GxTokens.Spacing.s32)
                            .clip(CircleShape)
                            .background(GravitGlassClear),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Outlined.Fullscreen, contentDescription = null, tint = Color.White, modifier = Modifier.size(GxTokens.Size.iconSmall))
                    }
                }
            }
        }

        // Bottom controls (Play/Pause + Scrubber + Time)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Color.Black.copy(alpha = 0.45f))
                .padding(horizontal = GxTokens.Spacing.s6, vertical = GxTokens.Spacing.s2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
        ) {
            Box(
                modifier = Modifier
                    .size(GxTokens.Size.touchTargetAndroid)
                    .clip(CircleShape)
                    .semantics {
                        role = Role.Button
                        contentDescription = if (isPlaying) "Pause preview" else "Play preview"
                    }
                    .clickable {
                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(GxTokens.Size.iconMedium)
                )
            }
            val frac = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
            GravitSlider(
                value = frac,
                onValueChange = { nextFrac ->
                    if (durationMs > 0L) {
                        exoPlayer.seekTo((nextFrac * durationMs).toLong())
                    }
                },
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (durationMs > 0L) "${formatTimeMs(positionMs)}/${formatTimeMs(durationMs)}" else formatTimeMs(positionMs),
                style = GxType.Caption,
                color = Color.White,
                modifier = Modifier.padding(end = GxTokens.Spacing.s6)
            )
        }
    }
}

@Composable
private fun QualityChoiceCard(
    title: String,
    subtitle: String?,
    selected: Boolean,
    fill: Color,
    onClick: () -> Unit
) {
    val bg = if (selected) GravitPillFill else fill
    val fg = if (selected) GravitPillText else GravitTextPrimary
    val subFg = if (selected) GravitPillText.copy(alpha = 0.78f) else GravitTextSecondaryAccessible
    val borderCol = if (selected) Color.Transparent else GravitBorderSubtle.copy(alpha = 0.25f)

    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = GxTokens.Size.touchTargetAndroid, minHeight = GxTokens.Size.touchTargetAndroid)
            .semantics {
                this.selected = selected
                role = Role.Button
                contentDescription = if (subtitle != null) "$title $subtitle" else title
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(GxTokens.Radius.chip))
                .background(bg)
                .border(GxTokens.Spacing.hairline, borderCol, RoundedCornerShape(GxTokens.Radius.chip))
                .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s6),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                color = fg,
                maxLines = 1
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = GxType.Caption,
                    color = subFg,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
internal fun AccessibleMiniPill(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    primary: Boolean,
    contentDescription: String,
    onClick: () -> Unit
) {
    val bg = if (primary) GravitPillFill else GravitElevated
    val fg = if (primary) GravitPillText else GravitTextPrimary
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = GxTokens.Size.touchTargetAndroid, minHeight = GxTokens.Size.touchTargetAndroid)
            .semantics {
                role = Role.Button
                this.contentDescription = contentDescription
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(bg)
                .padding(horizontal = GxTokens.Spacing.s10, vertical = GxTokens.Spacing.s6),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(GxTokens.Size.iconTiny))
            }
            Text(
                text = text,
                style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                color = fg,
                maxLines = 1
            )
        }
    }
}
