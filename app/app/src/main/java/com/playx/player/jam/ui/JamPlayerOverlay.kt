package com.playx.player.jam.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import com.playx.player.jam.domain.DrawPoint
import com.playx.player.jam.domain.DrawStrokePayload
import com.playx.player.jam.domain.JamChatMessage
import com.playx.player.jam.domain.JamFloatingReaction
import com.playx.player.jam.domain.JamParticipant
import com.playx.player.jam.domain.JamSessionState
import com.playx.player.ui.components.GravitGlassSurface
import com.playx.player.ui.components.GravitMotion
import com.playx.player.ui.components.GravitProfileAvatar
import com.playx.player.ui.components.GravitTextField
import com.playx.player.ui.components.rememberReduceMotion
import com.playx.player.ui.components.rememberReduceTransparency
import com.playx.player.ui.theme.GravitPillFill
import com.playx.player.ui.theme.GravitPillText
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondaryAccessible
import com.playx.player.ui.theme.GravitTitanium
import com.playx.player.ui.theme.GxTokens
import com.playx.player.ui.theme.GxType
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

val JAM_QUICK_REACTIONS = listOf("♥", "★", "👏", "😂", "😮", "🔥")

private enum class ParticipantSyncState(val label: String) {
    IN_SYNC("in sync"),
    CATCHING_UP("catching up"),
    STALLED("stalled")
}

private fun participantSyncState(p: JamParticipant, sessionState: JamSessionState): ParticipantSyncState {
    if (p.catchingUp) {
        return ParticipantSyncState.CATCHING_UP
    }
    if (p.isBuffering || (!p.isHost && abs(p.driftMs) > 300L)) {
        return ParticipantSyncState.STALLED
    }
    if (!p.isHost && (!sessionState.clockSynced || abs(p.driftMs) > 80L)) {
        return ParticipantSyncState.CATCHING_UP
    }
    return ParticipantSyncState.IN_SYNC
}

/**
 * Minimal top-right Jam overlay:
 * - Overlapping 28 dp participant avatars (-8 dp overlap), each with a 6 dp sync status dot
 *   (#34C759 green in sync, #FF9500 orange catching up, #FF3B30 red stalled)
 * - Chat trigger button and quick reaction trigger
 */
@Composable
fun JamPlayerOverlayHud(
    sessionState: JamSessionState,
    unreadChatCount: Int,
    showHudChip: Boolean,
    onOpenSecuritySheet: () -> Unit,
    onOpenChat: () -> Unit,
    onSendReaction: (String) -> Unit,
    onSaveFriend: (peerId: String) -> Unit,
    onIgnoreFriend: (peerId: String) -> Unit,
    onForceResync: () -> Unit,
    onOpenQueue: () -> Unit = onOpenSecuritySheet,
    modifier: Modifier = Modifier
) {
    if (!sessionState.active) return

    val reduceTransparency = rememberReduceTransparency()
    val hudFill = if (reduceTransparency) GxTokens.Colors.VideoHud.solidFallback else GxTokens.Colors.VideoHud.glass
    var showReactionPicker by remember { mutableStateOf(false) }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
    ) {
        if (showHudChip) {
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                    .clip(RoundedCornerShape(GxTokens.Radius.dock))
                    .background(hudFill)
                    .border(Dp.Hairline, GxTokens.Colors.VideoHud.border, RoundedCornerShape(GxTokens.Radius.dock))
                    .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s4),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
            ) {
                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                        .clip(RoundedCornerShape(GxTokens.Radius.dock))
                        .clickable(onClick = onOpenSecuritySheet)
                        .testTag("jam_participant_cluster")
                        .padding(horizontal = GxTokens.Spacing.s4),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    if (sessionState.participants.isNotEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(-GxTokens.Size.avatarOverlap)
                        ) {
                            val shown = sessionState.participants.take(5)
                            shown.forEach { participant ->
                                val syncState = participantSyncState(participant, sessionState)
                                val dotColor = when (syncState) {
                                    ParticipantSyncState.IN_SYNC -> GxTokens.Colors.Light.green
                                    ParticipantSyncState.CATCHING_UP -> GxTokens.Colors.Light.orange
                                    ParticipantSyncState.STALLED -> GxTokens.Colors.Light.red
                                }
                                Box(
                                    modifier = Modifier
                                        .size(GxTokens.Size.jamAvatar)
                                        .semantics {
                                            contentDescription = "${participant.displayName}, ${syncState.label}"
                                        }
                                ) {
                                    GravitProfileAvatar(
                                        displayName = participant.displayName,
                                        colorArgb = if (participant.avatarColor != 0) participant.avatarColor.toLong() and 0xFFFFFFFFL else 0L,
                                        size = GxTokens.Size.jamAvatar,
                                        ringColor = GxTokens.Colors.VideoHud.solidFallback
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .size(GxTokens.Size.syncDot)
                                            .clip(CircleShape)
                                            .background(dotColor)
                                            .border(Dp.Hairline, GxTokens.Colors.VideoHud.solidFallback, CircleShape)
                                            .testTag("jam_sync_dot_${participant.id}")
                                    )
                                }
                            }
                        }
                        if (sessionState.participants.size > 5) {
                            Text(
                                text = "+${sessionState.participants.size - 5}",
                                style = GxType.Caption,
                                color = GxTokens.Colors.VideoHud.text
                            )
                        }
                    } else {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Watch party details",
                            tint = GxTokens.Colors.VideoHud.text,
                            modifier = Modifier.size(GxTokens.Spacing.s16)
                        )
                    }
                }

                IconButton(
                    onClick = onOpenChat,
                    modifier = Modifier
                        .defaultMinSize(
                            minWidth = GxTokens.Size.touchTargetAndroid,
                            minHeight = GxTokens.Size.touchTargetAndroid
                        )
                        .testTag("jam_chat_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.ChatBubbleOutline,
                            contentDescription = if (unreadChatCount > 0) "Open chat ($unreadChatCount unread)" else "Open chat",
                            tint = GxTokens.Colors.VideoHud.text,
                            modifier = Modifier.size(GxTokens.Spacing.s20)
                        )
                        if (unreadChatCount > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(GxTokens.Size.syncDot)
                                    .clip(CircleShape)
                                    .background(GxTokens.Colors.Light.orange)
                            )
                        }
                    }
                }

                IconButton(
                    onClick = { showReactionPicker = !showReactionPicker },
                    modifier = Modifier
                        .defaultMinSize(
                            minWidth = GxTokens.Size.touchTargetAndroid,
                            minHeight = GxTokens.Size.touchTargetAndroid
                        )
                        .testTag("jam_reactions_toggle")
                ) {
                    Icon(
                        imageVector = Icons.Default.Mood,
                        contentDescription = "Send reaction",
                        tint = GxTokens.Colors.VideoHud.text,
                        modifier = Modifier.size(GxTokens.Spacing.s20)
                    )
                }
            }
        }

        val upNext = sessionState.upNextItem
        if (upNext != null) {
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                    .clip(RoundedCornerShape(GxTokens.Radius.chip))
                    .background(hudFill)
                    .border(Dp.Hairline, GxTokens.Colors.VideoHud.border, RoundedCornerShape(GxTokens.Radius.chip))
                    .clickable(onClick = onOpenQueue)
                    .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s4)
                    .testTag("jam_up_next_hud"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
            ) {
                Text(
                    text = "Up next: ${upNext.title}",
                    style = GxType.Caption,
                    color = GxTokens.Colors.VideoHud.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        val banner = sessionState.statusBanner
        if (!banner.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(GxTokens.Radius.chip))
                    .background(hudFill)
                    .border(Dp.Hairline, GxTokens.Colors.VideoHud.border, RoundedCornerShape(GxTokens.Radius.chip))
                    .clickable(onClick = onOpenSecuritySheet)
                    .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s4)
                    .testTag("jam_status_banner")
            ) {
                Text(
                    text = banner,
                    style = GxType.Caption,
                    color = GxTokens.Colors.VideoHud.text
                )
            }
        }

        if (!sessionState.waitingForName.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(GxTokens.Radius.chip))
                    .background(hudFill)
                    .border(Dp.Hairline, GxTokens.Colors.VideoHud.border, RoundedCornerShape(GxTokens.Radius.chip))
                    .clickable(onClick = onForceResync)
                    .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s4)
            ) {
                Text(
                    text = "Buffering: ${sessionState.waitingForName}",
                    style = GxType.Caption,
                    color = GxTokens.Colors.VideoHud.text
                )
            }
        }

        AnimatedVisibility(visible = showReactionPicker) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(GxTokens.Radius.dock))
                    .background(hudFill)
                    .border(Dp.Hairline, GxTokens.Colors.VideoHud.border, RoundedCornerShape(GxTokens.Radius.dock))
                    .padding(horizontal = GxTokens.Spacing.s8, vertical = GxTokens.Spacing.s4),
                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
            ) {
                JAM_QUICK_REACTIONS.forEach { symbol ->
                    Box(
                        modifier = Modifier
                            .defaultMinSize(
                                minWidth = GxTokens.Size.touchTargetAndroid,
                                minHeight = GxTokens.Size.touchTargetAndroid
                            )
                            .clip(CircleShape)
                            .clickable {
                                onSendReaction(symbol)
                                showReactionPicker = false
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(text = symbol, style = GxType.Headline, color = GxTokens.Colors.VideoHud.text)
                    }
                }
            }
        }
    }
}

/**
 * Bottom-left fading chat bubbles over video. Tapping any bubble opens the full chat sheet.
 */
@Composable
fun JamFloatingChatOverlay(
    messages: List<JamChatMessage>,
    reduceMotion: Boolean,
    onOpenChat: () -> Unit,
    modifier: Modifier = Modifier,
    bubbleLifetimeMs: Long = 4500L
) {
    val reduceTransparency = rememberReduceTransparency()
    val bubbleFill = if (reduceTransparency) GxTokens.Colors.VideoHud.solidFallback else GxTokens.Colors.VideoHud.glass
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(messages.lastOrNull()?.id, bubbleLifetimeMs) {
        while (true) {
            nowMs = System.currentTimeMillis()
            val latest = messages.lastOrNull() ?: break
            val remaining = (latest.sentAtMs + bubbleLifetimeMs) - nowMs
            if (remaining <= 0L) break
            delay(remaining.coerceAtMost(500L))
        }
    }

    val visibleMessages = remember(messages, nowMs, bubbleLifetimeMs) {
        messages
            .filter { msg -> nowMs - msg.sentAtMs < bubbleLifetimeMs }
            .takeLast(3)
    }

    AnimatedVisibility(
        visible = visibleMessages.isNotEmpty(),
        enter = if (reduceMotion) fadeIn(snap()) else fadeIn(tween(GxTokens.Motion.fadeDurationMs)),
        exit = if (reduceMotion) fadeOut(snap()) else fadeOut(tween(GxTokens.Motion.fadeDurationMs)),
        modifier = modifier.testTag("jam_floating_chat_overlay")
    ) {
        Column(
            modifier = Modifier.widthIn(max = GxTokens.Spacing.s48 * 6),
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8),
            horizontalAlignment = Alignment.Start
        ) {
            visibleMessages.forEach { msg ->
                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                        .clip(RoundedCornerShape(GxTokens.Radius.card))
                        .background(bubbleFill)
                        .border(Dp.Hairline, GxTokens.Colors.VideoHud.border, RoundedCornerShape(GxTokens.Radius.card))
                        .clickable(onClick = onOpenChat)
                        .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s8)
                        .testTag("jam_floating_chat_bubble_${msg.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    Column {
                        Text(
                            text = msg.senderName,
                            style = GxType.Caption,
                            color = GxTokens.Colors.Light.orange,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = msg.text,
                            style = GxType.Footnote,
                            color = GxTokens.Colors.VideoHud.text,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun JamReadyCountdownOverlay(
    countdownSec: Int?,
    modifier: Modifier = Modifier
) {
    if (countdownSec == null) return
    val reduceTransparency = rememberReduceTransparency()
    val fill = if (reduceTransparency) GxTokens.Colors.VideoHud.solidFallback else GxTokens.Colors.VideoHud.glass
    Box(
        modifier = modifier
            .size(GxTokens.Spacing.s48 * 2)
            .clip(CircleShape)
            .background(fill)
            .border(Dp.Hairline, GxTokens.Colors.VideoHud.border, CircleShape)
            .testTag("jam_countdown_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = countdownSec.toString(),
            style = GxType.LargeTitle,
            color = GxTokens.Colors.VideoHud.text
        )
    }
}

@Composable
fun JamFloatingReactionsOverlay(
    reactions: List<JamFloatingReaction>,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        reactions.forEach { reaction ->
            val yAnim = remember(reaction.id) { Animatable(0f) }
            val alphaAnim = remember(reaction.id) { Animatable(1f) }
            LaunchedEffect(reaction.id, reduceMotion) {
                if (!reduceMotion) {
                    yAnim.animateTo(-140f, tween(1500))
                }
                alphaAnim.animateTo(0f, tween(if (reduceMotion) 400 else 1500))
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .offset { IntOffset(0, yAnim.value.roundToInt()) }
                    .alpha(alphaAnim.value)
                    .clip(RoundedCornerShape(GxTokens.Radius.card))
                    .background(GxTokens.Colors.VideoHud.glass)
                    .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s4)
            ) {
                Text(reaction.symbol, style = GxType.Title, color = GxTokens.Colors.VideoHud.text)
                Text(
                    reaction.senderName,
                    style = GxType.Caption,
                    color = GxTokens.Colors.VideoHud.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun JamLandscapeChatDrawer(
    visible: Boolean,
    participantCount: Int,
    messages: List<JamChatMessage>,
    reduceMotion: Boolean,
    onSendMessage: (String) -> Unit,
    onSendReaction: (String) -> Unit,
    onWatchLink: ((String) -> Unit)? = null,
    canSwitchVideo: Boolean = false,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = if (reduceMotion) fadeIn(snap()) else slideInHorizontally(GravitMotion.sheetSpring()) { it } + fadeIn(GravitMotion.uiSpring()),
        exit = if (reduceMotion) fadeOut(snap()) else slideOutHorizontally(GravitMotion.sheetSpring()) { it } + fadeOut(GravitMotion.uiSpring()),
        modifier = modifier
            .fillMaxHeight()
            .width(GxTokens.Spacing.s48 * 7)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(vertical = GxTokens.Spacing.s12, horizontal = GxTokens.Spacing.s12)
    ) {
        GravitGlassSurface(
            shape = RoundedCornerShape(GxTokens.Radius.sheet),
            modifier = Modifier.fillMaxSize()
        ) {
            JamChatPanelContent(
                participantCount = participantCount,
                messages = messages,
                onSendMessage = onSendMessage,
                onSendReaction = onSendReaction,
                onWatchLink = onWatchLink,
                canSwitchVideo = canSwitchVideo,
                onClose = onClose,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(GxTokens.Spacing.s16)
                    .imePadding()
            )
        }
    }
}

private fun jamFormatChatTime(sentAtMs: Long): String {
    if (sentAtMs <= 0L) return ""
    val secs = ((sentAtMs / 1000L) % 86400L + 86400L) % 86400L
    val h = secs / 3600L
    val m = (secs % 3600L) / 60L
    return String.format(java.util.Locale.US, "%02d:%02d", h, m)
}

@Composable
fun JamChatPanelContent(
    participantCount: Int,
    messages: List<JamChatMessage>,
    onSendMessage: (String) -> Unit,
    onSendReaction: (String) -> Unit,
    onWatchLink: ((String) -> Unit)? = null,
    canSwitchVideo: Boolean = false,
    onClose: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val effectiveReduceMotion = rememberReduceMotion()
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()
    val isAtBottom by androidx.compose.runtime.remember(listState, messages.size) {
        androidx.compose.runtime.derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            messages.isEmpty() || lastVisible >= messages.lastIndex - 1
        }
    }

    LaunchedEffect(messages.size, effectiveReduceMotion) {
        if (messages.isNotEmpty()) {
            if (effectiveReduceMotion) {
                listState.scrollToItem(messages.lastIndex)
            } else {
                listState.animateScrollToItem(messages.lastIndex)
            }
        }
    }

    fun submit() {
        val clean = draft.trim()
        if (clean.isNotEmpty()) {
            onSendMessage(clean)
            draft = ""
        }
    }

    Column(modifier = modifier.testTag("jam_chat_panel")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s2)) {
                Text(
                    text = "Room Chat",
                    style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                    color = GravitTextPrimary
                )
                Text(
                    text = "$participantCount watching · encrypted",
                    style = GxType.Caption,
                    color = GravitTextSecondaryAccessible
                )
            }
            if (onClose != null) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.defaultMinSize(
                        minWidth = GxTokens.Size.touchTargetAndroid,
                        minHeight = GxTokens.Size.touchTargetAndroid
                    )
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close chat", tint = GravitTextPrimary)
                }
            }
        }

        Spacer(Modifier.height(GxTokens.Spacing.s8))

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = GxTokens.Spacing.s4),
                verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s2)
            ) {
                if (messages.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillParentMaxWidth()
                                .padding(vertical = GxTokens.Spacing.s24),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
                            ) {
                                Text(
                                    text = "Room Chat",
                                    style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                                    color = GravitTextPrimary
                                )
                                Text(
                                    text = "Messages are end-to-end encrypted and clear when Watch Together ends.",
                                    style = GxType.Footnote,
                                    color = GravitTextSecondaryAccessible,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    }
                } else {
                    items(messages.size, key = { idx -> messages[idx].id }) { idx ->
                        val msg = messages[idx]
                        val prevSame = idx > 0 &&
                            messages[idx - 1].isLocal == msg.isLocal &&
                            (if (msg.senderId.isNotBlank() && messages[idx - 1].senderId.isNotBlank()) {
                                messages[idx - 1].senderId == msg.senderId
                            } else {
                                messages[idx - 1].senderName == msg.senderName
                            }) &&
                            kotlin.math.abs(msg.sentAtMs - messages[idx - 1].sentAtMs) < 120_000L
                        val nextSame = idx + 1 < messages.size &&
                            messages[idx + 1].isLocal == msg.isLocal &&
                            (if (msg.senderId.isNotBlank() && messages[idx + 1].senderId.isNotBlank()) {
                                messages[idx + 1].senderId == msg.senderId
                            } else {
                                messages[idx + 1].senderName == msg.senderName
                            }) &&
                            kotlin.math.abs(messages[idx + 1].sentAtMs - msg.sentAtMs) < 120_000L

                        val topPad = if (idx == 0) GxTokens.Spacing.s2 else if (prevSame) GxTokens.Spacing.s2 else GxTokens.Spacing.s10
                        val bg = if (msg.isLocal) GravitPillFill else GravitTitanium
                        val fg = if (msg.isLocal) GravitPillText else GravitTextPrimary
                        val bubbleShape = if (msg.isLocal) {
                            RoundedCornerShape(
                                topStart = 16.dp,
                                bottomStart = 16.dp,
                                topEnd = if (prevSame) 6.dp else 16.dp,
                                bottomEnd = if (nextSame) 6.dp else 4.dp
                            )
                        } else {
                            RoundedCornerShape(
                                topEnd = 16.dp,
                                bottomEnd = 16.dp,
                                topStart = if (prevSame) 6.dp else 16.dp,
                                bottomStart = if (nextSame) 6.dp else 4.dp
                            )
                        }
                        val detectedLink = com.playx.player.download.PlaylistLinkDetector.extractFirstHttpUrl(msg.text)
                        val timeText = if (!nextSame) jamFormatChatTime(msg.sentAtMs) else ""

                        if (msg.isLocal) {
                            Column(
                                horizontalAlignment = Alignment.End,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = topPad)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(bubbleShape)
                                        .background(bg)
                                        .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s8)
                                ) {
                                    Text(msg.text, style = GxType.Footnote, color = fg)
                                }
                                if (detectedLink != null && onWatchLink != null) {
                                    Spacer(Modifier.height(GxTokens.Spacing.s4))
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(GxTokens.Radius.pill))
                                            .background(GravitTitanium)
                                            .clickable { onWatchLink(detectedLink) }
                                            .padding(horizontal = GxTokens.Spacing.s10, vertical = GxTokens.Spacing.s4)
                                            .testTag("jam_chat_link_action")
                                    ) {
                                        Text(
                                            text = if (canSwitchVideo) "Watch link" else "Queue link",
                                            style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                                            color = GravitTextPrimary
                                        )
                                    }
                                }
                                if (timeText.isNotEmpty()) {
                                    Text(
                                        text = timeText,
                                        style = GxType.Caption,
                                        color = GravitTextSecondaryAccessible,
                                        modifier = Modifier.padding(top = GxTokens.Spacing.s2, end = GxTokens.Spacing.s4)
                                    )
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = topPad),
                                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8),
                                verticalAlignment = Alignment.Top
                            ) {
                                if (!prevSame) {
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .clip(CircleShape)
                                            .background(GravitTitanium),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = msg.senderName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                                            style = GxType.Caption.copy(fontWeight = FontWeight.Bold),
                                            color = GravitTextPrimary
                                        )
                                    }
                                } else {
                                    Spacer(Modifier.width(26.dp))
                                }
                                Column(horizontalAlignment = Alignment.Start) {
                                    if (!prevSame) {
                                        Text(
                                            text = msg.senderName,
                                            style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                                            color = GravitTextSecondaryAccessible,
                                            modifier = Modifier.padding(start = GxTokens.Spacing.s4, bottom = GxTokens.Spacing.s2)
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(bubbleShape)
                                            .background(bg)
                                            .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s8)
                                    ) {
                                        Text(msg.text, style = GxType.Footnote, color = fg)
                                    }
                                    if (detectedLink != null && onWatchLink != null) {
                                        Spacer(Modifier.height(GxTokens.Spacing.s4))
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(GxTokens.Radius.pill))
                                                .background(GravitTitanium)
                                                .clickable { onWatchLink(detectedLink) }
                                                .padding(horizontal = GxTokens.Spacing.s10, vertical = GxTokens.Spacing.s4)
                                                .testTag("jam_chat_link_action")
                                        ) {
                                            Text(
                                                text = if (canSwitchVideo) "Watch link" else "Queue link",
                                                style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                                                color = GravitTextPrimary
                                            )
                                        }
                                    }
                                    if (timeText.isNotEmpty()) {
                                        Text(
                                            text = timeText,
                                            style = GxType.Caption,
                                            color = GravitTextSecondaryAccessible,
                                            modifier = Modifier.padding(top = GxTokens.Spacing.s2, start = GxTokens.Spacing.s4)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (!isAtBottom && messages.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = GxTokens.Spacing.s6)
                        .clip(RoundedCornerShape(GxTokens.Radius.pill))
                        .background(GravitPillFill)
                        .clickable {
                            coroutineScope.launch {
                                listState.animateScrollToItem(messages.lastIndex)
                            }
                        }
                        .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s4)
                ) {
                    Text(
                        text = "Latest",
                        style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                        color = GravitPillText
                    )
                }
            }
        }

        Spacer(Modifier.height(GxTokens.Spacing.s8))

        // Compact bottom reaction bar right above the capsule composer
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
        ) {
            JAM_QUICK_REACTIONS.forEach { sym ->
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 36.dp, minHeight = 32.dp)
                        .clip(RoundedCornerShape(GxTokens.Radius.pill))
                        .background(GravitTitanium)
                        .clickable { onSendReaction(sym) }
                        .padding(horizontal = GxTokens.Spacing.s10),
                    contentAlignment = Alignment.Center
                ) {
                    Text(sym, style = GxType.Subhead, color = GravitTextPrimary)
                }
            }
        }

        Spacer(Modifier.height(GxTokens.Spacing.s8))

        // Unified capsule composer bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(GxTokens.Radius.pill))
                .background(GravitTitanium)
                .padding(start = GxTokens.Spacing.s6, end = GxTokens.Spacing.s4, top = GxTokens.Spacing.s2, bottom = GxTokens.Spacing.s2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
        ) {
            GravitTextField(
                value = draft,
                onValueChange = { draft = it.take(500) },
                placeholder = "Message room…",
                fillColor = Color.Transparent,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submit() }),
                modifier = Modifier
                    .weight(1f)
                    .testTag("jam_chat_composer")
            )
            IconButton(
                onClick = { submit() },
                enabled = draft.isNotBlank(),
                modifier = Modifier
                    .defaultMinSize(
                        minWidth = GxTokens.Size.touchTargetAndroid,
                        minHeight = GxTokens.Size.touchTargetAndroid
                    )
                    .clip(CircleShape)
                    .background(if (draft.isNotBlank()) GravitPillFill else Color.Transparent)
                    .testTag("jam_chat_send_button")
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Send message",
                    tint = if (draft.isNotBlank()) GravitPillText else GravitTextSecondaryAccessible
                )
            }
        }
    }
}
