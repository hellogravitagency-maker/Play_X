package com.playx.player.jam.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.playx.player.jam.domain.FriendSaveState
import com.playx.player.jam.domain.JamConnectionKind
import com.playx.player.jam.domain.JamControlMode
import com.playx.player.jam.domain.JamFileMatchResult
import com.playx.player.jam.domain.JamSessionState
import com.playx.player.jam.net.JamErrorKind
import com.playx.player.jam.net.JamUiPhase
import com.playx.player.model.VideoItem
import com.playx.player.ui.components.AppleSheetDragHandle
import com.playx.player.ui.components.GravitBentoCard
import com.playx.player.ui.components.GravitMonochromeSwitch
import com.playx.player.ui.components.GravitPillButton
import com.playx.player.ui.components.formatTimeMs
import com.playx.player.ui.theme.GravitBorder
import com.playx.player.ui.theme.GravitBorderSubtle
import com.playx.player.ui.theme.GravitElevated
import com.playx.player.ui.theme.GravitMonoStyle
import com.playx.player.ui.theme.GravitPillFill
import com.playx.player.ui.theme.GravitPillText
import com.playx.player.ui.theme.GravitScrim
import com.playx.player.ui.theme.GravitTextMuted
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondary
import com.playx.player.ui.theme.GravitTitanium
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
fun HomeJamSectionCard(
    onStartJam: () -> Unit,
    onJoinJam: () -> Unit,
    onOpenFriends: () -> Unit,
    modifier: Modifier = Modifier
) {
    GravitBentoCard(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("GX JAM · E2EE WATCH TOGETHER", style = GravitMonoStyle, fontSize = 10.sp, color = GravitTextMuted)
                    Spacer(Modifier.height(2.dp))
                    Text("Watch local videos in sync", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = GravitTextPrimary)
                }
                Icon(Icons.Default.Lock, contentDescription = "End-to-end encrypted", tint = GravitTextSecondary, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GravitPillButton(
                    text = "Start",
                    onClick = onStartJam,
                    modifier = Modifier.weight(1f)
                )
                GravitPillButton(
                    text = "Join",
                    primary = false,
                    onClick = onJoinJam,
                    modifier = Modifier.weight(1f)
                )
                GravitPillButton(
                    text = "Friends",
                    primary = false,
                    onClick = onOpenFriends,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JamModalSheet(
    title: String,
    subtitle: String,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = GravitVoid,
        contentColor = GravitTextPrimary,
        scrimColor = GravitScrim,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        contentWindowInsets = { WindowInsets.safeDrawing },
        dragHandle = { AppleSheetDragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 6.dp)
        ) {
            Text("GX JAM · E2EE", style = GravitMonoStyle, fontSize = 10.5.sp, color = GravitTextMuted)
            Spacer(Modifier.height(4.dp))
            Text(title, style = MaterialTheme.typography.headlineSmall, color = GravitTextPrimary)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, fontSize = 13.sp, color = GravitTextSecondary)
            Spacer(Modifier.height(16.dp))
            content()
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
fun JamHostLobbySheetContent(
    phase: JamUiPhase.HostingLobby,
    sessionState: JamSessionState,
    onStartWatching: () -> Unit,
    onEndJam: () -> Unit
) {
    val context = LocalContext.current
    val mins = phase.remainingSec / 60
    val secs = phase.remainingSec % 60

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (phase.wrongCodeNotice) {
            GravitBentoCard(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.WarningAmber, contentDescription = null, tint = GravitTextPrimary, modifier = Modifier.size(18.dp))
                    Text("Someone tried a wrong code", fontSize = 13.sp, color = GravitTextPrimary, fontWeight = FontWeight.Medium)
                }
            }
        }

        GravitBentoCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = phase.formattedCode,
                    style = GravitMonoStyle,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.6.sp,
                    color = GravitTextPrimary
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "EXPIRES IN %02d:%02d".format(mins, secs),
                    style = GravitMonoStyle,
                    fontSize = 11.sp,
                    color = GravitTextMuted
                )
                Spacer(Modifier.height(14.dp))
                JamQrCodeCard(content = phase.deepLinkUri)
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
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

        Spacer(Modifier.height(14.dp))
        GravitBentoCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    "PARTICIPANTS (${sessionState.participants.size})",
                    style = GravitMonoStyle,
                    fontSize = 10.5.sp,
                    color = GravitTextMuted
                )
                Spacer(Modifier.height(8.dp))
                sessionState.participants.forEachIndexed { idx, p ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                modifier = Modifier.size(28.dp).clip(CircleShape).background(GravitPillFill),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    p.displayName.take(1).uppercase(),
                                    color = GravitPillText,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                if (p.isHost) "${p.displayName} (Host)" else p.displayName,
                                fontSize = 14.sp,
                                color = GravitTextPrimary,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Text(
                            if (p.fileMatched) "Ready" else "Picking file",
                            style = GravitMonoStyle,
                            fontSize = 11.sp,
                            color = GravitTextSecondary
                        )
                    }
                    if (idx < sessionState.participants.lastIndex) {
                        HorizontalDivider(thickness = 0.5.dp, color = GravitBorderSubtle)
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        GravitPillButton(
            text = "Open Player",
            icon = Icons.Default.PlayArrow,
            onClick = onStartWatching,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        GravitPillButton(
            text = "Cancel Jam",
            primary = false,
            onClick = onEndJam,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun JamJoinSheetContent(
    initialCode: String = "",
    initialRelayOnly: Boolean = false,
    onJoin: (code: String, displayName: String, relayOnly: Boolean) -> Unit,
    onCancel: () -> Unit
) {
    var codeText by remember(initialCode) { mutableStateOf(extractJamCodeFromDeepLinkOrText(initialCode)) }
    var displayName by remember { mutableStateOf("Guest") }
    var relayOnly by remember(initialRelayOnly) { mutableStateOf(initialRelayOnly) }
    var showScanner by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        if (showScanner) {
            JamQrScannerBox(
                onCodeScanned = { scanned ->
                    codeText = extractJamCodeFromDeepLinkOrText(scanned)
                    showScanner = false
                },
                onClose = { showScanner = false }
            )
            return
        }

        Text("YOUR NAME (ENCRYPTED)", style = GravitMonoStyle, fontSize = 10.sp, color = GravitTextMuted)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = displayName,
            onValueChange = { displayName = it.take(24) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = GravitTextPrimary,
                unfocusedBorderColor = GravitBorder,
                focusedTextColor = GravitTextPrimary,
                unfocusedTextColor = GravitTextPrimary
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(14.dp))
        Text("12-CHARACTER JAM CODE", style = GravitMonoStyle, fontSize = 10.sp, color = GravitTextMuted)
        Spacer(Modifier.height(8.dp))

        // Segmented paste-aware 4-4-4 code display + hidden BasicTextField input
        BasicTextField(
            value = codeText,
            onValueChange = { raw ->
                codeText = extractJamCodeFromDeepLinkOrText(raw)
            },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            cursorBrush = SolidColor(GravitTextPrimary),
            decorationBox = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val seg1 = codeText.take(4).padEnd(4, '·')
                    val seg2 = codeText.drop(4).take(4).padEnd(4, '·')
                    val seg3 = codeText.drop(8).take(4).padEnd(4, '·')
                    listOf(seg1, seg2, seg3).forEach { seg ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(GravitTitanium)
                                .border(0.75.dp, GravitBorder, RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = seg,
                                style = GravitMonoStyle,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = GravitTextPrimary
                            )
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(GravitTitanium)
                .border(0.6.dp, GravitBorderSubtle, RoundedCornerShape(14.dp))
                .clickable { relayOnly = !relayOnly }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Hide my IP (relay only)", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = GravitTextPrimary)
                Text("Route via TURN/relay so peers cannot see your IP", fontSize = 11.5.sp, color = GravitTextSecondary)
            }
            Spacer(Modifier.width(10.dp))
            GravitMonochromeSwitch(checked = relayOnly, onCheckedChange = { relayOnly = it })
        }

        Spacer(Modifier.height(14.dp))
        GravitPillButton(
            text = "Scan QR Code",
            icon = Icons.Default.QrCodeScanner,
            primary = false,
            onClick = { showScanner = true },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        val codeReady = codeText.length == 12
        GravitPillButton(
            text = "Join Jam",
            onClick = { if (codeReady) onJoin(codeText, displayName, relayOnly) },
            modifier = Modifier.fillMaxWidth().alpha(if (codeReady) 1f else 0.45f)
        )
        Spacer(Modifier.height(8.dp))
        GravitPillButton(
            text = "Cancel",
            primary = false,
            onClick = onCancel,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun JamGuestVideoPickerContent(
    videos: List<VideoItem>,
    onPickVideo: (VideoItem) -> Unit,
    onPickSystemFile: () -> Unit,
    remoteStreamMeta: com.playx.player.jam.domain.StreamMetaPayload? = null,
    onStartHostStream: (() -> Unit)? = null,
    onCancel: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (onStartHostStream != null && remoteStreamMeta != null) {
            val mb = String.format("%.1f MB", remoteStreamMeta.fileSizeBytes / (1024f * 1024f))
            GravitPillButton(
                text = "Stream from Host (Mode B · $mb)",
                icon = Icons.Default.PlayArrow,
                onClick = onStartHostStream,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
        }
        GravitPillButton(
            text = "Browse System Files",
            primary = false,
            onClick = onPickSystemFile,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(12.dp))
        Text("LIBRARY VIDEOS", style = GravitMonoStyle, fontSize = 10.sp, color = GravitTextMuted)
        Spacer(Modifier.height(6.dp))
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(videos, key = { it.uri.toString() }) { v ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(GravitTitanium)
                        .border(0.6.dp, GravitBorderSubtle, RoundedCornerShape(14.dp))
                        .clickable { onPickVideo(v) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(v.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = GravitTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${formatTimeMs(v.durationMs)} · ${v.folderName}", fontSize = 11.5.sp, color = GravitTextSecondary)
                    }
                    Icon(Icons.Default.PlayArrow, contentDescription = "Select", tint = GravitTextPrimary)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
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
        GravitBentoCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(phase.selectedTitle, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = GravitTextPrimary)
                when (phase.matchResult) {
                    JamFileMatchResult.MATCH_EXACT -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = GravitTextPrimary)
                            Text("Exact file match · Ready to sync", fontSize = 13.5.sp, color = GravitTextPrimary, fontWeight = FontWeight.Medium)
                        }
                    }
                    JamFileMatchResult.MISMATCH_SIMILAR_DURATION -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = GravitTextPrimary)
                            Text(
                                "Different version, may drift (±${phase.durationMismatchMs / 1000.0}s)",
                                fontSize = 13.5.sp,
                                color = GravitTextPrimary,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    else -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = GravitTextPrimary)
                            Text("File mismatch — pick another copy of the video.", fontSize = 13.5.sp, color = GravitTextPrimary)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        if (phase.matchResult != JamFileMatchResult.MISMATCH_BLOCKED) {
            GravitPillButton(
                text = if (phase.matchResult == JamFileMatchResult.MATCH_EXACT) "Start Watching Together" else "Continue Anyway",
                onClick = onContinuePlayback,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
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
    onLeaveOrEnd: () -> Unit
) {
    val context = LocalContext.current
    var showInviteCard by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GravitBentoCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("VERIFIED E2EE CONNECTION", style = GravitMonoStyle, fontSize = 10.sp, color = GravitTextMuted)
                val connLabel = when (state.connectionKind) {
                    JamConnectionKind.DIRECT -> "Direct Peer-to-Peer (XChaCha20-Poly1305 + DTLS)"
                    JamConnectionKind.TURN -> if (state.relayOnly) {
                        "Hide My IP · TURN Relay Only (XChaCha20-Poly1305)"
                    } else {
                        "TURN Relay (E2EE XChaCha20-Poly1305)"
                    }
                    JamConnectionKind.RELAY -> "Server Relay Fallback (E2EE XChaCha20-Poly1305)"
                }
                Text(connLabel, fontSize = 13.5.sp, color = GravitTextPrimary, fontWeight = FontWeight.Medium)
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
                    color = GravitTextSecondary
                )
            }
        }

        if (state.isHost) {
            GravitBentoCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("PLAYBACK CONTROL", style = GravitMonoStyle, fontSize = 10.sp, color = GravitTextMuted)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    GravitBentoCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("INVITE MORE · UP TO 8 PEOPLE", style = GravitMonoStyle, fontSize = 10.sp, color = GravitTextMuted)
                            Text(
                                text = invite.formattedCode,
                                style = GravitMonoStyle,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = GravitTextPrimary
                            )
                            Text(
                                text = "EXPIRES IN %02d:%02d".format(mins, secs),
                                style = GravitMonoStyle,
                                fontSize = 10.5.sp,
                                color = GravitTextMuted
                            )
                            JamQrCodeCard(content = invite.deepLinkUri)
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

        GravitBentoCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text("PARTICIPANTS (${state.participants.size}/8)", style = GravitMonoStyle, fontSize = 10.sp, color = GravitTextMuted)
                Spacer(Modifier.height(8.dp))
                state.participants.forEach { p ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(if (p.isHost) "${p.displayName} (Host)" else p.displayName, fontSize = 14.sp, color = GravitTextPrimary)
                            Text(
                                if (p.isBuffering) "Buffering..." else if (p.fileMatched) "Synced" else "Checking",
                                style = GravitMonoStyle,
                                fontSize = 11.sp,
                                color = GravitTextSecondary
                            )
                        }
                        val isRemote = p.isHost != state.isHost
                        if (isRemote && p.edPubHex.isNotBlank()) {
                            val friendLabel = when (p.friendSaveState) {
                                FriendSaveState.NONE -> "Save Friend"
                                FriendSaveState.LOCAL_REQUESTED -> "Pending…"
                                FriendSaveState.PEER_REQUESTED -> "Accept Friend"
                                FriendSaveState.MUTUAL_SAVED -> "Friend ✓"
                            }
                            GravitPillButton(
                                text = friendLabel,
                                primary = p.friendSaveState == FriendSaveState.PEER_REQUESTED,
                                onClick = {
                                    if (p.friendSaveState == FriendSaveState.NONE || p.friendSaveState == FriendSaveState.PEER_REQUESTED) {
                                        onSaveFriend(p.id)
                                    }
                                }
                            )
                        }
                    }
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
fun JamProgressContent(label: String, onCancel: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        CircularProgressIndicator(color = GravitTextPrimary, strokeWidth = 2.5.dp, modifier = Modifier.size(32.dp))
        Text(label, fontSize = 14.sp, color = GravitTextSecondary, textAlign = TextAlign.Center)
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
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GravitBentoCard(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = GravitTextPrimary)
                Text(error.message, fontSize = 14.sp, color = GravitTextPrimary)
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
