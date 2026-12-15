package com.playx.player.jam.domain

import androidx.compose.runtime.Immutable

enum class JamConnectionKind {
    DIRECT,
    TURN,
    RELAY
}

enum class JamFileMatchResult {
    UNSET,
    MATCH_EXACT,
    MISMATCH_SIMILAR_DURATION,
    MISMATCH_BLOCKED
}

enum class FriendSaveState {
    NONE,
    LOCAL_REQUESTED,
    PEER_REQUESTED,
    MUTUAL_SAVED
}

@Immutable
data class JamParticipant(
    val id: String,
    val displayName: String,
    val avatarColor: Int,
    val isHost: Boolean,
    val fileMatched: Boolean = false,
    val isBuffering: Boolean = false,
    val rttMs: Long = 0L,
    val driftMs: Long = 0L,
    val edPubHex: String = "",
    val xPubHex: String = "",
    val friendSaveState: FriendSaveState = FriendSaveState.NONE,
    val canControl: Boolean = false,
    val catchingUp: Boolean = false
)

@Immutable
data class PendingFriendInvite(
    val inviteId: String,
    val friendId: String,
    val friendName: String,
    val nameplate: String,
    val hostUid: String,
    val hostEdPubHex: String,
    val hostXPubHex: String,
    val videoTitle: String,
    val receivedAtMs: Long,
    val expiresAtMs: Long
)

interface JamClock {
    fun elapsedRealtimeMs(): Long
}

interface JamPlaybackPort {
    val hasAttachedPlayer: Boolean get() = true
    val isPlaying: Boolean
    val currentPositionMs: Long
    val durationMs: Long
    val playbackSpeed: Float

    fun applyPlay()
    fun applyPause()
    fun applySeek(positionMs: Long)
    fun applyPlaybackSpeed(speed: Float)
}

interface JamTransportPort {
    fun sendToPeer(peerId: String, frame: JamFrame)
    fun broadcast(frame: JamFrame)
}

@Immutable
data class JamChatMessage(
    val id: String,
    val senderId: String,
    val senderName: String,
    val text: String,
    val sentAtMs: Long,
    val isLocal: Boolean
)

@Immutable
data class JamFloatingReaction(
    val id: Long,
    val senderName: String,
    val symbol: String,
    val createdAtMs: Long,
    val positionMs: Long? = null
)

@Immutable
data class JamPinnedReaction(
    val id: Long,
    val senderId: String,
    val senderName: String,
    val symbol: String,
    val positionMs: Long
)

@Immutable
data class JamInviteCodeInfo(
    val nameplate: String = "",
    val formattedCode: String = "",
    val deepLinkUri: String = "",
    val remainingSec: Int = 600
)

@Immutable
data class JamSessionSummary(
    val movieTitle: String = "",
    val endReason: String = "",
    val participants: List<JamParticipant> = emptyList()
)

@Immutable
data class JamDiagnosticsUi(
    val pathType: String = "AeadRelay",
    val rttMs: Long = 0L,
    val clockOffsetMs: Long = 0L,
    val currentDriftMs: Long = 0L,
    val lastCorrections: List<String> = emptyList(),
    val bytesIn: Long = 0L,
    val bytesOut: Long = 0L
)

@Immutable
data class JamReadyCheckUi(
    val checkId: String = "",
    val localReady: Boolean = false,
    val readyCount: Int = 0,
    val totalCount: Int = 0,
    val readyPeerIds: List<String> = emptyList(),
    val remainingWaitSec: Int = 15,
    val canForceStart: Boolean = false
)

@Immutable
data class JamSessionState(
    val active: Boolean = false,
    val isHost: Boolean = false,
    val nameplate: String = "",
    val fullCode: String = "",
    val safetyWords: List<String> = emptyList(),
    val connectionKind: JamConnectionKind = JamConnectionKind.DIRECT,
    val connectionLabel: String = "",
    val relayOnly: Boolean = false,
    val controlMode: JamControlMode = JamControlMode.EVERYONE,
    val participants: List<JamParticipant> = emptyList(),
    val fileMatch: JamFileMatchResult = JamFileMatchResult.UNSET,
    val waitingForName: String? = null,
    val driftMs: Long = 0L,
    val rttMs: Long = 0L,
    val roomRate: Float = 1.0f,
    val roomPlaying: Boolean = false,
    val roomPositionMs: Long = 0L,
    val videoDurationMs: Long = 0L,
    val videoTitle: String = "",
    val clockSynced: Boolean = false,
    val pauseOnBuffer: Boolean = true,
    val activeInvite: JamInviteCodeInfo? = null,
    val remoteStreamMeta: StreamMetaPayload? = null,
    val streamProgressBytes: Long = 0L,
    val modeBStreamActive: Boolean = false,
    val hostDisplayName: String = "Host",
    val bandwidthWarning: String? = null,
    val streamBlockedReason: String? = null,
    val readinessLabel: String? = null,
    val inviteStatusNotice: String? = null,
    val canControlPlayback: Boolean = true,
    val canChangeVideo: Boolean = false,
    val allowViewerVideoChange: Boolean = false,
    val activeSourcePeerId: String = "",
    val statusBanner: String? = null,
    val diagnostics: JamDiagnosticsUi? = null,
    val readyCheck: JamReadyCheckUi? = null,
    val countdownSec: Int? = null,
    val sharedSubtitleOffer: SubtitleSharePayload? = null,
    val pinnedReactions: List<JamPinnedReaction> = emptyList(),
    val queue: List<SharedQueueItem> = emptyList(),
    val upNextItem: SharedQueueItem? = null,
    val localCanAddQueue: Boolean = true,
    val queueAllowMembers: Boolean = false,
    val drawStrokes: List<DrawStrokePayload> = emptyList(),
    val voiceOpenMic: Boolean = false,
    val localVoiceSpeaking: Boolean = false,
    val speakingPeerIds: Set<String> = emptySet(),
    val mutedVoicePeerIds: Set<String> = emptySet(),
    val videoDuckFactor: Float = 1.0f,
    val localUid: String = "",
    val activeLinkUrl: String = "",
    val activeLinkPlatform: String = "",
    val isResolvingLink: Boolean = false
)
