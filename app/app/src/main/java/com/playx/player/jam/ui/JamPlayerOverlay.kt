package com.playx.player.jam.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mood
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.playx.player.jam.domain.FriendSaveState
import com.playx.player.jam.domain.JamChatMessage
import com.playx.player.jam.domain.JamFloatingReaction
import com.playx.player.jam.domain.JamSessionState
import com.playx.player.ui.components.GravitGlassSurface
import com.playx.player.ui.components.GravitMotion
import com.playx.player.ui.theme.GravitBorder
import com.playx.player.ui.theme.GravitBorderSubtle
import com.playx.player.ui.theme.GravitMonoStyle
import com.playx.player.ui.theme.GravitPillFill
import com.playx.player.ui.theme.GravitPillText
import com.playx.player.ui.theme.GravitProfileColors
import com.playx.player.ui.theme.GravitTextMuted
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondary
import com.playx.player.ui.theme.GravitTitanium
import com.playx.player.ui.theme.GravitVoid
import kotlin.math.abs
import kotlin.math.roundToInt

val JAM_QUICK_REACTIONS = listOf("♥", "★", "👏", "😂", "😮", "🔥")

/**
 * Monochrome in-player overlay layered over `playx_player_view.xml`:
 * - Lock chip + sync indicator dot (`<=80ms` filled / `<=300ms` half / `>300ms` hollow)
 * - Up to 8 participant initials (`+N` overflow pill)
 * - Chat button (with unread badge) & quick Reaction strip
 * - Buffering wait banner ("Waiting for Ravi...")
 */
@Composable
fun JamPlayerOverlayHud(
    sessionState: JamSessionState,
    unreadChatCount: Int = 0,
    showHudChip: Boolean = true,
    onOpenSecuritySheet: () -> Unit,
    onOpenChat: () -> Unit = {},
    onSendReaction: (String) -> Unit = {},
    onSaveFriend: (peerId: String) -> Unit = {},
    onIgnoreFriend: (peerId: String) -> Unit = {},
    onForceResync: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (!sessionState.active) return

    var showQuickReactions by remember { mutableStateOf(false) }

    val absDrift = abs(sessionState.driftMs)
    val syncDotMode = when {
        sessionState.isHost || absDrift <= 80L -> 2 // filled
        absDrift <= 300L -> 1 // half
        else -> 0 // hollow
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (showHudChip) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GravitGlassSurface(
                shape = CircleShape,
                fillColor = Color(0xCC0C0C0E),
                borderColor = if (sessionState.isHost) Color(0x70FFFFFF) else Color(0x38FFFFFF),
                modifier = Modifier.clickable(onClick = onOpenSecuritySheet)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = "Jam Encryption Details",
                        tint = Color(0xFFF5F5F7),
                        modifier = Modifier.size(13.dp)
                    )
                    Canvas(modifier = Modifier.size(8.dp)) {
                        val stroke = Stroke(width = 1.5.dp.toPx())
                        when (syncDotMode) {
                            2 -> drawCircle(color = Color(0xFFF5F5F7))
                            1 -> {
                                drawCircle(color = Color(0xFFF5F5F7), style = stroke)
                                drawArc(
                                    color = Color(0xFFF5F5F7),
                                    startAngle = 90f,
                                    sweepAngle = 180f,
                                    useCenter = true
                                )
                            }
                            else -> drawCircle(color = Color(0xFFF5F5F7), style = stroke)
                        }
                    }
                    if (sessionState.isHost) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color(0xFFF5F5F7))
                                .padding(horizontal = 7.dp, vertical = 1.5.dp)
                        ) {
                            Text(
                                text = "HOST",
                                style = GravitMonoStyle,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF000000)
                            )
                        }
                    }
                    val rateTag = if (abs(sessionState.roomRate - 1.0f) > 0.03f) {
                        " · %.2f×".format(sessionState.roomRate).replace(".00×", "×")
                    } else ""
                    val stateTag = if (!sessionState.roomPlaying) " · Paused" else ""
                    val prefix = if (sessionState.isHost) "" else "Jam · "
                    Text(
                        text = "$prefix${sessionState.participants.size}$rateTag$stateTag",
                        style = GravitMonoStyle,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFFF5F5F7)
                    )
                }
            }

            if (!sessionState.isHost && absDrift > 250L) {
                GravitGlassSurface(
                    shape = CircleShape,
                    fillColor = Color(0xFFF5F5F7),
                    borderColor = Color(0xFFF5F5F7),
                    modifier = Modifier.clickable(onClick = onForceResync)
                ) {
                    Text(
                        text = "Sync",
                        style = GravitMonoStyle,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF000000),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            // Monochrome participant initial circles (up to 4 visible + overflow badge for 5..8)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val visible = sessionState.participants.take(4)
                visible.forEach { p ->
                    val isRemote = p.isHost != sessionState.isHost
                    val showBadge = isRemote && p.edPubHex.isNotBlank()
                    val badgeSymbol = when (p.friendSaveState) {
                        FriendSaveState.MUTUAL_SAVED -> "✓"
                        FriendSaveState.LOCAL_REQUESTED -> "…"
                        FriendSaveState.NONE, FriendSaveState.PEER_REQUESTED -> "+"
                    }
                    Box(modifier = Modifier.size(28.dp)) {
                        val customColorArgb = if (p.avatarColor != 0) p.avatarColor.toLong() and 0xFFFFFFFFL else 0L
                        val avatarBg = when {
                            customColorArgb != 0L -> Color(customColorArgb)
                            p.isHost -> Color(0xFFF5F5F7)
                            else -> Color(0xFF262629)
                        }
                        val avatarFg = when {
                            customColorArgb != 0L -> GravitProfileColors.contrastInk(Color(customColorArgb))
                            p.isHost -> Color(0xFF000000)
                            else -> Color(0xFFF5F5F7)
                        }
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .align(Alignment.BottomStart)
                                .clip(CircleShape)
                                .background(avatarBg)
                                .border(1.dp, Color(0xFF000000), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = p.displayName.take(1).uppercase(),
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = avatarFg
                            )
                        }
                        if (showBadge) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .align(Alignment.TopEnd)
                                    .clip(CircleShape)
                                    .background(
                                        if (p.friendSaveState == FriendSaveState.MUTUAL_SAVED) Color(0xFFF5F5F7) else Color(0xFF1A1A1D)
                                    )
                                    .border(0.8.dp, Color(0xB3FFFFFF), CircleShape)
                                    .clickable(
                                        enabled = p.friendSaveState == FriendSaveState.NONE || p.friendSaveState == FriendSaveState.PEER_REQUESTED
                                    ) { onSaveFriend(p.id) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = badgeSymbol,
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (p.friendSaveState == FriendSaveState.MUTUAL_SAVED) Color(0xFF000000) else Color(0xFFF5F5F7)
                                )
                            }
                        }
                    }
                }
                if (sessionState.participants.size > 4) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF1A1A1D))
                            .border(1.dp, Color(0x38FFFFFF), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "+${sessionState.participants.size - 4}",
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFF5F5F7)
                        )
                    }
                }
            }

            // Chat trigger pill
            GravitGlassSurface(
                shape = CircleShape,
                fillColor = Color(0xCC0C0C0E),
                borderColor = Color(0x38FFFFFF),
                modifier = Modifier.clickable(onClick = onOpenChat)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ChatBubbleOutline,
                        contentDescription = "Jam Chat",
                        tint = Color(0xFFF5F5F7),
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = if (unreadChatCount > 0) "Chat ($unreadChatCount)" else "Chat",
                        style = GravitMonoStyle,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFFF5F5F7)
                    )
                }
            }

            // Quick Reaction toggle pill
            GravitGlassSurface(
                shape = CircleShape,
                fillColor = Color(0xCC0C0C0E),
                borderColor = Color(0x38FFFFFF),
                modifier = Modifier.clickable { showQuickReactions = !showQuickReactions }
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Mood,
                        contentDescription = "Send Reaction",
                        tint = Color(0xFFF5F5F7),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            val waiting = sessionState.waitingForName
            if (!waiting.isNullOrBlank()) {
                Spacer(Modifier.width(2.dp))
                GravitGlassSurface(
                    shape = CircleShape,
                    fillColor = Color(0xCC0C0C0E),
                    borderColor = Color(0x38FFFFFF)
                ) {
                    Text(
                        text = "Waiting for $waiting…",
                        fontSize = 11.5.sp,
                        color = Color(0xFFF5F5F7),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }
        } else if (!sessionState.waitingForName.isNullOrBlank()) {
            GravitGlassSurface(
                shape = CircleShape,
                fillColor = Color(0xCC0C0C0E),
                borderColor = Color(0x38FFFFFF)
            ) {
                Text(
                    text = "Waiting for ${sessionState.waitingForName}…",
                    fontSize = 11.5.sp,
                    color = Color(0xFFF5F5F7),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }

        if (showQuickReactions) {
            GravitGlassSurface(
                shape = CircleShape,
                fillColor = Color(0xCC0C0E10),
                borderColor = Color(0x38FFFFFF)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    JAM_QUICK_REACTIONS.forEach { sym ->
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable {
                                    onSendReaction(sym)
                                    showQuickReactions = false
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(text = sym, fontSize = 15.sp, color = Color(0xFFF5F5F7))
                        }
                    }
                }
            }
        }

        val readyLbl = sessionState.readinessLabel
        if (!readyLbl.isNullOrBlank()) {
            GravitGlassSurface(
                shape = CircleShape,
                fillColor = Color(0xCC0C0C0E),
                borderColor = Color(0x38FFFFFF)
            ) {
                Text(
                    text = readyLbl,
                    fontSize = 11.5.sp,
                    color = Color(0xFFF5F5F7),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }

        val bwWarn = sessionState.bandwidthWarning
        if (!bwWarn.isNullOrBlank()) {
            GravitGlassSurface(
                shape = CircleShape,
                fillColor = Color(0xCC0C0C0E),
                borderColor = Color(0x66FFFFFF)
            ) {
                Text(
                    text = bwWarn,
                    fontSize = 11.sp,
                    color = Color(0xFFF5F5F7),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }

        val incomingFriendReqs = sessionState.participants.filter {
            it.isHost != sessionState.isHost && it.friendSaveState == FriendSaveState.PEER_REQUESTED
        }
        incomingFriendReqs.forEach { requester ->
            GravitGlassSurface(
                shape = CircleShape,
                fillColor = Color(0xE60C0C0E),
                borderColor = Color(0x66FFFFFF)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${requester.displayName} wants to add you as a friend",
                        fontSize = 11.5.sp,
                        color = Color(0xFFF5F5F7)
                    )
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0xFFF5F5F7))
                            .clickable { onSaveFriend(requester.id) }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "Accept",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF000000)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .border(0.75.dp, Color(0x66FFFFFF), CircleShape)
                            .clickable { onIgnoreFriend(requester.id) }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "Ignore",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFFF5F5F7)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Renders 1.5 s floating monochrome reactions over the bottom-end corner of the video player.
 */
@Composable
fun JamFloatingReactionsOverlay(
    reactions: List<JamFloatingReaction>,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier
) {
    if (reactions.isEmpty()) return
    Box(modifier = modifier) {
        reactions.forEachIndexed { index, reaction ->
            val progress = remember(reaction.id) { Animatable(0f) }
            LaunchedEffect(reaction.id) {
                if (reduceMotion) {
                    progress.snapTo(0.2f)
                } else {
                    progress.animateTo(1f, animationSpec = tween(durationMillis = 1450))
                }
            }
            val risePx = if (reduceMotion) 0 else (-progress.value * 110f).roundToInt()
            val laneOffset = ((index % 3) * 34).dp
            val alpha = when {
                reduceMotion -> 1f
                progress.value < 0.7f -> 1f
                else -> ((1f - progress.value) / 0.3f).coerceIn(0f, 1f)
            }
            GravitGlassSurface(
                shape = CircleShape,
                fillColor = Color(0xD90E0E11),
                borderColor = Color(0x45FFFFFF),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = laneOffset)
                    .offset { IntOffset(0, risePx) }
                    .alpha(alpha)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(text = reaction.symbol, fontSize = 15.sp, color = Color(0xFFF5F5F7))
                    Text(
                        text = reaction.senderName.take(10),
                        style = GravitMonoStyle,
                        fontSize = 10.sp,
                        color = Color(0xB8F5F5F7),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Right-side glass drawer used in landscape orientation for live E2EE Jam chat & reactions.
 */
@Composable
fun JamLandscapeChatDrawer(
    visible: Boolean,
    participantCount: Int,
    messages: List<JamChatMessage>,
    reduceMotion: Boolean,
    onSendMessage: (String) -> Unit,
    onSendReaction: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = if (reduceMotion) fadeIn() else slideInHorizontally(
            animationSpec = GravitMotion.sheetSpring(),
            initialOffsetX = { it }
        ) + fadeIn(),
        exit = if (reduceMotion) fadeOut() else slideOutHorizontally(
            animationSpec = GravitMotion.sheetSpring(),
            targetOffsetX = { it }
        ) + fadeOut(),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(316.dp)
                .background(GravitVoid.copy(alpha = 0.94f))
                .border(0.75.dp, GravitBorderSubtle, RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp))
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(14.dp)
        ) {
            JamChatPanelContent(
                participantCount = participantCount,
                messages = messages,
                onSendMessage = onSendMessage,
                onSendReaction = onSendReaction,
                onClose = onClose,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * Shared monochrome E2EE chat + reaction composer used inside both the landscape drawer and portrait bottom sheet.
 */
@Composable
fun JamChatPanelContent(
    participantCount: Int,
    messages: List<JamChatMessage>,
    onSendMessage: (String) -> Unit,
    onSendReaction: (String) -> Unit,
    onClose: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    fun submit() {
        val clean = draft.trim()
        if (clean.isNotEmpty()) {
            onSendMessage(clean)
            draft = ""
        }
    }

    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Watch Together", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = GravitTextMuted)
                Text(
                    "$participantCount watching · encrypted",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = GravitTextPrimary
                )
            }
            if (onClose != null) {
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close Chat", tint = GravitTextPrimary, modifier = Modifier.size(18.dp))
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Quick reaction bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            JAM_QUICK_REACTIONS.forEach { sym ->
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(GravitTitanium)
                        .border(0.6.dp, GravitBorderSubtle, CircleShape)
                        .clickable { onSendReaction(sym) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = sym, fontSize = 14.sp, color = GravitTextPrimary)
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        HorizontalDivider(thickness = 0.5.dp, color = GravitBorderSubtle)
        Spacer(Modifier.height(8.dp))

        if (messages.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .heightIn(min = 120.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "Messages are end-to-end encrypted and cleared when the Jam ends.",
                    fontSize = 12.5.sp,
                    color = GravitTextSecondary,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .heightIn(min = 140.dp, max = 360.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (msg.isLocal) Arrangement.End else Arrangement.Start
                    ) {
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (msg.isLocal) GravitPillFill else GravitTitanium)
                                .border(
                                    0.6.dp,
                                    if (msg.isLocal) Color.Transparent else GravitBorderSubtle,
                                    RoundedCornerShape(14.dp)
                                )
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            if (!msg.isLocal) {
                                Text(
                                    text = msg.senderName,
                                    style = GravitMonoStyle,
                                    fontSize = 10.sp,
                                    color = GravitTextMuted
                                )
                                Spacer(Modifier.height(2.dp))
                            }
                            Text(
                                text = msg.text,
                                fontSize = 13.5.sp,
                                color = if (msg.isLocal) GravitPillText else GravitTextPrimary
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(500) },
                placeholder = { Text("Message room…", fontSize = 13.sp, color = GravitTextMuted) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submit() }),
                shape = CircleShape,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = GravitTextPrimary,
                    unfocusedBorderColor = GravitBorder,
                    focusedTextColor = GravitTextPrimary,
                    unfocusedTextColor = GravitTextPrimary
                ),
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(if (draft.isNotBlank()) GravitPillFill else GravitTitanium)
                    .clickable(enabled = draft.isNotBlank()) { submit() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Send",
                    tint = if (draft.isNotBlank()) GravitPillText else GravitTextMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
