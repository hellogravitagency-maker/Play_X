package com.playx.player.jam.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.playx.player.ui.theme.GravitBorderSubtle
import com.playx.player.ui.theme.GravitTextSecondaryAccessible
import com.playx.player.ui.theme.GxTokens
import com.playx.player.ui.theme.GxType
import com.playx.player.BuildConfig
import com.playx.player.jam.domain.FriendSaveState
import com.playx.player.jam.domain.JamConnectionKind
import com.playx.player.jam.domain.JamControlMode
import com.playx.player.jam.domain.JamDiagnosticsUi
import com.playx.player.jam.domain.JamFileMatchResult
import com.playx.player.jam.domain.JamParticipant
import com.playx.player.jam.domain.JamQueuePlaybackMode
import com.playx.player.jam.domain.JamSessionState
import com.playx.player.jam.domain.JamSessionSummary
import com.playx.player.jam.domain.SharedQueueItem
import com.playx.player.jam.friends.FriendEntity
import com.playx.player.jam.net.JamErrorKind
import com.playx.player.jam.net.JamUiPhase
import com.playx.player.model.VideoItem
import com.playx.player.ui.components.AppleSheetDragHandle
import com.playx.player.ui.components.GravitBentoCard
import com.playx.player.ui.components.GravitIconTile
import com.playx.player.ui.components.GravitMonochromeSwitch
import com.playx.player.ui.components.GravitPillButton
import com.playx.player.ui.components.GravitProfileAvatar
import com.playx.player.ui.components.GravitTextField
import com.playx.player.ui.components.formatTimeMs
import com.playx.player.ui.components.gravitSheetCardFill
import com.playx.player.ui.theme.GravitCodeStyle
import com.playx.player.ui.theme.GravitElevated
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
import com.playx.player.ui.theme.GravitVoid

fun extractJamCodeFromDeepLinkOrText(raw: String): String {
    val trimmed = raw.trim()
    val payload = if ("#" in trimmed) trimmed.substringAfterLast("#") else trimmed
    return payload
        .uppercase()
        .replace(Regex("[^0-9A-Z]"), "")
        .take(12)
}

@Composable
fun JamRolePill(
    text: String,
    prominent: Boolean = true,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(if (prominent) GravitPillFill else GravitTitanium)
            .padding(horizontal = GxTokens.Spacing.s8, vertical = GxTokens.Spacing.s4),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = GravitMonoStyle,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = if (prominent) GravitPillText else GravitTextPrimary
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JamModalSheet(
    title: String,
    subtitle: String,
    onDismiss: () -> Unit,
    badgeText: String? = null,
    badgeHighlighted: Boolean = false,
    content: @Composable () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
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
                .padding(horizontal = GxTokens.Spacing.s20, vertical = GxTokens.Spacing.s8)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    title,
                    style = GxType.Title,
                    color = GravitTextPrimary,
                    modifier = Modifier.weight(1f)
                )
                if (!badgeText.isNullOrBlank()) {
                    Spacer(Modifier.width(GxTokens.Spacing.s8))
                    JamRolePill(text = badgeText, prominent = badgeHighlighted)
                }
            }
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(GxTokens.Spacing.s4))
                Text(subtitle, style = GxType.Footnote, color = GravitTextSecondaryAccessible)
            }
            Spacer(Modifier.height(GxTokens.Spacing.s16))
            content()
            Spacer(Modifier.height(GxTokens.Spacing.s20))
        }
    }
}

@Composable
fun JamHostLobbySheetContent(
    phase: JamUiPhase.HostingLobby,
    sessionState: JamSessionState,
    onStartWatching: () -> Unit,
    onEndJam: () -> Unit,
    onChangeVideo: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val mins = phase.remainingSec / 60
    val secs = phase.remainingSec % 60

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (sessionState.videoTitle.isNotBlank()) {
            GravitBentoCard(
                fillColor = GravitElevated,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = GxTokens.Spacing.s12)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s12),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                        ) {
                            JamRolePill(text = "HOST", prominent = true)
                            Text("Now Sharing", style = GravitMonoStyle, fontSize = 11.sp, color = GravitTextSecondaryAccessible)
                        }
                        Text(
                            sessionState.videoTitle,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = GravitTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (onChangeVideo != null) {
                        Spacer(Modifier.width(GxTokens.Spacing.s8))
                        GravitPillButton(text = "Switch", primary = false, onClick = onChangeVideo)
                    }
                }
            }
        }

        val banner = sessionState.statusBanner
        if (!banner.isNullOrBlank()) {
            GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth().padding(bottom = GxTokens.Spacing.s12)) {
                Row(
                    modifier = Modifier.padding(GxTokens.Spacing.s12),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    Icon(Icons.Default.WarningAmber, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(GxTokens.Spacing.s16))
                    Text(banner, style = GxType.Footnote.copy(fontWeight = FontWeight.Medium), color = GravitTextPrimary)
                }
            }
        }

        val bwWarn = sessionState.bandwidthWarning
        if (!bwWarn.isNullOrBlank()) {
            GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth().padding(bottom = GxTokens.Spacing.s12)) {
                Row(
                    modifier = Modifier.padding(GxTokens.Spacing.s12),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    Icon(Icons.Default.WarningAmber, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(GxTokens.Spacing.s16))
                    Text(bwWarn, style = GxType.Footnote, color = GravitTextPrimary)
                }
            }
        }

        val readyLbl = sessionState.readinessLabel
        if (!readyLbl.isNullOrBlank()) {
            GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth().padding(bottom = GxTokens.Spacing.s12)) {
                Row(
                    modifier = Modifier.padding(GxTokens.Spacing.s12),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(GxTokens.Spacing.s16), strokeWidth = GxTokens.Spacing.s4 / 2, color = GravitTextPrimary)
                    Text(readyLbl, style = GxType.Footnote, color = GravitTextSecondaryAccessible)
                }
            }
        }

        val invStatus = sessionState.inviteStatusNotice
        if (!invStatus.isNullOrBlank()) {
            GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth().padding(bottom = GxTokens.Spacing.s12)) {
                Row(
                    modifier = Modifier.padding(GxTokens.Spacing.s12),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    Icon(Icons.Default.WarningAmber, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(GxTokens.Spacing.s16))
                    Text(invStatus, style = GxType.Footnote.copy(fontWeight = FontWeight.Medium), color = GravitTextPrimary)
                }
            }
        }

        if (phase.wrongCodeNotice) {
            GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth().padding(bottom = GxTokens.Spacing.s12)) {
                Row(
                    modifier = Modifier.padding(GxTokens.Spacing.s12),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    Icon(Icons.Default.WarningAmber, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(GxTokens.Spacing.s16))
                    Text("Someone tried a wrong code", style = GxType.Footnote.copy(fontWeight = FontWeight.Medium), color = GravitTextPrimary)
                }
            }
        }

        GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(GxTokens.Spacing.s16),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = phase.formattedCode,
                    style = GravitCodeStyle,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.6.sp,
                    color = GravitTextPrimary
                )
                Spacer(Modifier.height(GxTokens.Spacing.s8))
                Text(
                    text = "Expires in %02d:%02d".format(mins, secs),
                    style = GravitMonoStyle,
                    fontSize = 12.sp,
                    color = GravitTextSecondaryAccessible
                )
                Spacer(Modifier.height(GxTokens.Spacing.s16))
                JamQrCodeCard(content = phase.deepLinkUri)
                Spacer(Modifier.height(GxTokens.Spacing.s16))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    GravitPillButton(
                        text = "Copy",
                        icon = Icons.Default.ContentCopy,
                        primary = false,
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("GX Jam Code", phase.deepLinkUri))
                            Toast.makeText(context, "Jam link copied", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.weight(1f)
                    )
                    GravitPillButton(
                        text = "Share",
                        icon = Icons.Default.Share,
                        primary = false,
                        onClick = {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, "Join my GX Jam: ${phase.formattedCode}\n${phase.deepLinkUri}")
                            }
                            context.startActivity(Intent.createChooser(intent, "Share GX Jam"))
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        Spacer(Modifier.height(GxTokens.Spacing.s16))
        GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(GxTokens.Spacing.s16)) {
                Text(
                    "Participants (${sessionState.participants.size})",
                    style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                    color = GravitTextSecondaryAccessible
                )
                Spacer(Modifier.height(GxTokens.Spacing.s8))
                sessionState.participants.forEachIndexed { idx, p ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = GxTokens.Spacing.s8),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)) {
                            GravitProfileAvatar(
                                displayName = p.displayName,
                                colorArgb = if (p.avatarColor != 0) p.avatarColor.toLong() and 0xFFFFFFFFL else 0L,
                                size = GxTokens.Size.jamAvatar
                            )
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                                Text(
                                    p.displayName,
                                    style = GxType.Subhead,
                                    color = GravitTextPrimary,
                                    fontWeight = if (p.isHost) FontWeight.SemiBold else FontWeight.Medium
                                )
                                if (p.isHost) {
                                    JamRolePill(text = "HOST", prominent = true)
                                } else if (p.catchingUp) {
                                    JamRolePill(text = "Catching up", prominent = false)
                                }
                                val isPeerSpeaking = p.id in sessionState.speakingPeerIds || (p.id == sessionState.localUid && sessionState.localVoiceSpeaking)
                                if (isPeerSpeaking && p.id !in sessionState.mutedVoicePeerIds) {
                                    JamRolePill(text = "Speaking", prominent = false)
                                }
                            }
                        }
                        Text(
                            when {
                                p.isHost -> "Host"
                                p.catchingUp -> "Catching up"
                                p.isBuffering -> "Buffering"
                                p.fileMatched -> "Synced"
                                else -> "Streaming"
                            },
                            style = GravitMonoStyle,
                            fontSize = 11.sp,
                            color = GravitTextSecondaryAccessible
                        )
                    }
                    if (idx < sessionState.participants.lastIndex) {
                        Spacer(Modifier.height(GxTokens.Spacing.s4))
                    }
                }
            }
        }

        Spacer(Modifier.height(GxTokens.Spacing.s16))
        GravitPillButton(
            text = "Open Player",
            icon = Icons.Default.PlayArrow,
            onClick = onStartWatching,
            modifier = Modifier.fillMaxWidth()
        )
        if (onChangeVideo != null) {
            Spacer(Modifier.height(GxTokens.Spacing.s8))
            GravitPillButton(
                text = "Change Video",
                primary = false,
                onClick = onChangeVideo,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(GxTokens.Spacing.s8))
        GravitPillButton(
            text = "Cancel Jam",
            primary = false,
            onClick = onEndJam,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JamJoinSheetContent(
    initialCode: String = "",
    initialDisplayName: String = "Android",
    initialRelayOnly: Boolean = false,
    onJoin: (code: String, displayName: String, relayOnly: Boolean) -> Unit,
    onCancel: () -> Unit
) {
    var cells by remember(initialCode) {
        val cleaned = extractJamCodeFromDeepLinkOrText(initialCode)
        mutableStateOf(List(12) { idx -> cleaned.getOrNull(idx)?.toString().orEmpty() })
    }
    var displayName by remember(initialDisplayName) { mutableStateOf(initialDisplayName.ifBlank { "Android" }) }
    var relayOnly by remember(initialRelayOnly) { mutableStateOf(initialRelayOnly) }
    var showScanner by remember { mutableStateOf(false) }
    val focusRequesters = remember { List(12) { FocusRequester() } }
    val codeText = cells.joinToString("")

    fun applyFullCode(cleaned: String, focusEnd: Boolean = true) {
        cells = List(12) { idx -> cleaned.getOrNull(idx)?.toString().orEmpty() }
        if (focusEnd && cleaned.isNotEmpty()) {
            focusRequesters[(cleaned.length - 1).coerceIn(0, 11)].requestFocus()
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        if (showScanner) {
            JamQrScannerBox(
                onCodeScanned = { scanned ->
                    applyFullCode(extractJamCodeFromDeepLinkOrText(scanned))
                    showScanner = false
                },
                onClose = { showScanner = false }
            )
            return
        }

        Text("Your name", style = GxType.Footnote.copy(fontWeight = FontWeight.Medium), color = GravitTextSecondaryAccessible)
        Spacer(Modifier.height(GxTokens.Spacing.s8))
        GravitTextField(
            value = displayName,
            onValueChange = { displayName = it.take(24) },
            placeholder = "Display name",
            fillColor = gravitSheetCardFill(),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(GxTokens.Spacing.s16))
        Text("12-character code", style = GxType.Footnote.copy(fontWeight = FontWeight.Medium), color = GravitTextSecondaryAccessible)
        Spacer(Modifier.height(GxTokens.Spacing.s8))

        // 12 single-character boxes in groups of 4-4-4 with auto-advance, backspace step-back, and paste support
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("join_code_groups"),
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
        ) {
            listOf(0..3, 4..7, 8..11).forEachIndexed { groupIdx, groupRange ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.testTag("join_code_group_$groupIdx")
                ) {
                    groupRange.forEach { idx ->
                        val cellChar = cells[idx]
                        BasicTextField(
                            value = cellChar,
                            onValueChange = { raw ->
                                val clean = raw.uppercase().filter { it in '0'..'9' || it in 'A'..'Z' }
                                when {
                                    raw.length > 1 && clean.isNotEmpty() -> {
                                        val prev = cells[idx]
                                        val singleNewChar = when {
                                            prev.isNotEmpty() && clean.length == 2 && clean.startsWith(prev) -> clean.drop(1)
                                            prev.isNotEmpty() && clean.length == 2 && clean.endsWith(prev) -> clean.dropLast(1)
                                            else -> null
                                        }
                                        if (singleNewChar != null) {
                                            val updated = cells.toMutableList()
                                            updated[idx] = singleNewChar
                                            cells = updated
                                            if (idx < 11) focusRequesters[idx + 1].requestFocus()
                                        } else {
                                            val payload = extractJamCodeFromDeepLinkOrText(raw)
                                            val startAt = if (payload.length >= 12) 0 else idx
                                            val updated = cells.toMutableList()
                                            payload.forEachIndexed { offset, ch ->
                                                val target = startAt + offset
                                                if (target < 12) updated[target] = ch.toString()
                                            }
                                            cells = updated
                                            val nextFocus = (startAt + payload.length).coerceIn(0, 11)
                                            focusRequesters[nextFocus].requestFocus()
                                        }
                                    }
                                    clean.length == 1 -> {
                                        val updated = cells.toMutableList()
                                        updated[idx] = clean
                                        cells = updated
                                        if (idx < 11) focusRequesters[idx + 1].requestFocus()
                                    }
                                    clean.isEmpty() -> {
                                        val updated = cells.toMutableList()
                                        updated[idx] = ""
                                        cells = updated
                                    }
                                }
                            },
                            singleLine = true,
                            textStyle = GxType.Title.copy(
                                fontFamily = GravitCodeStyle.fontFamily,
                                color = GravitTextPrimary,
                                textAlign = TextAlign.Center
                            ),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                            cursorBrush = SolidColor(GravitTextPrimary),
                            modifier = Modifier
                                .defaultMinSize(
                                    minWidth = GxTokens.Size.joinCodeBoxWidth,
                                    minHeight = GxTokens.Size.joinCodeBoxHeight
                                )
                                .width(GxTokens.Size.joinCodeBoxWidth)
                                .height(GxTokens.Size.joinCodeBoxHeight)
                                .focusRequester(focusRequesters[idx])
                                .onPreviewKeyEvent { evt ->
                                    if (evt.type == KeyEventType.KeyDown &&
                                        evt.key == Key.Backspace &&
                                        cells[idx].isEmpty() &&
                                        idx > 0
                                    ) {
                                        val updated = cells.toMutableList()
                                        updated[idx - 1] = ""
                                        cells = updated
                                        focusRequesters[idx - 1].requestFocus()
                                        true
                                    } else {
                                        false
                                    }
                                }
                                .testTag("join_code_box_$idx")
                                .semantics {
                                    contentDescription = "Code character ${idx + 1} of 12"
                                },
                            decorationBox = { innerTextField ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = GxTokens.Size.joinCodeBoxHeight)
                                        .clip(RoundedCornerShape(GxTokens.Radius.chip))
                                        .background(GravitElevated)
                                        .border(
                                            width = Dp.Hairline,
                                            color = if (cellChar.isNotEmpty()) GravitTextPrimary else GravitBorderSubtle,
                                            shape = RoundedCornerShape(GxTokens.Radius.chip)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (cellChar.isEmpty()) {
                                        Text(
                                            text = "·",
                                            style = GxType.Title.copy(
                                                fontFamily = GravitCodeStyle.fontFamily,
                                                color = GravitTextSecondaryAccessible,
                                                textAlign = TextAlign.Center
                                            )
                                        )
                                    }
                                    innerTextField()
                                }
                            }
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(GxTokens.Spacing.s12))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                .clip(RoundedCornerShape(GxTokens.Radius.card))
                .background(gravitSheetCardFill())
                .clickable { relayOnly = !relayOnly }
                .padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Hide my IP", style = GxType.Subhead.copy(fontWeight = FontWeight.Medium), color = GravitTextPrimary)
                Text("Route traffic through a server relay instead of peers", style = GxType.Caption, color = GravitTextSecondaryAccessible)
            }
            Spacer(Modifier.width(GxTokens.Spacing.s8))
            GravitMonochromeSwitch(checked = relayOnly, onCheckedChange = { relayOnly = it })
        }

        val clipContext = LocalContext.current
        Spacer(Modifier.height(GxTokens.Spacing.s16))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
        ) {
            GravitPillButton(
                text = "Paste",
                icon = Icons.Default.ContentPaste,
                primary = false,
                onClick = {
                    val cm = clipContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val pasted = cm.primaryClip?.getItemAt(0)?.coerceToText(clipContext)?.toString().orEmpty()
                    val cleaned = extractJamCodeFromDeepLinkOrText(pasted)
                    if (cleaned.isNotBlank()) {
                        applyFullCode(cleaned)
                    } else {
                        Toast.makeText(clipContext, "No Jam code found in clipboard", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.weight(1f).testTag("join_paste_button")
            )
            GravitPillButton(
                text = "Scan QR",
                icon = Icons.Default.QrCodeScanner,
                primary = false,
                onClick = { showScanner = true },
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(GxTokens.Spacing.s12))
        val codeReady = codeText.length == 12
        GravitPillButton(
            text = "Join watch party",
            onClick = { if (codeReady) onJoin(codeText, displayName, relayOnly) },
            modifier = Modifier.fillMaxWidth().alpha(if (codeReady) 1f else 0.45f).testTag("join_submit_button")
        )
        Spacer(Modifier.height(GxTokens.Spacing.s8))
        GravitPillButton(
            text = "Cancel",
            primary = false,
            onClick = onCancel,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun JamJoiningPreviewContent(
    preview: JamUiPhase.JoiningPreview,
    onWatchLocalCopy: () -> Unit,
    onWatchHostStream: (dontAskAgainOnWifi: Boolean) -> Unit,
    onChooseAnotherFile: () -> Unit,
    onCancel: () -> Unit
) {
    var streamInstead by remember(preview.matchedLocalUri) { mutableStateOf(false) }
    var dontAskWifi by remember(preview.autoStreamOnWifi) { mutableStateOf(preview.autoStreamOnWifi) }

    val posterBitmap = remember(preview.posterBytes) {
        preview.posterBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }

    val usingLocalCopy = preview.matchedLocalUri != null && !streamInstead
    val canStream = preview.streamSupported && !preview.streamLimitReached

    Column(modifier = Modifier.fillMaxWidth()) {
        GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(GxTokens.Spacing.s16), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                if (posterBitmap != null) {
                    Image(
                        bitmap = posterBitmap,
                        contentDescription = preview.movieTitle,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(GxTokens.Radius.card))
                    )
                }
                Text(
                    preview.movieTitle,
                    style = GxType.Headline,
                    color = GravitTextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8), verticalAlignment = Alignment.CenterVertically) {
                    if (preview.durationMs > 0L) {
                        Text(formatTimeMs(preview.durationMs), style = GravitMonoStyle, fontSize = 12.sp, color = GravitTextSecondaryAccessible)
                    }
                    if (preview.resolutionLabel.isNotBlank()) {
                        Text(preview.resolutionLabel, style = GravitMonoStyle, fontSize = 12.sp, color = GravitTextSecondaryAccessible)
                    }
                }
            }
        }

        Spacer(Modifier.height(GxTokens.Spacing.s12))

        if (preview.matchedLocalUri != null) {
            GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(GxTokens.Spacing.s16), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(GxTokens.Spacing.s16))
                        Text(
                            if (usingLocalCopy) "You have this movie: playing your copy (saves data)" else "Streaming from ${preview.hostName} instead",
                            style = GxType.Footnote.copy(fontWeight = FontWeight.Medium),
                            color = GravitTextPrimary
                        )
                    }
                    if (canStream) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Stream instead", style = GxType.Footnote, color = GravitTextSecondaryAccessible)
                            GravitMonochromeSwitch(
                                checked = streamInstead,
                                onCheckedChange = { streamInstead = it }
                            )
                        }
                    } else if (!preview.streamBlockedReason.isNullOrBlank()) {
                        Text(
                            preview.streamBlockedReason,
                            style = GxType.Footnote,
                            color = GravitTextSecondaryAccessible
                        )
                    }
                }
            }
            Spacer(Modifier.height(GxTokens.Spacing.s16))
        } else {
            GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(GxTokens.Spacing.s16), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                    if (preview.streamLimitReached) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(GxTokens.Spacing.s16))
                            Text(
                                "Host stream limit reached (4 guests max). Pick your own copy of the movie to join.",
                                style = GxType.Footnote,
                                color = GravitTextPrimary
                            )
                        }
                    } else if (!preview.streamSupported) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(GxTokens.Spacing.s16))
                            Text(
                                preview.streamBlockedReason
                                    ?: "Your connection is relayed, so streaming isn't available. Play your own copy instead.",
                                style = GxType.Footnote,
                                color = GravitTextPrimary
                            )
                        }
                    } else {
                        val sizeText = formatEstimatedMovieSize(preview.fileSizeBytes)
                        Text(
                            "≈ $sizeText for this movie",
                            style = GxType.Subhead.copy(fontWeight = FontWeight.Medium),
                            color = GravitTextPrimary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Don't ask again on Wi-Fi", style = GxType.Footnote, color = GravitTextSecondaryAccessible)
                            GravitMonochromeSwitch(
                                checked = dontAskWifi,
                                onCheckedChange = { dontAskWifi = it }
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(GxTokens.Spacing.s16))
        }

        if (usingLocalCopy) {
            GravitPillButton(
                text = "Watch",
                icon = Icons.Default.PlayArrow,
                onClick = onWatchLocalCopy,
                modifier = Modifier.fillMaxWidth()
            )
        } else if (canStream) {
            GravitPillButton(
                text = "Watch",
                icon = Icons.Default.PlayArrow,
                onClick = { onWatchHostStream(dontAskWifi) },
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            GravitPillButton(
                text = "Choose Local Copy",
                icon = Icons.Default.PlayArrow,
                onClick = onChooseAnotherFile,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(Modifier.height(GxTokens.Spacing.s8))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
            if (usingLocalCopy || canStream) {
                GravitPillButton(
                    text = "Choose file",
                    primary = false,
                    onClick = onChooseAnotherFile,
                    modifier = Modifier.weight(1f)
                )
            }
            GravitPillButton(
                text = "Leave Jam",
                primary = false,
                onClick = onCancel,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

private fun formatEstimatedMovieSize(bytes: Long): String {
    if (bytes <= 0L) return "unknown size"
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    if (gb >= 1.0) {
        return String.format(java.util.Locale.US, "%.1f GB", gb)
    }
    val mb = (bytes / (1024.0 * 1024.0)).coerceAtLeast(1.0)
    return String.format(java.util.Locale.US, "%.0f MB", mb)
}

@Composable
fun JamGuestVideoPickerContent(
    videos: List<VideoItem>,
    onPickVideo: (VideoItem) -> Unit,
    onPickSystemFile: () -> Unit,
    remoteStreamMeta: com.playx.player.jam.domain.StreamMetaPayload? = null,
    onStartHostStream: (() -> Unit)? = null,
    streamBlockedReason: String? = null,
    showLighterCopyOption: Boolean = false,
    onPickVideoWithOptions: ((VideoItem, Boolean) -> Unit)? = null,
    onCancel: () -> Unit
) {
    var makeLighterCopy by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        if (showLighterCopyOption) {
            GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth().padding(bottom = GxTokens.Spacing.s12)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { makeLighterCopy = !makeLighterCopy }
                        .padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s12),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Make 720p lighter copy", style = GxType.Subhead.copy(fontWeight = FontWeight.Medium), color = GravitTextPrimary)
                        Text("H.264 720p (~2.5 Mbps) for slower upload links", style = GxType.Caption, color = GravitTextSecondaryAccessible)
                    }
                    GravitMonochromeSwitch(
                        checked = makeLighterCopy,
                        onCheckedChange = { makeLighterCopy = it }
                    )
                }
            }
        }
        if (!streamBlockedReason.isNullOrBlank()) {
            GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth().padding(bottom = GxTokens.Spacing.s12)) {
                Row(
                    modifier = Modifier.padding(GxTokens.Spacing.s16),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    Icon(Icons.Default.WarningAmber, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(GxTokens.Spacing.s16))
                    Text(streamBlockedReason, style = GxType.Footnote, color = GravitTextPrimary)
                }
            }
        } else if (onStartHostStream != null && remoteStreamMeta != null) {
            val mb = String.format(java.util.Locale.US, "%.1f MB", remoteStreamMeta.fileSizeBytes / (1024f * 1024f))
            GravitPillButton(
                text = "Watch Host Stream ($mb)",
                icon = Icons.Default.PlayArrow,
                onClick = onStartHostStream,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(GxTokens.Spacing.s12))
        }
        GravitPillButton(
            text = "Browse System Files",
            primary = false,
            onClick = onPickSystemFile,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(GxTokens.Spacing.s12))
        Text("Library videos", style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold), color = GravitTextSecondaryAccessible)
        Spacer(Modifier.height(GxTokens.Spacing.s8))
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = GxTokens.Spacing.s48 * 7),
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
        ) {
            items(videos, key = { it.uri.toString() }) { v ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                        .clip(RoundedCornerShape(GxTokens.Radius.card))
                        .background(GravitElevated)
                        .clickable {
                            if (onPickVideoWithOptions != null) {
                                onPickVideoWithOptions(v, makeLighterCopy)
                            } else {
                                onPickVideo(v)
                            }
                        }
                        .padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s12),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(v.title, style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold), color = GravitTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${formatTimeMs(v.durationMs)} · ${v.folderName}", style = GxType.Caption, color = GravitTextSecondaryAccessible)
                    }
                    Icon(Icons.Default.PlayArrow, contentDescription = "Select", tint = GravitTextPrimary)
                }
            }
        }
        Spacer(Modifier.height(GxTokens.Spacing.s12))
        GravitPillButton(text = "Leave Jam", primary = false, onClick = onCancel, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun JamFileCheckContent(
    phase: JamUiPhase.FileCheckReady,
    onContinuePlayback: () -> Unit,
    onPickAnotherFile: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(GxTokens.Spacing.s16), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                Text(phase.selectedTitle, style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold), color = GravitTextPrimary)
                when (phase.matchResult) {
                    JamFileMatchResult.MATCH_EXACT -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = GravitTextPrimary)
                            Text("Exact file match · Ready to sync", style = GxType.Footnote.copy(fontWeight = FontWeight.Medium), color = GravitTextPrimary)
                        }
                    }
                    JamFileMatchResult.MISMATCH_SIMILAR_DURATION -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = GravitTextPrimary)
                            Text(
                                "Different version, may drift (±${phase.durationMismatchMs / 1000.0}s)",
                                style = GxType.Footnote.copy(fontWeight = FontWeight.Medium),
                                color = GravitTextPrimary
                            )
                        }
                    }
                    else -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                            Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = GravitTextPrimary)
                            Text("File mismatch — pick another copy of the video.", style = GxType.Footnote, color = GravitTextPrimary)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(GxTokens.Spacing.s16))
        if (phase.matchResult != JamFileMatchResult.MISMATCH_BLOCKED) {
            GravitPillButton(
                text = if (phase.matchResult == JamFileMatchResult.MATCH_EXACT) "Start Watching Together" else "Continue Anyway",
                onClick = onContinuePlayback,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(GxTokens.Spacing.s8))
        }
        GravitPillButton(
            text = "Pick Another File",
            primary = phase.matchResult == JamFileMatchResult.MISMATCH_BLOCKED,
            onClick = onPickAnotherFile,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun JamSecurityDetailsContent(
    state: JamSessionState,
    onToggleControlMode: (JamControlMode) -> Unit,
    onInviteMore: () -> Unit = {},
    onSaveFriend: (peerId: String) -> Unit = {},
    onIgnoreFriend: (peerId: String) -> Unit = {},
    onLeaveOrEnd: () -> Unit,
    onSetPeerControl: (peerId: String, allowed: Boolean) -> Unit = { _, _ -> },
    onToggleViewerVideoChange: (Boolean) -> Unit = {},
    onChangeVideo: (() -> Unit)? = null,
    onForceResync: () -> Unit = {},
    onTogglePauseOnBuffer: (Boolean) -> Unit = {},
    onTogglePlayPause: (() -> Unit)? = null,
    onSeekBy: ((Long) -> Unit)? = null,
    onChangeSpeed: ((Float) -> Unit)? = null,
    onShareSubtitles: (() -> Unit)? = null,
    onKickPeer: (peerId: String) -> Unit = {},
    onRespondReadyCheck: (Boolean) -> Unit = {},
    onForceReadyCheckStart: () -> Unit = {},
    onApplySharedSubtitle: ((com.playx.player.jam.domain.SubtitleSharePayload) -> Unit)? = null,
    onDismissSharedSubtitle: () -> Unit = {},
    initialTab: Int = 0,
    onAddQueueVideo: ((JamQueuePlaybackMode) -> Unit)? = null,
    onUpvoteQueueItem: (String) -> Unit = {},
    onRemoveQueueItem: (String) -> Unit = {},
    onSetQueueItemMode: (String, JamQueuePlaybackMode) -> Unit = { _, _ -> },
    onSetQueueAllowMembers: (Boolean) -> Unit = {},
    onStartNextQueueItem: (JamQueuePlaybackMode?) -> Unit = {},
    drawColorIdx: Int = 0,
    onSelectDrawColor: (Int) -> Unit = {},
    onClearDrawStrokes: () -> Unit = {},
    onSetVoiceOpenMic: (Boolean) -> Unit = {},
    onSetPeerVoiceMuted: (String, Boolean) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    var nextQueueMode by remember { mutableStateOf(JamQueuePlaybackMode.MODE_A) }
    var showInviteCard by remember { mutableStateOf(false) }
    var roomTitleTaps by remember { mutableIntStateOf(0) }
    var showDiagnostics by remember { mutableStateOf(BuildConfig.DEBUG) }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
        ) {
            GravitPillButton(
                text = "Room",
                primary = selectedTab == 0,
                onClick = { selectedTab = 0 },
                modifier = Modifier.weight(1f).testTag("jam_sheet_tab_room")
            )
            GravitPillButton(
                text = if (state.queue.isEmpty()) "Queue" else "Queue (${state.queue.size})",
                primary = selectedTab == 1,
                onClick = { selectedTab = 1 },
                modifier = Modifier.weight(1f).testTag("jam_sheet_tab_queue")
            )
        }

        if (selectedTab == 1) {
            JamRoomQueueTabContent(
                state = state,
                nextQueueMode = nextQueueMode,
                onSelectNextQueueMode = { nextQueueMode = it },
                onAddQueueVideo = onAddQueueVideo,
                onUpvoteQueueItem = onUpvoteQueueItem,
                onRemoveQueueItem = onRemoveQueueItem,
                onSetQueueItemMode = onSetQueueItemMode,
                onSetQueueAllowMembers = onSetQueueAllowMembers,
                onStartNextQueueItem = onStartNextQueueItem
            )
            GravitPillButton(
                text = if (state.isHost) "End Jam" else "Leave Jam",
                onClick = onLeaveOrEnd,
                modifier = Modifier.fillMaxWidth()
            )
            return@Column
        }
        val banner = state.statusBanner
        if (!banner.isNullOrBlank()) {
            GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(GxTokens.Spacing.s12),
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.WarningAmber, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(GxTokens.Spacing.s16))
                    Text(banner, style = GxType.Footnote.copy(fontWeight = FontWeight.Medium), color = GravitTextPrimary)
                }
            }
        }

        val invNotice = state.inviteStatusNotice
        if (!invNotice.isNullOrBlank()) {
            GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(GxTokens.Spacing.s12), horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.WarningAmber, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(GxTokens.Spacing.s16))
                    Text(invNotice, style = GxType.Footnote, color = GravitTextPrimary)
                }
            }
        }

        // Live Room Playback & Quick Controls Card (highlighted surface when Host)
        GravitBentoCard(
            fillColor = if (state.isHost) GravitElevated else gravitSheetCardFill(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(GxTokens.Spacing.s16), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                        ) {
                            JamRolePill(text = if (state.isHost) "HOST" else "SYNCED", prominent = state.isHost)
                            Text("Now Playing", style = GravitMonoStyle, fontSize = 11.sp, color = GravitTextSecondaryAccessible)
                        }
                        Text(
                            state.videoTitle.ifBlank { "Current Jam Video" },
                            style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                            color = GravitTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                roomTitleTaps++
                                if (roomTitleTaps >= 5) {
                                    roomTitleTaps = 0
                                    showDiagnostics = !showDiagnostics
                                }
                            }
                        )
                        val stateWord = when {
                            !state.waitingForName.isNullOrBlank() -> "Buffering"
                            state.roomPlaying -> "Playing"
                            else -> "Paused"
                        }
                        val posText = formatTimeMs(state.roomPositionMs.coerceAtLeast(0L))
                        val durText = if (state.videoDurationMs > 0L) " / ${formatTimeMs(state.videoDurationMs)}" else ""
                        val rateText = "%.2f×".format(state.roomRate).replace(".00×", "×")
                        val netText = if (state.isHost) {
                            "$stateWord · $posText$durText · $rateText"
                        } else if (state.clockSynced) {
                            "$stateWord · $posText$durText · $rateText · ${state.driftMs}ms"
                        } else {
                            "$stateWord · $posText$durText · Syncing clock…"
                        }
                        Text(netText, style = GravitMonoStyle, fontSize = 11.5.sp, color = GravitTextSecondaryAccessible)
                    }
                    Spacer(Modifier.width(GxTokens.Spacing.s8))
                    GravitPillButton(
                        text = if (state.isHost) "Pulse" else "Sync Now",
                        primary = !state.isHost && kotlin.math.abs(state.driftMs) > 250L,
                        onClick = onForceResync
                    )
                }

                if (state.videoDurationMs > 0L) {
                    val frac = (state.roomPositionMs.toFloat() / state.videoDurationMs.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { frac },
                        color = GravitTextPrimary,
                        trackColor = GravitTrackNeutral,
                        strokeCap = StrokeCap.Round,
                        modifier = Modifier.fillMaxWidth().height(GxTokens.Spacing.s4)
                    )
                }

                if (state.canControlPlayback && onTogglePlayPause != null) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                        if (onSeekBy != null) {
                            GravitPillButton(text = "-10s", primary = false, onClick = { onSeekBy(-10_000L) })
                        }
                        GravitPillButton(
                            text = if (state.roomPlaying) "Pause" else "Play",
                            primary = true,
                            onClick = onTogglePlayPause,
                            modifier = Modifier.weight(1f)
                        )
                        if (onSeekBy != null) {
                            GravitPillButton(text = "+10s", primary = false, onClick = { onSeekBy(10_000L) })
                        }
                    }
                    if (onChangeSpeed != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                        ) {
                            listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { sp ->
                                val active = kotlin.math.abs(state.roomRate - sp) < 0.03f
                                val lbl = if (sp == 1.0f || sp == 2.0f) "${sp.toInt()}×" else "${sp}×"
                                GravitPillButton(
                                    text = lbl,
                                    primary = active,
                                    onClick = { onChangeSpeed(sp) }
                                )
                            }
                        }
                    }
                }
                if (state.isHost && !state.roomPlaying) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("jam_sheet_draw_controls"),
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Draw on pause",
                            style = GxType.Footnote,
                            color = GravitTextSecondaryAccessible,
                            modifier = Modifier.weight(1f)
                        )
                        listOf("Red", "Blue", "Green").forEachIndexed { idx, label ->
                            val swatch = JAM_DRAW_COLORS[idx]
                            val selected = drawColorIdx == idx
                            Box(
                                modifier = Modifier
                                    .size(GxTokens.Size.touchTargetAndroid)
                                    .clip(CircleShape)
                                    .border(
                                        width = if (selected) GxTokens.Spacing.s2 else GxTokens.Spacing.hairline,
                                        color = if (selected) GravitTextPrimary else swatch.copy(alpha = 0.6f),
                                        shape = CircleShape
                                    )
                                    .padding(GxTokens.Spacing.s8)
                                    .clip(CircleShape)
                                    .background(swatch)
                                    .clickable { onSelectDrawColor(idx) }
                                    .testTag("jam_draw_color_$idx")
                            ) {
                                Spacer(Modifier.size(GxTokens.Spacing.none))
                            }
                        }
                        if (state.drawStrokes.isNotEmpty()) {
                            GravitPillButton(
                                text = "Clear",
                                primary = false,
                                onClick = onClearDrawStrokes,
                                modifier = Modifier.testTag("jam_draw_clear_button")
                            )
                        }
                    }
                }
            }
        }

        GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(GxTokens.Spacing.s16), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                Text("Verified connection", style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold), color = GravitTextSecondaryAccessible)
                val connLabel = state.connectionLabel.ifBlank {
                    when (state.connectionKind) {
                        JamConnectionKind.DIRECT -> "Direct Peer-to-Peer (XChaCha20-Poly1305)"
                        JamConnectionKind.TURN -> if (state.relayOnly) {
                            "Your connection is relayed (Hide my IP)"
                        } else {
                            "Your connection is relayed (XChaCha20-Poly1305)"
                        }
                        JamConnectionKind.RELAY -> "Your connection is relayed (XChaCha20-Poly1305)"
                    }
                }
                Text(connLabel, style = GxType.Footnote.copy(fontWeight = FontWeight.Medium), color = GravitTextPrimary)
                if (state.safetyWords.isNotEmpty()) {
                    Text(
                        "Safety words: ${state.safetyWords.joinToString(" · ")}",
                        style = GravitMonoStyle,
                        fontSize = 12.5.sp,
                        color = GravitTextPrimary
                    )
                }
                Text(
                    "Drift: ${state.driftMs} ms  ·  RTT: ${state.rttMs} ms",
                    style = GravitMonoStyle,
                    fontSize = 11.5.sp,
                    color = GravitTextSecondaryAccessible
                )
            }
        }

        if (state.isHost) {
            GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(GxTokens.Spacing.s16), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                    Text("Playback control", style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold), color = GravitTextSecondaryAccessible)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                        GravitPillButton(
                            text = "Everyone",
                            primary = state.controlMode == JamControlMode.EVERYONE,
                            onClick = { onToggleControlMode(JamControlMode.EVERYONE) },
                            modifier = Modifier.weight(1f)
                        )
                        GravitPillButton(
                            text = "Only Host",
                            primary = state.controlMode == JamControlMode.HOST_ONLY,
                            onClick = { onToggleControlMode(JamControlMode.HOST_ONLY) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = GxTokens.Spacing.s4),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Auto-pause when someone buffers",
                            style = GxType.Caption,
                            color = GravitTextSecondaryAccessible,
                            modifier = Modifier.weight(1f)
                        )
                        GravitPillButton(
                            text = if (state.pauseOnBuffer) "Enabled" else "Off",
                            primary = state.pauseOnBuffer,
                            onClick = { onTogglePauseOnBuffer(!state.pauseOnBuffer) }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = GxTokens.Spacing.s4),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Allow viewers with control to change video",
                            style = GxType.Caption,
                            color = GravitTextSecondaryAccessible,
                            modifier = Modifier.weight(1f)
                        )
                        GravitPillButton(
                            text = if (state.allowViewerVideoChange) "Allowed" else "Host Only",
                            primary = state.allowViewerVideoChange,
                            onClick = { onToggleViewerVideoChange(!state.allowViewerVideoChange) }
                        )
                    }
                }
            }

            if (state.participants.size < 8) {
                GravitPillButton(
                    text = if (showInviteCard) "Refresh Invite Code" else "Invite More (${state.participants.size}/8)",
                    primary = false,
                    onClick = {
                        showInviteCard = true
                        onInviteMore()
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                val invite = state.activeInvite
                if (showInviteCard && invite != null) {
                    val mins = invite.remainingSec / 60
                    val secs = invite.remainingSec % 60
                    GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(GxTokens.Spacing.s16),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                        ) {
                            Text("Invite more · up to 8 people", style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold), color = GravitTextSecondaryAccessible)
                            Text(
                                text = invite.formattedCode,
                                style = GravitCodeStyle,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = GravitTextPrimary
                            )
                            Text(
                                text = "Expires in %02d:%02d".format(mins, secs),
                                style = GravitMonoStyle,
                                fontSize = 11.5.sp,
                                color = GravitTextSecondaryAccessible
                            )
                            JamQrCodeCard(content = invite.deepLinkUri)
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                                GravitPillButton(
                                    text = "Copy",
                                    icon = Icons.Default.ContentCopy,
                                    primary = false,
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("GX Jam Code", invite.deepLinkUri))
                                        Toast.makeText(context, "Jam link copied", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                GravitPillButton(
                                    text = "Share",
                                    icon = Icons.Default.Share,
                                    primary = false,
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, "Join my GX Jam: ${invite.formattedCode}\n${invite.deepLinkUri}")
                                        }
                                        context.startActivity(Intent.createChooser(intent, "Share GX Jam"))
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }

        val rc = state.readyCheck
        if (rc != null) {
            GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth().testTag("jam_ready_check_sheet_card")) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(GxTokens.Spacing.s16),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)) {
                        Text(
                            text = "Ready? (${rc.readyCount}/${rc.totalCount})",
                            style = GxType.Headline,
                            color = GravitTextPrimary
                        )
                        val hint = if (rc.canForceStart) {
                            "You can start playback now."
                        } else {
                            "Force start in ${rc.remainingWaitSec} s"
                        }
                        Text(hint, style = GxType.Footnote, color = GravitTextSecondaryAccessible)
                    }
                    Spacer(Modifier.width(GxTokens.Spacing.s8))
                    if (state.isHost) {
                        GravitPillButton(
                            text = "Start",
                            primary = rc.canForceStart,
                            onClick = { if (rc.canForceStart) onForceReadyCheckStart() },
                            modifier = if (rc.canForceStart) Modifier else Modifier.alpha(0.5f)
                        )
                    } else {
                        GravitPillButton(
                            text = if (rc.localReady) "Ready ✓" else "Ready",
                            primary = !rc.localReady,
                            onClick = { onRespondReadyCheck(!rc.localReady) }
                        )
                    }
                }
            }
        }

        val sharedSub = state.sharedSubtitleOffer
        if (sharedSub != null && onApplySharedSubtitle != null) {
            GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth().testTag("jam_shared_subtitle_offer")) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(GxTokens.Spacing.s16),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)) {
                        Text(
                            text = "Shared subtitle",
                            style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                            color = GravitTextPrimary
                        )
                        Text(
                            text = sharedSub.fileName,
                            style = GxType.Caption,
                            color = GravitTextSecondaryAccessible,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                        GravitPillButton(
                            text = "Dismiss",
                            primary = false,
                            onClick = onDismissSharedSubtitle
                        )
                        GravitPillButton(
                            text = "Use",
                            primary = true,
                            onClick = { onApplySharedSubtitle(sharedSub) }
                        )
                    }
                }
            }
        }

        val diag = state.diagnostics
        if (showDiagnostics && diag != null) {
            JamDiagnosticsCard(diagnostics = diag)
        }

        GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth().testTag("jam_voice_card")) {
            Column(modifier = Modifier.padding(GxTokens.Spacing.s16), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                Text(
                    text = "Voice chat",
                    style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                    color = GravitTextSecondaryAccessible
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                    GravitPillButton(
                        text = "Push-to-talk",
                        primary = !state.voiceOpenMic,
                        onClick = { onSetVoiceOpenMic(false) },
                        modifier = Modifier.weight(1f).testTag("jam_voice_ptt_button")
                    )
                    GravitPillButton(
                        text = "Open mic",
                        primary = state.voiceOpenMic,
                        onClick = { onSetVoiceOpenMic(true) },
                        modifier = Modifier.weight(1f).testTag("jam_voice_open_mic_button")
                    )
                }
            }
        }

        GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(GxTokens.Spacing.s16)) {
                Text("Participants (${state.participants.size}/8)", style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold), color = GravitTextSecondaryAccessible)
                Spacer(Modifier.height(GxTokens.Spacing.s8))
                state.participants.forEach { p ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = GxTokens.Spacing.s4),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                                Text(
                                    p.displayName,
                                    style = GxType.Subhead,
                                    fontWeight = if (p.isHost) FontWeight.SemiBold else FontWeight.Medium,
                                    color = GravitTextPrimary
                                )
                                if (p.isHost) {
                                    JamRolePill(text = "HOST", prominent = true)
                                } else if (p.catchingUp) {
                                    JamRolePill(text = "Catching up", prominent = false)
                                }
                                val isPeerSpeaking = p.id in state.speakingPeerIds || (p.id == state.localUid && state.localVoiceSpeaking)
                                if (isPeerSpeaking && p.id !in state.mutedVoicePeerIds) {
                                    JamRolePill(text = "Speaking", prominent = false)
                                }
                            }
                            Text(
                                when {
                                    p.isHost -> "Room Host"
                                    p.catchingUp -> "Catching up"
                                    p.isBuffering -> "Buffering…"
                                    p.canControl && state.controlMode == JamControlMode.HOST_ONLY -> "Controller"
                                    p.fileMatched -> "Synced"
                                    else -> "Streaming"
                                },
                                style = GravitMonoStyle,
                                fontSize = 11.sp,
                                color = GravitTextSecondaryAccessible
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (state.isHost && !p.isHost && state.controlMode == JamControlMode.HOST_ONLY) {
                                GravitPillButton(
                                    text = if (p.canControl) "Control ✓" else "Allow",
                                    primary = p.canControl,
                                    onClick = { onSetPeerControl(p.id, !p.canControl) }
                                )
                            }
                            val isRemote = if (state.localUid.isNotBlank()) p.id != state.localUid else p.isHost != state.isHost
                            if (isRemote) {
                                val isVoiceMuted = p.id in state.mutedVoicePeerIds
                                GravitPillButton(
                                    text = if (isVoiceMuted) "Unmute" else "Mute",
                                    primary = isVoiceMuted,
                                    onClick = { onSetPeerVoiceMuted(p.id, !isVoiceMuted) },
                                    modifier = Modifier.testTag("jam_peer_mute_${p.id}")
                                )
                            }
                            if (isRemote && p.edPubHex.isNotBlank()) {
                                when (p.friendSaveState) {
                                    FriendSaveState.NONE -> {
                                        GravitPillButton(
                                            text = "+ Add",
                                            primary = false,
                                            onClick = { onSaveFriend(p.id) }
                                        )
                                    }
                                    FriendSaveState.LOCAL_REQUESTED -> {
                                        GravitPillButton(
                                            text = "Pending…",
                                            primary = false,
                                            onClick = {}
                                        )
                                    }
                                    FriendSaveState.PEER_REQUESTED -> {
                                        Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                                            GravitPillButton(
                                                text = "Accept",
                                                primary = true,
                                                onClick = { onSaveFriend(p.id) }
                                            )
                                            GravitPillButton(
                                                text = "Ignore",
                                                primary = false,
                                                onClick = { onIgnoreFriend(p.id) }
                                            )
                                        }
                                    }
                                    FriendSaveState.MUTUAL_SAVED -> {
                                        GravitPillButton(
                                            text = "✓ Friend",
                                            primary = false,
                                            onClick = {}
                                        )
                                    }
                                }
                            }
                            if (state.isHost && !p.isHost) {
                                IconButton(
                                    onClick = { onKickPeer(p.id) },
                                    modifier = Modifier
                                        .defaultMinSize(
                                            minWidth = GxTokens.Size.touchTargetAndroid,
                                            minHeight = GxTokens.Size.touchTargetAndroid
                                        )
                                        .clip(CircleShape)
                                        .background(GravitElevated)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Remove participant",
                                        tint = GravitTextSecondaryAccessible,
                                        modifier = Modifier.size(GxTokens.Spacing.s16)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if ((state.canChangeVideo && onChangeVideo != null) || onShareSubtitles != null) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                if (state.canChangeVideo && onChangeVideo != null) {
                    GravitPillButton(
                        text = "Switch Video",
                        primary = false,
                        onClick = onChangeVideo,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (onShareSubtitles != null) {
                    GravitPillButton(
                        text = "Share Subtitles",
                        primary = false,
                        onClick = onShareSubtitles,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        GravitPillButton(
            text = if (state.isHost) "End Jam" else "Leave Jam",
            onClick = onLeaveOrEnd,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun JamRoomQueueTabContent(
    state: JamSessionState,
    nextQueueMode: JamQueuePlaybackMode,
    onSelectNextQueueMode: (JamQueuePlaybackMode) -> Unit,
    onAddQueueVideo: ((JamQueuePlaybackMode) -> Unit)?,
    onUpvoteQueueItem: (String) -> Unit,
    onRemoveQueueItem: (String) -> Unit,
    onSetQueueItemMode: (String, JamQueuePlaybackMode) -> Unit,
    onSetQueueAllowMembers: (Boolean) -> Unit,
    onStartNextQueueItem: (JamQueuePlaybackMode?) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("jam_queue_tab"),
        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
    ) {
        if (state.isHost) {
            GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(GxTokens.Spacing.s16),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Allow all members to add",
                        style = GxType.Subhead,
                        color = GravitTextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    GravitPillButton(
                        text = if (state.queueAllowMembers) "Anyone" else "Allowed Only",
                        primary = state.queueAllowMembers,
                        onClick = { onSetQueueAllowMembers(!state.queueAllowMembers) },
                        modifier = Modifier.testTag("jam_queue_permission_toggle")
                    )
                }
            }
        }

        if (state.localCanAddQueue && onAddQueueVideo != null) {
            GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(GxTokens.Spacing.s16),
                    verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                    ) {
                        GravitPillButton(
                            text = "Mode A (Local)",
                            primary = nextQueueMode == JamQueuePlaybackMode.MODE_A,
                            onClick = { onSelectNextQueueMode(JamQueuePlaybackMode.MODE_A) },
                            modifier = Modifier.weight(1f)
                        )
                        GravitPillButton(
                            text = "Mode B (Stream)",
                            primary = nextQueueMode == JamQueuePlaybackMode.MODE_B,
                            onClick = { onSelectNextQueueMode(JamQueuePlaybackMode.MODE_B) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    GravitPillButton(
                        text = "Add video to queue",
                        primary = true,
                        onClick = { onAddQueueVideo(nextQueueMode) },
                        modifier = Modifier.fillMaxWidth().testTag("jam_queue_add_button")
                    )
                }
            }
        }

        if (state.queue.isEmpty()) {
            GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = if (state.localCanAddQueue) {
                        "Queue is empty. Add a video or let friends upvote what plays next."
                    } else {
                        "Queue is empty. You can upvote videos once added."
                    },
                    style = GxType.Footnote,
                    color = GravitTextSecondaryAccessible,
                    modifier = Modifier.padding(GxTokens.Spacing.s16)
                )
            }
        } else {
            state.queue.forEachIndexed { idx, item: SharedQueueItem ->
                val hasVoted = state.localUid.isNotBlank() && item.voterIds.contains(state.localUid)
                GravitBentoCard(
                    fillColor = if (idx == 0) GravitElevated else gravitSheetCardFill(),
                    modifier = Modifier.fillMaxWidth().testTag("jam_queue_item_${item.itemId}")
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(GxTokens.Spacing.s16),
                        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (idx == 0) "Up next · ${item.title}" else item.title,
                                    style = GxType.Headline,
                                    color = GravitTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Added by ${item.addedByName.ifBlank { "Member" }} · ${if (item.playbackMode == JamQueuePlaybackMode.MODE_B) "Mode B" else "Mode A"}",
                                    style = GxType.Footnote,
                                    color = GravitTextSecondaryAccessible
                                )
                            }
                            Spacer(Modifier.width(GxTokens.Spacing.s8))
                            GravitPillButton(
                                text = "▲ ${item.voterIds.size}",
                                primary = hasVoted,
                                onClick = { onUpvoteQueueItem(item.itemId) },
                                modifier = Modifier.testTag("jam_queue_upvote_${item.itemId}")
                            )
                        }
                        if (state.isHost || state.localCanAddQueue) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                            ) {
                                GravitPillButton(
                                    text = "Mode A",
                                    primary = item.playbackMode == JamQueuePlaybackMode.MODE_A,
                                    onClick = { onSetQueueItemMode(item.itemId, JamQueuePlaybackMode.MODE_A) },
                                    modifier = Modifier.weight(1f)
                                )
                                GravitPillButton(
                                    text = "Mode B",
                                    primary = item.playbackMode == JamQueuePlaybackMode.MODE_B,
                                    onClick = { onSetQueueItemMode(item.itemId, JamQueuePlaybackMode.MODE_B) },
                                    modifier = Modifier.weight(1f)
                                )
                                if (state.isHost && idx == 0) {
                                    GravitPillButton(
                                        text = "Play",
                                        primary = true,
                                        onClick = { onStartNextQueueItem(item.playbackMode) },
                                        modifier = Modifier.weight(1f).testTag("jam_queue_play_next")
                                    )
                                } else if (state.isHost || item.addedById == state.localUid) {
                                    GravitPillButton(
                                        text = "Remove",
                                        primary = false,
                                        onClick = { onRemoveQueueItem(item.itemId) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun JamDiagnosticsCard(
    diagnostics: JamDiagnosticsUi,
    modifier: Modifier = Modifier
) {
    GravitBentoCard(
        fillColor = gravitSheetCardFill(),
        modifier = modifier
            .fillMaxWidth()
            .testTag("jam_diagnostics_card")
    ) {
        Column(
            modifier = Modifier.padding(GxTokens.Spacing.s16),
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
        ) {
            Text(
                text = "Diagnostics",
                style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                color = GravitTextPrimary
            )
            Text(
                text = "Path: ${diagnostics.pathType} · RTT: ${diagnostics.rttMs} ms",
                style = GravitMonoStyle,
                fontSize = 11.5.sp,
                color = GravitTextSecondaryAccessible
            )
            Text(
                text = "Clock offset: ${diagnostics.clockOffsetMs} ms · Drift: ${diagnostics.currentDriftMs} ms",
                style = GravitMonoStyle,
                fontSize = 11.5.sp,
                color = GravitTextSecondaryAccessible
            )
            Text(
                text = "Bytes in: ${diagnostics.bytesIn} · Bytes out: ${diagnostics.bytesOut}",
                style = GravitMonoStyle,
                fontSize = 11.5.sp,
                color = GravitTextSecondaryAccessible
            )
            Text(
                text = "Last corrections:",
                style = GxType.Caption.copy(fontWeight = FontWeight.Medium),
                color = GravitTextPrimary,
                modifier = Modifier.padding(top = GxTokens.Spacing.s4)
            )
            val entries = diagnostics.lastCorrections.takeLast(10)
            if (entries.isEmpty()) {
                Text(
                    text = "None yet",
                    style = GravitMonoStyle,
                    fontSize = 11.sp,
                    color = GravitTextSecondaryAccessible
                )
            } else {
                entries.forEach { entry ->
                    Text(
                        text = entry,
                        style = GravitMonoStyle,
                        fontSize = 11.sp,
                        color = GravitTextSecondaryAccessible
                    )
                }
            }
        }
    }
}

@Composable
fun JamProgressContent(label: String, onCancel: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = GxTokens.Spacing.s12),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s16)
    ) {
        CircularProgressIndicator(color = GravitTextPrimary, strokeWidth = GxTokens.Spacing.s4 / 2, modifier = Modifier.size(GxTokens.Spacing.s32))
        Text(label, style = GxType.Subhead, color = GravitTextSecondaryAccessible, textAlign = TextAlign.Center)
        GravitPillButton(text = "Cancel", primary = false, onClick = onCancel, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun JamErrorContent(
    error: JamUiPhase.Error,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)) {
        GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.padding(GxTokens.Spacing.s16), horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = GravitTextPrimary)
                Text(error.message, style = GxType.Subhead, color = GravitTextPrimary)
            }
        }
        if (error.kind == JamErrorKind.WRONG_CODE || error.kind == JamErrorKind.CONNECTION_LOST) {
            GravitPillButton(
                text = if (error.kind == JamErrorKind.CONNECTION_LOST) "Rejoin" else "Try Another Code",
                onClick = onRetry,
                modifier = Modifier.fillMaxWidth()
            )
        } else if (error.kind == JamErrorKind.PERMISSION_DENIED) {
            GravitPillButton(
                text = "Open App Settings",
                onClick = {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
        GravitPillButton(text = "Close", primary = false, onClick = onDismiss, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun JamStartFromMovieSheetContent(
    movieTitle: String,
    friends: List<FriendEntity>,
    onStartWithCode: (makeLighterCopy: Boolean) -> Unit,
    onInviteFriends: (List<FriendEntity>, makeLighterCopy: Boolean) -> Unit,
    onCancel: () -> Unit,
    movieDurationMs: Long = 0L,
    movieResolution: String = "",
    initialDisplayName: String = "",
    initialRelayOnly: Boolean = false,
    onJoinRoom: ((code: String, displayName: String, relayOnly: Boolean) -> Unit)? = null
) {
    val context = LocalContext.current
    val activeFriends = remember(friends) { friends.filter { !it.blocked } }
    var selectedIds by remember(activeFriends) { mutableStateOf(emptySet<String>()) }
    var makeLighterCopy by remember { mutableStateOf(false) }
    var showJoinBox by remember { mutableStateOf(false) }
    var joinCode by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)) {
        // Highlighted Host Hero Card
        GravitBentoCard(
            fillColor = GravitElevated,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(GxTokens.Spacing.s16), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    JamRolePill(text = "HOST THIS VIDEO", prominent = true)
                    val meta = buildList {
                        if (movieDurationMs > 0L) add(formatTimeMs(movieDurationMs))
                        if (movieResolution.isNotBlank() && movieResolution != "Auto") add(movieResolution)
                    }.joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(meta, style = GravitMonoStyle, fontSize = 11.sp, color = GravitTextSecondaryAccessible)
                    }
                }
                Text(
                    text = movieTitle,
                    style = GxType.Headline,
                    color = GravitTextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                            .clip(CircleShape)
                            .background(if (makeLighterCopy) GravitPillFill else GravitTitanium)
                            .clickable { makeLighterCopy = !makeLighterCopy }
                            .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s8),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (makeLighterCopy) "720p Light Copy ✓" else "Original Quality",
                            style = GxType.Caption,
                            color = if (makeLighterCopy) GravitPillText else GravitTextPrimary
                        )
                    }
                    Text(
                        text = if (makeLighterCopy) "~2.5 Mbps H.264" else "Stream up to 4K",
                        style = GravitMonoStyle,
                        fontSize = 11.sp,
                        color = GravitTextSecondaryAccessible
                    )
                }
                GravitPillButton(
                    text = "Start Hosting · Create Code",
                    icon = Icons.Default.PlayArrow,
                    onClick = { onStartWithCode(makeLighterCopy) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        if (activeFriends.isNotEmpty()) {
            GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(GxTokens.Spacing.s16), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                    Text(
                        "Quick invite friends (up to 7)",
                        style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                        color = GravitTextSecondaryAccessible
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                        activeFriends.take(8).forEach { f ->
                            val selected = f.friendId in selectedIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                                    .clip(RoundedCornerShape(GxTokens.Radius.card))
                                    .background(if (selected) GravitPillFill else GravitTitanium)
                                    .clickable {
                                        selectedIds = if (selected) {
                                            selectedIds - f.friendId
                                        } else if (selectedIds.size < 7) {
                                            selectedIds + f.friendId
                                        } else {
                                            selectedIds
                                        }
                                    }
                                    .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s12),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    f.displayName,
                                    style = GxType.Subhead.copy(fontWeight = FontWeight.Medium),
                                    color = if (selected) GravitPillText else GravitTextPrimary
                                )
                                Text(
                                    if (selected) "✓" else "+",
                                    style = GxType.Subhead.copy(fontWeight = FontWeight.Bold),
                                    color = if (selected) GravitPillText else GravitTextSecondaryAccessible
                                )
                            }
                        }
                    }
                    GravitPillButton(
                        text = if (selectedIds.isEmpty()) "Select friends to invite" else "Invite ${selectedIds.size} Friend(s)",
                        primary = selectedIds.isNotEmpty(),
                        onClick = {
                            val chosen = activeFriends.filter { it.friendId in selectedIds }
                            if (chosen.isNotEmpty()) onInviteFriends(chosen, makeLighterCopy)
                        },
                        modifier = Modifier.fillMaxWidth().alpha(if (selectedIds.isEmpty()) 0.45f else 1f)
                    )
                }
            }
        }

        if (onJoinRoom != null) {
            GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(GxTokens.Spacing.s16), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                            .clickable { showJoinBox = !showJoinBox },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Or join a friend's room", style = GxType.Footnote.copy(fontWeight = FontWeight.Medium), color = GravitTextSecondaryAccessible)
                        Text(
                            if (showJoinBox) "Hide" else "Enter Code",
                            style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                            color = GravitTextPrimary
                        )
                    }
                    if (showJoinBox) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8), verticalAlignment = Alignment.CenterVertically) {
                            GravitTextField(
                                value = joinCode,
                                onValueChange = { joinCode = extractJamCodeFromDeepLinkOrText(it) },
                                placeholder = "4821K7P2QM9X",
                                fillColor = GravitTitanium,
                                modifier = Modifier.weight(1f)
                            )
                            GravitPillButton(
                                text = "Paste",
                                primary = false,
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    val pasted = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                    val cleaned = extractJamCodeFromDeepLinkOrText(pasted)
                                    if (cleaned.isNotBlank()) joinCode = cleaned
                                }
                            )
                        }
                        val ready = joinCode.length == 12
                        GravitPillButton(
                            text = "Join Room",
                            primary = ready,
                            onClick = { if (ready) onJoinRoom(joinCode, initialDisplayName, initialRelayOnly) },
                            modifier = Modifier.fillMaxWidth().alpha(if (ready) 1f else 0.45f)
                        )
                    }
                }
            }
        }

        GravitPillButton(text = "Cancel", primary = false, onClick = onCancel, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun JamEndOfJamSummaryContent(
    summary: JamSessionSummary,
    onAcceptFriend: (JamParticipant) -> Unit,
    onDone: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)) {
        Text(
            summary.endReason,
            style = GxType.Footnote,
            color = GravitTextSecondaryAccessible
        )
        GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(GxTokens.Spacing.s16), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                Text(
                    "People in this Jam",
                    style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                    color = GravitTextSecondaryAccessible
                )
                summary.participants.forEachIndexed { idx, p ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = GxTokens.Spacing.s4),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)) {
                            GravitProfileAvatar(
                                displayName = p.displayName,
                                colorArgb = if (p.avatarColor != 0) p.avatarColor.toLong() and 0xFFFFFFFFL else 0L,
                                size = GxTokens.Size.jamAvatar
                            )
                            Text(p.displayName, style = GxType.Subhead.copy(fontWeight = FontWeight.Medium), color = GravitTextPrimary)
                        }
                        when (p.friendSaveState) {
                            FriendSaveState.MUTUAL_SAVED -> {
                                Text("✓ Saved", style = GravitMonoStyle, fontSize = 11.sp, color = GravitTextPrimary)
                            }
                            FriendSaveState.PEER_REQUESTED -> {
                                GravitPillButton(text = "+ Accept", primary = true, onClick = { onAcceptFriend(p) })
                            }
                            FriendSaveState.LOCAL_REQUESTED -> {
                                Text("Request sent", style = GravitMonoStyle, fontSize = 11.sp, color = GravitTextSecondaryAccessible)
                            }
                            FriendSaveState.NONE -> {
                                Text("Not saved", style = GravitMonoStyle, fontSize = 11.sp, color = GravitTextSecondaryAccessible)
                            }
                        }
                    }
                    if (idx < summary.participants.lastIndex) {
                        Spacer(Modifier.height(GxTokens.Spacing.s4))
                    }
                }
            }
        }
        GravitPillButton(text = "Done", onClick = onDone, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun JamTranscodingProgressContent(
    movieTitle: String,
    progressPercent: Int,
    onCancel: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = GxTokens.Spacing.s8),
        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s16)
    ) {
        GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(GxTokens.Spacing.s16), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)) {
                Text(
                    text = movieTitle,
                    style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                    color = GravitTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Encoding 720p (~2.5 Mbps) · $progressPercent%",
                    style = GravitMonoStyle,
                    fontSize = 12.sp,
                    color = GravitTextSecondaryAccessible
                )
                LinearProgressIndicator(
                    progress = { (progressPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(GxTokens.Spacing.s8),
                    color = GravitTextPrimary,
                    trackColor = GravitTrackNeutral,
                    strokeCap = StrokeCap.Round
                )
            }
        }
        GravitPillButton(
            text = "Cancel",
            primary = false,
            onClick = onCancel,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
