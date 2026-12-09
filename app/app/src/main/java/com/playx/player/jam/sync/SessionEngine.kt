package com.playx.player.jam.sync

import com.playx.player.jam.core.FfiJamAction
import com.playx.player.jam.core.FfiSessionSnapshot
import com.playx.player.jam.core.GxJamSession
import com.playx.player.jam.core.DrawPoint as CoreDrawPoint
import com.playx.player.jam.core.JamConnectionKind as CoreConnectionKind
import com.playx.player.jam.core.JamControlMode as CoreControlMode
import com.playx.player.jam.core.JamQueuePlaybackMode as CoreQueuePlaybackMode
import com.playx.player.jam.domain.ClockPongPayload
import com.playx.player.jam.domain.DrawPoint
import com.playx.player.jam.domain.DrawStrokePayload
import com.playx.player.jam.domain.FileFingerprintPayload
import com.playx.player.jam.domain.FriendSaveState
import com.playx.player.jam.domain.JamCborCodec
import com.playx.player.jam.domain.JamChatMessage
import com.playx.player.jam.domain.JamClock
import com.playx.player.jam.domain.JamConnectionKind
import com.playx.player.jam.domain.JamControlMode
import com.playx.player.jam.domain.JamDiagnosticsUi
import com.playx.player.jam.domain.JamFloatingReaction
import com.playx.player.jam.domain.JamFrame
import com.playx.player.jam.domain.JamFrameType
import com.playx.player.jam.domain.JamParticipant
import com.playx.player.jam.domain.JamPinnedReaction
import com.playx.player.jam.domain.JamPlaybackPort
import com.playx.player.jam.domain.JamQueuePlaybackMode
import com.playx.player.jam.domain.JamReadyCheckUi
import com.playx.player.jam.domain.JamTransportPort
import com.playx.player.jam.domain.RoomStatePayload
import com.playx.player.jam.domain.SharedQueueItem
import com.playx.player.jam.domain.SubtitleSharePayload
import java.util.concurrent.ConcurrentHashMap

/**
 * Shared-core room synchronization state machine backed by Rust `gx_jam::GxJamSession` via UniFFI.
 */
class SessionEngine(
    private var isHost: Boolean,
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
    hostUid: String = if (isHost) localParticipantId else "host",
    relayOnly: Boolean = false,
    readyCheckOnPlay: Boolean = false,
    private val onChatMessage: (JamChatMessage) -> Unit = {},
    private val onFloatingReaction: (JamFloatingReaction) -> Unit = {},
    private val onSubtitleReceived: (SubtitleSharePayload) -> Unit = {},
    private val onBecameHost: (String) -> Unit = {},
    private val onWaitingForHost: (String) -> Unit = {},
    private val onVersionMismatch: (String) -> Unit = {},
    private val onQueueItemStarted: (SharedQueueItem) -> Unit = {},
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
        val pauseOnBuffer: Boolean = true,
        val statusBanner: String? = null,
        val diagnostics: JamDiagnosticsUi? = null,
        val readyCheck: JamReadyCheckUi? = null,
        val countdownSec: Int? = null,
        val pinnedReactions: List<JamPinnedReaction> = emptyList(),
        val queue: List<SharedQueueItem> = emptyList(),
        val localCanAddQueue: Boolean = true,
        val queueAllowMembers: Boolean = false,
        val drawStrokes: List<DrawStrokePayload> = emptyList(),
        val voiceOpenMic: Boolean = false,
        val localVoiceSpeaking: Boolean = false,
        val speakingPeerIds: Set<String> = emptySet(),
        val mutedVoicePeerIds: Set<String> = emptySet(),
        val videoDuckFactor: Float = 1.0f
    )

    private data class ParticipantExtra(
        val edPubHex: String = "",
        val xPubHex: String = "",
        val friendSaveState: FriendSaveState = FriendSaveState.NONE
    )

    private val rust = GxJamSession(
        isHost = isHost,
        localUid = localParticipantId,
        displayName = localDisplayName,
        avatarColor = localAvatarColor,
        hostUid = hostUid,
        tightSync = initialTightSync,
        pauseOnBuffer = initialPauseOnBuffer,
        relayOnly = relayOnly,
        initialControlMode = if (initialControlMode == JamControlMode.HOST_ONLY) {
            CoreControlMode.HOST_ONLY
        } else {
            CoreControlMode.EVERYONE
        },
        manualControlMode = initialManualControlMode,
        nowMs = clock.elapsedRealtimeMs()
    ).apply {
        if (readyCheckOnPlay) setReadyCheckOnPlay(true)
    }

    private val participantExtras = ConcurrentHashMap<String, ParticipantExtra>()
    private var currentHostUid: String = hostUid
    private var seqInjectedPong: Long = 90_000L

    val clockSync: ClockSync = ClockSync(object : ClockSyncDelegate {
        override fun offsetMs(): Long = rust.clockSyncOffsetMs()
        override fun bestRttMs(): Long = rust.clockSyncBestRttMs()
        override fun isSynced(): Boolean = rust.clockSyncIsSynced()
        override fun nextPingIfDue(localNowMs: Long): Pair<Long, Long>? = null
        override fun onPong(pong: ClockPongPayload, localRecvMs: Long) {
            val frame = JamFrame(
                seq = ++seqInjectedPong,
                type = JamFrameType.CLOCK_PONG,
                sentAt = localRecvMs,
                payload = JamCborCodec.encodePayload(pong)
            )
            runCatching {
                dispatchActions(
                    rust.onRemoteFrame(
                        peerId = currentHostUid,
                        frameCbor = JamCborCodec.encodeFrame(frame),
                        fromAeadRelay = false,
                        nowMs = localRecvMs
                    )
                )
            }
        }
        override fun localToHostMs(localNowMs: Long): Long = rust.clockSyncLocalToHostMs(localNowMs)
        override fun hostToLocalMs(hostTimeMs: Long): Long = rust.clockSyncHostToLocalMs(hostTimeMs)
        override fun resetBurstKeepSynced() = rust.clockSyncResetBurstKeepSynced()
        override fun reset() = rust.clockSyncReset()
    })

    val driftController: DriftController = DriftController(tightSync = initialTightSync)

    private fun pushPlayerState() {
        rust.updateLocalPlayer(
            positionMs = playback.currentPositionMs.coerceAtLeast(0L),
            playing = playback.isPlaying,
            rate = playback.playbackSpeed,
            attached = playback.hasAttachedPlayer
        )
    }

    private fun toDomainSnapshot(s: FfiSessionSnapshot): Snapshot {
        isHost = s.isHost
        currentHostUid = s.hostUid
        val mappedParticipants = s.participants.map { p ->
            val extra = participantExtras[p.id]
            JamParticipant(
                id = p.id,
                displayName = p.displayName,
                avatarColor = p.avatarColor,
                isHost = p.isHost,
                fileMatched = p.fileMatched,
                isBuffering = p.isBuffering,
                rttMs = if (p.isHost) 0L else s.rttMs,
                driftMs = if (p.isHost) 0L else s.driftMs,
                edPubHex = extra?.edPubHex.orEmpty(),
                xPubHex = extra?.xPubHex.orEmpty(),
                friendSaveState = extra?.friendSaveState ?: FriendSaveState.NONE,
                canControl = p.canControl,
                catchingUp = p.catchingUp
            )
        }
        val diag = JamDiagnosticsUi(
            pathType = s.diagnostics.pathType.name,
            rttMs = s.diagnostics.rttMs,
            clockOffsetMs = s.diagnostics.clockOffsetMs,
            currentDriftMs = s.diagnostics.currentDriftMs,
            lastCorrections = s.diagnostics.lastCorrections.map { c ->
                "${c.kind} (${if (c.driftMs >= 0) "+" else ""}${c.driftMs} ms): ${c.detail}"
            },
            bytesIn = s.diagnostics.bytesIn.toLong(),
            bytesOut = s.diagnostics.bytesOut.toLong()
        )
        val rcUi = s.readyCheck?.let { rc ->
            JamReadyCheckUi(
                checkId = rc.checkId,
                localReady = rc.localReady,
                readyCount = rc.readyCount.toInt(),
                totalCount = rc.totalCount.toInt(),
                readyPeerIds = rc.readyPeerIds,
                remainingWaitSec = rc.remainingWaitSec,
                canForceStart = rc.canForceStart
            )
        }
        val pins = s.pinnedReactions.map { pin ->
            JamPinnedReaction(
                id = pin.id,
                senderId = pin.senderId,
                senderName = pin.senderName,
                symbol = pin.symbol,
                positionMs = pin.positionMs
            )
        }
        val mappedQueue = s.queue.map { q ->
            SharedQueueItem(
                itemId = q.itemId,
                title = q.title,
                durationMs = q.durationMs,
                addedById = q.addedById,
                addedByName = q.addedByName,
                playbackMode = if (q.playbackMode == CoreQueuePlaybackMode.MODE_B) {
                    JamQueuePlaybackMode.MODE_B
                } else {
                    JamQueuePlaybackMode.MODE_A
                },
                voterIds = q.voterIds,
                addedSeq = q.addedSeq
            )
        }
        val mappedDraw = s.drawStrokes.map { st ->
            DrawStrokePayload(
                strokeId = st.strokeId,
                senderId = st.senderId,
                colorIdx = st.colorIdx.toInt(),
                strokeDp = st.strokeDp,
                points = st.points.map { pt -> DrawPoint(x = pt.x, y = pt.y) }
            )
        }
        return Snapshot(
            roomPlaying = s.roomPlaying,
            roomRate = s.roomRate,
            controlMode = if (s.controlMode == CoreControlMode.HOST_ONLY) {
                JamControlMode.HOST_ONLY
            } else {
                JamControlMode.EVERYONE
            },
            waitingForName = s.waitingForName,
            driftMs = s.driftMs,
            rttMs = s.rttMs,
            participants = mappedParticipants,
            localCanControl = s.localCanControl,
            allowViewerVideoChange = s.allowViewerVideoChange,
            activeSourcePeerId = s.activeSourcePeerId,
            roomPositionMs = s.roomPositionMs,
            clockSynced = s.clockSynced,
            pauseOnBuffer = s.pauseOnBuffer,
            statusBanner = s.statusBanner,
            diagnostics = diag,
            readyCheck = rcUi,
            countdownSec = s.countdownSec,
            pinnedReactions = pins,
            queue = mappedQueue,
            localCanAddQueue = s.localCanAddQueue,
            queueAllowMembers = s.queueAllowMembers,
            drawStrokes = mappedDraw,
            voiceOpenMic = s.voiceOpenMic,
            localVoiceSpeaking = s.localVoiceSpeaking,
            speakingPeerIds = s.speakingPeerIds.toSet(),
            mutedVoicePeerIds = s.mutedVoicePeerIds.toSet(),
            videoDuckFactor = s.videoDuckFactor
        )
    }

    private fun dispatchActions(actions: List<FfiJamAction>) {
        for (action in actions) {
            when (action) {
                is FfiJamAction.SendFrameToPeer -> {
                    val frame = JamCborCodec.decodeFrame(action.frameCbor)
                    rust.recordBytesOut(action.frameCbor.size.toULong())
                    transport.sendToPeer(action.peerId, frame)
                }
                is FfiJamAction.BroadcastFrame -> {
                    val frame = JamCborCodec.decodeFrame(action.frameCbor)
                    rust.recordBytesOut(action.frameCbor.size.toULong())
                    transport.broadcast(frame)
                }
                is FfiJamAction.PlayerPlay -> playback.applyPlay()
                is FfiJamAction.PlayerPause -> playback.applyPause()
                is FfiJamAction.PlayerSeek -> playback.applySeek(action.positionMs)
                is FfiJamAction.PlayerSetSpeed -> playback.applyPlaybackSpeed(action.rate)
                is FfiJamAction.ChatReceived -> {
                    onChatMessage(
                        JamChatMessage(
                            id = action.id,
                            senderId = action.senderId,
                            senderName = action.senderName,
                            text = action.text,
                            sentAtMs = action.sentAtMs,
                            isLocal = action.isLocal
                        )
                    )
                }
                is FfiJamAction.ReactionReceived -> {
                    onFloatingReaction(
                        JamFloatingReaction(
                            id = action.id,
                            senderName = action.senderName,
                            symbol = action.symbol,
                            createdAtMs = action.sentAtMs,
                            positionMs = action.positionMs
                        )
                    )
                }
                is FfiJamAction.SubtitleReceived -> {
                    onSubtitleReceived(SubtitleSharePayload(action.fileName, action.content))
                }
                is FfiJamAction.QueueItemStarted -> {
                    val q = action.item
                    onQueueItemStarted(
                        SharedQueueItem(
                            itemId = q.itemId,
                            title = q.title,
                            durationMs = q.durationMs,
                            addedById = q.addedById,
                            addedByName = q.addedByName,
                            playbackMode = if (q.playbackMode == CoreQueuePlaybackMode.MODE_B) {
                                JamQueuePlaybackMode.MODE_B
                            } else {
                                JamQueuePlaybackMode.MODE_A
                            },
                            voterIds = q.voterIds,
                            addedSeq = q.addedSeq
                        )
                    )
                }
                is FfiJamAction.BecameHost -> {
                    currentHostUid = action.newHostUid
                    isHost = action.newHostUid == localParticipantId
                    onBecameHost(action.newHostUid)
                }
                is FfiJamAction.WaitingForHost -> onWaitingForHost(action.message)
                is FfiJamAction.VersionMismatch -> onVersionMismatch(action.message)
                is FfiJamAction.SnapshotUpdated -> onStateSnapshot(toDomainSnapshot(action.snapshot))
            }
        }
    }

    fun buildHelloFrame(): JamFrame = JamCborCodec.decodeFrame(rust.buildHelloFrame(clock.elapsedRealtimeMs()))

    fun canAcceptParticipant(participantId: String): Boolean = rust.canAcceptParticipant(participantId)

    fun upsertParticipant(participant: JamParticipant): Boolean {
        if (isHost && !canAcceptParticipant(participant.id)) {
            return false
        }
        participantExtras[participant.id] = ParticipantExtra(
            edPubHex = participant.edPubHex,
            xPubHex = participant.xPubHex,
            friendSaveState = participant.friendSaveState
        )
        pushPlayerState()
        dispatchActions(
            rust.upsertParticipant(
                id = participant.id,
                displayName = participant.displayName,
                avatarColor = participant.avatarColor,
                isHost = participant.isHost,
                fileMatched = participant.fileMatched,
                canControl = participant.canControl,
                nowMs = clock.elapsedRealtimeMs()
            )
        )
        return true
    }

    fun removeParticipant(participantId: String) {
        participantExtras.remove(participantId)
        pushPlayerState()
        dispatchActions(rust.removeParticipant(participantId, clock.elapsedRealtimeMs()))
    }

    fun sendChat(rawText: String) {
        dispatchActions(rust.sendChat(rawText, clock.elapsedRealtimeMs()))
    }

    fun sendReaction(symbol: String) {
        pushPlayerState()
        dispatchActions(rust.sendReaction(symbol, clock.elapsedRealtimeMs()))
    }

    fun replayPinnedReaction(reactionId: Long) {
        dispatchActions(rust.replayPinnedReaction(reactionId, clock.elapsedRealtimeMs()))
    }

    fun addQueueItem(
        itemId: String,
        title: String,
        durationMs: Long = 0L,
        playbackMode: JamQueuePlaybackMode = JamQueuePlaybackMode.MODE_A
    ) {
        val coreMode = if (playbackMode == JamQueuePlaybackMode.MODE_B) {
            CoreQueuePlaybackMode.MODE_B
        } else {
            CoreQueuePlaybackMode.MODE_A
        }
        dispatchActions(rust.addQueueItem(itemId, title, durationMs, coreMode, clock.elapsedRealtimeMs()))
    }

    fun upvoteQueueItem(itemId: String) {
        dispatchActions(rust.upvoteQueueItem(itemId, clock.elapsedRealtimeMs()))
    }

    fun removeQueueItem(itemId: String) {
        dispatchActions(rust.removeQueueItem(itemId, clock.elapsedRealtimeMs()))
    }

    fun setQueueItemMode(itemId: String, mode: JamQueuePlaybackMode) {
        val coreMode = if (mode == JamQueuePlaybackMode.MODE_B) {
            CoreQueuePlaybackMode.MODE_B
        } else {
            CoreQueuePlaybackMode.MODE_A
        }
        dispatchActions(rust.setQueueItemMode(itemId, coreMode, clock.elapsedRealtimeMs()))
    }

    fun setQueueAllowMembers(allowed: Boolean) {
        dispatchActions(rust.setQueueAllowMembers(allowed, clock.elapsedRealtimeMs()))
    }

    fun sendDrawStroke(strokeId: String, colorIdx: Int, points: List<DrawPoint>) {
        pushPlayerState()
        val mapped = points.map { CoreDrawPoint(x = it.x, y = it.y) }
        dispatchActions(rust.sendDrawStroke(strokeId, colorIdx.coerceIn(0, 2).toUByte(), mapped, clock.elapsedRealtimeMs()))
    }

    fun clearDrawStrokes() {
        pushPlayerState()
        dispatchActions(rust.clearDrawStrokes(clock.elapsedRealtimeMs()))
    }

    fun setVoiceSpeaking(speaking: Boolean) {
        pushPlayerState()
        dispatchActions(rust.setVoiceSpeaking(speaking, clock.elapsedRealtimeMs()))
    }

    fun setVoiceOpenMic(openMic: Boolean) {
        pushPlayerState()
        dispatchActions(rust.setVoiceOpenMic(openMic, clock.elapsedRealtimeMs()))
    }

    fun setPeerVoiceMuted(peerId: String, muted: Boolean) {
        pushPlayerState()
        dispatchActions(rust.setPeerVoiceMuted(peerId, muted, clock.elapsedRealtimeMs()))
    }

    fun startNextQueueItem(modeOverride: JamQueuePlaybackMode? = null) {
        val coreMode = modeOverride?.let {
            if (it == JamQueuePlaybackMode.MODE_B) CoreQueuePlaybackMode.MODE_B else CoreQueuePlaybackMode.MODE_A
        }
        dispatchActions(rust.advanceQueue(coreMode, clock.elapsedRealtimeMs()))
    }

    fun setControlMode(mode: JamControlMode) {
        val core = if (mode == JamControlMode.HOST_ONLY) CoreControlMode.HOST_ONLY else CoreControlMode.EVERYONE
        dispatchActions(rust.setControlMode(core, clock.elapsedRealtimeMs()))
    }

    fun canPeerControl(peerId: String): Boolean = rust.canPeerControl(peerId)

    fun canLocalControl(): Boolean = rust.canLocalControl()

    fun isPeerAuthorizedForVideoChange(peerId: String): Boolean = rust.isPeerAuthorizedForVideoChange(peerId)

    fun isLocalAuthorizedForVideoChange(): Boolean = rust.isLocalAuthorizedForVideoChange()

    fun setPeerControl(peerId: String, allowed: Boolean) {
        dispatchActions(rust.setPeerControl(peerId, allowed, clock.elapsedRealtimeMs()))
    }

    fun setAllowViewerVideoChange(allowed: Boolean) {
        dispatchActions(rust.setAllowViewerVideoChange(allowed, clock.elapsedRealtimeMs()))
    }

    fun setPauseOnBuffer(enabled: Boolean) {
        pushPlayerState()
        dispatchActions(rust.setPauseOnBuffer(enabled, clock.elapsedRealtimeMs()))
    }

    fun setTightSync(enabled: Boolean) {
        driftController.tightSync = enabled
        rust.setTightSync(enabled)
    }

    fun startReadyCheck() {
        pushPlayerState()
        dispatchActions(rust.startReadyCheck(clock.elapsedRealtimeMs()))
    }

    fun respondReadyCheck(ready: Boolean) {
        pushPlayerState()
        dispatchActions(rust.respondReadyCheck(ready, clock.elapsedRealtimeMs()))
    }

    fun forceReadyCheckStart() {
        pushPlayerState()
        dispatchActions(rust.forceReadyCheckStart(clock.elapsedRealtimeMs()))
    }

    fun forceResync() {
        pushPlayerState()
        dispatchActions(rust.forceResync(clock.elapsedRealtimeMs()))
    }

    fun initializeHostFromCurrentPlayback(positionMs: Long, playing: Boolean, rate: Float) {
        dispatchActions(rust.initializeHostFromPlayback(positionMs, playing, rate, clock.elapsedRealtimeMs()))
    }

    fun resetForMediaSwitch(sourcePeerId: String = localParticipantId) {
        dispatchActions(rust.resetForMediaSwitch(sourcePeerId, clock.elapsedRealtimeMs()))
    }

    fun resetFollowerDriftForSwitch() {
        rust.resetFollowerDriftForSwitch()
    }

    fun setLocalVideoFingerprint(fp: FileFingerprintPayload) {
        dispatchActions(
            rust.setLocalFingerprint(
                sha256Hex = fp.sha256Hex,
                sizeBytes = fp.sizeBytes,
                durationMs = fp.durationMs,
                nowMs = clock.elapsedRealtimeMs()
            )
        )
    }

    fun setTransportPath(kind: JamConnectionKind, relayOnly: Boolean = false) {
        val mapped = when (kind) {
            JamConnectionKind.DIRECT -> CoreConnectionKind.DIRECT_TCP
            JamConnectionKind.TURN -> CoreConnectionKind.WEB_RTC_TURN
            JamConnectionKind.RELAY -> CoreConnectionKind.AEAD_RELAY
        }
        val _unused = relayOnly
        dispatchActions(rust.setTransportPath(mapped, clock.elapsedRealtimeMs()))
    }

    fun onNetworkDisconnected() {
        dispatchActions(rust.onNetworkDisconnected(clock.elapsedRealtimeMs()))
    }

    fun onNetworkReconnected(newKind: JamConnectionKind) {
        val mapped = when (newKind) {
            JamConnectionKind.DIRECT -> CoreConnectionKind.DIRECT_TCP
            JamConnectionKind.TURN -> CoreConnectionKind.WEB_RTC_TURN
            JamConnectionKind.RELAY -> CoreConnectionKind.AEAD_RELAY
        }
        dispatchActions(rust.onNetworkReconnected(mapped, clock.elapsedRealtimeMs()))
    }

    fun onHostLeft() {
        dispatchActions(rust.onHostLeft(clock.elapsedRealtimeMs()))
    }

    fun onLocalPlayRequest() {
        pushPlayerState()
        dispatchActions(rust.onLocalPlay(clock.elapsedRealtimeMs()))
    }

    fun onLocalPauseRequest() {
        pushPlayerState()
        dispatchActions(rust.onLocalPause(clock.elapsedRealtimeMs()))
    }

    fun onLocalSeekRequest(positionMs: Long) {
        pushPlayerState()
        dispatchActions(rust.onLocalSeek(positionMs, clock.elapsedRealtimeMs()))
    }

    fun onLocalRateRequest(rate: Float) {
        pushPlayerState()
        dispatchActions(rust.onLocalRate(rate, clock.elapsedRealtimeMs()))
    }

    fun onLocalBufferingChanged(isBuffering: Boolean) {
        pushPlayerState()
        dispatchActions(rust.onLocalBuffering(isBuffering, clock.elapsedRealtimeMs()))
    }

    fun onTick() {
        pushPlayerState()
        dispatchActions(rust.onTick(clock.elapsedRealtimeMs()))
    }

    fun onRemoteFrame(peerId: String, frame: JamFrame, fromAeadRelay: Boolean = false) {
        pushPlayerState()
        runCatching {
            val encoded = JamCborCodec.encodeFrame(frame)
            dispatchActions(
                rust.onRemoteFrame(
                    peerId = peerId,
                    frameCbor = encoded,
                    fromAeadRelay = fromAeadRelay,
                    nowMs = clock.elapsedRealtimeMs()
                )
            )
        }
    }

    fun currentSnapshot(): Snapshot = toDomainSnapshot(rust.snapshot(clock.elapsedRealtimeMs()))
}
