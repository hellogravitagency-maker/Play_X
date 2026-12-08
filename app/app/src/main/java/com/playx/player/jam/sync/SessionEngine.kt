package com.playx.player.jam.sync

import com.playx.player.jam.domain.BufferingPayload
import com.playx.player.jam.domain.ChatPayload
import com.playx.player.jam.domain.ClockPingPayload
import com.playx.player.jam.domain.ClockPongPayload
import com.playx.player.jam.domain.JamCborCodec
import com.playx.player.jam.domain.JamChatMessage
import com.playx.player.jam.domain.JamClock
import com.playx.player.jam.domain.JamControlMode
import com.playx.player.jam.domain.JamFloatingReaction
import com.playx.player.jam.domain.JamFrame
import com.playx.player.jam.domain.JamFrameType
import com.playx.player.jam.domain.JamParticipant
import com.playx.player.jam.domain.JamPlaybackPort
import com.playx.player.jam.domain.JamTransportPort
import com.playx.player.jam.domain.ParticipantSummary
import com.playx.player.jam.domain.ReactPayload
import com.playx.player.jam.domain.ReqRatePayload
import com.playx.player.jam.domain.ReqSeekPayload
import com.playx.player.jam.domain.RoomStatePayload
import kotlin.math.abs

/**
 * Pure-Kotlin room playback synchronization state machine (Host sequencer + Follower drift tracker).
 *
 * Host:
 * - Single sequencer for play/pause/seek/rate and control mode (`EVERYONE` default for <=2, `HOST_ONLY` for 3+).
 * - Schedules PLAY to start at `hostTimeMs + 300 ms`.
 * - Broadcasts `STATE` on every change and every 1000 ms as a heartbeat.
 * - Pauses the room if any participant buffers for > 500 ms ("Waiting for ..."), resuming once all are READY.
 *
 * Follower:
 * - Runs `ClockSync` + `DriftController`.
 * - Sends `REQ_PLAY`, `REQ_PAUSE`, `REQ_SEEK`, `REQ_RATE`, `BUFFERING`, `READY`.
 * - Applies scheduled PLAY delay and soft rate nudges / seeks via [JamPlaybackPort].
 */
class SessionEngine(
    private val isHost: Boolean,
    private val localParticipantId: String,
    private val localDisplayName: String,
    private val localAvatarColor: Int = 0,
    private val clock: JamClock,
    private val playback: JamPlaybackPort,
    private val transport: JamTransportPort,
    initialControlMode: JamControlMode = JamControlMode.EVERYONE,
    initialManualControlMode: Boolean = false,
    initialPauseOnBuffer: Boolean = true,
    initialTightSync: Boolean = false,
    private val onChatMessage: (JamChatMessage) -> Unit = {},
    private val onFloatingReaction: (JamFloatingReaction) -> Unit = {},
    private val onStateSnapshot: (Snapshot) -> Unit = {}
) {
    companion object {
        const val MAX_PARTICIPANTS = 8
        const val MAX_GUESTS = MAX_PARTICIPANTS - 1
        const val PLAY_SCHEDULE_DELAY_MS = 180L
        const val HEARTBEAT_INTERVAL_MS = 500L
        const val BUFFER_PAUSE_THRESHOLD_MS = 500L
        const val BUFFER_TOGGLE_WINDOW_MS = 10_000L
        const val SNAPSHOT_TICK_MS = 250L
    }

    data class Snapshot(
        val roomPlaying: Boolean,
        val roomRate: Float,
        val controlMode: JamControlMode,
        val waitingForName: String?,
        val driftMs: Long,
        val rttMs: Long,
        val participants: List<JamParticipant>,
        val localCanControl: Boolean = true,
        val allowViewerVideoChange: Boolean = false,
        val activeSourcePeerId: String = "",
        val roomPositionMs: Long = 0L,
        val clockSynced: Boolean = true,
        val pauseOnBuffer: Boolean = true
    )

    private var outgoingSeq = 0L
    private var roomStateSeq = 0L
    private var controlMode = initialControlMode
    private var controlModeManuallySet = initialManualControlMode
    private var pauseOnBuffer = initialPauseOnBuffer
    private var allowViewerVideoChange = false
    private var activeSourcePeerId = if (isHost) localParticipantId else ""

    private val participants = LinkedHashMap<String, JamParticipant>()
    private val bufferingStartedAt = HashMap<String, Long>()
    private val bufferToggleTimesMs = ArrayDeque<Long>()
    private var pausedByBuffering = false
    private var resumeAfterBuffer = false
    private var waitingForName: String? = null

    private var authorState = RoomStatePayload(
        playing = false,
        positionMs = 0L,
        rate = 1.0f,
        hostTimeMs = clock.elapsedRealtimeMs(),
        controlMode = controlMode,
        stateSeq = 0L
    )
    private var lastHeartbeatAtMs = 0L
    private var hostScheduledPlayAtMs: Long? = null
    private var hostScheduledPlayPosMs: Long = 0L

    // Follower state
    val clockSync = ClockSync()
    val driftController = DriftController(tightSync = initialTightSync)
    private var lastKnownHostState: RoomStatePayload? = null
    private var followerScheduledPlayAtLocalMs: Long? = null
    private var lastAppliedSpeed: Float = 1.0f
    private var lastDriftMs: Long = 0L
    private var localBuffering: Boolean = false
    private var lastSeekAppliedAtMs: Long = Long.MIN_VALUE
    private var lastSeekTargetMs: Long = 0L
    private var lastSnapshotEmitAtMs: Long = Long.MIN_VALUE
    private var localChatCounter = 0L
    private var localReactionCounter = 0L
    private val seenChatIds = LinkedHashSet<String>()
    private val seenReactionIds = LinkedHashSet<Long>()

    init {
        participants[localParticipantId] = JamParticipant(
            id = localParticipantId,
            displayName = localDisplayName,
            avatarColor = localAvatarColor,
            isHost = isHost,
            fileMatched = true
        )
    }

    fun canAcceptParticipant(participantId: String): Boolean {
        return participants.containsKey(participantId) || participants.size < MAX_PARTICIPANTS
    }

    fun upsertParticipant(participant: JamParticipant): Boolean {
        if (isHost && !canAcceptParticipant(participant.id)) {
            return false
        }
        participants[participant.id] = participant
        if (isHost && !controlModeManuallySet && participants.size >= 3 && controlMode != JamControlMode.HOST_ONLY) {
            controlMode = JamControlMode.HOST_ONLY
            broadcastCurrentHostState(force = true)
        } else if (isHost) {
            broadcastCurrentHostState(force = true)
        }
        emitSnapshot()
        return true
    }

    fun removeParticipant(participantId: String) {
        participants.remove(participantId)
        bufferingStartedAt.remove(participantId)
        if (isHost) {
            evaluateBufferingGate(clock.elapsedRealtimeMs())
            broadcastCurrentHostState(force = true)
        }
        emitSnapshot()
    }

    fun sendChat(rawText: String) {
        val text = rawText.trim().take(500)
        if (text.isEmpty()) return
        val now = clock.elapsedRealtimeMs()
        localChatCounter++
        val msgId = "$localParticipantId-$now-$localChatCounter"
        val payload = ChatPayload(
            messageId = msgId,
            senderId = localParticipantId,
            senderName = localDisplayName,
            text = text
        )
        seenChatIds.add(msgId)
        onChatMessage(
            JamChatMessage(
                id = msgId,
                senderId = localParticipantId,
                senderName = localDisplayName,
                text = text,
                sentAtMs = now,
                isLocal = true
            )
        )
        val encoded = JamCborCodec.encodePayload(payload)
        if (isHost) {
            transport.broadcast(nextFrame(JamFrameType.CHAT, encoded))
        } else {
            sendFrameToHost(JamFrameType.CHAT, encoded)
        }
    }

    fun sendReaction(symbol: String) {
        val clean = symbol.trim().take(8)
        if (clean.isEmpty()) return
        val now = clock.elapsedRealtimeMs()
        localReactionCounter++
        val reactionId = (localParticipantId.hashCode().toLong() shl 24) xor (now + localReactionCounter)
        val payload = ReactPayload(
            reactionId = reactionId,
            senderId = localParticipantId,
            senderName = localDisplayName,
            symbol = clean
        )
        seenReactionIds.add(reactionId)
        onFloatingReaction(
            JamFloatingReaction(
                id = reactionId,
                senderName = localDisplayName,
                symbol = clean,
                createdAtMs = now
            )
        )
        val encoded = JamCborCodec.encodePayload(payload)
        if (isHost) {
            transport.broadcast(nextFrame(JamFrameType.REACT, encoded))
        } else {
            sendFrameToHost(JamFrameType.REACT, encoded)
        }
    }

    fun setControlMode(mode: JamControlMode) {
        if (!isHost) return
        controlModeManuallySet = true
        controlMode = mode
        broadcastCurrentHostState(force = true)
        emitSnapshot()
    }

    fun canPeerControl(peerId: String): Boolean {
        val participant = participants[peerId]
        if (participant?.isHost == true) return true
        if (isHost && peerId == localParticipantId) return true
        return controlMode == JamControlMode.EVERYONE || participant?.canControl == true
    }

    fun canLocalControl(): Boolean = canPeerControl(localParticipantId)

    fun isPeerAuthorizedForVideoChange(peerId: String): Boolean {
        if (participants[peerId]?.isHost == true || (isHost && peerId == localParticipantId)) return true
        return allowViewerVideoChange && canPeerControl(peerId)
    }

    fun isLocalAuthorizedForVideoChange(): Boolean = isHost || isPeerAuthorizedForVideoChange(localParticipantId)

    fun setPeerControl(peerId: String, allowed: Boolean) {
        if (!isHost || peerId == localParticipantId) return
        val existing = participants[peerId] ?: return
        if (existing.canControl == allowed) return
        participants[peerId] = existing.copy(canControl = allowed)
        broadcastCurrentHostState(force = true)
        emitSnapshot()
    }

    fun setAllowViewerVideoChange(allowed: Boolean) {
        if (!isHost || allowViewerVideoChange == allowed) return
        allowViewerVideoChange = allowed
        broadcastCurrentHostState(force = true)
        emitSnapshot()
    }

    fun setPauseOnBuffer(enabled: Boolean) {
        if (!isHost || pauseOnBuffer == enabled) return
        pauseOnBuffer = enabled
        if (!enabled && pausedByBuffering) {
            pausedByBuffering = false
            waitingForName = null
            if (resumeAfterBuffer) {
                resumeAfterBuffer = false
                scheduleHostPlay(playback.currentPositionMs.coerceAtLeast(0L))
                return
            } else {
                broadcastCurrentHostState(force = true)
            }
        }
        emitSnapshot()
    }

    fun forceResync() {
        val now = clock.elapsedRealtimeMs()
        if (isHost) {
            broadcastCurrentHostState(force = true)
            emitSnapshot()
            return
        }
        clockSync.resetBurstKeepSynced()
        driftController.reset()
        lastSeekAppliedAtMs = Long.MIN_VALUE
        val state = lastKnownHostState
        if (state != null) {
            val expected = if (clockSync.isSynced) {
                driftController.expectedPositionMs(state, clockSync.localToHostMs(now)).coerceAtLeast(0L)
            } else {
                state.positionMs.coerceAtLeast(0L)
            }
            emitFollowerSeek(now, expected, force = true)
            playback.applyPlaybackSpeed(state.rate)
            lastAppliedSpeed = state.rate
            if (state.playing && state.waitingForName == null) {
                if (!playback.isPlaying) playback.applyPlay()
            } else {
                if (playback.isPlaying) playback.applyPause()
            }
        }
        emitSnapshot()
    }

    fun initializeHostFromCurrentPlayback(positionMs: Long, playing: Boolean, rate: Float) {
        if (!isHost) return
        val now = clock.elapsedRealtimeMs()
        roomStateSeq++
        authorState = authorState.copy(
            playing = playing,
            positionMs = positionMs.coerceAtLeast(0L),
            rate = rate.coerceIn(0.25f, 4.0f),
            hostTimeMs = now,
            scheduledStartHostMs = null,
            controlMode = controlMode,
            stateSeq = roomStateSeq
        )
        emitSnapshot()
    }

    private fun emitFollowerSeek(now: Long, targetMs: Long, force: Boolean) {
        if (!playback.hasAttachedPlayer) return
        val clamped = targetMs.coerceAtLeast(0L)
        if (!force && lastSeekAppliedAtMs != Long.MIN_VALUE) {
            val elapsed = now - lastSeekAppliedAtMs
            if (elapsed < 2_600L && kotlin.math.abs(clamped - lastSeekTargetMs) < 1_400L) return
            if (elapsed < 2_400L) return
        }
        lastSeekAppliedAtMs = now
        lastSeekTargetMs = clamped
        playback.applySeek(clamped)
    }

    fun resetForMediaSwitch(sourcePeerId: String = localParticipantId) {
        if (!isHost) return
        activeSourcePeerId = sourcePeerId
        hostScheduledPlayAtMs = null
        pausedByBuffering = false
        resumeAfterBuffer = false
        waitingForName = null
        bufferingStartedAt.clear()
        participants.replaceAll { _, p -> p.copy(isBuffering = false) }
        playback.applyPause()
        playback.applySeek(0L)
        roomStateSeq++
        authorState = authorState.copy(
            playing = false,
            positionMs = 0L,
            hostTimeMs = clock.elapsedRealtimeMs(),
            scheduledStartHostMs = null,
            controlMode = controlMode,
            waitingForName = null,
            stateSeq = roomStateSeq,
            activeSourcePeerId = activeSourcePeerId,
            allowViewerVideoChange = allowViewerVideoChange
        )
        broadcastState(authorState)
        emitSnapshot()
    }

    fun resetFollowerDriftForSwitch() {
        followerScheduledPlayAtLocalMs = null
        driftController.reset()
        lastDriftMs = 0L
    }

    fun onLocalPlayRequest() {
        if (isHost) {
            scheduleHostPlay(playback.currentPositionMs.coerceAtLeast(0L))
        } else if (canLocalControl()) {
            sendFrameToHost(JamFrameType.REQ_PLAY)
        }
    }

    fun onLocalPauseRequest() {
        if (isHost) {
            applyHostPause(playback.currentPositionMs.coerceAtLeast(0L))
        } else if (canLocalControl()) {
            sendFrameToHost(JamFrameType.REQ_PAUSE)
        }
    }

    fun onLocalSeekRequest(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        if (isHost) {
            applyHostSeek(clamped)
        } else if (canLocalControl()) {
            sendFrameToHost(
                JamFrameType.REQ_SEEK,
                JamCborCodec.encodePayload(ReqSeekPayload(clamped))
            )
        }
    }

    fun onLocalRateRequest(rate: Float) {
        val clamped = rate.coerceIn(0.25f, 4.0f)
        if (isHost) {
            applyHostRate(clamped)
        } else if (canLocalControl()) {
            sendFrameToHost(
                JamFrameType.REQ_RATE,
                JamCborCodec.encodePayload(ReqRatePayload(clamped))
            )
        }
    }

    fun onLocalBufferingChanged(isBuffering: Boolean) {
        if (localBuffering == isBuffering) return
        localBuffering = isBuffering
        val now = clock.elapsedRealtimeMs()
        if (isHost) {
            handleBufferingUpdate(localParticipantId, isBuffering, now)
        } else {
            val type = if (isBuffering) JamFrameType.BUFFERING else JamFrameType.READY
            val payload = JamCborCodec.encodePayload(BufferingPayload(isBuffering))
            sendFrameToHost(type, payload)
        }
    }

    fun onTick() {
        val now = clock.elapsedRealtimeMs()
        if (isHost) {
            // Execute scheduled PLAY if delay elapsed
            val sched = hostScheduledPlayAtMs
            if (sched != null && now >= sched) {
                hostScheduledPlayAtMs = null
                if (!pausedByBuffering) {
                    if (abs(playback.currentPositionMs - hostScheduledPlayPosMs) > 250L) {
                        playback.applySeek(hostScheduledPlayPosMs)
                    }
                    playback.applyPlaybackSpeed(authorState.rate)
                    playback.applyPlay()
                    broadcastCurrentHostState(force = true)
                }
            }

            if (pauseOnBuffer) {
                evaluateBufferingGate(now)
            }

            if (now - lastHeartbeatAtMs >= HEARTBEAT_INTERVAL_MS) {
                broadcastCurrentHostState(force = true)
            }
            if (lastSnapshotEmitAtMs == Long.MIN_VALUE || now - lastSnapshotEmitAtMs >= SNAPSHOT_TICK_MS) {
                lastSnapshotEmitAtMs = now
                emitSnapshot()
            }
        } else {
            clockSync.nextPingIfDue(now)?.let { (pingId, t0) ->
                sendFrameToHost(
                    JamFrameType.CLOCK_PING,
                    JamCborCodec.encodePayload(ClockPingPayload(pingId = pingId, t0Ms = t0))
                )
            }

            val schedLocal = followerScheduledPlayAtLocalMs
            if (schedLocal != null && now >= schedLocal) {
                followerScheduledPlayAtLocalMs = null
                val state = lastKnownHostState
                if (state != null && state.playing && state.waitingForName == null) {
                    if (abs(playback.currentPositionMs - state.positionMs) > 250L) {
                        emitFollowerSeek(now, state.positionMs, force = true)
                    }
                    playback.applyPlaybackSpeed(state.rate)
                    lastAppliedSpeed = state.rate
                    playback.applyPlay()
                }
                emitSnapshot()
            }

            val state = lastKnownHostState
            if (state != null && clockSync.isSynced && followerScheduledPlayAtLocalMs == null && playback.hasAttachedPlayer) {
                if (state.playing && state.waitingForName == null) {
                    if (!playback.isPlaying) playback.applyPlay()
                } else {
                    if (playback.isPlaying) playback.applyPause()
                }

                if (!localBuffering) {
                    val hostNow = clockSync.localToHostMs(now)
                    when (val corr = driftController.evaluate(state, hostNow, playback.currentPositionMs)) {
                        is DriftController.Correction.None -> {
                            lastDriftMs = corr.driftMs
                            if (abs(lastAppliedSpeed - corr.nominalRate) > 0.002f) {
                                playback.applyPlaybackSpeed(corr.nominalRate)
                                lastAppliedSpeed = corr.nominalRate
                            }
                        }
                        is DriftController.Correction.RateNudge -> {
                            lastDriftMs = corr.driftMs
                            if (abs(lastAppliedSpeed - corr.targetRate) > 0.008f) {
                                playback.applyPlaybackSpeed(corr.targetRate)
                                lastAppliedSpeed = corr.targetRate
                            }
                        }
                        is DriftController.Correction.HardSeek -> {
                            lastDriftMs = corr.driftMs
                            emitFollowerSeek(now, corr.targetPositionMs, force = false)
                            if (abs(lastAppliedSpeed - corr.nominalRate) > 0.002f) {
                                playback.applyPlaybackSpeed(corr.nominalRate)
                                lastAppliedSpeed = corr.nominalRate
                            }
                        }
                    }
                }
                if (lastSnapshotEmitAtMs == Long.MIN_VALUE || now - lastSnapshotEmitAtMs >= SNAPSHOT_TICK_MS) {
                    lastSnapshotEmitAtMs = now
                    emitSnapshot()
                }
            }
        }
    }

    fun onRemoteFrame(peerId: String, frame: JamFrame) {
        val now = clock.elapsedRealtimeMs()
        if (isHost) {
            when (frame.type) {
                JamFrameType.CLOCK_PING -> {
                    val ping = JamCborCodec.decodePayload<ClockPingPayload>(frame.payload)
                    val sendTime = clock.elapsedRealtimeMs()
                    val pong = ClockPongPayload(
                        pingId = ping.pingId,
                        t0Ms = ping.t0Ms,
                        hostRecvMs = now,
                        hostSendMs = sendTime
                    )
                    transport.sendToPeer(
                        peerId,
                        nextFrame(JamFrameType.CLOCK_PONG, JamCborCodec.encodePayload(pong))
                    )
                }
                JamFrameType.REQ_PLAY -> if (canPeerControl(peerId)) {
                    scheduleHostPlay(playback.currentPositionMs.coerceAtLeast(0L))
                }
                JamFrameType.REQ_PAUSE -> if (canPeerControl(peerId)) {
                    applyHostPause(playback.currentPositionMs.coerceAtLeast(0L))
                }
                JamFrameType.REQ_SEEK -> if (canPeerControl(peerId)) {
                    val req = JamCborCodec.decodePayload<ReqSeekPayload>(frame.payload)
                    applyHostSeek(req.positionMs.coerceAtLeast(0L))
                }
                JamFrameType.REQ_RATE -> if (canPeerControl(peerId)) {
                    val req = JamCborCodec.decodePayload<ReqRatePayload>(frame.payload)
                    applyHostRate(req.rate.coerceIn(0.25f, 4.0f))
                }
                JamFrameType.BUFFERING -> {
                    handleBufferingUpdate(peerId, true, now)
                }
                JamFrameType.READY -> {
                    handleBufferingUpdate(peerId, false, now)
                }
                JamFrameType.CHAT -> {
                    val chat = runCatching { JamCborCodec.decodePayload<ChatPayload>(frame.payload) }.getOrNull() ?: return
                    val msgId = chat.messageId.ifBlank { "$peerId-${frame.sentAt}-${frame.seq}" }
                    if (seenChatIds.add(msgId)) {
                        trimSeenIds(seenChatIds)
                        val senderName = participants[peerId]?.displayName ?: chat.senderName
                        val normalized = chat.copy(messageId = msgId, senderId = peerId, senderName = senderName)
                        onChatMessage(
                            JamChatMessage(
                                id = msgId,
                                senderId = peerId,
                                senderName = senderName,
                                text = normalized.text.take(500),
                                sentAtMs = now,
                                isLocal = false
                            )
                        )
                        val relayFrame = nextFrame(JamFrameType.CHAT, JamCborCodec.encodePayload(normalized))
                        for (otherId in participants.keys) {
                            if (otherId != localParticipantId && otherId != peerId) {
                                transport.sendToPeer(otherId, relayFrame)
                            }
                        }
                    }
                }
                JamFrameType.REACT -> {
                    val react = runCatching { JamCborCodec.decodePayload<ReactPayload>(frame.payload) }.getOrNull() ?: return
                    val rId = if (react.reactionId != 0L) react.reactionId else (peerId.hashCode().toLong() shl 24) xor frame.sentAt
                    if (seenReactionIds.add(rId)) {
                        trimSeenIds(seenReactionIds)
                        val senderName = participants[peerId]?.displayName ?: react.senderName
                        val normalized = react.copy(reactionId = rId, senderId = peerId, senderName = senderName)
                        onFloatingReaction(
                            JamFloatingReaction(
                                id = rId,
                                senderName = senderName,
                                symbol = normalized.symbol.take(8),
                                createdAtMs = now
                            )
                        )
                        val relayFrame = nextFrame(JamFrameType.REACT, JamCborCodec.encodePayload(normalized))
                        for (otherId in participants.keys) {
                            if (otherId != localParticipantId && otherId != peerId) {
                                transport.sendToPeer(otherId, relayFrame)
                            }
                        }
                    }
                }
                else -> {}
            }
        } else {
            when (frame.type) {
                JamFrameType.CLOCK_PONG -> {
                    val pong = JamCborCodec.decodePayload<ClockPongPayload>(frame.payload)
                    clockSync.onPong(pong, now)
                    emitSnapshot()
                }
                JamFrameType.STATE -> {
                    val state = JamCborCodec.decodePayload<RoomStatePayload>(frame.payload)
                    val prev = lastKnownHostState
                    if (prev != null && state.stateSeq < prev.stateSeq) return
                    lastKnownHostState = state
                    controlMode = state.controlMode
                    allowViewerVideoChange = state.allowViewerVideoChange
                    if (state.activeSourcePeerId.isNotBlank()) {
                        activeSourcePeerId = state.activeSourcePeerId
                    }
                    waitingForName = state.waitingForName
                    if (state.participants.isNotEmpty()) {
                        mergeRemoteRoster(state.participants)
                    }

                    val schedHost = state.scheduledStartHostMs
                    if (schedHost != null && state.playing && state.waitingForName == null) {
                        val localStart = if (clockSync.isSynced) {
                            clockSync.hostToLocalMs(schedHost)
                        } else {
                            now + (schedHost - state.hostTimeMs).coerceIn(0L, 350L)
                        }
                        if (abs(playback.currentPositionMs - state.positionMs) > 250L) {
                            emitFollowerSeek(now, state.positionMs, force = true)
                        }
                        if (localStart > now + 20L) {
                            followerScheduledPlayAtLocalMs = localStart
                            if (playback.isPlaying) playback.applyPause()
                        } else {
                            followerScheduledPlayAtLocalMs = null
                            if (abs(lastAppliedSpeed - state.rate) > 0.002f) {
                                playback.applyPlaybackSpeed(state.rate)
                                lastAppliedSpeed = state.rate
                            }
                            if (!playback.isPlaying) playback.applyPlay()
                        }
                    } else if (!state.playing || state.waitingForName != null) {
                        followerScheduledPlayAtLocalMs = null
                        if (playback.isPlaying) playback.applyPause()
                        val expected = state.positionMs.coerceAtLeast(0L)
                        if (abs(playback.currentPositionMs - expected) > 250L) {
                            emitFollowerSeek(now, expected, force = false)
                        }
                        if (!clockSync.isSynced && abs(lastAppliedSpeed - state.rate) > 0.002f) {
                            playback.applyPlaybackSpeed(state.rate)
                            lastAppliedSpeed = state.rate
                        }
                    } else if (!clockSync.isSynced && playback.hasAttachedPlayer) {
                        val approxExpected = driftController.expectedPositionMs(state, state.hostTimeMs)
                        if (abs(playback.currentPositionMs - approxExpected) > DriftController.HARD_SEEK_THRESHOLD_MS) {
                            emitFollowerSeek(now, approxExpected + DriftController.SEEK_LEAD_COMPENSATION_MS, force = false)
                        }
                        if (abs(lastAppliedSpeed - state.rate) > 0.002f) {
                            playback.applyPlaybackSpeed(state.rate)
                            lastAppliedSpeed = state.rate
                        }
                        if (!playback.isPlaying) playback.applyPlay()
                    }
                    emitSnapshot()
                }
                JamFrameType.CHAT -> {
                    val chat = runCatching { JamCborCodec.decodePayload<ChatPayload>(frame.payload) }.getOrNull() ?: return
                    val msgId = chat.messageId.ifBlank { "${chat.senderId}-${frame.sentAt}-${frame.seq}" }
                    if (chat.senderId != localParticipantId && seenChatIds.add(msgId)) {
                        trimSeenIds(seenChatIds)
                        onChatMessage(
                            JamChatMessage(
                                id = msgId,
                                senderId = chat.senderId,
                                senderName = chat.senderName,
                                text = chat.text.take(500),
                                sentAtMs = now,
                                isLocal = false
                            )
                        )
                    }
                }
                JamFrameType.REACT -> {
                    val react = runCatching { JamCborCodec.decodePayload<ReactPayload>(frame.payload) }.getOrNull() ?: return
                    val rId = if (react.reactionId != 0L) react.reactionId else frame.sentAt
                    if (react.senderId != localParticipantId && seenReactionIds.add(rId)) {
                        trimSeenIds(seenReactionIds)
                        onFloatingReaction(
                            JamFloatingReaction(
                                id = rId,
                                senderName = react.senderName,
                                symbol = react.symbol.take(8),
                                createdAtMs = now
                            )
                        )
                    }
                }
                else -> {}
            }
        }
    }

    private fun scheduleHostPlay(positionMs: Long) {
        pausedByBuffering = false
        resumeAfterBuffer = false
        waitingForName = null
        val now = clock.elapsedRealtimeMs()
        val hasGuests = participants.size > 1
        if (!hasGuests) {
            hostScheduledPlayAtMs = null
            if (abs(playback.currentPositionMs - positionMs) > 250L) {
                playback.applySeek(positionMs)
            }
            playback.applyPlaybackSpeed(authorState.rate)
            playback.applyPlay()
            roomStateSeq++
            authorState = authorState.copy(
                playing = true,
                positionMs = positionMs,
                hostTimeMs = now,
                scheduledStartHostMs = null,
                controlMode = controlMode,
                waitingForName = null,
                stateSeq = roomStateSeq
            )
            broadcastState(authorState)
            emitSnapshot()
            return
        }
        val scheduledHost = now + PLAY_SCHEDULE_DELAY_MS
        hostScheduledPlayAtMs = scheduledHost
        hostScheduledPlayPosMs = positionMs
        if (abs(playback.currentPositionMs - positionMs) > 250L) {
            playback.applySeek(positionMs)
        }
        playback.applyPause()
        roomStateSeq++
        authorState = authorState.copy(
            playing = true,
            positionMs = positionMs,
            hostTimeMs = scheduledHost,
            scheduledStartHostMs = scheduledHost,
            controlMode = controlMode,
            waitingForName = null,
            stateSeq = roomStateSeq
        )
        broadcastState(authorState)
        emitSnapshot()
    }

    private fun applyHostPause(positionMs: Long) {
        hostScheduledPlayAtMs = null
        pausedByBuffering = false
        resumeAfterBuffer = false
        waitingForName = null
        playback.applyPause()
        playback.applySeek(positionMs)
        roomStateSeq++
        authorState = authorState.copy(
            playing = false,
            positionMs = positionMs,
            hostTimeMs = clock.elapsedRealtimeMs(),
            scheduledStartHostMs = null,
            controlMode = controlMode,
            waitingForName = null,
            stateSeq = roomStateSeq
        )
        broadcastState(authorState)
        emitSnapshot()
    }

    private fun applyHostSeek(positionMs: Long) {
        val now = clock.elapsedRealtimeMs()
        playback.applySeek(positionMs)
        roomStateSeq++
        authorState = authorState.copy(
            positionMs = positionMs,
            hostTimeMs = now,
            scheduledStartHostMs = null,
            controlMode = controlMode,
            stateSeq = roomStateSeq
        )
        broadcastState(authorState)
        emitSnapshot()
    }

    private fun applyHostRate(rate: Float) {
        val now = clock.elapsedRealtimeMs()
        val curPos = playback.currentPositionMs.coerceAtLeast(0L)
        playback.applyPlaybackSpeed(rate)
        lastAppliedSpeed = rate
        roomStateSeq++
        authorState = authorState.copy(
            positionMs = curPos,
            rate = rate,
            hostTimeMs = now,
            scheduledStartHostMs = null,
            controlMode = controlMode,
            stateSeq = roomStateSeq
        )
        broadcastState(authorState)
        emitSnapshot()
    }

    private fun handleBufferingUpdate(peerId: String, buffering: Boolean, now: Long) {
        val existing = participants[peerId] ?: return
        participants[peerId] = existing.copy(isBuffering = buffering)
        if (buffering) {
            if (!bufferingStartedAt.containsKey(peerId)) {
                bufferingStartedAt[peerId] = now
            }
        } else {
            bufferingStartedAt.remove(peerId)
        }
        evaluateBufferingGate(now)
        emitSnapshot()
    }

    private fun pruneBufferToggleHistory(now: Long) {
        while (bufferToggleTimesMs.isNotEmpty() && now - bufferToggleTimesMs.first() >= BUFFER_TOGGLE_WINDOW_MS) {
            bufferToggleTimesMs.removeFirst()
        }
    }

    private fun canEnterBufferPause(now: Long): Boolean {
        pruneBufferToggleHistory(now)
        // Require 0 toggles in the preceding 10s so pause + eventual resume stays <= 2 toggles in any 10s window.
        return bufferToggleTimesMs.isEmpty()
    }

    private fun recordBufferToggle(now: Long) {
        pruneBufferToggleHistory(now)
        bufferToggleTimesMs.addLast(now)
    }

    private fun evaluateBufferingGate(now: Long) {
        val stalled = bufferingStartedAt.entries.firstOrNull { (id, since) ->
            participants.containsKey(id) && (now - since) >= BUFFER_PAUSE_THRESHOLD_MS
        }
        if (stalled != null) {
            val stalledName = participants[stalled.key]?.displayName ?: "peer"
            if (!pausedByBuffering && (authorState.playing || hostScheduledPlayAtMs != null) && canEnterBufferPause(now)) {
                pausedByBuffering = true
                recordBufferToggle(now)
                resumeAfterBuffer = true
                hostScheduledPlayAtMs = null
                val pos = playback.currentPositionMs.coerceAtLeast(0L)
                playback.applyPause()
                waitingForName = stalledName
                roomStateSeq++
                authorState = authorState.copy(
                    playing = false,
                    positionMs = pos,
                    hostTimeMs = now,
                    scheduledStartHostMs = null,
                    waitingForName = stalledName,
                    stateSeq = roomStateSeq
                )
                broadcastState(authorState)
            } else if (pausedByBuffering && waitingForName != stalledName) {
                waitingForName = stalledName
                roomStateSeq++
                authorState = authorState.copy(waitingForName = stalledName, stateSeq = roomStateSeq)
                broadcastState(authorState)
            }
        } else if (pausedByBuffering && bufferingStartedAt.isEmpty()) {
            pausedByBuffering = false
            recordBufferToggle(now)
            waitingForName = null
            if (resumeAfterBuffer) {
                resumeAfterBuffer = false
                scheduleHostPlay(playback.currentPositionMs.coerceAtLeast(0L))
            }
        }
    }

    private fun broadcastCurrentHostState(force: Boolean) {
        val now = clock.elapsedRealtimeMs()
        if (!force && now - lastHeartbeatAtMs < HEARTBEAT_INTERVAL_MS) return
        val scheduledPending = hostScheduledPlayAtMs
        val snapshotState = if (scheduledPending != null) {
            authorState.copy(controlMode = controlMode)
        } else {
            val isActuallyPlaying = playback.isPlaying && !pausedByBuffering
            roomStateSeq++
            authorState.copy(
                playing = isActuallyPlaying,
                positionMs = playback.currentPositionMs.coerceAtLeast(0L),
                rate = playback.playbackSpeed,
                hostTimeMs = now,
                scheduledStartHostMs = null,
                controlMode = controlMode,
                waitingForName = waitingForName,
                stateSeq = roomStateSeq
            )
        }
        authorState = snapshotState
        broadcastState(snapshotState)
    }

    private fun broadcastState(state: RoomStatePayload) {
        lastHeartbeatAtMs = clock.elapsedRealtimeMs()
        val withRoster = state.copy(
            participants = participantSummaries(),
            activeSourcePeerId = activeSourcePeerId,
            allowViewerVideoChange = allowViewerVideoChange
        )
        transport.broadcast(nextFrame(JamFrameType.STATE, JamCborCodec.encodePayload(withRoster)))
    }

    private fun participantSummaries(): List<ParticipantSummary> {
        return participants.values.map { p ->
            ParticipantSummary(
                id = p.id,
                displayName = p.displayName,
                avatarColor = p.avatarColor,
                isHost = p.isHost,
                fileMatched = p.fileMatched,
                isBuffering = p.isBuffering,
                canControl = p.canControl
            )
        }
    }

    private fun mergeRemoteRoster(summaries: List<ParticipantSummary>) {
        val previousById = HashMap(participants)
        val localEntry = participants[localParticipantId]
        participants.clear()
        for (s in summaries) {
            val prev = previousById[s.id]
            participants[s.id] = JamParticipant(
                id = s.id,
                displayName = s.displayName,
                avatarColor = s.avatarColor,
                isHost = s.isHost,
                fileMatched = s.fileMatched,
                isBuffering = s.isBuffering,
                edPubHex = prev?.edPubHex.orEmpty(),
                xPubHex = prev?.xPubHex.orEmpty(),
                friendSaveState = prev?.friendSaveState ?: com.playx.player.jam.domain.FriendSaveState.NONE,
                canControl = s.canControl
            )
        }
        if (!participants.containsKey(localParticipantId) && localEntry != null) {
            participants[localParticipantId] = localEntry
        }
    }

    private fun <T> trimSeenIds(set: LinkedHashSet<T>, maxSize: Int = 512) {
        while (set.size > maxSize) {
            val it = set.iterator()
            if (it.hasNext()) {
                it.next()
                it.remove()
            } else {
                break
            }
        }
    }

    private fun sendFrameToHost(type: JamFrameType, payload: ByteArray = ByteArray(0)) {
        transport.broadcast(nextFrame(type, payload))
    }

    private fun nextFrame(type: JamFrameType, payload: ByteArray): JamFrame {
        outgoingSeq++
        return JamFrame(
            v = 1,
            seq = outgoingSeq,
            type = type,
            sentAt = clock.elapsedRealtimeMs(),
            payload = payload
        )
    }

    private fun emitSnapshot() {
        val state = if (isHost) authorState else lastKnownHostState
        val now = clock.elapsedRealtimeMs()
        val livePos = when {
            isHost -> playback.currentPositionMs.coerceAtLeast(0L)
            state != null && clockSync.isSynced -> driftController.expectedPositionMs(state, clockSync.localToHostMs(now)).coerceAtLeast(0L)
            state != null -> state.positionMs.coerceAtLeast(0L)
            else -> playback.currentPositionMs.coerceAtLeast(0L)
        }
        onStateSnapshot(
            Snapshot(
                roomPlaying = state?.playing == true && state.waitingForName == null,
                roomRate = state?.rate ?: playback.playbackSpeed,
                controlMode = controlMode,
                waitingForName = waitingForName,
                driftMs = if (isHost) 0L else lastDriftMs,
                rttMs = if (isHost) 0L else clockSync.bestRttMs,
                participants = participants.values.toList(),
                localCanControl = canLocalControl(),
                allowViewerVideoChange = allowViewerVideoChange,
                activeSourcePeerId = activeSourcePeerId,
                roomPositionMs = livePos,
                clockSynced = isHost || clockSync.isSynced,
                pauseOnBuffer = pauseOnBuffer
            )
        )
    }
}
