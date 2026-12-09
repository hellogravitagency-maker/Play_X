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
import androidx.compose.ui.unit.sp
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
    onRespondReadyCheck: (Boolean) -> Unit = {},
    onForceReadyCheckStart: () -> Unit = {},
    onOpenQueue: () -> Unit = onOpenSecuritySheet,
    drawModeActive: Boolean = false,
    onToggleDrawMode: () -> Unit = {},
    onSetVoiceTalking: (Boolean) -> Unit = {},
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

        val rc = sessionState.readyCheck
        if (rc != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(GxTokens.Radius.dock))
                    .background(hudFill)
                    .border(Dp.Hairline, GxTokens.Colors.VideoHud.border, RoundedCornerShape(GxTokens.Radius.dock))
                    .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s4)
                    .testTag("jam_ready_check_hud"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
            ) {
                Text(
                    text = "Ready? (${rc.readyCount}/${rc.totalCount})",
                    style = GxType.Caption,
                    color = GxTokens.Colors.VideoHud.text
                )
                val btnEnabled = if (sessionState.isHost) rc.canForceStart else true
                val btnLabel = when {
                    sessionState.isHost -> "Start"
                    rc.localReady -> "Ready ✓"
                    else -> "Ready"
                }
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = GxTokens.Size.touchTargetAndroid, minHeight = GxTokens.Size.touchTargetAndroid)
                        .clip(RoundedCornerShape(GxTokens.Radius.dock))
                        .background(
                            if (btnEnabled && !(!sessionState.isHost && rc.localReady)) {
                                GxTokens.Colors.VideoHud.text
                            } else {
                                GxTokens.Colors.VideoHud.border
                            }
                        )
                        .clickable(enabled = btnEnabled) {
                            if (sessionState.isHost) {
                                onForceReadyCheckStart()
                            } else {
                                onRespondReadyCheck(!rc.localReady)
                            }
                        }
                        .padding(horizontal = GxTokens.Spacing.s12)
                        .testTag("jam_ready_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = btnLabel,
                        style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                        color = if (btnEnabled && !(!sessionState.isHost && rc.localReady)) {
                            GxTokens.Colors.VideoHud.solidFallback
                        } else {
                            GxTokens.Colors.VideoHud.text
                        }
                    )
                }
            }
        }

        val upNext = sessionState.upNextItem
        if (upNext != null && rc == null) {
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

        if (sessionState.isHost && !sessionState.roomPlaying) {
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                    .clip(RoundedCornerShape(GxTokens.Radius.dock))
                    .background(if (drawModeActive) GxTokens.Colors.VideoHud.text else hudFill)
                    .border(Dp.Hairline, GxTokens.Colors.VideoHud.border, RoundedCornerShape(GxTokens.Radius.dock))
                    .clickable(onClick = onToggleDrawMode)
                    .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s4)
                    .testTag("jam_draw_hud_pill"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (drawModeActive) "Draw ✓" else "Draw",
                    style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                    color = if (drawModeActive) GxTokens.Colors.VideoHud.solidFallback else GxTokens.Colors.VideoHud.text
                )
            }
        }

        val currentOpenMic by rememberUpdatedState(sessionState.voiceOpenMic)
        val currentLocalSpeaking by rememberUpdatedState(sessionState.localVoiceSpeaking)
        val currentOnSetVoiceTalking by rememberUpdatedState(onSetVoiceTalking)
        val anyoneSpeaking = sessionState.localVoiceSpeaking || sessionState.speakingPeerIds.any { it !in sessionState.mutedVoicePeerIds }
        val talkActive = sessionState.localVoiceSpeaking
        val talkMod = Modifier
            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
            .clip(RoundedCornerShape(GxTokens.Radius.dock))
            .background(if (talkActive) GxTokens.Colors.VideoHud.text else hudFill)
            .border(Dp.Hairline, GxTokens.Colors.VideoHud.border, RoundedCornerShape(GxTokens.Radius.dock))
            .let { base ->
                if (sessionState.voiceOpenMic) {
                    base.clickable { currentOnSetVoiceTalking(!currentLocalSpeaking) }
                } else {
                    base
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    if (!currentOpenMic) {
                                        currentOnSetVoiceTalking(true)
                                        try {
                                            tryAwaitRelease()
                                        } finally {
                                            currentOnSetVoiceTalking(false)
                                        }
                                    } else {
                                        tryAwaitRelease()
                                        currentOnSetVoiceTalking(!currentLocalSpeaking)
                                    }
                                }
                            )
                        }
                        .semantics {
                            contentDescription = "Talk"
                            onClick {
                                currentOnSetVoiceTalking(!currentLocalSpeaking)
                                true
                            }
                        }
                }
            }
            .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s4)
            .testTag("jam_talk_hud_pill")
        Row(
            modifier = talkMod,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s4)
        ) {
            if (anyoneSpeaking) {
                Box(
                    modifier = Modifier
                        .size(GxTokens.Size.syncDot)
                        .clip(CircleShape)
                        .background(GxTokens.Colors.Dark.green)
                )
            }
            Text(
                text = if (talkActive) "Talk ✓" else "Talk",
                style = GxType.Caption.copy(fontWeight = FontWeight.SemiBold),
                color = if (talkActive) GxTokens.Colors.VideoHud.solidFallback else GxTokens.Colors.VideoHud.text
            )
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
                onClose = onClose,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(GxTokens.Spacing.s16)
                    .imePadding()
            )
        }
    }
}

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
    val effectiveReduceMotion = rememberReduceMotion()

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

    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Watch together", style = GxType.Caption, color = GravitTextSecondaryAccessible)
                Text(
                    "$participantCount watching · encrypted",
                    style = GxType.Subhead.copy(fontWeight = FontWeight.SemiBold),
                    color = GravitTextPrimary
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

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
        ) {
            JAM_QUICK_REACTIONS.forEach { sym ->
                Box(
                    modifier = Modifier
                        .defaultMinSize(
                            minWidth = GxTokens.Size.touchTargetAndroid,
                            minHeight = GxTokens.Size.touchTargetAndroid
                        )
                        .clip(CircleShape)
                        .background(GravitTitanium)
                        .clickable { onSendReaction(sym) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(sym, style = GxType.Headline, color = GravitTextPrimary)
                }
            }
        }

        Spacer(Modifier.height(GxTokens.Spacing.s8))

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(vertical = GxTokens.Spacing.s4),
            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
        ) {
            if (messages.isEmpty()) {
                item {
                    Text(
                        "Messages are end-to-end encrypted.",
                        style = GxType.Footnote,
                        color = GravitTextSecondaryAccessible,
                        modifier = Modifier.padding(vertical = GxTokens.Spacing.s16)
                    )
                }
            } else {
                items(messages, key = { it.id }) { msg ->
                    val bg = if (msg.isLocal) GravitPillFill else GravitTitanium
                    val fg = if (msg.isLocal) GravitPillText else GravitTextPrimary
                    Column(
                        horizontalAlignment = if (msg.isLocal) Alignment.End else Alignment.Start,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (!msg.isLocal) {
                            Text(
                                msg.senderName,
                                style = GxType.Caption,
                                color = GravitTextSecondaryAccessible,
                                modifier = Modifier.padding(start = GxTokens.Spacing.s8, bottom = GxTokens.Spacing.s4)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(GxTokens.Radius.card))
                                .background(bg)
                                .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s8)
                        ) {
                            Text(msg.text, style = GxType.Footnote, color = fg)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(GxTokens.Spacing.s8))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
        ) {
            GravitTextField(
                value = draft,
                onValueChange = { draft = it.take(500) },
                placeholder = "Message...",
                fillColor = GravitTitanium,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submit() }),
                modifier = Modifier.weight(1f)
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
                    .background(if (draft.isNotBlank()) GravitPillFill else GravitTitanium)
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

val JAM_DRAW_COLORS: List<Color> = listOf(
    GxTokens.Colors.Light.red,
    GxTokens.Colors.Dark.blue,
    GxTokens.Colors.Dark.green
)

@Composable
fun JamDrawOnPauseOverlay(
    strokes: List<DrawStrokePayload>,
    roomPlaying: Boolean,
    canDraw: Boolean,
    drawModeActive: Boolean,
    selectedColorIdx: Int,
    onCommitStroke: (strokeId: String, colorIdx: Int, points: List<DrawPoint>) -> Unit,
    modifier: Modifier = Modifier
) {
    if (roomPlaying) return
    val activePoints = remember { mutableStateListOf<DrawPoint>() }
    var strokeSeq by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current

    val interactive = canDraw && drawModeActive
    val pointerMod = if (interactive) {
        Modifier.pointerInput(selectedColorIdx, canDraw, drawModeActive) {
            detectDragGestures(
                onDragStart = { offset ->
                    activePoints.clear()
                    val w = size.width.coerceAtLeast(1).toFloat()
                    val h = size.height.coerceAtLeast(1).toFloat()
                    activePoints += DrawPoint(
                        x = (offset.x / w).coerceIn(0f, 1f),
                        y = (offset.y / h).coerceIn(0f, 1f)
                    )
                },
                onDrag = { change, _ ->
                    change.consume()
                    val w = size.width.coerceAtLeast(1).toFloat()
                    val h = size.height.coerceAtLeast(1).toFloat()
                    if (activePoints.size < 256) {
                        activePoints += DrawPoint(
                            x = (change.position.x / w).coerceIn(0f, 1f),
                            y = (change.position.y / h).coerceIn(0f, 1f)
                        )
                    }
                },
                onDragEnd = {
                    if (activePoints.isNotEmpty()) {
                        strokeSeq++
                        onCommitStroke(
                            "d-${System.currentTimeMillis()}-$strokeSeq",
                            selectedColorIdx.coerceIn(0, 2),
                            activePoints.toList()
                        )
                    }
                    activePoints.clear()
                },
                onDragCancel = {
                    activePoints.clear()
                }
            )
        }
    } else {
        Modifier
    }

    if (strokes.isEmpty() && !interactive) return

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .then(pointerMod)
            .testTag("jam_draw_canvas")
    ) {
        val strokePx = with(density) { GxTokens.Spacing.s4.toPx() }
        fun paintPoints(pts: List<DrawPoint>, cIdx: Int) {
            if (pts.isEmpty()) return
            val color = JAM_DRAW_COLORS.getOrElse(cIdx.coerceIn(0, 2)) { JAM_DRAW_COLORS[0] }
            if (pts.size == 1) {
                drawCircle(
                    color = color,
                    radius = strokePx * 0.5f,
                    center = androidx.compose.ui.geometry.Offset(pts[0].x * size.width, pts[0].y * size.height)
                )
                return
            }
            val path = Path().apply {
                moveTo(pts[0].x * size.width, pts[0].y * size.height)
                for (i in 1 until pts.size) {
                    lineTo(pts[i].x * size.width, pts[i].y * size.height)
                }
            }
            drawPath(
                path = path,
                color = color,
                style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
        strokes.forEach { s -> paintPoints(s.points, s.colorIdx) }
        if (activePoints.isNotEmpty()) {
            paintPoints(activePoints, selectedColorIdx)
        }
    }
}
