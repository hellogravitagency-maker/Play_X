use serde::de::DeserializeOwned;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};

use crate::error::JamError;

pub const PROTOCOL_VERSION_MAJOR: u16 = 1;
pub const PROTOCOL_VERSION_MINOR: u16 = 7;
pub const SCHEDULED_REMINDER_LEAD_MS: i64 = 10 * 60 * 1000;
pub const PRESENCE_HEARTBEAT_INTERVAL_MS: i64 = 60 * 1000;
pub const PRESENCE_STALE_AFTER_MS: i64 = 95 * 1000;
pub const DRAW_STROKE_DP: f32 = 4.0;
pub const DRAW_MAX_POINTS_PER_STROKE: usize = 256;
pub const DRAW_MAX_STROKES: usize = 64;
pub const VOICE_DUCK_FACTOR: f32 = 0.60;

pub const MAX_PARTICIPANTS: usize = 8;
pub const MAX_GUESTS: usize = MAX_PARTICIPANTS - 1;
pub const STREAM_CHUNK_BYTES: usize = 64 * 1024;
pub const FAST_STREAM_CHUNK_BYTES: usize = 256 * 1024;
pub const MAX_STREAM_GUESTS: usize = 4;

pub const MAX_SUBTITLE_SHARE_BYTES: usize = 2 * 1024 * 1024;
pub const MAX_CBOR_FRAME_BYTES: usize = MAX_SUBTITLE_SHARE_BYTES + 16 * 1024;
pub const MAX_AEAD_FRAME_BYTES: usize = MAX_CBOR_FRAME_BYTES + 48;
pub const MAX_CBOR_DEPTH: usize = 16;

pub const VERSION_MISMATCH_MESSAGE: &str = "Ask your friend to update GX Player";
pub const AEAD_RELAY_STREAM_BLOCKED_MSG: &str =
    "Your connection to the host is relayed, so streaming isn't available. Play your own copy instead.";
pub const HOST_LEFT_WAITING_MSG: &str = "The host left. Waiting for a new host...";
pub const RECONNECTING_STATUS_MSG: &str = "Reconnecting...";

pub mod cbor_bytes {
    use serde::de::{Error, Visitor};
    use serde::{Deserializer, Serializer};
    use std::fmt;

    pub fn serialize<S: Serializer>(bytes: &[u8], s: S) -> Result<S::Ok, S::Error> {
        s.serialize_bytes(bytes)
    }

    pub fn deserialize<'de, D: Deserializer<'de>>(d: D) -> Result<Vec<u8>, D::Error> {
        struct BytesVisitor;
        impl<'de> Visitor<'de> for BytesVisitor {
            type Value = Vec<u8>;
            fn expecting(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
                f.write_str("byte array or signed integer sequence")
            }
            fn visit_bytes<E: Error>(self, v: &[u8]) -> Result<Self::Value, E> {
                Ok(v.to_vec())
            }
            fn visit_byte_buf<E: Error>(self, v: Vec<u8>) -> Result<Self::Value, E> {
                Ok(v)
            }
            fn visit_seq<A: serde::de::SeqAccess<'de>>(
                self,
                mut seq: A,
            ) -> Result<Self::Value, A::Error> {
                let mut out = Vec::new();
                while let Some(elem) = seq.next_element::<i64>()? {
                    out.push(elem as i8 as u8);
                }
                Ok(out)
            }
        }
        d.deserialize_any(BytesVisitor)
    }
}

fn is_false(v: &bool) -> bool {
    !*v
}

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Hash, Debug, uniffi::Enum)]
#[allow(non_camel_case_types, clippy::upper_case_acronyms)]
pub enum JamFrameType {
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
    BYE,
}

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug, Default, uniffi::Enum)]
#[allow(non_camel_case_types, clippy::upper_case_acronyms)]
pub enum JamControlMode {
    #[default]
    EVERYONE,
    HOST_ONLY,
}

#[derive(Clone, Copy, PartialEq, Eq, Debug, uniffi::Enum)]
pub enum FileMatchResult {
    Unset,
    MatchExact,
    MismatchSimilarDuration,
    MismatchBlocked,
}

fn default_frame_v() -> i32 {
    1
}

fn default_chunk_size() -> i32 {
    STREAM_CHUNK_BYTES as i32
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct JamFrame {
    #[serde(default = "default_frame_v")]
    pub v: i32,
    pub seq: i64,
    #[serde(rename = "type")]
    pub frame_type: JamFrameType,
    pub sent_at: i64,
    #[serde(default, with = "cbor_bytes")]
    pub payload: Vec<u8>,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct HelloPayload {
    pub participant_id: String,
    pub display_name: String,
    pub avatar_color: i32,
    #[serde(default)]
    pub ed_pub_hex: String,
    #[serde(default)]
    pub x_pub_hex: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub protocol_major: Option<u16>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub protocol_minor: Option<u16>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub resume_token_hex: Option<String>,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct FileFingerprintPayload {
    pub sha256_hex: String,
    pub size_bytes: i64,
    pub duration_ms: i64,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct ClockPingPayload {
    pub ping_id: i64,
    pub t0_ms: i64,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct ClockPongPayload {
    pub ping_id: i64,
    pub t0_ms: i64,
    pub host_recv_ms: i64,
    pub host_send_ms: i64,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct ParticipantSummary {
    pub id: String,
    pub display_name: String,
    #[serde(default)]
    pub avatar_color: i32,
    #[serde(default)]
    pub is_host: bool,
    #[serde(default)]
    pub file_matched: bool,
    #[serde(default)]
    pub is_buffering: bool,
    #[serde(default)]
    pub can_control: bool,
    #[serde(default, skip_serializing_if = "is_false")]
    pub catching_up: bool,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct RoomStatePayload {
    pub playing: bool,
    pub position_ms: i64,
    pub rate: f32,
    pub host_time_ms: i64,
    #[serde(default)]
    pub scheduled_start_host_ms: Option<i64>,
    #[serde(default)]
    pub control_mode: JamControlMode,
    #[serde(default)]
    pub waiting_for_name: Option<String>,
    #[serde(default)]
    pub state_seq: i64,
    #[serde(default)]
    pub participants: Vec<ParticipantSummary>,
    #[serde(default)]
    pub active_source_peer_id: String,
    #[serde(default)]
    pub allow_viewer_video_change: bool,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct ReqSeekPayload {
    pub position_ms: i64,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct ReqRatePayload {
    pub rate: f32,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct BufferingPayload {
    pub buffering: bool,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct ReadyCheckPayload {
    pub check_id: String,
    #[serde(default)]
    pub initiated_by: String,
    #[serde(default)]
    pub active: bool,
    #[serde(default)]
    pub deadline_host_ms: i64,
    #[serde(default)]
    pub ready_peer_ids: Vec<String>,
    #[serde(default)]
    pub countdown_start_host_ms: Option<i64>,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct ReadyAckPayload {
    pub check_id: String,
    pub participant_id: String,
    #[serde(default)]
    pub ready: bool,
}

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug, Default, uniffi::Enum)]
#[allow(non_camel_case_types, clippy::upper_case_acronyms)]
pub enum JamQueuePlaybackMode {
    #[default]
    MODE_A,
    MODE_B,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct SharedQueueItem {
    pub item_id: String,
    pub title: String,
    #[serde(default)]
    pub duration_ms: i64,
    #[serde(default)]
    pub added_by_id: String,
    #[serde(default)]
    pub added_by_name: String,
    #[serde(default)]
    pub playback_mode: JamQueuePlaybackMode,
    #[serde(default)]
    pub voter_ids: Vec<String>,
    #[serde(default)]
    pub added_seq: i64,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub external_url: String,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct QueueStatePayload {
    #[serde(default)]
    pub queue_seq: i64,
    #[serde(default)]
    pub items: Vec<SharedQueueItem>,
    #[serde(default)]
    pub can_members_add: bool,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub external_url: String,
}

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug, Default, uniffi::Enum)]
#[allow(non_camel_case_types, clippy::upper_case_acronyms)]
pub enum JamQueueOpKind {
    #[default]
    ADD,
    UPVOTE,
    REMOVE,
    ADVANCE,
    SET_MODE,
    SET_PERMISSION,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct QueueOpPayload {
    pub op: JamQueueOpKind,
    #[serde(default)]
    pub item_id: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub duration_ms: i64,
    #[serde(default)]
    pub playback_mode: JamQueuePlaybackMode,
    #[serde(default)]
    pub can_members_add: bool,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub external_url: String,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct ChatPayload {
    #[serde(default)]
    pub message_id: String,
    pub sender_id: String,
    pub sender_name: String,
    pub text: String,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct ReactPayload {
    #[serde(default)]
    pub reaction_id: i64,
    pub sender_id: String,
    pub sender_name: String,
    pub symbol: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub position_ms: Option<i64>,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct FriendSavePayload {
    pub ed_pub_hex: String,
    pub x_pub_hex: String,
    pub display_name: String,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct SealedFriendInvitePayload {
    pub nameplate: String,
    pub host_uid: String,
    pub host_ed_pub_hex: String,
    pub host_x_pub_hex: String,
    pub host_name: String,
    #[serde(default)]
    pub video_title: String,
    #[serde(default)]
    pub ts_ms: i64,
    #[serde(default)]
    pub nonce_hex: String,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct ScheduledPartyPayload {
    pub party_id: String,
    pub host_uid: String,
    pub host_ed_pub_hex: String,
    pub host_x_pub_hex: String,
    pub host_name: String,
    #[serde(default)]
    pub video_title: String,
    pub scheduled_start_epoch_ms: i64,
    #[serde(default)]
    pub ts_ms: i64,
    #[serde(default)]
    pub nonce_hex: String,
}

pub fn scheduled_reminder_trigger_ms(scheduled_start_epoch_ms: i64, now_ms: i64) -> Option<i64> {
    if scheduled_start_epoch_ms <= now_ms {
        return None;
    }
    Some(
        scheduled_start_epoch_ms
            .saturating_sub(SCHEDULED_REMINDER_LEAD_MS)
            .max(now_ms),
    )
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct PresenceHeartbeatPayload {
    pub sender_ed_pub_hex: String,
    #[serde(default)]
    pub ts_ms: i64,
    #[serde(default)]
    pub nonce_hex: String,
    #[serde(default)]
    pub online: bool,
}

pub fn is_friend_presence_online(last_seen_ms: i64, now_ms: i64) -> bool {
    last_seen_ms > 0 && now_ms >= last_seen_ms && (now_ms - last_seen_ms) <= PRESENCE_STALE_AFTER_MS
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Debug, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct DrawPoint {
    pub x: f32,
    pub y: f32,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Debug, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct DrawStrokePayload {
    pub stroke_id: String,
    #[serde(default)]
    pub sender_id: String,
    #[serde(default)]
    pub color_idx: u8,
    #[serde(default)]
    pub stroke_dp: f32,
    #[serde(default)]
    pub points: Vec<DrawPoint>,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct VoiceStatePayload {
    pub participant_id: String,
    #[serde(default)]
    pub speaking: bool,
    #[serde(default)]
    pub open_mic: bool,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct StreamMetaPayload {
    pub stream_id: String,
    pub file_size_bytes: i64,
    #[serde(default = "default_chunk_size")]
    pub chunk_size_bytes: i32,
    #[serde(default)]
    pub mime_type: String,
    #[serde(default)]
    pub duration_ms: i64,
    #[serde(default)]
    pub title_hint: String,
    #[serde(default)]
    pub resolution_label: String,
    #[serde(default)]
    pub bitrate_bps: i64,
    #[serde(default)]
    pub poster_webp_b64: String,
    #[serde(default)]
    pub stream_limit_reached: bool,
    #[serde(default)]
    pub source_peer_id: String,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub external_url: String,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub platform_label: String,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct StreamReadyPayload {
    #[serde(default)]
    pub stream_id: String,
    #[serde(default)]
    pub buffered_bytes: i64,
    #[serde(default)]
    pub buffered_ms: i64,
    pub ready: bool,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct SubtitleSharePayload {
    pub file_name: String,
    pub content: String,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct StreamChunkReqPayload {
    pub stream_id: String,
    pub offset_bytes: i64,
    #[serde(default = "default_chunk_size")]
    pub length_bytes: i32,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct StreamChunkDataPayload {
    pub stream_id: String,
    pub offset_bytes: i64,
    #[serde(with = "cbor_bytes")]
    pub data: Vec<u8>,
    #[serde(default)]
    pub eof: bool,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct DirectOfferPayload {
    #[serde(default)]
    pub endpoints: Vec<String>,
    #[serde(default)]
    pub auth_token_hex: String,
    #[serde(default)]
    pub stream_secret_b64: String,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct UdpOfferPayload {
    #[serde(default)]
    pub endpoints: Vec<String>,
    #[serde(default)]
    pub auth_token_hex: String,
    #[serde(default)]
    pub stream_secret_b64: String,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct UdpChunkFragmentPayload {
    pub stream_id: String,
    pub offset_bytes: i64,
    pub total_len: i32,
    pub frag_idx: i32,
    pub frag_count: i32,
    #[serde(with = "cbor_bytes")]
    pub data: Vec<u8>,
    #[serde(default)]
    pub eof: bool,
}

enum CborContainerFrame {
    DefiniteArray(usize),
    DefiniteMap(usize),
    IndefiniteArray,
    IndefiniteMap { expecting_value: bool },
    Tag,
}

/// Validates CBOR size and container nesting bounds iteratively before invoking serde decoding.
pub fn validate_cbor_limits(bytes: &[u8]) -> Result<(), JamError> {
    if bytes.is_empty() {
        return Err(JamError::InvalidCbor {
            msg: "Empty CBOR buffer".into(),
        });
    }
    if bytes.len() > MAX_CBOR_FRAME_BYTES {
        return Err(JamError::InvalidCbor {
            msg: format!(
                "CBOR frame exceeds max size ({} > {MAX_CBOR_FRAME_BYTES})",
                bytes.len()
            ),
        });
    }

    let mut stack: Vec<CborContainerFrame> = Vec::with_capacity(MAX_CBOR_DEPTH);
    let mut pos: usize = 0;
    let mut expect_root = true;

    let read_arg = |pos: &mut usize, ai: u8| -> Result<Option<u64>, JamError> {
        match ai {
            0..=23 => Ok(Some(ai as u64)),
            24 => {
                if *pos >= bytes.len() {
                    return Err(JamError::InvalidCbor {
                        msg: "Truncated CBOR uint8".into(),
                    });
                }
                let v = bytes[*pos] as u64;
                *pos += 1;
                Ok(Some(v))
            }
            25 => {
                if *pos + 2 > bytes.len() {
                    return Err(JamError::InvalidCbor {
                        msg: "Truncated CBOR uint16".into(),
                    });
                }
                let v = u16::from_be_bytes([bytes[*pos], bytes[*pos + 1]]) as u64;
                *pos += 2;
                Ok(Some(v))
            }
            26 => {
                if *pos + 4 > bytes.len() {
                    return Err(JamError::InvalidCbor {
                        msg: "Truncated CBOR uint32".into(),
                    });
                }
                let v = u32::from_be_bytes([
                    bytes[*pos],
                    bytes[*pos + 1],
                    bytes[*pos + 2],
                    bytes[*pos + 3],
                ]) as u64;
                *pos += 4;
                Ok(Some(v))
            }
            27 => {
                if *pos + 8 > bytes.len() {
                    return Err(JamError::InvalidCbor {
                        msg: "Truncated CBOR uint64".into(),
                    });
                }
                let v = u64::from_be_bytes([
                    bytes[*pos],
                    bytes[*pos + 1],
                    bytes[*pos + 2],
                    bytes[*pos + 3],
                    bytes[*pos + 4],
                    bytes[*pos + 5],
                    bytes[*pos + 6],
                    bytes[*pos + 7],
                ]);
                *pos += 8;
                Ok(Some(v))
            }
            31 => Ok(None),
            _ => Err(JamError::InvalidCbor {
                msg: "Reserved CBOR additional info".into(),
            }),
        }
    };

    let finish_item = |stack: &mut Vec<CborContainerFrame>, expect_root: &mut bool| {
        while let Some(top) = stack.last_mut() {
            match top {
                CborContainerFrame::Tag => {
                    stack.pop();
                }
                CborContainerFrame::DefiniteArray(rem) | CborContainerFrame::DefiniteMap(rem) => {
                    *rem -= 1;
                    if *rem == 0 {
                        stack.pop();
                    } else {
                        return;
                    }
                }
                CborContainerFrame::IndefiniteArray => return,
                CborContainerFrame::IndefiniteMap { expecting_value } => {
                    *expecting_value = !*expecting_value;
                    return;
                }
            }
        }
        *expect_root = false;
    };

    while expect_root || !stack.is_empty() {
        if pos >= bytes.len() {
            return Err(JamError::InvalidCbor {
                msg: "Unexpected EOF in CBOR stream".into(),
            });
        }
        let initial = bytes[pos];
        pos += 1;

        if initial == 0xFF {
            let valid_break = matches!(
                stack.last(),
                Some(CborContainerFrame::IndefiniteArray)
                    | Some(CborContainerFrame::IndefiniteMap {
                        expecting_value: false
                    })
            );
            if !valid_break {
                return Err(JamError::InvalidCbor {
                    msg: "Unexpected CBOR break byte".into(),
                });
            }
            stack.pop();
            finish_item(&mut stack, &mut expect_root);
            continue;
        }

        let major = initial >> 5;
        let ai = initial & 0x1F;
        let arg = read_arg(&mut pos, ai)?;

        match major {
            0 | 1 | 7 => {
                if arg.is_none() {
                    return Err(JamError::InvalidCbor {
                        msg: "Indefinite length invalid for CBOR scalar".into(),
                    });
                }
                finish_item(&mut stack, &mut expect_root);
            }
            2 | 3 => {
                if let Some(len) = arg {
                    let rem = (bytes.len() - pos) as u64;
                    if len > rem {
                        return Err(JamError::InvalidCbor {
                            msg: "Truncated CBOR byte/text string".into(),
                        });
                    }
                    pos += len as usize;
                } else {
                    if stack.len() >= MAX_CBOR_DEPTH {
                        return Err(JamError::InvalidCbor {
                            msg: format!("CBOR nesting depth exceeds {MAX_CBOR_DEPTH}"),
                        });
                    }
                    loop {
                        if pos >= bytes.len() {
                            return Err(JamError::InvalidCbor {
                                msg: "Unterminated indefinite CBOR string".into(),
                            });
                        }
                        let hdr = bytes[pos];
                        pos += 1;
                        if hdr == 0xFF {
                            break;
                        }
                        if (hdr >> 5) != major {
                            return Err(JamError::InvalidCbor {
                                msg: "Mismatched chunk inside indefinite CBOR string".into(),
                            });
                        }
                        let Some(chunk_len) = read_arg(&mut pos, hdr & 0x1F)? else {
                            return Err(JamError::InvalidCbor {
                                msg: "Nested indefinite CBOR string chunk".into(),
                            });
                        };
                        let rem = (bytes.len() - pos) as u64;
                        if chunk_len > rem {
                            return Err(JamError::InvalidCbor {
                                msg: "Truncated indefinite CBOR string chunk".into(),
                            });
                        }
                        pos += chunk_len as usize;
                    }
                }
                finish_item(&mut stack, &mut expect_root);
            }
            4 => {
                if stack.len() >= MAX_CBOR_DEPTH {
                    return Err(JamError::InvalidCbor {
                        msg: format!("CBOR nesting depth exceeds {MAX_CBOR_DEPTH}"),
                    });
                }
                match arg {
                    Some(0) => finish_item(&mut stack, &mut expect_root),
                    Some(count) => {
                        let rem = (bytes.len() - pos) as u64;
                        if count > rem {
                            return Err(JamError::InvalidCbor {
                                msg: "CBOR array count exceeds remaining bytes".into(),
                            });
                        }
                        stack.push(CborContainerFrame::DefiniteArray(count as usize));
                    }
                    None => stack.push(CborContainerFrame::IndefiniteArray),
                }
            }
            5 => {
                if stack.len() >= MAX_CBOR_DEPTH {
                    return Err(JamError::InvalidCbor {
                        msg: format!("CBOR nesting depth exceeds {MAX_CBOR_DEPTH}"),
                    });
                }
                match arg {
                    Some(0) => finish_item(&mut stack, &mut expect_root),
                    Some(pairs) => {
                        let rem = (bytes.len() - pos) as u64;
                        if pairs > rem / 2 {
                            return Err(JamError::InvalidCbor {
                                msg: "CBOR map entry count exceeds remaining bytes".into(),
                            });
                        }
                        let items = pairs.checked_mul(2).ok_or_else(|| JamError::InvalidCbor {
                            msg: "CBOR map size overflow".into(),
                        })?;
                        stack.push(CborContainerFrame::DefiniteMap(items as usize));
                    }
                    None => stack.push(CborContainerFrame::IndefiniteMap {
                        expecting_value: false,
                    }),
                }
            }
            6 => {
                if arg.is_none() {
                    return Err(JamError::InvalidCbor {
                        msg: "Indefinite length invalid for CBOR tag".into(),
                    });
                }
                if stack.len() >= MAX_CBOR_DEPTH {
                    return Err(JamError::InvalidCbor {
                        msg: format!("CBOR nesting depth exceeds {MAX_CBOR_DEPTH}"),
                    });
                }
                stack.push(CborContainerFrame::Tag);
            }
            _ => {
                return Err(JamError::InvalidCbor {
                    msg: "Unsupported CBOR major type".into(),
                });
            }
        }
    }

    if pos != bytes.len() {
        return Err(JamError::InvalidCbor {
            msg: "Trailing bytes after CBOR root value".into(),
        });
    }
    Ok(())
}

pub fn encode_cbor<T: Serialize>(value: &T) -> Result<Vec<u8>, JamError> {
    let mut out = Vec::new();
    ciborium::into_writer(value, &mut out).map_err(|e| JamError::InvalidCbor {
        msg: format!("CBOR encode failed: {e}"),
    })?;
    Ok(out)
}

pub fn decode_cbor<T: DeserializeOwned>(bytes: &[u8]) -> Result<T, JamError> {
    validate_cbor_limits(bytes)?;
    ciborium::from_reader(bytes).map_err(|e| JamError::InvalidCbor {
        msg: format!("CBOR decode failed: {e}"),
    })
}

/// Decodes a `JamFrame` and checks AEAD size/CBOR limits cleanly (used by fuzzers and transports).
pub fn decode_aead_and_frame(
    crypto: &gx_crypto::channel::JamSessionCrypto,
    wire_bytes: &[u8],
) -> Result<JamFrame, JamError> {
    if wire_bytes.len() > MAX_AEAD_FRAME_BYTES {
        return Err(JamError::InvalidCbor {
            msg: format!(
                "AEAD frame exceeds max size ({} > {MAX_AEAD_FRAME_BYTES})",
                wire_bytes.len()
            ),
        });
    }
    let dec = crypto.decrypt_frame(wire_bytes.to_vec())?;
    decode_cbor::<JamFrame>(&dec.plaintext)
}

/// Checks if a frame type is permitted over the metered Supabase `AEAD_RELAY` signaling channel.
/// Bulk Mode B media transfer frames are blocked over the relay; chat, sync, control, and subtitles stay enabled.
pub fn frame_allowed_over_aead_relay(frame_type: JamFrameType) -> bool {
    !matches!(
        frame_type,
        JamFrameType::STREAM_REQ | JamFrameType::STREAM_DATA | JamFrameType::STREAM_READY
    )
}

/// Compares local and host file fingerprints (SHA-256 + 2 s duration tolerance).
pub fn compare_fingerprints(
    local: &FileFingerprintPayload,
    remote: &FileFingerprintPayload,
) -> FileMatchResult {
    if local.sha256_hex.is_empty() || remote.sha256_hex.is_empty() {
        return FileMatchResult::Unset;
    }
    if local.sha256_hex == remote.sha256_hex && local.size_bytes == remote.size_bytes {
        FileMatchResult::MatchExact
    } else if (local.duration_ms - remote.duration_ms).abs() <= 2_000 {
        FileMatchResult::MismatchSimilarDuration
    } else {
        FileMatchResult::MismatchBlocked
    }
}

/// Builds deterministic room stream ID from normalized nameplate or secret key.
pub fn stream_id_for_seed(seed: &str) -> String {
    let mut h = Sha256::new();
    h.update(seed.as_bytes());
    let d = h.finalize();
    let mut s = String::with_capacity(16);
    for b in &d[..8] {
        use std::fmt::Write as _;
        let _ = write!(&mut s, "{b:02x}");
    }
    s
}
