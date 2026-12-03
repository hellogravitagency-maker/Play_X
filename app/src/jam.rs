//! GX Jam for Desktop (`gx-player`): E2EE Watch-Together (Mode A + Mode B Host-Stream).
//!
//! Interoperates over the wire with Android GX Player via:
//! - Supabase Auth (anonymous JWT), Edge Functions, and private Realtime channels (`jam:<nameplate>`)
//! - `gx_crypto` (SPAKE2, Noise KK, HKDF-SHA256, XChaCha20-Poly1305 AEAD, Ed25519/X25519)
//! - CBOR control frames matching `JamProtocol.kt`

use base64::engine::general_purpose::STANDARD as B64;
use base64::Engine as _;
use gx_crypto::channel::{JamRole, JamSessionCrypto};
use gx_crypto::code::{generate_code_secret, normalize_code};
use gx_crypto::identity::{
    compute_friend_id, compute_mailbox_id, compute_safety_number, generate_identity, open_invite,
    seal_invite, sign_ed25519, IdentityKeypair,
};
use gx_crypto::noise::NoiseKkSession;
use gx_crypto::pake::Spake2Session;
use serde::{Deserialize, Deserializer, Serialize, Serializer};
use sha2::{Digest, Sha256};
use std::collections::{HashMap, HashSet};
use std::fs::File;
use std::io::{Read, Seek, SeekFrom, Write};
use std::path::{Path, PathBuf};
use std::sync::mpsc::{self, Receiver, Sender};
use std::sync::Arc;
use std::thread;
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};
use tungstenite::Message as WsMessage;

pub const MAX_PARTICIPANTS: usize = 8;
pub const MAX_GUESTS: usize = MAX_PARTICIPANTS - 1;
pub const STREAM_CHUNK_BYTES: usize = 64 * 1024;

mod cbor_bytes {
    use super::*;

    pub fn serialize<S: Serializer>(bytes: &Vec<u8>, s: S) -> Result<S::Ok, S::Error> {
        s.serialize_bytes(bytes)
    }

    pub fn deserialize<'de, D: Deserializer<'de>>(d: D) -> Result<Vec<u8>, D::Error> {
        struct BytesVisitor;
        impl<'de> serde::de::Visitor<'de> for BytesVisitor {
            type Value = Vec<u8>;
            fn expecting(&self, f: &mut std::fmt::Formatter) -> std::fmt::Result {
                f.write_str("byte string or byte array")
            }
            fn visit_bytes<E: serde::de::Error>(self, v: &[u8]) -> Result<Self::Value, E> {
                Ok(v.to_vec())
            }
            fn visit_byte_buf<E: serde::de::Error>(self, v: Vec<u8>) -> Result<Self::Value, E> {
                Ok(v)
            }
            fn visit_seq<A: serde::de::SeqAccess<'de>>(self, mut seq: A) -> Result<Self::Value, A::Error> {
                let mut out = Vec::new();
                while let Some(b) = seq.next_element::<u8>()? {
                    out.push(b);
                }
                Ok(out)
            }
        }
        d.deserialize_any(BytesVisitor)
    }
}

pub fn supabase_url() -> String {
    std::env::var("SUPABASE_URL")
        .ok()
        .filter(|s| !s.trim().is_empty())
        .or_else(|| option_env!("GX_SUPABASE_URL").map(|s| s.to_string()))
        .unwrap_or_default()
}

pub fn supabase_anon_key() -> String {
    std::env::var("SUPABASE_ANON_KEY")
        .ok()
        .filter(|s| !s.trim().is_empty())
        .or_else(|| option_env!("GX_SUPABASE_ANON_KEY").map(|s| s.to_string()))
        .unwrap_or_default()
}

pub fn sanitize_log(msg: &str) -> String {
    let lower = msg.to_lowercase();
    for tok in [
        "sdp",
        "candidate",
        "a=fingerprint",
        "a=ice-pwd",
        "a=ice-ufrag",
        "k_confirm",
        "k_host",
        "k_guest",
        "k_sas",
        "edpriv",
        "xpriv",
        "secret",
        "passphrase",
        "plaintext",
        "spake2",
        "noise_kk",
        "turn_credential",
        "fcm_token",
        "bearer ",
        "eyjhbgci",
    ] {
        if lower.contains(tok) {
            return "[REDACTED: sensitive jam content]".to_string();
        }
    }
    msg.to_string()
}

// ---------------------------------------------------------------------------
// CBOR Wire Protocol (matches JamProtocol.kt)
// ---------------------------------------------------------------------------

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug)]
#[allow(non_camel_case_types)]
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
    BYE,
}

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug, Default)]
#[allow(non_camel_case_types)]
pub enum JamControlMode {
    #[default]
    EVERYONE,
    HOST_ONLY,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct JamFrame {
    pub v: i32,
    pub seq: i64,
    #[serde(rename = "type")]
    pub frame_type: JamFrameType,
    pub sent_at: i64,
    #[serde(with = "cbor_bytes")]
    pub payload: Vec<u8>,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct HelloPayload {
    pub participant_id: String,
    pub display_name: String,
    pub avatar_color: i32,
    #[serde(default)]
    pub ed_pub_hex: String,
    #[serde(default)]
    pub x_pub_hex: String,
}

#[derive(Serialize, Deserialize, Clone, PartialEq, Eq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct FileFingerprintPayload {
    pub sha256_hex: String,
    pub size_bytes: i64,
    pub duration_ms: i64,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct ClockPingPayload {
    pub ping_id: i64,
    pub t0_ms: i64,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct ClockPongPayload {
    pub ping_id: i64,
    pub t0_ms: i64,
    pub host_recv_ms: i64,
    pub host_send_ms: i64,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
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
}

#[derive(Serialize, Deserialize, Clone, Debug)]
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
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct ReqSeekPayload {
    pub position_ms: i64,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct ReqRatePayload {
    pub rate: f32,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct ChatPayload {
    #[serde(default)]
    pub message_id: String,
    pub sender_id: String,
    pub sender_name: String,
    pub text: String,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct ReactPayload {
    #[serde(default)]
    pub reaction_id: i64,
    pub sender_id: String,
    pub sender_name: String,
    pub symbol: String,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct FriendSavePayload {
    pub ed_pub_hex: String,
    pub x_pub_hex: String,
    pub display_name: String,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct SealedFriendInvitePayload {
    pub nameplate: String,
    pub host_uid: String,
    pub host_ed_pub_hex: String,
    pub host_x_pub_hex: String,
    pub host_name: String,
    #[serde(default)]
    pub video_title: String,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct StreamMetaPayload {
    pub stream_id: String,
    pub file_size_bytes: i64,
    pub chunk_size_bytes: i32,
    #[serde(default)]
    pub mime_type: String,
    #[serde(default)]
    pub duration_ms: i64,
    #[serde(default)]
    pub title_hint: String,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct StreamChunkReqPayload {
    pub stream_id: String,
    pub offset_bytes: i64,
    pub length_bytes: i32,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct StreamChunkDataPayload {
    pub stream_id: String,
    pub offset_bytes: i64,
    #[serde(with = "cbor_bytes")]
    pub data: Vec<u8>,
    pub eof: bool,
}

pub fn encode_cbor<T: Serialize>(value: &T) -> Result<Vec<u8>, String> {
    let mut out = Vec::new();
    ciborium::into_writer(value, &mut out).map_err(|e| format!("CBOR encode failed: {e}"))?;
    Ok(out)
}

pub fn decode_cbor<T: for<'de> Deserialize<'de>>(bytes: &[u8]) -> Result<T, String> {
    ciborium::from_reader(bytes).map_err(|e| format!("CBOR decode failed: {e}"))
}

// ---------------------------------------------------------------------------
// File Fingerprinting (matches FileFingerprintCalculator.kt)
// ---------------------------------------------------------------------------

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum FileMatchResult {
    Unset,
    MatchExact,
    MismatchSimilarDuration,
    MismatchBlocked,
}

pub fn compute_file_fingerprint(path: &Path, duration_ms: i64) -> Result<FileFingerprintPayload, String> {
    const SLICE: usize = 4 * 1024 * 1024;
    let mut f = File::open(path).map_err(|e| format!("Cannot open file: {e}"))?;
    let size = f.metadata().map_err(|e| format!("Metadata error: {e}"))?.len();
    let mut hasher = Sha256::new();
    hasher.update(size.to_le_bytes());

    let mut buf = vec![0u8; SLICE];
    let offsets: [u64; 3] = if size <= SLICE as u64 {
        [0, 0, 0]
    } else {
        [
            0,
            (size / 2).saturating_sub((SLICE / 2) as u64),
            size.saturating_sub(SLICE as u64),
        ]
    };

    for off in offsets {
        f.seek(SeekFrom::Start(off)).map_err(|e| format!("Seek error: {e}"))?;
        let to_read = ((size - off) as usize).min(SLICE);
        let mut total = 0usize;
        while total < to_read {
            let n = f.read(&mut buf[total..to_read]).map_err(|e| format!("Read error: {e}"))?;
            if n == 0 {
                break;
            }
            total += n;
        }
        hasher.update(&buf[..total]);
        if size <= SLICE as u64 {
            break;
        }
    }

    let digest = hasher.finalize();
    let sha256_hex = hex_encode(&digest);
    Ok(FileFingerprintPayload {
        sha256_hex,
        size_bytes: size as i64,
        duration_ms,
    })
}

pub fn compare_fingerprints(local: &FileFingerprintPayload, remote: &FileFingerprintPayload) -> FileMatchResult {
    if local.sha256_hex == remote.sha256_hex && local.size_bytes == remote.size_bytes {
        FileMatchResult::MatchExact
    } else if local.duration_ms > 0
        && remote.duration_ms > 0
        && (local.duration_ms - remote.duration_ms).abs() <= 2000
    {
        FileMatchResult::MismatchSimilarDuration
    } else {
        FileMatchResult::MismatchBlocked
    }
}

pub fn hex_encode(bytes: &[u8]) -> String {
    let mut s = String::with_capacity(bytes.len() * 2);
    for b in bytes {
        use std::fmt::Write;
        let _ = write!(&mut s, "{b:02x}");
    }
    s
}

pub fn hex_decode(hex: &str) -> Result<Vec<u8>, String> {
    let clean = hex.trim();
    if clean.len() % 2 != 0 {
        return Err("Invalid hex length".into());
    }
    let mut out = Vec::with_capacity(clean.len() / 2);
    for i in (0..clean.len()).step_by(2) {
        let byte = u8::from_str_radix(&clean[i..i + 2], 16).map_err(|_| "Invalid hex char".to_string())?;
        out.push(byte);
    }
    Ok(out)
}

// ---------------------------------------------------------------------------
// ClockSync & DriftController (matches ClockSync.kt & DriftController.kt)
// ---------------------------------------------------------------------------

pub struct ClockSync {
    pub offset_ms: i64,
    pub best_rtt_ms: i64,
    pub is_synced: bool,
    burst_sent: usize,
    last_ping_at_ms: i64,
    next_ping_id: i64,
    last_resync_at_ms: i64,
}

impl Default for ClockSync {
    fn default() -> Self {
        Self {
            offset_ms: 0,
            best_rtt_ms: i64::MAX,
            is_synced: false,
            burst_sent: 0,
            last_ping_at_ms: -1000,
            next_ping_id: 1,
            last_resync_at_ms: 0,
        }
    }
}

impl ClockSync {
    pub fn next_ping_if_due(&mut self, now_ms: i64) -> Option<(i64, i64)> {
        if !self.is_synced && self.burst_sent < 8 {
            if now_ms - self.last_ping_at_ms >= 100 {
                self.last_ping_at_ms = now_ms;
                self.burst_sent += 1;
                let id = self.next_ping_id;
                self.next_ping_id += 1;
                return Some((id, now_ms));
            }
            return None;
        }
        if now_ms - self.last_resync_at_ms >= 30_000 && now_ms - self.last_ping_at_ms >= 100 {
            self.last_ping_at_ms = now_ms;
            self.last_resync_at_ms = now_ms;
            let id = self.next_ping_id;
            self.next_ping_id += 1;
            return Some((id, now_ms));
        }
        None
    }

    pub fn on_pong(&mut self, pong: &ClockPongPayload, local_recv_ms: i64) {
        let rtt = ((local_recv_ms - pong.t0_ms) - (pong.host_send_ms - pong.host_recv_ms)).max(0);
        let sample_offset = ((pong.host_recv_ms - pong.t0_ms) + (pong.host_send_ms - local_recv_ms)) / 2;
        if !self.is_synced || rtt <= self.best_rtt_ms {
            self.best_rtt_ms = rtt;
            self.offset_ms = sample_offset;
        } else {
            self.offset_ms = ((self.offset_ms as f64) * 0.8 + (sample_offset as f64) * 0.2).round() as i64;
        }
        if self.burst_sent >= 8 || rtt < 150 {
            self.is_synced = true;
        }
    }

    pub fn local_to_host_ms(&self, local_ms: i64) -> i64 {
        local_ms + self.offset_ms
    }

    pub fn host_to_local_ms(&self, host_ms: i64) -> i64 {
        host_ms - self.offset_ms
    }
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub enum DriftCorrection {
    None { drift_ms: i64, nominal_rate: f32 },
    RateNudge { drift_ms: i64, target_rate: f32 },
    HardSeek { drift_ms: i64, target_pos_ms: i64, nominal_rate: f32 },
}

#[derive(Default)]
pub struct DriftController {
    nudging: bool,
}

impl DriftController {
    pub fn expected_position_ms(state: &RoomStatePayload, host_now_ms: i64) -> i64 {
        if !state.playing {
            return state.position_ms;
        }
        let elapsed = (host_now_ms - state.host_time_ms).max(0);
        state.position_ms + ((elapsed as f64) * (state.rate as f64)).round() as i64
    }

    pub fn evaluate(&mut self, state: &RoomStatePayload, host_now_ms: i64, local_pos_ms: i64) -> DriftCorrection {
        let expected = Self::expected_position_ms(state, host_now_ms);
        let drift = local_pos_ms - expected;
        let abs_drift = drift.abs();
        let nominal = state.rate.clamp(0.25, 4.0);

        if !state.playing {
            self.nudging = false;
            return if abs_drift > 180 {
                DriftCorrection::HardSeek {
                    drift_ms: drift,
                    target_pos_ms: expected.max(0),
                    nominal_rate: nominal,
                }
            } else {
                DriftCorrection::None {
                    drift_ms: drift,
                    nominal_rate: nominal,
                }
            };
        }

        if abs_drift > 1000 {
            self.nudging = false;
            return DriftCorrection::HardSeek {
                drift_ms: drift,
                target_pos_ms: (expected + 150).max(0),
                nominal_rate: nominal,
            };
        }

        if abs_drift >= 60 || (self.nudging && abs_drift >= 30) {
            self.nudging = true;
            let adj = (-(drift as f32) / 2000.0).clamp(-0.05, 0.05);
            let target = (nominal * (1.0 + adj)).clamp(0.25, 4.0);
            return DriftCorrection::RateNudge {
                drift_ms: drift,
                target_rate: target,
            };
        }

        self.nudging = false;
        DriftCorrection::None {
            drift_ms: drift,
            nominal_rate: nominal,
        }
    }
}

// ---------------------------------------------------------------------------
// Local Desktop Identity & Friends Storage (%APPDATA%/PlayX/)
// ---------------------------------------------------------------------------

#[derive(Serialize, Deserialize, Clone, Debug)]
pub struct StoredIdentity {
    pub ed_pub_hex: String,
    pub ed_priv_hex: String,
    pub x_pub_hex: String,
    pub x_priv_hex: String,
}

impl StoredIdentity {
    pub fn friend_id(&self) -> String {
        hex_decode(&self.ed_pub_hex)
            .ok()
            .and_then(|b| compute_friend_id(b).ok())
            .unwrap_or_default()
    }

    pub fn mailbox_id(&self) -> String {
        hex_decode(&self.ed_pub_hex)
            .ok()
            .and_then(|b| compute_mailbox_id(b).ok())
            .unwrap_or_default()
    }

    pub fn to_keypair(&self) -> Result<IdentityKeypair, String> {
        Ok(IdentityKeypair {
            ed_pub: hex_decode(&self.ed_pub_hex)?,
            ed_priv: hex_decode(&self.ed_priv_hex)?,
            x_pub: hex_decode(&self.x_pub_hex)?,
            x_priv: hex_decode(&self.x_priv_hex)?,
        })
    }
}

#[derive(Serialize, Deserialize, Clone, Debug)]
pub struct DesktopFriend {
    pub friend_id: String,
    pub display_name: String,
    pub ed_pub_hex: String,
    pub x_pub_hex: String,
    pub mailbox_id: String,
    pub added_at_ms: i64,
    pub verified: bool,
    pub blocked: bool,
}

fn jam_data_dir() -> PathBuf {
    let base = std::env::var_os("APPDATA")
        .map(PathBuf::from)
        .or_else(|| std::env::var_os("HOME").map(|h| PathBuf::from(h).join(".config")))
        .unwrap_or_else(std::env::temp_dir);
    base.join("PlayX")
}

pub fn load_or_create_identity() -> StoredIdentity {
    let path = jam_data_dir().join("jam_identity.json");
    if let Ok(raw) = std::fs::read(&path) {
        if let Ok(id) = serde_json::from_slice::<StoredIdentity>(&raw) {
            return id;
        }
    }
    let kp = generate_identity();
    let stored = StoredIdentity {
        ed_pub_hex: hex_encode(&kp.ed_pub),
        ed_priv_hex: hex_encode(&kp.ed_priv),
        x_pub_hex: hex_encode(&kp.x_pub),
        x_priv_hex: hex_encode(&kp.x_priv),
    };
    if let Some(dir) = path.parent() {
        let _ = std::fs::create_dir_all(dir);
    }
    if let Ok(json) = serde_json::to_vec_pretty(&stored) {
        let _ = std::fs::write(&path, json);
    }
    stored
}

pub fn load_friends() -> Vec<DesktopFriend> {
    let path = jam_data_dir().join("jam_friends.json");
    std::fs::read(path)
        .ok()
        .and_then(|b| serde_json::from_slice(&b).ok())
        .unwrap_or_default()
}

pub fn save_friends(friends: &[DesktopFriend]) {
    let path = jam_data_dir().join("jam_friends.json");
    if let Some(dir) = path.parent() {
        let _ = std::fs::create_dir_all(dir);
    }
    if let Ok(json) = serde_json::to_vec_pretty(friends) {
        let _ = std::fs::write(path, json);
    }
}

pub fn format_safety_number(my_ed_pub_hex: &str, peer_ed_pub_hex: &str) -> String {
    let Ok(a) = hex_decode(my_ed_pub_hex) else { return String::new() };
    let Ok(b) = hex_decode(peer_ed_pub_hex) else { return String::new() };
    let Ok(raw) = compute_safety_number(a, b) else { return String::new() };
    raw.as_bytes()
        .chunks(5)
        .map(|c| std::str::from_utf8(c).unwrap_or(""))
        .collect::<Vec<_>>()
        .join(" ")
}

// ---------------------------------------------------------------------------
// UI <-> Worker State & Commands
// ---------------------------------------------------------------------------

#[derive(Clone, Copy, PartialEq, Eq, Debug, Default)]
pub enum FriendSaveStatus {
    #[default]
    None,
    LocalRequested,
    PeerRequested,
    MutualSaved,
}

#[derive(Clone, Debug)]
pub struct JamParticipantView {
    pub id: String,
    pub display_name: String,
    pub is_host: bool,
    pub file_matched: bool,
    pub is_buffering: bool,
    pub ed_pub_hex: String,
    pub x_pub_hex: String,
    pub friend_save: FriendSaveStatus,
}

#[derive(Clone, Debug)]
pub struct JamChatItem {
    pub id: String,
    pub sender_name: String,
    pub text: String,
    pub is_local: bool,
}

#[derive(Clone, Debug)]
pub struct JamFloatingReactionItem {
    pub id: i64,
    pub sender_name: String,
    pub symbol: String,
    pub created_at: Instant,
}

#[derive(Clone, Debug)]
pub struct PendingInviteView {
    pub invite_id: String,
    pub friend_name: String,
    pub nameplate: String,
    pub host_uid: String,
    pub host_x_pub_hex: String,
    pub video_title: String,
    pub received_at: Instant,
}

#[derive(Clone, Debug)]
pub enum JamPhaseView {
    Idle,
    Creating,
    Connecting,
    HostingLobby,
    NeedsVideo,
    FileCheckReady(FileMatchResult, i64),
    InSession,
    Error(String),
}

#[derive(Clone, Debug)]
pub struct JamUiSnapshot {
    pub active: bool,
    pub is_host: bool,
    pub phase: JamPhaseView,
    pub nameplate: String,
    pub formatted_code: String,
    pub deep_link: String,
    pub expires_at: Option<Instant>,
    pub safety_words: Vec<String>,
    pub connection_label: String,
    pub control_mode: JamControlMode,
    pub waiting_for: Option<String>,
    pub drift_ms: i64,
    pub rtt_ms: i64,
    pub participants: Vec<JamParticipantView>,
    pub remote_stream_meta: Option<StreamMetaPayload>,
    pub stream_progress_bytes: u64,
}

impl Default for JamUiSnapshot {
    fn default() -> Self {
        Self {
            active: false,
            is_host: false,
            phase: JamPhaseView::Idle,
            nameplate: String::new(),
            formatted_code: String::new(),
            deep_link: String::new(),
            expires_at: None,
            safety_words: Vec::new(),
            connection_label: "E2EE Realtime Relay".into(),
            control_mode: JamControlMode::EVERYONE,
            waiting_for: None,
            drift_ms: 0,
            rtt_ms: 0,
            participants: Vec::new(),
            remote_stream_meta: None,
            stream_progress_bytes: 0,
        }
    }
}

pub enum JamCmd {
    StartHost {
        display_name: String,
        video_path: Option<PathBuf>,
        duration_ms: i64,
        relay_only: bool,
        host_stream_enabled: bool,
    },
    InviteFriend {
        friend: DesktopFriend,
        display_name: String,
        video_path: Option<PathBuf>,
        duration_ms: i64,
        host_stream_enabled: bool,
    },
    JoinCode {
        raw_code: String,
        display_name: String,
        relay_only: bool,
    },
    AcceptFriendInvite {
        invite: PendingInviteView,
        display_name: String,
    },
    InviteMore,
    SelectGuestVideo {
        path: PathBuf,
        duration_ms: i64,
    },
    StartModeBStream,
    EnterPlayer,
    SetControlMode(JamControlMode),
    ReqPlay(i64),
    ReqPause(i64),
    ReqSeek(i64),
    ReqRate(f32),
    LocalBuffering(bool),
    UpdateHostPlayback {
        playing: bool,
        pos_ms: i64,
        rate: f32,
    },
    UpdateFollowerPos(i64),
    SendChat(String),
    SendReaction(String),
    SaveFriend(String),
    CheckPendingInvites,
    Leave,
}

pub enum JamEvent {
    Snapshot(JamUiSnapshot),
    ApplyPlay,
    ApplyPause,
    ApplySeek(i64),
    ApplyRate(f32),
    Chat(JamChatItem),
    Reaction(JamFloatingReactionItem),
    FriendSaved(DesktopFriend),
    PendingInvite(PendingInviteView),
    ModeBStreamReady(PathBuf, String),
    Toast(String),
}

// ---------------------------------------------------------------------------
// Desktop Jam Controller (held by PlayerApp)
// ---------------------------------------------------------------------------

pub struct DesktopJamController {
    pub identity: StoredIdentity,
    pub friends: Vec<DesktopFriend>,
    pub snap: JamUiSnapshot,
    pub chat: Vec<JamChatItem>,
    pub unread_chat: usize,
    pub reactions: Vec<JamFloatingReactionItem>,
    pub pending_invite: Option<PendingInviteView>,
    pub join_code_input: String,
    pub display_name_input: String,
    pub chat_draft: String,
    pub show_chat_drawer: bool,
    pub active_tab: usize, // 0 = Session, 1 = Chat, 2 = Friends
    pub selected_friend_id: Option<String>,
    pub show_my_qr: bool,
    tx: Sender<JamCmd>,
    rx: Receiver<JamEvent>,
}

impl DesktopJamController {
    pub fn new() -> Self {
        let identity = load_or_create_identity();
        let friends = load_friends();
        let (cmd_tx, cmd_rx) = mpsc::channel();
        let (evt_tx, evt_rx) = mpsc::channel();

        let id_clone = identity.clone();
        thread::spawn(move || {
            run_jam_worker(id_clone, cmd_rx, evt_tx);
        });

        Self {
            identity,
            friends,
            snap: JamUiSnapshot::default(),
            chat: Vec::new(),
            unread_chat: 0,
            reactions: Vec::new(),
            pending_invite: None,
            join_code_input: String::new(),
            display_name_input: "Desktop".into(),
            chat_draft: String::new(),
            show_chat_drawer: false,
            active_tab: 0,
            selected_friend_id: None,
            show_my_qr: false,
            tx: cmd_tx,
            rx: evt_rx,
        }
    }

    pub fn is_configured() -> bool {
        !supabase_url().is_empty() && !supabase_anon_key().is_empty()
    }

    pub fn send(&self, cmd: JamCmd) {
        let _ = self.tx.send(cmd);
    }

    pub fn poll_events(&mut self) -> Vec<JamEvent> {
        let now = Instant::now();
        self.reactions.retain(|r| now.duration_since(r.created_at) < Duration::from_millis(1500));
        if let Some(inv) = &self.pending_invite {
            if now.duration_since(inv.received_at) > Duration::from_secs(60) {
                self.pending_invite = None;
            }
        }

        let mut out = Vec::new();
        while let Ok(ev) = self.rx.try_recv() {
            match &ev {
                JamEvent::Snapshot(s) => {
                    self.snap = s.clone();
                    if !s.active {
                        self.chat.clear();
                        self.unread_chat = 0;
                        self.reactions.clear();
                    }
                }
                JamEvent::Chat(c) => {
                    self.chat.push(c.clone());
                    if self.chat.len() > 200 {
                        let excess = self.chat.len() - 200;
                        self.chat.drain(..excess);
                    }
                    if !self.show_chat_drawer && self.active_tab != 1 {
                        self.unread_chat += 1;
                    }
                }
                JamEvent::Reaction(r) => {
                    self.reactions.push(r.clone());
                    if self.reactions.len() > 24 {
                        self.reactions.remove(0);
                    }
                }
                JamEvent::FriendSaved(f) => {
                    self.upsert_friend(f.clone());
                }
                JamEvent::PendingInvite(inv) => {
                    self.pending_invite = Some(inv.clone());
                }
                _ => {}
            }
            out.push(ev);
        }
        out
    }

    pub fn upsert_friend(&mut self, friend: DesktopFriend) {
        if let Some(existing) = self.friends.iter_mut().find(|x| x.friend_id == friend.friend_id) {
            *existing = friend;
        } else {
            self.friends.push(friend);
        }
        save_friends(&self.friends);
    }

    pub fn rename_friend(&mut self, friend_id: &str, name: &str) {
        let clean = name.trim();
        if clean.is_empty() {
            return;
        }
        if let Some(f) = self.friends.iter_mut().find(|x| x.friend_id == friend_id) {
            f.display_name = clean.chars().take(32).collect();
            save_friends(&self.friends);
        }
    }

    pub fn toggle_verified(&mut self, friend_id: &str) {
        if let Some(f) = self.friends.iter_mut().find(|x| x.friend_id == friend_id) {
            f.verified = !f.verified;
            save_friends(&self.friends);
        }
    }

    pub fn toggle_blocked(&mut self, friend_id: &str) {
        if let Some(f) = self.friends.iter_mut().find(|x| x.friend_id == friend_id) {
            f.blocked = !f.blocked;
            save_friends(&self.friends);
        }
    }

    pub fn remove_friend(&mut self, friend_id: &str) {
        self.friends.retain(|x| x.friend_id != friend_id);
        save_friends(&self.friends);
    }
}

// ---------------------------------------------------------------------------
// Background Supabase + SPAKE2/Noise KK + Sync Engine Worker
// ---------------------------------------------------------------------------

#[derive(Deserialize)]
struct AuthSignupResponse {
    access_token: String,
    user: AuthUser,
}

#[derive(Deserialize)]
struct AuthUser {
    id: String,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct AllocateResponse {
    nameplate: String,
    #[allow(dead_code)]
    ttl_seconds: Option<u64>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct JoinResponse {
    #[allow(dead_code)]
    nameplate: String,
    host_uid: String,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct FetchInviteWrap {
    invite: Option<FetchedInviteItem>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct FetchedInviteItem {
    invite_id: String,
    ciphertext: String,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
struct SignalingPacket {
    kind: String,
    from_uid: String,
    #[serde(default)]
    to_uid: String,
    #[serde(default)]
    data_b64: String,
}

struct WorkerState {
    base_url: String,
    anon_key: String,
    identity: StoredIdentity,
    access_token: String,
    local_uid: String,

    active: bool,
    is_host: bool,
    phase: JamPhaseView,
    local_name: String,
    nameplate: String,
    secret: String,
    host_uid: String,
    expires_at: Option<Instant>,
    safety_words: Vec<String>,
    control_mode: JamControlMode,
    control_manually_set: bool,
    waiting_for: Option<String>,
    local_video_path: Option<PathBuf>,
    local_fp: Option<FileFingerprintPayload>,
    remote_host_fp: Option<FileFingerprintPayload>,
    host_stream_enabled: bool,
    remote_stream_meta: Option<StreamMetaPayload>,
    stream_temp_path: Option<PathBuf>,
    stream_file: Option<File>,
    stream_written_bytes: u64,
    stream_next_offset: u64,
    stream_ready_emitted: bool,

    ws: Option<tungstenite::WebSocket<tungstenite::stream::MaybeTlsStream<std::net::TcpStream>>>,
    ws_ref: u64,
    last_ws_hb: Instant,
    joined_topics: Vec<String>,

    pending_host_pakes: HashMap<String, (String, Spake2Session)>,
    channel_secrets: HashMap<String, String>,
    expected_noise_friends: HashMap<String, DesktopFriend>,
    guest_pake: Option<Spake2Session>,
    guest_noise: Option<NoiseKkSession>,
    peer_cryptos: HashMap<String, Arc<JamSessionCrypto>>,
    participants: Vec<JamParticipantView>,
    local_friend_saves: HashSet<String>,
    peer_friend_saves: HashMap<String, FriendSavePayload>,

    clock_sync: ClockSync,
    drift_ctrl: DriftController,
    last_known_host_state: Option<RoomStatePayload>,
    host_playing: bool,
    host_pos_ms: i64,
    host_rate: f32,
    state_seq: i64,
    out_seq: i64,
    last_heartbeat: Instant,
    last_ping_tick: Instant,
    scheduled_play_at: Option<Instant>,
    scheduled_play_pos: i64,
    follower_scheduled_play_at: Option<Instant>,
    follower_pos_ms: i64,
    follower_drift_ms: i64,
    buffering_peers: HashMap<String, Instant>,
    paused_by_buffering: bool,
    resume_after_buffer: bool,
    seen_chats: HashSet<String>,
    seen_reactions: HashSet<i64>,
    start_epoch: Instant,
}

impl WorkerState {
    fn now_ms(&self) -> i64 {
        self.start_epoch.elapsed().as_millis() as i64
    }

    fn ensure_signed_in(&mut self) -> Result<(), String> {
        if !self.access_token.is_empty() && !self.local_uid.is_empty() {
            return Ok(());
        }
        if self.base_url.is_empty() || self.anon_key.is_empty() {
            return Err("Supabase URL/Key not configured".into());
        }
        let url = format!("{}/auth/v1/signup", self.base_url.trim_end_matches('/'));
        let resp = ureq::post(&url)
            .set("apikey", &self.anon_key)
            .set("Content-Type", "application/json")
            .send_string("{}")
            .map_err(|e| format!("Anonymous auth failed: {e}"))?;
        let parsed: AuthSignupResponse = resp.into_json().map_err(|e| format!("Auth JSON error: {e}"))?;
        self.access_token = parsed.access_token;
        self.local_uid = parsed.user.id;
        self.register_mailbox();
        Ok(())
    }

    fn register_mailbox(&self) {
        if self.access_token.is_empty() || self.local_uid.is_empty() {
            return;
        }
        let Ok(kp) = self.identity.to_keypair() else { return };
        let mailbox_id = self.identity.mailbox_id();
        let ts = SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis() as i64).unwrap_or(0);
        let msg = format!("gx-jam-mailbox-v1|{mailbox_id}|{}||{ts}", self.local_uid);
        let Ok(sig) = sign_ed25519(kp.ed_priv, msg.into_bytes()) else { return };
        let body = serde_json::json!({
            "mailboxId": mailbox_id,
            "edPubHex": self.identity.ed_pub_hex,
            "fcmToken": "",
            "signatureHex": hex_encode(&sig),
            "timestampMs": ts,
        });
        let _ = self.invoke_fn_raw("register-mailbox", body);
    }

    fn invoke_fn_raw(&self, fn_name: &str, body: serde_json::Value) -> Result<serde_json::Value, String> {
        let url = format!("{}/functions/v1/{fn_name}", self.base_url.trim_end_matches('/'));
        let resp = ureq::post(&url)
            .set("apikey", &self.anon_key)
            .set("Authorization", &format!("Bearer {}", self.access_token))
            .set("Content-Type", "application/json")
            .send_json(body)
            .map_err(|e| match e {
                ureq::Error::Status(code, r) => {
                    let msg = r.into_string().unwrap_or_else(|_| format!("HTTP {code}"));
                    format!("HTTP {code}: {msg}")
                }
                other => format!("Network error: {other}"),
            })?;
        resp.into_json().map_err(|e| format!("Invalid JSON response: {e}"))
    }

    fn ensure_ws_connected(&mut self) -> Result<(), String> {
        if self.ws.is_some() {
            return Ok(());
        }
        let host = self
            .base_url
            .trim_end_matches('/')
            .trim_start_matches("https://")
            .trim_start_matches("http://");
        let ws_url = format!("wss://{host}/realtime/v1/websocket?apikey={}&vsn=1.0.0", self.anon_key);
        let (mut socket, _) = tungstenite::connect(&ws_url).map_err(|e| format!("Realtime connect failed: {e}"))?;
        if let tungstenite::stream::MaybeTlsStream::Rustls(ref mut tls) = socket.get_mut() {
            let _ = tls.sock.set_nonblocking(true);
        }
        self.ws = Some(socket);
        self.last_ws_hb = Instant::now();
        Ok(())
    }

    fn join_realtime_topic(&mut self, nameplate: &str) -> Result<(), String> {
        self.ensure_ws_connected()?;
        let topic = format!("realtime:jam:{nameplate}");
        self.ws_ref += 1;
        let payload = serde_json::json!({
            "topic": topic,
            "event": "phx_join",
            "payload": {
                "config": {
                    "broadcast": { "self": false, "ack": false },
                    "presence": { "key": "" },
                    "private": true
                },
                "access_token": self.access_token
            },
            "ref": self.ws_ref.to_string()
        });
        self.ws_send_json(&payload)?;
        self.joined_topics.push(topic);
        Ok(())
    }

    fn broadcast_sig(&mut self, nameplate: &str, pkt: &SignalingPacket) {
        let topic = format!("realtime:jam:{nameplate}");
        self.ws_ref += 1;
        let msg = serde_json::json!({
            "topic": topic,
            "event": "broadcast",
            "payload": {
                "type": "broadcast",
                "event": "sig",
                "payload": pkt
            },
            "ref": self.ws_ref.to_string()
        });
        let _ = self.ws_send_json(&msg);
    }

    fn ws_send_json(&mut self, val: &serde_json::Value) -> Result<(), String> {
        let Some(ws) = self.ws.as_mut() else {
            return Err("Realtime socket closed".into());
        };
        let txt = val.to_string();
        let mut retries = 0;
        loop {
            match ws.send(WsMessage::Text(txt.clone().into())) {
                Ok(()) => return Ok(()),
                Err(tungstenite::Error::Io(ref e)) if e.kind() == std::io::ErrorKind::WouldBlock && retries < 20 => {
                    retries += 1;
                    thread::sleep(Duration::from_millis(5));
                }
                Err(e) => return Err(format!("WS send failed: {e}")),
            }
        }
    }

    fn reset_session(&mut self, send_bye: bool) {
        if send_bye && self.active {
            let frame = self.make_frame(JamFrameType::BYE, Vec::new());
            let peers: Vec<String> = self.peer_cryptos.keys().cloned().collect();
            for p in peers {
                self.send_encrypted_to(&p, &frame);
            }
            if self.is_host {
                let np = self.nameplate.clone();
                let pkt = SignalingPacket {
                    kind: "HOST_BYE".into(),
                    from_uid: self.local_uid.clone(),
                    to_uid: String::new(),
                    data_b64: String::new(),
                };
                self.broadcast_sig(&np, &pkt);
            }
        }
        if let Some(mut ws) = self.ws.take() {
            for t in self.joined_topics.drain(..) {
                self.ws_ref += 1;
                let leave = serde_json::json!({
                    "topic": t,
                    "event": "phx_leave",
                    "payload": {},
                    "ref": self.ws_ref.to_string()
                });
                let _ = ws.send(WsMessage::Text(leave.to_string().into()));
            }
            let _ = ws.close(None);
        }
        self.active = false;
        self.is_host = false;
        self.phase = JamPhaseView::Idle;
        self.nameplate.clear();
        self.secret.clear();
        self.host_uid.clear();
        self.expires_at = None;
        self.safety_words.clear();
        self.control_mode = JamControlMode::EVERYONE;
        self.control_manually_set = false;
        self.waiting_for = None;
        self.local_fp = None;
        self.remote_host_fp = None;
        self.remote_stream_meta = None;
        self.stream_file = None;
        self.stream_written_bytes = 0;
        self.stream_next_offset = 0;
        self.stream_ready_emitted = false;
        self.pending_host_pakes.clear();
        self.channel_secrets.clear();
        self.expected_noise_friends.clear();
        self.guest_pake = None;
        self.guest_noise = None;
        self.peer_cryptos.clear();
        self.participants.clear();
        self.local_friend_saves.clear();
        self.peer_friend_saves.clear();
        self.clock_sync = ClockSync::default();
        self.drift_ctrl = DriftController::default();
        self.last_known_host_state = None;
        self.scheduled_play_at = None;
        self.follower_scheduled_play_at = None;
        self.buffering_peers.clear();
        self.paused_by_buffering = false;
        self.resume_after_buffer = false;
        self.seen_chats.clear();
        self.seen_reactions.clear();
    }

    fn emit_snapshot(&self, tx: &Sender<JamEvent>) {
        let formatted = if !self.nameplate.is_empty() && self.secret.len() == 8 {
            format!("{} · {} · {}", self.nameplate, &self.secret[..4], &self.secret[4..8])
        } else {
            self.nameplate.clone()
        };
        let deep_link = if !self.nameplate.is_empty() && self.secret.len() == 8 {
            format!("gxplayer://jam#{}-{}-{}", self.nameplate, &self.secret[..4], &self.secret[4..8])
        } else {
            String::new()
        };
        let _ = tx.send(JamEvent::Snapshot(JamUiSnapshot {
            active: self.active,
            is_host: self.is_host,
            phase: self.phase.clone(),
            nameplate: self.nameplate.clone(),
            formatted_code: formatted,
            deep_link,
            expires_at: self.expires_at,
            safety_words: self.safety_words.clone(),
            connection_label: "E2EE XChaCha20-Poly1305 · Realtime Relay".into(),
            control_mode: self.control_mode,
            waiting_for: self.waiting_for.clone(),
            drift_ms: if self.is_host { 0 } else { self.follower_drift_ms },
            rtt_ms: if self.is_host {
                0
            } else if self.clock_sync.best_rtt_ms == i64::MAX {
                0
            } else {
                self.clock_sync.best_rtt_ms
            },
            participants: self.participants.clone(),
            remote_stream_meta: self.remote_stream_meta.clone(),
            stream_progress_bytes: self.stream_written_bytes,
        }));
    }

    fn make_frame(&mut self, frame_type: JamFrameType, payload: Vec<u8>) -> JamFrame {
        self.out_seq += 1;
        JamFrame {
            v: 1,
            seq: self.out_seq,
            frame_type,
            sent_at: self.now_ms(),
            payload,
        }
    }

    fn send_encrypted_to(&mut self, peer_id: &str, frame: &JamFrame) {
        let Some(crypto) = self.peer_cryptos.get(peer_id) else { return };
        let Ok(cbor) = encode_cbor(frame) else { return };
        let Ok(enc) = crypto.encrypt_frame(cbor) else { return };
        let pkt = SignalingPacket {
            kind: "AEAD_RELAY".into(),
            from_uid: self.local_uid.clone(),
            to_uid: peer_id.to_string(),
            data_b64: B64.encode(enc),
        };
        let np = self.nameplate.clone();
        self.broadcast_sig(&np, &pkt);
    }

    fn broadcast_encrypted(&mut self, frame: &JamFrame) {
        let peers: Vec<String> = self.peer_cryptos.keys().cloned().collect();
        for p in peers {
            self.send_encrypted_to(&p, frame);
        }
    }

    fn broadcast_host_state(&mut self, scheduled_start_host_ms: Option<i64>, pos_ms: i64, playing: bool) {
        self.state_seq += 1;
        let summaries = self
            .participants
            .iter()
            .map(|p| ParticipantSummary {
                id: p.id.clone(),
                display_name: p.display_name.clone(),
                avatar_color: 0,
                is_host: p.is_host,
                file_matched: p.file_matched,
                is_buffering: p.is_buffering,
            })
            .collect();
        let state = RoomStatePayload {
            playing,
            position_ms: pos_ms,
            rate: self.host_rate,
            host_time_ms: scheduled_start_host_ms.unwrap_or_else(|| self.now_ms()),
            scheduled_start_host_ms,
            control_mode: self.control_mode,
            waiting_for_name: self.waiting_for.clone(),
            state_seq: self.state_seq,
            participants: summaries,
        };
        if let Ok(payload) = encode_cbor(&state) {
            let f = self.make_frame(JamFrameType::STATE, payload);
            self.broadcast_encrypted(&f);
        }
        self.last_heartbeat = Instant::now();
    }

    fn send_hello_and_fp(&mut self, peer_id: &str) {
        let hello = HelloPayload {
            participant_id: self.local_uid.clone(),
            display_name: self.local_name.clone(),
            avatar_color: 0,
            ed_pub_hex: self.identity.ed_pub_hex.clone(),
            x_pub_hex: self.identity.x_pub_hex.clone(),
        };
        if let Ok(p) = encode_cbor(&hello) {
            let f = self.make_frame(JamFrameType::HELLO, p);
            self.send_encrypted_to(peer_id, &f);
        }
        if let Some(fp) = &self.local_fp {
            if let Ok(p) = encode_cbor(fp) {
                let f = self.make_frame(JamFrameType::FILE_FP, p);
                self.send_encrypted_to(peer_id, &f);
            }
        }
        if self.is_host && self.host_stream_enabled {
            if let (Some(path), Some(fp)) = (&self.local_video_path, &self.local_fp) {
                let title = path.file_name().map(|n| n.to_string_lossy().to_string()).unwrap_or_default();
                let meta = StreamMetaPayload {
                    stream_id: self.nameplate.clone(),
                    file_size_bytes: fp.size_bytes,
                    chunk_size_bytes: STREAM_CHUNK_BYTES as i32,
                    mime_type: "video/mp4".into(),
                    duration_ms: fp.duration_ms,
                    title_hint: title,
                };
                if let Ok(p) = encode_cbor(&meta) {
                    let f = self.make_frame(JamFrameType::STREAM_META, p);
                    self.send_encrypted_to(peer_id, &f);
                }
            }
        }
    }
}

fn run_jam_worker(identity: StoredIdentity, cmd_rx: Receiver<JamCmd>, evt_tx: Sender<JamEvent>) {
    let mut st = WorkerState {
        base_url: supabase_url(),
        anon_key: supabase_anon_key(),
        identity,
        access_token: String::new(),
        local_uid: String::new(),
        active: false,
        is_host: false,
        phase: JamPhaseView::Idle,
        local_name: "Desktop".into(),
        nameplate: String::new(),
        secret: String::new(),
        host_uid: String::new(),
        expires_at: None,
        safety_words: Vec::new(),
        control_mode: JamControlMode::EVERYONE,
        control_manually_set: false,
        waiting_for: None,
        local_video_path: None,
        local_fp: None,
        remote_host_fp: None,
        host_stream_enabled: false,
        remote_stream_meta: None,
        stream_temp_path: None,
        stream_file: None,
        stream_written_bytes: 0,
        stream_next_offset: 0,
        stream_ready_emitted: false,
        ws: None,
        ws_ref: 0,
        last_ws_hb: Instant::now(),
        joined_topics: Vec::new(),
        pending_host_pakes: HashMap::new(),
        channel_secrets: HashMap::new(),
        expected_noise_friends: HashMap::new(),
        guest_pake: None,
        guest_noise: None,
        peer_cryptos: HashMap::new(),
        participants: Vec::new(),
        local_friend_saves: HashSet::new(),
        peer_friend_saves: HashMap::new(),
        clock_sync: ClockSync::default(),
        drift_ctrl: DriftController::default(),
        last_known_host_state: None,
        host_playing: false,
        host_pos_ms: 0,
        host_rate: 1.0,
        state_seq: 0,
        out_seq: 0,
        last_heartbeat: Instant::now(),
        last_ping_tick: Instant::now(),
        scheduled_play_at: None,
        scheduled_play_pos: 0,
        follower_scheduled_play_at: None,
        follower_pos_ms: 0,
        follower_drift_ms: 0,
        buffering_peers: HashMap::new(),
        paused_by_buffering: false,
        resume_after_buffer: false,
        seen_chats: HashSet::new(),
        seen_reactions: HashSet::new(),
        start_epoch: Instant::now(),
    };

    loop {
        while let Ok(cmd) = cmd_rx.try_recv() {
            handle_cmd(&mut st, cmd, &evt_tx);
        }
        pump_ws(&mut st, &evt_tx);
        tick_engine(&mut st, &evt_tx);
        thread::sleep(Duration::from_millis(25));
    }
}

fn handle_cmd(st: &mut WorkerState, cmd: JamCmd, tx: &Sender<JamEvent>) {
    match cmd {
        JamCmd::StartHost {
            display_name,
            video_path,
            duration_ms,
            relay_only: _,
            host_stream_enabled,
        } => {
            st.reset_session(false);
            st.is_host = true;
            st.local_name = if display_name.trim().is_empty() { "Host".into() } else { display_name };
            st.local_video_path = video_path.clone();
            st.host_stream_enabled = host_stream_enabled;
            st.phase = JamPhaseView::Creating;
            st.active = true;
            st.emit_snapshot(tx);

            let res: Result<(), String> = (|| {
                if let Some(p) = &video_path {
                    st.local_fp = Some(compute_file_fingerprint(p, duration_ms)?);
                }
                st.ensure_signed_in()?;
                let alloc_val = st.invoke_fn_raw("allocate-nameplate", serde_json::json!({}))?;
                let alloc: AllocateResponse = serde_json::from_value(alloc_val).map_err(|e| format!("Decode error: {e}"))?;
                st.nameplate = alloc.nameplate.clone();
                st.secret = generate_code_secret();
                st.host_uid = st.local_uid.clone();
                st.channel_secrets.insert(st.nameplate.clone(), st.secret.clone());
                st.join_realtime_topic(&alloc.nameplate)?;
                st.expires_at = Some(Instant::now() + Duration::from_secs(alloc.ttl_seconds.unwrap_or(600)));
                st.participants = vec![JamParticipantView {
                    id: st.local_uid.clone(),
                    display_name: st.local_name.clone(),
                    is_host: true,
                    file_matched: true,
                    is_buffering: false,
                    ed_pub_hex: st.identity.ed_pub_hex.clone(),
                    x_pub_hex: st.identity.x_pub_hex.clone(),
                    friend_save: FriendSaveStatus::None,
                }];
                st.phase = JamPhaseView::HostingLobby;
                Ok(())
            })();
            if let Err(err) = res {
                st.phase = JamPhaseView::Error(sanitize_log(&err));
            }
            st.emit_snapshot(tx);
        }
        JamCmd::InviteFriend {
            friend,
            display_name,
            video_path,
            duration_ms,
            host_stream_enabled,
        } => {
            st.reset_session(false);
            st.is_host = true;
            st.local_name = if display_name.trim().is_empty() { "Host".into() } else { display_name };
            st.local_video_path = video_path.clone();
            st.host_stream_enabled = host_stream_enabled;
            st.phase = JamPhaseView::Creating;
            st.active = true;
            st.emit_snapshot(tx);

            let res: Result<(), String> = (|| {
                if let Some(p) = &video_path {
                    st.local_fp = Some(compute_file_fingerprint(p, duration_ms)?);
                }
                st.ensure_signed_in()?;
                let alloc_val = st.invoke_fn_raw("allocate-nameplate", serde_json::json!({}))?;
                let alloc: AllocateResponse = serde_json::from_value(alloc_val).map_err(|e| format!("Decode error: {e}"))?;
                st.nameplate = alloc.nameplate.clone();
                st.secret = generate_code_secret();
                st.host_uid = st.local_uid.clone();
                st.channel_secrets.insert(st.nameplate.clone(), st.secret.clone());
                st.expected_noise_friends.insert(st.nameplate.clone(), friend.clone());

                let kp = st.identity.to_keypair()?;
                let title = video_path
                    .as_ref()
                    .and_then(|p| p.file_name())
                    .map(|n| n.to_string_lossy().to_string())
                    .unwrap_or_default();
                let payload = encode_cbor(&SealedFriendInvitePayload {
                    nameplate: st.nameplate.clone(),
                    host_uid: st.local_uid.clone(),
                    host_ed_pub_hex: st.identity.ed_pub_hex.clone(),
                    host_x_pub_hex: st.identity.x_pub_hex.clone(),
                    host_name: st.local_name.clone(),
                    video_title: title,
                })?;
                let friend_x = hex_decode(&friend.x_pub_hex)?;
                let sealed = seal_invite(kp.ed_priv, friend_x, payload).map_err(|e| format!("{e:?}"))?;
                let _ = st.invoke_fn_raw(
                    "send-invite",
                    serde_json::json!({
                        "toMailbox": friend.mailbox_id,
                        "ciphertext": B64.encode(sealed)
                    }),
                )?;

                st.join_realtime_topic(&alloc.nameplate)?;
                st.expires_at = Some(Instant::now() + Duration::from_secs(alloc.ttl_seconds.unwrap_or(600)));
                st.participants = vec![JamParticipantView {
                    id: st.local_uid.clone(),
                    display_name: st.local_name.clone(),
                    is_host: true,
                    file_matched: true,
                    is_buffering: false,
                    ed_pub_hex: st.identity.ed_pub_hex.clone(),
                    x_pub_hex: st.identity.x_pub_hex.clone(),
                    friend_save: FriendSaveStatus::None,
                }];
                st.phase = JamPhaseView::HostingLobby;
                Ok(())
            })();
            if let Err(err) = res {
                st.phase = JamPhaseView::Error(sanitize_log(&err));
            }
            st.emit_snapshot(tx);
        }
        JamCmd::JoinCode {
            raw_code,
            display_name,
            relay_only: _,
        } => {
            let parsed = match normalize_code(raw_code) {
                Ok(p) => p,
                Err(_) => {
                    st.active = true;
                    st.phase = JamPhaseView::Error("Invalid 12-character Jam code.".into());
                    st.emit_snapshot(tx);
                    return;
                }
            };
            st.reset_session(false);
            st.is_host = false;
            st.local_name = if display_name.trim().is_empty() { "Guest".into() } else { display_name };
            st.nameplate = parsed.nameplate.clone();
            st.secret = parsed.secret.clone();
            st.active = true;
            st.phase = JamPhaseView::Connecting;
            st.emit_snapshot(tx);

            let res: Result<(), String> = (|| {
                st.ensure_signed_in()?;
                let jval = st.invoke_fn_raw("join-nameplate", serde_json::json!({ "nameplate": st.nameplate }))?;
                let joined: JoinResponse = serde_json::from_value(jval).map_err(|e| format!("Join decode: {e}"))?;
                st.host_uid = joined.host_uid;
                let pake = Spake2Session::new(st.nameplate.clone(), st.secret.clone(), JamRole::Guest)
                    .map_err(|e| format!("SPAKE2 init: {e:?}"))?;
                let out_msg = pake.outbound_message().map_err(|e| format!("SPAKE2 msg: {e:?}"))?;
                st.guest_pake = Some(pake);
                let np = st.nameplate.clone();
                st.join_realtime_topic(&np)?;
                let pkt = SignalingPacket {
                    kind: "PAKE_HELLO".into(),
                    from_uid: st.local_uid.clone(),
                    to_uid: st.host_uid.clone(),
                    data_b64: B64.encode(out_msg),
                };
                st.broadcast_sig(&np, &pkt);
                Ok(())
            })();
            if let Err(err) = res {
                st.phase = JamPhaseView::Error(sanitize_log(&err));
            }
            st.emit_snapshot(tx);
        }
        JamCmd::AcceptFriendInvite { invite, display_name } => {
            st.reset_session(false);
            st.is_host = false;
            st.local_name = if display_name.trim().is_empty() { "Guest".into() } else { display_name };
            st.nameplate = invite.nameplate.clone();
            st.host_uid = invite.host_uid.clone();
            st.active = true;
            st.phase = JamPhaseView::Connecting;
            st.emit_snapshot(tx);

            let res: Result<(), String> = (|| {
                st.ensure_signed_in()?;
                let jval = st.invoke_fn_raw("join-nameplate", serde_json::json!({ "nameplate": st.nameplate }))?;
                let joined: JoinResponse = serde_json::from_value(jval).map_err(|e| format!("Join decode: {e}"))?;
                st.host_uid = joined.host_uid;
                let kp = st.identity.to_keypair()?;
                let host_x = hex_decode(&invite.host_x_pub_hex)?;
                let noise = NoiseKkSession::new_initiator(kp.x_priv, host_x, st.nameplate.clone(), JamRole::Guest)
                    .map_err(|e| format!("Noise KK init: {e:?}"))?;
                let msg1 = noise.write_handshake_message().map_err(|e| format!("Noise KK write: {e:?}"))?;
                st.guest_noise = Some(noise);
                let np = st.nameplate.clone();
                st.join_realtime_topic(&np)?;
                let pkt = SignalingPacket {
                    kind: "NOISE_KK_1".into(),
                    from_uid: st.local_uid.clone(),
                    to_uid: st.host_uid.clone(),
                    data_b64: B64.encode(msg1),
                };
                st.broadcast_sig(&np, &pkt);
                Ok(())
            })();
            if let Err(err) = res {
                st.phase = JamPhaseView::Error(sanitize_log(&err));
            }
            st.emit_snapshot(tx);
        }
        JamCmd::InviteMore => {
            if !st.is_host || !st.active || st.participants.len() >= MAX_PARTICIPANTS {
                return;
            }
            if let Ok(alloc_val) = st.invoke_fn_raw("allocate-nameplate", serde_json::json!({})) {
                if let Ok(alloc) = serde_json::from_value::<AllocateResponse>(alloc_val) {
                    st.nameplate = alloc.nameplate.clone();
                    st.secret = generate_code_secret();
                    st.channel_secrets.insert(st.nameplate.clone(), st.secret.clone());
                    let _ = st.join_realtime_topic(&alloc.nameplate);
                    st.expires_at = Some(Instant::now() + Duration::from_secs(alloc.ttl_seconds.unwrap_or(600)));
                    st.emit_snapshot(tx);
                }
            }
        }
        JamCmd::SelectGuestVideo { path, duration_ms } => {
            if let Ok(fp) = compute_file_fingerprint(&path, duration_ms) {
                st.local_video_path = Some(path);
                st.local_fp = Some(fp.clone());
                let res = st
                    .remote_host_fp
                    .as_ref()
                    .map(|h| compare_fingerprints(&fp, h))
                    .unwrap_or(FileMatchResult::MatchExact);
                let diff = st
                    .remote_host_fp
                    .as_ref()
                    .map(|h| (fp.duration_ms - h.duration_ms).abs())
                    .unwrap_or(0);
                st.phase = JamPhaseView::FileCheckReady(res, diff);
                if let Ok(p) = encode_cbor(&fp) {
                    let f = st.make_frame(JamFrameType::FILE_FP, p);
                    let host = st.host_uid.clone();
                    st.send_encrypted_to(&host, &f);
                }
                st.emit_snapshot(tx);
            }
        }
        JamCmd::StartModeBStream => {
            let Some(meta) = st.remote_stream_meta.clone() else { return };
            let temp_path = std::env::temp_dir().join(format!("gx_jam_stream_{}.mp4", meta.stream_id));
            if let Ok(f) = File::create(&temp_path) {
                st.stream_temp_path = Some(temp_path);
                st.stream_file = Some(f);
                st.stream_written_bytes = 0;
                st.stream_next_offset = 0;
                st.stream_ready_emitted = false;
                request_next_stream_chunk(st, &meta.stream_id);
                st.emit_snapshot(tx);
            }
        }
        JamCmd::EnterPlayer => {
            st.phase = JamPhaseView::InSession;
            st.emit_snapshot(tx);
        }
        JamCmd::SetControlMode(mode) => {
            if st.is_host {
                st.control_manually_set = true;
                st.control_mode = mode;
                st.broadcast_host_state(None, st.host_pos_ms, st.host_playing);
                st.emit_snapshot(tx);
            }
        }
        JamCmd::ReqPlay(pos_ms) => {
            if st.is_host {
                let sched_ms = st.now_ms() + 300;
                st.scheduled_play_at = Some(Instant::now() + Duration::from_millis(300));
                st.scheduled_play_pos = pos_ms.max(0);
                st.host_playing = true;
                st.host_pos_ms = pos_ms.max(0);
                st.broadcast_host_state(Some(sched_ms), st.host_pos_ms, true);
            } else if st.control_mode == JamControlMode::EVERYONE {
                let f = st.make_frame(JamFrameType::REQ_PLAY, Vec::new());
                let h = st.host_uid.clone();
                st.send_encrypted_to(&h, &f);
            }
        }
        JamCmd::ReqPause(pos_ms) => {
            if st.is_host {
                st.scheduled_play_at = None;
                st.host_playing = false;
                st.host_pos_ms = pos_ms.max(0);
                st.broadcast_host_state(None, st.host_pos_ms, false);
            } else if st.control_mode == JamControlMode::EVERYONE {
                let f = st.make_frame(JamFrameType::REQ_PAUSE, Vec::new());
                let h = st.host_uid.clone();
                st.send_encrypted_to(&h, &f);
            }
        }
        JamCmd::ReqSeek(pos_ms) => {
            let clamped = pos_ms.max(0);
            if st.is_host {
                st.host_pos_ms = clamped;
                st.broadcast_host_state(None, clamped, st.host_playing);
            } else if st.control_mode == JamControlMode::EVERYONE {
                if let Ok(p) = encode_cbor(&ReqSeekPayload { position_ms: clamped }) {
                    let f = st.make_frame(JamFrameType::REQ_SEEK, p);
                    let h = st.host_uid.clone();
                    st.send_encrypted_to(&h, &f);
                }
            }
        }
        JamCmd::ReqRate(rate) => {
            let r = rate.clamp(0.25, 4.0);
            if st.is_host {
                st.host_rate = r;
                st.broadcast_host_state(None, st.host_pos_ms, st.host_playing);
            } else if st.control_mode == JamControlMode::EVERYONE {
                if let Ok(p) = encode_cbor(&ReqRatePayload { rate: r }) {
                    let f = st.make_frame(JamFrameType::REQ_RATE, p);
                    let h = st.host_uid.clone();
                    st.send_encrypted_to(&h, &f);
                }
            }
        }
        JamCmd::LocalBuffering(buf) => {
            if !st.is_host && st.active {
                let ty = if buf { JamFrameType::BUFFERING } else { JamFrameType::READY };
                let f = st.make_frame(ty, Vec::new());
                let h = st.host_uid.clone();
                st.send_encrypted_to(&h, &f);
            }
        }
        JamCmd::UpdateHostPlayback { playing, pos_ms, rate } => {
            if st.is_host {
                st.host_playing = playing;
                st.host_pos_ms = pos_ms;
                st.host_rate = rate;
            }
        }
        JamCmd::UpdateFollowerPos(pos_ms) => {
            st.follower_pos_ms = pos_ms;
        }
        JamCmd::SendChat(raw) => {
            let text: String = raw.trim().chars().take(500).collect();
            if text.is_empty() || !st.active {
                return;
            }
            let msg_id = format!("{}-{}-{}", st.local_uid, st.now_ms(), st.out_seq + 1);
            st.seen_chats.insert(msg_id.clone());
            let _ = tx.send(JamEvent::Chat(JamChatItem {
                id: msg_id.clone(),
                sender_name: st.local_name.clone(),
                text: text.clone(),
                is_local: true,
            }));
            if let Ok(p) = encode_cbor(&ChatPayload {
                message_id: msg_id,
                sender_id: st.local_uid.clone(),
                sender_name: st.local_name.clone(),
                text,
            }) {
                let f = st.make_frame(JamFrameType::CHAT, p);
                if st.is_host {
                    st.broadcast_encrypted(&f);
                } else {
                    let h = st.host_uid.clone();
                    st.send_encrypted_to(&h, &f);
                }
            }
        }
        JamCmd::SendReaction(sym) => {
            let clean: String = sym.trim().chars().take(4).collect();
            if clean.is_empty() || !st.active {
                return;
            }
            let rid = st.now_ms() ^ ((st.out_seq + 1) << 20);
            st.seen_reactions.insert(rid);
            let _ = tx.send(JamEvent::Reaction(JamFloatingReactionItem {
                id: rid,
                sender_name: st.local_name.clone(),
                symbol: clean.clone(),
                created_at: Instant::now(),
            }));
            if let Ok(p) = encode_cbor(&ReactPayload {
                reaction_id: rid,
                sender_id: st.local_uid.clone(),
                sender_name: st.local_name.clone(),
                symbol: clean,
            }) {
                let f = st.make_frame(JamFrameType::REACT, p);
                if st.is_host {
                    st.broadcast_encrypted(&f);
                } else {
                    let h = st.host_uid.clone();
                    st.send_encrypted_to(&h, &f);
                }
            }
        }
        JamCmd::SaveFriend(peer_id) => {
            st.local_friend_saves.insert(peer_id.clone());
            if let Ok(p) = encode_cbor(&FriendSavePayload {
                ed_pub_hex: st.identity.ed_pub_hex.clone(),
                x_pub_hex: st.identity.x_pub_hex.clone(),
                display_name: st.local_name.clone(),
            }) {
                let f = st.make_frame(JamFrameType::FRIEND_SAVE, p);
                st.send_encrypted_to(&peer_id, &f);
            }
            if let Some(peer_req) = st.peer_friend_saves.get(&peer_id).cloned() {
                if let Some(f) = make_desktop_friend(&peer_req) {
                    let _ = tx.send(JamEvent::FriendSaved(f));
                    update_participant_friend_status(st, &peer_id, FriendSaveStatus::MutualSaved);
                }
            } else {
                update_participant_friend_status(st, &peer_id, FriendSaveStatus::LocalRequested);
            }
            st.emit_snapshot(tx);
        }
        JamCmd::CheckPendingInvites => {
            if st.ensure_signed_in().is_ok() {
                if let Ok(val) = st.invoke_fn_raw("fetch-invite", serde_json::json!({})) {
                    if let Ok(wrap) = serde_json::from_value::<FetchInviteWrap>(val) {
                        if let Some(item) = wrap.invite {
                            if let (Ok(kp), Ok(sealed)) = (st.identity.to_keypair(), B64.decode(&item.ciphertext)) {
                                if let Ok(opened) = open_invite(kp.x_priv, sealed) {
                                    if let Ok(payload) = decode_cbor::<SealedFriendInvitePayload>(&opened.payload) {
                                        let _ = tx.send(JamEvent::PendingInvite(PendingInviteView {
                                            invite_id: item.invite_id,
                                            friend_name: payload.host_name,
                                            nameplate: payload.nameplate,
                                            host_uid: payload.host_uid,
                                            host_x_pub_hex: payload.host_x_pub_hex,
                                            video_title: payload.video_title,
                                            received_at: Instant::now(),
                                        }));
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        JamCmd::Leave => {
            st.reset_session(true);
            st.emit_snapshot(tx);
        }
    }
}

fn make_desktop_friend(req: &FriendSavePayload) -> Option<DesktopFriend> {
    let ed_bytes = hex_decode(&req.ed_pub_hex).ok()?;
    let x_bytes = hex_decode(&req.x_pub_hex).ok()?;
    if ed_bytes.len() != 32 || x_bytes.len() != 32 {
        return None;
    }
    let friend_id = compute_friend_id(ed_bytes.clone()).ok()?;
    let mailbox_id = compute_mailbox_id(ed_bytes).ok()?;
    let added_at_ms = SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis() as i64).unwrap_or(0);
    Some(DesktopFriend {
        friend_id,
        display_name: req.display_name.trim().chars().take(32).collect(),
        ed_pub_hex: req.ed_pub_hex.to_lowercase(),
        x_pub_hex: req.x_pub_hex.to_lowercase(),
        mailbox_id,
        added_at_ms,
        verified: false,
        blocked: false,
    })
}

fn update_participant_friend_status(st: &mut WorkerState, peer_id: &str, status: FriendSaveStatus) {
    if let Some(p) = st.participants.iter_mut().find(|x| x.id == peer_id) {
        p.friend_save = status;
    }
}

fn request_next_stream_chunk(st: &mut WorkerState, stream_id: &str) {
    let host = st.host_uid.clone();
    if let Ok(p) = encode_cbor(&StreamChunkReqPayload {
        stream_id: stream_id.to_string(),
        offset_bytes: st.stream_next_offset as i64,
        length_bytes: STREAM_CHUNK_BYTES as i32,
    }) {
        let f = st.make_frame(JamFrameType::STREAM_REQ, p);
        st.send_encrypted_to(&host, &f);
    }
}

fn pump_ws(st: &mut WorkerState, tx: &Sender<JamEvent>) {
    if st.ws.is_none() {
        return;
    }
    if st.last_ws_hb.elapsed() >= Duration::from_secs(25) {
        st.ws_ref += 1;
        let hb = serde_json::json!({
            "topic": "phoenix",
            "event": "heartbeat",
            "payload": {},
            "ref": st.ws_ref.to_string()
        });
        let _ = st.ws_send_json(&hb);
        st.last_ws_hb = Instant::now();
    }

    let mut incoming_texts = Vec::new();
    if let Some(ws) = st.ws.as_mut() {
        loop {
            match ws.read() {
                Ok(WsMessage::Text(txt)) => incoming_texts.push(txt.to_string()),
                Ok(WsMessage::Ping(p)) => {
                    let _ = ws.send(WsMessage::Pong(p));
                }
                Ok(_) => {}
                Err(tungstenite::Error::Io(ref e)) if e.kind() == std::io::ErrorKind::WouldBlock => break,
                Err(_) => break,
            }
        }
    }

    for txt in incoming_texts {
        let Ok(val) = serde_json::from_str::<serde_json::Value>(&txt) else { continue };
        if val.get("event").and_then(|e| e.as_str()) != Some("broadcast") {
            continue;
        }
        let topic = val.get("topic").and_then(|t| t.as_str()).unwrap_or("");
        let topic_np = topic.strip_prefix("realtime:jam:").unwrap_or(&st.nameplate).to_string();
        let Some(pkt_val) = val.get("payload").and_then(|p| p.get("payload")) else { continue };
        let Ok(pkt) = serde_json::from_value::<SignalingPacket>(pkt_val.clone()) else { continue };
        if pkt.from_uid == st.local_uid {
            continue;
        }
        handle_signaling_packet(st, &topic_np, pkt, tx);
    }
}

fn handle_signaling_packet(st: &mut WorkerState, np: &str, pkt: SignalingPacket, tx: &Sender<JamEvent>) {
    if st.is_host {
        match pkt.kind.as_str() {
            "PAKE_HELLO" => {
                if st.peer_cryptos.len() >= MAX_GUESTS {
                    st.broadcast_sig(
                        np,
                        &SignalingPacket {
                            kind: "ROOM_FULL".into(),
                            from_uid: st.local_uid.clone(),
                            to_uid: pkt.from_uid,
                            data_b64: String::new(),
                        },
                    );
                    return;
                }
                let sec = st.channel_secrets.get(np).cloned().unwrap_or_else(|| st.secret.clone());
                let Ok(pake) = Spake2Session::new(np.to_string(), sec, JamRole::Host) else { return };
                let Ok(out_msg) = pake.outbound_message() else { return };
                let Ok(peer_bytes) = B64.decode(&pkt.data_b64) else { return };
                let Ok(mac) = pake.process_peer_message(peer_bytes) else { return };
                st.pending_host_pakes.insert(pkt.from_uid.clone(), (np.to_string(), pake));
                st.broadcast_sig(
                    np,
                    &SignalingPacket {
                        kind: "PAKE_HELLO".into(),
                        from_uid: st.local_uid.clone(),
                        to_uid: pkt.from_uid.clone(),
                        data_b64: B64.encode(out_msg),
                    },
                );
                st.broadcast_sig(
                    np,
                    &SignalingPacket {
                        kind: "PAKE_CONFIRM".into(),
                        from_uid: st.local_uid.clone(),
                        to_uid: pkt.from_uid,
                        data_b64: B64.encode(mac),
                    },
                );
            }
            "PAKE_CONFIRM" if pkt.to_uid == st.local_uid => {
                let Some((_, pake)) = st.pending_host_pakes.remove(&pkt.from_uid) else { return };
                let Ok(mac) = B64.decode(&pkt.data_b64) else { return };
                match pake.verify_peer_confirmation(mac) {
                    Ok(crypto) => {
                        if st.safety_words.is_empty() {
                            st.safety_words = crypto.safety_words();
                        }
                        st.peer_cryptos.insert(pkt.from_uid.clone(), crypto);
                        st.send_hello_and_fp(&pkt.from_uid);
                        st.emit_snapshot(tx);
                    }
                    Err(_) => {
                        let _ = tx.send(JamEvent::Toast("Someone tried a wrong Jam code".into()));
                    }
                }
            }
            "NOISE_KK_1" if pkt.to_uid == st.local_uid => {
                let Some(friend) = st.expected_noise_friends.get(np).cloned() else { return };
                if friend.blocked {
                    return;
                }
                let Ok(kp) = st.identity.to_keypair() else { return };
                let Ok(friend_x) = hex_decode(&friend.x_pub_hex) else { return };
                let Ok(noise) = NoiseKkSession::new_responder(kp.x_priv, friend_x, np.to_string(), JamRole::Host) else { return };
                let Ok(msg1) = B64.decode(&pkt.data_b64) else { return };
                if noise.read_handshake_message(msg1).is_err() {
                    return;
                }
                let Ok(msg2) = noise.write_handshake_message() else { return };
                let Ok(crypto) = noise.finish() else { return };
                if st.safety_words.is_empty() {
                    st.safety_words = crypto.safety_words();
                }
                st.peer_cryptos.insert(pkt.from_uid.clone(), crypto);
                st.broadcast_sig(
                    np,
                    &SignalingPacket {
                        kind: "NOISE_KK_2".into(),
                        from_uid: st.local_uid.clone(),
                        to_uid: pkt.from_uid.clone(),
                        data_b64: B64.encode(msg2),
                    },
                );
                st.send_hello_and_fp(&pkt.from_uid);
                st.emit_snapshot(tx);
            }
            "AEAD_RELAY" if pkt.to_uid == st.local_uid => {
                let Ok(raw) = B64.decode(&pkt.data_b64) else { return };
                let Some(crypto) = st.peer_cryptos.get(&pkt.from_uid).cloned() else { return };
                if let Ok(dec) = crypto.decrypt_frame(raw) {
                    handle_decrypted_frame(st, &pkt.from_uid, &dec.plaintext, tx);
                }
            }
            _ => {}
        }
    } else {
        match pkt.kind.as_str() {
            "ROOM_FULL" if pkt.to_uid == st.local_uid => {
                st.reset_session(false);
                st.phase = JamPhaseView::Error("This Jam room is full (8 people max).".into());
                st.emit_snapshot(tx);
            }
            "PAKE_HELLO" if pkt.to_uid == st.local_uid => {
                let Some(pake) = st.guest_pake.as_ref() else { return };
                let Ok(bytes) = B64.decode(&pkt.data_b64) else { return };
                if let Ok(mac) = pake.process_peer_message(bytes) {
                    st.broadcast_sig(
                        np,
                        &SignalingPacket {
                            kind: "PAKE_CONFIRM".into(),
                            from_uid: st.local_uid.clone(),
                            to_uid: st.host_uid.clone(),
                            data_b64: B64.encode(mac),
                        },
                    );
                }
            }
            "PAKE_CONFIRM" if pkt.to_uid == st.local_uid => {
                let Some(pake) = st.guest_pake.take() else { return };
                let Ok(mac) = B64.decode(&pkt.data_b64) else { return };
                match pake.verify_peer_confirmation(mac) {
                    Ok(crypto) => {
                        st.safety_words = crypto.safety_words();
                        let h = st.host_uid.clone();
                        st.peer_cryptos.insert(h.clone(), crypto);
                        st.phase = JamPhaseView::NeedsVideo;
                        st.send_hello_and_fp(&h);
                        st.emit_snapshot(tx);
                    }
                    Err(_) => {
                        let _ = st.invoke_fn_raw("report-failure", serde_json::json!({ "nameplate": np }));
                        st.reset_session(false);
                        st.phase = JamPhaseView::Error("Wrong Jam code. Check with the host and try again.".into());
                        st.emit_snapshot(tx);
                    }
                }
            }
            "NOISE_KK_2" if pkt.to_uid == st.local_uid => {
                let Some(noise) = st.guest_noise.take() else { return };
                let Ok(msg2) = B64.decode(&pkt.data_b64) else { return };
                if noise.read_handshake_message(msg2).is_err() {
                    st.reset_session(false);
                    st.phase = JamPhaseView::Error("Friend authentication failed.".into());
                    st.emit_snapshot(tx);
                    return;
                }
                if let Ok(crypto) = noise.finish() {
                    st.safety_words = crypto.safety_words();
                    let h = st.host_uid.clone();
                    st.peer_cryptos.insert(h.clone(), crypto);
                    st.phase = JamPhaseView::NeedsVideo;
                    st.send_hello_and_fp(&h);
                    st.emit_snapshot(tx);
                }
            }
            "AEAD_RELAY" if pkt.to_uid == st.local_uid => {
                let Ok(raw) = B64.decode(&pkt.data_b64) else { return };
                let Some(crypto) = st.peer_cryptos.get(&pkt.from_uid).cloned() else { return };
                if let Ok(dec) = crypto.decrypt_frame(raw) {
                    handle_decrypted_frame(st, &pkt.from_uid, &dec.plaintext, tx);
                }
            }
            "HOST_BYE" => {
                st.reset_session(false);
                st.phase = JamPhaseView::Error("Host ended the Jam session.".into());
                st.emit_snapshot(tx);
            }
            _ => {}
        }
    }
}

fn handle_decrypted_frame(st: &mut WorkerState, peer_id: &str, cbor_bytes: &[u8], tx: &Sender<JamEvent>) {
    let Ok(frame) = decode_cbor::<JamFrame>(cbor_bytes) else { return };
    match frame.frame_type {
        JamFrameType::HELLO => {
            if let Ok(hello) = decode_cbor::<HelloPayload>(&frame.payload) {
                if let Some(p) = st.participants.iter_mut().find(|x| x.id == peer_id) {
                    p.display_name = hello.display_name;
                    p.ed_pub_hex = hello.ed_pub_hex;
                    p.x_pub_hex = hello.x_pub_hex;
                } else if !st.is_host || st.participants.len() < MAX_PARTICIPANTS {
                    st.participants.push(JamParticipantView {
                        id: peer_id.to_string(),
                        display_name: hello.display_name,
                        is_host: !st.is_host,
                        file_matched: false,
                        is_buffering: false,
                        ed_pub_hex: hello.ed_pub_hex,
                        x_pub_hex: hello.x_pub_hex,
                        friend_save: FriendSaveStatus::None,
                    });
                    if st.is_host && !st.control_manually_set && st.participants.len() >= 3 {
                        st.control_mode = JamControlMode::HOST_ONLY;
                    }
                    if st.is_host {
                        st.broadcast_host_state(None, st.host_pos_ms, st.host_playing);
                    }
                }
                st.emit_snapshot(tx);
            }
        }
        JamFrameType::FILE_FP => {
            if let Ok(fp) = decode_cbor::<FileFingerprintPayload>(&frame.payload) {
                if !st.is_host {
                    st.remote_host_fp = Some(fp.clone());
                    if let Some(local) = &st.local_fp {
                        let res = compare_fingerprints(local, &fp);
                        let diff = (local.duration_ms - fp.duration_ms).abs();
                        if matches!(st.phase, JamPhaseView::FileCheckReady(_, _)) {
                            st.phase = JamPhaseView::FileCheckReady(res, diff);
                        }
                    }
                } else {
                    let matched = st
                        .local_fp
                        .as_ref()
                        .is_some_and(|l| compare_fingerprints(l, &fp) != FileMatchResult::MismatchBlocked);
                    if let Some(p) = st.participants.iter_mut().find(|x| x.id == peer_id) {
                        p.file_matched = matched;
                    }
                    st.broadcast_host_state(None, st.host_pos_ms, st.host_playing);
                }
                st.emit_snapshot(tx);
            }
        }
        JamFrameType::CLOCK_PING if st.is_host => {
            if let Ok(ping) = decode_cbor::<ClockPingPayload>(&frame.payload) {
                let recv_ms = st.now_ms();
                let pong = ClockPongPayload {
                    ping_id: ping.ping_id,
                    t0_ms: ping.t0_ms,
                    host_recv_ms: recv_ms,
                    host_send_ms: st.now_ms(),
                };
                if let Ok(p) = encode_cbor(&pong) {
                    let f = st.make_frame(JamFrameType::CLOCK_PONG, p);
                    st.send_encrypted_to(peer_id, &f);
                }
            }
        }
        JamFrameType::CLOCK_PONG if !st.is_host => {
            if let Ok(pong) = decode_cbor::<ClockPongPayload>(&frame.payload) {
                let recv_ms = st.now_ms();
                st.clock_sync.on_pong(&pong, recv_ms);
                st.emit_snapshot(tx);
            }
        }
        JamFrameType::STATE if !st.is_host => {
            if let Ok(state) = decode_cbor::<RoomStatePayload>(&frame.payload) {
                if let Some(prev) = &st.last_known_host_state {
                    if state.state_seq < prev.state_seq {
                        return;
                    }
                }
                st.control_mode = state.control_mode;
                st.waiting_for = state.waiting_for_name.clone();
                if !state.participants.is_empty() {
                    let prev_map: HashMap<String, JamParticipantView> =
                        st.participants.drain(..).map(|p| (p.id.clone(), p)).collect();
                    for s in &state.participants {
                        let old = prev_map.get(&s.id);
                        st.participants.push(JamParticipantView {
                            id: s.id.clone(),
                            display_name: s.display_name.clone(),
                            is_host: s.is_host,
                            file_matched: s.file_matched,
                            is_buffering: s.is_buffering,
                            ed_pub_hex: old.map(|o| o.ed_pub_hex.clone()).unwrap_or_default(),
                            x_pub_hex: old.map(|o| o.x_pub_hex.clone()).unwrap_or_default(),
                            friend_save: old.map(|o| o.friend_save).unwrap_or(FriendSaveStatus::None),
                        });
                    }
                }
                if let Some(sched) = state.scheduled_start_host_ms {
                    if state.playing && state.waiting_for_name.is_none() {
                        let local_target = st.clock_sync.host_to_local_ms(sched);
                        let delta = local_target - st.now_ms();
                        let _ = tx.send(JamEvent::ApplySeek(state.position_ms));
                        if delta > 0 {
                            st.follower_scheduled_play_at = Some(Instant::now() + Duration::from_millis(delta as u64));
                            let _ = tx.send(JamEvent::ApplyPause);
                        } else {
                            st.follower_scheduled_play_at = None;
                            let _ = tx.send(JamEvent::ApplyPlay);
                        }
                    }
                } else if !state.playing || state.waiting_for_name.is_some() {
                    st.follower_scheduled_play_at = None;
                    let _ = tx.send(JamEvent::ApplyPause);
                    let expected = DriftController::expected_position_ms(&state, st.clock_sync.local_to_host_ms(st.now_ms()));
                    if (st.follower_pos_ms - expected).abs() > 150 {
                        let _ = tx.send(JamEvent::ApplySeek(expected));
                    }
                } else if !st.clock_sync.is_synced {
                    let _ = tx.send(JamEvent::ApplyRate(state.rate));
                    let _ = tx.send(JamEvent::ApplyPlay);
                }
                st.last_known_host_state = Some(state);
                st.emit_snapshot(tx);
            }
        }
        JamFrameType::REQ_PLAY if st.is_host && st.control_mode == JamControlMode::EVERYONE => {
            let sched_ms = st.now_ms() + 300;
            st.scheduled_play_at = Some(Instant::now() + Duration::from_millis(300));
            st.scheduled_play_pos = st.host_pos_ms;
            st.host_playing = true;
            st.broadcast_host_state(Some(sched_ms), st.host_pos_ms, true);
        }
        JamFrameType::REQ_PAUSE if st.is_host && st.control_mode == JamControlMode::EVERYONE => {
            st.scheduled_play_at = None;
            st.host_playing = false;
            let _ = tx.send(JamEvent::ApplyPause);
            st.broadcast_host_state(None, st.host_pos_ms, false);
        }
        JamFrameType::REQ_SEEK if st.is_host && st.control_mode == JamControlMode::EVERYONE => {
            if let Ok(req) = decode_cbor::<ReqSeekPayload>(&frame.payload) {
                let p = req.position_ms.max(0);
                st.host_pos_ms = p;
                let _ = tx.send(JamEvent::ApplySeek(p));
                st.broadcast_host_state(None, p, st.host_playing);
            }
        }
        JamFrameType::REQ_RATE if st.is_host && st.control_mode == JamControlMode::EVERYONE => {
            if let Ok(req) = decode_cbor::<ReqRatePayload>(&frame.payload) {
                let r = req.rate.clamp(0.25, 4.0);
                st.host_rate = r;
                let _ = tx.send(JamEvent::ApplyRate(r));
                st.broadcast_host_state(None, st.host_pos_ms, st.host_playing);
            }
        }
        JamFrameType::BUFFERING if st.is_host => {
            st.buffering_peers.entry(peer_id.to_string()).or_insert_with(Instant::now);
            if let Some(p) = st.participants.iter_mut().find(|x| x.id == peer_id) {
                p.is_buffering = true;
            }
            st.emit_snapshot(tx);
        }
        JamFrameType::READY if st.is_host => {
            st.buffering_peers.remove(peer_id);
            if let Some(p) = st.participants.iter_mut().find(|x| x.id == peer_id) {
                p.is_buffering = false;
            }
            st.emit_snapshot(tx);
        }
        JamFrameType::CHAT => {
            if let Ok(chat) = decode_cbor::<ChatPayload>(&frame.payload) {
                let id = if chat.message_id.is_empty() {
                    format!("{peer_id}-{}", frame.sent_at)
                } else {
                    chat.message_id.clone()
                };
                if st.seen_chats.insert(id.clone()) {
                    let _ = tx.send(JamEvent::Chat(JamChatItem {
                        id,
                        sender_name: chat.sender_name.clone(),
                        text: chat.text.chars().take(500).collect(),
                        is_local: false,
                    }));
                    if st.is_host {
                        let others: Vec<String> = st
                            .peer_cryptos
                            .keys()
                            .filter(|k| k.as_str() != peer_id)
                            .cloned()
                            .collect();
                        let f = st.make_frame(JamFrameType::CHAT, frame.payload.clone());
                        for o in others {
                            st.send_encrypted_to(&o, &f);
                        }
                    }
                }
            }
        }
        JamFrameType::REACT => {
            if let Ok(react) = decode_cbor::<ReactPayload>(&frame.payload) {
                let rid = if react.reaction_id == 0 { frame.sent_at } else { react.reaction_id };
                if st.seen_reactions.insert(rid) {
                    let _ = tx.send(JamEvent::Reaction(JamFloatingReactionItem {
                        id: rid,
                        sender_name: react.sender_name.clone(),
                        symbol: react.symbol.chars().take(4).collect(),
                        created_at: Instant::now(),
                    }));
                    if st.is_host {
                        let others: Vec<String> = st
                            .peer_cryptos
                            .keys()
                            .filter(|k| k.as_str() != peer_id)
                            .cloned()
                            .collect();
                        let f = st.make_frame(JamFrameType::REACT, frame.payload.clone());
                        for o in others {
                            st.send_encrypted_to(&o, &f);
                        }
                    }
                }
            }
        }
        JamFrameType::FRIEND_SAVE => {
            if let Ok(req) = decode_cbor::<FriendSavePayload>(&frame.payload) {
                st.peer_friend_saves.insert(peer_id.to_string(), req.clone());
                if st.local_friend_saves.contains(peer_id) {
                    if let Some(f) = make_desktop_friend(&req) {
                        let _ = tx.send(JamEvent::FriendSaved(f));
                        update_participant_friend_status(st, peer_id, FriendSaveStatus::MutualSaved);
                    }
                } else {
                    update_participant_friend_status(st, peer_id, FriendSaveStatus::PeerRequested);
                }
                st.emit_snapshot(tx);
            }
        }
        JamFrameType::STREAM_META if !st.is_host => {
            if let Ok(meta) = decode_cbor::<StreamMetaPayload>(&frame.payload) {
                st.remote_stream_meta = Some(meta);
                st.emit_snapshot(tx);
            }
        }
        JamFrameType::STREAM_REQ if st.is_host && st.host_stream_enabled => {
            if let Ok(req) = decode_cbor::<StreamChunkReqPayload>(&frame.payload) {
                if let Some(path) = &st.local_video_path {
                    if let Ok(mut file) = File::open(path) {
                        let total_len = file.metadata().map(|m| m.len()).unwrap_or(0);
                        let off = req.offset_bytes.max(0) as u64;
                        let req_len = (req.length_bytes.max(1) as usize).min(STREAM_CHUNK_BYTES);
                        if file.seek(SeekFrom::Start(off)).is_ok() {
                            let mut buf = vec![0u8; req_len];
                            let n = file.read(&mut buf).unwrap_or(0);
                            buf.truncate(n);
                            let eof = off + (n as u64) >= total_len || n == 0;
                            if let Ok(p) = encode_cbor(&StreamChunkDataPayload {
                                stream_id: req.stream_id,
                                offset_bytes: req.offset_bytes,
                                data: buf,
                                eof,
                            }) {
                                let f = st.make_frame(JamFrameType::STREAM_DATA, p);
                                st.send_encrypted_to(peer_id, &f);
                            }
                        }
                    }
                }
            }
        }
        JamFrameType::STREAM_DATA if !st.is_host => {
            if let Ok(chunk) = decode_cbor::<StreamChunkDataPayload>(&frame.payload) {
                if let Some(file) = st.stream_file.as_mut() {
                    if file.seek(SeekFrom::Start(chunk.offset_bytes.max(0) as u64)).is_ok() {
                        let _ = file.write_all(&chunk.data);
                        st.stream_written_bytes = st.stream_written_bytes.max(chunk.offset_bytes.max(0) as u64 + chunk.data.len() as u64);
                        st.stream_next_offset = st.stream_written_bytes;
                    }
                }
                if !st.stream_ready_emitted && (chunk.eof || st.stream_written_bytes >= 512 * 1024) {
                    st.stream_ready_emitted = true;
                    if let Some(p) = &st.stream_temp_path {
                        let title = st
                            .remote_stream_meta
                            .as_ref()
                            .map(|m| m.title_hint.clone())
                            .filter(|s| !s.is_empty())
                            .unwrap_or_else(|| "Host Stream (Mode B)".into());
                        let _ = tx.send(JamEvent::ModeBStreamReady(p.clone(), title));
                    }
                }
                if !chunk.eof {
                    request_next_stream_chunk(st, &chunk.stream_id);
                } else {
                    st.stream_file = None;
                }
                st.emit_snapshot(tx);
            }
        }
        JamFrameType::BYE => {
            if !st.is_host {
                st.reset_session(false);
                st.phase = JamPhaseView::Error("Host ended the Jam.".into());
                st.emit_snapshot(tx);
            } else {
                st.peer_cryptos.remove(peer_id);
                st.participants.retain(|p| p.id != peer_id);
                st.buffering_peers.remove(peer_id);
                st.broadcast_host_state(None, st.host_pos_ms, st.host_playing);
                st.emit_snapshot(tx);
            }
        }
        _ => {}
    }
}

fn tick_engine(st: &mut WorkerState, tx: &Sender<JamEvent>) {
    if !st.active {
        return;
    }
    if st.is_host {
        if let Some(at) = st.scheduled_play_at {
            if Instant::now() >= at {
                st.scheduled_play_at = None;
                if !st.paused_by_buffering {
                    let _ = tx.send(JamEvent::ApplySeek(st.scheduled_play_pos));
                    let _ = tx.send(JamEvent::ApplyPlay);
                }
            }
        }
        let stalled = st
            .buffering_peers
            .iter()
            .find(|(_, since)| since.elapsed() >= Duration::from_millis(500))
            .map(|(id, _)| id.clone());
        if let Some(stalled_id) = stalled {
            let name = st
                .participants
                .iter()
                .find(|p| p.id == stalled_id)
                .map(|p| p.display_name.clone())
                .unwrap_or_else(|| "peer".into());
            if !st.paused_by_buffering && st.host_playing {
                st.paused_by_buffering = true;
                st.resume_after_buffer = true;
                st.waiting_for = Some(name);
                let _ = tx.send(JamEvent::ApplyPause);
                st.broadcast_host_state(None, st.host_pos_ms, false);
                st.emit_snapshot(tx);
            }
        } else if st.paused_by_buffering && st.buffering_peers.is_empty() {
            st.paused_by_buffering = false;
            st.waiting_for = None;
            if st.resume_after_buffer {
                st.resume_after_buffer = false;
                let sched_ms = st.now_ms() + 300;
                st.scheduled_play_at = Some(Instant::now() + Duration::from_millis(300));
                st.scheduled_play_pos = st.host_pos_ms;
                st.broadcast_host_state(Some(sched_ms), st.host_pos_ms, true);
            }
            st.emit_snapshot(tx);
        }

        if st.last_heartbeat.elapsed() >= Duration::from_millis(1000) && !st.peer_cryptos.is_empty() {
            st.broadcast_host_state(None, st.host_pos_ms, st.host_playing && !st.paused_by_buffering);
        }
    } else if !st.peer_cryptos.is_empty() {
        if st.last_ping_tick.elapsed() >= Duration::from_millis(50) {
            st.last_ping_tick = Instant::now();
            let now_ms = st.now_ms();
            if let Some((ping_id, t0)) = st.clock_sync.next_ping_if_due(now_ms) {
                if let Ok(p) = encode_cbor(&ClockPingPayload { ping_id, t0_ms: t0 }) {
                    let f = st.make_frame(JamFrameType::CLOCK_PING, p);
                    let h = st.host_uid.clone();
                    st.send_encrypted_to(&h, &f);
                }
            }
        }
        if let Some(at) = st.follower_scheduled_play_at {
            if Instant::now() >= at {
                st.follower_scheduled_play_at = None;
                let _ = tx.send(JamEvent::ApplyPlay);
            }
        }
        if let Some(state) = st.last_known_host_state.clone() {
            if st.clock_sync.is_synced && st.follower_scheduled_play_at.is_none() {
                let host_now = st.clock_sync.local_to_host_ms(st.now_ms());
                match st.drift_ctrl.evaluate(&state, host_now, st.follower_pos_ms) {
                    DriftCorrection::None { drift_ms, nominal_rate } => {
                        st.follower_drift_ms = drift_ms;
                        let _ = tx.send(JamEvent::ApplyRate(nominal_rate));
                    }
                    DriftCorrection::RateNudge { drift_ms, target_rate } => {
                        st.follower_drift_ms = drift_ms;
                        let _ = tx.send(JamEvent::ApplyRate(target_rate));
                    }
                    DriftCorrection::HardSeek { drift_ms, target_pos_ms, nominal_rate } => {
                        st.follower_drift_ms = drift_ms;
                        let _ = tx.send(JamEvent::ApplySeek(target_pos_ms));
                        let _ = tx.send(JamEvent::ApplyRate(nominal_rate));
                    }
                }
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cbor_frame_roundtrip_and_fingerprint_match() {
        let state = RoomStatePayload {
            playing: true,
            position_ms: 42_500,
            rate: 1.25,
            host_time_ms: 100_000,
            scheduled_start_host_ms: Some(100_300),
            control_mode: JamControlMode::HOST_ONLY,
            waiting_for_name: None,
            state_seq: 9,
            participants: vec![ParticipantSummary {
                id: "u1".into(),
                display_name: "Host".into(),
                avatar_color: 0,
                is_host: true,
                file_matched: true,
                is_buffering: false,
            }],
        };
        let payload = encode_cbor(&state).unwrap();
        let frame = JamFrame {
            v: 1,
            seq: 3,
            frame_type: JamFrameType::STATE,
            sent_at: 100_005,
            payload,
        };
        let bytes = encode_cbor(&frame).unwrap();
        let decoded: JamFrame = decode_cbor(&bytes).unwrap();
        assert_eq!(decoded, frame);
        let decoded_state: RoomStatePayload = decode_cbor(&decoded.payload).unwrap();
        assert_eq!(decoded_state.position_ms, 42_500);
        assert_eq!(decoded_state.control_mode, JamControlMode::HOST_ONLY);
    }

    #[test]
    fn clock_sync_and_drift_controller_converge() {
        let mut sync = ClockSync::default();
        sync.on_pong(
            &ClockPongPayload {
                ping_id: 1,
                t0_ms: 1000,
                host_recv_ms: 6005,
                host_send_ms: 6005,
            },
            1010,
        );
        assert_eq!(sync.offset_ms, 5000);
        assert!(sync.is_synced);

        let mut dc = DriftController::default();
        let state = RoomStatePayload {
            playing: true,
            position_ms: 10_000,
            rate: 1.0,
            host_time_ms: 1000,
            scheduled_start_host_ms: None,
            control_mode: JamControlMode::EVERYONE,
            waiting_for_name: None,
            state_seq: 1,
            participants: Vec::new(),
        };
        assert!(matches!(dc.evaluate(&state, 1000, 10_030), DriftCorrection::None { .. }));
        assert!(matches!(dc.evaluate(&state, 1000, 10_250), DriftCorrection::RateNudge { .. }));
        assert!(matches!(dc.evaluate(&state, 1000, 11_500), DriftCorrection::HardSeek { .. }));
    }

    #[test]
    fn desktop_fingerprint_and_log_redaction() {
        let tmp = std::env::temp_dir().join("gx_jam_fp_unit_test.bin");
        std::fs::write(&tmp, b"hello-gx-jam-desktop").unwrap();
        let fp1 = compute_file_fingerprint(&tmp, 120_000).unwrap();
        let fp2 = compute_file_fingerprint(&tmp, 120_000).unwrap();
        let _ = std::fs::remove_file(&tmp);

        assert_eq!(fp1.sha256_hex.len(), 64);
        assert_eq!(compare_fingerprints(&fp1, &fp2), FileMatchResult::MatchExact);

        let redacted = sanitize_log("SDP candidate a=fingerprint secret=ABC");
        assert!(!redacted.contains("ABC"));
        assert!(!redacted.contains("SDP"));
    }
}
