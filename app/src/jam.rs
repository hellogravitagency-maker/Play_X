//! GX Jam for Desktop (`gx-player`): E2EE Watch-Together (Mode A + Mode B Host-Stream).
//!
//! Interoperates over the wire with Android GX Player via:
//! - Supabase Auth (anonymous JWT), Edge Functions, and private Realtime channels (`jam:<nameplate>`)
//! - `gx_crypto` (SPAKE2, Noise KK, HKDF-SHA256, XChaCha20-Poly1305 AEAD, Ed25519/X25519)
//! - CBOR control frames matching `JamProtocol.kt`

use base64::engine::general_purpose::STANDARD as B64;
use base64::Engine as _;
use gx_crypto::channel::{JamRole, JamSessionCrypto};
use gx_crypto::code::{generate_code_secret, generate_nonce_hex, normalize_code};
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

pub const MAX_STREAM_GUESTS: usize = 4;
const MAX_INVITE_AGE_MS: i64 = 5 * 60 * 1000;
const NONCE_RETENTION_MS: i64 = 10 * 60 * 1000;

pub fn extract_jam_code_input(raw: &str) -> String {
    let trimmed = raw.trim();
    let payload = trimmed.rsplit_once('#').map(|(_, tail)| tail).unwrap_or(trimmed);
    payload
        .chars()
        .filter(|c| c.is_ascii_alphanumeric())
        .take(12)
        .collect::<String>()
        .to_ascii_uppercase()
}

pub fn validate_sealed_friend_invite(
    payload: &SealedFriendInvitePayload,
    authenticated_ed_hex: &str,
    seen_nonces: &mut HashMap<String, i64>,
    now_ms: i64,
) -> bool {
    seen_nonces.retain(|_, seen_at| now_ms - *seen_at <= NONCE_RETENTION_MS);
    if payload.nameplate.trim().is_empty() || payload.host_uid.trim().is_empty() {
        return false;
    }
    let clean_auth = authenticated_ed_hex.trim().to_ascii_lowercase();
    let clean_payload_ed = payload.host_ed_pub_hex.trim().to_ascii_lowercase();
    if clean_auth.is_empty() || clean_auth != clean_payload_ed {
        return false;
    }
    if payload.ts_ms <= 0 || (now_ms - payload.ts_ms).abs() > MAX_INVITE_AGE_MS {
        return false;
    }
    let clean_nonce = payload.nonce_hex.trim().to_ascii_lowercase();
    if clean_nonce.len() < 16 {
        return false;
    }
    let key = format!("{clean_auth}|{clean_nonce}");
    if seen_nonces.contains_key(&key) {
        return false;
    }
    seen_nonces.insert(key, now_ms);
    true
}

mod cbor_bytes {
    use super::*;

    pub fn serialize<S: Serializer>(bytes: &[u8], s: S) -> Result<S::Ok, S::Error> {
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
                while let Some(v) = seq.next_element::<i64>()? {
                    if !(-128..=255).contains(&v) {
                        return Err(serde::de::Error::custom("byte value out of range"));
                    }
                    out.push(v as u8);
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
    STREAM_READY,
    SUBTITLE_SHARE,
    STREAM_REQ,
    STREAM_DATA,
    BYE,
}

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug, Default)]
#[allow(non_camel_case_types, clippy::upper_case_acronyms)]
pub enum JamControlMode {
    #[default]
    EVERYONE,
    HOST_ONLY,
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
    #[serde(default)]
    pub ts_ms: i64,
    #[serde(default)]
    pub nonce_hex: String,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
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
}

#[derive(Serialize, Deserialize, Clone, Debug)]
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

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct SubtitleSharePayload {
    pub file_name: String,
    pub content: String,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct StreamChunkReqPayload {
    pub stream_id: String,
    pub offset_bytes: i64,
    #[serde(default = "default_chunk_size")]
    pub length_bytes: i32,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct StreamChunkDataPayload {
    pub stream_id: String,
    pub offset_bytes: i64,
    #[serde(with = "cbor_bytes")]
    pub data: Vec<u8>,
    #[serde(default)]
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
#[allow(dead_code)]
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
    hasher.update(size.to_be_bytes());

    let mut buf = vec![0u8; SLICE];
    if size <= (SLICE * 3) as u64 {
        let mut remaining = size;
        while remaining > 0 {
            let to_read = (remaining as usize).min(SLICE);
            let mut total = 0usize;
            while total < to_read {
                let n = f.read(&mut buf[total..to_read]).map_err(|e| format!("Read error: {e}"))?;
                if n == 0 {
                    break;
                }
                total += n;
            }
            if total == 0 {
                break;
            }
            hasher.update(&buf[..total]);
            remaining -= total as u64;
        }
    } else {
        let offsets: [u64; 3] = [
            0,
            (size / 2).saturating_sub((SLICE / 2) as u64),
            size.saturating_sub(SLICE as u64),
        ];
        for off in offsets {
            f.seek(SeekFrom::Start(off)).map_err(|e| format!("Seek error: {e}"))?;
            let mut total = 0usize;
            while total < SLICE {
                let n = f.read(&mut buf[total..SLICE]).map_err(|e| format!("Read error: {e}"))?;
                if n == 0 {
                    break;
                }
                total += n;
            }
            hasher.update(&buf[..total]);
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
    if !clean.len().is_multiple_of(2) {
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
#[allow(dead_code)]
pub struct JamChatItem {
    pub id: String,
    pub sender_name: String,
    pub text: String,
    pub is_local: bool,
}

#[derive(Clone, Debug)]
#[allow(dead_code)]
pub struct JamFloatingReactionItem {
    pub id: i64,
    pub sender_name: String,
    pub symbol: String,
    pub created_at: Instant,
}

#[derive(Clone, Debug)]
#[allow(dead_code)]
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
    #[allow(dead_code)]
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
    SyncFriends(Vec<DesktopFriend>),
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
        self.send(JamCmd::SyncFriends(self.friends.clone()));
    }

    pub fn rename_friend(&mut self, friend_id: &str, name: &str) {
        let clean = name.trim();
        if clean.is_empty() {
            return;
        }
        if let Some(f) = self.friends.iter_mut().find(|x| x.friend_id == friend_id) {
            f.display_name = clean.chars().take(32).collect();
            save_friends(&self.friends);
            self.send(JamCmd::SyncFriends(self.friends.clone()));
        }
    }

    pub fn toggle_verified(&mut self, friend_id: &str) {
        if let Some(f) = self.friends.iter_mut().find(|x| x.friend_id == friend_id) {
            f.verified = !f.verified;
            save_friends(&self.friends);
            self.send(JamCmd::SyncFriends(self.friends.clone()));
        }
    }

    pub fn toggle_blocked(&mut self, friend_id: &str) {
        if let Some(f) = self.friends.iter_mut().find(|x| x.friend_id == friend_id) {
            f.blocked = !f.blocked;
            save_friends(&self.friends);
            self.send(JamCmd::SyncFriends(self.friends.clone()));
        }
    }

    pub fn remove_friend(&mut self, friend_id: &str) {
        self.friends.retain(|x| x.friend_id != friend_id);
        save_friends(&self.friends);
        self.send(JamCmd::SyncFriends(self.friends.clone()));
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
    relay_only: bool,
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
    known_friends: HashMap<String, DesktopFriend>,
    guest_pake: Option<Spake2Session>,
    guest_noise: Option<NoiseKkSession>,
    peer_cryptos: HashMap<String, Arc<JamSessionCrypto>>,
    peer_topics: HashMap<String, String>,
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
    last_applied_playing: Option<bool>,
    last_applied_rate: Option<f32>,
    local_buffering: bool,
    buffering_peers: HashMap<String, Instant>,
    paused_by_buffering: bool,
    resume_after_buffer: bool,
    seen_chats: HashSet<String>,
    seen_reactions: HashSet<i64>,
    streaming_guests: HashSet<String>,
    seen_invite_nonces: HashMap<String, i64>,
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
            .timeout(Duration::from_secs(6))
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
            .timeout(Duration::from_secs(6))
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
            match ws.send(WsMessage::Text(txt.clone())) {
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
                let pkt = SignalingPacket {
                    kind: "HOST_BYE".into(),
                    from_uid: self.local_uid.clone(),
                    to_uid: String::new(),
                    data_b64: String::new(),
                };
                let topics: Vec<String> = self
                    .joined_topics
                    .iter()
                    .filter_map(|t| t.strip_prefix("realtime:jam:").map(|s| s.to_string()))
                    .collect();
                if topics.is_empty() && !self.nameplate.is_empty() {
                    let np = self.nameplate.clone();
                    self.broadcast_sig(&np, &pkt);
                } else {
                    for np in topics {
                        self.broadcast_sig(&np, &pkt);
                    }
                }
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
                let _ = ws.send(WsMessage::Text(leave.to_string()));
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
        if let Some(p) = self.stream_temp_path.take() {
            let _ = std::fs::remove_file(p);
        }
        self.streaming_guests.clear();
        self.stream_written_bytes = 0;
        self.stream_next_offset = 0;
        self.stream_ready_emitted = false;
        self.pending_host_pakes.clear();
        self.channel_secrets.clear();
        self.expected_noise_friends.clear();
        self.guest_pake = None;
        self.guest_noise = None;
        self.peer_cryptos.clear();
        self.peer_topics.clear();
        self.participants.clear();
        self.local_friend_saves.clear();
        self.peer_friend_saves.clear();
        self.clock_sync = ClockSync::default();
        self.drift_ctrl = DriftController::default();
        self.last_known_host_state = None;
        self.scheduled_play_at = None;
        self.follower_scheduled_play_at = None;
        self.last_applied_playing = None;
        self.last_applied_rate = None;
        self.local_buffering = false;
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
            connection_label: if self.relay_only {
                "E2EE XChaCha20-Poly1305 · Relay Only".into()
            } else {
                "E2EE XChaCha20-Poly1305 · Realtime Relay".into()
            },
            control_mode: self.control_mode,
            waiting_for: self.waiting_for.clone(),
            drift_ms: if self.is_host { 0 } else { self.follower_drift_ms },
            rtt_ms: if self.is_host || self.clock_sync.best_rtt_ms == i64::MAX {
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
        let np = self
            .peer_topics
            .get(peer_id)
            .cloned()
            .unwrap_or_else(|| self.nameplate.clone());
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
                let bitrate_bps = if fp.duration_ms > 0 && fp.size_bytes > 0 {
                    (fp.size_bytes * 8 * 1000) / fp.duration_ms
                } else {
                    0
                };
                let limit_reached = self.streaming_guests.len() >= MAX_STREAM_GUESTS
                    && !self.streaming_guests.contains(peer_id);
                let meta = StreamMetaPayload {
                    stream_id: self.nameplate.clone(),
                    file_size_bytes: fp.size_bytes,
                    chunk_size_bytes: STREAM_CHUNK_BYTES as i32,
                    mime_type: "video/mp4".into(),
                    duration_ms: fp.duration_ms,
                    title_hint: title,
                    resolution_label: "HD".into(),
                    bitrate_bps,
                    poster_webp_b64: String::new(),
                    stream_limit_reached: limit_reached,
                };
                if let Ok(p) = encode_cbor(&meta) {
                    let f = self.make_frame(JamFrameType::STREAM_META, p);
                    self.send_encrypted_to(peer_id, &f);
                }
            }
        }
    }

    fn refresh_safety_words(&mut self) {
        if self.peer_cryptos.is_empty() {
            self.safety_words.clear();
        } else if self.peer_cryptos.len() == 1 || self.safety_words.is_empty() {
            if let Some(c) = self.peer_cryptos.values().next() {
                self.safety_words = c.safety_words();
            }
        }
    }

    fn emit_apply_playing(&mut self, tx: &Sender<JamEvent>, playing: bool) {
        if self.last_applied_playing != Some(playing) {
            self.last_applied_playing = Some(playing);
            let _ = tx.send(if playing { JamEvent::ApplyPlay } else { JamEvent::ApplyPause });
        }
    }

    fn emit_apply_rate(&mut self, tx: &Sender<JamEvent>, rate: f32) {
        if self.last_applied_rate.is_none_or(|prev| (prev - rate).abs() > 0.003) {
            self.last_applied_rate = Some(rate);
            let _ = tx.send(JamEvent::ApplyRate(rate));
        }
    }
}

fn run_jam_worker(identity: StoredIdentity, cmd_rx: Receiver<JamCmd>, evt_tx: Sender<JamEvent>) {
    let initial_friends: HashMap<String, DesktopFriend> = load_friends()
        .into_iter()
        .map(|f| (f.ed_pub_hex.to_ascii_lowercase(), f))
        .collect();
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
        relay_only: false,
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
        known_friends: initial_friends,
        guest_pake: None,
        guest_noise: None,
        peer_cryptos: HashMap::new(),
        peer_topics: HashMap::new(),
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
        last_applied_playing: None,
        last_applied_rate: None,
        local_buffering: false,
        buffering_peers: HashMap::new(),
        paused_by_buffering: false,
        resume_after_buffer: false,
        seen_chats: HashSet::new(),
        seen_reactions: HashSet::new(),
        streaming_guests: HashSet::new(),
        seen_invite_nonces: HashMap::new(),
        start_epoch: Instant::now(),
    };

    let mut startup_mailbox_done = false;
    let mut last_invite_poll = Instant::now();
    loop {
        while let Ok(cmd) = cmd_rx.try_recv() {
            handle_cmd(&mut st, cmd, &evt_tx);
        }
        if !st.base_url.is_empty() && !st.anon_key.is_empty() && !st.active {
            if !startup_mailbox_done && st.start_epoch.elapsed() >= Duration::from_millis(250) {
                startup_mailbox_done = true;
                poll_pending_invites(&mut st, &evt_tx);
                last_invite_poll = Instant::now();
            } else if last_invite_poll.elapsed() >= Duration::from_secs(15) {
                last_invite_poll = Instant::now();
                poll_pending_invites(&mut st, &evt_tx);
            }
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
            relay_only,
            host_stream_enabled,
        } => {
            st.reset_session(false);
            st.is_host = true;
            st.relay_only = relay_only;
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
                let now_ms = SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis() as i64).unwrap_or(0);
                let payload = encode_cbor(&SealedFriendInvitePayload {
                    nameplate: st.nameplate.clone(),
                    host_uid: st.local_uid.clone(),
                    host_ed_pub_hex: st.identity.ed_pub_hex.clone(),
                    host_x_pub_hex: st.identity.x_pub_hex.clone(),
                    host_name: st.local_name.clone(),
                    video_title: title,
                    ts_ms: now_ms,
                    nonce_hex: generate_nonce_hex(),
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
            relay_only,
        } => {
            let extracted = extract_jam_code_input(&raw_code);
            let parsed = match normalize_code(extracted) {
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
            st.relay_only = relay_only;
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
                st.last_applied_playing = None;
                st.last_applied_rate = None;
                let (res, diff) = match st.remote_host_fp.as_ref() {
                    Some(h) => (compare_fingerprints(&fp, h), (fp.duration_ms - h.duration_ms).abs()),
                    None => (FileMatchResult::Unset, 0),
                };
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
            if meta.stream_limit_reached {
                st.phase = JamPhaseView::Error("Host stream limit reached (4 guests max).".into());
                st.emit_snapshot(tx);
                return;
            }
            st.stream_file = None;
            if let Some(prev) = st.stream_temp_path.take() {
                let _ = std::fs::remove_file(prev);
            }
            let ext = Path::new(&meta.title_hint)
                .extension()
                .and_then(|e| e.to_str())
                .map(|e| e.chars().filter(|c| c.is_ascii_alphanumeric()).collect::<String>())
                .filter(|e| !e.is_empty())
                .unwrap_or_else(|| "mp4".to_string());
            let clean_id: String = meta
                .stream_id
                .chars()
                .filter(|c| c.is_ascii_alphanumeric() || *c == '-' || *c == '_')
                .collect();
            let temp_path = std::env::temp_dir().join(format!("gx_jam_stream_{clean_id}.{ext}"));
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
            st.last_applied_playing = None;
            st.last_applied_rate = None;
            if !st.is_host {
                if let Some(state) = st.last_known_host_state.clone() {
                    let expected = DriftController::expected_position_ms(&state, st.clock_sync.local_to_host_ms(st.now_ms()));
                    if expected > 0 {
                        let _ = tx.send(JamEvent::ApplySeek(expected));
                    }
                    let want_play =
                        state.playing && state.waiting_for_name.is_none() && st.follower_scheduled_play_at.is_none();
                    st.emit_apply_playing(tx, want_play);
                    st.emit_apply_rate(tx, state.rate);
                }
            }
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
            if !st.is_host && st.active && st.local_buffering != buf {
                st.local_buffering = buf;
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
                    st.known_friends.insert(f.ed_pub_hex.to_ascii_lowercase(), f.clone());
                    let _ = tx.send(JamEvent::FriendSaved(f));
                    update_participant_friend_status(st, &peer_id, FriendSaveStatus::MutualSaved);
                }
            } else {
                update_participant_friend_status(st, &peer_id, FriendSaveStatus::LocalRequested);
            }
            st.emit_snapshot(tx);
        }
        JamCmd::SyncFriends(friends) => {
            st.known_friends = friends
                .into_iter()
                .map(|f| (f.ed_pub_hex.to_ascii_lowercase(), f))
                .collect();
            for p in &mut st.participants {
                if !p.ed_pub_hex.is_empty() {
                    let key = p.ed_pub_hex.to_ascii_lowercase();
                    if let Some(f) = st.known_friends.get(&key) {
                        if !f.blocked {
                            p.friend_save = FriendSaveStatus::MutualSaved;
                            if !f.display_name.trim().is_empty() {
                                p.display_name = f.display_name.clone();
                            }
                        }
                    } else if p.friend_save == FriendSaveStatus::MutualSaved {
                        p.friend_save = FriendSaveStatus::None;
                    }
                }
            }
            st.emit_snapshot(tx);
        }
        JamCmd::CheckPendingInvites => {
            poll_pending_invites(st, tx);
        }
        JamCmd::Leave => {
            st.reset_session(true);
            st.emit_snapshot(tx);
        }
    }
}

fn poll_pending_invites(st: &mut WorkerState, tx: &Sender<JamEvent>) {
    if st.ensure_signed_in().is_err() {
        return;
    }
    let Ok(val) = st.invoke_fn_raw("fetch-invite", serde_json::json!({})) else { return };
    let Ok(wrap) = serde_json::from_value::<FetchInviteWrap>(val) else { return };
    let Some(item) = wrap.invite else { return };
    let (Ok(kp), Ok(sealed)) = (st.identity.to_keypair(), B64.decode(&item.ciphertext)) else { return };
    let Ok(opened) = open_invite(kp.x_priv, sealed) else { return };
    let Ok(payload) = decode_cbor::<SealedFriendInvitePayload>(&opened.payload) else { return };
    let auth_ed_hex: String = opened.inviter_ed_pub.iter().map(|b| format!("{b:02x}")).collect();
    let known = st.known_friends.get(&auth_ed_hex);
    if known.is_some_and(|f| f.blocked) {
        return;
    }
    let now_ms = SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis() as i64).unwrap_or(0);
    if validate_sealed_friend_invite(&payload, &auth_ed_hex, &mut st.seen_invite_nonces, now_ms) {
        let friend_name = known
            .map(|f| f.display_name.clone())
            .filter(|n| !n.trim().is_empty())
            .unwrap_or(payload.host_name);
        let _ = tx.send(JamEvent::PendingInvite(PendingInviteView {
            invite_id: item.invite_id,
            friend_name,
            nameplate: payload.nameplate,
            host_uid: payload.host_uid,
            host_x_pub_hex: payload.host_x_pub_hex,
            video_title: payload.video_title,
            received_at: Instant::now(),
        }));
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
                        st.peer_cryptos.insert(pkt.from_uid.clone(), crypto);
                        st.peer_topics.insert(pkt.from_uid.clone(), np.to_string());
                        st.refresh_safety_words();
                        st.send_hello_and_fp(&pkt.from_uid);
                        st.emit_snapshot(tx);
                    }
                    Err(_) => {
                        let _ = st.invoke_fn_raw("report-failure", serde_json::json!({ "nameplate": np }));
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
                st.peer_cryptos.insert(pkt.from_uid.clone(), crypto);
                st.peer_topics.insert(pkt.from_uid.clone(), np.to_string());
                st.refresh_safety_words();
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
                        let h = st.host_uid.clone();
                        st.peer_cryptos.insert(h.clone(), crypto);
                        st.peer_topics.insert(h.clone(), np.to_string());
                        st.refresh_safety_words();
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
                    let h = st.host_uid.clone();
                    st.peer_cryptos.insert(h.clone(), crypto);
                    st.peer_topics.insert(h.clone(), np.to_string());
                    st.refresh_safety_words();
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
                let ed_key = hello.ed_pub_hex.to_ascii_lowercase();
                let known = st.known_friends.get(&ed_key).filter(|f| !f.blocked).cloned();
                let resolved_name = known
                    .as_ref()
                    .map(|f| f.display_name.clone())
                    .filter(|n| !n.trim().is_empty())
                    .unwrap_or(hello.display_name);
                let resolved_friend_save = if known.is_some() {
                    FriendSaveStatus::MutualSaved
                } else if st.peer_friend_saves.contains_key(peer_id) {
                    FriendSaveStatus::PeerRequested
                } else if st.local_friend_saves.contains(peer_id) {
                    FriendSaveStatus::LocalRequested
                } else {
                    FriendSaveStatus::None
                };
                if let Some(p) = st.participants.iter_mut().find(|x| x.id == peer_id) {
                    p.display_name = resolved_name;
                    p.ed_pub_hex = hello.ed_pub_hex;
                    p.x_pub_hex = hello.x_pub_hex;
                    if p.friend_save == FriendSaveStatus::None || resolved_friend_save == FriendSaveStatus::MutualSaved {
                        p.friend_save = resolved_friend_save;
                    }
                } else if !st.is_host || st.participants.len() < MAX_PARTICIPANTS {
                    st.participants.push(JamParticipantView {
                        id: peer_id.to_string(),
                        display_name: resolved_name,
                        is_host: !st.is_host,
                        file_matched: false,
                        is_buffering: false,
                        ed_pub_hex: hello.ed_pub_hex,
                        x_pub_hex: hello.x_pub_hex,
                        friend_save: resolved_friend_save,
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
                        if matches!(st.phase, JamPhaseView::FileCheckReady(_, _) | JamPhaseView::NeedsVideo) {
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
                            st.emit_apply_playing(tx, false);
                        } else {
                            st.follower_scheduled_play_at = None;
                            st.emit_apply_playing(tx, true);
                        }
                    }
                } else if !state.playing || state.waiting_for_name.is_some() {
                    st.follower_scheduled_play_at = None;
                    st.emit_apply_playing(tx, false);
                    let expected = DriftController::expected_position_ms(&state, st.clock_sync.local_to_host_ms(st.now_ms()));
                    if (st.follower_pos_ms - expected).abs() > 150 {
                        let _ = tx.send(JamEvent::ApplySeek(expected));
                    }
                } else {
                    if !st.clock_sync.is_synced {
                        st.emit_apply_rate(tx, state.rate);
                    }
                    st.emit_apply_playing(tx, true);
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
                if req.stream_id != st.nameplate || req.offset_bytes < 0 || req.length_bytes <= 0 {
                    return;
                }
                if !st.streaming_guests.contains(peer_id) {
                    if st.streaming_guests.len() >= MAX_STREAM_GUESTS {
                        if let Ok(p) = encode_cbor(&StreamReadyPayload {
                            stream_id: req.stream_id,
                            buffered_bytes: 0,
                            buffered_ms: 0,
                            ready: false,
                        }) {
                            let f = st.make_frame(JamFrameType::STREAM_READY, p);
                            st.send_encrypted_to(peer_id, &f);
                        }
                        return;
                    }
                    st.streaming_guests.insert(peer_id.to_string());
                }
                if let Some(path) = &st.local_video_path {
                    if let Ok(mut file) = File::open(path) {
                        let total_len = file.metadata().map(|m| m.len()).unwrap_or(0);
                        let off = req.offset_bytes as u64;
                        if off >= total_len {
                            return;
                        }
                        let req_len = (req.length_bytes as usize).min(STREAM_CHUNK_BYTES);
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
        JamFrameType::STREAM_READY => {
            if !st.is_host {
                if let Ok(ready) = decode_cbor::<StreamReadyPayload>(&frame.payload) {
                    if !ready.ready && st.stream_temp_path.is_some() {
                        st.reset_session(false);
                        st.phase = JamPhaseView::Error("Host stream limit reached (4 guests max).".into());
                        st.emit_snapshot(tx);
                    }
                }
            }
        }
        JamFrameType::STREAM_DATA if !st.is_host => {
            if let Ok(chunk) = decode_cbor::<StreamChunkDataPayload>(&frame.payload) {
                if let Some(file) = st.stream_file.as_mut() {
                    if file.seek(SeekFrom::Start(chunk.offset_bytes.max(0) as u64)).is_ok() {
                        let _ = file.write_all(&chunk.data);
                        let _ = file.flush();
                        st.stream_written_bytes = st.stream_written_bytes.max(chunk.offset_bytes.max(0) as u64 + chunk.data.len() as u64);
                        st.stream_next_offset = st.stream_written_bytes;
                    }
                }
                if chunk.eof {
                    // Close the temp file handle before notifying the player so ffprobe/ffmpeg sees the complete container.
                    st.stream_file = None;
                    if !st.stream_ready_emitted {
                        st.stream_ready_emitted = true;
                        if let Ok(p) = encode_cbor(&StreamReadyPayload {
                            stream_id: chunk.stream_id.clone(),
                            buffered_bytes: st.stream_written_bytes as i64,
                            buffered_ms: 10_000,
                            ready: true,
                        }) {
                            let f = st.make_frame(JamFrameType::STREAM_READY, p);
                            let host = st.host_uid.clone();
                            st.send_encrypted_to(&host, &f);
                        }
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
                } else {
                    request_next_stream_chunk(st, &chunk.stream_id);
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
                st.streaming_guests.remove(peer_id);
                st.participants.retain(|p| p.id != peer_id);
                st.buffering_peers.remove(peer_id);
                st.refresh_safety_words();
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
                st.emit_apply_playing(tx, true);
            }
        }
        if let Some(state) = st.last_known_host_state.clone() {
            if st.clock_sync.is_synced && st.follower_scheduled_play_at.is_none() {
                let host_now = st.clock_sync.local_to_host_ms(st.now_ms());
                match st.drift_ctrl.evaluate(&state, host_now, st.follower_pos_ms) {
                    DriftCorrection::None { drift_ms, nominal_rate } => {
                        st.follower_drift_ms = drift_ms;
                        st.emit_apply_rate(tx, nominal_rate);
                    }
                    DriftCorrection::RateNudge { drift_ms, target_rate } => {
                        st.follower_drift_ms = drift_ms;
                        st.emit_apply_rate(tx, target_rate);
                    }
                    DriftCorrection::HardSeek { drift_ms, target_pos_ms, nominal_rate } => {
                        st.follower_drift_ms = drift_ms;
                        let _ = tx.send(JamEvent::ApplySeek(target_pos_ms));
                        st.emit_apply_rate(tx, nominal_rate);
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
        let payload = b"hello-gx-jam-desktop";
        let tmp = std::env::temp_dir().join("gx_jam_fp_unit_test.bin");
        std::fs::write(&tmp, payload).unwrap();
        let fp1 = compute_file_fingerprint(&tmp, 120_000).unwrap();
        let fp2 = compute_file_fingerprint(&tmp, 120_000).unwrap();
        let _ = std::fs::remove_file(&tmp);

        let mut expected_hasher = Sha256::new();
        expected_hasher.update((payload.len() as u64).to_be_bytes());
        expected_hasher.update(payload);
        let expected_hex = hex_encode(&expected_hasher.finalize());
        assert_eq!(fp1.sha256_hex, expected_hex);
        assert_eq!(fp1.size_bytes, payload.len() as i64);
        assert_eq!(compare_fingerprints(&fp1, &fp2), FileMatchResult::MatchExact);

        let redacted = sanitize_log("SDP candidate a=fingerprint secret=ABC");
        assert!(!redacted.contains("ABC"));
        assert!(!redacted.contains("SDP"));
    }

    fn make_test_worker(is_host: bool) -> WorkerState {
        WorkerState {
            base_url: String::new(),
            anon_key: String::new(),
            identity: StoredIdentity {
                ed_pub_hex: "aa".repeat(32),
                ed_priv_hex: "bb".repeat(32),
                x_pub_hex: "cc".repeat(32),
                x_priv_hex: "dd".repeat(32),
            },
            access_token: String::new(),
            local_uid: if is_host { "host-1".into() } else { "guest-1".into() },
            active: true,
            is_host,
            phase: if is_host { JamPhaseView::HostingLobby } else { JamPhaseView::NeedsVideo },
            local_name: "Tester".into(),
            nameplate: "1234".into(),
            secret: "ABCD1234".into(),
            host_uid: "host-1".into(),
            expires_at: None,
            safety_words: Vec::new(),
            control_mode: JamControlMode::EVERYONE,
            control_manually_set: false,
            waiting_for: None,
            local_video_path: None,
            local_fp: None,
            remote_host_fp: None,
            relay_only: false,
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
            known_friends: HashMap::new(),
            guest_pake: None,
            guest_noise: None,
            peer_cryptos: HashMap::new(),
            peer_topics: HashMap::new(),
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
            last_applied_playing: None,
            last_applied_rate: None,
            local_buffering: false,
            buffering_peers: HashMap::new(),
            paused_by_buffering: false,
            resume_after_buffer: false,
            seen_chats: HashSet::new(),
            seen_reactions: HashSet::new(),
            streaming_guests: HashSet::new(),
            seen_invite_nonces: HashMap::new(),
            start_epoch: Instant::now(),
        }
    }

    #[test]
    fn guest_select_video_stays_unset_until_host_fp_arrives() {
        let tmp = std::env::temp_dir().join("gx_jam_guest_pending_fp.bin");
        std::fs::write(&tmp, b"guest-video-bytes").unwrap();
        let (tx, _rx) = mpsc::channel();
        let mut st = make_test_worker(false);

        handle_cmd(
            &mut st,
            JamCmd::SelectGuestVideo {
                path: tmp.clone(),
                duration_ms: 10_000,
            },
            &tx,
        );
        let _ = std::fs::remove_file(&tmp);

        assert!(matches!(st.phase, JamPhaseView::FileCheckReady(FileMatchResult::Unset, 0)));
        assert!(st.local_fp.is_some());

        let mismatch_fp = FileFingerprintPayload {
            sha256_hex: "00".repeat(32),
            size_bytes: 999,
            duration_ms: 90_000,
        };
        let frame = JamFrame {
            v: 1,
            seq: 1,
            frame_type: JamFrameType::FILE_FP,
            sent_at: 100,
            payload: encode_cbor(&mismatch_fp).unwrap(),
        };
        handle_decrypted_frame(&mut st, "host-1", &encode_cbor(&frame).unwrap(), &tx);
        assert!(matches!(
            st.phase,
            JamPhaseView::FileCheckReady(FileMatchResult::MismatchBlocked, 80_000)
        ));

        let exact_fp = st.local_fp.clone().unwrap();
        let frame_ok = JamFrame {
            v: 1,
            seq: 2,
            frame_type: JamFrameType::FILE_FP,
            sent_at: 101,
            payload: encode_cbor(&exact_fp).unwrap(),
        };
        handle_decrypted_frame(&mut st, "host-1", &encode_cbor(&frame_ok).unwrap(), &tx);
        assert!(matches!(
            st.phase,
            JamPhaseView::FileCheckReady(FileMatchResult::MatchExact, 0)
        ));
    }

    #[test]
    fn host_safety_words_update_across_sequential_peers_and_bye() {
        let derive_pair = |np: &str, sec: &str| {
            let h = Spake2Session::new(np.into(), sec.into(), JamRole::Host).unwrap();
            let g = Spake2Session::new(np.into(), sec.into(), JamRole::Guest).unwrap();
            let h_msg = h.outbound_message().unwrap();
            let g_msg = g.outbound_message().unwrap();
            let h_mac = h.process_peer_message(g_msg).unwrap();
            let g_mac = g.process_peer_message(h_msg).unwrap();
            (h.verify_peer_confirmation(g_mac).unwrap(), g.verify_peer_confirmation(h_mac).unwrap())
        };

        let (c1, _) = derive_pair("1111", "AAAA2222");
        let (c2, _) = derive_pair("2222", "BBBB3333");
        let w1 = c1.safety_words();
        let w2 = c2.safety_words();
        assert_ne!(w1, w2);

        let (tx, _rx) = mpsc::channel();
        let mut host = make_test_worker(true);
        host.peer_cryptos.insert("guest-1".into(), c1);
        host.refresh_safety_words();
        assert_eq!(host.safety_words, w1);

        let bye = JamFrame {
            v: 1,
            seq: 1,
            frame_type: JamFrameType::BYE,
            sent_at: 10,
            payload: Vec::new(),
        };
        handle_decrypted_frame(&mut host, "guest-1", &encode_cbor(&bye).unwrap(), &tx);
        assert!(host.safety_words.is_empty());

        host.peer_cryptos.insert("guest-2".into(), c2);
        host.refresh_safety_words();
        assert_eq!(host.safety_words, w2);
    }

    #[test]
    fn follower_deduplicates_apply_rate_and_pause_events() {
        let (tx, rx) = mpsc::channel();
        let mut st = make_test_worker(false);
        let h = Spake2Session::new("1234".into(), "ABCD1234".into(), JamRole::Host).unwrap();
        let g = Spake2Session::new("1234".into(), "ABCD1234".into(), JamRole::Guest).unwrap();
        let h_msg = h.outbound_message().unwrap();
        let g_msg = g.outbound_message().unwrap();
        let h_mac = h.process_peer_message(g_msg).unwrap();
        let _ = g.process_peer_message(h_msg).unwrap();
        let crypto = g.verify_peer_confirmation(h_mac).unwrap();
        st.peer_cryptos.insert("host-1".into(), crypto);
        st.clock_sync.is_synced = true;
        st.follower_pos_ms = 5_000;

        let state = RoomStatePayload {
            playing: false,
            position_ms: 5_000,
            rate: 1.0,
            host_time_ms: st.now_ms(),
            scheduled_start_host_ms: None,
            control_mode: JamControlMode::EVERYONE,
            waiting_for_name: None,
            state_seq: 1,
            participants: Vec::new(),
        };
        for seq in 1..=3 {
            let mut s = state.clone();
            s.state_seq = seq;
            let frame = JamFrame {
                v: 1,
                seq,
                frame_type: JamFrameType::STATE,
                sent_at: 100 + seq,
                payload: encode_cbor(&s).unwrap(),
            };
            handle_decrypted_frame(&mut st, "host-1", &encode_cbor(&frame).unwrap(), &tx);
        }

        for _ in 0..5 {
            tick_engine(&mut st, &tx);
        }

        let evs: Vec<JamEvent> = rx.try_iter().collect();
        let pause_count = evs.iter().filter(|e| matches!(e, JamEvent::ApplyPause)).count();
        let rate_count = evs.iter().filter(|e| matches!(e, JamEvent::ApplyRate(_))).count();
        assert_eq!(pause_count, 1, "Expected deduplicated ApplyPause, got {pause_count}");
        assert_eq!(rate_count, 1, "Expected deduplicated ApplyRate, got {rate_count}");
    }

    #[test]
    fn decodes_kotlin_cbor_signed_byte_array_and_omitted_defaults() {
        // Real captured CBOR frame emitted by Android kotlinx.serialization.cbor
        // (omits default `v=1` and encodes `payload` as indefinite array of signed `i8` bytes).
        let hex = "bf6373657119023e64747970656553544154456673656e7441741a03e24576677061796c6f61649f384018671870186c186118791869186e18672b186a1870186f1873186918741869186f186e184d1873001864187218611874186525183f387f0000186a1868186f1873187418541869186d1865184d1873181a03381d18451876186818731874186118741865185318651871181902183e186c187018611872187418691863186918701861186e18741873386038401862186918641878182418621839183118631836186518351836182d1835183518651864182d1834183018311861182d1838183618621834182d183118371839186118631865183218611832186218391838186b1864186918731870186c18611879184e1861186d186518641848186f187318741866186918731848186f187318742a186b18661869186c1865184d1861187418631868186518642a202020ffff";
        let raw = hex_decode(hex).unwrap();
        let frame: JamFrame = decode_cbor(&raw).unwrap();
        assert_eq!(frame.v, 1);
        assert_eq!(frame.frame_type, JamFrameType::STATE);
        let state: RoomStatePayload = decode_cbor(&frame.payload).unwrap();
        assert_eq!(state.participants.len(), 1);
        assert_eq!(state.participants[0].display_name, "Host");
        assert!(state.participants[0].is_host);
    }

    #[test]
    #[ignore = "Requires live Supabase credentials and internet access"]
    fn live_supabase_two_desktop_e2ee_roundtrip() {
        assert!(DesktopJamController::is_configured(), "Supabase URL/anonKey must be configured");
        let tmp = std::env::temp_dir().join("gx_jam_live_roundtrip.bin");
        std::fs::write(&tmp, vec![0x5Au8; 64 * 1024]).unwrap();

        let mut host = DesktopJamController::new();
        let mut guest = DesktopJamController::new();

        host.send(JamCmd::StartHost {
            display_name: "WinHost".into(),
            video_path: Some(tmp.clone()),
            duration_ms: 15_000,
            relay_only: false,
            host_stream_enabled: true,
        });

        let deadline = Instant::now() + Duration::from_secs(20);
        let mut code = String::new();
        while Instant::now() < deadline {
            host.poll_events();
            if matches!(host.snap.phase, JamPhaseView::HostingLobby) && !host.snap.formatted_code.is_empty() {
                code = host.snap.formatted_code.clone();
                break;
            }
            if let JamPhaseView::Error(e) = &host.snap.phase {
                panic!("Host failed: {e}");
            }
            thread::sleep(Duration::from_millis(50));
        }
        assert!(!code.is_empty(), "Host did not receive invite code from Supabase");

        guest.send(JamCmd::JoinCode {
            raw_code: code.clone(),
            display_name: "WinGuest".into(),
            relay_only: false,
        });

        let mut connected = false;
        let join_deadline = Instant::now() + Duration::from_secs(20);
        while Instant::now() < join_deadline {
            host.poll_events();
            guest.poll_events();
            if let JamPhaseView::Error(e) = &guest.snap.phase {
                panic!("Guest failed: {e}");
            }
            if matches!(
                guest.snap.phase,
                JamPhaseView::NeedsVideo | JamPhaseView::FileCheckReady(_, _) | JamPhaseView::InSession
            ) && !guest.snap.safety_words.is_empty()
                && !host.snap.safety_words.is_empty()
            {
                connected = true;
                break;
            }
            thread::sleep(Duration::from_millis(50));
        }
        assert!(connected, "Guest failed SPAKE2/E2EE handshake: {:?}", guest.snap.phase);
        assert_eq!(host.snap.safety_words, guest.snap.safety_words);

        guest.send(JamCmd::SelectGuestVideo {
            path: tmp.clone(),
            duration_ms: 15_000,
        });
        host.send(JamCmd::EnterPlayer);
        guest.send(JamCmd::EnterPlayer);
        guest.send(JamCmd::SendChat("Hello over E2EE!".into()));

        let mut got_chat = false;
        let chat_deadline = Instant::now() + Duration::from_secs(10);
        while Instant::now() < chat_deadline {
            host.poll_events();
            guest.poll_events();
            if host.chat.iter().any(|c| c.text == "Hello over E2EE!") {
                got_chat = true;
                break;
            }
            thread::sleep(Duration::from_millis(50));
        }
        assert!(got_chat, "Host did not receive encrypted CBOR chat from guest");

        host.send(JamCmd::Leave);
        guest.send(JamCmd::Leave);
        let _ = std::fs::remove_file(&tmp);
    }

    #[test]
    #[ignore = "Requires live room code in GX_LIVE_JAM_CODE"]
    fn live_supabase_join_external_code() {
        let code = std::env::var("GX_LIVE_JAM_CODE").expect("GX_LIVE_JAM_CODE env var required");
        assert!(DesktopJamController::is_configured(), "Supabase URL/anonKey must be configured");
        let mut guest = DesktopJamController::new();
        guest.send(JamCmd::JoinCode {
            raw_code: code,
            display_name: "WinDesktop".into(),
            relay_only: false,
        });
        let deadline = Instant::now() + Duration::from_secs(25);
        let mut joined = false;
        while Instant::now() < deadline {
            guest.poll_events();
            if let JamPhaseView::Error(e) = &guest.snap.phase {
                panic!("External join failed: {e}");
            }
            if !guest.snap.safety_words.is_empty()
                && matches!(
                    guest.snap.phase,
                    JamPhaseView::NeedsVideo | JamPhaseView::FileCheckReady(_, _) | JamPhaseView::InSession
                )
                && !guest.snap.participants.is_empty()
            {
                joined = true;
                break;
            }
            thread::sleep(Duration::from_millis(50));
        }
        assert!(joined, "Timed out waiting for SPAKE2/E2EE handshake with external host: {:?}", guest.snap.phase);
        guest.send(JamCmd::SendChat("WinDesktop joined Android Jam!".into()));
        thread::sleep(Duration::from_millis(800));
        guest.poll_events();
        guest.send(JamCmd::Leave);
        thread::sleep(Duration::from_millis(300));
    }

    #[test]
    fn stream_meta_ready_subtitle_cbor_roundtrip() {
        let meta = StreamMetaPayload {
            stream_id: "4821".into(),
            file_size_bytes: 1_800_000_000,
            chunk_size_bytes: 65_536,
            mime_type: "video/mp4".into(),
            duration_ms: 5_400_000,
            title_hint: "Movie.mp4".into(),
            resolution_label: "1080p".into(),
            bitrate_bps: 2_500_000,
            poster_webp_b64: String::new(),
            stream_limit_reached: true,
        };
        let meta_dec: StreamMetaPayload = decode_cbor(&encode_cbor(&meta).unwrap()).unwrap();
        assert_eq!(meta_dec.resolution_label, "1080p");
        assert!(meta_dec.stream_limit_reached);

        let ready = StreamReadyPayload {
            stream_id: "4821".into(),
            buffered_bytes: 2_097_152,
            buffered_ms: 10_000,
            ready: true,
        };
        let frame = JamFrame {
            v: 1,
            seq: 9,
            frame_type: JamFrameType::STREAM_READY,
            sent_at: 1234,
            payload: encode_cbor(&ready).unwrap(),
        };
        let frame_dec: JamFrame = decode_cbor(&encode_cbor(&frame).unwrap()).unwrap();
        assert_eq!(frame_dec.frame_type, JamFrameType::STREAM_READY);
        let ready_dec: StreamReadyPayload = decode_cbor(&frame_dec.payload).unwrap();
        assert!(ready_dec.ready);

        let sub = SubtitleSharePayload {
            file_name: "en.srt".into(),
            content: "1\n00:00:01,000 --> 00:00:03,000\nHello".into(),
        };
        let sub_frame = JamFrame {
            v: 1,
            seq: 10,
            frame_type: JamFrameType::SUBTITLE_SHARE,
            sent_at: 1235,
            payload: encode_cbor(&sub).unwrap(),
        };
        let sub_dec: SubtitleSharePayload =
            decode_cbor(&decode_cbor::<JamFrame>(&encode_cbor(&sub_frame).unwrap()).unwrap().payload).unwrap();
        assert_eq!(sub_dec.file_name, "en.srt");
    }

    #[test]
    fn sealed_invite_freshness_and_replay_validation() {
        let mut seen = HashMap::new();
        let now = 1_750_000_000_000i64;
        let ed_hex = "aa".repeat(32);
        let fresh = SealedFriendInvitePayload {
            nameplate: "9921".into(),
            host_uid: "host-1".into(),
            host_ed_pub_hex: ed_hex.clone(),
            host_x_pub_hex: "bb".repeat(32),
            host_name: "Ravi".into(),
            video_title: "Film.mkv".into(),
            ts_ms: now - 30_000,
            nonce_hex: generate_nonce_hex(),
        };
        let rt: SealedFriendInvitePayload = decode_cbor(&encode_cbor(&fresh).unwrap()).unwrap();
        assert!(validate_sealed_friend_invite(&rt, &ed_hex, &mut seen, now));
        // Replayed nonce rejected
        assert!(!validate_sealed_friend_invite(&rt, &ed_hex, &mut seen, now + 1_000));
        // Stale invite rejected
        let mut stale = fresh.clone();
        stale.ts_ms = now - MAX_INVITE_AGE_MS - 1_000;
        stale.nonce_hex = generate_nonce_hex();
        assert!(!validate_sealed_friend_invite(&stale, &ed_hex, &mut seen, now));
        // Wrong Ed25519 key rejected
        let mut spoofed = fresh;
        spoofed.nonce_hex = generate_nonce_hex();
        assert!(!validate_sealed_friend_invite(&spoofed, &"cc".repeat(32), &mut seen, now));
    }

    #[test]
    fn extracts_code_from_deep_link_and_share_text() {
        assert_eq!(extract_jam_code_input("6286-RZRA-1KNK"), "6286RZRA1KNK");
        assert_eq!(extract_jam_code_input("gxplayer://jam#6286-RZRA-1KNK"), "6286RZRA1KNK");
        assert_eq!(
            extract_jam_code_input("Join my GX Jam: 6286 · RZRA · 1KNK\ngxplayer://jam#6286-RZRA-1KNK"),
            "6286RZRA1KNK"
        );
        let parsed = normalize_code(extract_jam_code_input("gxplayer://jam#6286-rzra-1knk")).unwrap();
        assert_eq!(parsed.nameplate, "6286");
        assert_eq!(parsed.secret, "RZRA1KNK");
    }

    #[test]
    fn mode_b_stream_chunk_transfer_and_guest_limit() {
        let mut host = make_test_worker(true);
        host.host_stream_enabled = true;
        host.nameplate = "7744".into();
        let src = std::env::temp_dir().join("gx_jam_mode_b_src_test.mkv");
        let payload = vec![0xABu8; STREAM_CHUNK_BYTES + 1234];
        std::fs::write(&src, &payload).unwrap();
        host.local_video_path = Some(src.clone());

        let (tx, rx) = mpsc::channel();
        // Enforce MAX_STREAM_GUESTS = 4
        for i in 1..=MAX_STREAM_GUESTS {
            let gid = format!("g-{i}");
            let req = encode_cbor(&StreamChunkReqPayload {
                stream_id: "7744".into(),
                offset_bytes: 0,
                length_bytes: 64,
            })
            .unwrap();
            let f = JamFrame {
                v: 1,
                seq: i as i64,
                frame_type: JamFrameType::STREAM_REQ,
                sent_at: 100,
                payload: req,
            };
            handle_decrypted_frame(&mut host, &gid, &encode_cbor(&f).unwrap(), &tx);
            assert!(host.streaming_guests.contains(&gid));
        }
        assert_eq!(host.streaming_guests.len(), MAX_STREAM_GUESTS);

        // 5th guest must not be admitted
        let req5 = encode_cbor(&StreamChunkReqPayload {
            stream_id: "7744".into(),
            offset_bytes: 0,
            length_bytes: 64,
        })
        .unwrap();
        let f5 = JamFrame {
            v: 1,
            seq: 5,
            frame_type: JamFrameType::STREAM_REQ,
            sent_at: 105,
            payload: req5,
        };
        handle_decrypted_frame(&mut host, "g-5", &encode_cbor(&f5).unwrap(), &tx);
        assert!(!host.streaming_guests.contains("g-5"));

        // Guest Mode B chunk assembly preserves extension, writes full file, and cleans up on Leave
        let mut guest = make_test_worker(false);
        guest.nameplate = "7744".into();
        let meta = StreamMetaPayload {
            stream_id: "7744".into(),
            file_size_bytes: payload.len() as i64,
            chunk_size_bytes: STREAM_CHUNK_BYTES as i32,
            mime_type: "video/x-matroska".into(),
            duration_ms: 5_000,
            title_hint: "Sample.mkv".into(),
            resolution_label: "1080p".into(),
            bitrate_bps: 1_000_000,
            poster_webp_b64: String::new(),
            stream_limit_reached: false,
        };
        let meta_frame = JamFrame {
            v: 1,
            seq: 1,
            frame_type: JamFrameType::STREAM_META,
            sent_at: 10,
            payload: encode_cbor(&meta).unwrap(),
        };
        handle_decrypted_frame(&mut guest, "host-1", &encode_cbor(&meta_frame).unwrap(), &tx);
        handle_cmd(&mut guest, JamCmd::StartModeBStream, &tx);

        let temp_path = guest.stream_temp_path.clone().expect("temp stream path created");
        assert_eq!(temp_path.extension().and_then(|e| e.to_str()), Some("mkv"));

        // Deliver chunk 1 (non-EOF) -> should NOT emit ModeBStreamReady yet
        let chunk1 = StreamChunkDataPayload {
            stream_id: "7744".into(),
            offset_bytes: 0,
            data: payload[..STREAM_CHUNK_BYTES].to_vec(),
            eof: false,
        };
        let cf1 = JamFrame {
            v: 1,
            seq: 2,
            frame_type: JamFrameType::STREAM_DATA,
            sent_at: 11,
            payload: encode_cbor(&chunk1).unwrap(),
        };
        handle_decrypted_frame(&mut guest, "host-1", &encode_cbor(&cf1).unwrap(), &tx);
        let evs_mid: Vec<JamEvent> = rx.try_iter().collect();
        assert!(!evs_mid.iter().any(|e| matches!(e, JamEvent::ModeBStreamReady(_, _))));

        // Deliver chunk 2 (EOF) -> closes file and emits ModeBStreamReady with complete bytes
        let chunk2 = StreamChunkDataPayload {
            stream_id: "7744".into(),
            offset_bytes: STREAM_CHUNK_BYTES as i64,
            data: payload[STREAM_CHUNK_BYTES..].to_vec(),
            eof: true,
        };
        let cf2 = JamFrame {
            v: 1,
            seq: 3,
            frame_type: JamFrameType::STREAM_DATA,
            sent_at: 12,
            payload: encode_cbor(&chunk2).unwrap(),
        };
        handle_decrypted_frame(&mut guest, "host-1", &encode_cbor(&cf2).unwrap(), &tx);
        let evs_end: Vec<JamEvent> = rx.try_iter().collect();
        let ready_ev = evs_end.iter().find_map(|e| match e {
            JamEvent::ModeBStreamReady(p, t) => Some((p.clone(), t.clone())),
            _ => None,
        });
        let (out_path, title) = ready_ev.expect("ModeBStreamReady emitted at EOF");
        assert_eq!(title, "Sample.mkv");
        assert_eq!(std::fs::read(&out_path).unwrap(), payload);

        guest.reset_session(false);
        assert!(guest.stream_temp_path.is_none());
        assert!(!temp_path.exists());
        let _ = std::fs::remove_file(&src);
    }

    #[test]
    fn local_buffering_deduplicates_state_frames() {
        let mut guest = make_test_worker(false);
        let (tx, _rx) = mpsc::channel();
        assert!(!guest.local_buffering);
        handle_cmd(&mut guest, JamCmd::LocalBuffering(false), &tx);
        assert_eq!(guest.out_seq, 0);
        handle_cmd(&mut guest, JamCmd::LocalBuffering(true), &tx);
        assert!(guest.local_buffering);
        assert_eq!(guest.out_seq, 1);
        handle_cmd(&mut guest, JamCmd::LocalBuffering(true), &tx);
        assert_eq!(guest.out_seq, 1);
        handle_cmd(&mut guest, JamCmd::LocalBuffering(false), &tx);
        assert!(!guest.local_buffering);
        assert_eq!(guest.out_seq, 2);
    }

    #[test]
    fn enter_player_seeks_to_host_expected_position() {
        let mut guest = make_test_worker(false);
        let (tx, rx) = mpsc::channel();
        guest.last_known_host_state = Some(RoomStatePayload {
            playing: false,
            position_ms: 125_000,
            rate: 1.5,
            host_time_ms: 1_000,
            scheduled_start_host_ms: None,
            control_mode: JamControlMode::EVERYONE,
            waiting_for_name: None,
            state_seq: 4,
            participants: Vec::new(),
        });
        handle_cmd(&mut guest, JamCmd::EnterPlayer, &tx);
        let evs: Vec<JamEvent> = rx.try_iter().collect();
        assert!(evs.iter().any(|e| matches!(e, JamEvent::ApplySeek(125_000))));
        assert!(evs.iter().any(|e| matches!(e, JamEvent::ApplyPause)));
        assert!(evs.iter().any(|e| matches!(e, JamEvent::ApplyRate(r) if (*r - 1.5).abs() < 0.01)));
    }
}
