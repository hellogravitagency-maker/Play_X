package com.playx.player.jam.domain

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.cbor.ByteString
import kotlinx.serialization.cbor.Cbor
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.encodeToByteArray

@Serializable
enum class JamFrameType {
    HELLO,
    FILE_FP,
    CLOCK_PING,
    CLOCK_PONG,
    STATE,
    REQ_PLAY,
    REQ_PAUSE,
    REQ_SEEK,
    REQ_RATE,
    BUFFERING,
    READY,
    CHAT,
    REACT,
    FRIEND_SAVE,
    STREAM_META,
    STREAM_REQ,
    STREAM_DATA,
    STREAM_READY,
    SUBTITLE_SHARE,
    DIRECT_OFFER,
    UDP_OFFER,
    REQ_CHANGE_VIDEO,
    BYE
}

@Serializable
enum class JamControlMode {
    EVERYONE,
    HOST_ONLY
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class JamFrame(
    val v: Int = 1,
    val seq: Long,
    val type: JamFrameType,
    val sentAt: Long,
    @ByteString val payload: ByteArray = ByteArray(0)
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is JamFrame) return false
        return v == other.v && seq == other.seq && type == other.type &&
            sentAt == other.sentAt && payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = v
        result = 31 * result + seq.hashCode()
        result = 31 * result + type.hashCode()
        result = 31 * result + sentAt.hashCode()
        result = 31 * result + payload.contentHashCode()
        return result
    }
}

@Serializable
data class HelloPayload(
    val participantId: String,
    val displayName: String,
    val avatarColor: Int,
    val edPubHex: String = "",
    val xPubHex: String = ""
)

@Serializable
data class FileFingerprintPayload(
    val sha256Hex: String,
    val sizeBytes: Long,
    val durationMs: Long
)

@Serializable
data class ClockPingPayload(
    val pingId: Long,
    val t0Ms: Long
)

@Serializable
data class ClockPongPayload(
    val pingId: Long,
    val t0Ms: Long,
    val hostRecvMs: Long,
    val hostSendMs: Long
)

@Serializable
data class ParticipantSummary(
    val id: String,
    val displayName: String,
    val avatarColor: Int = 0,
    val isHost: Boolean = false,
    val fileMatched: Boolean = false,
    val isBuffering: Boolean = false,
    val canControl: Boolean = false
)

@Serializable
data class RoomStatePayload(
    val playing: Boolean,
    val positionMs: Long,
    val rate: Float,
    val hostTimeMs: Long,
    val scheduledStartHostMs: Long? = null,
    val controlMode: JamControlMode = JamControlMode.EVERYONE,
    val waitingForName: String? = null,
    val stateSeq: Long = 0L,
    val participants: List<ParticipantSummary> = emptyList(),
    val activeSourcePeerId: String = "",
    val allowViewerVideoChange: Boolean = false
)

@Serializable
data class ReqSeekPayload(
    val positionMs: Long
)

@Serializable
data class ReqRatePayload(
    val rate: Float
)

@Serializable
data class BufferingPayload(
    val buffering: Boolean
)

@Serializable
data class ChatPayload(
    val messageId: String = "",
    val senderId: String,
    val senderName: String,
    val text: String
)

@Serializable
data class ReactPayload(
    val reactionId: Long = 0L,
    val senderId: String,
    val senderName: String,
    val symbol: String
)

@Serializable
data class FriendSavePayload(
    val edPubHex: String,
    val xPubHex: String,
    val displayName: String
)

@Serializable
data class SealedFriendInvitePayload(
    val nameplate: String,
    val hostUid: String,
    val hostEdPubHex: String,
    val hostXPubHex: String,
    val hostName: String,
    val videoTitle: String = "",
    val tsMs: Long = 0L,
    val nonceHex: String = ""
)

@Serializable
data class StreamMetaPayload(
    val streamId: String,
    val fileSizeBytes: Long,
    val chunkSizeBytes: Int = 65_536,
    val mimeType: String = "video/mp4",
    val durationMs: Long = 0L,
    val titleHint: String = "",
    val resolutionLabel: String = "",
    val bitrateBps: Long = 0L,
    val posterWebpB64: String = "",
    val streamLimitReached: Boolean = false,
    val sourcePeerId: String = ""
)

@Serializable
data class StreamReadyPayload(
    val streamId: String,
    val bufferedBytes: Long,
    val bufferedMs: Long,
    val ready: Boolean
)

@Serializable
data class SubtitleSharePayload(
    val fileName: String,
    val content: String
)

@Serializable
data class StreamChunkReqPayload(
    val streamId: String,
    val offsetBytes: Long,
    val lengthBytes: Int = 65_536
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class StreamChunkDataPayload(
    val streamId: String,
    val offsetBytes: Long,
    @ByteString val data: ByteArray,
    val eof: Boolean = false
)

@Serializable
data class DirectOfferPayload(
    val endpoints: List<String> = emptyList(),
    val authTokenHex: String = "",
    val streamSecretB64: String = ""
)

@Serializable
data class UdpOfferPayload(
    val endpoints: List<String> = emptyList(),
    val authTokenHex: String = "",
    val streamSecretB64: String = ""
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class UdpChunkFragmentPayload(
    val streamId: String,
    val offsetBytes: Long,
    val totalLen: Int,
    val fragIdx: Int,
    val fragCount: Int,
    @ByteString val data: ByteArray,
    val eof: Boolean = false
)

@OptIn(ExperimentalSerializationApi::class)
object JamCborCodec {
    val cbor = Cbor { ignoreUnknownKeys = true }

    fun encodeFrame(frame: JamFrame): ByteArray = cbor.encodeToByteArray(frame)

    fun decodeFrame(bytes: ByteArray): JamFrame = cbor.decodeFromByteArray(bytes)

    inline fun <reified T> encodePayload(value: T): ByteArray = cbor.encodeToByteArray(value)

    inline fun <reified T> decodePayload(bytes: ByteArray): T = cbor.decodeFromByteArray(bytes)
}
