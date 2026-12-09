package com.playx.player.jam.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.ui.unit.sp
import com.playx.player.ui.theme.GravitTextSecondaryAccessible
import com.playx.player.ui.theme.GxTokens
import com.playx.player.jam.crypto.JamPublicIdentity
import com.playx.player.jam.domain.PendingFriendInvite
import com.playx.player.jam.friends.FriendEntity
import com.playx.player.jam.friends.FriendWatchHistoryEntity
import com.playx.player.jam.net.ScheduledWatchParty
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import com.playx.player.ui.components.GravitBentoCard
import com.playx.player.ui.components.GravitPillButton
import com.playx.player.ui.components.GravitTextField
import com.playx.player.ui.components.gravitSheetCardFill
import com.playx.player.ui.theme.GravitCodeStyle
import com.playx.player.ui.theme.GravitMonoStyle
import com.playx.player.ui.theme.GravitPillFill
import com.playx.player.ui.theme.GravitPillText
import com.playx.player.ui.theme.GravitTextMuted
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondary
import com.playx.player.ui.theme.GravitTitanium
import kotlinx.coroutines.delay

@Composable
fun JamFriendsSheetContent(
    myIdentity: JamPublicIdentity?,
    myVerifyQrPayload: String,
    friends: List<FriendEntity>,
    safetyNumberProvider: (FriendEntity) -> String,
    onInviteFriend: (FriendEntity) -> Unit,
    onCheckPendingInvites: () -> Unit,
    onVerifyFriendByQr: (friendId: String, scannedQr: String) -> Boolean,
    onToggleVerified: (friendId: String, verified: Boolean) -> Unit,
    onRenameFriend: (friendId: String, newName: String) -> Unit,
    onToggleBlocked: (friendId: String, blocked: Boolean) -> Unit,
    onRemoveFriend: (friendId: String) -> Unit,
    watchHistoryProvider: (friendId: String) -> Flow<List<FriendWatchHistoryEntity>> = { flowOf(emptyList()) },
    onWatchAgain: (FriendEntity, FriendWatchHistoryEntity) -> Unit = { _, _ -> },
    scheduledParties: List<ScheduledWatchParty> = emptyList(),
    onlineFriendIds: Set<String> = emptySet(),
    onOpenScheduleSheet: (() -> Unit)? = null,
    onClose: () -> Unit
) {
    var selectedFriendId by remember { mutableStateOf<String?>(null) }
    var showMyQr by remember { mutableStateOf(false) }

    val selectedFriend = friends.firstOrNull { it.friendId == selectedFriendId }
    if (selectedFriend != null) {
        val watchHistory by remember(selectedFriend.friendId) {
            watchHistoryProvider(selectedFriend.friendId)
        }.collectAsState(initial = emptyList())
        JamFriendDetailView(
            friend = selectedFriend,
            myVerifyQrPayload = myVerifyQrPayload,
            safetyNumber = safetyNumberProvider(selectedFriend),
            watchHistory = watchHistory,
            onBack = { selectedFriendId = null },
            onVerifyQr = { scanned -> onVerifyFriendByQr(selectedFriend.friendId, scanned) },
            onToggleVerified = { v -> onToggleVerified(selectedFriend.friendId, v) },
            onRename = { name -> onRenameFriend(selectedFriend.friendId, name) },
            onToggleBlocked = { b -> onToggleBlocked(selectedFriend.friendId, b) },
            onWatchAgain = { entry -> onWatchAgain(selectedFriend, entry) },
            onRemove = {
                onRemoveFriend(selectedFriend.friendId)
                selectedFriendId = null
            }
        )
        return
    }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)) {
        if (myIdentity != null) {
            GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(GxTokens.Spacing.s16), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("My Friend ID", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = GravitTextSecondary)
                            Text(
                                text = myIdentity.friendId,
                                style = GravitCodeStyle,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = GravitTextPrimary
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)) {
                            IconButton(onClick = { showMyQr = !showMyQr }) {
                                Icon(Icons.Default.QrCode2, contentDescription = "Show Verification QR", tint = GravitTextPrimary)
                            }
                            IconButton(onClick = onCheckPendingInvites) {
                                Icon(Icons.Default.Refresh, contentDescription = "Check Invites", tint = GravitTextPrimary)
                            }
                        }
                    }
                    if (showMyQr && myVerifyQrPayload.isNotBlank()) {
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            JamQrCodeCard(content = myVerifyQrPayload)
                        }
                    }
                    if (onOpenScheduleSheet != null && friends.any { !it.blocked }) {
                        GravitPillButton(
                            text = "Schedule watch party",
                            primary = false,
                            onClick = onOpenScheduleSheet,
                            modifier = Modifier.fillMaxWidth().testTag("jam_open_schedule_button")
                        )
                    }
                }
            }
        }

        if (scheduledParties.isNotEmpty()) {
            GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth().testTag("jam_scheduled_list")) {
                Column(modifier = Modifier.padding(GxTokens.Spacing.s16), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                    Text("Upcoming watch parties", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = GravitTextSecondary)
                    scheduledParties.forEach { sp ->
                        val whenStr = android.text.format.DateFormat.format("MMM d, h:mm a", sp.scheduledStartEpochMs).toString()
                        Text(
                            text = "${sp.videoTitle} · $whenStr",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = GravitTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (friends.isEmpty()) {
            GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(GxTokens.Spacing.s16), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                    Text("No saved friends yet", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = GravitTextPrimary)
                    Text(
                        "Join or host a Jam via 12-character code, open the security sheet, and both tap \"Save as friend\" to add each other.",
                        fontSize = 13.sp,
                        color = GravitTextSecondary
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = GxTokens.Spacing.s48 * 7),
                verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
            ) {
                items(friends, key = { it.friendId }) { friend ->
                    GravitBentoCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedFriendId = friend.friendId }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s12),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
                            ) {
                                Box(
                                    modifier = Modifier.size(GxTokens.Spacing.s32).clip(CircleShape).background(GravitPillFill),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        friend.displayName.take(1).uppercase(),
                                        color = GravitPillText,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)) {
                                        Text(
                                            friend.displayName,
                                            fontSize = 14.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = GravitTextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (friend.verified) {
                                            Icon(Icons.Default.VerifiedUser, contentDescription = "Verified", tint = GravitTextPrimary, modifier = Modifier.size(GxTokens.Spacing.s16))
                                        }
                                        if (friend.friendId in onlineFriendIds && !friend.blocked) {
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(GxTokens.Radius.chip))
                                                    .background(GxTokens.Colors.Light.green.copy(alpha = 0.16f))
                                                    .padding(horizontal = GxTokens.Spacing.s8, vertical = GxTokens.Spacing.s2)
                                                    .testTag("jam_friend_online_${friend.friendId}"),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(GxTokens.Spacing.s6)
                                                        .clip(CircleShape)
                                                        .background(GxTokens.Colors.Light.green)
                                                )
                                                Text(
                                                    text = "Online",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = GravitTextPrimary
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = if (friend.blocked) "Blocked · ${friend.friendId}" else friend.friendId,
                                        style = GravitMonoStyle,
                                        fontSize = 11.sp,
                                        color = GravitTextSecondaryAccessible
                                    )
                                }
                            }
                            if (!friend.blocked) {
                                GravitPillButton(
                                    text = "Jam",
                                    icon = Icons.Default.PlayArrow,
                                    onClick = { onInviteFriend(friend) }
                                )
                            }
                        }
                    }
                }
            }
        }

        GravitPillButton(text = "Close", primary = false, onClick = onClose, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun JamFriendDetailView(
    friend: FriendEntity,
    myVerifyQrPayload: String,
    safetyNumber: String,
    watchHistory: List<FriendWatchHistoryEntity> = emptyList(),
    onBack: () -> Unit,
    onVerifyQr: (String) -> Boolean,
    onToggleVerified: (Boolean) -> Unit,
    onRename: (String) -> Unit,
    onToggleBlocked: (Boolean) -> Unit,
    onWatchAgain: (FriendWatchHistoryEntity) -> Unit = {},
    onRemove: () -> Unit
) {
    var nameDraft by remember(friend.friendId, friend.displayName) { mutableStateOf(friend.displayName) }
    var showScanner by remember { mutableStateOf(false) }
    var showMyQr by remember { mutableStateOf(false) }
    var verifyStatus by remember { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.defaultMinSize(
                    minWidth = GxTokens.Size.touchTargetAndroid,
                    minHeight = GxTokens.Size.touchTargetAndroid
                )
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = GravitTextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(friend.displayName, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = GravitTextPrimary)
                Text(
                    if (friend.verified) "VERIFIED · ${friend.friendId}" else "UNVERIFIED · ${friend.friendId}",
                    style = GravitMonoStyle,
                    fontSize = 11.sp,
                    color = GravitTextMuted
                )
            }
        }

        if (showScanner) {
            JamQrScannerBox(
                onCodeScanned = { scanned ->
                    val ok = onVerifyQr(scanned)
                    verifyStatus = if (ok) "Verified key fingerprint via QR." else "QR key did not match ${friend.displayName}."
                    showScanner = false
                },
                onClose = { showScanner = false }
            )
            return
        }

        GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(GxTokens.Spacing.s16), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                Text("Safety number", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = GravitTextSecondary)
                Text(
                    text = safetyNumber,
                    style = GravitCodeStyle,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = GravitTextPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                verifyStatus?.let {
                    Text(it, fontSize = 12.sp, color = GravitTextPrimary, fontWeight = FontWeight.Medium)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                    GravitPillButton(
                        text = "Scan QR",
                        icon = Icons.Default.QrCodeScanner,
                        primary = false,
                        onClick = { showScanner = true },
                        modifier = Modifier.weight(1f)
                    )
                    GravitPillButton(
                        text = if (showMyQr) "Hide My QR" else "Show My QR",
                        icon = Icons.Default.QrCode2,
                        primary = false,
                        onClick = { showMyQr = !showMyQr },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (showMyQr && myVerifyQrPayload.isNotBlank()) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        JamQrCodeCard(content = myVerifyQrPayload)
                    }
                }
                GravitPillButton(
                    text = if (friend.verified) "Verified ✓" else "Mark Verified",
                    icon = Icons.Default.Check,
                    primary = !friend.verified,
                    onClick = { onToggleVerified(!friend.verified) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(GxTokens.Spacing.s16), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                Text("Nickname", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = GravitTextSecondary)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                    GravitTextField(
                        value = nameDraft,
                        onValueChange = { nameDraft = it.take(32) },
                        placeholder = "Display name",
                        fillColor = GravitTitanium,
                        modifier = Modifier.weight(1f)
                    )
                    GravitPillButton(text = "Save", onClick = { onRename(nameDraft) })
                }
            }
        }

        Spacer(Modifier.height(GxTokens.Spacing.s4))

        GravitBentoCard(
            fillColor = gravitSheetCardFill(),
            modifier = Modifier.fillMaxWidth().testTag("jam_friend_watch_history")
        ) {
            Column(
                modifier = Modifier.padding(GxTokens.Spacing.s16),
                verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
            ) {
                Text(
                    "Watched together",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = GravitTextSecondary
                )
                if (watchHistory.isEmpty()) {
                    Text(
                        "No watch history with ${friend.displayName} yet.",
                        fontSize = 13.sp,
                        color = GravitTextMuted
                    )
                } else {
                    watchHistory.take(10).forEach { entry ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.videoTitle,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = GravitTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val dateStr = android.text.format.DateFormat.format("MMM d", entry.watchedAtMs).toString()
                                Text(
                                    text = dateStr,
                                    style = GravitMonoStyle,
                                    fontSize = 11.sp,
                                    color = GravitTextMuted
                                )
                            }
                            if (!friend.blocked) {
                                Spacer(Modifier.width(GxTokens.Spacing.s8))
                                GravitPillButton(
                                    text = "Watch again",
                                    primary = true,
                                    onClick = { onWatchAgain(entry) },
                                    modifier = Modifier.testTag("jam_watch_again_${entry.entryId}")
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(GxTokens.Spacing.s4))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
            GravitPillButton(
                text = if (friend.blocked) "Unblock" else "Block",
                icon = Icons.Default.Block,
                primary = false,
                onClick = { onToggleBlocked(!friend.blocked) },
                modifier = Modifier.weight(1f)
            )
            GravitPillButton(
                text = "Remove",
                icon = Icons.Default.DeleteOutline,
                primary = false,
                onClick = onRemove,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
fun JamIncomingInviteContent(
    invite: PendingFriendInvite,
    onAccept: () -> Unit,
    onDecline: () -> Unit
) {
    var remainingSec by remember(invite.inviteId) {
        mutableIntStateOf(((invite.expiresAtMs - System.currentTimeMillis()) / 1000L).toInt().coerceIn(0, 60))
    }

    LaunchedEffect(invite.inviteId) {
        while (remainingSec > 0) {
            delay(1000L)
            remainingSec--
        }
        onDecline()
    }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)) {
        GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(GxTokens.Spacing.s16), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                Text("Verified invite · ${remainingSec}s", style = GravitMonoStyle, fontSize = 12.sp, color = GravitTextSecondary)
                Text(
                    text = "${invite.friendName} wants to watch together",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = GravitTextPrimary
                )
                if (invite.videoTitle.isNotBlank()) {
                    Text(
                        text = invite.videoTitle,
                        fontSize = 13.5.sp,
                        color = GravitTextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
            GravitPillButton(
                text = "Decline",
                primary = false,
                onClick = onDecline,
                modifier = Modifier.weight(1f)
            )
            GravitPillButton(
                text = "Accept",
                onClick = onAccept,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
fun JamScheduleWatchPartyContent(
    friends: List<FriendEntity>,
    initialTitle: String = "",
    baseEpochMs: Long = System.currentTimeMillis(),
    onSchedule: (selectedFriends: List<FriendEntity>, videoTitle: String, scheduledStartEpochMs: Long) -> Unit,
    onCancel: () -> Unit
) {
    val eligible = remember(friends) { friends.filter { !it.blocked } }
    var selectedIds by remember(eligible) { mutableStateOf(eligible.take(1).map { it.friendId }.toSet()) }
    var videoTitle by remember(initialTitle) { mutableStateOf(initialTitle) }
    var offsetMinutes by remember { mutableIntStateOf(60) }
    val targetEpochMs = baseEpochMs + offsetMinutes.toLong() * 60_000L
    val formattedTarget = remember(targetEpochMs) {
        android.text.format.DateFormat.format("EEE, MMM d · h:mm a", targetEpochMs).toString()
    }

    Column(
        modifier = Modifier.fillMaxWidth().testTag("jam_schedule_sheet"),
        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
    ) {
        GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(GxTokens.Spacing.s16), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                Text("Date and time", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = GravitTextSecondary)
                Text(formattedTarget, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = GravitTextPrimary)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                    GravitPillButton(
                        text = "+30 min",
                        primary = offsetMinutes == 30,
                        onClick = { offsetMinutes = 30 },
                        modifier = Modifier.weight(1f)
                    )
                    GravitPillButton(
                        text = "+1 hour",
                        primary = offsetMinutes == 60,
                        onClick = { offsetMinutes = 60 },
                        modifier = Modifier.weight(1f)
                    )
                    GravitPillButton(
                        text = "+1 day",
                        primary = offsetMinutes == 1440,
                        onClick = { offsetMinutes = 1440 },
                        modifier = Modifier.weight(1f)
                    )
                }
                Text("Reminder set 10 minutes before start", fontSize = 12.sp, color = GravitTextMuted)
            }
        }

        GravitTextField(
            value = videoTitle,
            onValueChange = { videoTitle = it.take(120) },
            placeholder = "Movie or show title",
            fillColor = GravitTitanium,
            modifier = Modifier.fillMaxWidth()
        )

        if (eligible.isNotEmpty()) {
            GravitBentoCard(fillColor = gravitSheetCardFill(), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(GxTokens.Spacing.s16), verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                    Text("Friends (${selectedIds.size} selected)", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = GravitTextSecondary)
                    eligible.take(7).forEach { f ->
                        val picked = f.friendId in selectedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedIds = if (picked) selectedIds - f.friendId else selectedIds + f.friendId
                                }
                                .padding(vertical = GxTokens.Spacing.s4),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(f.displayName, fontSize = 14.sp, color = GravitTextPrimary)
                            GravitPillButton(
                                text = if (picked) "Selected" else "Select",
                                primary = picked,
                                onClick = {
                                    selectedIds = if (picked) selectedIds - f.friendId else selectedIds + f.friendId
                                },
                                modifier = Modifier.testTag("jam_schedule_friend_${f.friendId}")
                            )
                        }
                    }
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
            GravitPillButton(text = "Cancel", primary = false, onClick = onCancel, modifier = Modifier.weight(1f))
            GravitPillButton(
                text = "Schedule",
                primary = selectedIds.isNotEmpty(),
                onClick = {
                    val chosen = eligible.filter { it.friendId in selectedIds }
                    if (chosen.isNotEmpty()) {
                        onSchedule(chosen, videoTitle.trim(), targetEpochMs)
                    }
                },
                modifier = Modifier.weight(1f).testTag("jam_schedule_submit")
            )
        }
    }
}
