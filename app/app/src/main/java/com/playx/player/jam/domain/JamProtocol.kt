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
    READY_CHECK,
    READY_ACK,
    QUEUE_STATE,
    QUEUE_OP,
    SCHEDULED_INVITE,
    PRESENCE_HEARTBEAT,
    DRAW_STROKE,
    DRAW_CLEAR,
    VOICE_STATE,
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
    val xPubHex: String = "",
    val protocolMajor: Int? = null,
    val protocolMinor: Int? = null,
    val resumeTokenHex: String? = null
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
    val canControl: Boolean = false,
    val catchingUp: Boolean = false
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
    val symbol: String,
    val positionMs: Long? = null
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
data class ScheduledPartyPayload(
    val partyId: String,
    val hostUid: String,
    val hostEdPubHex: String,
    val hostXPubHex: String,
    val hostName: String,
    val videoTitle: String = "",
    val scheduledStartEpochMs: Long,
    val tsMs: Long = 0L,
    val nonceHex: String = ""
)

@Serializable
data class PresenceHeartbeatPayload(
    val senderEdPubHex: String,
    val tsMs: Long = 0L,
    val nonceHex: String = "",
    val online: Boolean = true
)

@Serializable
data class DrawPoint(
    val x: Float,
    val y: Float
)

@Serializable
@androidx.compose.runtime.Immutable
data class DrawStrokePayload(
    val strokeId: String,
    val senderId: String = "",
    val colorIdx: Int = 0,
    val strokeDp: Float = 4.0f,
    val points: List<DrawPoint> = emptyList()
)

@Serializable
data class VoiceStatePayload(
    val participantId: String,
    val speaking: Boolean = false,
    val openMic: Boolean = false
)

@Serializable
@androidx.compose.runtime.Immutable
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
    val sourcePeerId: String = "",
    val externalUrl: String = "",
    val platformLabel: String = ""
)

@Serializable
data class StreamReadyPayload(
    val streamId: String,
    val bufferedBytes: Long,
    val bufferedMs: Long,
    val ready: Boolean
)

@Serializable
@androidx.compose.runtime.Immutable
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

@Serializable
data class ReadyCheckPayload(
    val checkId: String,
    val initiatedBy: String = "",
    val active: Boolean = false,
    val deadlineHostMs: Long = 0L,
    val readyPeerIds: List<String> = emptyList(),
    val countdownStartHostMs: Long? = null
)

@Serializable
enum class JamQueuePlaybackMode {
    MODE_A,
    MODE_B
}

@Serializable
@androidx.compose.runtime.Immutable
data class SharedQueueItem(
    val itemId: String,
    val title: String,
    val durationMs: Long = 0L,
    val addedById: String = "",
    val addedByName: String = "",
    val playbackMode: JamQueuePlaybackMode = JamQueuePlaybackMode.MODE_A,
    val voterIds: List<String> = emptyList(),
    val addedSeq: Long = 0L,
    val externalUrl: String = ""
)

@Serializable
data class QueueStatePayload(
    val queueSeq: Long = 0L,
    val items: List<SharedQueueItem> = emptyList(),
    val canMembersAdd: Boolean = false
)

@Serializable
enum class JamQueueOpKind {
    ADD,
    UPVOTE,
    REMOVE,
    ADVANCE,
    SET_MODE,
    SET_PERMISSION
}

@Serializable
data class QueueOpPayload(
    val op: JamQueueOpKind = JamQueueOpKind.ADD,
    val itemId: String = "",
    val title: String = "",
    val durationMs: Long = 0L,
    val playbackMode: JamQueuePlaybackMode = JamQueuePlaybackMode.MODE_A,
    val canMembersAdd: Boolean = false,
    val externalUrl: String = ""
)

@Serializable
data class ReadyAckPayload(
    val checkId: String,
    val participantId: String,
    val ready: Boolean = false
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
    const val MAX_SUBTITLE_SHARE_BYTES: Int = 2 * 1024 * 1024
    const val MAX_CBOR_FRAME_BYTES: Int = MAX_SUBTITLE_SHARE_BYTES + 16 * 1024
    const val MAX_AEAD_FRAME_BYTES: Int = MAX_CBOR_FRAME_BYTES + 48
    const val MAX_CBOR_DEPTH: Int = 16

    val cbor = Cbor { ignoreUnknownKeys = true }

    private const val KIND_DEF_ARRAY = 0
    private const val KIND_DEF_MAP = 1
    private const val KIND_INDEF_ARRAY = 2
    private const val KIND_INDEF_MAP = 3
    private const val KIND_TAG = 4

    fun requireBoundedAeadFrame(bytes: ByteArray): ByteArray {
        require(bytes.size <= MAX_AEAD_FRAME_BYTES) {
            "AEAD frame exceeds max size (${bytes.size} > $MAX_AEAD_FRAME_BYTES)"
        }
        return bytes
    }

    fun validateCborLimits(bytes: ByteArray) {
        require(bytes.isNotEmpty()) { "Empty CBOR buffer" }
        require(bytes.size <= MAX_CBOR_FRAME_BYTES) {
            "CBOR frame exceeds max size (${bytes.size} > $MAX_CBOR_FRAME_BYTES)"
        }

        val kindStack = IntArray(MAX_CBOR_DEPTH)
        val remStack = IntArray(MAX_CBOR_DEPTH)
        val mapNeedVal = BooleanArray(MAX_CBOR_DEPTH)
        var sp = 0
        var pos = 0
        var expectRoot = true

        fun readArg(ai: Int): Long {
            return when {
                ai in 0..23 -> ai.toLong()
                ai == 24 -> {
                    require(pos < bytes.size) { "Truncated CBOR uint8" }
                    (bytes[pos++].toInt() and 0xFF).toLong()
                }
                ai == 25 -> {
                    require(pos + 2 <= bytes.size) { "Truncated CBOR uint16" }
                    val v = ((bytes[pos].toInt() and 0xFF) shl 8) or (bytes[pos + 1].toInt() and 0xFF)
                    pos += 2
                    v.toLong()
                }
                ai == 26 -> {
                    require(pos + 4 <= bytes.size) { "Truncated CBOR uint32" }
                    var v = 0L
                    for (i in 0 until 4) {
                        v = (v shl 8) or (bytes[pos + i].toInt() and 0xFF).toLong()
                    }
                    pos += 4
                    v
                }
                ai == 27 -> {
                    require(pos + 8 <= bytes.size) { "Truncated CBOR uint64" }
                    val b0 = bytes[pos].toInt() and 0xFF
                    require(b0 < 0x80) { "CBOR uint64 length overflow" }
                    var v = 0L
                    for (i in 0 until 8) {
                        v = (v shl 8) or (bytes[pos + i].toInt() and 0xFF).toLong()
                    }
                    pos += 8
                    v
                }
                ai == 31 -> -1L
                else -> throw IllegalArgumentException("Reserved CBOR additional info")
            }
        }

        fun finishItem() {
            while (true) {
                if (sp == 0) {
                    expectRoot = false
                    break
                }
                val top = sp - 1
                when (kindStack[top]) {
                    KIND_TAG -> sp--
                    KIND_DEF_ARRAY, KIND_DEF_MAP -> {
                        val rem = remStack[top] - 1
                        remStack[top] = rem
                        if (rem == 0) sp-- else break
                    }
                    KIND_INDEF_ARRAY -> break
                    KIND_INDEF_MAP -> {
                        mapNeedVal[top] = !mapNeedVal[top]
                        break
                    }
                }
            }
        }

        while (expectRoot || sp > 0) {
            require(pos < bytes.size) { "Unexpected EOF in CBOR stream" }
            val initial = bytes[pos++].toInt() and 0xFF
            if (initial == 0xFF) {
                require(sp > 0) { "Unexpected CBOR break byte" }
                val top = sp - 1
                val validBreak = kindStack[top] == KIND_INDEF_ARRAY ||
                    (kindStack[top] == KIND_INDEF_MAP && !mapNeedVal[top])
                require(validBreak) { "Unexpected CBOR break byte" }
                sp--
                finishItem()
                continue
            }

            val major = initial ushr 5
            val ai = initial and 0x1F
            val arg = readArg(ai)

            when (major) {
                0, 1, 7 -> {
                    require(arg >= 0L) { "Indefinite length invalid for CBOR scalar" }
                    finishItem()
                }
                2, 3 -> {
                    if (arg >= 0L) {
                        require(arg <= (bytes.size - pos).toLong()) { "Truncated CBOR byte/text string" }
                        pos += arg.toInt()
                    } else {
                        require(sp < MAX_CBOR_DEPTH) { "CBOR nesting depth exceeds $MAX_CBOR_DEPTH" }
                        while (true) {
                            require(pos < bytes.size) { "Unterminated indefinite CBOR string" }
                            val chunkHdr = bytes[pos++].toInt() and 0xFF
                            if (chunkHdr == 0xFF) break
                            require((chunkHdr ushr 5) == major) { "Mismatched chunk type inside indefinite CBOR string" }
                            val chunkLen = readArg(chunkHdr and 0x1F)
                            require(chunkLen >= 0L) { "Nested indefinite CBOR string chunk" }
                            require(chunkLen <= (bytes.size - pos).toLong()) { "Truncated indefinite CBOR string chunk" }
                            pos += chunkLen.toInt()
                        }
                    }
                    finishItem()
                }
                4 -> {
                    require(sp < MAX_CBOR_DEPTH) { "CBOR nesting depth exceeds $MAX_CBOR_DEPTH" }
                    when {
                        arg == 0L -> finishItem()
                        arg > 0L -> {
                            require(arg <= (bytes.size - pos).toLong()) { "CBOR array count exceeds remaining bytes" }
                            kindStack[sp] = KIND_DEF_ARRAY
                            remStack[sp] = arg.toInt()
                            sp++
                        }
                        else -> {
                            kindStack[sp] = KIND_INDEF_ARRAY
                            sp++
                        }
                    }
                }
                5 -> {
                    require(sp < MAX_CBOR_DEPTH) { "CBOR nesting depth exceeds $MAX_CBOR_DEPTH" }
                    when {
                        arg == 0L -> finishItem()
                        arg > 0L -> {
                            val remLong = (bytes.size - pos).toLong()
                            require(arg <= remLong / 2L) { "CBOR map entry count exceeds remaining bytes" }
                            kindStack[sp] = KIND_DEF_MAP
                            remStack[sp] = (arg * 2L).toInt()
                            sp++
                        }
                        else -> {
                            kindStack[sp] = KIND_INDEF_MAP
                            mapNeedVal[sp] = false
                            sp++
                        }
                    }
                }
                6 -> {
                    require(arg >= 0L) { "Indefinite length invalid for CBOR tag" }
                    require(sp < MAX_CBOR_DEPTH) { "CBOR nesting depth exceeds $MAX_CBOR_DEPTH" }
                    kindStack[sp] = KIND_TAG
                    sp++
                }
                else -> throw IllegalArgumentException("Unsupported CBOR major type")
            }
        }

        require(pos == bytes.size) { "Trailing bytes after CBOR root value" }
    }

    fun encodeFrame(frame: JamFrame): ByteArray = cbor.encodeToByteArray(frame)

    fun decodeFrame(bytes: ByteArray): JamFrame {
        validateCborLimits(bytes)
        return cbor.decodeFromByteArray(bytes)
    }

    inline fun <reified T> encodePayload(value: T): ByteArray = cbor.encodeToByteArray(value)

    inline fun <reified T> decodePayload(bytes: ByteArray): T {
        validateCborLimits(bytes)
        return cbor.decodeFromByteArray(bytes)
    }
}

object JamLinkCodec {
    const val QUEUE_LINK_PREFIX = "qlink_"

    fun encodeQueueLinkItemId(rawUrl: String): String {
        val clean = rawUrl.trim()
        val b64 = java.util.Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(clean.toByteArray(Charsets.UTF_8))
        return "$QUEUE_LINK_PREFIX$b64"
    }

    fun decodeQueueLinkItemId(itemId: String): String? {
        if (!itemId.startsWith(QUEUE_LINK_PREFIX)) return null
        val encoded = itemId.removePrefix(QUEUE_LINK_PREFIX)
        if (encoded.isEmpty()) return null
        return runCatching {
            val bytes = java.util.Base64.getUrlDecoder().decode(encoded)
            val url = String(bytes, Charsets.UTF_8).trim()
            url.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        }.getOrNull()
    }

    fun linkFingerprint(canonicalUrl: String, durationMs: Long): FileFingerprintPayload {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest("gxjam-link:$canonicalUrl".toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return FileFingerprintPayload(
            sha256Hex = hex,
            sizeBytes = 0L,
            durationMs = durationMs.coerceAtLeast(0L)
        )
    }
}
